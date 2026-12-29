package com.senplo.plocare.sensor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** One GATT connection to a sensor. Each endpoint is a characteristic: write the request, then read the response. */
interface SensorLink {
    suspend fun exchange(endpoint: String, request: ByteArray): ByteArray

    suspend fun close()
}

/**
 * Sensor protocol over a [SensorLink]: `proto-ver`, the Security 1 session, `senplo-model`, and `senplo-cmd`.
 * Calls run one at a time because both directions share one CTR stream. After a session error the link is closed,
 * because the sensor does not advertise while a link is up.
 */
class SensorClient(
    private val link: SensorLink,
    random: Random = Random.Default,
) {
    private val mutex = Mutex()
    private var stream: CtrStream? = null

    // The sensor stores the last state-changing seq in NVS, so never start from a fixed value.
    private var seq = random.nextInt(1, 0x10000)

    suspend fun protocolVersion(): String =
        mutex.withLock { link.exchange(SensorProtocol.EP_PROTO_VER, PROTO_VER_REQUEST).decodeToString() }

    /** Runs the Security 1 handshake with the PoP from the sensor label. Closes the link on failure. */
    suspend fun startSession(pop: String) = mutex.withLock {
        stream = null
        try {
            val handshake = Security1Handshake.create(pop)
            val r0 = link.exchange(SensorProtocol.EP_SESSION, handshake.command0())
            val cmd1 = handshake.command1(r0)
            val r1 = try {
                link.exchange(SensorProtocol.EP_SESSION, cmd1)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SensorRequestRefusedException) {
                // Firmware 0.2.0 answers a wrong PoP with a GATT error on this write (GATT_INVALID_PDU on Android).
                throw SensorCodeRefusedException("Sensor refused the label PoP", e)
            } catch (e: Exception) {
                throw SensorSessionException("Sensor rejected the session; check the label PoP", e)
            }
            stream = handshake.finish(r1)
        } catch (e: Throwable) {
            closeQuietly()
            throw e
        }
    }

    /** Stored model code, or null when the sensor has none. */
    suspend fun readModel(): String? {
        val response = call(SensorProtocol.EP_MODEL, byteArrayOf(0))
        return if (response.contentEquals(byteArrayOf(0))) null else response.decodeToString()
    }

    /** Writes the model code (1–32 printable ASCII characters). Returns false when the sensor rejects it. */
    suspend fun writeModel(code: String): Boolean {
        require(isValidModelCode(code)) { "Model code must be 1-32 printable ASCII characters" }
        return call(SensorProtocol.EP_MODEL, code.encodeToByteArray()).contentEquals(byteArrayOf(0))
    }

    suspend fun command(opcode: Int, payload: ByteArray = ByteArray(0)): SensorAck {
        val frameSeq = nextSeq()
        val ack = parseAck(call(SensorProtocol.EP_CMD, commandFrame(frameSeq, opcode, Clock.System.now().epochSeconds, payload)))
        if (ack.seq != frameSeq) throw SensorProtocolException("ACK seq ${ack.seq} does not match $frameSeq")
        return ack
    }

    suspend fun diagnostics(): SensorDiag {
        val ack = command(SensorProtocol.OP_REQ_DIAG)
        if (ack.result != 0) throw SensorException("REQ_DIAG failed: result ${ack.result}, detail ${ack.detail}")
        return parseDiag(ack.extra)
    }

    /** Totals since the sensor started counting; the sensor sends nothing to the server for it. */
    suspend fun usage(): SensorUsage = parseUsage(accepted(SensorProtocol.OP_REQ_USAGE).extra)

    /** Starts measuring for a calibration; the sensor drops it when [endCalibration] does not follow within 5 minutes. */
    suspend fun beginCalibration() {
        accepted(SensorProtocol.OP_CAL_BEGIN)
    }

    /** Ends the measurement after [volumeMl] of water was drawn. */
    suspend fun endCalibration(volumeMl: Int): SensorCalibration {
        require(volumeMl in SensorProtocol.CALIBRATION_VOLUME_ML) { "Volume must be 100-5000 mL" }
        return parseCalibration(accepted(SensorProtocol.OP_CAL_END, calibrationEndPayload(volumeMl)).extra)
    }

    /** Blinks the status LED for [seconds] (firmware `0.4.0`); a repeat replaces the remaining time. */
    suspend fun identify(seconds: Int) {
        require(seconds in SensorProtocol.IDENTIFY_SECONDS) { "Seconds must be 0-60" }
        accepted(SensorProtocol.OP_IDENTIFY, byteArrayOf(seconds.toByte()))
    }

    /** Sends a command that changes no stored state and returns its ACK, or throws the reason of the refusal. */
    private suspend fun accepted(opcode: Int, payload: ByteArray = ByteArray(0)): SensorAck {
        val ack = command(opcode, payload)
        if (ack.result == SensorProtocol.RESULT_OK || ack.result == SensorProtocol.RESULT_PENDING) return ack
        throw when {
            ack.detail == SensorProtocol.DETAIL_UNSUPPORTED -> UnsupportedCommandException()
            ack.detail == SensorProtocol.DETAIL_BUSY -> SensorBusyException()
            // The range was checked before sending, so nothing else is wrong with it than the missing calibration.
            opcode == SensorProtocol.OP_CAL_END -> CalibrationLostException()
            else -> SensorCommandException("Command $opcode failed: result ${ack.result}, detail ${ack.detail}")
        }
    }

    /**
     * Stores the server's claim token on the sensor (firmware `0.6.0`), which registers as soon as it is online.
     * The ACK confirms only the storage; the server knows whether the registration worked.
     */
    suspend fun writeClaim(token: String) {
        val ack = command(SensorProtocol.OP_SET_CLAIM, token.encodeToByteArray())
        if (ack.result == SensorProtocol.RESULT_OK) return
        close()
        if (ack.detail == SensorProtocol.DETAIL_UNSUPPORTED) throw UnsupportedSensorException()
        throw SensorException("SET_CLAIM failed: result ${ack.result}, detail ${ack.detail}")
    }

    /**
     * Sends the Wi-Fi credentials, applies them, and polls `prov-config` until the sensor joins the network.
     * On failure it sends the `prov-ctrl` reset (the sensor does not reset itself), so the same session can
     * try other credentials, and throws [WifiSetupException].
     *
     * A sensor that is reconnecting to its stored network refuses the new credentials, again every 15 s when that
     * network is gone. They are therefore sent up to [APPLY_RETRIES] more times, [applyRetryInterval] apart.
     */
    suspend fun provisionWifi(
        ssid: String,
        password: String,
        timeout: Duration = 40.seconds,
        pollInterval: Duration = 1.seconds,
        applyRetryInterval: Duration = 2.seconds,
    ) {
        var retries = 0
        while (true) {
            checkConfigStatus(call(SensorProtocol.EP_PROV_CONFIG, WifiMessages.setConfig(ssid, password)), 13)
            val status = WifiMessages.responseStatus(call(SensorProtocol.EP_PROV_CONFIG, WifiMessages.applyConfig()), 15)
            if (status == 0) break
            if (retries++ == APPLY_RETRIES) throw SensorException("prov-config apply status $status")
            delay(applyRetryInterval)
        }
        val started = TimeSource.Monotonic.markNow()
        var failure = WifiFailure.TIMEOUT
        while (started.elapsedNow() < timeout) {
            delay(pollInterval)
            when (val status = WifiMessages.parseStatus(call(SensorProtocol.EP_PROV_CONFIG, WifiMessages.getStatus()))) {
                WifiStatus.Connected -> return
                is WifiStatus.Failed -> {
                    failure = status.reason
                    break
                }
                WifiStatus.Connecting, WifiStatus.Disconnected -> Unit
            }
        }
        val reset = call(SensorProtocol.EP_PROV_CTRL, WifiMessages.ctrlReset())
        if (WifiMessages.ctrlStatus(reset) != 0) throw SensorException("prov-ctrl reset status ${WifiMessages.ctrlStatus(reset)}")
        throw WifiSetupException(failure)
    }

    suspend fun close() = mutex.withLock { closeQuietly() }

    private fun checkConfigStatus(response: ByteArray, field: Int) {
        val status = WifiMessages.responseStatus(response, field)
        if (status != 0) throw SensorException("prov-config response $field status $status")
    }

    private suspend fun call(endpoint: String, plain: ByteArray): ByteArray = mutex.withLock {
        val ctr = stream ?: throw IllegalStateException("No Security 1 session")
        try {
            ctr.apply(link.exchange(endpoint, ctr.apply(plain)))
        } catch (e: Throwable) {
            // A lost request or response desynchronizes the CTR stream; the session cannot continue.
            closeQuietly()
            throw e
        }
    }

    private fun nextSeq(): Int {
        val current = seq
        seq = if (seq == 0xFFFF) 1 else seq + 1
        return current
    }

    private suspend fun closeQuietly() {
        stream = null
        runCatching { link.close() }
    }

    private companion object {
        val PROTO_VER_REQUEST = "---".encodeToByteArray()
        const val APPLY_RETRIES = 5
    }
}
