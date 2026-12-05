package com.senplo.plocare.sensor

/** Minimal protobuf encoder for the protocomm messages the sensor understands (varint and length-delimited fields). */
internal class ProtoWriter {
    private val buf = mutableListOf<Byte>()

    fun varint(field: Int, value: Long): ProtoWriter {
        key(field, WIRE_VARINT)
        raw(value)
        return this
    }

    fun bytes(field: Int, value: ByteArray): ProtoWriter {
        key(field, WIRE_LEN)
        raw(value.size.toLong())
        buf.addAll(value.toList())
        return this
    }

    fun message(field: Int, block: ProtoWriter.() -> Unit): ProtoWriter =
        bytes(field, ProtoWriter().apply(block).toByteArray())

    fun toByteArray(): ByteArray = buf.toByteArray()

    private fun key(field: Int, wire: Int) = raw(((field shl 3) or wire).toLong())

    private fun raw(value: Long) {
        var n = value
        while (true) {
            val low = (n and 0x7F).toInt()
            n = n ushr 7
            if (n == 0L) {
                buf += low.toByte()
                return
            }
            buf += (low or 0x80).toByte()
        }
    }
}

/** Decoded protobuf message: each field number maps to its values in wire order (Long for varints, ByteArray otherwise). */
internal class ProtoMessage(bytes: ByteArray) {
    private val fields = mutableMapOf<Int, MutableList<Any>>()

    init {
        var i = 0
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (i >= bytes.size) throw SensorProtocolException("Truncated protobuf varint")
                val b = bytes[i++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift >= 64) throw SensorProtocolException("Protobuf varint too long")
            }
        }
        fun take(n: Int): ByteArray {
            if (n < 0 || i + n > bytes.size) throw SensorProtocolException("Truncated protobuf field")
            return bytes.copyOfRange(i, i + n).also { i += n }
        }
        while (i < bytes.size) {
            val key = readVarint()
            val field = (key ushr 3).toInt()
            val value: Any = when ((key and 7).toInt()) {
                WIRE_VARINT -> readVarint()
                WIRE_LEN -> take(readVarint().toInt())
                WIRE_FIXED64 -> take(8)
                WIRE_FIXED32 -> take(4)
                else -> throw SensorProtocolException("Unsupported protobuf wire type in field $field")
            }
            fields.getOrPut(field) { mutableListOf() } += value
        }
    }

    fun has(field: Int): Boolean = field in fields

    /** Varint field as Int; proto3 omits zero values, so a missing field reads as 0. */
    fun int(field: Int): Int = (fields[field]?.last() as? Long)?.toInt() ?: 0

    fun bytes(field: Int): ByteArray? = fields[field]?.last() as? ByteArray

    fun string(field: Int): String? = bytes(field)?.decodeToString()

    fun message(field: Int): ProtoMessage? = bytes(field)?.let(::ProtoMessage)
}

private const val WIRE_VARINT = 0
private const val WIRE_FIXED64 = 1
private const val WIRE_LEN = 2
private const val WIRE_FIXED32 = 5
