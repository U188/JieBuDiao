package com.iduanju.jiebudiao.core.tg

import org.json.JSONObject

/** Legacy channel archive data only; retained for backup compatibility, not channel access. */
data class TGChannel(val username: String, var title: String = "", var avatar: String = "", var subscribers: String = "", var about: String = "",
                     val isAdult: Boolean = false, val addedAt: Long = System.currentTimeMillis(),
                     var previewUnavailable: String? = null, val adBlock: Boolean = true) {
    val id get() = username.lowercase()
    val displayName get() = title.ifEmpty { "@$username" }
    fun toJSON(): JSONObject = JSONObject().put("username", username).put("title", title).put("avatar", avatar).put("subscribers", subscribers).put("about", about).put("isAdult", isAdult).put("addedAt", addedAt)
        .apply { if (!previewUnavailable.isNullOrEmpty()) put("previewUnavailable", previewUnavailable); put("adBlock", adBlock) }
    companion object {
        fun fromJSON(o: JSONObject) = TGChannel(
            o.optString("username"), o.optString("title"), o.optString("avatar"), o.optString("subscribers"), o.optString("about"),
            o.optBoolean("isAdult"), o.optLong("addedAt"),
            o.optString("previewUnavailable").takeIf { it.isNotEmpty() },
            o.optBoolean("adBlock", true),
        )
        /** Accepts `name`, `@name`, `t.me/name`, `https://t.me/s/name`, `https://t.me/name/123`. */
        fun normalize(raw: String): String? {
            var s = raw.trim()
            for (p in listOf("https://", "http://")) if (s.lowercase().startsWith(p)) s = s.drop(p.length)
            for (p in listOf("www.t.me/", "t.me/s/", "t.me/", "telegram.me/s/", "telegram.me/", "@")) if (s.lowercase().startsWith(p)) s = s.drop(p.length)
            if (s.lowercase().startsWith("s/")) s = s.drop(2)
            s = s.split('/', '?', '#').firstOrNull() ?: ""
            return if (s.length in 4..64 && s.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '_' }) s else null
        }
    }
}
