package com.iduanju.jiebudiao.music

object MusicLyricsParser {
    private val timeRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val krcLineRegex = Regex("""^\[(\d+),(\d+)](.*)$""")
    private val krcWordTagRegex = Regex("""<[^>]+>""")
    private val creditWords = listOf("作词", "作曲", "编曲", "制作", "混音", "母带", "录音", "吉他", "和声", "出品", "监制", "词：", "曲：", "词:", "曲:")

    fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }

    fun parse(main: String, translation: String? = null, romaji: String? = null): List<MusicLyricLine> {
        val base = parseSingle(main)
        if (base.isEmpty()) {
            val plain = decodeHtmlEntities(main).lineSequence().map(String::trim).filter { line ->
                line.isNotEmpty() && !line.equals("null", ignoreCase = true) && !line.startsWith('<') &&
                    !(line.startsWith('[') && line.endsWith(']') && ':' in line)
            }
            return plain.mapIndexed { index, text -> MusicLyricLine(index, -1.0, text) }.toList()
        }
        val trans = translation?.takeIf { it.isNotBlank() }?.let { parseSingle(it) }.orEmpty()
        val roma = romaji?.takeIf { it.isNotBlank() }?.let { parseSingle(it) }.orEmpty()

        return base.mapIndexed { idx, (time, text) ->
            val tMatch = trans.minByOrNull { kotlin.math.abs(it.first - time) }?.takeIf { kotlin.math.abs(it.first - time) < 0.85 }?.second
            val rMatch = roma.minByOrNull { kotlin.math.abs(it.first - time) }?.takeIf { kotlin.math.abs(it.first - time) < 0.85 }?.second
            MusicLyricLine(id = idx, time = time, text = text, translation = tMatch, romaji = rMatch)
        }
    }

    private fun parseSingle(raw: String): List<Pair<Double, String>> {
        val out = ArrayList<Pair<Double, String>>()
        for (line in decodeHtmlEntities(raw).lines()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val matches = timeRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val content = timeRegex.replace(trimmed, "").trim()
                if (content.isEmpty()) continue
                for (m in matches) {
                    val min = m.groupValues[1].toDoubleOrNull() ?: continue
                    val sec = m.groupValues[2].toDoubleOrNull() ?: continue
                    val fracStr = m.groupValues[3]
                    val frac = when (fracStr.length) {
                        0 -> 0.0
                        1 -> (fracStr.toDoubleOrNull() ?: 0.0) / 10.0
                        2 -> (fracStr.toDoubleOrNull() ?: 0.0) / 100.0
                        else -> (fracStr.take(3).toDoubleOrNull() ?: 0.0) / 1000.0
                    }
                    out += (min * 60.0 + sec + frac) to content
                }
            } else {
                val km = krcLineRegex.matchEntire(trimmed) ?: continue
                val startMs = km.groupValues[1].toDoubleOrNull() ?: continue
                val text = krcWordTagRegex.replace(km.groupValues[3], "")
                    .replace("  ", " ")
                    .trim()
                if (text.isNotEmpty()) {
                    out += (startMs / 1000.0) to text
                }
            }
        }
        return out.sortedBy { it.first }
    }

    fun pickYueqianHook(lines: List<MusicLyricLine>): String? {
        val good = lines.map { it.text.trim() }.filter { t ->
            t.length in 6..26 && creditWords.none { t.contains(it) }
        }
        if (good.isEmpty()) return null
        return good[(good.size / 3).coerceAtMost(good.lastIndex)]
    }
}
