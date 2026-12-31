package com.iduanju.jiebudiao

private val sensitiveField = Regex("""(?i)\b(authorization|cookie|set-cookie|password|access_token|refresh_token|token|api[_-]?key|fingerprint)["']?\s*[:=]\s*[^\r\n]*""")
private val address = Regex("""(?i)\b(?:https?|content|file)://[^\s]+""")

internal fun diagnosticText(text: String): String =
    sensitiveField.replace(address.replace(text, "[地址]")) { "${it.groupValues[1]}=[已隐藏]" }
