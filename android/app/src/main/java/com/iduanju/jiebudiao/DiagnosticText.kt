package com.iduanju.jiebudiao

private val sensitiveField = Regex("""(?i)(?<![a-z0-9])(authorization|cookie|set-cookie|password|passwd|(?:(?:access|refresh|id|csrf|auth)[_-]?)?token|api[_-]?key|client[_-]?secret|session[_-]?id|fingerprint|密码|令牌)["']?[ \t]*[:=：][^\r\n]*""")
private val bearer = Regex("""(?i)\bbearer[ \t]+[^\s,;]+""")
private val address = Regex("""(?i)\b(?:https?|wss?|content|file)://[^\s]+""")

internal fun diagnosticText(text: String): String =
    sensitiveField.replace(bearer.replace(address.replace(text, "[地址]"), "Bearer [已隐藏]")) { "${it.groupValues[1]}=[已隐藏]" }
