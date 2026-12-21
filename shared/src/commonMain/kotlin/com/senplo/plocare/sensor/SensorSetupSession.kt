package com.senplo.plocare.sensor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The sensor firmware lacks Security 1 or the `senplo-model-v1` endpoint. */
class UnsupportedSensorException : SensorException("Sensor firmware is not supported")

/**
 * One sensor setup across the wizard steps. It keeps one session open between steps, reconnects with the
 * label when the link is gone, and closes the link after Wi-Fi succeeds, because the sensor then restarts
 * its BLE service when the app disconnects (or after 30 s).
 */
class SensorSetupSession(
    private val connect: suspend (name: String, onFound: () -> Unit) -> SensorLink = { name, onFound ->
        connectSensor(name, onFound = onFound)
    },
) {
    private val mutex = Mutex()
    private var label: SensorLabel? = null
    private var client: SensorClient? = null

    /**
     * Connects, checks `proto-ver`, and runs the Security 1 handshake with the label PoP. [onFound] runs once
     * the sensor advertises. Cancelling the call stops the search and releases the session for the next label.
     */
    suspend fun connect(label: SensorLabel, onFound: () -> Unit = {}): Unit = mutex.withLock {
        closeClient()
        open(label, onFound)
    }

    /** Returns false when the sensor rejects the code. */
    suspend fun writeModel(label: SensorLabel, code: String): Boolean = withClient(label) { it.writeModel(code) }

    /**
     * Throws [WifiSetupException] when the sensor cannot join; the session then stays open for a retry.
     * [keepOpen] leaves the link up after success, for [writeClaim] on the same link.
     */
    suspend fun provisionWifi(
        label: SensorLabel,
        ssid: String,
        password: String,
        pollInterval: Duration = 1.seconds,
        keepOpen: Boolean = false,
    ) {
        withClient(label) { it.provisionWifi(ssid, password, pollInterval = pollInterval) }
        if (!keepOpen) close()
    }

    /** Hands the server's claim token to the sensor and closes the link; the setup over BLE ends here. */
    suspend fun writeClaim(label: SensorLabel, token: String) {
        withClient(label) { it.writeClaim(token) }
        close()
    }

    /** Blinks the status LED, so that the user sees which sensor is connected. */
    suspend fun identify(label: SensorLabel, seconds: Int) = withClient(label) { it.identify(seconds) }

    suspend fun usage(label: SensorLabel): SensorUsage = withClient(label) { it.usage() }

    suspend fun beginCalibration(label: SensorLabel) = withClient(label) { it.beginCalibration() }

    suspend fun endCalibration(label: SensorLabel, volumeMl: Int): SensorCalibration =
        withClient(label) { it.endCalibration(volumeMl) }

    suspend fun close(): Unit = mutex.withLock { closeClient() }

    /** Closes the link without waiting, for callers leaving the screen; the fresh scope outlives the caller. */
    fun release() {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { close() }
    }

    private suspend fun <T> withClient(label: SensorLabel, block: suspend (SensorClient) -> T): T = mutex.withLock {
        val current = client?.takeIf { this.label == label } ?: run {
            closeClient()
            open(label)
        }
        try {
            block(current)
        } catch (e: WifiSetupException) {
            throw e
        } catch (e: SensorCommandException) {
            throw e
        } catch (e: Throwable) {
            // SensorClient closed the link after the failed call; reconnect on the next request.
            closeClient()
            throw e
        }
    }

    private suspend fun open(label: SensorLabel, onFound: () -> Unit = {}): SensorClient {
        val opened = SensorClient(connect(label.name, onFound))
        try {
            if (!isSupportedSensor(opened.protocolVersion())) throw UnsupportedSensorException()
            opened.startSession(label.pop)
        } catch (e: Throwable) {
            opened.close()
            throw e
        }
        this.label = label
        client = opened
        return opened
    }

    private suspend fun closeClient() {
        client?.close()
        client = null
    }
}
