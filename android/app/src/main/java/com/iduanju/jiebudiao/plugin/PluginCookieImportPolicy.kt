package com.iduanju.jiebudiao.plugin

import com.iduanju.jiebudiao.core.plugin.DomainRule
import org.json.JSONArray

/** Fail-closed policy for cookies captured from Android's process-shared WebView profile. */
internal object PluginCookieImportPolicy {
    // WebView CookieManager.getInstance() is global; creating another WebView does not isolate it.
    const val HAS_ISOLATED_PLUGIN_WEBVIEW_PROFILE = false

    fun cookieAuthorizationRules(cookieDomains: List<String>, httpDomains: List<String>, extraDomains: List<String>): List<String> =
        (cookieDomains.ifEmpty { httpDomains } + extraDomains).distinct()

    fun importSharedWebViewCookies(import: () -> Unit): Boolean {
        if (!HAS_ISOLATED_PLUGIN_WEBVIEW_PROFILE) return false
        import()
        return true
    }

    /** Host-only/manual cookie import is allowed only for a host covered by the declared rules. */
    fun allowsHostCookie(rules: List<String>, rawHost: String): Boolean {
        val host = rawHost.trim().lowercase().trimStart('.')
        if (host.isEmpty()) return false
        return rules.any { DomainRule.parse(it)?.matches(host) == true }
    }

    fun allowsProfileCookieUrl(rules: List<String>, rawUrl: String): Boolean {
        val url = runCatching { java.net.URI(rawUrl) }.getOrNull() ?: return false
        return url.scheme.equals("https", ignoreCase = true) &&
            !url.host.isNullOrBlank() && allowsHostCookie(rules, url.host)
    }

    fun isValidLoginUrl(rawUrl: String): Boolean {
        val url = runCatching { java.net.URI(rawUrl) }.getOrNull() ?: return false
        return (url.scheme.equals("https", true) || url.scheme.equals("http", true)) &&
            !url.host.isNullOrBlank() && url.userInfo == null
    }

    /** Login navigation may use the declared login origin plus declared cookie/http domains only. */
    fun allowsLoginNavigation(rules: List<String>, loginUrl: String, targetUrl: String): Boolean {
        val login = runCatching { java.net.URI(loginUrl) }.getOrNull() ?: return false
        val target = runCatching { java.net.URI(targetUrl) }.getOrNull() ?: return false
        if (!login.scheme.equals("https", true) && !login.scheme.equals("http", true)) return false
        if (!target.scheme.equals("https", true) && !target.scheme.equals("http", true)) return false
        val loginHost = login.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
        val targetHost = target.host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
        return targetHost == loginHost || allowsHostCookie(rules, targetHost)
    }

    /** Cookie-Editor omits domain for host-only cookies; bind those to the authorized login host. */
    fun filterCookieEditorCookies(
        input: JSONArray,
        fallbackHost: String,
        allowsDomain: (String) -> Boolean,
        allowsWildcardDomain: (String) -> Boolean = { false },
        nowMs: Long = System.currentTimeMillis(),
    ): JSONArray {
        val filtered = JSONArray()
        if (fallbackHost.isBlank()) return filtered
        for (i in 0 until input.length()) {
            val item = input.optJSONObject(i) ?: continue
            val expiryKey = when {
                item.has("expirationDate") -> "expirationDate"
                item.has("expires") -> "expires"
                else -> null
            }
            val expiresMs = if (expiryKey != null) {
                val rawExpiry = item.opt(expiryKey)
                val expiry = (rawExpiry as? Number)?.toDouble() ?: continue
                if (!expiry.isFinite()) continue
                val millis = if (expiry > 1e12) expiry else expiry * 1000.0
                if (!millis.isFinite() || millis < -9_223_372_036_854_775_808.0 || millis >= 9_223_372_036_854_775_808.0) continue
                millis.toLong().takeIf { it > nowMs } ?: continue
            } else {
                null
            }
            val domain = item.optString("domain").trim()
            if (domain.isEmpty()) {
                val cookie = org.json.JSONObject(item.toString()).put("domain", fallbackHost).put("hostOnly", true)
                if (expiresMs != null) cookie.put("expiresMs", expiresMs)
                filtered.put(cookie)
            } else if (allowsDomain(domain)) {
                // A leading dot denotes a domain cookie and may reach subdomains.
                // Only retain that expansion when the manifest explicitly uses a
                // wildcard rule; exact declarations must remain host-only.
                val host = domain.trimStart('.').lowercase()
                val wildcardAllowed = domain.startsWith(".") && allowsWildcardDomain(host)
                if (!domain.startsWith(".") || wildcardAllowed) {
                    val cookie = org.json.JSONObject(item.toString()).put("hostOnly", !domain.startsWith("."))
                    if (expiresMs != null) cookie.put("expiresMs", expiresMs)
                    filtered.put(cookie)
                }
            }
        }
        return filtered
    }
}
