package com.iduanju.jiebudiao.core.tg

import org.json.JSONObject
import java.util.UUID

/** Legacy rule archive data only; retained for backup compatibility without runtime filtering. */
data class TGRule(val kind: Kind, val pattern: String, val channel: String? = null, val enabled: Boolean = true, val id: String = UUID.randomUUID().toString()) {
    enum class Kind(val label: String) { keyword("关键词"), regex("正则"), domain("链接域名") }

    fun toJSON(): JSONObject = JSONObject().put("id", id).put("kind", kind.name).put("pattern", pattern).put("channel", channel).put("enabled", enabled)
    companion object {
        fun fromJSON(o: JSONObject) = TGRule(runCatching { Kind.valueOf(o.optString("kind")) }.getOrDefault(Kind.keyword), o.optString("pattern"),
            o.optString("channel").ifEmpty { null }?.takeIf { !o.isNull("channel") }, o.optBoolean("enabled", true), o.optString("id").ifEmpty { UUID.randomUUID().toString() })
    }
}
