package com.iduanju.jiebudiao.core.live

import org.json.JSONObject
import java.net.URI

/** A validated play() declaration. No plugin headers or arbitrary params reach the socket. */
data class LiveDanmaku(
    val protocol: String,
    val roomId: String,
    val wsUrl: String,
    val userId: String? = null,
) {
    val origin: String? get() = if (protocol == "huya") "https://www.huya.com" else null

    /** A new connection must never inherit buffered packets or login state. */
    internal fun codec(): LiveCodec = when (protocol) {
        "douyu" -> DouyuCodec(roomId)
        "huya" -> HuyaCodec(requireNotNull(userId))
        else -> error("Unknown live danmaku protocol")
    }

    companion object {
        private val douyuRoom = Regex("[0-9]{1,20}")
        private val huyaRoom = Regex("[A-Za-z0-9_-]{1,64}")
        private val huyaUid = Regex("[1-9][0-9]{0,19}")
        private val dnsLabel = Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")

        fun parse(input: JSONObject?): LiveDanmaku? {
            input ?: return null
            val protocol = input.opt("protocol") as? String ?: return null
            val room = input.opt("roomId") as? String ?: return null
            val params = input.optJSONObject("params")
            if (input.has("params")) {
                if (params == null || params.length() > 16) return null
                for (key in params.keys()) {
                    val value = params.opt(key) as? String ?: return null
                    if (value.length > 512 || value.codePointCount(0, value.length) > 256) return null
                }
            }
            val defaultUrl: String
            val userId: String?
            when (protocol) {
                "douyu" -> {
                    if (!douyuRoom.matches(room)) return null
                    defaultUrl = "wss://danmuproxy.douyu.com:8506/"
                    userId = null
                }
                "huya" -> {
                    if (!huyaRoom.matches(room)) return null
                    userId = params?.opt("userId") as? String ?: return null
                    if (!huyaUid.matches(userId)) return null
                    defaultUrl = "wss://cdnws.api.huya.com/"
                }
                else -> return null
            }
            val url = if (input.has("wsUrl")) input.opt("wsUrl") as? String ?: return null else defaultUrl
            val endpoint = canonicalEndpoint(url, protocol) ?: return null
            return LiveDanmaku(protocol, room, endpoint, userId)
        }

        private fun canonicalEndpoint(url: String, protocol: String): String? {
            if (url.length > 265 || url.any { it !in '!'..'~' || it == '\\' }) return null
            val uri = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
            if (uri.scheme != "wss" || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
            if (uri.rawPath != "" && uri.rawPath != "/") return null
            val host = uri.host?.lowercase() ?: return null
            if (host.length > 253 || host.split('.').any { !dnsLabel.matches(it) }) return null
            val domain = "$protocol.com"
            if (host != domain && !host.endsWith(".$domain")) return null
            val port = uri.port
            if (port != -1 && port != 443 && !(protocol == "douyu" && port in 8501..8506)) return null
            // Reject ambiguous authorities (e.g. a dangling colon) before passing the URL to another parser.
            val authority = if (port == -1) host else "$host:$port"
            if (!uri.rawAuthority.equals(authority, ignoreCase = true)) return null
            return if (port == -1 || port == 443) "wss://$host/" else "wss://$authority/"
        }
    }
}

internal const val MAX_LIVE_FRAME_BYTES = 256 * 1024

internal interface LiveCodec {
    val heartbeatMs: Long
    val ready: Boolean
    fun hello(): ByteArray
    fun heartbeat(): ByteArray
    fun receive(frame: ByteArray, send: (ByteArray) -> Unit, emit: (String, String) -> Unit)
}
