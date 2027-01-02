package com.iduanju.jiebudiao.core.novel

import com.iduanju.jiebudiao.core.novel.NovelSources.escapeRawControls
import com.iduanju.jiebudiao.core.novel.NovelSources.stripInvisible
import org.json.JSONArray

internal object NovelCategoryParser {
    fun parse(raw: String): List<NovelCategory> {
        var group = "推荐"
        val out = arrayListOf<NovelCategory>()
        fun add(title: String, url: String, action: String? = null) {
            val t = stripInvisible(title).trim(); val u = url.trim(); if (t.isEmpty()) return
            if (!action.isNullOrBlank()) out += NovelCategory(t, "", group, action)
            else if (u.isBlank()) group = t
            else out += NovelCategory(t, u, group)
        }
        if (raw.startsWith("[")) {
            val a = runCatching { JSONArray(raw) }.getOrElse { JSONArray(escapeRawControls(raw)) }
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                val type = o.optString("type").ifEmpty { "url" }
                if (type in listOf("button", "text", "toggle", "select")) {
                    val title = stripInvisible(o.optString("title")).trim()
                    val chars = o.optJSONArray("chars")?.let { arr -> (0 until arr.length()).map { arr.optString(it) } }.orEmpty()
                    val style = o.optJSONObject("style")
                    if (title.isNotEmpty()) out += NovelCategory(title, "", group, o.optString("action").takeIf { it.isNotBlank() }, type, chars, o.optString("default"), o.optString("viewName"), NovelFlexStyle(style?.optDouble("layout_flexBasisPercent", -1.0) ?: -1.0, style?.optDouble("layout_flexGrow", 0.0) ?: 0.0, style?.optBoolean("layout_wrapBefore", false) ?: false))
                } else add(o.optString("title"), o.optString("url").takeUnless { it == "null" }.orEmpty())
            }
        } else for (line in raw.split("&&", "\n").filter { it.isNotBlank() }) {
            val p = line.trim().split("::", limit = 2)
            if (p.size == 2) add(p[0], p[1])
            else if (p[0].startsWith("http") || p[0].startsWith('/')) add("推荐", p[0]) else group = p[0]
        }
        return out.distinctBy { it.id }
    }
}
