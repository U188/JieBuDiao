package com.iduanju.jiebudiao.core.plugin

import com.iduanju.jiebudiao.core.hongguo.HGEpisode
import com.iduanju.jiebudiao.core.hongguo.HGStreamKind
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.HostAccess
import org.graalvm.polyglot.Source
import org.graalvm.polyglot.proxy.ProxyExecutable
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class PluginVideoResolveTest {

    @Test fun filterSelectTypeUsesStableSingleTwoMultiOneContract() {
        assertEquals(2, PluginVideo.parseFilterSelectType("single"))
        assertEquals(1, PluginVideo.parseFilterSelectType("multi"))
        assertEquals(2, PluginVideo.parseFilterSelectType(null))
    }

    @Test fun resolveMapsFormatKindAndSizeBytesThroughRealChain() {
        val manifest = PluginManifest.decode("""{"schema":1,"id":"com.example.test.video","name":"Test","version":"1.0.0","author":{"name":"t"},
            "type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js","permissions":{"http":["*.example.com"],"media":["cdn.example.net"],"storage":true},
            "capabilities":["home","detail","play"]}""")
        assertTrue(manifest.problems().isEmpty())
        val script = """
            export default {
                home() { return { items: [{ id: 'series-1', title: '测试剧' }] }; },
                detail({ id }) { return { id, title: '测试剧', lines: [{ name: '线路1', episodes: [{ id: 'ep-1', name: '第一集' }] }] }; },
                play({ id, episodeId }) {
                    if (id !== 'series-1' || episodeId !== 'ep-1') throw host.error('E_NOT_FOUND', '剧集不匹配');
                    return { streams: [
                        { url: 'https://cdn.example.com/a.m3u8', format: 'm3u8', size: 3000000000, preview: true },
                        { url: 'https://cdn.example.com/b.mp4', format: 'mp4', size: -5, preview: false },
                        { url: 'https://cdn.example.com/c.m3u8' }
                    ] };
                }
            };
        """.trimIndent()
        val bundle = PluginBundle(manifest, mapOf("main.js" to script))
        val dir = Files.createTempDirectory("video-resolve").toFile()
        val host = PluginHost(manifest, dir)
        // Non-null fixture skips the DNS SSRF check in PluginVideo.resolve (fixture == null gate),
        // so example.com stream hosts are not resolved against the sandbox network.
        host.fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(0)) }
        val instance = PluginInstance(bundle, host) { TestEngine() }
        try {
            val ep = HGEpisode(1, PluginVideo.epVid(manifest.id, "series-1", "ep-1"), 0, "第一集")
            val resolved = PluginVideo(instance).resolve(ep)
            assertEquals(3, resolved.streams.size)
            assertEquals("https://cdn.example.com/a.m3u8", resolved.url)

            // m3u8 alias must land on the HLS kind and host format, and a >Int size must not truncate.
            assertEquals("hls", resolved.streams[0].format)
            assertEquals(HGStreamKind.hls, resolved.streams[0].kind)
            assertEquals(3_000_000_000L, resolved.streams[0].sizeBytes)

            // Negative sizes clamp to 0 (unknown), never wrap or pass through.
            assertEquals("mp4", resolved.streams[1].format)
            assertEquals(HGStreamKind.mp4Clear, resolved.streams[1].kind)
            assertEquals(0L, resolved.streams[1].sizeBytes)

            // No declared format: the URL extension decides kind only; format stays unset.
            assertNull(resolved.streams[2].format)
            assertEquals(HGStreamKind.hls, resolved.streams[2].kind)

            // Stream JSON key `preview`: true = preview/incomplete, false or absent = complete.
            assertTrue(resolved.streams[0].preview)
            assertFalse(resolved.streams[1].preview)
            assertFalse(resolved.streams[2].preview)
        } finally { instance.close(); dir.deleteRecursively() }
    }

    @Test fun resolvePassesThroughParallelRangeWithCeiling96() {
        val manifest = PluginManifest.decode("""{"schema":1,"id":"com.example.test.video","name":"Test","version":"1.0.0","author":{"name":"t"},
            "type":"video","adult":false,"minAppVersion":"1.0","entry":"main.js","permissions":{"http":["*.example.com"],"media":["cdn.example.net"],"storage":true},
            "capabilities":["home","detail","play"]}""")
        assertTrue(manifest.problems().isEmpty())
        val script = """
            export default {
                home() { return { items: [{ id: 'series-1', title: '测试剧' }] }; },
                detail({ id }) { return { id, title: '测试剧', lines: [{ name: '线路1', episodes: [{ id: 'ep-1', name: '第一集' }] }] }; },
                play({ id, episodeId }) {
                    if (id !== 'series-1' || episodeId !== 'ep-1') throw host.error('E_NOT_FOUND', '剧集不匹配');
                    return { streams: [
                        { url: 'https://cdn.example.com/a.mp4', proxy: { parallelRange: { connections: 48, blockBytes: 1048576 } } },
                        { url: 'https://cdn.example.com/b.mp4', proxy: { parallelRange: { connections: 96 } } },
                        { url: 'https://cdn.example.com/c.mp4', proxy: { parallelRange: { connections: 10000 } } },
                        { url: 'https://cdn.example.com/d.mp4' },
                        { url: 'https://cdn.example.com/e.mp4', proxy: {} }
                    ] };
                }
            };
        """.trimIndent()
        val bundle = PluginBundle(manifest, mapOf("main.js" to script))
        val dir = Files.createTempDirectory("video-resolve-parallel").toFile()
        val host = PluginHost(manifest, dir)
        // Non-null fixture skips the DNS SSRF check in PluginVideo.resolve (fixture == null gate).
        host.fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(0)) }
        val instance = PluginInstance(bundle, host) { TestEngine() }
        try {
            val ep = HGEpisode(1, PluginVideo.epVid(manifest.id, "series-1", "ep-1"), 0, "第一集")
            val resolved = PluginVideo(instance).resolve(ep)
            assertEquals(5, resolved.streams.size)

            // The plugin controls requested concurrency: declared 48 and 96 pass through untouched.
            assertEquals(48, resolved.streams[0].parallelConnections)
            assertEquals(1048576, resolved.streams[0].parallelBlockBytes)
            assertEquals(96, resolved.streams[1].parallelConnections)

            // The host ceiling is only a malformed-input safety cap: 10000 clamps to 96.
            assertEquals(96, resolved.streams[2].parallelConnections)

            // Undeclared (no proxy at all, or proxy without parallelRange) stays 0 = feature off.
            assertEquals(0, resolved.streams[3].parallelConnections)
            assertEquals(0, resolved.streams[3].parallelBlockBytes)
            assertEquals(0, resolved.streams[4].parallelConnections)
            assertEquals(0, resolved.streams[4].parallelBlockBytes)
        } finally { instance.close(); dir.deleteRecursively() }
    }

    /** Real JS execution in the JVM harness; production uses the same glue with QuickJS. Copied from PluginAudiobookTest (private there). */
    private class TestEngine : PluginEngine {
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
}
