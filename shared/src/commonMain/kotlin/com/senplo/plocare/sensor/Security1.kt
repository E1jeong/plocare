package com.senplo.plocare.sensor

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.DelicateCryptographyApi
import dev.whyoleg.cryptography.algorithms.AES
import dev.whyoleg.cryptography.algorithms.SHA256
import dev.whyoleg.cryptography.algorithms.XDH
import dev.whyoleg.cryptography.operations.IvCipher

/**
 * Client side of Espressif protocomm Security 1: X25519 key exchange, key = shared secret XOR SHA-256(PoP),
 * and one AES-256-CTR stream (IV = device random) that both directions consume in order for the whole session.
 */
internal class Security1Handshake(
    private val pop: String,
    private val keyPair: XDH.KeyPair,
    private val provider: CryptographyProvider,
) {
    private var clientPublic: ByteArray? = null
    private var stream: CtrStream? = null

    /** SessionCmd0 carrying the client public key. */
    suspend fun command0(): ByteArray {
        val pub = keyPair.publicKey.encodeToByteArray(XDH.PublicKey.Format.RAW)
        clientPublic = pub
        return sessionData(MSG_CMD0, FIELD_SC0) { bytes(1, pub) }
    }

    /** Derives the session key from SessionResp0 and returns SessionCmd1 with the encrypted device public key. */
    suspend fun command1(response0: ByteArray): ByteArray {
        val sr0 = sec1Payload(response0).message(FIELD_SR0) ?: throw SensorProtocolException("SessionResp0 missing")
        checkStatus(sr0.int(1), "SessionResp0")
        val devicePublic = sr0.bytes(2) ?: throw SensorProtocolException("Device public key missing")
        val deviceRandom = sr0.bytes(3) ?: throw SensorProtocolException("Device random missing")
        if (devicePublic.size != 32 || deviceRandom.size != 16) throw SensorProtocolException("Bad SessionResp0 sizes")

        val peer = provider.get(XDH).publicKeyDecoder(XDH.Curve.X25519)
            .decodeFromByteArray(XDH.PublicKey.Format.RAW, devicePublic)
        val shared = keyPair.privateKey.sharedSecretGenerator().generateSharedSecretToByteArray(peer)
        val popHash = provider.get(SHA256).hasher().hash(pop.encodeToByteArray())
        val key = ByteArray(32) { (shared[it].toInt() xor popHash[it].toInt()).toByte() }
        val cipher = provider.get(AES.CTR).keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, key).cipher()
        val ctr = CtrStream(cipher, deviceRandom)
        stream = ctr
        val verify = ctr.apply(devicePublic)
        return sessionData(MSG_CMD1, FIELD_SC1) { bytes(2, verify) }
    }

    /** Checks that the device proved the same key; returns the stream for the rest of the session. */
    suspend fun finish(response1: ByteArray): CtrStream {
        val sr1 = sec1Payload(response1).message(FIELD_SR1) ?: throw SensorProtocolException("SessionResp1 missing")
        checkStatus(sr1.int(1), "SessionResp1")
        val ctr = stream ?: throw IllegalStateException("command1 not sent")
        val token = sr1.bytes(3) ?: throw SensorSessionException("Device verify token missing")
        if (!ctr.apply(token).contentEquals(clientPublic)) throw SensorCodeRefusedException("PoP mismatch")
        return ctr
    }

    private fun sessionData(msg: Int, field: Int, body: ProtoWriter.() -> Unit): ByteArray =
        ProtoWriter()
            .varint(2, SEC_SCHEME_1)
            .message(11) {
                varint(1, msg.toLong())
                message(field, body)
            }
            .toByteArray()

    private fun sec1Payload(response: ByteArray): ProtoMessage =
        ProtoMessage(response).message(11) ?: throw SensorProtocolException("Sec1 payload missing")

    private fun checkStatus(status: Int, step: String) {
        if (status != 0) throw SensorSessionException("$step status $status")
    }

    companion object {
        suspend fun create(pop: String, provider: CryptographyProvider = CryptographyProvider.Default): Security1Handshake =
            Security1Handshake(pop, provider.get(XDH).keyPairGenerator(XDH.Curve.X25519).generateKey(), provider)

        private const val SEC_SCHEME_1 = 1L
        private const val MSG_CMD0 = 0
        private const val MSG_CMD1 = 2
        private const val FIELD_SC0 = 20
        private const val FIELD_SR0 = 21
        private const val FIELD_SC1 = 22
        private const val FIELD_SR1 = 23
    }
}

open class SensorSessionException(message: String, cause: Throwable? = null) : SensorException(message, cause)

/** The label code is not the one of this sensor. A handshake that a lost link ended is only a [SensorSessionException]. */
class SensorCodeRefusedException(message: String, cause: Throwable? = null) : SensorSessionException(message, cause)

/**
 * AES-CTR keystream that continues across calls, with a 128-bit big-endian counter like mbedTLS.
 * The explicit IV is the protocol's: Security 1 starts the counter at the device random.
 */
@OptIn(DelicateCryptographyApi::class)
internal class CtrStream(private val cipher: IvCipher, iv: ByteArray) {
    private val counter = iv.copyOf()
    private var offset = 0

    suspend fun apply(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data
        val total = offset + data.size
        val keystream = cipher.encryptWithIv(counter.copyOf(), ByteArray((total + 15) / 16 * 16))
        val out = ByteArray(data.size) { (data[it].toInt() xor keystream[offset + it].toInt()).toByte() }
        advance(total / 16)
        offset = total % 16
        return out
    }

    private fun advance(blocks: Int) {
        var carry = blocks.toLong()
        var i = counter.size - 1
        while (carry != 0L && i >= 0) {
            val sum = (counter[i].toLong() and 0xFF) + (carry and 0xFF)
            counter[i] = sum.toByte()
            carry = (carry ushr 8) + (sum ushr 8)
            i--
        }
    }
}
