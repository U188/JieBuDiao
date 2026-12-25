package com.iduanju.jiebudiao.core.live

import java.nio.ByteBuffer

internal class HuyaCodec(userId: String) : LiveCodec {
    private val group = "chat:$userId"
    override val heartbeatMs = 22_000L
    override val ready = true

    override fun hello(): ByteArray {
        val name = group.toByteArray()
        // RegisterGroupReq: tag 0 LIST, one tag 0 STRING1. Both lengths fit a single byte.
        val body = byteArrayOf(0x09, 0x00, 0x01, 0x06, name.size.toByte()) + name
        return byteArrayOf(0x00, 16, 0x1d, 0x00, 0x00, body.size.toByte()) + body
    }

    override fun heartbeat() = byteArrayOf(0x00, 20, 0x1d, 0x00, 0x0c) // empty byte vector

    override fun receive(frame: ByteArray, send: (ByteArray) -> Unit, emit: (String, String) -> Unit) {
        require(frame.size <= MAX_LIVE_FRAME_BYTES)
        val command = Tars(frame).fields()
        when (requireNotNull(command[0] as? Long)) {
            17L -> { // RegisterGroupRsp: a response is optional, but a nonzero result is fatal.
                val response = Tars(command.bytes(1)).fields()
                require(response[0] == null || response[0] == 0L) { "Huya registration failed" }
            }
            7L -> {
                val push = Tars(command.bytes(1)).fields()
                if (push[4] != null && push[4] != group) return // legacy single pushes omit the group
                if (push[1] == 1400L) chat(push.bytes(2), emit)
            }
            22L -> {
                val push = Tars(command.bytes(1)).fields()
                if (push[0] != group) return
                for (item in requireNotNull(push[1] as? List<*>)) {
                    require(item is Fields)
                    if (item[0] == 1400L) chat(item.bytes(1), emit)
                }
            }
        }
    }

    private fun chat(bytes: ByteArray, emit: (String, String) -> Unit) {
        val chat = Tars(bytes).fields()
        val text = chat[3] as? String ?: return
        val rgb = (chat[6] as? Fields)?.get(0) as? Long ?: 0L
        emit(text, if (rgb in 1L..0xFFFFFFL) "#%06X".format(rgb) else "#FFFFFF")
    }
}

private class Fields : HashMap<Int, Any>() {
    fun bytes(tag: Int): ByteArray = requireNotNull(get(tag) as? ByteArray)
}

/** Big-endian JCE values. Bound nesting and object count independently of the wire-size cap. */
private class Tars(bytes: ByteArray) {
    private val input = ByteBuffer.wrap(bytes)
    private var remainingValues = 16_384

    private fun unsignedByte() = input.get().toInt() and 0xff

    // Pack the (possibly extended) tag above the four-bit wire type.
    private fun header(): Int {
        val first = unsignedByte()
        return if (first < 0xf0) first else (unsignedByte() shl 4) or (first and 15)
    }

    fun fields(depth: Int = 0): Fields {
        val result = Fields()
        while (input.hasRemaining()) {
            val head = header()
            val type = head and 15
            if (type == 11) {
                require(depth > 0)
                return result
            }
            val tag = head ushr 4
            require(result.put(tag, value(type, depth)) == null)
        }
        require(depth == 0) { "Unterminated Tars struct" }
        return result
    }

    private fun integer(type: Int): Long = when (type) {
        0 -> input.get().toLong()
        1 -> input.short.toLong()
        2 -> input.int.toLong()
        3 -> input.long
        12 -> 0L
        else -> error("Expected Tars integer")
    }

    private fun count(): Int {
        val head = header()
        require(head == 0 || head == 1 || head == 2 || head == 12) // tag 0, signed int or narrower
        val n = integer(head).toInt()
        require(n in 0..input.remaining())
        return n
    }

    private fun string(length: Int): String {
        require(length in 0..input.remaining())
        val start = input.position()
        input.position(start + length)
        return input.array().decodeToString(start, start + length, throwOnInvalidSequence = true)
    }

    private fun value(type: Int, depth: Int): Any {
        require(depth < 16 && remainingValues-- > 0) { "Tars value limit exceeded" }
        return when (type) {
            0, 1, 2, 3, 12 -> integer(type)
            4 -> input.float
            5 -> input.double
            6 -> string(unsignedByte())
            7 -> string(input.int)
            8 -> { // Maps are metadata; consume both keys and values without retaining them.
                val size = count()
                require(size <= remainingValues / 2)
                repeat(size * 2) { value(header() and 15, depth + 1) }
            }
            9 -> {
                val size = count()
                require(size <= remainingValues)
                List(size) { value(header() and 15, depth + 1) }
            }
            10 -> fields(depth + 1)
            13 -> { // SIMPLE_LIST<byte>
                require(header() == 0)
                ByteArray(count()).also { input.get(it) }
            }
            else -> error("Invalid Tars wire type")
        }
    }
}
