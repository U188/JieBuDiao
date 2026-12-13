package com.iduanju.jiebudiao.core.plugin

import com.iduanju.jiebudiao.core.util.Base64Codec
import com.iduanju.jiebudiao.core.util.NetGuard
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.net.URI
import java.nio.charset.Charset
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.GZIPInputStream
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Host side of idj1 (iOS PluginHostContext + PluginNet + PluginHTML + PluginCrypto), engine-agnostic:
 * the JS engine calls `__host(name, argsJSON)` → [handle] → JSON string (or throws [PluginException]).
 * Network: allow-listed domains only, http/https on 80/443, no IP literals / private ranges (except a manifest-declared
 * endpoint the user authorized individually), every redirect hop checked,
 * cookies from the plugin's own jar, ≤60 requests per call, ≤120 per minute, ≤20 MB bodies.
 */
class PluginHost(
    val manifest: PluginManifest,
    private val dir: File,
    private val settings: Map<String, String> = emptyMap(),
    extraDomains: List<String> = emptyList(),
    private val secrets: (String) -> String? = { null },
    val log: (String) -> Unit = {},
    grantedEndpoints: Set<String> = emptySet(),
    @Volatile var onEndpointPermissionRequired: ((PluginEndpoint) -> Boolean)? = null,
) {
    val id get() = manifest.id
    // Canonical `scheme://ip:port` strings the user has authorized for this instance;
    // seeded from persisted grants, extended when the consent prompt approves one.
    private val grantedEndpointSet = HashSet(grantedEndpoints)
    private val extraDomainsSet = LinkedHashSet(extraDomains.mapNotNull { DomainRule.parse(it)?.text })
    @Volatile private var policy = DomainPolicy(manifest.httpDomains + extraDomainsSet)
    @Volatile private var mediaPolicy = DomainPolicy(manifest.mediaDomains + manifest.httpDomains + extraDomainsSet)
    private val cookiesFile = File(dir, "cookies.json")
    private val cookies = HashMap<String, MutableList<Cookie>>()
    private val pendingExtraCookies = ThreadLocal<Map<String, String>?>()
    private val jar = object : CookieJar {
        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(cookies) {
            val now = System.currentTimeMillis()
            val matched = cookies.values.flatten().filter { it.matches(url) && it.expiresAt > now }.toMutableList()
            val seen = matched.mapTo(HashSet()) { it.name }
            if (manifest.cookieShare.isNotEmpty() && url.isHttps) {
                val targetHost = url.host.lowercase()
                for (rule in manifest.cookieShare) {
                    val toHit = rule.to.any { DomainRule.parse(it)?.matches(targetHost) == true }
                    val fromRule = DomainRule.parse(rule.from)
                    if (!toHit || fromRule == null) continue
                    val fromHost = rule.from.lowercase().removePrefix("*.")
                    val names = rule.names.toSet()
                    for (c in cookies.values.flatten()) {
                        if (c.expiresAt <= now) continue
                        if (c.name !in names || c.name in seen) continue
                        val cHost = c.domain.lowercase().trimStart('.')
                        val parentMatch = !c.hostOnly && cHost.isNotEmpty() && (fromHost == cHost || fromHost.endsWith(".$cHost"))
                        if (fromRule.matches(cHost) || parentMatch) {
                            matched.add(c)
                            seen.add(c.name)
                        }
                    }
                }
            }
            val extra = pendingExtraCookies.get()
            if (!extra.isNullOrEmpty()) {
                for ((k, v) in extra.entries.sortedBy { it.key }) {
                    if (k in seen) continue
                    runCatching {
                        Cookie.Builder().name(k).value(v).domain(url.host).path("/").build()
                    }.getOrNull()?.let {
                        matched.add(it)
                        seen.add(k)
                    }
                }
            }
            matched
        }
        override fun saveFromResponse(url: HttpUrl, incoming: List<Cookie>) {
            synchronized(this@PluginHost.cookies) {
                val now = System.currentTimeMillis()
                for (c in incoming) {
                    val l = this@PluginHost.cookies.getOrPut(c.domain.lowercase()) { ArrayList() }
                    l.removeAll { it.name == c.name && it.path == c.path }
                    if (c.expiresAt > now) l.add(c)
                }
                persistCookiesLocked()
            }
        }
    }
    // Connection-layer DNS guard, the actual interception point behind check()'s
    // pre-check: OkHttp resolves again when dialing, so a rebinding answer that
    // slipped past the pre-check (or turned private between check and connect)
    // must never be dialable. Only the system resolution result is filtered —
    // no extra resolution — through NetGuard's shared batch helper: whenever
    // a usable public or fake-exempt address exists the blocked companions
    // are dropped and only the usable addresses are dialed; only a batch
    // with no usable address at all (all blocked) throws
    // UnknownHostException carrying the host and every resolved address.
    // Literal hosts are not relaxed: the helper blocks blocked literals itself,
    // and a user-granted endpoint is a strict public IPv4, so it stays usable.
    private val guardedDns = object : Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val filtered = NetGuard.filterUsableAddresses(hostname, all)
            val detail = filtered.blockedDetail
            if (detail != null || filtered.usable.isEmpty()) {
                val text = detail?.let { blockedDetailText(it) }
                    ?: "$hostname -> [${all.joinToString(", ") { it.hostAddress ?: "" }}]"
                throw java.net.UnknownHostException("$hostname 解析到本机/内网地址，已拦截：$text")
            }
            return filtered.usable
        }
    }
    // The non-direct clients may dial through the system HTTP proxy, and
    // Dns.lookup cannot tell the proxy host from the target host: with a
    // loopback/LAN proxy (e.g. 127.0.0.1:7890) the strict guard above would
    // block the proxy itself and fail every plugin request as an internal
    // address. So these clients exempt only proxy resolution and keep the
    // strict guard for everything else (no-proxy and proxy-bypassed targets
    // stay rebinding-checked at connect time). A blocked IP-literal lookup
    // here can only be the proxy: check() already rejects target IP literals
    // except a user-granted public endpoint, which passes the guard anyway.
    // A named proxy host is exempt only when it matches the configured proxy
    // (system properties or the default ProxySelector); the direct clients
    // below keep the strict guard with no exemption.
    private fun normalizedHost(host: String): String =
        host.trim().lowercase().removeSurrounding("[", "]").removeSuffix(".")

    private fun isProxyHostLookup(hostname: String): Boolean {
        val host = normalizedHost(hostname)
        if (host.isEmpty()) return false
        if (NetGuard.isIPLiteral(host)) return true
        val propertyKeys = listOf("http.proxyHost", "https.proxyHost", "ftp.proxyHost", "socksProxyHost")
        if (propertyKeys.any { key -> System.getProperty(key)?.let { normalizedHost(it) } == host }) return true
        val selector = runCatching { java.net.ProxySelector.getDefault() }.getOrNull() ?: return false
        val probes = listOf(
            "http://proxy-probe.invalid/", "https://proxy-probe.invalid/",
            "http://example.com/", "https://example.com/",
        )
        return probes.any { probe ->
            runCatching {
                selector.select(java.net.URI(probe)).any { proxy ->
                    val address = proxy.address() as? java.net.InetSocketAddress
                    address != null && normalizedHost(address.hostString.orEmpty()) == host
                }
            }.getOrDefault(false)
        }
    }

    private val proxyAwareDns = object : Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> =
            if (isProxyHostLookup(hostname)) Dns.SYSTEM.lookup(hostname) else guardedDns.lookup(hostname)
    }
    private val baseHttp = OkHttpClient.Builder().cookieJar(jar).dns(proxyAwareDns).followRedirects(false).followSslRedirects(false).build()
    private val directHttp = baseHttp.newBuilder().dns(guardedDns).proxy(java.net.Proxy.NO_PROXY).build()
    private val tlsHttp by lazy { PluginTls.clientFrom(baseHttp).newBuilder().dns(proxyAwareDns).build() }
    private val tlsDirectHttp by lazy { tlsHttp.newBuilder().dns(guardedDns).proxy(java.net.Proxy.NO_PROXY).build() }

    private fun httpClientFor(url: HttpUrl, direct: Boolean): OkHttpClient = when {
        PluginTls.appliesTo(url) -> if (direct) tlsDirectHttp else tlsHttp
        else -> if (direct) directHttp else baseHttp
    }

    private var requestsThisCall = 0
    // Two-phase ECDH: handle -> (ephemeral private key, expiry). The private key never
    // leaves the host; a handle is consumed by a successful derive (see ecdhDerive).
    private val ecdhHandles = LinkedHashMap<String, Pair<PrivateKey, Long>>()
    private val window = ArrayDeque<Long>()
    private val html = HashMap<Int, Element>()
    private var nextNode = 1
    private val kv: JSONObject = try { JSONObject(File(dir, "storage.json").readText()) } catch (_: Exception) { JSONObject() }
    @Volatile var learnedUA: String? = null
    /** Optional interactive user-verification hook (opens visible WebView so the user can complete verification). */
    @Volatile var onVerifyRequired: ((String) -> Boolean)? = null
    /** Optional interactive domain-consent hook when a plugin accesses an undeclared public domain (#79). */
    @Volatile var onDomainPermissionRequired: ((String) -> Boolean)? = null
    /** Test hook: request → (status, headers, body). */
    @Volatile var fixture: ((String, String) -> Triple<Int, Map<String, String>, ByteArray>?)? = null

    fun currentExtraDomains(): List<String> = synchronized(extraDomainsSet) { extraDomainsSet.toList() }
    fun currentMediaPolicy(): DomainPolicy = mediaPolicy

    fun addExtraDomain(rule: String): Boolean {
        val parsed = DomainRule.parse(rule) ?: return false
        synchronized(extraDomainsSet) {
            if (extraDomainsSet.add(parsed.text)) {
                policy = DomainPolicy(manifest.httpDomains + extraDomainsSet)
                mediaPolicy = DomainPolicy(manifest.mediaDomains + manifest.httpDomains + extraDomainsSet)
            }
        }
        return true
    }

    // Outcome of the pre-prompt domain gate, so check() can tell a resolution
    // block (with its diagnostic detail) apart from a plain unauthorized domain
    // instead of collapsing both into 域名未授权.
    private sealed interface HttpDomainGate {
        data class Allowed(val dnsChecked: Boolean) : HttpDomainGate
        object Unauthorized : HttpDomainGate
        data class Blocked(val detail: String) : HttpDomainGate
    }

    // NetGuard detail is "host=<host> addrs=[<addr>, ...]"; render it in the
    // "<host> -> [<addr>, ...]" shape used in logs and permission errors.
    private fun blockedDetailText(detail: String): String =
        detail.removePrefix("host=").replaceFirst(" addrs=", " -> ")

    private fun resolveBlockedPerm(host: String, detail: String) =
        perm("$host 解析到本机/内网地址，已拦截：${blockedDetailText(detail)}")

    private fun ensureHttpDomainGate(rawHost: String, skipDns: Boolean): HttpDomainGate {
        val host = rawHost.lowercase().trim()
        if (host.isEmpty() || NetGuard.isIPLiteral(host)) return HttpDomainGate.Unauthorized
        if (policy.allows(host)) return HttpDomainGate.Allowed(dnsChecked = false)
        if (DomainRule.parse(host)?.wildcard != false) return HttpDomainGate.Unauthorized
        if (!skipDns) {
            // Silent pre-prompt rejection must still leave its reason in the log:
            // host + resolved addresses, not a bare unauthorized-domain failure.
            NetGuard.resolvesBlockedDetail(host)?.let { detail ->
                log("✕ 域名授权前解析拦截：${blockedDetailText(detail)}")
                return HttpDomainGate.Blocked(detail)
            }
        }
        val handler = onDomainPermissionRequired ?: return HttpDomainGate.Unauthorized
        return if (handler(host) && policy.allows(host)) HttpDomainGate.Allowed(dnsChecked = !skipDns) else HttpDomainGate.Unauthorized
    }

    fun ensureHttpDomainAllowed(rawHost: String, skipDns: Boolean = fixture != null): Boolean =
        ensureHttpDomainGate(rawHost, skipDns) is HttpDomainGate.Allowed

    // ---- controlled endpoints: the single gate every path shares ----
    // A URL is an endpoint candidate only on an exact canonical
    // scheme://publicIPv4:port match against a manifest declaration
    // (permissions.endpoints). Declaration alone is not authorization: the
    // canonical string must also be in the user-granted set (seeded from
    // persisted grants, extended by the consent prompt). The strict public
    // IPv4 check runs again at decision time, so a tampered grant record or a
    // private/reserved declaration can never pass even if it was persisted as
    // granted. Undeclared targets never prompt.
    private fun declaredEndpoint(url: HttpUrl): PluginEndpoint? {
        if (url.scheme != "https" && url.scheme != "http") return null
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val host = url.host.lowercase()
        if (!PluginEndpoint.isStrictPublicIPv4(host)) return null
        val endpoint = manifest.endpoints.firstOrNull { it.canonical == "${url.scheme}://$host:${url.port}" }
            ?: return null
        // Re-validate the declaration itself, not just the URL spelling.
        if (endpoint.scheme.lowercase() != url.scheme || endpoint.host != host || endpoint.port != url.port) return null
        if (!PluginEndpoint.isStrictPublicIPv4(endpoint.host)) return null
        return endpoint
    }

    private fun isGrantedEndpoint(url: HttpUrl): Boolean {
        val endpoint = declaredEndpoint(url) ?: return false
        return synchronized(grantedEndpointSet) { endpoint.canonical in grantedEndpointSet }
    }

    /** True only for a declared endpoint the user has already authorized (exact scheme+IPv4+port, no userinfo). Never prompts. */
    fun isGrantedEndpoint(rawUrl: String): Boolean {
        val url = rawUrl.trim().toHttpUrlOrNull() ?: return false
        return isGrantedEndpoint(url)
    }

    private fun ensureEndpointAllowed(url: HttpUrl, promptIfBlocked: Boolean): Boolean {
        val endpoint = declaredEndpoint(url) ?: return false
        if (isGrantedEndpoint(url)) return true
        if (!promptIfBlocked) return false
        val handler = onEndpointPermissionRequired ?: return false
        if (!handler(endpoint)) return false
        synchronized(grantedEndpointSet) { grantedEndpointSet.add(endpoint.canonical) }
        return isGrantedEndpoint(url)
    }

    /**
     * Endpoint gate with consent: already-granted endpoints pass silently; a
     * declared-but-ungranted endpoint prompts once when [promptIfBlocked] and
     * passes only on approval; undeclared / private / userinfo targets fail
     * without ever prompting.
     */
    fun ensureEndpointAllowed(rawUrl: String, promptIfBlocked: Boolean = true): Boolean {
        val url = rawUrl.trim().toHttpUrlOrNull() ?: return false
        return ensureEndpointAllowed(url, promptIfBlocked)
    }

    /** Drop a grant (full URL or canonical `scheme://ip:port`) so later checks fail until re-authorized. */
    fun revokeGrantedEndpoint(rawUrlOrCanonical: String): Boolean {
        val raw = rawUrlOrCanonical.trim()
        val canonical = if (raw.contains("://")) {
            val url = raw.toHttpUrlOrNull() ?: return false
            "${url.scheme}://${url.host.lowercase()}:${url.port}"
        } else raw.lowercase()
        return synchronized(grantedEndpointSet) { grantedEndpointSet.remove(canonical) }
    }

    /**
     * Media gate: domain-whitelist channel OR granted-endpoint channel.
     * Pass a full URL to use the endpoint channel (scheme+port are part of the
     * authorization, so a bare IP host can never match an endpoint); the
     * endpoint channel does not consult the media domain whitelist. A bare
     * domain host keeps the legacy domain-only behavior for existing callers.
     */
    fun allowsMedia(rawUrlOrHost: String, promptIfBlocked: Boolean = true, skipDns: Boolean = fixture != null): Boolean {
        val raw = rawUrlOrHost.trim()
        if (raw.isEmpty()) return false
        if (raw.contains("://")) {
            val url = raw.toHttpUrlOrNull() ?: return false
            if (url.scheme != "https" && url.scheme != "http") return false
            if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
            if (NetGuard.isIPLiteral(url.host)) return ensureEndpointAllowed(url, promptIfBlocked)
            return allowsMediaDomain(url.host, promptIfBlocked, skipDns)
        }
        return allowsMediaDomain(raw, promptIfBlocked, skipDns)
    }

    private fun allowsMediaDomain(rawHost: String, promptIfBlocked: Boolean, skipDns: Boolean): Boolean {
        val host = rawHost.lowercase().trim()
        if (host.isEmpty() || NetGuard.isIPLiteral(host)) return false
        if (mediaPolicy.allows(host)) return true
        if (!promptIfBlocked) return false
        if (DomainRule.parse(host)?.wildcard != false) return false
        if (!skipDns && NetGuard.resolvesToBlocked(host)) return false
        val handler = onDomainPermissionRequired ?: return false
        return handler(host) && mediaPolicy.allows(host)
    }

    init {
        loadPersistedCookies()
    }

    private fun loadPersistedCookies() {
        val text = runCatching { cookiesFile.takeIf { it.isFile }?.readText() }.getOrNull() ?: return
        val arr = runCatching { JSONArray(text) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        synchronized(cookies) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name"); if (name.isEmpty()) continue
                val value = o.optString("value")
                val domain = o.optString("domain"); if (domain.isEmpty()) continue
                val path = o.optString("path", "/").ifEmpty { "/" }
                val exp = o.optLong("expiresMs", now + 30L * 24 * 3600_000L)
                if (exp <= now) continue
                val b = Cookie.Builder().name(name).value(value).path(path).expiresAt(exp)
                if (o.optBoolean("hostOnly", false)) b.hostOnlyDomain(domain.trimStart('.')) else b.domain(domain.trimStart('.'))
                if (o.optBoolean("secure", false)) b.secure()
                if (o.optBoolean("httpOnly", false)) b.httpOnly()
                val built = runCatching { b.build() }.getOrNull() ?: continue
                cookies.getOrPut(built.domain.lowercase()) { ArrayList() }.add(built)
            }
        }
    }

    private fun persistCookiesLocked() {
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        for (list in cookies.values) {
            for (c in list) {
                if (c.expiresAt <= now) continue
                if (!manifest.login && !c.persistent) continue
                val exp = if (c.persistent) c.expiresAt else (now + 30L * 24 * 3600_000L)
                arr.put(JSONObject()
                    .put("name", c.name)
                    .put("value", c.value)
                    .put("domain", c.domain)
                    .put("path", c.path)
                    .put("secure", c.secure)
                    .put("httpOnly", c.httpOnly)
                    .put("hostOnly", c.hostOnly)
                    .put("expiresMs", exp))
            }
        }
        runCatching {
            dir.mkdirs()
            if (arr.length() == 0) cookiesFile.delete() else cookiesFile.writeText(arr.toString())
        }
    }

    fun clearCookies() {
        synchronized(cookies) {
            cookies.clear()
            runCatching { cookiesFile.delete() }
        }
    }

    fun cookiesForUrl(urlStr: String): List<Cookie> {
        val url = urlStr.toHttpUrlOrNull() ?: return emptyList()
        return jar.loadForRequest(url)
    }

    fun exportCookiesJson(): JSONArray {
        val now = System.currentTimeMillis()
        val arr = JSONArray()
        synchronized(cookies) {
            for (list in cookies.values) {
                for (c in list) {
                    if (c.expiresAt <= now) continue
                    arr.put(JSONObject()
                        .put("name", c.name)
                        .put("value", c.value)
                        .put("domain", c.domain)
                        .put("path", c.path)
                        .put("secure", c.secure)
                        .put("expiresMs", c.expiresAt))
                }
            }
        }
        return arr
    }

    fun importCookiesJson(arr: JSONArray) {
        val now = System.currentTimeMillis()
        synchronized(cookies) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name"); if (name.isEmpty()) continue
                val value = o.optString("value")
                val domain = o.optString("domain"); if (domain.isEmpty()) continue
                val exp = o.optLong("expiresMs", now + 30L * 24 * 3600_000L)
                if (exp <= now) continue
                val b = Cookie.Builder().name(name).value(value).domain(domain.trimStart('.'))
                    .path(o.optString("path", "/").ifEmpty { "/" }).expiresAt(exp)
                if (o.optBoolean("secure", false)) b.secure()
                val built = runCatching { b.build() }.getOrNull() ?: continue
                val l = cookies.getOrPut(built.domain.lowercase()) { ArrayList() }
                l.removeAll { it.name == built.name && it.path == built.path }
                l.add(built)
            }
            persistCookiesLocked()
        }
    }

    /** Import cookies (e.g. from Android WebView CookieManager) into this plugin's jar after user verification/login. */
    fun importCookies(urlStr: String, rawCookieHeader: String) {
        val url = urlStr.toHttpUrlOrNull() ?: return
        if (rawCookieHeader.isBlank()) return
        val parsed = rawCookieHeader.split(';').mapNotNull { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            val name = trimmed.substring(0, eq).trim()
            val value = trimmed.substring(eq + 1).trim()
            if (name.isEmpty()) return@mapNotNull null
            // 只通过 cookieShare 白名单跨域，私有 Cookie 不得随父域名扩散
            runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .hostOnlyDomain(url.host)
                    .path("/")
                    .expiresAt(System.currentTimeMillis() + 30L * 24 * 60 * 60_000L)
                    .build()
            }.getOrNull()
        }
        if (parsed.isNotEmpty()) jar.saveFromResponse(url, parsed)
    }

    fun beginCall() { requestsThisCall = 0 }
    fun endCall() { synchronized(html) { html.clear(); nextNode = 1 } }

    private fun perm(m: String) = PluginException("E_PERMISSION", m)

    fun check(u: String, promptIfBlocked: Boolean = true): HttpUrl {
        // Non-resolution rejections (invalid address, scheme, credentials,
        // ungranted endpoint, IP literal, non-standard port, unauthorized
        // domain) log and read as themselves on a real request attempt —
        // never mislabeled as an internal-address block. The allowed()
        // probe (promptIfBlocked = false) stays silent so candidate-URL
        // probing does not flood the log; its message is still distinct.
        fun reject(message: String): Nothing {
            if (promptIfBlocked) log("✕ $message")
            throw perm(message)
        }
        val url = u.toHttpUrlOrNull() ?: reject("地址无效")
        if (url.scheme != "https" && url.scheme != "http") reject("只允许 http/https：${u.take(80)}")
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) reject("网址不可携带凭证")
        val host = url.host.lowercase()
        // Controlled endpoints go through the shared endpoint gate
        // (declaredEndpoint/ensureEndpointAllowed, also used by allowsMedia):
        // only an exact scheme+host+port match against a manifest declaration
        // may bypass the IP/port rejection below (url.port is already the
        // scheme default 80/443 when the URL carries no explicit port).
        // Authorization is per exact endpoint — no wildcard, no other port or
        // scheme on the same IP. Undeclared IP/port targets fall through to
        // the existing rejection, never prompt.
        val endpoint = declaredEndpoint(url)
        if (endpoint != null) {
            if (ensureEndpointAllowed(url, promptIfBlocked)) return url
            reject("端点未授权：${endpoint.canonical}")
        }
        if (NetGuard.isIPLiteral(host)) reject("不允许直接访问 IP：$host")
        if (url.port != 443 && url.port != 80) reject("不允许非标准端口：$host:${url.port}")
        // The three E_PERMISSION sources stay distinguishable: IP literal above,
        // unauthorized domain here, and resolution to a blocked address (with
        // host + resolved addresses) from the gate / the final check below.
        // The gate resolves once before prompting; when it allowed the domain,
        // that resolution already passed, so the final check must not resolve
        // the same host again (fake-exempt allows are deliberately uncached).
        var dnsChecked = false
        if (!policy.allows(host)) {
            if (!promptIfBlocked) reject("域名未授权：$host")
            when (val gate = ensureHttpDomainGate(host, skipDns = fixture != null)) {
                is HttpDomainGate.Blocked -> throw resolveBlockedPerm(host, gate.detail)
                HttpDomainGate.Unauthorized -> reject("域名未授权：$host")
                is HttpDomainGate.Allowed -> dnsChecked = gate.dnsChecked
            }
        }
        if (fixture == null && !dnsChecked) {
            // Same log shape as the pre-prompt gate path (✕ …解析拦截：
            // host -> [addrs]) so the final check on an already-authorized
            // domain leaves the same diagnostic instead of failing silently;
            // the E_PERMISSION message keeps host -> addrs too.
            NetGuard.resolvesBlockedDetail(host)?.let { detail ->
                log("✕ 域名解析拦截：${blockedDetailText(detail)}")
                throw resolveBlockedPerm(host, detail)
            }
        }
        return url
    }
    fun allowed(u: String) = try { check(u, promptIfBlocked = false); true } catch (_: Exception) { false }

    private fun rateLimit() {
        val deadline = System.currentTimeMillis() + if (fixture == null) 15_000L else 0L
        while (true) {
            var waitMs = 0L
            synchronized(window) {
                val now = System.currentTimeMillis()
                while (window.isNotEmpty() && now - window.first() > 60_000) window.removeFirst()
                if (window.size < PER_MINUTE) {
                    window.addLast(now)
                    return
                }
                waitMs = (60_000L - (now - window.first())).coerceAtLeast(50L)
            }
            if (System.currentTimeMillis() + minOf(waitMs, 250L) > deadline) {
                throw PluginException("E_RATE_LIMIT", "每分钟最多 $PER_MINUTE 个请求")
            }
            try {
                Thread.sleep(minOf(waitMs, 250L))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw PluginException("E_NETWORK", "请求已取消")
            }
        }
    }

    private fun secretsIn(s: String): String {
        if (!s.contains("@@secret:")) return s
        var r = s
        for (st in manifest.settings) if (st.type == "secret") r = r.replace("@@secret:${st.key}@@", secrets(st.key) ?: "")
        return r
    }

    fun handle(name: String, argsJSON: String): String? {
        val a = try { JSONTokener(argsJSON).nextValue() as? JSONObject } catch (_: Exception) { null } ?: JSONObject()
        fun str(k: String) = if (a.has(k) && !a.isNull(k)) a.get(k).toString() else ""
        fun out(v: Any?): String = when (v) {
            null -> "null"; is String -> JSONObject.quote(v); is Boolean, is Number -> v.toString()
            is JSONObject, is JSONArray -> v.toString()
            is Map<*, *> -> JSONObject(v).toString(); is List<*> -> JSONArray(v).toString()
            else -> JSONObject.quote(v.toString())
        }
        return when (name) {
            "host.version" -> out(JSONObject().put("app", PluginManifest.APP_VERSION).put("spec", "idj1"))
            "host.has" -> out(str("cap") in setOf("http", "http.direct", "http.cookies", "cookie", "cookieShare", "html", "crypto.hash", "crypto.hmac", "crypto.aes", "crypto.rsa", "crypto.ecdh", "codec", "codec.deflate", "codec.inflate", "m3u8", "storage", "settings", "url", "category.selectable"))
            "http.request" -> out(httpRequest(a))
            "http.allowed" -> out(allowed(str("url")))
            "cookie.get" -> out(cookieGet(a))
            "cookie.set" -> { cookieSet(a); null }
            "html.parse" -> out(htmlParse(str("text"), str("base")))
            "html.select" -> out(JSONArray(htmlSelect(a.optInt("id"), str("q"), a.optBoolean("first"))))
            "html.text" -> out(node(a.optInt("id")).text())
            "html.html" -> out(node(a.optInt("id")).html())
            "html.outer" -> out(node(a.optInt("id")).outerHtml())
            "html.attr" -> out(node(a.optInt("id")).let { n -> val k = str("k"); if (k.startsWith("abs:")) n.absUrl(k.removePrefix("abs:")) else n.attr(k) })
            "url.resolve" -> out(try { URI(str("base")).resolve(str("rel").replace(" ", "%20")).toString() } catch (_: Exception) { str("rel") })
            "crypto.hash" -> out(enc(hash(str("alg"), dec(str("data"), a.optString("in", "utf8"))), a.optString("out", "hex")))
            "crypto.hmac" -> out(enc(hmac(str("alg"), dec(str("key"), a.optString("keyEncoding", "utf8")), dec(str("data"), a.optString("in", "utf8"))), a.optString("out", "hex")))
            "crypto.aes" -> {
                val e = str("op") == "encrypt"; val kenc = a.optString("keyEncoding", "utf8")
                val iv = if (a.has("iv") && !a.isNull("iv")) dec(str("iv"), a.optString("ivEncoding", kenc)) else null
                val aadRaw = if (a.has("aad") && !a.isNull("aad")) str("aad") else ""
                val aad = if (aadRaw.isNotEmpty()) dec(aadRaw, a.optString("aadEncoding", kenc)) else null
                val data = dec(str("data"), a.optString("in", if (e) "utf8" else "base64"))
                out(enc(aes(e, a.optString("mode", "cbc"), dec(str("key"), kenc), iv, data, a.optString("padding", "pkcs7") != "none", aad), a.optString("out", if (e) "base64" else "utf8")))
            }
            "crypto.rsa" -> {
                val pk = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(pemBytes(str("publicKeyPem"))))
                val data = dec(str("data"), a.optString("in", "utf8"))
                if (str("op") == "verify") {
                    val alg = when (a.optString("hash", "sha256")) { "sha1" -> "SHA1withRSA"; "sha512" -> "SHA512withRSA"; else -> "SHA256withRSA" }
                    val s = java.security.Signature.getInstance(alg); s.initVerify(pk); s.update(data)
                    out(s.verify(dec(str("signature"), "base64")))
                } else {
                    val c = Cipher.getInstance(if (str("padding") == "oaep") "RSA/ECB/OAEPWithSHA-1AndMGF1Padding" else "RSA/ECB/PKCS1Padding")
                    c.init(Cipher.ENCRYPT_MODE, pk); out(enc(c.doFinal(data), a.optString("out", "base64")))
                }
            }
            "crypto.random" -> out(ByteArray(a.optInt("n", 16).coerceIn(1, 1024)).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) })
            "crypto.ecdh.keygen" -> {
                checkEcdhCurve(str("curve"))
                val (handle, publicKey) = ecdhKeygen()
                out(JSONObject().put("handle", handle).put("publicKey", enc(publicKey, "base64")))
            }
            "crypto.ecdh.derive" -> {
                checkEcdhCurve(str("curve"))
                val sharedSecret = ecdhDerive(str("handle"), dec(str("peerPublicKey"), "base64"))
                out(JSONObject().put("sharedSecret", enc(sharedSecret, "base64")))
            }
            "codec.convert" -> out(enc(dec(str("data"), a.optString("from", "utf8")), a.optString("to", "hex")))
            "codec.deflate" -> out(enc(deflate(codecData(a), a.optString("format", "zlib"), codecLevel(a), if (a.has("strategy") && !a.isNull("strategy")) str("strategy") else null), codecEncoding(a, "out")))
            "codec.inflate" -> out(enc(inflate(codecData(a), a.optString("format", "zlib")), codecEncoding(a, "out")))
            "codec.gunzip" -> out(String(GZIPInputStream(ByteArrayInputStream(dec(str("data"), "base64"))).readBytes(), Charsets.UTF_8))
            "codec.unpack" -> out(JSUnpacker.unpack(str("js")) ?: "")
            "m3u8.parse" -> out(m3u8(str("text"), str("base")))
            "storage.get" -> { needStorage(); out(synchronized(kv) { kv.opt(str("k")) }) }
            "storage.set", "storage.remove" -> {
                needStorage()
                synchronized(kv) {
                    val k = str("k"); val prev = kv.opt(k)
                    if (name == "storage.remove" || !a.has("v") || a.isNull("v")) kv.remove(k) else kv.put(k, a.get("v"))
                    val data = kv.toString()
                    if (data.toByteArray().size > STORAGE_LIMIT) { if (prev == null) kv.remove(k) else kv.put(k, prev); throw PluginException("E_STORAGE_FULL", "插件存储超过 1MB") }
                    dir.mkdirs(); File(dir, "storage.json").writeText(data)
                }
                null
            }
            "settings.all" -> {
                val o = JSONObject(); settings.forEach { (k, v) -> o.put(k, v) }
                for (s in manifest.settings) { if (s.type == "secret") o.put(s.key, "@@secret:${s.key}@@"); if (!o.has(s.key)) o.put(s.key, s.default ?: "") }
                out(o)
            }
            "log" -> { log("📝 " + str("m").take(500)); null }
            else -> throw PluginException("E_UNSUPPORTED", "未知的宿主能力 $name")
        }
    }

    private fun needStorage() { if (!manifest.storage) throw PluginException("E_PERMISSION", "manifest 没有声明 permissions.storage") }
    private fun needLogin() { if (!manifest.login) throw PluginException("E_PERMISSION", "manifest 没有声明 permissions.login") }

    private fun checkEcdhCurve(raw: String) {
        val curve = raw.trim()
        if (curve.isNotEmpty() && !curve.equals("P-256", ignoreCase = true) &&
            !curve.equals("secp256r1", ignoreCase = true) && !curve.equals("prime256v1", ignoreCase = true)
        ) throw fail("crypto.ecdh 只支持 P-256，不支持 $curve")
    }

    /**
     * Phase 1 of the ECDH handshake: generate an ephemeral P-256 key pair, keep the
     * private key host-side under a random handle, and return (handle, publicKey) so the
     * plugin can send its public key to the peer *before* the peer's public key exists.
     * Handles expire after [ECDH_HANDLE_TTL_MS] and at most [MAX_ECDH_HANDLES] are kept
     * (oldest evicted), so abandoned handshakes cannot accumulate private keys.
     */
    private fun ecdhKeygen(): Pair<String, ByteArray> {
        val (privateKey, publicKey) = ecdhKeygenP256()
        val handle = ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        synchronized(ecdhHandles) {
            val now = System.currentTimeMillis()
            ecdhHandles.entries.removeAll { it.value.second <= now }
            while (ecdhHandles.size >= MAX_ECDH_HANDLES) ecdhHandles.remove(ecdhHandles.keys.first())
            ecdhHandles[handle] = privateKey to now + ECDH_HANDLE_TTL_MS
        }
        return handle to publicKey
    }

    /**
     * Phase 2: derive the shared secret from the private key retained by [ecdhKeygen]
     * and the peer public key received afterwards. A successful derive consumes the
     * handle (the ephemeral private key is dropped, never reusable); a rejected peer
     * key leaves the handle intact so the plugin can retry with a corrected encoding.
     */
    private fun ecdhDerive(handle: String, peerPublicKey: ByteArray): ByteArray {
        val privateKey = synchronized(ecdhHandles) {
            val now = System.currentTimeMillis()
            ecdhHandles.entries.removeAll { it.value.second <= now }
            ecdhHandles[handle]?.first
        } ?: throw fail("crypto.ecdh handle 不存在或已过期，请重新 keygen")
        val sharedSecret = ecdhDeriveP256(privateKey, peerPublicKey)
        synchronized(ecdhHandles) { ecdhHandles.remove(handle) }
        return sharedSecret
    }

    private fun sanitizeCookieMap(obj: JSONObject?): Map<String, String> {
        if (obj == null || obj.length() == 0) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (k in obj.keys()) {
            val name = k.trim()
            if (name.isEmpty() || name.length > 128 || name.any { it == ';' || it == '=' || it == '\r' || it == '\n' || it.isWhitespace() }) continue
            val raw = if (obj.isNull(k)) "" else secretsIn(obj.get(k).toString())
            val valStr = raw.replace("\r", "").replace("\n", "")
            if (valStr.length > 4096 || valStr.contains(';')) continue
            out[name] = valStr
        }
        return out
    }

    private fun cookieGet(a: JSONObject): Any? {
        needLogin()
        val url = check(secretsIn(a.optString("url")))
        val cs = jar.loadForRequest(url)
        val name = a.optString("name").trim()
        if (name.isNotEmpty()) {
            return cs.firstOrNull { it.name == name }?.value
        }
        val map = JSONObject()
        for (c in cs) {
            if (!map.has(c.name)) map.put(c.name, c.value)
        }
        return map
    }

    private fun cookieSet(a: JSONObject) {
        needLogin()
        val url = check(secretsIn(a.optString("url")))
        val name = a.optString("name").trim()
        if (name.isEmpty() || name.length > 128 || name.any { it == ';' || it == '=' || it == '\r' || it == '\n' || it.isWhitespace() }) {
            throw PluginException("E_PARSE", "Cookie 名称不合法")
        }
        val valStr = secretsIn(a.optString("value")).replace("\r", "").replace("\n", "")
        if (valStr.length > 4096 || valStr.contains(';')) {
            throw PluginException("E_PARSE", "Cookie 值不合法")
        }
        val built = runCatching {
            Cookie.Builder()
                .name(name)
                .value(valStr)
                .domain(url.host)
                .path("/")
                .expiresAt(System.currentTimeMillis() + 30L * 24 * 60 * 60_000L)
                .build()
        }.getOrNull() ?: throw PluginException("E_PARSE", "Cookie 格式不合法")
        jar.saveFromResponse(url, listOf(built))
    }

    // ---- http ----
    private fun httpRequest(a: JSONObject): JSONObject {
        if (++requestsThisCall > MAX_REQUESTS_PER_CALL) throw PluginException("E_RATE_LIMIT", "单次调用最多 $MAX_REQUESTS_PER_CALL 个请求")
        var url = check(secretsIn(a.optString("url")))
        val method = a.optString("method", "GET").uppercase()
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = learnedUA ?: DEFAULT_UA
        headers["Accept-Language"] = "zh-CN,zh;q=0.9,en;q=0.7"
        a.optJSONObject("headers")?.let { h -> for (k in h.keys()) headers[k] = secretsIn(h.get(k).toString()) }
        headers.keys.filter { it.lowercase() in FORBIDDEN_HEADERS }.forEach { headers.remove(it) }
        var body: ByteArray? = null; var ctype: String? = headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value
        if (a.has("body") && !a.isNull("body")) {
            val b = a.get("body")
            when (a.optString("bodyType", if (b is String) "text" else "json")) {
                "json" -> { body = b.toString().toByteArray(); if (ctype == null) ctype = "application/json" }
                "form" -> {
                    val o = b as? JSONObject ?: JSONObject()
                    body = o.keys().asSequence().sorted().joinToString("&") { k -> enc(k) + "=" + enc(secretsIn(o.get(k).toString())) }.toByteArray()
                    if (ctype == null) ctype = "application/x-www-form-urlencoded"
                }
                "base64" -> body = dec(b.toString(), "base64")
                else -> body = secretsIn(b.toString()).toByteArray()
            }
        }
        val timeout = (a.optInt("timeout", 20_000) / 1000L).coerceIn(1, 60)
        val follow = a.optString("redirect", "follow") != "manual"
        val direct = a.optBoolean("direct", false)
        val extraCookies = sanitizeCookieMap(a.optJSONObject("cookies"))
        val respType = a.optString("responseType", "text")
        val cfMode = a.optString("cloudflare", "auto")
        var hops = 0; var m = method; var bd = body; var retriedCf = false
        if (extraCookies.isNotEmpty()) pendingExtraCookies.set(extraCookies)
        try {
        while (true) {
            rateLimit()
            val start = System.currentTimeMillis()
            val (status, hdrs, rawData) = fixture?.invoke(m, url.toString()) ?: run {
                val rb = Request.Builder().url(url)
                headers.forEach { (k, v) -> rb.header(k, v) }
                if (bd != null || m == "POST" || m == "PUT" || m == "PATCH") rb.method(m, (bd ?: ByteArray(0)).toRequestBody(ctype?.toMediaTypeOrNull())) else rb.method(m, null)
                try {
                    val client = httpClientFor(url, direct).newBuilder().callTimeout(timeout, TimeUnit.SECONDS).build()
                    client.newCall(rb.build()).execute().use { r ->
                        val bytes = r.body?.byteStream()?.use { s -> readCapped(s, MAX_BODY + 1) } ?: ByteArray(0)
                        if (bytes.size > MAX_BODY) throw PluginException("E_NETWORK", "响应超过 20MB")
                        Triple(r.code, r.headers.toMultimap().mapKeys { it.key.lowercase() }.mapValues { it.value.joinToString(", ") }, bytes)
                    }
                } catch (e: PluginException) { throw e } catch (e: java.io.InterruptedIOException) {
                    log("✕ $m ${url.host}${url.encodedPath} · 超时"); throw PluginException("E_TIMEOUT", "${url.host}：${e.message}")
                } catch (e: Exception) { log("✕ $m ${url.host}${url.encodedPath} · ${e.message}"); throw PluginException("E_NETWORK", "${url.host}：${e.message}") }
            }
            // OkHttp only transparent-decompresses when the caller did not set Accept-Encoding itself.
            // If a plugin set it (e.g. `Accept-Encoding: gzip`), gzipped bytes reach us raw: decompress
            // for text/json responses, but leave base64 responses untouched for plugins that gunzip manually.
            val data = if (respType != "base64" && hdrs["content-encoding"]?.contains("gzip", ignoreCase = true) == true &&
                rawData.size > 2 && rawData[0] == 0x1f.toByte() && rawData[1] == 0x8b.toByte()
            ) {
                val decompressed = try {
                    java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(rawData)).use { readCapped(it, MAX_BODY + 1) }
                } catch (e: Exception) {
                    throw PluginException("E_NETWORK", "gzip 解压失败：${e.message}")
                }
                if (decompressed.size > MAX_BODY) throw PluginException("E_NETWORK", "响应超过 20MB")
                decompressed
            } else rawData
            log("$status $m ${url.host}${url.encodedPath} · ${data.size}B · ${System.currentTimeMillis() - start}ms")
            val loc = hdrs["location"]
            if (follow && status in 300..399 && loc != null && hops < 10) {
                val next = url.resolve(loc) ?: throw PluginException("E_NETWORK", "跳转地址无效")
                try { check(next.toString()) } catch (e: PluginException) { log("✕ 跳转被拦截 ${url.host} → ${next.host}：${e.message}"); throw PluginException("E_PERMISSION", "跳转到未授权地址：${next.host}（${e.message}）") }
                url = next; hops++
                if (status == 303 || ((status == 301 || status == 302) && m == "POST")) { m = "GET"; bd = null }
                continue
            }
            val text = if (respType != "base64") decodeText(data, hdrs["content-type"]) else null
            if (!retriedCf && cfMode != "off" && isCloudflareChallenge(status, hdrs, text)) {
                val handler = onVerifyRequired
                if (manifest.cloudflare && handler != null) {
                    log("⚠ ${url.host} 触发站点验证，等待用户完成验证")
                    if (handler(url.toString())) {
                        retriedCf = true
                        headers["User-Agent"] = learnedUA ?: DEFAULT_UA
                        continue
                    }
                    throw PluginException("E_CF_REQUIRED", "已取消站点验证")
                }
            }
            val o = JSONObject().put("status", status).put("url", url.toString()).put("headers", JSONObject(hdrs))
            o.put("body", when {
                text == null -> Base64Codec.encode(data)
                respType == "json" -> try { JSONTokener(text).nextValue() } catch (_: Exception) { JSONObject.NULL }
                else -> text
            })
            return o
        }
        } finally {
            pendingExtraCookies.remove()
        }
    }

    private fun isCloudflareChallenge(status: Int, hdrs: Map<String, String>, text: String?): Boolean {
        if (hdrs["cf-mitigated"]?.contains("challenge", ignoreCase = true) == true) return true
        if (status != 403 && status != 503) return false
        val body = text ?: return false
        return body.contains("Just a moment", ignoreCase = true) ||
            body.contains("cf-browser-verification", ignoreCase = true) ||
            body.contains("cdn-cgi/challenge-platform", ignoreCase = true) ||
            body.contains("Enable JavaScript and cookies to continue", ignoreCase = true)
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%7E", "~")

    // ---- html (jsoup; node handles valid for one call) ----
    private fun register(e: Element): Int = synchronized(html) {
        if (html.size >= MAX_NODES) throw PluginException("E_MEMORY", "节点太多")
        val i = nextNode++; html[i] = e; i
    }
    private fun node(i: Int): Element = synchronized(html) { html[i] } ?: throw PluginException("E_INTERNAL", "节点已失效")
    private fun htmlParse(text: String, base: String): Int = register(Jsoup.parse(text, base))
    private fun htmlSelect(i: Int, q: String, first: Boolean): List<Int> {
        val n = node(i)
        val r = try { if (first) listOfNotNull(n.selectFirst(q)) else n.select(q).toList() } catch (e: Exception) { throw PluginException("E_PARSE", "选择器不合法：$q") }
        return r.map { register(it) }
    }

    companion object {
        const val DEFAULT_UA = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.5 Mobile/15E148 Safari/604.1"
        const val MAX_REQUESTS_PER_CALL = 60
        const val PER_MINUTE = 360
        const val MAX_BODY = 20 * 1024 * 1024
        const val STORAGE_LIMIT = 1 shl 20
        const val MAX_NODES = 300_000
        const val MAX_ECDH_HANDLES = 8
        const val ECDH_HANDLE_TTL_MS = 5 * 60_000L
        val FORBIDDEN_HEADERS = setOf("cookie", "cookie2", "host", "proxy-authorization", "connection",
            "content-length", "transfer-encoding", "te", "upgrade", "proxy-connection", "keep-alive")

        fun fail(m: String) = PluginException("E_INTERNAL", m)

        /** InputStream.readNBytes is API 33+; Android 11 needs this. */
        fun readCapped(s: java.io.InputStream, cap: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
            while (out.size() < cap) { val n = s.read(buf, 0, minOf(buf.size, cap - out.size())); if (n < 0) break; out.write(buf, 0, n) }
            return out.toByteArray()
        }

        fun dec(s: String, e: String?): ByteArray = when ((e ?: "utf8").lowercase()) {
            "utf8", "text" -> s.toByteArray(Charsets.UTF_8)
            "hex" -> { val h = s.lowercase(); if (h.length % 2 != 0 || h.any { it !in "0123456789abcdef" }) throw fail("hex 不合法"); ByteArray(h.length / 2) { h.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }
            "base64" -> try { Base64Codec.decode(s.trim().replace('-', '+').replace('_', '/').let { it + "=".repeat((4 - it.length % 4) % 4) }) } catch (_: Exception) { throw fail("base64 不合法") }
            "latin1" -> s.toByteArray(Charsets.ISO_8859_1)
            else -> throw fail("不支持的编码 $e")
        }
        fun enc(d: ByteArray, e: String?): String = when ((e ?: "utf8").lowercase()) {
            "hex" -> d.joinToString("") { "%02x".format(it) }
            "base64" -> Base64Codec.encode(d)
            "utf8", "text" -> String(d, Charsets.UTF_8)
            "latin1" -> String(d, Charsets.ISO_8859_1)
            else -> throw fail("不支持的编码 $e")
        }
        fun hash(alg: String, d: ByteArray): ByteArray = MessageDigest.getInstance(when (alg.lowercase()) {
            "md5" -> "MD5"; "sha1" -> "SHA-1"; "sha256" -> "SHA-256"; "sha384" -> "SHA-384"; "sha512" -> "SHA-512"; else -> throw fail("不支持的哈希 $alg")
        }).digest(d)
        fun hmac(alg: String, key: ByteArray, d: ByteArray): ByteArray {
            val n = when (alg.lowercase()) { "md5" -> "HmacMD5"; "sha1" -> "HmacSHA1"; "sha256" -> "HmacSHA256"; "sha512" -> "HmacSHA512"; else -> throw fail("不支持的 HMAC $alg") }
            return Mac.getInstance(n).apply { init(SecretKeySpec(key, n)) }.doFinal(d)
        }
        fun aes(encrypt: Boolean, mode: String, key: ByteArray, iv: ByteArray?, data: ByteArray, padding: Boolean, aad: ByteArray? = null): ByteArray {
            if (key.size !in setOf(16, 24, 32)) throw fail("AES key 长度必须是 16/24/32 字节")
            val op = if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE
            val k = SecretKeySpec(key, "AES")
            return try {
                when (mode.lowercase()) {
                    "gcm" -> {
                        if (iv == null) throw fail("GCM 需要 iv")
                        Cipher.getInstance("AES/GCM/NoPadding").apply {
                            init(op, k, GCMParameterSpec(128, iv))
                            if (aad != null && aad.isNotEmpty()) updateAAD(aad)
                        }.doFinal(data)
                    }
                    "ctr" -> { if (iv?.size != 16) throw fail("CTR 需要 16 字节 iv"); Cipher.getInstance("AES/CTR/NoPadding").apply { init(op, k, IvParameterSpec(iv)) }.doFinal(data) }
                    "cbc" -> { if (iv?.size != 16) throw fail("CBC 需要 16 字节 iv"); Cipher.getInstance("AES/CBC/" + if (padding) "PKCS5Padding" else "NoPadding").apply { init(op, k, IvParameterSpec(iv)) }.doFinal(data) }
                    "ecb" -> Cipher.getInstance("AES/ECB/" + if (padding) "PKCS5Padding" else "NoPadding").apply { init(op, k) }.doFinal(data)
                    else -> throw fail("不支持的 AES 模式 $mode")
                }
            } catch (e: PluginException) { throw e } catch (e: javax.crypto.IllegalBlockSizeException) { throw fail("数据长度不是 16 的倍数（检查 padding）") }
            catch (e: Exception) { throw fail("AES 失败 ${e.message}") }
        }
        fun pemBytes(pem: String): ByteArray = Base64Codec.decode(pem.lines().filter { !it.startsWith("-----") }.joinToString("").trim())

        const val MAX_INFLATE_OUTPUT = 16 * 1024 * 1024

        /** codec.deflate/inflate 的 in/out 只接受 base64/hex（缺省 base64），与 codec.convert 的二进制编码约定一致。 */
        fun codecEncoding(a: JSONObject, key: String): String {
            val e = if (a.has(key) && !a.isNull(key)) a.get(key).toString().trim().lowercase() else "base64"
            if (e != "base64" && e != "hex") throw fail("codec $key 编码只支持 base64/hex，不支持 $e")
            return e
        }
        fun codecData(a: JSONObject): ByteArray =
            dec(if (a.has("data") && !a.isNull("data")) a.get("data").toString() else "", codecEncoding(a, "in"))
        fun codecLevel(a: JSONObject): Int {
            if (!a.has("level") || a.isNull("level")) return 6
            val v = a.get("level")
            val level = when (v) {
                is Number -> if (v.toDouble() == v.toInt().toDouble()) v.toInt() else throw fail("deflate level 必须是 0-9 的整数")
                else -> v.toString().trim().toIntOrNull() ?: throw fail("deflate level 必须是 0-9 的整数")
            }
            if (level !in 0..9) throw fail("deflate level 必须是 0-9 的整数")
            return level
        }

        /**
         * codec.deflate：format=zlib（带头，缺省）/raw（无头）/gzip；level 0-9 缺省 6；
         * strategy 缺省 default，另接受 rle（Deflater 无此策略，映射默认，见下）/filtered/huffman_only。
         * gzip 手工拼头尾以便 level/strategy 生效。
         */
        fun deflate(data: ByteArray, format: String?, level: Int = 6, strategy: String? = null): ByteArray {
            if (level !in 0..9) throw fail("deflate level 必须是 0-9 的整数")
            val fmt = (format ?: "zlib").trim().lowercase().ifEmpty { "zlib" }
            if (fmt !in setOf("zlib", "raw", "gzip")) throw fail("deflate format 只支持 zlib/raw/gzip，不支持 $fmt")
            val strat = when ((strategy ?: "default").trim().lowercase().ifEmpty { "default" }) {
                "default" -> Deflater.DEFAULT_STRATEGY
                // JDK/Android 的 Deflater 没有 RLE 常量，setStrategy(3)（zlib Z_RLE）直接抛 IllegalArgumentException；
                // strategy 只影响压缩选择、不影响流格式，rle 接受并映射默认策略，产出的仍是合法 deflate 流（输出不要求逐字节一致）
                "rle" -> Deflater.DEFAULT_STRATEGY
                "filtered" -> Deflater.FILTERED
                "huffman_only", "huffmanonly", "huffman" -> Deflater.HUFFMAN_ONLY
                else -> throw fail("deflate strategy 只支持 default/rle/filtered/huffman_only，不支持 $strategy")
            }
            val deflater = Deflater(level, fmt != "zlib")
            val body = try {
                deflater.setStrategy(strat)
                deflater.setInput(data)
                deflater.finish()
                val out = ByteArrayOutputStream(maxOf(data.size / 2, 64))
                val buf = ByteArray(8192)
                while (!deflater.finished()) {
                    val n = deflater.deflate(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            } catch (e: PluginException) { throw e } catch (e: Exception) { throw fail("deflate 失败：${e.message}") }
            finally { deflater.end() }
            if (fmt != "gzip") return body
            val crc = CRC32().apply { update(data) }.value
            val out = ByteArrayOutputStream(body.size + 18)
            out.write(byteArrayOf(0x1f, 0x8b.toByte(), 8, 0, 0, 0, 0, 0, 0, 0xff.toByte()))
            out.write(body)
            for (v in longArrayOf(crc, data.size.toLong() and 0xffffffffL)) {
                out.write((v and 0xff).toInt()); out.write(((v shr 8) and 0xff).toInt())
                out.write(((v shr 16) and 0xff).toInt()); out.write(((v shr 24) and 0xff).toInt())
            }
            return out.toByteArray()
        }

        /** codec.inflate：format 同 deflate；输出上限 16MiB（防 zip bomb），损坏/截断输入报错不崩溃。 */
        fun inflate(data: ByteArray, format: String?): ByteArray {
            val fmt = (format ?: "zlib").trim().lowercase().ifEmpty { "zlib" }
            if (fmt !in setOf("zlib", "raw", "gzip")) throw fail("inflate format 只支持 zlib/raw/gzip，不支持 $fmt")
            // Android 的 Inflater 对合法空 raw 流 03 00 会误报 needsInput（见 SyncV2Deflate）
            if (fmt == "raw" && data.contentEquals(byteArrayOf(0x03, 0x00))) return ByteArray(0)
            val out = ByteArrayOutputStream(minOf(maxOf(data.size * 2, 64), MAX_INFLATE_OUTPUT))
            val buf = ByteArray(8192)
            fun append(n: Int) {
                if (out.size() + n > MAX_INFLATE_OUTPUT) throw fail("inflate 输出超过 16MiB 上限")
                out.write(buf, 0, n)
            }
            try {
                if (fmt == "gzip") {
                    GZIPInputStream(ByteArrayInputStream(data)).use { s ->
                        while (true) { val n = s.read(buf); if (n < 0) break; if (n > 0) append(n) }
                    }
                } else {
                    val inflater = Inflater(fmt == "raw")
                    try {
                        inflater.setInput(data)
                        while (!inflater.finished()) {
                            val n = inflater.inflate(buf)
                            if (n > 0) append(n)
                            else if (inflater.needsDictionary()) throw fail("inflate 需要预置字典，不支持")
                            else if (inflater.needsInput()) throw fail("inflate 数据不完整或已损坏")
                            else if (!inflater.finished()) throw fail("inflate 数据已损坏")
                        }
                    } finally { inflater.end() }
                }
            } catch (e: PluginException) { throw e }
            catch (e: DataFormatException) { throw fail("inflate 数据已损坏：${e.message}") }
            catch (e: Exception) { throw fail("inflate 数据已损坏：${e.message}") }
            return out.toByteArray()
        }

        // secp256r1 (P-256) 曲线参数：y² = x³ + a·x + b (mod p)，a = p - 3
        private val P256_P = BigInteger("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF", 16)
        private val P256_B = BigInteger("5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B", 16)

        private fun p256Point(peer: ByteArray): ECPoint {
            fun coord(from: Int) = BigInteger(1, peer.copyOfRange(from, from + 32))
            val (x, y) = when {
                peer.size == 65 && peer[0] == 0x04.toByte() -> coord(1) to coord(33)
                peer.size == 33 && (peer[0] == 0x02.toByte() || peer[0] == 0x03.toByte()) -> {
                    val x = coord(1)
                    if (x >= P256_P) throw fail("crypto.ecdh 对端公钥不合法：x 超出曲线范围")
                    val y2 = (x.modPow(BigInteger.valueOf(3), P256_P) - x.multiply(BigInteger.valueOf(3)) + P256_B).mod(P256_P)
                    // p ≡ 3 (mod 4)，平方根为 y2^((p+1)/4)；无根说明点不在曲线上
                    var y = y2.modPow(P256_P.add(BigInteger.ONE).shiftRight(2), P256_P)
                    if (y.multiply(y).mod(P256_P) != y2) throw fail("crypto.ecdh 对端公钥不在 P-256 曲线上")
                    val wantOdd = peer[0] == 0x03.toByte()
                    if (y.testBit(0) != wantOdd) {
                        if (y.signum() == 0) throw fail("crypto.ecdh 对端公钥不在 P-256 曲线上")
                        y = P256_P - y
                    }
                    x to y
                }
                else -> throw fail("crypto.ecdh peerPublicKey 必须是 SEC1 未压缩（65B）或压缩（33B）公钥")
            }
            if (x >= P256_P || y >= P256_P) throw fail("crypto.ecdh 对端公钥不合法：坐标超出曲线范围")
            val lhs = y.multiply(y).mod(P256_P)
            val rhs = (x.modPow(BigInteger.valueOf(3), P256_P) - x.multiply(BigInteger.valueOf(3)) + P256_B).mod(P256_P)
            if (lhs != rhs) throw fail("crypto.ecdh 对端公钥不在 P-256 曲线上")
            return ECPoint(x, y)
        }

        private fun fixed32(v: BigInteger): ByteArray {
            val raw = v.toByteArray()
            val src = if (raw.size > 32) raw.copyOfRange(raw.size - 32, raw.size) else raw
            return ByteArray(32).also { src.copyInto(it, 32 - src.size) }
        }

        /**
         * crypto.ecdh 两阶段接口（仅 P-256），与「先发本端公钥、后收对端公钥」的握手时序对齐：
         * keygen 在宿主内生成临时密钥对并保留私钥（见实例侧句柄表），只返回未压缩公钥 65B；
         * 之后 derive 用保留的私钥与对端 SEC1 公钥算共享密钥（32B 左补零 X 坐标）。
         * 私钥不出宿主、不落盘。一次性「入参对端公钥、同时返回本端公钥+共享密钥」的旧形态
         * 无法完成上述时序（首个公钥对应的私钥已被丢弃），故不再提供。
         */
        fun ecdhKeygenP256(): Pair<PrivateKey, ByteArray> = try {
            val pair = KeyPairGenerator.getInstance("EC")
                .apply { initialize(ECGenParameterSpec("secp256r1"), SecureRandom()) }.generateKeyPair()
            val w = (pair.public as ECPublicKey).w
            pair.private to (byteArrayOf(0x04) + fixed32(w.affineX) + fixed32(w.affineY))
        } catch (e: Exception) { throw fail("crypto.ecdh keygen 失败：${e.message}") }

        fun ecdhDeriveP256(privateKey: PrivateKey, peerPublicKey: ByteArray): ByteArray {
            val point = p256Point(peerPublicKey)
            return try {
                val params = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
                    .getParameterSpec(ECParameterSpec::class.java)
                val peerKey = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, params))
                val agreement = KeyAgreement.getInstance("ECDH").apply { init(privateKey); doPhase(peerKey, true) }
                val secret = agreement.generateSecret()
                if (secret.isEmpty() || secret.all { it == 0.toByte() }) throw fail("crypto.ecdh 共享密钥不合法")
                if (secret.size >= 32) secret.copyOfRange(secret.size - 32, secret.size)
                else ByteArray(32).also { secret.copyInto(it, 32 - secret.size) }
            } catch (e: PluginException) { throw e }
            catch (e: Exception) { throw fail("crypto.ecdh derive 失败：${e.message}") }
        }

        fun decodeText(d: ByteArray, contentType: String?): String {
            val ct = (contentType ?: "").lowercase()
            val cs = when { ct.contains("gbk") || ct.contains("gb2312") || ct.contains("gb18030") -> "GB18030"; ct.contains("big5") -> "Big5"; else -> null }
            return if (cs != null) String(d, Charset.forName(cs)) else String(d, Charsets.UTF_8)
        }

        fun m3u8(text: String, base: String): JSONObject {
            fun abs(s: String) = try { if (base.isEmpty()) s else URI(base).resolve(s.replace(" ", "%20")).toString() } catch (_: Exception) { s }
            fun attrs(line: String): Map<String, String> = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)").findAll(line).associate { it.groupValues[1] to it.groupValues[2].trim('"') }
            val variants = JSONArray(); val segments = JSONArray(); var key: JSONObject? = null
            var pv: Map<String, String>? = null; var pd: Double? = null
            for (raw in text.lines()) {
                val line = raw.trim()
                when {
                    line.startsWith("#EXT-X-STREAM-INF:") -> pv = attrs(line.drop(18))
                    line.startsWith("#EXTINF:") -> pd = line.drop(8).split(",").first().toDoubleOrNull()
                    line.startsWith("#EXT-X-KEY:") -> { val at = attrs(line.drop(11)); key = JSONObject().put("method", at["METHOD"] ?: "").put("uri", at["URI"]?.let(::abs) ?: "").put("iv", at["IV"] ?: "") }
                    !line.startsWith("#") && line.isNotEmpty() -> {
                        val v = pv
                        if (v != null) { variants.put(JSONObject().put("url", abs(line)).put("bandwidth", v["BANDWIDTH"]?.toIntOrNull() ?: 0).put("resolution", v["RESOLUTION"] ?: "").put("name", v["NAME"] ?: "")); pv = null }
                        else { segments.put(JSONObject().put("url", abs(line)).put("duration", pd ?: 0.0)); pd = null }
                    }
                }
            }
            return JSONObject().put("variants", variants).put("segments", segments).also { o -> key?.let { o.put("key", it) } }
        }
    }
}

/** Dean Edwards packer unpacker — pure string substitution, never runs remote JS (iOS JSUnpacker). */
object JSUnpacker {
    fun unpack(script: String): String? {
        val m = Regex("eval\\(function\\(p,a,c,k,e,d\\)\\{.*?\\}\\('(.*?)',\\s*(\\d+),\\s*(\\d+),\\s*'([^']*)'\\s*\\.split\\('\\|'\\)", RegexOption.DOT_MATCHES_ALL).find(script) ?: return null
        val a = m.groupValues[2].toIntOrNull() ?: return null; val c = m.groupValues[3].toIntOrNull() ?: return null
        if (a <= 1 || a > 62 || c < 0 || c > 200_000) return null
        val keys = m.groupValues[4].split("|")
        val lookup = HashMap<String, String>()
        for (i in 0 until c) { val k = toBase(i, a); lookup[k] = if (i < keys.size && keys[i].isNotEmpty()) keys[i] else k }
        return Regex("\\b(\\w+)\\b").replace(m.groupValues[1]) { lookup[it.value] ?: it.value }.replace("\\'", "'")
    }
    private fun toBase(n0: Int, base: Int): String {
        val digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        if (n0 == 0) return "0"; var n = n0; val sb = StringBuilder()
        while (n > 0) { sb.insert(0, digits[n % base]); n /= base }
        return sb.toString()
    }
}
