package com.senplo.plocare.sensor

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.CryptographyProviderApi
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.SHA256
import dev.whyoleg.cryptography.algorithms.XDH

internal val DEVICE_PRIVATE = ByteArray(32) { (it + 101).toByte() }
internal val DEVICE_RANDOM = ByteArray(16) { (0xA0 + it).toByte() }
internal val DEVICE_PUBLIC = hex("5714769d116bf76436ae74bc793d2c30ad1903c59ac5273805c7e2698b410c36")

internal const val PROTO_VER_0_2_0 =
    """{"senplo":{"ver":"0.2.0","cap":["senplo-model-v1","senplo-cmd-v1"]},"prov":{"ver":"netprov-v1.2","sec_ver":1,"cap":["wifi_prov","wifi_scan"]}}"""

@OptIn(CryptographyProviderApi::class)
internal suspend fun x25519KeyPair(privateRaw: ByteArray): XDH.KeyPair {
    val xdh = CryptographyProvider.Default.get(XDH)
    val private = xdh.privateKeyDecoder(XDH.Curve.X25519).decodeFromByteArray(XDH.PrivateKey.Format.RAW, privateRaw)
    val public = private.getPublicKey()
    return object : XDH.KeyPair {
        override val publicKey = public
        override val privateKey = private
    }
}

internal fun sessionResp0(pub: ByteArray, random: ByteArray) = ProtoWriter()
    .varint(2, 1)
    .message(11) {
        varint(1, 1)
        message(21) { bytes(2, pub); bytes(3, random) }
    }
    .toByteArray()

internal fun sessionResp1(token: ByteArray) = ProtoWriter()
    .varint(2, 1)
    .message(11) {
        varint(1, 3)
        message(23) { bytes(3, token) }
    }
    .toByteArray()

/** Answer of [FakeSensor] to `IDENTIFY`. */
internal enum class FakeIdentify { WORKS, DROPS_LINK }

/**
 * Device side of firmware `0.2.0` for tests: Security 1, `senplo-model`, `senplo-cmd` (`REQ_DIAG`, `SET_CLAIM`,
 * `REQ_USAGE`, `CAL_BEGIN`, `CAL_END`, and `IDENTIFY`),
 * `prov-config`, and `prov-ctrl`. [wifiStates] are the `wifi_sta_state` values reported after apply, in
 * order; the last one repeats. [failReason] goes with state 3 (ConnectionFailed).
 */
internal class FakeSensor(
    private val pop: String,
    private val protoVer: String = PROTO_VER_0_2_0,
    private val wifiStates: List<Int> = listOf(1, 0),
    private val failReason: Int? = null,
    private val supportsClaim: Boolean = true,
    /** `REQ_USAGE` answers in order; the last one repeats. Null for firmware without the usage commands. */
    private val usages: List<SensorUsage>? = null,
    private val measured: SensorCalibration? = null,
    /** Applies refused first, as while the sensor reconnects to its stored network. */
    private val refusedApplies: Int = 0,
    /** Null for firmware without `IDENTIFY`. */
    private val identify: FakeIdentify? = FakeIdentify.WORKS,
    /** The link ends while the sensor checks the PoP. */
    private val dropsHandshake: Boolean = false,
) : SensorLink {
    private var usageReads = 0
    private var calibrating = false

    var closed = false
    val commandSeqs = mutableListOf<Int>()
    var model: String? = null
    var wifiConfig: Pair<String, String>? = null
    var wifiResets = 0
    var configWrites = 0
    var applies = 0
    var claimToken: String? = null
    val identifySeconds = mutableListOf<Int>()
    private val provider = CryptographyProvider.Default
    private var stream: CtrStream? = null
    private var clientPublic = ByteArray(0)
    private var statusPolls = 0

    override suspend fun exchange(endpoint: String, request: ByteArray): ByteArray {
        check(!closed) { "link closed" }
        return when (endpoint) {
            SensorProtocol.EP_PROTO_VER -> protoVer.encodeToByteArray()
            SensorProtocol.EP_SESSION -> session(request)
            else -> {
                val ctr = stream!!
                ctr.apply(handle(endpoint, ctr.apply(request)))
            }
        }
    }

    override suspend fun close() {
        closed = true
    }

    private suspend fun session(request: ByteArray): ByteArray {
        val payload = ProtoMessage(request).message(11)!!
        val sc0 = payload.message(20)
        if (sc0 != null) {
            clientPublic = sc0.bytes(1)!!
            val peer = provider.get(XDH).publicKeyDecoder(XDH.Curve.X25519).decodeFromByteArray(XDH.PublicKey.Format.RAW, clientPublic)
            val shared = x25519KeyPair(DEVICE_PRIVATE).privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(peer)
            val popHash = provider.get(SHA256).hasher().hash(pop.encodeToByteArray())
            val key = ByteArray(32) { (shared[it].toInt() xor popHash[it].toInt()).toByte() }
            val cipher = provider.get(AES.CTR).keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, key).cipher()
            stream = CtrStream(cipher, DEVICE_RANDOM)
            return sessionResp0(DEVICE_PUBLIC, DEVICE_RANDOM)
        }
        if (dropsHandshake) throw SensorException("link lost")
        val verify = payload.message(22)!!.bytes(2)!!
        val ctr = stream!!
        if (!ctr.apply(verify).contentEquals(DEVICE_PUBLIC)) {
            // Firmware 0.2.0 answers a wrong PoP with a GATT error on this write.
            throw SensorRequestRefusedException()
        }
        return sessionResp1(ctr.apply(clientPublic))
    }

    private fun handle(endpoint: String, plain: ByteArray): ByteArray = when (endpoint) {
        SensorProtocol.EP_MODEL ->
            if (plain.contentEquals(byteArrayOf(0))) {
                model?.encodeToByteArray() ?: byteArrayOf(0)
            } else {
                model = plain.decodeToString()
                byteArrayOf(0)
            }
        SensorProtocol.EP_CMD -> {
            val seq = (plain[2].toInt() and 0xFF) or ((plain[3].toInt() and 0xFF) shl 8)
            commandSeqs += seq
            if (plain[4].toInt() == SensorProtocol.OP_SET_CLAIM) {
                val token = plain.copyOfRange(SensorProtocol.HEADER_SIZE, plain.size).decodeToString()
                // Older firmware answers "rejected, unsupported opcode".
                if (!supportsClaim) return byteArrayOf(plain[2], plain[3], 1, 3, 0, 0, 0, 0)
                claimToken = token
                return byteArrayOf(plain[2], plain[3], 0, 0, 0, 0, 0, 0)
            }
            fun ack(result: Int, detail: Int = 0) =
                byteArrayOf(plain[2], plain[3], result.toByte(), detail.toByte(), 0, 0, 0, 0)
            when (plain[4].toInt()) {
                SensorProtocol.OP_REQ_USAGE -> if (usages == null) ack(1, 3) else {
                    ack(0) + usageBytes(usages[minOf(usageReads++, usages.lastIndex)])
                }
                SensorProtocol.OP_CAL_BEGIN -> when {
                    usages == null -> ack(1, 3)
                    measured == null -> ack(1, 5)
                    else -> ack(3).also { calibrating = true }
                }
                SensorProtocol.OP_CAL_END -> if (!calibrating || measured == null) ack(1) else {
                    calibrating = false
                    ack(0) + byteArrayOf(1, measured.events.toByte(), 0, 0) + le(measured.onMillis, 4) +
                        plain.copyOfRange(SensorProtocol.HEADER_SIZE, SensorProtocol.HEADER_SIZE + 4)
                }
                SensorProtocol.OP_IDENTIFY -> when (identify) {
                    null -> ack(1, 3)
                    FakeIdentify.DROPS_LINK -> {
                        closed = true
                        throw SensorException("link lost")
                    }
                    FakeIdentify.WORKS -> ack(0).also { identifySeconds += plain[SensorProtocol.HEADER_SIZE].toInt() }
                }
                else -> ack(0) + ByteArray(18).also { it[0] = 1 }
            }
        }
        SensorProtocol.EP_PROV_CONFIG -> provConfig(ProtoMessage(plain))
        SensorProtocol.EP_PROV_CTRL -> {
            wifiResets++
            statusPolls = 0
            ProtoWriter().varint(1, 2).message(12) {}.toByteArray()
        }
        else -> error("unknown endpoint $endpoint")
    }

    private fun provConfig(msg: ProtoMessage): ByteArray {
        msg.message(12)?.let { set ->
            configWrites++
            wifiConfig = set.string(1)!! to (set.string(2) ?: "")
            return ProtoWriter().varint(1, 3).message(13) { varint(1, 0) }.toByteArray()
        }
        if (msg.has(14)) {
            val status = if (applies++ < refusedApplies) STATUS_INTERNAL_ERROR else 0L
            return ProtoWriter().varint(1, 5).message(15) { varint(1, status) }.toByteArray()
        }
        check(msg.has(10)) { "unexpected prov-config message" }
        val state = wifiStates[minOf(statusPolls++, wifiStates.lastIndex)]
        return ProtoWriter().varint(1, 1).message(11) {
            varint(1, 0)
            varint(2, state.toLong())
            if (state == 3 && failReason != null) varint(10, failReason.toLong())
        }.toByteArray()
    }
}

private const val STATUS_INTERNAL_ERROR = 5L

private fun le(value: Long, size: Int) = ByteArray(size) { (value ushr (8 * it)).toByte() }

private fun usageBytes(usage: SensorUsage): ByteArray = byteArrayOf(1, usage.flags.toByte()) + le(usage.unsentRecords.toLong(), 2) +
    le(usage.onMillisTotal, 8) + le(usage.volumeMlTotal, 8) + le(usage.lastEventAt, 4) + le(usage.flowMlPerMinute.toLong(), 4)
