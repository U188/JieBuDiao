package com.iduanju.jiebudiao.core.live

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun packet(body: String, type: Short = 690): ByteArray {
    val payload = body.toByteArray()
    val size = payload.size + 9
    return ByteBuffer.allocate(size + 4).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(size).putInt(size).putShort(type).putShort(0).put(payload).put(0).array()
}

internal fun hex(data: String) = data.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

class LiveDanmakuTest {
    private fun douyu() = JSONObject().put("protocol", "douyu").put("roomId", "001")
    private fun huya(uid: Any = "123") = JSONObject().put("protocol", "huya").put("roomId", "abc_9-X")
        .put("params", JSONObject().put("userId", uid))

    @Test fun strictIdentifiersAndParameters() {
        assertNull(LiveDanmaku.parse(null))
        assertNull(LiveDanmaku.parse(douyu().put("protocol", "unknown")))
        for (id in listOf(123, true, JSONObject.NULL, "", " 12", "123\n", "a", "1".repeat(21))) {
            assertNull(LiveDanmaku.parse(douyu().put("roomId", id)))
        }
        assertEquals("0".repeat(20), LiveDanmaku.parse(douyu().put("roomId", "0".repeat(20)))?.roomId)
        assertNull(LiveDanmaku.parse(huya().apply { remove("params") }))
        for (id in listOf(123, JSONObject.NULL, "0", "01", "-1", "+1", "1.0", "1".repeat(21))) {
            assertNull(LiveDanmaku.parse(huya(id)))
        }
        assertNull(LiveDanmaku.parse(huya().put("roomId", "a".repeat(65))))
        val params = JSONObject().put("userId", "9".repeat(20))
        repeat(15) { params.put("extra$it", "🌏".repeat(256)) }
        val declaration = huya().put("roomId", "-".repeat(64)).put("params", params)
        assertEquals("9".repeat(20), LiveDanmaku.parse(declaration)?.userId)
        params.put("another", "")
        assertNull(LiveDanmaku.parse(declaration))
        params.remove("another")
        for (bad in listOf(123, false, JSONArray(), JSONObject(), JSONObject.NULL, "🌏".repeat(257))) {
            params.put("extra0", bad)
            assertNull(LiveDanmaku.parse(declaration))
        }
        assertNull(LiveDanmaku.parse(douyu().put("params", JSONArray())))
        assertNull(LiveDanmaku.parse(douyu().put("params", JSONObject.NULL)))
    }

    @Test fun endpointsAreCanonicalAndPlatformBound() {
        val default = LiveDanmaku.parse(douyu())!!
        assertEquals("wss://danmuproxy.douyu.com:8506/", default.wsUrl)
        assertEquals(default, LiveDanmaku.parse(douyu().put("wsUrl", "wss://DANMUPROXY.DOUYU.COM:8506")))
        assertNull(default.origin)
        assertEquals("wss://douyu.com/", LiveDanmaku.parse(douyu().put("wsUrl", "wss://douyu.com"))?.wsUrl)
        for (port in 8501..8506) assertNotNull(LiveDanmaku.parse(douyu().put("wsUrl", "wss://a.douyu.com:$port/")))
        assertEquals(LiveDanmaku.parse(huya()), LiveDanmaku.parse(huya().put("wsUrl", "wss://CDNWS.api.huya.com:443")))
        assertNull(LiveDanmaku.parse(huya().put("wsUrl", "wss://huya.com:8506")))
        assertNull(LiveDanmaku.parse(huya().put("wsUrl", default.wsUrl)))
        for (bad in listOf("", JSONObject.NULL, 42, "ws://douyu.com", "wss://evildouyu.com", "wss://huya.com/",
            "wss://douyu.com.example.org", "wss://127.0.0.1", "wss://user@douyu.com", "wss://@douyu.com",
            "wss://a..douyu.com", "wss://douyu.com.", "wss://%61.douyu.com", "wss://douyu.com:8507/",
            "wss://douyu.com:", "wss://douyu.com/chat", "wss://douyu.com/../", "wss://douyu.com/%2e/",
            "wss://douyu.com\\", "wss://douyu.com/?", "wss://douyu.com/#", " wss://douyu.com")) {
            assertNull(bad.toString(), LiveDanmaku.parse(douyu().put("wsUrl", bad)))
        }
    }

    private val outbound = mutableListOf<ByteArray>()
    private val chats = mutableListOf<Pair<String, String>>()
    private fun LiveCodec.feed(bytes: ByteArray) = receive(bytes, { outbound.add(it) }) { text, color -> chats.add(text to color) }

    @Test fun douyuSplitAndCoalescedPackets() {
        val codec = DouyuCodec("001")
        assertArrayEquals(packet("type@=loginreq/room_id@=001/", 689), codec.hello())
        val login = packet("type@=loginres/")
        val chat = packet("type@=chatmsg/rid@=001/txt@=甲@S乙@AS@A/col@=1/")
        codec.feed(chat + login.copyOf(3))
        assertFalse(codec.ready)
        assertTrue(chats.isEmpty())
        codec.feed(login.copyOfRange(3, login.size) + login + chat.copyOf(chat.size - 1))
        assertTrue(codec.ready)
        assertEquals(2, outbound.size)
        assertArrayEquals(packet("type@=joingroup/rid@=001/gid@=-9999/", 689), outbound[0])
        assertArrayEquals(hex("14000000 14000000 b1020000") + "type@=mrkl/\u0000".toByteArray(), outbound[1])
        codec.feed(byteArrayOf(0) + packet("type@=chatmsg/rid@=1/txt@=wrong/") + packet("type@=chatmsg/"))
        assertEquals(listOf("甲/乙@S@" to "#FF3030"), chats)
        for (i in 2..7) packet("type@=chatmsg/col@=$i/txt@=$i/").forEach { codec.feed(byteArrayOf(it)) }
        assertEquals(listOf("#FF3030", "#1E87F0", "#7AC84B", "#F38B35", "#CB65E6", "#FF7BB0", "#FFFFFF"), chats.map { it.second })
    }

    @Test fun douyuBoundsAndFreshAttempt() {
        val full = packet("x".repeat(MAX_LIVE_FRAME_BYTES - 13))
        DouyuCodec("1").feed(full)
        for (bad in listOf(full + 0.toByte(), hex("08000000"), hex("fdff0300"), hex("ffffffff"),
            hex("09000000 0a000000"), packet("", 689), packet("").apply { this[lastIndex] = 1 })) {
            assertThrows(IllegalArgumentException::class.java) { DouyuCodec("1").feed(bad) }
        }
        DouyuCodec("1").feed(full.copyOf(12))
        DouyuCodec("1").feed(packet("type@=loginres/") + packet("type@=chatmsg/txt@=new/"))
        assertEquals("new", chats.single().first)
    }

    // Independent small Tars fixtures. URI 1400 = 0x0578; all vectors here fit a signed byte count.
    private fun vector(tag: Int, data: ByteArray) = byteArrayOf((tag * 16 + 13).toByte(), 0, 0, data.size.toByte()) + data
    private fun command(kind: Byte, body: ByteArray) = byteArrayOf(0, kind) + vector(1, body)
    private val notification = hex("36 02 6869 6a 00 01 0b")
    private val group = "chat:123".toByteArray()

    @Test fun huyaGoldenRegistrationAndSinglePush() {
        val codec = HuyaCodec("123")
        assertArrayEquals(hex("0010 1d00 000d 090001 0608 636861743a313233"), codec.hello())
        assertArrayEquals(hex("0014 1d00 0c"), codec.heartbeat())
        val single = hex("11 0578") + vector(2, notification)
        codec.feed(command(7, single))
        codec.feed(command(7, single + hex("4608") + group))
        codec.feed(command(7, single + hex("4608") + "chat:124".toByteArray()))
        codec.feed(command(7, hex("11 0579") + vector(2, notification)))
        assertEquals(listOf("hi" to "#000001", "hi" to "#000001"), chats)
    }

    @Test fun huyaBatchRequiresGroupAndFiltersEachEntry() {
        val codec = HuyaCodec("123")
        fun item(bytes: ByteArray, uri: String = "0578") = hex("0a 01 $uri") + vector(1, bytes) + hex("0b")
        val batch = hex("19 0004") + item(notification, "0579") + item(hex("0c")) +
            item(hex("36 01 61 6a 0c 0b")) + item(notification)
        codec.feed(command(22, batch))
        codec.feed(command(22, hex("0608") + "chat:999".toByteArray() + batch))
        assertTrue(chats.isEmpty())
        codec.feed(command(22, hex("0608") + group + batch))
        assertEquals(listOf("a" to "#FFFFFF", "hi" to "#000001"), chats)
        assertThrows(IllegalArgumentException::class.java) { codec.feed(hex("0007 1d00 02 7fffffff")) }
        assertThrows(IllegalArgumentException::class.java) { codec.feed(hex("0007" + "1a".repeat(17))) }
    }
}
