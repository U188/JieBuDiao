package com.iduanju.jiebudiao.core.novel

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Regex AllInOne match groups (`:regex` mode): `$0` = whole match, `$1..$n` = capture groups. */
internal data class LegadoRegexGroups(val groups: List<String>)

internal object NovelRuleEvaluator {
    internal fun script(code: String): String {
        val t = code.trim()
        return when {
            t.startsWith("@js:", true) -> t.substring(4)
            t.startsWith("<js>", true) -> t.replace(Regex("(?i)^<js>|</js>$"), "")
            else -> t
        }
    }

    /** Full JSONPath subset with filter predicates `[?(@.k == 'v' && @.n > 1)]`, `||`, `=~`, recursive `..`, slices, and wildcards. */
    internal fun jsonNodes(value: Any, raw: String): List<Any> {
        var path = raw.trim()
        if (path.startsWith("@json:", ignoreCase = true)) path = path.substring(6).trim()
        if (path.startsWith("$")) path = path.substring(1)
        fun children(n: Any): List<Any> = when (n) {
            is JSONObject -> n.keys().asSequence().sorted().map { n.get(it) }.toList()
            is JSONArray -> (0 until n.length()).map { n.get(it) }
            else -> emptyList()
        }
        fun deep(n: Any): List<Any> = listOf(n) + children(n).flatMap { deep(it) }
        fun member(n: Any, name: String): List<Any> = when {
            name == "*" -> children(n)
            n is JSONObject -> n.opt(name)?.takeIf { it != JSONObject.NULL }?.let { listOf(it) }.orEmpty()
            else -> emptyList()
        }
        fun name(at: Int): Pair<String, Int> { var j = at; while (j < path.length && path[j] != '.' && path[j] != '[') j++; return path.substring(at, j).trim() to j }
        fun bracketEnd(openIdx: Int): Int {
            var j = openIdx + 1; var depth = 0; var quote: Char? = null
            while (j < path.length) {
                val c = path[j]
                if (quote != null) { if (c == quote) quote = null }
                else if (c == '\'' || c == '"') quote = c
                else if (c == '(') depth++
                else if (c == ')') depth--
                else if (c == ']' && depth == 0) return j
                j++
            }
            return path.length
        }
        var current = listOf(value); var i = 0
        while (i < path.length) {
            when {
                path.startsWith("..", i) -> {
                    if (i + 2 < path.length && path[i + 2] == '[') {
                        val close = bracketEnd(i + 2)
                        val inner = path.substring(i + 3, close).trim(); i = (close + 1).coerceAtMost(path.length)
                        current = current.flatMap { deep(it) }.flatMap { applyJsonBracket(it, inner, ::children, ::member) }
                    } else {
                        val (n, next) = name(i + 2); i = next
                        current = current.flatMap { deep(it) }.let { all -> if (n.isEmpty()) all else all.flatMap { member(it, n) } }
                    }
                }
                path[i] == '.' -> {
                    if (i + 1 < path.length && path[i + 1] == '[') { i++; continue }
                    val (n, next) = name(i + 1); i = next
                    if (n.isNotEmpty()) current = current.flatMap { member(it, n) }
                }
                path[i] == '[' -> {
                    val close = bracketEnd(i)
                    val inner = path.substring(i + 1, close).trim(); i = (close + 1).coerceAtMost(path.length)
                    current = current.flatMap { applyJsonBracket(it, inner, ::children, ::member) }
                }
                else -> { val (n, next) = name(i); i = next; if (n.isNotEmpty()) current = current.flatMap { member(it, n) } }
            }
        }
        return current.filter { it != JSONObject.NULL }
    }

    private fun applyJsonBracket(n: Any, inner: String, children: (Any) -> List<Any>, member: (Any, String) -> List<Any>): List<Any> = when {
        inner == "*" -> children(n)
        inner.startsWith("?(") && inner.endsWith(")") -> {
            val expr = inner.substring(2, inner.length - 1).trim()
            children(n).filter { evalJsonFilter(it, expr) }
        }
        inner.startsWith("'") || inner.startsWith("\"") -> inner.split(',').flatMap { member(n, it.trim().trim('\'', '"')) }
        n is JSONArray -> pick(children(n), inner)
        n is JSONObject -> inner.split(',').flatMap { member(n, it.trim().trim('\'', '"')) }
        else -> emptyList()
    }

    private fun evalJsonFilter(item: Any, expr: String): Boolean {
        // Support top-level `||` then `&&`
        for (orBranch in expr.split("||")) {
            val allTrue = orBranch.split("&&").all { clause ->
                val e = clause.trim()
                val op = listOf("==", "!=", "<=", ">=", "<", ">", "=~").firstOrNull { e.contains(it) }
                if (op == null) {
                    val v = jsonNodes(item, "$" + e.removePrefix("@")).firstOrNull()
                    v != null && v != false && v != JSONObject.NULL && v.toString().isNotEmpty()
                } else {
                    val idx = e.indexOf(op)
                    val lhsPath = "$" + e.substring(0, idx).trim().removePrefix("@")
                    val rhsRaw = e.substring(idx + op.length).trim().trim('\'', '"')
                    val l = jsonNodes(item, lhsPath).firstOrNull()?.toString().orEmpty()
                    val ln = l.toDoubleOrNull(); val rn = rhsRaw.toDoubleOrNull()
                    when (op) {
                        "==" -> l == rhsRaw
                        "!=" -> l != rhsRaw
                        "=~" -> runCatching { Regex(rhsRaw.trim('/')).containsMatchIn(l) }.getOrDefault(false)
                        "<" -> (ln ?: 0.0) < (rn ?: 0.0)
                        ">" -> (ln ?: 0.0) > (rn ?: 0.0)
                        "<=" -> (ln ?: 0.0) <= (rn ?: 0.0)
                        else -> (ln ?: 0.0) >= (rn ?: 0.0)
                    }
                }
            }
            if (allTrue) return true
        }
        return false
    }

    private fun jsonTemplate(content: Any, rule: String) = Regex("\\{(\\$\\.[^{}]+)\\}").replace(rule) { m -> jsonNodes(content, m.groupValues[1]).joinToString(",") }

    internal fun splitIndex(seg: String): Pair<String, String?> {
        val body = seg.trim()
        if (body.endsWith("]")) {
            val open = body.lastIndexOf('[')
            val inner = if (open >= 0) body.substring(open + 1, body.length - 1) else ""
            if (inner.isNotBlank() && inner.all { it in "0123456789-:,! " }) return body.substring(0, open) to inner.trim()
        }
        var i = body.length
        while (i > 0 && body[i - 1] in "0123456789-:, ") i--
        if (i == body.length || i <= 1 || body.substring(i).none { it.isDigit() }) return body to null
        val mark = body[i - 1]
        if (mark != '.' && mark != '!') return body to null
        return body.substring(0, i - 1) to ((if (mark == '!') "!" else "") + body.substring(i).trim())
    }

    internal fun <T> pick(items: List<T>, spec: String?): List<T> {
        var s = spec?.trim().orEmpty(); if (s.isEmpty()) return items
        val exclude = s.startsWith("!"); if (exclude) s = s.substring(1)
        val n = items.size; val idx = arrayListOf<Int>()
        for (part in s.split(',')) {
            val p = part.split(':').map { it.trim().toIntOrNull() }
            if (p.size >= 2) {
                var a = p[0] ?: 0; var b = p[1] ?: (n - 1)
                if (a < 0) a += n; if (b < 0) b += n
                val lo = maxOf(0, minOf(a, b)); val hi = minOf(n - 1, maxOf(a, b))
                if (lo <= hi) idx += if (a <= b) (lo..hi).toList() else (hi downTo lo).toList()
            } else p[0]?.let { idx += if (it < 0) n + it else it }
        }
        val valid = idx.filter { it in 0 until n }
        return if (exclude) items.filterIndexed { i, _ -> i !in valid.toSet() } else valid.map { items[it] }
    }

    private fun select(root: Element, rule: String): List<Element> {
        if (rule.isBlank()) return listOf(root)
        var current = listOf(root)
        val cleanRule = rule.removePrefix("@@").removePrefix("@css:").removePrefix("@CSS:")
        for (part in splitAt(cleanRule)) {
            val (selector, index) = splitIndex(part)
            current = current.flatMap { el ->
                val found: List<Element> = when {
                    selector == "children" -> el.children().toList()
                    selector.startsWith("class.") -> selector.removePrefix("class.").trim().split(Regex("\\s+")).let { want -> el.allElements.filter { e -> want.all { e.hasClass(it) } } }
                    selector.startsWith("id.") -> el.allElements.filter { it.id() == selector.removePrefix("id.") }
                    selector.startsWith("tag.") -> el.getElementsByTag(selector.removePrefix("tag.")).toList()
                    selector.startsWith("text.") -> el.getElementsContainingOwnText(selector.removePrefix("text.")).toList()
                    else -> el.select(selector).toList()
                }
                pick(found, index)
            }
        }
        return current
    }

    private fun splitAt(rule: String): List<String> {
        val out = arrayListOf<String>(); val cur = StringBuilder(); var depth = 0; var quote: Char? = null
        for (c in rule) {
            if (quote != null) { cur.append(c); if (c == quote) quote = null; continue }
            if (c == '\'' || c == '"') { quote = c; cur.append(c); continue }
            if (c == '[' || c == '(') depth++ else if (c == ']' || c == ')') depth--
            if (c == '@' && depth == 0) { out += cur.toString().trim(); cur.clear() } else cur.append(c)
        }
        out += cur.toString().trim()
        return out.filter { it.isNotEmpty() }
    }

    private fun splitTop(rule: String): Pair<List<String>, String> {
        for (op in listOf("&&", "||", "%%")) {
            val parts = arrayListOf<String>(); val cur = StringBuilder(); var depth = 0; var quote: Char? = null; var i = 0
            while (i < rule.length) {
                val c = rule[i]
                if (quote != null) { cur.append(c); if (c == quote) quote = null; i++; continue }
                if (c == '\'' || c == '"') quote = c
                if (c in "[({") depth++ else if (c in "])}") depth--
                if (depth == 0 && rule.startsWith(op, i)) { parts += cur.toString(); cur.clear(); i += 2; continue }
                cur.append(c); i++
            }
            parts += cur.toString()
            if (parts.size > 1) return parts.map { it.trim() }.filter { it.isNotEmpty() } to op
        }
        return listOf(rule) to ""
    }

    internal fun jsSegments(rule: String): List<Pair<Boolean, String>> {
        val out = arrayListOf<Pair<Boolean, String>>(); var rest = rule
        while (rest.isNotEmpty()) {
            val tag = rest.indexOf("<js>", ignoreCase = true); val at = rest.indexOf("@js:", ignoreCase = true)
            val i = listOf(tag, at).filter { it >= 0 }.minOrNull()
            if (i == null) { rest.trim().takeIf { it.isNotEmpty() }?.let { out += false to it }; break }
            rest.substring(0, i).trim().takeIf { it.isNotEmpty() }?.let { out += false to it }
            if (i == tag) {
                val close = rest.indexOf("</js>", i, ignoreCase = true)
                out += true to (if (close < 0) rest.substring(i + 4) else rest.substring(i + 4, close))
                rest = if (close < 0) "" else rest.substring(close + 5)
            } else { out += true to rest.substring(i + 4); rest = "" }
        }
        return out
    }

    internal fun nodes(content: Any, raw0: String, source: NovelSource, base: String, key: String = "", page: Int = 1): List<Any> {
        val raw = applyGetVars(raw0.trim().removePrefix("+"), source)
        val segments = jsSegments(raw.removePrefix("-"))
        if (segments.any { it.first }) {
            var cur: Any? = content
            for ((js, part) in segments) {
                cur = if (js) {
                    val input: Any? = if (cur is List<*> && cur.all { it is Element }) cur else if (cur is List<*>) JSONArray(cur.map { if (it is Element) it.outerHtml() else it }) else cur?.toString()
                    val value = NovelScript(source, base, key, page).also { it.srcText = srcOf(content) }.eval(part, input)
                    if (value is String && value.trimStart().startsWith('[')) runCatching { JSONArray(value) }.getOrDefault(value) else value
                } else when (val c = cur) {
                    is List<*> -> c.filterNotNull().flatMap { nodes(it, part, source, base, key, page) }
                    is JSONArray -> (0 until c.length()).flatMap { val v = c.get(it); nodes(if (v is String) document(v) else v, part, source, base, key, page) }
                    is String -> nodes(document(c), part, source, base, key, page)
                    null -> emptyList()
                    else -> nodes(c, part, source, base, key, page)
                }
            }
            val list: List<Any> = when (val c = cur) {
                is List<*> -> c.filterNotNull()
                is JSONArray -> (0 until c.length()).map { val v = c.get(it); if (v is String) item(v) else v }
                null -> emptyList()
                else -> listOf(c)
            }
            return if (raw.startsWith('-')) list.reversed() else list
        }
        val reverse = raw.startsWith('-'); val rule = raw.removePrefix("-")
        fun single(r0: String): List<Any> {
            val r = r0.trim()
            if (r.startsWith(":")) {
                val pattern = r.substring(1)
                val regex = Regex(pattern)
                val text = if (content is Element) content.outerHtml() else content.toString()
                return regex.findAll(text).map { m -> LegadoRegexGroups(m.groupValues) }.toList()
            }
            if (r.startsWith("@@")) {
                val root = content as? Element ?: Jsoup.parse(content.toString())
                return select(root, r.substring(2))
            }
            if (r.startsWith("@css:", true)) {
                val root = content as? Element ?: Jsoup.parse(content.toString())
                val parts = splitAt(r.substring(5))
                val sel = if (parts.size > 1 && parts.last().matches(Regex("^[A-Za-z][\\w\\-:]*$"))) parts.dropLast(1).joinToString("@") else r.substring(5)
                return root.select(sel).toList()
            }
            if (r.startsWith('$') || r.startsWith("@json:", true) || (content is JSONObject || content is JSONArray)) {
                return jsonNodes(if (content is String) document(content) else content, r).flatMap { if (it is JSONArray) (0 until it.length()).map { n -> it.get(n) } else listOf(it) }
            }
            val root = content as? Element ?: Jsoup.parse(content.toString())
            if (r.startsWith("//") || r.startsWith("/") || r.startsWith("@xpath:", true)) {
                return root.selectXpath(scopedXPath(content, r.replace(Regex("^@xpath:", RegexOption.IGNORE_CASE), ""))).toList()
            }
            return select(root, r)
        }
        val result = splitTop(rule).let { (parts, op) ->
            when (op) {
                "||" -> parts.asSequence().map { single(it) }.firstOrNull { it.isNotEmpty() } ?: emptyList()
                "&&" -> parts.flatMap { single(it) }
                "%%" -> parts.map { single(it) }.let { lists -> (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } } }
                else -> single(rule)
            }
        }
        return if (reverse) result.reversed() else result
    }

    private fun applyGetVars(raw: String, source: NovelSource): String {
        if (!raw.contains("@get:{")) return raw
        return Regex("@get:\\{([^}]+)\\}").replace(raw) { m -> NovelScript.getVariable(source.id, m.groupValues[1].trim()) }
    }

    internal fun ruleValue(content: Any, raw0: String, source: NovelSource, base: String, key: String = "", page: Int = 1): String {
        if (raw0.isEmpty()) return ""
        val pureGet = Regex("^@get:\\{([^}]+)\\}$").matchEntire(raw0.trim())
        if (pureGet != null) return NovelScript.getVariable(source.id, pureGet.groupValues[1].trim())
        val put = Regex("@put:(\\{[^}]*\\})").find(raw0)
        if (put != null) {
            val vars = JSONObject(put.groupValues[1])
            for (k in vars.keys()) NovelScript.setVariable(source.id, k, ruleValue(content, vars.getString(k), source, base, key, page))
            return ruleValue(content, raw0.removeRange(put.range), source, base, key, page)
        }
        val raw = applyGetVars(raw0, source)
        val jsAt = raw.indexOf("@js:", ignoreCase = true).takeIf { it >= 0 } ?: raw.indexOf("<js>", ignoreCase = true)
        if (jsAt >= 0) {
            val prefix = raw.substring(0, jsAt)
            val input: Any = if (prefix.isBlank()) (if (content is JSONObject || content is JSONArray) content else if (content is LegadoRegexGroups) JSONArray(content.groups) else content.toString())
            else ruleValue(content, prefix, source, base, key, page)
            val code = Regex("\\{\\{(.*?)\\}\\}", RegexOption.DOT_MATCHES_ALL).replace(script(raw.substring(jsAt))) { m ->
                ruleValue(content, m.groupValues[1], source, base, key, page).replace("\\", "\\\\").replace("'", "\\'").replace("\"", "\\\"").replace("\n", "\\n")
            }
            return NovelScript(source, base, key, page).also { it.srcText = srcOf(content) }.eval(code, input)?.toString().orEmpty()
        }
        if (raw.contains("{{")) return Regex("\\{\\{(.*?)\\}\\}", RegexOption.DOT_MATCHES_ALL).replace(raw) { m ->
            val expr = m.groupValues[1]
            if (expr.startsWith('$') || expr.startsWith('@') || expr.startsWith("//")) ruleValue(content, expr, source, base, key, page)
            else NovelScript(source, base, key, page).also { it.srcText = srcOf(content) }.eval(expr, content.toString())?.toString().orEmpty()
        }
        val (topParts, topOp) = splitTop(raw)
        if (topOp == "||") return topParts.asSequence().map { ruleValue(content, it, source, base, key, page) }.firstOrNull { it.isNotBlank() }.orEmpty()
        if (topOp == "&&") return topParts.map { ruleValue(content, it, source, base, key, page) }.filter { it.isNotBlank() }.joinToString("\n")
        if (topOp == "%%") {
            val lists = topParts.map { ruleValue(content, it, source, base, key, page).lines().filter { l -> l.isNotEmpty() } }
            return (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }.joinToString("\n")
        }

        val parts = raw.split("##")
        val rule = parts[0].trim()
        var text = when {
            content is LegadoRegexGroups -> {
                var out = rule
                for (i in content.groups.indices.reversed()) out = out.replace("$$i", content.groups[i])
                out
            }
            rule.startsWith(":") -> {
                val regex = Regex(rule.substring(1))
                val s = if (content is Element) content.outerHtml() else content.toString()
                regex.findAll(s).map { it.value }.joinToString("\n")
            }
            rule.contains("{$.") && (content is JSONObject || content is JSONArray || content is String) ->
                jsonTemplate(if (content is String) document(content) else content, rule)
            rule.startsWith('$') || rule.startsWith("@json:", true) || content is JSONObject || content is JSONArray ->
                jsonNodes(if (content is String) document(content) else content, rule).joinToString("\n")
            rule.startsWith("http://") || rule.startsWith("https://") -> rule
            rule.startsWith('/') || rule.startsWith("@xpath:", true) -> {
                val root = content as? Element ?: Jsoup.parse(content.toString())
                val w3c = org.jsoup.helper.W3CDom().namespaceAware(false); val doc = w3c.fromJsoup(root)
                val xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath()
                val item = root !is org.jsoup.nodes.Document
                val expr = scopedXPath(root, rule.replace(Regex("^@xpath:", RegexOption.IGNORE_CASE), ""))
                runCatching {
                    val ns = xpath.evaluate(expr, if (item) w3c.contextNode(doc) else doc, javax.xml.xpath.XPathConstants.NODESET) as org.w3c.dom.NodeList
                    (0 until ns.length).joinToString("\n") { ns.item(it).textContent }
                }.getOrElse {
                    xpath.evaluate(expr, if (item) w3c.contextNode(doc) else doc, javax.xml.xpath.XPathConstants.STRING)?.toString().orEmpty()
                }
            }
            rule.startsWith("@css:", true) -> {
                val body = rule.substring(5).trim()
                val segs = splitAt(body)
                val attr = if (segs.size > 1 && segs.last().matches(Regex("^[A-Za-z][\\w\\-:]*$"))) segs.last() else "text"
                val sel = if (segs.size > 1 && attr == segs.last()) segs.dropLast(1).joinToString("@") else body
                val root = content as? Element ?: Jsoup.parse(content.toString())
                extractAttr(root.select(sel).toList(), attr)
            }
            rule in listOf("text", "ownText", "textNodes", "html", "all", "href", "src", "value", "content", "title", "alt") -> {
                val root = content as? Element ?: Jsoup.parse(content.toString())
                extractAttr(listOf(root), rule)
            }
            else -> {
                val cleaned = rule.removePrefix("@@")
                val segs = splitAt(cleaned)
                val root = content as? Element ?: Jsoup.parse(content.toString())
                if (cleaned.startsWith("@") && segs.size == 1) {
                    extractAttr(listOf(root), segs[0])
                } else if (segs.size > 1) {
                    val attr = segs.last()
                    val sel = segs.dropLast(1).joinToString("@")
                    extractAttr(select(root, sel), attr)
                } else {
                    extractAttr(select(root, cleaned), "text")
                }
            }
        }
        if (parts.size >= 2) {
            val regex = Regex(parts[1]); val replacement = parts.getOrElse(2) { "" }
            text = if (raw.endsWith("###")) regex.find(text)?.let { regex.replace(it.value, replacement) }.orEmpty() else regex.replace(text, replacement)
        }
        return text.trim()
    }

    private fun extractAttr(elements: List<Element>, attr0: String): String {
        val attr = attr0.removePrefix("abs:")
        return elements.mapNotNull { el ->
            when (attr) {
                "text" -> el.text()
                "ownText" -> el.ownText()
                "textNodes" -> el.textNodes().map { it.text().trim() }.filter { it.isNotEmpty() }.joinToString("\n")
                "html" -> el.html().replace(Regex("(?is)<(script|style)[\\s\\S]*?</\\1>"), "")
                "all" -> el.outerHtml()
                else -> el.attr(attr)
            }.takeIf { it.isNotEmpty() }
        }.joinToString("\n")
    }

    internal fun document(text: String): Any = when {
        text.trimStart().startsWith('{') -> runCatching { JSONObject(text) }.getOrDefault(text)
        text.trimStart().startsWith('[') -> runCatching { JSONArray(text) }.getOrDefault(text)
        Regex("<[A-Za-z!/]").containsMatchIn(text) -> Jsoup.parse(text)
        else -> text
    }

    private fun scopedXPath(content: Any, rule: String) = if (content is Element && content !is org.jsoup.nodes.Document && rule.startsWith("/")) ".$rule" else rule

    internal fun srcOf(content: Any?): String? = when (content) {
        is org.jsoup.nodes.Document -> null
        is Element -> content.outerHtml()
        is LegadoRegexGroups -> content.groups.firstOrNull()
        is JSONObject, is JSONArray, is String -> content.toString()
        else -> null
    }

    private fun item(v: String): Any {
        val t = v.trim()
        if (t.startsWith("<") && !t.startsWith("<html", true) && !t.startsWith("<!", true)) Jsoup.parseBodyFragment(t).body().children().singleOrNull()?.let { return it }
        return document(v)
    }
}
