package com.senplo.plocare.sensor

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SensorProtocolTest {
    @Test
    fun crc32MatchesZlib() {
        assertEquals(0xCBF43926L, crc32("123456789".encodeToByteArray()))
    }

    @Test
    fun reqDiagFrameMatchesContractVector() {
        // Contract test vector: REQ_DIAG, seq 1, issued_at 0.
        assertContentEquals(
            hex("5a010100210000000000000014943177"),
            commandFrame(seq = 1, opcode = SensorProtocol.OP_REQ_DIAG, issuedAt = 0),
        )
    }

    @Test
    fun frameCarriesPayloadLengthAndCoversItWithCrc() {
        val frame = commandFrame(seq = 0x1234, opcode = 0x01, issuedAt = 0x01020304, payload = hex("0000803f"))
        assertContentEquals(hex("5a0134120100040004030201"), frame.copyOfRange(0, 12))
        val zeroed = frame.copyOf().also { for (i in 12 until 16) it[i] = 0 }
        val crc = crc32(zeroed)
        assertContentEquals(byteArrayOf(crc.toByte(), (crc shr 8).toByte(), (crc shr 16).toByte(), (crc shr 24).toByte()), frame.copyOfRange(12, 16))
    }

    @Test
    fun ackAndDiagParse() {
        val ack = parseAck(hex("3412000078563412") + hex("01650aff") + hex("c9" + "07") + hex("e8030000d0070000f6ffffff"))
        assertEquals(0x1234, ack.seq)
        assertEquals(0, ack.result)
        assertEquals(0x12345678L, ack.doneAt)
        // ver 1, flags 0x65, batt 0xff0a mV, rssi -55, capdac 7, now 1000 fF, base 2000 fF, sigma -10 fF
        val diag = parseDiag(ack.extra)
        assertEquals(1, diag.version)
        assertTrue(diag.has(SensorDiag.FDC_OK) && diag.has(SensorDiag.BASELINE) && diag.has(SensorDiag.WIFI_CONNECTED))
        assertEquals(0xFF0A, diag.batteryMv)
        assertEquals(-55, diag.rssi)
        assertEquals(7, diag.capdac)
        assertEquals(1000, diag.capNowFf)
        assertEquals(2000, diag.capBaseFf)
        assertEquals(-10, diag.capSigmaFf)
        assertFailsWith<SensorProtocolException> { parseAck(ByteArray(7)) }
        assertFailsWith<SensorProtocolException> { parseDiag(ByteArray(17)) }
    }

    @Test
    fun usageParsesEveryField() {
        // ver 1, flags 0x07, unsent 2, on 90 061 ms, 5 000 000 123 mL, last event, Kv 1 500
        val bytes = hex("01070200" + "cd5f010000000000" + "7bf2052a01000000" + "78563412" + "dc050000")
        val usage = parseUsage(bytes)
        assertTrue(usage.detectionRunning && usage.hasFlowRate && usage.waterFlowing)
        assertFalse(usage.leakSuspected)
        assertEquals(2, usage.unsentRecords)
        assertEquals(90_061L, usage.onMillisTotal)
        assertEquals(5_000_000_123L, usage.volumeMlTotal)
        assertEquals(0x12345678L, usage.lastEventAt)
        assertEquals(1_500, usage.flowMlPerMinute)
        assertFailsWith<SensorProtocolException> { parseUsage(bytes.copyOf(27)) }
        assertFailsWith<SensorProtocolException> { parseUsage(bytes.copyOf().also { it[0] = 2 }) }
    }

    @Test
    fun calibrationFramesMatchTheContract() {
        assertContentEquals(hex("e8030000"), calibrationEndPayload(1_000))
        val end = commandFrame(seq = 7, opcode = SensorProtocol.OP_CAL_END, issuedAt = 0, payload = calibrationEndPayload(1_000))
        assertContentEquals(hex("5a010700060004000000000000"), end.copyOfRange(0, 12) + end.copyOfRange(5, 6))
        val measured = parseCalibration(hex("01020000" + "409c0000" + "e8030000"))
        assertEquals(SensorCalibration(events = 2, onMillis = 40_000, volumeMl = 1_000), measured)
        assertTrue(measured.hasWater)
        assertFalse(measured.copy(events = 0).hasWater)
        assertFalse(measured.copy(onMillis = 0).hasWater)
        assertFailsWith<SensorProtocolException> { parseCalibration(ByteArray(11)) }
    }

    @Test
    fun identifyFrameCarriesTheSeconds() {
        val frame = commandFrame(seq = 9, opcode = SensorProtocol.OP_IDENTIFY, issuedAt = 0, payload = byteArrayOf(10))
        assertContentEquals(hex("5a0109003200010000000000"), frame.copyOfRange(0, 12))
        assertEquals(10, frame[SensorProtocol.HEADER_SIZE].toInt())
        assertEquals(SensorProtocol.HEADER_SIZE + 1, frame.size)
    }

    @Test
    fun protobufRoundTrip() {
        val bytes = ProtoWriter()
            .varint(2, 1)
            .message(11) {
                varint(1, 300)
                bytes(20, byteArrayOf(9, 8))
            }
            .toByteArray()
        assertContentEquals(hex("10015a08" + "08ac02" + "a201" + "02" + "0908"), bytes)
        val msg = ProtoMessage(bytes)
        assertEquals(1, msg.int(2))
        val inner = msg.message(11)!!
        assertEquals(300, inner.int(1))
        assertContentEquals(byteArrayOf(9, 8), inner.bytes(20))
        assertEquals(0, inner.int(99))
        assertFailsWith<SensorProtocolException> { ProtoMessage(hex("5a05")) }
    }

    @Test
    fun sensorLabelParses() {
        val label = parseSensorLabel("""{"ver":"v1","name":"SENPLO_E0EFF4","pop":"abcd1234","transport":"ble"}""")
        assertEquals(SensorLabel("SENPLO_E0EFF4", "abcd1234"), label)
        assertEquals("SensorLabel(name=SENPLO_E0EFF4)", label.toString())
        assertNull(parseSensorLabel("""{"name":"OTHER_1","pop":"abcd1234"}"""))
        assertNull(parseSensorLabel("""{"name":"SENPLO_E0EFF4","pop":""}"""))
        assertNull(parseSensorLabel("""{"name":"SENPLO_E0EFF4","pop":"abcd1234","transport":"softap"}"""))
        assertNull(parseSensorLabel("WIFI:S:Home;;"))
    }

    @Test
    fun protoVersionCheck() {
        assertTrue(isSupportedSensor("""{"senplo":{"ver":"0.2.0","cap":["senplo-model-v1","senplo-cmd-v1"]},"prov":{"ver":"netprov-v1.2","sec_ver":1,"cap":["wifi_prov","wifi_scan"]}}"""))
        assertFalse(isSupportedSensor("""{"prov":{"ver":"netprov-v1.2","sec_ver":1}}"""))
        assertFalse(isSupportedSensor("""{"senplo":{"cap":["senplo-model-v1"]},"prov":{"sec_ver":2}}"""))
        assertFalse(isSupportedSensor("not json"))
    }

    @Test
    fun wifiMessagesEncodeAndParse() {
        // NetworkConfigPayload: msg=2, cmd_set_wifi_config(12) { ssid="ab", passphrase="cd" }
        assertContentEquals(hex("0802" + "6208" + "0a026162" + "12026364"), WifiMessages.setConfig("ab", "cd"))
        assertContentEquals(hex("0804" + "7200"), WifiMessages.applyConfig())
        assertContentEquals(hex("0800" + "5200"), WifiMessages.getStatus())
        assertContentEquals(hex("0801" + "5a00"), WifiMessages.ctrlReset())

        fun status(body: ProtoWriter.() -> Unit) = ProtoWriter().varint(1, 1).message(11, body).toByteArray()
        assertEquals(WifiStatus.Connected, WifiMessages.parseStatus(status { varint(2, 0) }))
        assertEquals(WifiStatus.Connecting, WifiMessages.parseStatus(status { varint(2, 1) }))
        assertEquals(WifiStatus.Failed(WifiFailure.AUTH), WifiMessages.parseStatus(status { varint(2, 3); varint(10, 0) }))
        assertEquals(WifiStatus.Failed(WifiFailure.NOT_FOUND), WifiMessages.parseStatus(status { varint(2, 3); varint(10, 1) }))
        assertEquals(WifiStatus.Failed(WifiFailure.OTHER), WifiMessages.parseStatus(status { varint(2, 3) }))
        assertEquals(0, WifiMessages.responseStatus(ProtoWriter().varint(1, 3).message(13) {}.toByteArray(), 13))
        assertFailsWith<SensorException> { WifiMessages.parseStatus(status { varint(1, 7) }) }
    }

    @Test
    fun modelCodeRule() {
        assertTrue(isValidModelCode("A-IN900"))
        assertTrue(isValidModelCode("X".repeat(32)))
        assertFalse(isValidModelCode(""))
        assertFalse(isValidModelCode("X".repeat(33)))
        assertFalse(isValidModelCode("정수기"))
    }
}

internal fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
