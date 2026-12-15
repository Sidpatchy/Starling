package com.sidpatchy.Starling

import okio.Buffer
import okio.ByteString.Companion.encodeUtf8
import kotlin.time.Clock
import kotlin.uuid.Uuid

internal enum class RrcType(val code: Int) {
    HELLO(1), WELCOME(2), JOIN(10), JOINED(11), PART(12), PARTED(13),
    MSG(20), NOTICE(21), ACTION(22), PING(30), PONG(31), ERROR(40),
}

internal fun rrcNonce() = Uuid.random().toByteArray().copyOf(8)

internal fun memberAddress(hash: String): String? {
    val identity = normalizeLxmfAddress(hash) ?: return null
    val name = "lxmf.delivery".encodeUtf8().sha256().substring(0, 10)
    return Buffer().write(name).write(identity.hexToByteArray()).readByteString().sha256().substring(0, 16).hex()
}

/** RRC v1 uses a definite-length CBOR map with small numeric keys and a type-dependent body. */
internal data class RrcPacket(
    val type: RrcType,
    val sender: String,
    val room: String? = null,
    val body: Any? = null,
    val nickname: String? = null,
    val id: String = rrcNonce().toHexString(),
    val timestamp: Long = Clock.System.now().toEpochMilliseconds(),
) {
    fun encode(): ByteArray {
        val fields = mutableMapOf<Int, Any>(
            0 to 1, 1 to type.code, 2 to id.hexToByteArray(), 3 to timestamp, 4 to sender.hexToByteArray(),
        )
        room?.let { fields[5] = it }
        body?.let { fields[6] = it }
        nickname?.let { fields[7] = it }
        return Buffer().apply { encodeValue(fields) }.readByteArray()
    }

    companion object {
        fun decode(data: ByteArray): RrcPacket? {
            val input = Buffer().write(data)
            val map = input.decodeValue(0) as? Map<*, *> ?: error("Expected an RRC envelope")
            require(input.exhausted()) { "Trailing RRC packet data" }
            if (map[0L] != 1L) return null
            val type = RrcType.entries.firstOrNull { it.code.toLong() == map[1L] } ?: return null
            return RrcPacket(
                type, (map[4L] as? ByteArray)?.toHexString().orEmpty(),
                map[5L] as? String, map[6L], map[7L] as? String,
                (map[2L] as? ByteArray)?.toHexString().orEmpty(),
                map[3L] as? Long ?: Clock.System.now().toEpochMilliseconds(),
            )
        }
    }
}

private fun Buffer.header(major: Int, value: Long) {
    val prefix = major shl 5
    when {
        value < 24 -> writeByte(prefix + value.toInt())
        value <= 255 -> writeByte(prefix + 24).writeByte(value.toInt())
        value <= 65535 -> writeByte(prefix + 25).writeShort(value.toInt())
        value <= 0xffffffffL -> writeByte(prefix + 26).writeInt(value.toInt())
        else -> writeByte(prefix + 27).writeLong(value)
    }
}

private fun Buffer.encodeValue(value: Any?) {
    when (value) {
        null -> writeByte(246)
        is Boolean -> writeByte(if (value) 245 else 244)
        is Int -> encodeValue(value.toLong())
        is Long -> if (value >= 0) header(0, value) else header(1, value.inv())
        is ByteArray -> { header(2, value.size.toLong()); write(value) }
        is String -> { val bytes = value.encodeToByteArray(); header(3, bytes.size.toLong()); write(bytes) }
        is List<*> -> { header(4, value.size.toLong()); value.forEach { encodeValue(it) } }
        is Map<*, *> -> {
            header(5, value.size.toLong())
            value.forEach { (k, v) -> encodeValue(k); encodeValue(v) }
        }
        else -> error("Unsupported RRC value")
    }
}

private fun Buffer.decodeValue(depth: Int): Any? {
    require(depth <= 12) { "Excessive RRC nesting" }
    val head = readByte().toInt() and 255
    val major = head shr 5
    val n = when (val bits = head and 31) {
        in 0..23 -> bits.toLong()
        24 -> readByte().toLong() and 255
        25 -> readShort().toLong() and 65535
        26 -> readInt().toLong() and 0xffffffffL
        27 -> readLong().also { require(it >= 0) }
        else -> error("Invalid RRC length")
    }
    // Check lengths against the remaining packet before allocating or iterating.
    if (major in 2..5) require(n <= size && n <= Int.MAX_VALUE) { "Truncated RRC data" }
    return when (major) {
        0 -> n
        1 -> n.inv()
        2 -> readByteArray(n)
        3 -> readByteArray(n).decodeToString(throwOnInvalidSequence = true)
        4 -> List(n.toInt()) { decodeValue(depth + 1) }
        5 -> buildMap<Any?, Any?> {
            repeat(n.toInt()) {
                val key = decodeValue(depth + 1)
                require(!containsKey(key)) { "Duplicate RRC key" }
                put(key, decodeValue(depth + 1))
            }
        }
        else -> when (head) {
            244 -> false
            245 -> true
            246 -> null
            else -> error("Unsupported RRC value")
        }
    }
}
