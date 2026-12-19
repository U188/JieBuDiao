package com.iduanju.jiebudiao.ui.player

import com.iduanju.jiebudiao.core.hongguo.HGStream
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import com.iduanju.jiebudiao.core.tvbox.HttpIn
import com.iduanju.jiebudiao.core.tvbox.LocalServer
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.nio.charset.StandardCharsets
import com.iduanju.jiebudiao.core.tvbox.ProxyReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaTest {
    @Test fun rendererControlLockIsSharedOnlyByTheSameControlUrl() {
        assertTrue(Dlna.rendererLock("http://renderer.local/control") === Dlna.rendererLock("http://renderer.local/control"))
        assertFalse(Dlna.rendererLock("http://renderer.local/control") === Dlna.rendererLock("http://renderer.local/other-control"))
    }

    @Test fun stalePendingCleanupNeverTargetsANewerRendererGeneration() {
        val device = DlnaDevice("renderer", "192.168.1.5", "http://192.168.1.5/control", "urn:schemas-upnp-org:service:AVTransport:1")
        val ownedAttempt = Dlna.beginPlay(device)
        val unrelatedNewPlay = Dlna.beginPlay(device)
        assertFalse(Dlna.shouldStopGeneration(unrelatedNewPlay, ownedAttempt))
        assertTrue(Dlna.shouldStopGeneration(ownedAttempt, ownedAttempt))
    }

    @Test fun onlyNullAndCencStreamsAreIneligible() {
        assertTrue(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4")))
        assertTrue(Dlna.eligible(HGStream("1", null, "file:///sdcard/video.mp4")))
        assertTrue(Dlna.eligible(HGStream("1", null, "rtsp://cdn.example/video")))
        assertTrue(Dlna.eligible(HGStream("1", null, "https://user:secret@cdn.example/video.mp4")))
        assertTrue(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4", headers = mapOf("Authorization" to "secret"))))
        assertTrue(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.m3u8", hlsManifest = "#EXTM3U")))
        assertFalse(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4", kind = HGStreamKind.mp4Cenc)))
        assertTrue(Dlna.eligible(HGStream("1", null, "https://cdn.example/video.mp4", pythonProxyOrigin = "http://127.0.0.1")))
        assertFalse(Dlna.eligible(null))
        assertTrue(Dlna.eligible(HGStream("1", null, "http://127.0.0.1/video.mp4")))
        assertTrue(Dlna.eligible(HGStream("1", null, "http://[::1]/video.mp4")))
        assertTrue(Dlna.eligible(HGStream("1", null, "http://169.254.1.2/video.mp4")))
    }

    @Test fun hlsRewritesLinesAndUriAttributesToOpaqueLocalUrls() {
        val resolved = mutableListOf<String>()
        val rewritten = DlnaProxy.rewriteHls("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"keys/key.bin?x=1\"\nvariant/index.m3u8?sig=2\n#EXT-X-MAP:URI=\"init.mp4\"\nseg.ts?token=a", URI("https://origin.example/a/master.m3u8?parent=1")) {
            resolved += it.toASCIIString(); "http://192.168.1.4:18980/secret/id"
        }
        assertEquals("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"http://192.168.1.4:18980/secret/id\"\nhttp://192.168.1.4:18980/secret/id\n#EXT-X-MAP:URI=\"http://192.168.1.4:18980/secret/id\"\nhttp://192.168.1.4:18980/secret/id", rewritten)
        assertEquals(listOf("https://origin.example/a/keys/key.bin?x=1", "https://origin.example/a/variant/index.m3u8?sig=2", "https://origin.example/a/init.mp4", "https://origin.example/a/seg.ts?token=a"), resolved)
    }

    @Test fun hlsKindAndFormatSelectOpaqueInitialUrlWithoutMimeOrExtension() {
        val opaque = URI("https://origin.example/play?id=123")
        assertTrue(DlnaProxy.shouldReadAsHls(HGStream("1", null, opaque.toString(), kind = HGStreamKind.hls), opaque, "application/octet-stream"))
        assertTrue(DlnaProxy.shouldReadAsHls(HGStream("1", null, opaque.toString(), format = "m3u8"), opaque, ""))
        assertFalse(DlnaProxy.shouldReadAsHls(HGStream("1", null, opaque.toString()), opaque, "application/octet-stream"))
        assertTrue(DlnaProxy.shouldReadAsHls(HGStream("1", null, "https://origin.example/other"), URI("https://origin.example/other"), "application/vnd.apple.mpegurl"))
    }

    @Test fun resourceRequestHeadersApplyToEveryUriAndKeepRangeIdentityEncoded() {
        val headers = DlnaProxy.resourceRequestHeaders(mapOf("Authorization" to "Bearer secret", "X-Playback" to "yes"), "bytes=10-19")
        assertEquals("Bearer secret", headers["Authorization"])
        assertEquals("yes", headers["X-Playback"])
        assertEquals("bytes=10-19", headers["Range"])
        assertEquals("identity", headers["Accept-Encoding"])
        assertEquals("identity", DlnaProxy.resourceRequestHeaders(emptyMap(), null)["Accept-Encoding"])
    }

    @Test fun crossOriginHlsResourcesStripCredentialHeadersButKeepBenignHeaders() {
        val headers = mapOf(
            "Authorization" to "Bearer secret",
            "Cookie" to "session=secret",
            "Proxy-Authorization" to "Basic secret",
            "X-Api-Key" to "secret",
            "X-User-Password" to "secret",
            "X-Playback" to "active",
        )
        val origin = URI("https://origin.example/master.m3u8")
        val sameOrigin = DlnaProxy.resourceRequestHeaders(headers, null, DlnaProxy.sameOriginForResource(origin, URI("https://origin.example/segment.ts")))
        val crossOrigin = DlnaProxy.resourceRequestHeaders(headers, null, DlnaProxy.sameOriginForResource(origin, URI("https://cdn.example/segment.ts")))

        assertEquals(headers, sameOrigin - "Accept-Encoding")
        assertEquals("active", crossOrigin["X-Playback"])
        assertEquals("identity", crossOrigin["Accept-Encoding"])
        assertFalse(crossOrigin.keys.any { isCredentialRedirectHeader(it) })
        assertEquals(null, crossOrigin["Authorization"])
        assertEquals(null, crossOrigin["Cookie"])
        assertEquals(null, crossOrigin["Proxy-Authorization"])
        assertEquals(null, crossOrigin["X-Api-Key"])
        assertEquals(null, crossOrigin["X-User-Password"])
    }

    @Test fun resourceOriginUsesEffectiveDefaultPorts() {
        assertTrue(DlnaProxy.sameOriginForResource(URI("https://origin.example/master.m3u8"), URI("https://origin.example:443/segment.ts")))
        assertFalse(DlnaProxy.sameOriginForResource(URI("https://origin.example/master.m3u8"), URI("http://origin.example/segment.ts")))
        assertFalse(DlnaProxy.sameOriginForResource(URI("https://origin.example:8443/master.m3u8"), URI("https://origin.example/segment.ts")))
    }

    @Test fun repeatedLivePlaylistRewritesReuseOpaqueIdsButKeepQueryVariantsDistinct() {
        val proxy = proxyFor("http://127.0.0.1:1/master.m3u8")
        val base = URI("http://127.0.0.1/live.m3u8")
        val playlist = "#EXTM3U\nsegment.ts?sig=one\n#EXTINF:4,\nsegment.ts?sig=one"
        val first = DlnaProxy.rewriteHls(playlist, base) { "http://local/${proxy.register(it)}" }
        val countAfterFirst = proxy.resourceCount
        val second = DlnaProxy.rewriteHls(playlist, base) { "http://local/${proxy.register(it)}" }
        assertEquals(first.lines().map { it.substringAfterLast('/') }, second.lines().map { it.substringAfterLast('/') })
        assertEquals(countAfterFirst, proxy.resourceCount)
        val idOne = proxy.register(URI("http://127.0.0.1/segment.ts?sig=one"))
        val idTwo = proxy.register(URI("http://127.0.0.1/segment.ts?sig=two"))
        assertFalse(idOne == idTwo)
        proxy.stop()
        assertEquals(0, proxy.resourceCount)
    }

    @Test fun liveResourcesAreBoundedAndInlineHlsHeadReportsRewrittenLength() {
        val proxy = proxyFor("http://127.0.0.1:1/master.m3u8")
        val evictedId = proxy.register(URI("http://127.0.0.1/segment-0.ts?live=0"))
        repeat(700) { proxy.register(URI("http://127.0.0.1/segment-$it.ts?live=$it")) }
        assertTrue(proxy.resourceCount <= DlnaProxy.MAX_RESOURCES)
        assertEquals(proxy.register(URI("http://127.0.0.1/segment-699.ts?live=699")), proxy.register(URI("http://127.0.0.1/segment-699.ts?live=699")))
        assertEquals(404, proxy.handle(HttpIn("GET", "/token/$evictedId", "", emptyMap(), emptyMap(), ByteArray(0), InetAddress.getByName("127.0.0.1"))).code)
        proxy.stop()

        val inline = "#EXTM3U\nsegment.ts?live=1\n"
        val hls = proxyFor("http://127.0.0.1/master.m3u8", hlsManifest = inline)
        val id = hls.url.substringAfterLast('/')
        val head = hls.handle(HttpIn("HEAD", "/token/$id", "", emptyMap(), emptyMap(), ByteArray(0), InetAddress.getByName("127.0.0.1")))
        val rewritten = DlnaProxy.rewriteHls(inline, URI("http://127.0.0.1/master.m3u8")) { "http://127.0.0.1:0/token/${hls.register(it)}" }
        assertEquals(200, head.code)
        assertEquals(rewritten.toByteArray(StandardCharsets.UTF_8).size.toLong(), head.length)
        assertEquals("", head.body.bufferedReader().readText())
        hls.stop()
    }

    @Test fun rewrittenManifestResourcesStayRegisteredWithinCapacity() {
        val cachedEntries = 400
        val newEntries = 32
        val manifest = "#EXTM3U\n" + (0 until cachedEntries + newEntries).joinToString("\n") { "segment-$it.ts?live=$it" }
        val proxy = proxyFor("http://127.0.0.1/master.m3u8", hlsManifest = manifest)
        val mainId = proxy.url.substringAfterLast('/')
        repeat(cachedEntries) { proxy.register(URI("http://127.0.0.1/segment-$it.ts?live=$it")) }
        repeat(DlnaProxy.MAX_RESOURCES - cachedEntries - 1) {
            proxy.register(URI("http://127.0.0.1/unrelated-$it.ts"))
        }
        assertEquals(DlnaProxy.MAX_RESOURCES, proxy.resourceCount)
        val reply = proxy.handle(HttpIn("GET", "/token/$mainId", "", emptyMap(), emptyMap(), ByteArray(0), InetAddress.getByName("127.0.0.1")))
        val rewrittenIds = reply.body.bufferedReader().readLines().drop(1).map { it.substringAfterLast('/') }

        assertEquals(cachedEntries + newEntries, rewrittenIds.size)
        assertTrue(rewrittenIds.all(proxy::hasResource))
        assertTrue(proxy.resourceCount <= DlnaProxy.MAX_RESOURCES)
        proxy.stop()
    }

    @Test fun hlsHeadFallbackUsesGetBodySignatureWithGenericContentType() {
        val server = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))
        val worker = Thread {
            repeat(2) { index ->
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    reader.readLine()
                    while (reader.readLine()?.isNotEmpty() == true) { }
                    val body = if (index == 0) "" else "#EXTM3U\nsegment.ts?x=1\n"
                    val contentType = if (index == 0) "application/vnd.apple.mpegurl" else "application/octet-stream"
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: $contentType\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                    socket.getOutputStream().write(response.toByteArray(StandardCharsets.ISO_8859_1))
                }
            }
            server.close()
        }.apply { isDaemon = true; start() }
        val source = "http://127.0.0.1:${server.localPort}/play?id=extensionless"
        val proxy = proxyFor(source)
        val id = proxy.url.substringAfterLast('/')
        val reply = proxy.handle(HttpIn("HEAD", "/token/$id", "", emptyMap(), emptyMap(), ByteArray(0), InetAddress.getByName("127.0.0.1")))

        assertEquals(200, reply.code)
        assertEquals("application/vnd.apple.mpegurl", reply.type)
        assertTrue(reply.length > 0)
        assertEquals("", reply.body.bufferedReader().readText())
        worker.join(2_000)
        server.close()
        proxy.stop()
    }

    @Test fun servingResourceTouchesLruBeforeNextRegistration() {
        val server = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))
        val worker = Thread {
            server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                while (reader.readLine()?.isNotEmpty() == true) { }
                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            }
            server.close()
        }.apply { isDaemon = true; start() }
        val proxy = proxyFor("http://127.0.0.1:${server.localPort}/master")
        val recentUri = URI("http://127.0.0.1:${server.localPort}/recent")
        val nextOldestUri = URI("http://127.0.0.1:${server.localPort}/next-oldest")
        val recentlyServedId = proxy.register(recentUri)
        val nextOldestId = proxy.register(nextOldestUri)
        repeat(DlnaProxy.MAX_RESOURCES - 3) { proxy.register(URI("http://127.0.0.1/filler-$it")) }
        assertEquals(DlnaProxy.MAX_RESOURCES, proxy.resourceCount)

        val reply = proxy.handle(HttpIn("GET", "/token/$recentlyServedId", "", emptyMap(), emptyMap(), ByteArray(0), InetAddress.getByName("127.0.0.1")))
        reply.body.close()
        proxy.register(URI("http://127.0.0.1/newest"))

        assertTrue(proxy.hasResource(recentlyServedId))
        assertFalse(proxy.hasResource(nextOldestId))
        assertTrue(proxy.resourceCount <= DlnaProxy.MAX_RESOURCES)
        worker.join(2_000)
        server.close()
        proxy.stop()
    }

    @Test fun boundedFetchedHlsHeadBodyHasNoSourceUriAndRewritesToExactLength() {
        val source = "#EXTM3U\nsegment.ts?secret=source\n"
        val fetched = DlnaProxy.readBounded(source.byteInputStream(), 1024)
        val rewritten = DlnaProxy.rewriteHls(fetched.toString(StandardCharsets.UTF_8), URI("https://origin.example/master.m3u8")) {
            "http://127.0.0.1:18980/token/opaque"
        }.toByteArray(StandardCharsets.UTF_8)
        val reply = ProxyReply(200, "application/vnd.apple.mpegurl", ByteArray(0).inputStream(), mapOf("Cache-Control" to "no-store"), rewritten.size.toLong())
        assertEquals("application/vnd.apple.mpegurl", reply.type)
        assertEquals("no-store", reply.headers["Cache-Control"])
        assertEquals(rewritten.size.toLong(), reply.length)
        assertEquals(-1, reply.body.read())
        assertFalse(rewritten.toString(StandardCharsets.UTF_8).contains("origin.example"))
        assertFalse(rewritten.toString(StandardCharsets.UTF_8).contains("secret=source"))
        assertTrue(DlnaProxy.readBounded(ByteArray(1025).inputStream(), 1024).size > 1024)
    }

    @Test fun boundedHlsReadStopsAfterTheConfiguredLimit() {
        val limit = DlnaProxy.MAX_HLS_HEAD_BYTES
        val oversized = ByteArray(limit + 1)

        assertTrue(DlnaProxy.readBounded(oversized.inputStream(), limit).size > limit)
    }

    @Test fun oversizedFetchedHlsGetReturnsSafeBadGateway() {
        val server = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))
        val worker = Thread {
            server.accept().use { socket ->
                val reader = socket.getInputStream().bufferedReader()
                while (reader.readLine()?.isNotEmpty() == true) { }
                val body = ByteArray(DlnaProxy.MAX_HLS_HEAD_BYTES + 1)
                socket.getOutputStream().write(
                    ("HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\n" +
                        "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray(StandardCharsets.ISO_8859_1)
                )
                socket.getOutputStream().write(body)
            }
            server.close()
        }.apply { isDaemon = true; start() }
        val proxy = proxyFor("http://127.0.0.1:${server.localPort}/master.m3u8")
        val id = proxy.url.substringAfterLast('/')

        val reply = proxy.handle(HttpIn("GET", "/token/$id", "", emptyMap(), emptyMap(), ByteArray(0), InetAddress.getByName("127.0.0.1")))

        assertEquals(502, reply.code)
        assertEquals("application/vnd.apple.mpegurl", reply.type)
        assertEquals("no-store", reply.headers["Cache-Control"])
        assertEquals(0L, reply.length)
        assertEquals(-1, reply.body.read())
        worker.join(2_000)
        server.close()
        proxy.stop()
    }

    @Test fun proxyHandlerForwardsStreamHeadersAndRangeAndPreservesPartialResponseAndHead() {
        val received = mutableListOf<String>()
        val server = ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))
        val worker = Thread {
            repeat(2) {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    val request = buildList {
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            add(line)
                        }
                    }
                    synchronized(received) { received += request }
                    val body = "DATA"
                    val head = request.first().startsWith("HEAD ")
                    val response = "HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp4\r\nContent-Range: bytes 10-13/100\r\nAccept-Ranges: bytes\r\nContent-Length: 4\r\nConnection: close\r\n\r\n" + if (head) "" else body
                    socket.getOutputStream().write(response.toByteArray(StandardCharsets.ISO_8859_1))
                }
            }
            server.close()
        }.apply { isDaemon = true; start() }
        val source = URI("http://127.0.0.1:${server.localPort}/video.mp4")
        val proxy = proxyFor(source.toString(), mapOf("Authorization" to "Bearer test", "X-Playback" to "active"))
        val id = proxy.register(source)
        val remote = InetAddress.getByName("127.0.0.1")
        val rangeReply = proxy.handle(HttpIn("GET", "/token/$id", "", emptyMap(), mapOf("range" to "bytes=10-13"), ByteArray(0), remote))
        assertEquals(206, rangeReply.code)
        assertEquals("bytes 10-13/100", rangeReply.headers["Content-Range"])
        assertEquals("bytes", rangeReply.headers["Accept-Ranges"])
        assertEquals(4L, rangeReply.length)
        assertEquals("DATA", rangeReply.body.bufferedReader().readText())
        val headReply = proxy.handle(HttpIn("HEAD", "/token/$id", "", emptyMap(), emptyMap(), ByteArray(0), remote))
        assertEquals(206, headReply.code)
        assertEquals("bytes 10-13/100", headReply.headers["Content-Range"])
        assertEquals("bytes", headReply.headers["Accept-Ranges"])
        assertEquals(4L, headReply.length)
        assertEquals("", headReply.body.bufferedReader().readText())
        worker.join(2_000)
        server.close()
        val requests = synchronized(received) { received.joinToString("\n") }
        assertTrue(requests.contains("Authorization: Bearer test"))
        assertTrue(requests.contains("X-Playback: active"))
        assertTrue(requests.contains("Range: bytes=10-13"))
        assertTrue(requests.contains("Accept-Encoding: identity"))
        assertTrue(requests.contains("HEAD /video.mp4 HTTP/1.1"))
        proxy.stop()
    }

    private fun proxyFor(url: String, headers: Map<String, String> = emptyMap(), hlsManifest: String? = null): DlnaProxy = DlnaProxy(
        null, LocalServer("test-dlna", false, 0..0) { ProxyReply.text("") }, "token", "127.0.0.1",
        HGStream("test", null, url, headers = headers, hlsManifest = hlsManifest), null, "127.0.0.1"
    )

    @Test fun removingUserInfoPreservesRawEscapedPathAndQuery() {
        val source = URI("https://user:secret@cdn.example/a%2Fb/%3Ffile?sig=x%2Fy%26z#frag%2Fment")
        assertEquals("https://cdn.example/a%2Fb/%3Ffile?sig=x%2Fy%26z#frag%2Fment", DlnaProxy.cleanSourceUrl(source))
    }

    @Test fun proxyTokenHasAtLeast128BitsOfRandomness() {
        assertEquals(64, DlnaProxy.newToken().length)
        assertFalse(DlnaProxy.newToken() == DlnaProxy.newToken())
    }

    @Test fun validatesHttpUrisAndSameHostControlResolution() {
        assertEquals(URI("http://renderer.local/device.xml"), Dlna.validatedHttpUri(URI("http://renderer.local/device.xml")))
        assertNull(Dlna.validatedHttpUri(URI("ftp://renderer.local/device.xml")))
        assertNull(Dlna.validatedHttpUri(URI("http://user:pass@renderer.local/device.xml")))
        assertNull(Dlna.validatedHttpUri(URI("http:///device.xml")))
        val location = URI("http://192.168.1.20:1400/description.xml")
        assertEquals(URI("http://192.168.1.20:1400/av/control"), Dlna.resolveControlUrl(location, URI("/"), "/av/control"))
        assertEquals(URI("http://192.168.1.20:1400/_urn:schemas-upnp-org:service:AVTransport_control"), Dlna.resolveControlUrl(location, URI("/"), "_urn:schemas-upnp-org:service:AVTransport_control"))
        assertNull(Dlna.resolveControlUrl(location, URI("http://evil.example/"), "/av/control"))
        assertNull(Dlna.resolveControlUrl(location, URI("/"), "http://evil.example/control"))
        assertNull(Dlna.resolveControlUrl(location, URI("/"), "http://user@192.168.1.20/control"))
    }

    @Test fun validatesCompleteAvTransportServiceType() {
        assertTrue(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:1"))
        assertTrue(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:42"))
        assertFalse(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:1evil"))
        assertFalse(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransport:"))
        assertFalse(Dlna.validServiceType("urn:schemas-upnp-org:service:AVTransportExtra:1"))
    }

    @Test fun acceptsEquivalentRendererHostnamesAndIdentifiesAudioOnlySink() {
        assertTrue(Dlna.sameEndpointHost("127.0.0.1", "localhost"))
        assertFalse(Dlna.sameEndpointHost("192.0.2.10", "192.0.2.11"))
        assertTrue(Dlna.shouldFilterBySink("http-get:*:audio/mpeg:*,http-get:*:audio/flac:*"))
    }

    @Test fun filtersAudioOnlySinkButKeepsMissingAndVideoCapabilities() {
        assertTrue(Dlna.shouldFilterBySink("http-get:*:audio/mpeg:*,http-get:*:audio/flac:*"))
        assertFalse(Dlna.shouldFilterBySink(null))
        assertFalse(Dlna.shouldFilterBySink(""))
        assertFalse(Dlna.shouldFilterBySink("http-get:*:audio/mpeg:*,http-get:*:video/mp4:*"))
        assertFalse(Dlna.shouldFilterBySink("http-get:*:video/*:*"))
        assertFalse(Dlna.shouldFilterBySink("http-get:*:*:*"))
        assertFalse(Dlna.shouldFilterBySink("vendor-format-without-standard-fields"))
        assertFalse(Dlna.shouldFilterBySink("*:*:audio/mpeg:*"))
        assertFalse(Dlna.shouldFilterBySink("vendor:*:audio/mpeg:*"))
        assertFalse(Dlna.shouldFilterBySink("http-get:*:application/octet-stream:*"))
    }

    @Test fun usesConcreteDlnaMimeTypesAndRestoresPriorPlaybackState() {
        assertEquals("video/mp4", Dlna.mimeType(HGStream("1", null, "https://cdn.example/movie.mp4"), "https://cdn.example/movie.mp4"))
        assertEquals("application/vnd.apple.mpegurl", Dlna.mimeType(HGStream("1", null, "https://cdn.example/movie", kind = HGStreamKind.hls), "https://cdn.example/movie"))
        assertEquals("application/vnd.apple.mpegurl", Dlna.mimeType(null, "https://cdn.example/movie.m3u8?token=1"))
        assertTrue(Dlna.shouldResumeAfterCast(true))
        assertFalse(Dlna.shouldResumeAfterCast(false))
    }

    @Test fun formatsOptionalSeekTargetAsZeroPaddedRelativeTime() {
        assertNull(Dlna.formatTimestamp(0))
        assertNull(Dlna.formatTimestamp(-1))
        assertEquals("00:00:01", Dlna.formatTimestamp(1_999))
        assertEquals("01:02:03", Dlna.formatTimestamp(3_723_000))
        assertEquals("122:54:05", Dlna.formatTimestamp(442_445_000))
    }

    @Test fun seekRetryPolicyAndNonfatalWarningAreExplicit() {
        assertEquals(listOf(500L, 500L, 500L), Dlna.seekRetryDelays())
        assertEquals(emptyList<Long>(), Dlna.seekRetryDelays(attempts = 1))
        assertNull(Dlna.PlayResult(seekSucceeded = true).warning)
        assertEquals("设备不支持从当前位置投屏，已从头开始播放", Dlna.PlayResult(seekSucceeded = false).warning)
    }

    @Test fun parsesOnlyValidNonnegativeRelativeTimes() {
        assertEquals(3_723_900L, Dlna.parseTimestamp("01:02:03.9"))
        assertEquals(0L, Dlna.parseTimestamp("00:00:00"))
        assertEquals(442_445_000L, Dlna.parseTimestamp("122:54:05"))
        assertEquals(1L, Dlna.parseTimestamp("00:00:00.001"))
        assertEquals(123L, Dlna.parseTimestamp("00:00:00.1239"))
        assertNull(Dlna.parseTimestamp("-1:00:00"))
        assertNull(Dlna.parseTimestamp("00:-1:00"))
        assertNull(Dlna.parseTimestamp("+1:00:00"))
        assertNull(Dlna.parseTimestamp("1:2:03"))
        assertNull(Dlna.parseTimestamp("1:02:03."))
        assertNull(Dlna.parseTimestamp("1:02:03.abc"))
        assertNull(Dlna.parseTimestamp("00:60:00"))
        assertNull(Dlna.parseTimestamp("00:00:60"))
        assertNull(Dlna.parseTimestamp("00:99:00"))
        assertNull(Dlna.parseTimestamp("999999999999999999999:00:00"))
        assertNull(Dlna.parseTimestamp("2562047788015:12:56"))
    }
}
