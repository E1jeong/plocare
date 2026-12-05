package com.senplo.plocare.sensor

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.AES
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Vectors computed with the Python `cryptography` package, the same code path as `plocare-fw/tools/ble_test.py`. */
class Security1Test {
    private val provider = CryptographyProvider.Default
    private val clientPrivate = ByteArray(32) { (it + 1).toByte() }

    @Test
    fun handshakeAndStreamMatchVectors(): Unit = runBlocking {
        val handshake = Security1Handshake("abcd1234", x25519KeyPair(clientPrivate), provider)

        val sc0 = ProtoMessage(handshake.command0())
        assertEquals(1, sc0.int(2))
        assertContentEquals(
            hex("07a37cbc142093c8b755dc1b10e86cb426374ad16aa853ed0bdfc0b2b86d1c7c"),
            sc0.message(11)!!.message(20)!!.bytes(1),
        )

        val sc1 = ProtoMessage(handshake.command1(sessionResp0(DEVICE_PUBLIC, DEVICE_RANDOM)))
        assertEquals(2, sc1.message(11)!!.int(1))
        assertContentEquals(
            hex("5f38992c936bd252b449d6c7581c1a1d03139dd447715cfb6f730bccd0d0016c"),
            sc1.message(11)!!.message(22)!!.bytes(2),
        )

        val stream = handshake.finish(sessionResp1(hex("def812b7e8356be6082248f317f4c9bf4eaf82d328639b733d0841beb7ea7249")))
        assertContentEquals(hex("4c"), stream.apply(byteArrayOf(0)))
        assertContentEquals(hex("ca375949f2840ee329470ed41e"), stream.apply("TEST-MODEL-01".encodeToByteArray()))
    }

    @Test
    fun wrongDeviceTokenIsRejected(): Unit = runBlocking {
        val handshake = Security1Handshake("abcd1234", x25519KeyPair(clientPrivate), provider)
        handshake.command0()
        handshake.command1(sessionResp0(DEVICE_PUBLIC, DEVICE_RANDOM))
        assertFailsWith<SensorSessionException> { handshake.finish(sessionResp1(ByteArray(32))) }
    }

    @Test
    fun errorStatusIsRejected(): Unit = runBlocking {
        val handshake = Security1Handshake("abcd1234", x25519KeyPair(clientPrivate), provider)
        handshake.command0()
        val sr0 = ProtoWriter().varint(2, 1).message(11) { varint(1, 1); message(21) { varint(1, 6) } }.toByteArray()
        assertFailsWith<SensorSessionException> { handshake.command1(sr0) }
    }

    @Test
    fun ctrStreamCarriesAcrossBlockBoundaries(): Unit = runBlocking {
        val key = ByteArray(32) { it.toByte() }
        val cipher = provider.get(AES.CTR).keyDecoder().decodeFromByteArray(AES.Key.Format.RAW, key).cipher()
        val iv = ByteArray(16) { if (it < 12) 0 else 0xFF.toByte() } // counter wraps a carry through four bytes
        val whole = CtrStream(cipher, iv).apply(ByteArray(80))
        val split = CtrStream(cipher, iv)
        val pieces = listOf(5, 11, 1, 31, 32).map { split.apply(ByteArray(it)) }
        assertContentEquals(whole, pieces.reduce(ByteArray::plus))
    }

    @Test
    fun clientRunsSessionModelAndDiagnosticsAgainstFakeSensor(): Unit = runBlocking {
        val sensor = FakeSensor(pop = "abcd1234")
        val client = SensorClient(sensor, Random(1)) // fixed seed: no 0xFFFF wrap
        assertTrue("senplo-cmd-v1" in client.protocolVersion())

        client.startSession("abcd1234")
        assertNull(client.readModel())
        assertTrue(client.writeModel("TEST-MODEL-01"))
        assertEquals("TEST-MODEL-01", client.readModel())
        assertFailsWith<IllegalArgumentException> { client.writeModel("bad\u0007code") }

        val diag = client.diagnostics()
        assertEquals(1, diag.version)
        val firstSeq = sensor.commandSeqs.last()
        client.diagnostics()
        assertEquals(firstSeq + 1, sensor.commandSeqs.last())
    }

    @Test
    fun wrongPopClosesTheLink(): Unit = runBlocking {
        val sensor = FakeSensor(pop = "abcd1234")
        val client = SensorClient(sensor)
        assertFailsWith<SensorSessionException> { client.startSession("00000000") }
        assertTrue(sensor.closed)
    }
}
