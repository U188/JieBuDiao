package com.iduanju.jiebudiao.core.live

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class DouyuCodec(private val roomId: String) : LiveCodec {
    override val heartbeatMs = 45_000L
    override var ready = false
        private set

    private val packet = ByteBuffer.allocate(MAX_LIVE_FRAME_BYTES).order(ByteOrder.LITTLE_ENDIAN)

    override fun hello() = encode("type@=loginreq/room_id@=$roomId/")
    override fun heartbeat() = encode("type@=mrkl/")

    private fun encode(text: String): ByteArray {
        val bytes = text.toByteArray()
        val length = bytes.size + 9 // excludes the first length word, includes the trailing NUL
        return ByteBuffer.allocate(length + 4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(length).putInt(length).putShort(689).putShort(0).put(bytes).put(0).array()
    }

    override fun receive(frame: ByteArray, send: (ByteArray) -> Unit, emit: (String, String) -> Unit) {
        require(frame.size <= MAX_LIVE_FRAME_BYTES)
        // Accumulate only the current packet, even when the next frame also contains many more.
        var offset = 0
        while (offset < frame.size) {
            if (packet.position() < 4) {
                val n = minOf(4 - packet.position(), frame.size - offset)
                packet.put(frame, offset, n)
                offset += n
                if (packet.position() < 4) return
            }
            val length = packet.getInt(0)
            require(length in 9..(MAX_LIVE_FRAME_BYTES - 4))
            val total = length + 4
            val n = minOf(total - packet.position(), frame.size - offset)
            packet.put(frame, offset, n)
            offset += n
            if (packet.position() >= 8) require(packet.getInt(4) == length)
            if (packet.position() >= 12) require(packet.getInt(8) == 690) // server type + reserved zero
            if (packet.position() < total) return
            require(packet.get(total - 1) == 0.toByte())
            val text = packet.array().decodeToString(12, total - 1, throwOnInvalidSequence = true)
            packet.clear()
            handle(text, send, emit)
        }
    }

    private fun handle(text: String, send: (ByteArray) -> Unit, emit: (String, String) -> Unit) {
        var type: String? = null
        var rid: String? = null
        var message: String? = null
        var color: String? = null
        for (field in text.splitToSequence('/')) {
            when (field.substringBefore("@=")) {
                "type" -> type = field.substringAfter("@=", "")
                "rid" -> rid = field.substringAfter("@=", "")
                "txt" -> message = field.substringAfter("@=", "")
                "col" -> color = field.substringAfter("@=", "")
            }
        }
        when (type) {
            "error" -> error("Douyu server error")
            "loginres" -> if (!ready) {
                send(encode("type@=joingroup/rid@=$roomId/gid@=-9999/"))
                send(heartbeat())
                ready = true
            }
            "chatmsg" -> if (ready && (rid == null || rid == roomId) && message != null) {
                // Decode @S first: @AS represents literal @S, not a slash.
                emit(message.replace("@S", "/").replace("@A", "@"), when (color) {
                    "1" -> "#FF3030"
                    "2" -> "#1E87F0"
                    "3" -> "#7AC84B"
                    "4" -> "#F38B35"
                    "5" -> "#CB65E6"
                    "6" -> "#FF7BB0"
                    else -> "#FFFFFF"
                })
            }
        }
    }
}
