package com.senplo.plocare.sensor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Wire format of the sensor BLE contract (firmware `0.2.0`): endpoint names, the `senplo-cmd` frame,
 * its ACK, and the `REQ_DIAG` snapshot. The contract is the plocare wiki page `technical/ble-sensor-contract`.
 */
object SensorProtocol {
    const val SERVICE_UUID = "f86689c1-b437-47b2-b9cc-69b2d1727716"
    const val NAME_PREFIX = "SENPLO_"

    const val EP_SESSION = "prov-session"
    const val EP_PROTO_VER = "proto-ver"
    const val EP_MODEL = "senplo-model"
    const val EP_CMD = "senplo-cmd"
    const val EP_PROV_CONFIG = "prov-config"
    const val EP_PROV_CTRL = "prov-ctrl"

    const val OP_RECALIB = 0x04
    const val OP_SET_CLAIM = 0x07
    const val OP_REQ_DIAG = 0x21
    const val OP_REBOOT = 0x30
    const val OP_FACTORY_RESET = 0x31

    internal const val RESULT_OK = 0
    internal const val DETAIL_UNSUPPORTED = 3

    internal const val FRAME_MAGIC = 0x5A
    internal const val FRAME_VERSION = 1
    internal const val HEADER_SIZE = 16
}

open class SensorException(message: String, cause: Throwable? = null) : Exception(message, cause)

class SensorProtocolException(message: String) : SensorException(message)

/** The sensor did not advertise within the scan timeout. */
class SensorNotFoundException(name: String) : SensorException("$name is not advertising")

/** Bluetooth is off or unavailable on the phone. */
class BluetoothUnavailableException(cause: Throwable? = null) : SensorException("Bluetooth is unavailable", cause)

/** Label QR content: `{"ver":"v1","name":"SENPLO_XXXXXX","pop":"<pop>","transport":"ble"}`. */
class SensorLabel(val name: String, val pop: String) {
    override fun equals(other: Any?): Boolean = other is SensorLabel && other.name == name && other.pop == pop

    override fun hashCode(): Int = name.hashCode() * 31 + pop.hashCode()

    // The PoP is a device secret; keep it out of logs.
    override fun toString(): String = "SensorLabel(name=$name)"
}

/** `senplo-model` accepts 1–32 printable ASCII characters. */
fun isValidModelCode(code: String): Boolean = code.length in 1..32 && code.all { it in ' '..'~' }

/** Returns the label in [text], or null when it is not a PloCare sensor label. */
fun parseSensorLabel(text: String): SensorLabel? {
    val json = runCatching { Json.parseToJsonElement(text.trim()).jsonObject }.getOrNull() ?: return null
    fun field(key: String) = (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val name = field("name")?.takeIf { it.startsWith(SensorProtocol.NAME_PREFIX) } ?: return null
    val pop = field("pop")?.takeIf { it.isNotBlank() } ?: return null
    if (field("transport").let { it != null && it != "ble" }) return null
    return SensorLabel(name, pop)
}

/**
 * Checks the `proto-ver` JSON: Security 1 and the `senplo-model-v1` endpoint.
 * Example: `{"senplo":{"ver":"0.2.0","cap":["senplo-model-v1","senplo-cmd-v1"]},"prov":{"ver":"netprov-v1.2","sec_ver":1,...}}`
 */
internal fun isSupportedSensor(protoVersion: String): Boolean {
    val json = runCatching { Json.parseToJsonElement(protoVersion).jsonObject }.getOrNull() ?: return false
    val secVer = ((json["prov"] as? JsonObject)?.get("sec_ver") as? JsonPrimitive)?.content
    val caps = ((json["senplo"] as? JsonObject)?.get("cap") as? JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.content }
        .orEmpty()
    return secVer == "1" && "senplo-model-v1" in caps
}

/** ACK `result`: 0 OK, 1 error, 3 pending. `detail` is the contract's reason code (4 = duplicate `seq`). */
data class SensorAck(
    val seq: Int,
    val result: Int,
    val detail: Int,
    val doneAt: Long,
    val extra: ByteArray,
)

data class SensorDiag(
    val version: Int,
    val flags: Int,
    val batteryMv: Int,
    val rssi: Int,
    val capdac: Int,
    val capNowFf: Int,
    val capBaseFf: Int,
    val capSigmaFf: Int,
) {
    fun has(flag: Int): Boolean = flags and flag != 0

    companion object {
        const val FDC_OK = 1 shl 0
        const val READING = 1 shl 1
        const val BASELINE = 1 shl 2
        const val RECALIB_RUNNING = 1 shl 3
        const val RECALIB_FAILED = 1 shl 4
        const val WIFI_PROVISIONED = 1 shl 5
        const val WIFI_CONNECTED = 1 shl 6
    }
}

/** Builds a `senplo_cmd_t` frame: 16-byte little-endian header, CRC-32 over the header (CRC zeroed) and payload. */
internal fun commandFrame(seq: Int, opcode: Int, issuedAt: Long, payload: ByteArray = ByteArray(0)): ByteArray {
    val frame = ByteArray(SensorProtocol.HEADER_SIZE + payload.size)
    frame[0] = SensorProtocol.FRAME_MAGIC.toByte()
    frame[1] = SensorProtocol.FRAME_VERSION.toByte()
    frame.putLe(2, seq.toLong(), 2)
    frame[4] = opcode.toByte()
    frame[5] = 0
    frame.putLe(6, payload.size.toLong(), 2)
    frame.putLe(8, issuedAt, 4)
    payload.copyInto(frame, SensorProtocol.HEADER_SIZE)
    frame.putLe(12, crc32(frame), 4)
    return frame
}

internal fun parseAck(bytes: ByteArray): SensorAck {
    if (bytes.size < 8) throw SensorProtocolException("ACK shorter than 8 bytes (${bytes.size})")
    return SensorAck(
        seq = bytes.getLe(0, 2).toInt(),
        result = bytes[2].toInt() and 0xFF,
        detail = bytes[3].toInt() and 0xFF,
        doneAt = bytes.getLe(4, 4),
        extra = bytes.copyOfRange(8, bytes.size),
    )
}

internal fun parseDiag(bytes: ByteArray): SensorDiag {
    if (bytes.size != 18) throw SensorProtocolException("Diagnostics must be 18 bytes (${bytes.size})")
    return SensorDiag(
        version = bytes[0].toInt() and 0xFF,
        flags = bytes[1].toInt() and 0xFF,
        batteryMv = bytes.getLe(2, 2).toInt(),
        rssi = bytes[4].toInt(),
        capdac = bytes[5].toInt() and 0xFF,
        capNowFf = bytes.getLe(6, 4).toInt(),
        capBaseFf = bytes.getLe(10, 4).toInt(),
        capSigmaFf = bytes.getLe(14, 4).toInt(),
    )
}

/** zlib CRC-32 (reflected, polynomial 0xEDB88320). */
internal fun crc32(data: ByteArray): Long {
    var crc = 0xFFFFFFFFL
    for (b in data) {
        crc = crc xor (b.toLong() and 0xFF)
        repeat(8) { crc = if (crc and 1L != 0L) (crc ushr 1) xor 0xEDB88320L else crc ushr 1 }
    }
    return crc xor 0xFFFFFFFFL
}

private fun ByteArray.putLe(offset: Int, value: Long, size: Int) {
    for (i in 0 until size) this[offset + i] = (value ushr (8 * i)).toByte()
}

private fun ByteArray.getLe(offset: Int, size: Int): Long {
    var v = 0L
    for (i in 0 until size) v = v or ((this[offset + i].toLong() and 0xFF) shl (8 * i))
    return v
}
