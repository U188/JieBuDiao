package com.iduanju.jiebudiao.core.plugin

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.graalvm.polyglot.Context
import org.graalvm.polyglot.HostAccess
import org.graalvm.polyglot.Source
import org.graalvm.polyglot.proxy.ProxyExecutable
import java.nio.file.Files

class PluginAudiobookTest {
    @Test fun sharedContractShapeKeepsCrossPlatformFields() {
        val raw = requireNotNull(javaClass.classLoader.getResourceAsStream("audiobook-contract.json"))
            .bufferedReader().use { it.readText() }
        val o = JSONObject(raw)
        assertEquals("audiobook", o.getString("type"))
        assertEquals("book-1", o.getJSONObject("book").getString("id"))
        assertEquals("chapter-1", o.getJSONArray("chapters").getJSONObject(0).getString("id"))
        assertEquals("https://audio.example.com/chapter-1.m4a", o.getJSONObject("play").getString("url"))
    }
    private val book = Audiobook("com.test.audio", "book/1?x=2", "测试书籍", "作者", "主播")

    @Test fun audioOnlyPluginsRequireDirectoryAndPlayButNotTextContent() {
        val m = PluginManifest.decode("""{"schema":1,"id":"com.test.audio","name":"听书测试","version":"1.0.0",
            "author":{"name":"test"},"type":"audiobook","adult":false,"minAppVersion":"1.6.50","entry":"main.js",
            "permissions":{"http":["example.com"]},"capabilities":["detail","chapters","play"]}""")
        assertEquals(PluginType.audiobook, m.type)
        assertTrue(m.problems().isEmpty())
        val missing = m.copy(capabilities = listOf("detail", "play"))
        assertTrue(missing.problems().contains("type=audiobook 必须实现 chapters"))
        assertEquals(listOf("play"), PluginType.music.required)
        assertTrue("content" in PluginType.novel.required)
    }

    @Test fun overlappingPagesKeepStableCanonicalOrder() {
        val first = AudiobookDirectory().append(AudiobookChapterPage(listOf(
            AudiobookChapter("chapter/10", "第一章"), AudiobookChapter("chapter/2", "第二章")), true, "page-b"))
        val next = first.append(AudiobookChapterPage(listOf(AudiobookChapter("chapter/2", "重复"), AudiobookChapter("chapter/5", "第三章")), false, null))
        assertEquals(listOf("chapter/10", "chapter/2", "chapter/5"), next.chapters.map { it.id })
        assertEquals(3, next.nextPage)
        assertFalse(next.hasMore)
        assertEquals("page-b", first.nextCursor)
    }

    @Test fun brokenPaginationReportsErrorInsteadOfSilentlyTruncatingBook() {
        val first = AudiobookDirectory().append(AudiobookChapterPage(listOf(AudiobookChapter("1", "一")), true, "cursor"))
        assertThrows(PluginException::class.java) { first.append(AudiobookChapterPage(listOf(AudiobookChapter("1", "一")), true, "next")) }
        assertThrows(PluginException::class.java) { first.append(AudiobookChapterPage(listOf(AudiobookChapter("2", "二")), true, "cursor")) }
    }

    @Test fun chapterIdsRemainOpaqueAndMalformedRowsAreNotLostSilently() {
        val page = PluginAudiobook.parseChapters(JSONObject("""{"chapters":[{"id":"a/b?#","title":"第一章","durationMs":123456,"isVip":true}],"hasMore":true,"nextCursor":"opaque/1"}"""))
        assertEquals("a/b?#", page.chapters.single().id)
        assertEquals(123456L, page.chapters.single().durationMs)
        assertTrue(page.chapters.single().isVip)
        assertThrows(PluginException::class.java) { PluginAudiobook.parseChapters(JSONObject("""{"chapters":[{"title":"无ID"}]}""")) }
        assertThrows(PluginException::class.java) { PluginAudiobook.parseChapters(JSONObject()) }
    }

    @Test fun resumeIdentityAndCompletionSurviveRestartAndMerge() {
        val saved = AudiobookProgress(book, "c/9", "第九章", 100_123, 200_000, 500, true)
        val restored = AudiobookProgress.fromJSON(JSONObject(saved.toJSON().toString()))!!
        assertEquals(saved, restored)
        val other = saved.copy(book = book.copy(pluginId = "com.other.audio"))
        val merged = AudiobookProgress.merge(listOf(saved), listOf(saved.copy(positionMs = 5, updatedAtMs = 400), other))
        assertEquals(2, merged.size)
        assertEquals(saved, merged.first { it.book.key == book.key })
        assertNotEquals(book.copy(pluginId = "a::b", id = "c").key, book.copy(pluginId = "a", id = "b::c").key)
        assertFalse(saved.toJSON().toString().contains("playUrl"))
    }

    @Test fun pluginOwnedHomeAndCategoryKeepNestedNavigationAndPagination() {
        val o = JSONObject("""{
            "categories":[{"id":"root","name":"推荐","children":[{"id":"child","name":"玄幻"}]}],
            "sections":[{"id":"shelf","title":"热门","categoryId":"root","items":[{"id":"book/1?x=2","title":"测试书籍"}]}],
            "hasMore":true,"nextCursor":"next"
        }""")
        val page = PluginAudiobook.parseBrowse("com.test.audio", o)
        assertEquals("玄幻", page.categories.single().children.single().name)
        assertEquals("热门", page.sections.single().title)
        assertEquals("root", page.sections.single().categoryId)
        assertEquals(listOf(book.key), page.sections.single().items.map { it.key })
        assertTrue(page.hasMore)
        assertEquals("next", page.nextCursor)
        val duplicate = JSONObject("""{"categories":[{"id":"root","name":"甲"},{"id":"root","name":"乙"}]}""")
        assertThrows(PluginException::class.java) { PluginAudiobook.parseBrowse("com.test.audio", duplicate) }
        assertThrows(PluginException::class.java) { PluginAudiobook.parseBrowse("com.test.audio", JSONObject()) }
    }

    @Test fun novelStyleDiscoveryGroupsAndRankFlagsSurviveParsing() {
        val result = PluginAudiobook.parseBrowse("com.test.audio", JSONObject("""{"categories":[
            {"id":"editor","name":"主编推荐","group":"书城"},
            {"id":"rank","name":"热榜","group":"排行榜","isRank":true}
        ]}"""))
        assertEquals(listOf("书城", "排行榜"), result.categories.map { it.group })
        assertFalse(result.categories.first().isRank)
        assertTrue(result.categories.last().isRank)
        assertTrue(result.items.isEmpty())
    }

    @Test fun mediaPolicyAllowsAnyHttpHttpsAddress() {
        val policy = DomainPolicy(listOf("cdn.example.com", "*.audio.example.com"))
        // Address gates are open: declared, undeclared, userinfo, private/
        // loopback IPs, localhost and non-standard ports all pass unchanged.
        for (url in listOf(
            "https://cdn.example.com/track.m3u8?token=test",
            "https://part.audio.example.com/segment.ts",
            "http://cdn.example.com:8080/a.mp3",
            "http://evil.example:8080/a.mp3", "http://evil.example/a.mp3", "https://evil.example/a.mp3",
            "https://u:p@cdn.example.com/a", "http://u:p@cdn.example.com:8080/a",
            "https://cdn.example.com.attacker.test/a", "https://127.0.0.1/a",
            "http://192.168.1.1:8080/a", "http://10.0.0.1/a", "http://169.254.1.1/a",
            "http://9.9.9.9:8080/a", "https://localhost/a", "http://[::1]:8080/a",
        )) AudiobookMediaPolicy.requireAllowed(url, policy)
        // Only scheme/structure checks remain.
        for (url in listOf("file:///a", "ftp://cdn.example.com/a", "not a url", ""))
            assertThrows(url, PluginException::class.java) { AudiobookMediaPolicy.requireAllowed(url, policy) }
    }

    @Test fun coverUsesPluginImagePolicyAndBookRoundTripPreservesMetadata() {
        val parsed = PluginAudiobook.parseBook(book.pluginId, JSONObject().put("id", book.id).put("title", book.title)
            .put("narrator", "主播").put("cover", "https://cdn.example.com/cover.jpg")
            .put("coverHeaders", JSONObject().put("Referer", "https://example.com/")))!!
        assertTrue(parsed.cover.startsWith("idjimg://"))
        assertEquals(parsed, Audiobook.fromJSON(JSONObject(parsed.toJSON().toString())))
        assertEquals("https://cdn.example.com/cover.jpg", PluginMedia.parse(parsed.cover)!!.url)
        assertNull(PluginAudiobook.parseBook(book.pluginId, JSONObject().put("id", "1")))
    }

    @Test fun installedScriptRunsSearchDirectoryAndPlaybackThroughHostContract() {
        val manifest = PluginManifest.decode("""{"schema":1,"id":"com.test.audio","name":"测试","version":"1.0.0",
            "author":{"name":"test"},"type":"audiobook","adult":false,"minAppVersion":"1.6.50","entry":"main.js",
            "permissions":{"http":["example.com"],"media":["cdn.example.com"]},
            "capabilities":["home","category","search","detail","chapters","play"]}""")
        val script = """
            export default {
                home() { return { categories: [{ id: 'cat-1', name: '推荐', children: [{ id: 'cat-1-fantasy', name: '玄幻' }] }],
                    sections: [{ id: 'shelf-1', title: '热门', categoryId: 'cat-1', items: [{ id: 'book/1', title: '测试书籍' }] }] }; },
                category({ id, page }) { if (id !== 'cat-1-fantasy') throw host.error('E_NOT_FOUND', '无此分类');
                    return { items: [{ id: 'book/' + page, title: '第' + page + '页' }], hasMore: page === 1 }; },
                search({ keyword, page }) { return { items: [{ id: 'book/1', title: keyword }], hasMore: page === 1 }; },
                detail({ id }) { return { id, title: '测试书籍', narrator: '主播' }; },
                chapters({ id, page, cursor }) {
                    if (id !== 'book/1') throw host.error('E_NOT_FOUND', '没有这本书');
                    if (page === 1) return { chapters: [{ id: 'chapter/1', title: '第一章' }], hasMore: true, nextCursor: 'next' };
                    if (cursor !== 'next') throw host.error('E_PARSE', '游标丢失');
                    return { chapters: [{ id: 'chapter/2', title: '第二章' }], hasMore: false };
                },
                async play({ bookId, chapterId }) {
                    if (bookId !== 'book/1') throw host.error('E_NOT_FOUND', '书籍不匹配');
                    if (chapterId === 'locked') throw host.error('E_LOGIN_REQUIRED', '需要登录');
                    if (chapterId === 'paid') throw host.error('E_UNSUPPORTED', '此章节需要购买或会员权限');
                    return { url: 'https://cdn.example.com/' + chapterId + '.mp3', headers: { Referer: 'https://example.com/', Cookie: 'must-not-pass' } };
                }
            };
        """.trimIndent()
        val bundle = PluginBundle(manifest, mapOf("main.js" to script))
        val dir = Files.createTempDirectory("audiobook-contract").toFile()
        val instance = PluginInstance(bundle, PluginHost(manifest, dir)) { TestEngine() }
        try {
            assertTrue(manifest.type!!.required.all(instance::has))
            val plugin = PluginAudiobook(instance)
            val home = plugin.home()
            assertEquals("玄幻", home.categories.single().children.single().name)
            assertEquals("热门", home.sections.single().title)
            val browse = plugin.category("cat-1-fantasy", 1)
            assertTrue(browse.hasMore)
            assertEquals("book/1", browse.items.single().id)
            val result = plugin.search("故事", 1)
            assertTrue(result.hasMore)
            assertEquals("故事", result.items.single().title)
            val b = plugin.detail(result.items.single().id)
            var directory = AudiobookDirectory()
            directory = directory.append(plugin.chapters(b.id, directory))
            directory = directory.append(plugin.chapters(b.id, directory))
            assertEquals(listOf("chapter/1", "chapter/2"), directory.chapters.map { it.id })
            val audio = plugin.play(b.id, directory.chapters.last().id)
            assertEquals("https://cdn.example.com/chapter/2.mp3", audio.url)
            assertFalse(audio.headers.keys.any { it.equals("Cookie", true) })
            val failure = assertThrows(PluginException::class.java) { plugin.play(b.id, "locked") }
            assertEquals("E_LOGIN_REQUIRED", failure.code)
            val paid = assertThrows(PluginException::class.java) { plugin.play(b.id, "paid") }
            assertEquals("E_UNSUPPORTED", paid.code)
            assertEquals("此章节需要购买或会员权限", paid.friendly)
            assertEquals("这个插件不支持该操作", PluginException("E_UNSUPPORTED", " ").friendly)
        } finally { instance.close(); dir.deleteRecursively() }
    }

    /** Real JS execution in the JVM harness; production uses the same glue with QuickJS. */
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
