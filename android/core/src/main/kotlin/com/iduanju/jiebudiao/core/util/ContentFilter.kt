package com.iduanju.jiebudiao.core.util

object ContentFilter {
    private class Rules(val cjk: List<String>, val latin: List<String>) {
        /** null when the latin list is empty: an empty alternation would match every string. */
        val latinRegex: Regex? = if (latin.isEmpty()) null else Regex(
            "(?<![a-z0-9])(" + latin.joinToString("|") { Regex.escape(it).replace(" ", "\\E\\s+\\Q") } + ")(?![a-z0-9])",
            RegexOption.IGNORE_CASE,
        )
    }

    @Volatile private var rules = Rules(emptyList(), emptyList())

    val cjk: List<String> get() = rules.cjk
    val latin: List<String> get() = rules.latin

    fun update(cjk: List<String>, latin: List<String>) { rules = Rules(normalize(cjk), normalize(latin)) }

    fun isBlocked(texts: List<String>): Boolean {
        val r = rules
        if (r.cjk.isEmpty() && r.latinRegex == null) return false
        for (t in texts) {
            if (t.isEmpty()) continue
            val s = t.replace('-', ' ').replace('_', ' ')
            if (r.cjk.any { s.contains(it, ignoreCase = true) }) return true
            if (r.latinRegex?.containsMatchIn(s) == true) return true
        }
        return false
    }

    /** Trim, drop blanks, dedupe case-insensitively, keep the author's order / width / spacing. */
    fun normalize(words: List<String>): List<String> {
        val seen = HashSet<String>(words.size * 2)
        val out = ArrayList<String>(words.size)
        for (w in words) {
            val s = w.trim()
            if (s.isEmpty() || !seen.add(s.lowercase())) continue
            out.add(s)
        }
        return out
    }

    /** One word per line; commas / 、 / | are accepted as separators too. */
    fun parse(text: String): List<String> = normalize(text.split('\n', ',', '，', '、', '|', ';', '；'))

    fun encode(words: List<String>): String = words.joinToString("\n")
}
