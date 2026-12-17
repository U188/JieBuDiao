package com.iduanju.jiebudiao.core.plugin

import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.core.util.ProviderException
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.HostAccess
import org.graalvm.polyglot.Source
import org.graalvm.polyglot.proxy.ProxyExecutable
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import java.util.Base64

class PluginHostTest {
    @Test fun requestCookiesAreNotReintroducedAfterCrossOriginRedirect() {
        val h = host()
        val seen = mutableListOf<Pair<String, String?>>()
        h.requestFixture = { _, url, headers ->
            seen += url to headers.entries.firstOrNull { it.key.equals("cookie", true) }?.value
            when (url) {
                "https://a.example/start" -> Triple(302, mapOf("location" to "https://b.example/next"), byteArrayOf())
                "https://b.example/next" -> Triple(302, mapOf("location" to "https://a.example/final"), byteArrayOf())
                else -> Triple(200, emptyMap(), byteArrayOf())
            }
        }

        h.handle("http.request", JSONObject().put("url", "https://a.example/start")
            .put("cookies", JSONObject().put("session", "secret")).toString())

        assertEquals(3, seen.size)
        assertEquals("session=secret", seen[0].second)
        assertNull("cross-origin target must not receive request cookie", seen[1].second)
        assertNull("cookie must stay disabled after redirecting back to its initial origin", seen[2].second)
    }

    @Test fun requestCookiesSurviveSameOriginRedirect() {
        val h = host()
        val seen = mutableListOf<String?>()
        h.requestFixture = { _, url, headers ->
            seen += headers.entries.firstOrNull { it.key.equals("cookie", true) }?.value
            if (url == "https://a.example/start") Triple(302, mapOf("location" to "/next"), byteArrayOf())
            else Triple(200, emptyMap(), byteArrayOf())
        }

        h.handle("http.request", JSONObject().put("url", "https://a.example/start")
            .put("cookies", JSONObject().put("session", "secret")).toString())

        assertEquals(listOf("session=secret", "session=secret"), seen)
    }

    @Test fun crossOriginRedirectStripsSecretsWithoutRevivingAcrossHops() {
        val h = host()
        val seen = mutableListOf<Map<String, String>>()
        h.requestFixture = { _, url, headers ->
            seen += headers.mapKeys { it.key.lowercase() }
            when (url) {
                "https://a.example/start" -> Triple(302, mapOf("location" to "https://b.example/next"), byteArrayOf())
                "https://b.example/next" -> Triple(302, mapOf("location" to "https://c.example/final"), byteArrayOf())
                else -> Triple(200, emptyMap(), "ok".toByteArray())
            }
        }
        h.handle("http.request", JSONObject().put("url", "https://a.example/start").put("headers", JSONObject()
            .put("Authorization", "Bearer X").put("X-API-Key", "K").put("X-Session-Id", "S")
            .put("User-Agent", "UA").put("Accept", "video/*").put("Referer", "https://origin.example/" )).toString())
        assertEquals(3, seen.size)
        assertTrue(seen[0].containsKey("authorization")); assertTrue(seen[0].containsKey("x-api-key"))
        for (index in 1..2) {
            for (name in listOf("authorization", "x-api-key", "x-session-id", "referer")) assertFalse("$name hop $index", seen[index].containsKey(name))
            assertEquals("UA", seen[index]["user-agent"]); assertEquals("video/*", seen[index]["accept"])
        }
    }

    @Test fun sameOriginRedirectRetainsCredentials() {
        val h = host()
        val seen = mutableListOf<Map<String, String>>()
        h.requestFixture = { _, url, headers ->
            seen += headers.mapKeys { it.key.lowercase() }
            if (url == "https://a.example/start") Triple(302, mapOf("location" to "/next"), byteArrayOf())
            else Triple(200, emptyMap(), byteArrayOf())
        }
        h.handle("http.request", JSONObject().put("url", "https://a.example/start").put("headers", JSONObject().put("Authorization", "Bearer X")).toString())
        assertEquals(2, seen.size); assertEquals("Bearer X", seen[1]["authorization"])
    }
    private val manifestJSON = """{"schema":1,"id":"com.example.test.video","name":"Test","version":"1.0.0","author":{"name":"t"},
        "type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js","permissions":{"http":["*.example.com"],"media":["cdn.example.net"],"storage":true},
        "capabilities":["home","detail","play"],"settings":[{"key":"token","name":"T","type":"secret"},{"key":"lang","name":"L","type":"select","default":"zh","options":["zh","en"]}]}"""

    private fun host(): PluginHost {
        val m = PluginManifest.decode(manifestJSON)
        return PluginHost(m, Files.createTempDirectory("plg").toFile(), secrets = { if (it == "token") "S3CRET" else null })
    }

    @Test fun manifestLiveRequiresOnlyPlay() {
        fun m(caps: String) = PluginManifest.decode(
            """{"schema":1,"id":"com.test.live","name":"L","version":"1.0.0","author":{"name":"t"},"type":"live",
               "adult":false,"minAppVersion":"1.6.50","entry":"main.js","permissions":{"http":["a.example.com"]},
               "capabilities":$caps}"""
        )
        // Install-time compat: a play-only live manifest stays installable (detail is a runtime need).
        assertEquals(emptyList<String>(), m("""["play"]""").problems())
        assertTrue(m("""[]""").problems().contains("type=live 必须实现 play"))
        assertFalse(m("""["play"]""").problems().contains("type=live 必须实现 detail"))
    }

    @Test fun categoriesNestUpToHostCapOfThreeLevels() {
        fun cats(json: String) = PluginOut.categories(org.json.JSONArray(json))
        val tree = cats("""[{"id":"a","name":"A","children":[{"id":"a1","name":"A1","children":[
            {"id":"a1x","name":"A1X","children":[{"id":"deep","name":"Deep"}]}]}]}]""")
        assertEquals(1, tree.size)
        assertEquals("a", tree[0].id)
        assertEquals("selectable defaults to true for existing plugins", true, tree[0].selectable)
        assertEquals(listOf("a1"), tree[0].children.map { it.id })
        // Group-only nodes keep selectable=false so hosts expand instead of requesting their id.
        assertEquals(false, cats("""[{"id":"g","name":"G","selectable":false,"children":[{"id":"g1","name":"G1"}]}]""")[0].selectable)
        assertEquals(listOf("a1x"), tree[0].children[0].children.map { it.id })
        // Host cap: the 4th level is truncated away instead of being honored.
        assertTrue(tree[0].children[0].children[0].children.isEmpty())
        // Flat categories keep working unchanged.
        val flat = cats("""[{"id":"x","name":"X"},{"id":"y","name":"Y"}]""")
        assertEquals(listOf("x", "y"), flat.map { it.id })
        assertTrue(flat.all { it.children.isEmpty() })
    }

    @Test fun credentialURLsAllowedButHeaderInjectionRejected() {
        val h=host();h.fixture={_,_->Triple(200,emptyMap(),ByteArray(0))}
        // Address gates are open: userinfo, private/loopback/link-local IPs,
        // undeclared domains and non-standard ports all pass.
        for (url in listOf(
            "https://u:p@www.example.com/", "http://user:pass@192.168.1.1:8080/",
            "https://127.0.0.1/", "http://10.0.0.1:8080/", "http://169.254.1.1/",
            "http://[::1]:8080/", "https://evil.net/", "https://www.example.com:8443/",
            "http://9.9.9.9:8080/",
        )) assertTrue(url, h.allowed(url))
        assertFalse(h.allowed("ftp://www.example.com/"))
        val headers=PluginOut.headers(JSONObject().put("Referer","safe\r\nInjected: yes").put("User-Agent","safe").put("Authorization","blocked"))
        assertFalse(headers.containsKey("Referer"));assertFalse(headers.containsKey("Authorization"));assertEquals("safe",headers["User-Agent"])
    }

    @Test fun manifestAndBundle() {
        val m = PluginManifest.decode(manifestJSON)
        assertEquals(emptyList<String>(), m.problems())
        val bad = PluginManifest.decode(manifestJSON.replace("\"com.example.test.video\"", "\"Bad\"").replace("\"*.example.com\"", "\"1.2.3.4\""))
        // id structure still checked; http declarations are informational (IP allowed).
        assertTrue(bad.problems().any { it.startsWith("id") })
        assertFalse(bad.problems().any { it.startsWith("域名格式不对") })
        val noPlay = PluginManifest.decode(manifestJSON.replace("\"play\"]", "\"search\"]"))
        assertTrue(noPlay.problems().contains("type=video 必须实现 play"))
        try { PluginManifest.decode(JSONObject(manifestJSON).put("compat", "tvbox")); fail() } catch (e: PluginException) { assertTrue(e.message!!.contains("idj1")) }
        val b = PluginBundle.parse(JSONObject().put("manifest", JSONObject(manifestJSON)).put("files", JSONObject().put("main.js", "export default { home() {} }")).toString())
        assertTrue(PluginGlue.script(b.source).contains("globalThis.__plugin = { home"))
        try { PluginGlue.script("import x from 'y'\nexport default {}"); fail() } catch (_: PluginException) {}
        // Shorthand flat-string integrity (e.g. moytv plugin packs)
        val src = "export default { home() {} }"
        val goodHash = PluginManifest.fileHash(src.toByteArray())
        val goodStr = JSONObject().put("manifest", JSONObject(manifestJSON).put("integrity", goodHash)).put("files", JSONObject().put("main.js", src)).toString()
        assertEquals(goodHash, PluginBundle.parse(goodStr).manifest.integrityHash)
        val badStr = JSONObject().put("manifest", JSONObject(manifestJSON).put("integrity", "sha256-AAAA")).put("files", JSONObject().put("main.js", src)).toString()
        try { PluginBundle.parse(badStr); fail("mismatched string integrity must fail") } catch (_: PluginException) {}
        assertFalse("authorization" in PluginHost.FORBIDDEN_HEADERS)
        // Shipped app bundle must have zero bundled .idjplugin files
        val bundledFiles = File("../../STV/Resources/Plugins").takeIf { it.isDirectory }
            ?.listFiles { f -> f.name.endsWith(".idjplugin") }.orEmpty()
        assertEquals("STV/Resources/Plugins must not contain bundled third-party plugins", 0, bundledFiles.size)

        // External packages live in a separate repository and are opt-in for application tests.
        val pluginRepo = System.getenv("IDJ_PLUGIN_REPO")
        org.junit.Assume.assumeTrue("external plugin repository is not configured; set IDJ_PLUGIN_REPO", !pluginRepo.isNullOrBlank())
        val localDir = File(pluginRepo!!, "packages")
        org.junit.Assume.assumeTrue("IDJ_PLUGIN_REPO/packages contains no packed plugins", localDir.isDirectory)
        val localFiles = localDir.listFiles { f -> f.name.endsWith(".idjplugin") }.orEmpty()
        org.junit.Assume.assumeTrue("IDJ_PLUGIN_REPO/packages contains no packed plugins", localFiles.isNotEmpty())
        val foundNovels = HashSet<String>()
        localFiles.forEach { f ->
            val pb = PluginBundle.parse(f.readText())
            assertEquals("manifest problems in ${f.name}", emptyList<String>(), pb.manifest.problems())
            PluginGlue.script(pb.source)
            if (pb.manifest.id == "com.iduanju.hongguo") {
                assertFalse(pb.manifest.adult)
                assertEquals(PluginType.shortdrama, pb.manifest.type)
                assertTrue(pb.manifest.login)
                assertEquals("https://hongguoduanju.com/", pb.manifest.loginUrl)
                assertTrue(pb.manifest.cookieShare.isNotEmpty())
                val requiredCaps = setOf(
                    "home", "category", "search", "suggestions", "detail", "play", "danmaku",
                    "filterPanel", "peopleRank", "person",
                    "authQrStart", "authQrPoll", "accountProfile", "accountLogout",
                    "accountHistory", "accountReportProgress", "accountFavorites", "accountSetFavorite",
                )
                assertTrue("missing caps: ${requiredCaps - pb.manifest.capabilities}", pb.manifest.capabilities.containsAll(requiredCaps))
            } else if (pb.manifest.type == PluginType.music) {
                assertFalse(pb.manifest.adult)
                assertTrue(pb.manifest.capabilities.containsAll(setOf("play", "search", "charts", "lyrics")))
            } else if (pb.manifest.type == PluginType.novel) {
                foundNovels += pb.manifest.id
                assertFalse(pb.manifest.adult)
                // SPEC_ZH §6.6: 小说插件必须实现详情 → 目录 → 正文这条链路。
                assertTrue(
                    "novel plugin ${pb.manifest.id} missing exports",
                    pb.manifest.capabilities.containsAll(setOf("detail", "chapters", "content")),
                )
            } else if (pb.manifest.id in setOf("com.iduanju.comic.baozimh", "com.iduanju.comic.mangadex")) {
                assertFalse(pb.manifest.adult)
                assertEquals(PluginType.comic, pb.manifest.type)
            }
        }
        // The external repository can publish any reviewed subset; every package present above was validated.
        if (foundNovels.isNotEmpty()) {
            assertTrue(
                "unexpected novel packs: $foundNovels",
                foundNovels.all { it == "com.iduanju.novel.fanqie" },
            )
        }
    }

    @Test fun loginUrlCookieShareAndSessionPersistence() {
        val validJson = """{
            "schema":1,"id":"com.example.login","name":"LoginTest","version":"1.0.0","author":{"name":"t"},
            "type":"shortdrama","adult":false,"minAppVersion":"1.6","entry":"main.js",
            "loginUrl":"https://auth.example.com/login",
            "permissions":{
                "http":["auth.example.com","api.example.com","other.example.com"],
                "login":true,
                "cookieShare":[{"from":"auth.example.com","to":["api.example.com"],"names":["sessionid","uid_tt","secure_session"]}]
            },
            "capabilities":["home","detail","play"]
        }"""
        val m = PluginManifest.decode(validJson)
        assertEquals(emptyList<String>(), m.problems())

        // loginUrl / cookieShare are informational: http or undeclared loginUrl,
        // cookieShare outside http, and cookieShare without login all install.
        assertEquals(emptyList<String>(), PluginManifest.decode(validJson.replace("\"login\":true", "\"login\":false")).problems())
        assertEquals(emptyList<String>(), PluginManifest.decode(validJson.replace("\"api.example.com\"],\"names\"", "\"evil.net\"],\"names\"")).problems())
        assertEquals(emptyList<String>(), PluginManifest.decode(validJson.replace("https://auth.example.com/login", "http://auth.example.com/login")).problems())
        assertEquals(emptyList<String>(), PluginManifest.decode(validJson.replace("https://auth.example.com/login", "https://evil.net/login")).problems())
        // Structural cookie-name check remains.
        assertTrue(PluginManifest.decode(validJson.replace("\"sessionid\",\"uid_tt\"", "\"*\"")).problems().isNotEmpty())

        // Runtime host: host.has + cookieShare forwarding + session persistence across reloads + clearCookies
        val dir = Files.createTempDirectory("plg-login").toFile()
        val h1 = PluginHost(m, dir)
        assertEquals("true", h1.handle("host.has", JSONObject().put("cap", "http.direct").toString()))
        assertEquals("true", h1.handle("host.has", JSONObject().put("cap", "cookieShare").toString()))
        assertEquals("true", h1.handle("host.has", JSONObject().put("cap", "cookie").toString()))
        assertEquals("true", h1.handle("host.has", JSONObject().put("cap", "http.cookies").toString()))

        h1.importCookies("https://auth.example.com/", "sessionid=S1; uid_tt=U1; private_only=NOPE")
        h1.importCookiesJson(JSONArray().put(JSONObject()
            .put("name", "secure_session").put("value", "S2").put("domain", "auth.example.com")
            .put("path", "/").put("secure", true)
            .put("expiresMs", System.currentTimeMillis() + 30L * 24 * 60 * 60_000L)))
        val importedCount = h1.importCookiesJson(JSONArray()
            .put(JSONObject().put("name", "counted").put("value", "yes").put("domain", "auth.example.com"))
            .put(JSONObject().put("name", "").put("value", "skip").put("domain", "auth.example.com"))
            .put(JSONObject().put("name", "expired").put("value", "skip").put("domain", "auth.example.com")
                .put("expiresMs", System.currentTimeMillis() - 1))
            .put(JSONObject().put("name", "bad-domain").put("value", "skip").put("domain", "not a domain")))
        assertEquals(1, importedCount)
        assertEquals("yes", h1.cookiesForUrl("https://auth.example.com/").first { it.name == "counted" }.value)
        assertEquals("\"S1\"", h1.handle("cookie.get", JSONObject().put("url", "https://api.example.com/v1/user").put("name", "sessionid").toString()))
        assertEquals("null", h1.handle("cookie.get", JSONObject().put("url", "https://api.example.com/v1/user").put("name", "private_only").toString()))
        h1.handle("cookie.set", JSONObject().put("url", "https://api.example.com/").put("name", "os").put("value", "pc").toString())
        assertEquals("\"pc\"", h1.handle("cookie.get", JSONObject().put("url", "https://api.example.com/").put("name", "os").toString()))

        val apiCookies = h1.cookiesForUrl("https://api.example.com/v1/user").associate { it.name to it.value }
        assertEquals(mapOf("sessionid" to "S1", "uid_tt" to "U1", "secure_session" to "S2", "os" to "pc"), apiCookies)
        assertTrue("other.example.com must not receive shared cookies", h1.cookiesForUrl("https://other.example.com/v1").isEmpty())
        // Non-secure cookieShare forwarding remains available over HTTP.
        assertEquals("S1", h1.cookiesForUrl("http://api.example.com:8080/v1").firstOrNull { it.name == "sessionid" }?.value)
        assertEquals("S2", h1.cookiesForUrl("https://api.example.com/v1").firstOrNull { it.name == "secure_session" }?.value)
        assertNull("Secure cookieShare must not forward over HTTP, even on a non-standard port",
            h1.cookiesForUrl("http://api.example.com:8080/v1").firstOrNull { it.name == "secure_session" })

        // Non-login plugin cannot call cookie.get or cookie.set
        try {
            host().handle("cookie.get", JSONObject().put("url", "https://www.example.com/").put("name", "a").toString())
            fail("expected E_PERMISSION for cookie.get without login=true")
        } catch (e: PluginException) {
            assertEquals("E_PERMISSION", e.code)
        }

        // Reload in a fresh PluginHost instance on the same directory
        val h2 = PluginHost(m, dir)
        val reloaded = h2.cookiesForUrl("https://api.example.com/v1/user").associate { it.name to it.value }
        assertEquals(mapOf("sessionid" to "S1", "uid_tt" to "U1", "secure_session" to "S2", "os" to "pc"), reloaded)

        // Portable JSON export/import round-trip + clear
        val exported = h2.exportCookiesJson()
        val h3 = PluginHost(m, Files.createTempDirectory("plg-login-copy").toFile())
        h3.importCookiesJson(exported)
        assertEquals(mapOf("sessionid" to "S1", "uid_tt" to "U1", "secure_session" to "S2", "os" to "pc"), h3.cookiesForUrl("https://api.example.com/v1/user").associate { it.name to it.value })

        h2.clearCookies()
        assertTrue(h2.cookiesForUrl("https://api.example.com/v1/user").isEmpty())
        assertTrue(PluginHost(m, dir).cookiesForUrl("https://api.example.com/v1/user").isEmpty())
    }

    @Test fun domainPolicy() {
        // Informational declarations: DomainPolicy allows every host, and
        // host.allowed passes any http/https address (only scheme is checked).
        val p = DomainPolicy(listOf("*.example.com", "exact.org"))
        for (host in listOf("example.com", "a.b.example.com", "exact.org", "www.exact.org",
            "badexample.com", "example.com.evil.net", "127.0.0.1", "192.168.1.1"))
            assertTrue(host, p.allows(host))
        val h = host()
        assertTrue(h.allowed("https://evil.net/")); assertFalse(h.allowed("ftp://www.example.com/"))
        assertTrue(h.allowed("https://www.example.com:8443/")); assertTrue(h.allowed("https://127.0.0.1/"))
    }

    @Test fun cryptoCodecHtmlM3u8() {
        val h = host()
        fun call(n: String, a: JSONObject) = h.handle(n, a.toString())
        assertEquals("\"5d41402abc4b2a76b9719d911017c592\"", call("crypto.hash", JSONObject().put("alg", "md5").put("data", "hello")))
        assertEquals("\"9307b3b915efb5171ff14d8cb55fbcc798c6c0ef1456d66ded1a6aa723a58b7b\"", call("crypto.hmac", JSONObject().put("alg", "sha256").put("key", "key").put("data", "hello")))
        val key = "k".repeat(16); val iv = "v".repeat(16)
        val ct = JSONArray("[" + call("crypto.aes", JSONObject().put("op", "encrypt").put("mode", "cbc").put("key", key).put("iv", iv).put("data", "秘密 text")) + "]").getString(0)
        assertEquals("\"秘密 text\"", call("crypto.aes", JSONObject().put("op", "decrypt").put("mode", "cbc").put("key", key).put("iv", iv).put("data", ct)))
        assertEquals("\"aGk=\"", call("codec.convert", JSONObject().put("data", "hi").put("from", "utf8").put("to", "base64")))
        assertEquals("\"6869\"", call("codec.convert", JSONObject().put("data", "hi")))
        val doc = call("html.parse", JSONObject().put("text", "<div class=a><a href='/x/1'>One</a><a href='/x/2'>Two</a></div>").put("base", "https://www.example.com/list"))!!.toInt()
        val links = JSONArray(call("html.select", JSONObject().put("id", doc).put("q", "div.a a")))
        assertEquals(2, links.length())
        assertEquals("\"Two\"", call("html.text", JSONObject().put("id", links.getInt(1))))
        assertEquals("\"/x/1\"", call("html.attr", JSONObject().put("id", links.getInt(0)).put("k", "href")))
        assertEquals("\"https://www.example.com/x/1\"", call("html.attr", JSONObject().put("id", links.getInt(0)).put("k", "abs:href")))
        assertEquals("\"https://www.example.com/a/b.m3u8\"", call("url.resolve", JSONObject().put("base", "https://www.example.com/a/index.html").put("rel", "b.m3u8")))
        val m3 = JSONObject(call("m3u8.parse", JSONObject().put("text", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1280x720\nmid/index.m3u8\n").put("base", "https://cdn.example.net/v/master.m3u8")))
        assertEquals("https://cdn.example.net/v/mid/index.m3u8", m3.getJSONArray("variants").getJSONObject(0).getString("url"))
        val packed = "eval(function(p,a,c,k,e,d){e=function(c){return c};return p}('0 1=\\'2\\'',3,3,'var|src|https'.split('|'),0,{}))"
        assertEquals("\"var src='https'\"", call("codec.unpack", JSONObject().put("js", packed)))
        call("storage.set", JSONObject().put("k", "a").put("v", JSONObject().put("n", 1)))
        assertEquals("{\"n\":1}", call("storage.get", JSONObject().put("k", "a")))
        val st = JSONObject(call("settings.all", JSONObject())!!)
        assertEquals("@@secret:token@@", st.getString("token")); assertEquals("zh", st.getString("lang"))
        try { call("nope", JSONObject()); fail() } catch (e: PluginException) { assertEquals("E_UNSUPPORTED", e.code) }
    }

    @Test fun pluginMediaTransformsDecodeEncodedKeysAndHexData() {
        val plain = "image bytes 世界".toByteArray(Charsets.UTF_8)
        val xorKey = byteArrayOf(0x01, 0x23, 0xFE.toByte())
        fun obfuscate(key: ByteArray): ByteArray = plain.copyOf().also { out ->
            out.indices.forEach { i -> out[i] = (out[i].toInt() xor key[i % key.size].toInt()).toByte() }
        }
        val keyHex = xorKey.joinToString("") { "%02x".format(it) }
        val keyBase64 = Base64.getEncoder().encodeToString(xorKey)
        val obfuscated = obfuscate(xorKey)
        assertArrayEquals(plain, PluginMedia.xor(JSONObject().put("key", keyHex).put("keyEncoding", "hex"), obfuscated))
        assertArrayEquals(plain, PluginMedia.xor(JSONObject().put("key", keyBase64).put("keyEncoding", "base64").put("maxBytes", 1000), obfuscated))
        assertArrayEquals(byteArrayOf(0, 15, 0xAB.toByte()), PluginMedia.hex("000fab".toByteArray()))
        try {
            PluginMedia.hex("00xz".toByteArray())
            fail("malformed hex must fail")
        } catch (e: PluginException) { assertEquals("E_INTERNAL", e.code) }

        val key = "0123456789abcdef".toByteArray(Charsets.UTF_8)
        val iv = "fedcba9876543210".toByteArray(Charsets.UTF_8)
        val encrypted = PluginHost.aes(true, "cbc", key, iv, plain, true)
        val prefixed = iv + encrypted
        val direct = PluginMedia.aes(JSONObject().put("key", String(key)).put("ivFromPrefix", true), prefixed)
        assertArrayEquals(plain, direct)
        // The existing base64 input mode decodes before extracting the IV prefix.
        val prefixedBase64 = Base64.getEncoder().encodeToString(prefixed).toByteArray(Charsets.UTF_8)
        val encoded = PluginMedia.aes(JSONObject().put("key", String(key)).put("ivFromPrefix", true).put("encoding", "base64"), prefixedBase64)
        assertArrayEquals(plain, encoded)
        try {
            PluginMedia.aes(JSONObject().put("key", String(key)).put("ivFromPrefix", true), ByteArray(15))
            fail("short IV prefix must fail")
        } catch (e: PluginException) { assertEquals("E_INTERNAL", e.code) }
    }

    @Test fun httpRedirectPassThroughAndSecrets() {
        val h = host()
        val seen = ArrayList<String>()
        h.fixture = { m, u -> seen += "$m $u"
            when {
                u.endsWith("/start") -> Triple(302, mapOf("location" to "https://cdn.example.com/next"), ByteArray(0))
                u.endsWith("/next") -> Triple(200, mapOf("content-type" to "application/json"), "{\"ok\":true}".toByteArray())
                u.endsWith("/leak") -> Triple(302, mapOf("location" to "https://evil.net/steal"), ByteArray(0))
                u == "https://evil.net/steal" -> Triple(200, mapOf("content-type" to "text/plain"), "cross".toByteArray())
                u.endsWith("/direct") -> Triple(200, mapOf("content-type" to "text/plain"), "lan".toByteArray())
                else -> null
            }
        }
        val r = JSONObject(h.handle("http.request", JSONObject().put("url", "https://www.example.com/start").put("responseType", "json").toString())!!)
        assertEquals(200, r.getInt("status")); assertEquals(true, r.getJSONObject("body").getBoolean("ok")); assertEquals("https://cdn.example.com/next", r.getString("url"))
        // Redirects to undeclared domains and direct private-IP requests pass.
        val cross = JSONObject(h.handle("http.request", JSONObject().put("url", "https://www.example.com/leak").toString())!!)
        assertEquals("cross", cross.getString("body"))
        val lan = JSONObject(h.handle("http.request", JSONObject().put("url", "http://user:pass@192.168.1.1:8080/direct").toString())!!)
        assertEquals("lan", lan.getString("body"))
        assertTrue(seen.any { it.contains("evil.net") })
        h.beginCall()
        repeat(PluginHost.MAX_REQUESTS_PER_CALL) { runCatching { h.handle("http.request", JSONObject().put("url", "https://www.example.com/next").toString()) } }
        try { h.handle("http.request", JSONObject().put("url", "https://www.example.com/next").toString()); fail() } catch (e: PluginException) { assertEquals("E_RATE_LIMIT", e.code) }
    }

    @Test fun seasonParserHandlesSubtitleSuffixesAndSpinoffs() {
        val sp = com.iduanju.jiebudiao.core.hongguo.SeasonParser
        val s1 = com.iduanju.jiebudiao.core.hongguo.HGSeries(seriesId = "s1", title = "和离后我带女儿横扫魔域", episodeCount = 1000)
        val s3 = com.iduanju.jiebudiao.core.hongguo.HGSeries(seriesId = "s3", title = "和离后我带女儿横扫魔域第三季完结篇", episodeCount = 520)
        val s2 = com.iduanju.jiebudiao.core.hongguo.HGSeries(seriesId = "s2", title = "和离后我带女儿横扫魔域第二季", episodeCount = 521)
        val spin = com.iduanju.jiebudiao.core.hongguo.HGSeries(seriesId = "s_spin", title = "和离后我带女儿横扫魔域番外篇", episodeCount = 12)

        val p3 = sp.parse(s3.title)
        assertEquals("和离后我带女儿横扫魔域", p3.base)
        assertEquals(3, p3.number)
        assertTrue(p3.explicit)
        assertFalse(sp.parse("春风四季").explicit)

        val sorted = sp.sorted(listOf(s3, spin, s2, s1))
        assertEquals(listOf("s1", "s2", "s3", "s_spin"), sorted.map { it.seriesId })
        assertEquals("第1季", sp.label(s1, sorted))
        assertEquals("第2季", sp.label(s2, sorted))
        assertEquals("第3季", sp.label(s3, sorted))
        assertEquals("番外", sp.label(spin, sorted))
    }

    @Test fun detailBlocksAndIsHomeCategoryParsedWithoutDomainGuard() {
        val cats = PluginOut.categories(JSONArray("""[{"id":"home","name":"首页","isHome":true},{"id":"hot","name":"热门"}]"""))
        assertEquals(2, cats.size)
        assertTrue(cats[0].isHome)
        assertFalse(cats[1].isHome)

        val m = PluginManifest.decode(manifestJSON)
        val policy = DomainPolicy(m.mediaDomains + m.httpDomains)
        val rawBlocks = JSONArray("""[
            { "type": "text", "text": "小标题", "style": "heading" },
            { "type": "text", "text": "正文第一行\n正文第二行" },
            { "type": "image", "url": "https://cdn.example.net/1.jpg", "caption": "图1" },
            { "type": "image", "url": "https://evil.invalid/blocked.jpg" },
            { "type": "video", "url": "https://cdn.example.net/v1.m3u8", "format": "hls", "poster": "https://cdn.example.net/p.jpg", "caption": "视频1" },
            { "type": "video", "url": "http://127.0.0.1/local.mp4" }
        ]""")
        val blocks = PluginVideo.parseBlocks(rawBlocks, policy, m.id, skipDns = true)
        // Undeclared-domain image and loopback video blocks pass through too.
        assertEquals(6, blocks.size)
        val b0 = blocks[0] as com.iduanju.jiebudiao.core.hongguo.HGDetailBlock.Text
        assertEquals("小标题", b0.text)
        assertTrue(b0.heading)
        val b1 = blocks[1] as com.iduanju.jiebudiao.core.hongguo.HGDetailBlock.Text
        assertTrue(b1.text.contains("\n"))
        assertFalse(b1.heading)
        val b2 = blocks[2] as com.iduanju.jiebudiao.core.hongguo.HGDetailBlock.Image
        assertEquals("图1", b2.caption)
        val b3 = blocks[3] as com.iduanju.jiebudiao.core.hongguo.HGDetailBlock.Image
        assertEquals("https://evil.invalid/blocked.jpg", PluginMedia.parse(b3.url)!!.url)
        val b4 = blocks[4] as com.iduanju.jiebudiao.core.hongguo.HGDetailBlock.Video
        assertEquals("https://cdn.example.net/v1.m3u8", b4.url)
        assertEquals("hls", b4.format)
        assertEquals("视频1", b4.caption)
        val b5 = blocks[5] as com.iduanju.jiebudiao.core.hongguo.HGDetailBlock.Video
        assertEquals("http://127.0.0.1/local.mp4", b5.url)
    }

    @Test fun dynamicDomainPermissionHookNeverPrompts() {
        assertEquals("*.911bl2026.xyz", DomainRule.suggestedWildcard("api.911bl2026.xyz"))
        assertEquals("*.example.com.cn", DomainRule.suggestedWildcard("img.example.com.cn"))
        assertNull(DomainRule.suggestedWildcard("demo.pages.dev"))
        assertEquals("*.demo.pages.dev", DomainRule.suggestedWildcard("api.demo.pages.dev"))
        assertNull(DomainRule.suggestedWildcard("127.0.0.1"))

        val h = host()
        h.fixture = { _, u ->
            if (u == "https://www.example.com/jump") {
                Triple(302, mapOf("location" to "https://redir.mirror2026.xyz/final"), ByteArray(0))
            } else {
                Triple(200, mapOf("content-type" to "text/plain"), "ok:$u".toByteArray())
            }
        }
        // Undeclared domains pass passively and actively, with no prompt ever.
        assertEquals("true", h.handle("http.allowed", JSONObject().put("url", "https://api.mirror2026.xyz/a").toString()))
        val r1 = JSONObject(h.handle("http.request", JSONObject().put("url", "https://api.mirror2026.xyz/a").toString())!!)
        assertEquals("ok:https://api.mirror2026.xyz/a", r1.getString("body"))
        val r2 = JSONObject(h.handle("http.request", JSONObject().put("url", "https://www.example.com/jump").toString())!!)
        assertEquals("ok:https://redir.mirror2026.xyz/final", r2.getString("body"))
        for (url in listOf("https://denied.test/x", "https://127.0.0.1/", "http://user:pass@192.168.1.1:8080/x")) {
            val r = JSONObject(h.handle("http.request", JSONObject().put("url", url).toString())!!)
            assertEquals("ok:$url", r.getString("body"))
        }
        // No consent hooks exist anymore: nothing prompts, extra domains are
        // only whatever the constructor was given (none here).
        assertEquals(emptyList<String>(), h.currentExtraDomains())
    }

    // ---- controlled endpoints (permissions.endpoints) + codec.deflate/inflate + crypto.ecdh ----
    // Endpoint IPs below are declaration fixtures only: every request goes through the
    // fake fixture / check(), so no test ever touches the real network.

    private fun endpointManifest(http: String?, endpoints: String?): PluginManifest {
        val parts = listOfNotNull(
            http?.let { "\"http\":$it" },
            endpoints?.let { "\"endpoints\":$it" },
        ).joinToString(",")
        return PluginManifest.decode(
            """{"schema":1,"id":"com.example.endpoint","name":"Endpoint","version":"1.0.0","author":{"name":"t"},
               "type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js",
               "permissions":{$parts},"capabilities":["detail","play"]}"""
        )
    }

    private fun endpointHost(): PluginHost {
        val m = endpointManifest(
            """["*.example.com"]""",
            """[{"scheme":"http","host":"8.8.8.8","port":8080}]""",
        )
        assertEquals(emptyList<String>(), m.problems())
        return PluginHost(m, Files.createTempDirectory("plg-ep").toFile())
    }

    @Test fun manifestEndpointsValidation() {
        // Each declaration shape is legal (http/https, standard + nonstandard ports,
        // scheme case-normalized) and parses to its canonical form. There is no
        // count limit: multiple endpoints are legal as long as every entry is
        // individually valid (duplicate/private entries still rejected below).
        val ok = endpointManifest(
            """["*.example.com"]""",
            """[{"scheme":"http","host":"8.8.8.8","port":8080},
                {"scheme":"https","host":"1.1.1.1","port":8443},
                {"scheme":"http","host":"9.9.9.9","port":80},
                {"scheme":"HTTPS","host":"8.8.4.4","port":443}]""",
        )
        assertEquals(emptyList<String>(), ok.problems())
        assertEquals(
            listOf("http://8.8.8.8:8080", "https://1.1.1.1:8443", "http://9.9.9.9:80", "https://8.8.4.4:443"),
            ok.endpoints.map { it.canonical },
        )
        // A single legal declaration is fully valid.
        assertEquals(emptyList<String>(), endpointManifest(
            """["*.example.com"]""", """[{"scheme":"https","host":"1.1.1.1","port":8443}]"""
        ).problems())

        fun problemsFor(endpoints: String) =
            endpointManifest("""["*.example.com"]""", endpoints).problems()
        fun ep(scheme: String, host: String, port: String) =
            """[{"scheme":"$scheme","host":"$host","port":$port}]"""

        // Private / loopback / link-local / CGNAT / reserved endpoint hosts are
        // informational declarations now and install fine.
        for (ip in listOf(
            "10.0.0.1", "172.16.0.1", "192.168.1.1", "127.0.0.1", "169.254.1.1",
            "100.64.0.1", "224.0.0.1", "0.0.0.0",
        )) {
            assertEquals("$ip must be allowed", emptyList<String>(), problemsFor(ep("http", ip, "8080")))
        }
        // Domain / IPv6 / non-canonical hosts are allowed; empty host is structural.
        for (host in listOf("example.com", "api.example.com", "::1", "008.8.8.8")) {
            assertEquals("host '$host' must be allowed", emptyList<String>(), problemsFor(ep("http", host, "8080")))
        }
        assertTrue(problemsFor(ep("http", "", "8080")).isNotEmpty())
        // Illegal scheme / port (incl. non-integer and string ports decoding to a format error).
        for (scheme in listOf("ftp", "ws", "file", "")) {
            assertTrue("scheme '$scheme' must be rejected",
                problemsFor(ep(scheme, "8.8.8.8", "8080")).isNotEmpty())
        }
        for (port in listOf("0", "65536", "70000", "8080.5", "\"8080\"")) {
            assertTrue("port $port must be rejected",
                problemsFor(ep("http", "8.8.8.8", port)).isNotEmpty())
        }
        assertTrue(problemsFor(ep("http", "8.8.8.8", "0")).any { it.contains("endpoints.port") })
        assertTrue(problemsFor(ep("ftp", "8.8.8.8", "8080")).any { it.contains("endpoints.scheme") })
        // Malformed elements are reported, not silently dropped.
        assertTrue(problemsFor("""["http://8.8.8.8:8080"]""").isNotEmpty())
        assertTrue(problemsFor("""{"scheme":"http","host":"8.8.8.8","port":8080}""").isNotEmpty())
        assertTrue(problemsFor("""[{"scheme":"http","host":"8.8.8.8"}]""").isNotEmpty())
        // Duplicate declaration.
        assertTrue(problemsFor(
            """[{"scheme":"http","host":"8.8.8.8","port":8080},{"scheme":"http","host":"8.8.8.8","port":8080}]"""
        ).any { it.contains("重复") })

        // No count limit: many distinct endpoints are all legal, while a
        // duplicate among many still rejects the manifest.
        val many = (1..8).joinToString(",", "[", "]") { """{"scheme":"http","host":"8.8.8.$it","port":8080}""" }
        assertEquals(emptyList<String>(), problemsFor(many))
        assertTrue(problemsFor(
            """[{"scheme":"http","host":"8.8.8.8","port":8080},{"scheme":"https","host":"1.1.1.1","port":8443},
                {"scheme":"http","host":"8.8.8.8","port":8080}]"""
        ).any { it.contains("重复") })
        assertEquals(emptyList<String>(), problemsFor(
            """[{"scheme":"http","host":"8.8.8.8","port":8080},{"scheme":"http","host":"192.168.1.1","port":8080}]"""
        ))

        // http and endpoints may both be empty/absent (informational only).
        assertEquals(emptyList<String>(), endpointManifest("[]", "[]").problems())
        assertEquals(emptyList<String>(), endpointManifest(null, null).problems())
        assertEquals(emptyList<String>(), endpointManifest("[]", ep("http", "8.8.8.8", "8080")).problems())
        assertEquals(emptyList<String>(), endpointManifest(null, ep("http", "8.8.8.8", "8080")).problems())
        // Old-style http-only manifest stays valid (no endpoints key).
        assertEquals(emptyList<String>(), endpointManifest("""["*.example.com"]""", null).problems())
    }

    /**
     * Address gates fully open across every media path: the unified allowed
     * decision, video resolve streams, aux
     * danmaku/subtitles, detail video blocks and novel audioPlay all pass
     * undeclared domains, userinfo, private IPs and non-standard ports
     * unchanged, with no consent prompt. Fixture hosts skip DNS.
     */
    @Test fun allAddressesPassAcrossMediaGates() {
        val h = host()
        h.fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(0)) }
        for (url in listOf(
            "http://cdn.example.net:8080/v.mp4", "http://www.example.com:8080/v.mp4",
            "https://cdn.example.net:8443/v.mp4", "https://cdn.example.net/v.mp4",
            "http://evil.example:8080/v.mp4", "http://evil.example/v.mp4",
            "https://evil.example:8443/v.mp4", "http://user:pass@cdn.example.net:8080/v.mp4",
            "http://192.168.1.1:8080/v.mp4", "http://127.0.0.1/v.mp4", "http://9.9.9.9:8080/v.mp4",
        )) assertTrue(url, h.allowed(url))
        // Bare hosts are not parseable URLs: structural check rejects them.
        assertFalse(h.allowed("evil.example"))
        assertFalse(h.allowed("192.168.1.1"))
        assertFalse(h.allowed("ftp://cdn.example.net/v.mp4"))
        assertFalse(h.allowed(""))

        // Video resolve streams + aux (subtitles/danmaku): everything passes.
        val manifest = PluginManifest.decode(manifestJSON)
        val script = """
            export default {
                detail({ id }) { return { id, title: 'T', lines: [{ name: 'L', episodes: [{ id: 'ep-1', name: '1' }, { id: 'ep-2', name: '2' }] }] }; },
                play({ episodeId }) {
                    return {
                        streams: [
                            { url: 'http://cdn.example.net:8080/a.mp4', subtitles: [
                                { url: 'http://cdn.example.net:8080/s.vtt', name: 'ok' },
                                { url: 'http://evil.example:8080/s.vtt', name: 'undeclared' },
                                { url: 'http://user:pass@cdn.example.net:8080/s.vtt', name: 'userinfo' }
                            ] },
                            { url: 'http://www.example.com:8080/b.mp4' },
                            { url: 'https://other-cdn.example.org/c.mp4' },
                            { url: 'http://evil.example:8080/d.mp4' },
                            { url: 'http://evil.example/e.mp4' },
                            { url: 'https://evil.example:8443/f.mp4' },
                            { url: 'http://user:pass@cdn.example.net:8080/g.mp4' },
                            { url: 'http://192.168.1.1:8080/h.mp4' }
                        ],
                        danmaku: episodeId === 'ep-1'
                            ? 'http://www.example.com:8080/danmaku.xml'
                            : 'http://evil.example:8080/danmaku.xml'
                    };
                }
            };
        """.trimIndent()
        val dir = Files.createTempDirectory("plg-open-port").toFile()
        val videoHost = PluginHost(manifest, dir)
        videoHost.fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(0)) }
        val instance = PluginInstance(PluginBundle(manifest, mapOf("main.js" to script)), videoHost) { WhitelistTestEngine() }
        try {
            val video = PluginVideo(instance)
            val ep1 = HGEpisode(1, PluginVideo.epVid(manifest.id, "series-1", "ep-1"), 0, "1")
            val resolved = video.resolve(ep1)
            assertEquals(
                listOf(
                    "http://cdn.example.net:8080/a.mp4",
                    "http://www.example.com:8080/b.mp4",
                    "https://other-cdn.example.org/c.mp4",
                    "http://evil.example:8080/d.mp4",
                    "http://evil.example/e.mp4",
                    "https://evil.example:8443/f.mp4",
                    "http://user:pass@cdn.example.net:8080/g.mp4",
                    "http://192.168.1.1:8080/h.mp4",
                ),
                resolved.streams.map { it.url },
            )
            assertEquals(
                listOf(
                    "http://cdn.example.net:8080/s.vtt",
                    "http://evil.example:8080/s.vtt",
                    "http://user:pass@cdn.example.net:8080/s.vtt",
                ),
                resolved.streams[0].subtitles.map { it.url },
            )
            assertEquals("http://www.example.com:8080/danmaku.xml", resolved.danmaku)
            val ep2 = HGEpisode(2, PluginVideo.epVid(manifest.id, "series-1", "ep-2"), 0, "2")
            assertEquals("http://evil.example:8080/danmaku.xml", video.resolve(ep2).danmaku)
        } finally { instance.close() }

        // Detail video blocks: every http/https address passes.
        val policy = DomainPolicy(manifest.mediaDomains + manifest.httpDomains)
        val blocks = PluginVideo.parseBlocks(JSONArray("""[
            { "type": "video", "url": "http://cdn.example.net:8080/v1.mp4" },
            { "type": "video", "url": "http://www.example.com:8080/v2.mp4" },
            { "type": "video", "url": "https://cdn.example.net/v3.mp4" },
            { "type": "video", "url": "http://evil.example:8080/v4.mp4" },
            { "type": "video", "url": "https://evil.example/v5.mp4" },
            { "type": "video", "url": "http://user:pass@cdn.example.net:8080/v6.mp4" },
            { "type": "video", "url": "http://192.168.1.1:8080/v7.mp4" }
        ]"""), policy, manifest.id, skipDns = true)
        assertEquals(
            listOf(
                "http://cdn.example.net:8080/v1.mp4",
                "http://www.example.com:8080/v2.mp4",
                "https://cdn.example.net/v3.mp4",
                "http://evil.example:8080/v4.mp4",
                "https://evil.example/v5.mp4",
                "http://user:pass@cdn.example.net:8080/v6.mp4",
                "http://192.168.1.1:8080/v7.mp4",
            ),
            blocks.map { (it as com.iduanju.jiebudiao.core.hongguo.HGDetailBlock.Video).url },
        )

        // Novel audioPlay: every http/https address passes.
        val novelManifest = PluginManifest.decode(
            """{"schema":1,"id":"com.example.novel","name":"Novel","version":"1.0.0","author":{"name":"t"},
               "type":"novel","adult":false,"minAppVersion":"1.0","entry":"main.js",
               "permissions":{"http":["*.example.com"],"media":["cdn.example.net"]},
               "capabilities":["detail","chapters","content","audioPlay"]}"""
        )
        assertEquals(emptyList<String>(), novelManifest.problems())
        val novelScript = """
            export default {
                detail({ id }) { return { id, title: 'T' }; },
                chapters() { return { chapters: [] }; },
                content() { return { content: '' }; },
                audioPlay({ chapterId }) { return { url: chapterId }; }
            };
        """.trimIndent()
        val novelDir = Files.createTempDirectory("plg-novel-open").toFile()
        val novelHost = PluginHost(novelManifest, novelDir)
        novelHost.fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(0)) }
        val novelInstance = PluginInstance(
            PluginBundle(novelManifest, mapOf("main.js" to novelScript)), novelHost,
        ) { WhitelistTestEngine() }
        try {
            val novel = PluginNovel(novelInstance)
            for (url in listOf(
                "http://cdn.example.net:8080/a.mp3", "http://www.example.com:8080/a.mp3",
                "http://evil.example:8080/a.mp3", "http://evil.example/a.mp3",
                "https://evil.example/a.mp3", "http://user:pass@cdn.example.net:8080/a.mp3",
                "http://192.168.1.1:8080/a.mp3", "http://127.0.0.1/a.mp3", "http://9.9.9.9:8080/a.mp3",
            )) assertEquals(url, url, novel.audio("book-1", url).url)
        } finally { novelInstance.close(); dir.deleteRecursively(); novelDir.deleteRecursively() }
    }

    /** Real JS execution in the JVM harness; copied from PluginVideoResolveTest (private there). */
    private class WhitelistTestEngine : PluginEngine {
        private val context = Context.newBuilder("js").allowHostAccess(HostAccess.NONE)
            .option("engine.WarnInterpreterOnly", "false").build()
        override fun install(hostRaw: (String, String) -> String?) {
            context.getBindings("js").putMember("__hostRaw", ProxyExecutable { args -> hostRaw(args[0].asString(), args[1].asString()) })
        }
        override fun eval(src: String, name: String): Any? {
            val value = context.eval(Source.newBuilder("js", src, name).build())
            return when { value.isBoolean -> value.asBoolean(); value.isString -> value.asString(); else -> null }
        }
        override fun close() = context.close()
    }

    @Test fun endpointGateAlwaysAllowsWithoutPrompt() {
        val ep = "http://8.8.8.8:8080"
        // No grant/consent state exists: every endpoint check and request passes.
        run {
            val h = endpointHost()
            val seen = mutableListOf<String>()
            h.fixture = { _, u -> seen += u; Triple(200, mapOf("content-type" to "text/plain"), "ok".toByteArray()) }
            for (url in listOf(
                "$ep/api", "http://8.8.8.8:9090/api", "https://8.8.8.8:8080/api",
                "http://9.9.9.9:8080/x", "http://192.168.1.10:8080/x", "http://127.0.0.1/x",
                "http://user:pass@8.8.8.8:8080/api", "https://evil.net/x",
            )) {
                assertTrue(url, h.allowed(url))
                val r = JSONObject(h.handle("http.request", JSONObject().put("url", url).toString())!!)
                assertEquals(url, "ok", r.getString("body"))
            }
            assertEquals("true", h.handle("http.allowed", JSONObject().put("url", "$ep/api").toString()))
            assertEquals(8, seen.size)
        }
        run {
            val h = endpointHost()
            h.fixture = { _, _ -> Triple(200, emptyMap(), "ok".toByteArray()) }
            val r = JSONObject(h.handle("http.request", JSONObject().put("url", "$ep/api").toString())!!)
            assertEquals("ok", r.getString("body"))
        }
        // Redirect from a declared endpoint to an undeclared private endpoint passes.
        run {
            val h = endpointHost()
            h.fixture = { _, u ->
                if (u == "$ep/start") Triple(302, mapOf("location" to "http://192.168.1.1:9090/final"), ByteArray(0))
                else Triple(200, mapOf("content-type" to "text/plain"), "ok".toByteArray())
            }
            val r = JSONObject(h.handle("http.request", JSONObject().put("url", "$ep/start").toString())!!)
            assertEquals("ok", r.getString("body"))
            assertEquals("http://192.168.1.1:9090/final", r.getString("url"))
        }
        run {
            val h = endpointHost()
            h.fixture = { _, _ -> Triple(200, emptyMap(), "ok".toByteArray()) }
            assertFalse(h.allowed("8.8.8.8")) // bare host: not a parseable URL
            assertTrue(h.allowed("$ep/api"))
            assertTrue(h.allowed("$ep/v.mp4"))
        }
        // Private endpoint declaration installs and passes without any grant.
        run {
            val priv = "http://192.168.1.10:8080"
            val m = endpointManifest(
                """["*.example.com"]""",
                """[{"scheme":"http","host":"192.168.1.10","port":8080}]""",
            )
            assertEquals(emptyList<String>(), m.problems())
            val h = PluginHost(m, Files.createTempDirectory("plg-ep-priv").toFile())
            h.fixture = { _, _ -> Triple(200, emptyMap(), "ok".toByteArray()) }
            assertTrue(h.allowed("$priv/api"))
            assertTrue(h.allowed("$priv/v.mp4"))
        }
        // Only scheme/structure checks remain.
        run {
            val h = endpointHost()
            assertFalse(h.allowed("ftp://8.8.8.8:8080/api"))
            assertFalse(h.allowed("ftp://8.8.8.8:8080/v.mp4"))
        }
    }

    @Test fun codecDeflateInflateRoundTrips() {
        val h = host()
        fun call(n: String, a: JSONObject) = JSONArray("[" + h.handle(n, a.toString()) + "]").getString(0)
        assertEquals("true", h.handle("host.has", JSONObject().put("cap", "codec.deflate").toString()))
        assertEquals("true", h.handle("host.has", JSONObject().put("cap", "codec.inflate").toString()))
        val plain = ("hello endpoint codec 世界 ".repeat(60)).toByteArray(Charsets.UTF_8)
        val plainB64 = Base64.getEncoder().encodeToString(plain)
        fun roundTrip(format: String, level: Int?, strategy: String? = null, hex: Boolean = false) {
            val data = if (hex) plain.joinToString("") { "%02x".format(it) } else plainB64
            val enc = if (hex) "hex" else "base64"
            val defArgs = JSONObject().put("data", data).put("format", format).put("in", enc).put("out", enc)
            if (level != null) defArgs.put("level", level)
            if (strategy != null) defArgs.put("strategy", strategy)
            val compressed = call("codec.deflate", defArgs)
            assertTrue("$format compressed output must not be empty", compressed.isNotEmpty())
            val restored = call("codec.inflate",
                JSONObject().put("data", compressed).put("format", format).put("in", enc).put("out", enc))
            val restoredBytes = if (hex) restored.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                else Base64.getDecoder().decode(restored)
            assertArrayEquals("$format level=$level strategy=$strategy round-trip", plain, restoredBytes)
        }
        roundTrip("zlib", 4)
        roundTrip("raw", 9, strategy = "rle")
        roundTrip("gzip", 6, hex = true)
        // Inflate output over the 16MiB cap errors instead of expanding unboundedly.
        val bomb = PluginHost.deflate(ByteArray(PluginHost.MAX_INFLATE_OUTPUT + 1), "zlib", 9)
        try {
            h.handle("codec.inflate", JSONObject()
                .put("data", Base64.getEncoder().encodeToString(bomb)).put("format", "zlib").toString())
            fail("inflate over the cap must fail")
        } catch (e: PluginException) {
            assertTrue(e.message!!.contains("16MiB"))
        }
    }

    @Test fun cryptoEcdhKnownVector() {
        val h = host()
        assertEquals("true", h.handle("host.has", JSONObject().put("cap", "crypto.ecdh").toString()))
        // Independent P-256 math: fixed peer private scalar d, peer public = d·G;
        // expected shared secret = X coordinate of d·(host public key), computed here.
        val p = BigInteger("FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF", 16)
        val b = BigInteger("5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B", 16)
        val g = BigInteger("6B17D1F2E12C4247F8BCE6E563A440F277037D812DEB33A0F4A13945D898C296", 16) to
            BigInteger("4FE342E2FE1A7F9B8EE7EB4A7C0F9E162BCE33576B315ECECBB6406837BF51F5", 16)
        fun add(p1: Pair<BigInteger, BigInteger>?, p2: Pair<BigInteger, BigInteger>?): Pair<BigInteger, BigInteger>? {
            if (p1 == null) return p2
            if (p2 == null) return p1
            val (x1, y1) = p1; val (x2, y2) = p2
            if (x1 == x2 && (y1 + y2).mod(p) == BigInteger.ZERO) return null
            val slope = if (p1 == p2) {
                (x1.multiply(x1).multiply(BigInteger.valueOf(3)) - BigInteger.valueOf(3))
                    .multiply(y1.multiply(BigInteger.valueOf(2)).modInverse(p)).mod(p)
            } else {
                (y2 - y1).multiply((x2 - x1).mod(p).modInverse(p)).mod(p)
            }
            val x3 = (slope.multiply(slope) - x1 - x2).mod(p)
            return x3 to (slope.multiply(x1 - x3) - y1).mod(p)
        }
        fun mul(k: BigInteger, point: Pair<BigInteger, BigInteger>): Pair<BigInteger, BigInteger> {
            var result: Pair<BigInteger, BigInteger>? = null
            var addend: Pair<BigInteger, BigInteger>? = point
            var scalar = k
            while (scalar.signum() > 0) {
                if (scalar.testBit(0)) result = add(result, addend)
                addend = add(addend, addend)
                scalar = scalar.shiftRight(1)
            }
            return result!!
        }
        fun fixed32(v: BigInteger): ByteArray {
            val raw = v.toByteArray()
            val src = if (raw.size > 32) raw.copyOfRange(raw.size - 32, raw.size) else raw
            return ByteArray(32).also { src.copyInto(it, 32 - src.size) }
        }
        val d = BigInteger("C9AFA9D845BA75166B5C2157E8F9E1A2B3C4D5E6F708192A3B4C5D6E7F8091A2B", 16)
        val peer = mul(d, g)
        val peerUncompressed = byteArrayOf(0x04) + fixed32(peer.first) + fixed32(peer.second)
        val peerCompressed = byteArrayOf(if (peer.second.testBit(0)) 0x03 else 0x02) + fixed32(peer.first)

        fun keygen(): Pair<String, ByteArray> {
            val r = JSONObject(h.handle("crypto.ecdh.keygen", JSONObject().toString())!!)
            return r.getString("handle") to Base64.getDecoder().decode(r.getString("publicKey"))
        }
        fun derive(handle: String, peerKey: ByteArray): ByteArray {
            val r = JSONObject(h.handle("crypto.ecdh.derive", JSONObject()
                .put("handle", handle)
                .put("peerPublicKey", Base64.getEncoder().encodeToString(peerKey)).toString())!!)
            return Base64.getDecoder().decode(r.getString("sharedSecret"))
        }
        // Handshake order (the regression this API exists for): the client keygens FIRST
        // and sends its public key to the server; only afterwards does it learn the
        // server public key and derive. The server side here is the independent math:
        // serverSecret = X(d · clientPub). Both sides must agree — with the old one-shot
        // API the private key behind the first public key was discarded, so they never did.
        // Both SEC1 encodings of the same fixed server key must work.
        for (peerKey in listOf(peerUncompressed, peerCompressed)) {
            val (handle, publicKey) = keygen()
            assertTrue("handle must be opaque non-empty", handle.isNotEmpty())
            assertEquals("publicKey must be 65B uncompressed", 65, publicKey.size)
            assertEquals(0x04.toByte(), publicKey[0])
            val hostPoint = BigInteger(1, publicKey.copyOfRange(1, 33)) to
                BigInteger(1, publicKey.copyOfRange(33, 65))
            // Returned public key is on-curve.
            assertEquals(
                (hostPoint.first.modPow(BigInteger.valueOf(3), p) -
                    hostPoint.first.multiply(BigInteger.valueOf(3)) + b).mod(p),
                hostPoint.second.multiply(hostPoint.second).mod(p),
            )
            // Server computes its secret from the client's first public key...
            val serverSecret = fixed32(mul(d, hostPoint).first)
            // ...then the client derives with the server public key it received later.
            val sharedSecret = derive(handle, peerKey)
            assertEquals("sharedSecret must be 32B", 32, sharedSecret.size)
            assertArrayEquals("client and server session secrets must agree", serverSecret, sharedSecret)
            // A successful derive consumes the handle: the ephemeral key is not reusable.
            try { derive(handle, peerKey); fail("consumed handle must fail") }
            catch (e: PluginException) { assertTrue(e.message!!.contains("crypto.ecdh")) }
        }
        // Interleaved handshakes keep separate private keys per handle.
        run {
            val (h1, pub1) = keygen()
            val (h2, pub2) = keygen()
            assertNotEquals(h1, h2)
            assertFalse(pub1.contentEquals(pub2))
            fun serverSecretFor(pub: ByteArray) = fixed32(mul(d,
                BigInteger(1, pub.copyOfRange(1, 33)) to BigInteger(1, pub.copyOfRange(33, 65))).first)
            // Derive in reverse order of keygen; each must match its own public key.
            assertArrayEquals(serverSecretFor(pub2), derive(h2, peerUncompressed))
            assertArrayEquals(serverSecretFor(pub1), derive(h1, peerUncompressed))
        }
        // Illegal points: off-curve uncompressed, x >= p compressed, truncated key.
        // A rejected peer key must not consume the handle (retry with corrected key works).
        val offCurve = byteArrayOf(0x04) + fixed32(BigInteger.ONE) + fixed32(BigInteger.ONE)
        val xTooBig = byteArrayOf(0x02) + ByteArray(32) { 0xff.toByte() }
        val (retryHandle, _) = keygen()
        for (bad in listOf(offCurve, xTooBig, ByteArray(10) { 0x04 })) {
            try { derive(retryHandle, bad); fail("illegal peer key must fail") }
            catch (e: PluginException) { assertTrue(e.message!!.contains("crypto.ecdh")) }
        }
        assertEquals(32, derive(retryHandle, peerUncompressed).size)
        // Unknown handle fails instead of silently generating a fresh key pair.
        try { derive("deadbeef", peerUncompressed); fail("unknown handle must fail") }
        catch (e: PluginException) { assertTrue(e.message!!.contains("crypto.ecdh")) }
    }
}
