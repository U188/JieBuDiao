package com.iduanju.jiebudiao.core.plugin

import com.iduanju.jiebudiao.core.hongguo.HGSeriesDetail
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.HostAccess
import org.graalvm.polyglot.Source
import org.graalvm.polyglot.proxy.ProxyExecutable
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/**
 * Detail-layer tests for the [EpisodeOrder] wiring in [PluginVideo.detail]:
 * disordered plugin lines are re-sorted on their raw names before fallback
 * naming and ep renumbering, live lines pass through, and
 * [HGSeriesDetail.episodes] (the first line) shares the sorted order with
 * [HGSeriesDetail.lines] so the episode picker and the playback queue
 * (index +/-1 auto-next) see one and the same list. UI itself is not asserted.
 */
class PluginVideoEpisodeOrderTest {

    private fun vid(eid: String) = PluginVideo.epVid(PLUGIN_ID, "series-1", eid)

    @Test fun disorderedLineIsSortedAndEpisodesMatchFirstLine() {
        val detail = detailFor(
            type = "video",
            script = """
                export default {
                    home() { return { items: [{ id: 'series-1', title: '测试剧' }] }; },
                    detail({ id }) { return { id, title: '测试剧', lines: [
                        { name: '线路1', episodes: [
                            { id: 'e3', name: '第3集', duration: 30 },
                            { id: '', name: '第0集', duration: 999 },
                            { id: 'e1', name: '第1集', duration: 10 },
                            { id: 'e10', name: '第10集', duration: 100 },
                            { id: 'e2', name: '第2集', duration: 20 }
                        ] },
                        { name: '线路2', episodes: [
                            { id: 'f2', name: '第2集', duration: 22 },
                            { id: 'f1', name: '第1集', duration: 11 }
                        ] }
                    ] }; },
                    play() { return { streams: [{ url: 'https://cdn.example.com/a.mp4' }] }; }
                };
            """.trimIndent(),
        )

        // Natural (numeric) order, empty-id row skipped before sorting.
        val expected = listOf(vid("e1"), vid("e2"), vid("e3"), vid("e10"))
        assertEquals(expected, detail.lines[0].episodes.map { it.vid })
        // episodes is the first line: picker and playback queue share this order.
        assertEquals(detail.lines[0].episodes.map { it.vid }, detail.episodes.map { it.vid })
        assertEquals(expected, detail.episodes.map { it.vid })
        // ep is renumbered 1..N after sorting; duration and name travel with the episode.
        assertEquals(listOf(1, 2, 3, 4), detail.episodes.map { it.ep })
        assertEquals(listOf(10, 20, 30, 100), detail.episodes.map { it.duration })
        assertEquals(listOf("第1集", "第2集", "第3集", "第10集"), detail.episodes.map { it.title })
        assertTrue(detail.episodes.all { it.page == "线路1" })

        // The second line is sorted independently and keeps its own page label.
        assertEquals(listOf(vid("f1"), vid("f2")), detail.lines[1].episodes.map { it.vid })
        assertEquals(listOf(1, 2), detail.lines[1].episodes.map { it.ep })
        assertEquals(listOf(11, 22), detail.lines[1].episodes.map { it.duration })
        assertTrue(detail.lines[1].episodes.all { it.page == "线路2" })
    }

    @Test fun liveLinesAreNotSorted() {
        val script = """
            export default {
                home() { return { items: [{ id: 'series-1', title: '直播间' }] }; },
                detail({ id }) { return { id, title: '直播间', live: true, lines: [
                    { name: '频道', episodes: [
                        { id: 'c3', name: '第3集', duration: 30 },
                        { id: 'c1', name: '第1集', duration: 10 },
                        { id: 'c2', name: '第2集', duration: 20 }
                    ] }
                ] }; },
                play() { return { streams: [{ url: 'https://cdn.example.com/a.mp4' }] }; }
            };
        """.trimIndent()

        // Both live signals (manifest type=live and detail live=true) skip sorting:
        // live episodes are a channel list and must keep the plugin's order.
        for (type in listOf("live", "video")) {
            val detail = detailFor(type = type, script = script)
            assertTrue("type=$type", detail.isLive)
            assertEquals(listOf(vid("c3"), vid("c1"), vid("c2")), detail.episodes.map { it.vid })
            assertEquals(listOf(1, 2, 3), detail.episodes.map { it.ep })
            assertEquals(listOf("第3集", "第1集", "第2集"), detail.episodes.map { it.title })
            assertEquals(detail.lines[0].episodes.map { it.vid }, detail.episodes.map { it.vid })
        }
    }

    @Test fun emptyNameIsFilledAfterSortingWithNewPosition() {
        val detail = detailFor(
            type = "video",
            script = """
                export default {
                    home() { return { items: [{ id: 'series-1', title: '测试剧' }] }; },
                    detail({ id }) { return { id, title: '测试剧', lines: [
                        { name: '线路1', episodes: [
                            { id: 'e2', name: '第2集', duration: 20 },
                            { id: 'eX', duration: 50 },
                            { id: 'e1', name: '第1集', duration: 10 },
                            { id: 'e3', name: '第3集', duration: 30 },
                            { id: 'e4', name: '第4集', duration: 40 }
                        ] }
                    ] }; },
                    play() { return { streams: [{ url: 'https://cdn.example.com/a.mp4' }] }; }
                };
            """.trimIndent(),
        )

        // 4/5 parseable and disordered: the nameless episode has no key, so it
        // lands last; only then is it named, from its new position (5th), not
        // from its raw input position (2nd).
        assertEquals(
            listOf(vid("e1"), vid("e2"), vid("e3"), vid("e4"), vid("eX")),
            detail.episodes.map { it.vid },
        )
        assertEquals(listOf(1, 2, 3, 4, 5), detail.episodes.map { it.ep })
        assertEquals("第5集", detail.episodes[4].title)
        assertEquals(50, detail.episodes[4].duration)
    }

    @Test fun monotonicLinePassesThroughUnchanged() {
        val detail = detailFor(
            type = "video",
            script = """
                export default {
                    home() { return { items: [{ id: 'series-1', title: '测试剧' }] }; },
                    detail({ id }) { return { id, title: '测试剧', lines: [
                        { name: '线路1', episodes: [
                            { id: 'sp', name: '特别篇', duration: 5 },
                            { id: 'e1', name: '第1集', duration: 10 },
                            { id: 'e2', name: '第2集', duration: 20 },
                            { id: 'e3', name: '第3集', duration: 30 },
                            { id: 'e4', name: '第4集', duration: 40 }
                        ] }
                    ] }; },
                    play() { return { streams: [{ url: 'https://cdn.example.com/a.mp4' }] }; }
                };
            """.trimIndent(),
        )

        // The parseable subsequence 1..4 is already monotonic, so nothing
        // moves: the unnumbered head stays first (an unconditional sort
        // would push it to the tail).
        assertEquals(
            listOf(vid("sp"), vid("e1"), vid("e2"), vid("e3"), vid("e4")),
            detail.episodes.map { it.vid },
        )
        assertEquals(listOf(1, 2, 3, 4, 5), detail.episodes.map { it.ep })
        assertEquals(listOf("特别篇", "第1集", "第2集", "第3集", "第4集"), detail.episodes.map { it.title })
    }

    /** Runs one inline plugin through the real PluginVideo.detail mapping. */
    private fun detailFor(type: String, script: String): HGSeriesDetail {
        val manifest = PluginManifest.decode(
            """{"schema":1,"id":"$PLUGIN_ID","name":"Test","version":"1.0.0","author":{"name":"t"},
            "type":"$type","adult":false,"minAppVersion":"1.0","entry":"main.js","permissions":{"http":["*.example.com"],"media":["cdn.example.net"],"storage":true},
            "capabilities":["home","detail","play"]}"""
        )
        assertTrue(manifest.problems().isEmpty())
        val bundle = PluginBundle(manifest, mapOf("main.js" to script))
        val dir = Files.createTempDirectory("video-episode-order").toFile()
        val host = PluginHost(manifest, dir)
        // Non-null fixture keeps any host HTTP inside the sandbox harness.
        host.fixture = { _, _ -> Triple(200, emptyMap(), ByteArray(0)) }
        val instance = PluginInstance(bundle, host) { TestEngine() }
        try {
            return PluginVideo(instance).detail(PluginVideo.sid(manifest.id, "series-1"))
        } finally { instance.close(); dir.deleteRecursively() }
    }

    /** Real JS execution in the JVM harness; production uses the same glue with QuickJS. Copied from PluginVideoResolveTest. */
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

    private companion object {
        const val PLUGIN_ID = "com.example.test.video"
    }
}
