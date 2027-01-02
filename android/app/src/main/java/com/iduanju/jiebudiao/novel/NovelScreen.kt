package com.iduanju.jiebudiao.novel

import com.iduanju.jiebudiao.ui.theme.homeBackground

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import com.iduanju.jiebudiao.data.SearchHistoryStore
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runInterruptible
import org.json.JSONObject
import java.io.File

/**
 * idj1 `type: "novel"` plugins become synthetic [NovelSource]s (`bookSourceUrl = plugin:<id>`) so 搜索 / 目录 / 正文
 * all go through the shared plugin runtime. Persisted copies of those synthetic rows are dropped first.
 */
internal fun withPluginNovelSources(parsed: List<NovelSource>): List<NovelSource> {
    val base = parsed.filter { !it.isPlugin }
    val injected = runCatching {
        com.iduanju.jiebudiao.IdjApp.instance.plugins
            .plugins.filter { it.type == "novel" && (!it.adult || com.iduanju.jiebudiao.IdjApp.instance.cms.adultUnlocked) }
            .map { NovelSource(com.iduanju.jiebudiao.core.plugin.PluginNovelBridge.sourceJson(it.id, it.name).put("enabled", it.enabled)) }
    }.getOrDefault(emptyList())
    return base + injected
}

enum class NovelDisplay { Home, Content, Immersive }

/** Imported sources and reading progress are private to this installation. */
@Composable
fun NovelScreen(
    onBack: () -> Unit,
    embedded: Boolean = false,
    onDisplayChange: (NovelDisplay) -> Unit = {},
    isRootTab: Boolean = false,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("novel", 0) }
    val searchHistory = remember(context) { SearchHistoryStore(context, "novel", Int.MAX_VALUE) }
    // Small collections are parsed in place; a big one (megabytes of JSON) off the main thread, see [awaitSources].
    val rawSources = remember { prefs.getString("sources", "[]")!! }
    val knownSources = remember { SourceMemo.peek(rawSources) ?: if (rawSources.length < 64_000) SourceMemo.parse(rawSources) else null }
    fun restoreSources(parsed: List<NovelSource>): List<NovelSource> {
        val disabled = prefs.getStringSet("disabledNovelPlugins", emptySet()).orEmpty()
        return withPluginNovelSources(parsed).map { source ->
            if (source.isPlugin && source.id in disabled) NovelSource(source.json.put("enabled", false)) else source
        }
    }
    val sources = remember { mutableStateListOf<NovelSource>().apply { knownSources?.let { addAll(restoreSources(it)) } } }
    var sourcesReady by remember { mutableStateOf(knownSources != null) }
    val savedRank = remember { prefs.getString("rankSource", null) }
    fun pickSource() = savedRank?.takeIf { id -> sources.any { it.enabled && it.id == id } } ?: sources.firstOrNull { it.enabled }?.id.orEmpty()
    var selected by remember { mutableStateOf(pickSource()) }
    val vm: NovelViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "novel")
    var shelfRevision by vm::shelfRevision
    val pluginStore = com.iduanju.jiebudiao.IdjApp.instance.plugins
    val adultUnlocked = com.iduanju.jiebudiao.IdjApp.instance.cms.adultUnlocked
    val pluginNovelSig = pluginStore.plugins
        .filter { it.type == "novel" }
        .map { "${it.id}:${it.name}:${it.enabled}:${it.adult}" }
    val syncRev = NovelSyncBus.revision
    LaunchedEffect(syncRev) {
        if (syncRev > 0) {
            val latestRaw = prefs.getString("sources", "[]")!!
            val parsed = withContext(Dispatchers.Default) { SourceMemo.parse(latestRaw) }
            sources.clear()
            sources.addAll(restoreSources(parsed))
            if (sources.none { it.id == selected }) selected = pickSource()
            sourcesReady = true
            shelfRevision++
        }
    }
    LaunchedEffect(Unit) {
        if (!sourcesReady) {
            val parsed = withContext(Dispatchers.Default) { SourceMemo.parse(rawSources) }
            sources.addAll(restoreSources(parsed)); selected = pickSource(); sourcesReady = true
        }
    }
    LaunchedEffect(pluginNovelSig, adultUnlocked, sourcesReady) {
        if (!sourcesReady) return@LaunchedEffect
        val nonPlugin = sources.filterNot { it.isPlugin }
        val updated = restoreSources(nonPlugin)
        if (updated.map { Triple(it.id, it.name, it.enabled) } != sources.map { Triple(it.id, it.name, it.enabled) }) {
            sources.clear()
            sources.addAll(updated)
            if (sources.none { it.id == selected }) selected = pickSource()
            shelfRevision++
        }
    }
    suspend fun awaitSources() { if (!sourcesReady) snapshotFlow { sourcesReady }.first { it } }
    var continuingFromShelf by remember { mutableStateOf(false) }
    var bookSource by remember { mutableStateOf("") }
    val searchResults = vm.searchResults
    val searchList = rememberLazyListState()
    var searchSource by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    val importText = remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="import") }
    var chapters by remember { mutableStateOf<List<NovelChapter>>(emptyList()) }
    var bookDetails by remember { mutableStateOf<NovelBookDetails?>(null) }
    var currentBook by remember { mutableStateOf<NovelHit?>(null) }
    var chapterIndex by remember { mutableIntStateOf(-1) }
    var text by remember { mutableStateOf("") }
    var localBookId by remember { mutableStateOf("") }
    var localText by remember { mutableStateOf("") }
    var localRanges by remember { mutableStateOf<List<NovelParsed.Chapter>>(emptyList()) }
    var localTitle by remember { mutableStateOf("本地小说") }
    var localAuthor by remember { mutableStateOf("") }
    var localBook by remember { mutableStateOf(false) }
    val busy by vm::busy
    var error by vm::error
    var savedBook by remember { mutableStateOf(false) }
    var readMatch by remember { mutableStateOf<NovelMatch?>(null) }
    val authorHistory = remember { mutableListOf<AuthorReturn>() }
    var prefetch by remember { mutableIntStateOf(prefs.getInt("prefetch",3)) }
    var showDownload by remember { mutableStateOf(false) }
    var switchFrom by remember { mutableStateOf<Int?>(null) }
    val readGeneration by vm::readGeneration
    var readerOpen by remember { mutableStateOf(false) }
    var rankGeneration by vm::rankGeneration
    var rankJob by vm::rankJob
    val prefetchJob by vm::prefetchJob
    var visibleChapter by remember { mutableIntStateOf(-1) }
    var searching by remember { mutableStateOf(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="search") }
    var shelf by remember { mutableStateOf(!(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="rank")) }
    var sourcePage by remember { mutableStateOf(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="sources") }
    var loginSource by remember { mutableStateOf<NovelSource?>(null) }
    var debugSource by remember { mutableStateOf<NovelSource?>(null) }
    var editSource by remember { mutableStateOf<NovelSource?>(null) }
    var showBatchCheck by remember { mutableStateOf(false) }
    var showReplaceRules by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<String?>(null) }
    var sourceRevision by remember { mutableIntStateOf(0) }
    var sourceFile by remember { mutableStateOf(false) }
    val cacheRoot = com.iduanju.jiebudiao.IdjApp.instance.novelCacheDir
    val cache = com.iduanju.jiebudiao.IdjApp.instance.novelCache
    val localLib = com.iduanju.jiebudiao.IdjApp.instance.localBooks
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val sourceState = remember { derivedStateOf { val id = if (currentBook == null) selected else bookSource; sources.firstOrNull { it.id == id } } }
    val source = sourceState.value
    val enabled by remember { derivedStateOf { sources.filter { it.enabled } } }
    val searchable = remember(enabled) { enabled.filter { it.searchable } }
    val discoverySource = remember(enabled, selected) { enabled.firstOrNull { it.id == selected } ?: enabled.firstOrNull() }
    val discovery = remember(discoverySource) { DiscoveryState(vm, discoverySource) }
    LaunchedEffect(discovery, shelf, searching, sourcesReady) {
        if (sourcesReady && discoverySource != null) {
            selected = discoverySource.id
            prefs.edit().putString("rankSource", selected).apply()
            if (!shelf || searching) discovery.start()
        }
    }
    LaunchedEffect(searchable) {
        if (searchSource.isNotEmpty() && searchable.none { it.id == searchSource }) {
            searchSource = ""
            searchResults.clear()
        }
    }
    fun migrateLegacyLocal() {
        val legacyFile = File(context.filesDir, "novel-local.txt")
        if (!legacyFile.isFile) return
        val name = prefs.getString("localName", "本地小说") ?: "本地小说"
        val author = prefs.getString("localAuthor", "") ?: ""
        val fallbackTs = legacyFile.lastModified().takeIf { it > 0L } ?: 1L
        val migrated = localLib.migrateLegacy(legacyFile, name, author, nowMs = fallbackTs) ?: return
        val progMap = NovelProgressStore.readAll(prefs)
        val idKey = "local|${migrated.id}"
        if (idKey !in progMap) {
            val legacyRec = progMap["local|${migrated.title}"] ?: if (migrated.title == "本地小说") progMap["local|local"] else null
            if (legacyRec != null) {
                NovelProgressStore.mergeRecords(prefs, mapOf(idKey to legacyRec))
                if (legacyRec.offset > 0) {
                    prefs.edit().putInt("reader.offset.$idKey.${legacyRec.chapter}", legacyRec.offset).apply()
                }
            }
        }
    }
    fun localSavedPos(progMap: Map<String, NovelProgressStore.Record>, key: String): LocalNovelLibrary.SavedPos? =
        progMap[key]?.let { LocalNovelLibrary.SavedPos(it.chapter, it.offset, it.updatedAt) }
    fun localProgress(): Map<String, NovelProgressStore.Record> {
        val records = NovelProgressStore.readAll(prefs)
        val identified = records.filterKeys { it.startsWith("local|") && LocalNovelLibrary.isSafeId(it.removePrefix("local|")) }.values.toHashSet()
        return records.filterNot { (key, value) ->
            key.startsWith("local|") && !LocalNovelLibrary.isSafeId(key.removePrefix("local|")) && value in identified
        }
    }
    fun loadShelf(): List<ShelfEntry> {
        migrateLegacyLocal()
        val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrDefault(JSONObject())
        val lastSrc = last.optString("source")
        val lastUrl = last.optString("url")
        val lastName = last.optString("name")
        val lastCh = last.optInt("chapter", -1)
        val progMap = localProgress()
        val out = mutableListOf<Pair<Long, ShelfEntry>>()
        localLib.list().forEach { entry ->
            val byId = localSavedPos(progMap, "local|${entry.id}")
            val byTitle = localSavedPos(progMap, "local|${entry.title}")
            val byLegacy = if (entry.title == "本地小说") localSavedPos(progMap, "local|local") else null
            val isLast = lastSrc == "local" && (lastUrl == entry.id || (lastUrl == "local" && (lastName == entry.title || lastName.isEmpty())))
            val resolved = LocalNovelLibrary.resolveProgress(
                byBookId = byId,
                byTitle = byTitle,
                byLegacy = byLegacy,
                lastChapter = if (isLast) lastCh else -1,
                chapterCount = entry.chapters.size,
                bookAddedAt = entry.addedAt,
            )
            val ch = resolved?.first ?: -1
            val recUpdated = maxOf(byId?.updatedAt ?: 0L, byTitle?.takeIf { entry.addedAt <= 0L || it.updatedAt >= entry.addedAt }?.updatedAt ?: 0L, byLegacy?.updatedAt ?: 0L)
            val sortTs = maxOf(recUpdated, entry.addedAt)
            out += sortTs to ShelfEntry(
                sourceId = "local",
                book = NovelHit(entry.title, entry.author, entry.id, kind = "TXT 文件"),
                totalChapters = entry.chapters.size,
                currentChapter = ch,
                currentChapterTitle = entry.chapters.getOrNull(ch)?.title.orEmpty(),
                isLocal = true,
                addedAt = entry.addedAt,
            )
        }
        ShelfMemo.books(cache, cacheRoot).sortedByDescending { it.addedAt }.forEach { saved ->
            val rec = progMap["${saved.source}|${saved.book.url}"]
            val isLast = saved.source == lastSrc && saved.book.url == lastUrl
            val ch = when {
                rec != null && rec.chapter in saved.chapters.indices -> rec.chapter
                isLast && lastCh in saved.chapters.indices -> lastCh
                else -> -1
            }
            val mergedBook = saved.details?.let { d ->
                saved.book.copy(
                    cover = d.cover.ifBlank { saved.book.cover },
                    author = d.author.ifBlank { saved.book.author },
                    kind = d.kind.ifBlank { saved.book.kind },
                    latest = d.latest.ifBlank { saved.book.latest },
                )
            } ?: saved.book
            val sortTs = maxOf(rec?.updatedAt ?: 0L, saved.addedAt)
            out += sortTs to ShelfEntry(
                saved.source, mergedBook, saved.chapters.size, ch, saved.chapters.getOrNull(ch)?.title.orEmpty(),
                isLocal = false, addedAt = saved.addedAt,
                pinned = saved.pinned, sortOrder = saved.sortOrder,
            )
        }
        // 云端置顶 → sortOrder（有值在前）→ 原本的"在读优先 + 最近"顺序。
        return out.sortedWith(
            compareByDescending<Pair<Long, ShelfEntry>> { it.second.pinned }
                .thenBy { it.second.sortOrder ?: Int.MAX_VALUE }
                .thenByDescending { it.second.currentChapter >= 0 }
                .thenByDescending { it.first }
        ).map { it.second }
    }
    val shelfState = remember { NovelShelfState() }
    var shelfEntries by remember { mutableStateOf(emptyList<ShelfEntry>()) }
    // 云端书架里、本机还没加入的插件书（`PluginAccountManager.cloudShelf`），点一下补目录并入架。
    val accounts = com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts
    val shelfSessions = sources.mapNotNull { source ->
        val pluginId = source.pluginId ?: return@mapNotNull null
        accounts.session(pluginId)?.let { pluginId to it }
    }.toMap()
    var cloudShelfRows by remember(shelfSessions) { mutableStateOf<List<Pair<String, com.iduanju.jiebudiao.core.plugin.PluginNovelShelfItem>>>(emptyList()) }
    LaunchedEffect(shelfRevision, shelf, sourcesReady, shelfSessions) {
        if (!shelf || !sourcesReady) return@LaunchedEffect
        for ((pid, expected) in shelfSessions) {
            if (accounts.session(pid) == expected) accounts.syncNovelShelf(pid)
        }
        cloudShelfRows = withContext(Dispatchers.IO) {
            shelfSessions.keys.flatMap { pid -> accounts.cloudShelf(pid).map { pid to it } }
        }
    }
    var shelfLoading by remember { mutableStateOf(true) }
    var shelfLoadFailed by remember { mutableStateOf(false) }
    val shelfVisible = shelf && !searching && !sourcePage && currentBook == null && !readerOpen && text.isEmpty()
    LaunchedEffect(shelfVisible, shelfRevision) {
        if (!shelfVisible) return@LaunchedEffect
        shelfLoading = shelfEntries.isEmpty()
        shelfLoadFailed = false
        try {
            shelfEntries = withContext(Dispatchers.IO) { loadShelf() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            shelfLoadFailed = true
        } finally {
            shelfLoading = false
        }
    }
    fun submitSearch(record: Boolean = true) {
        val term = query.trim()
        if (term.isEmpty()) return
        query = term
        if (record) searchHistory.add(term)
        keyboard?.hide()
        focus.clearFocus()
        searchList.requestScrollToItem(0)
        vm.submitSearch(if (searchSource.isEmpty()) searchable else searchable.filter { it.id == searchSource }, query)
    }
    val display = when {
        sourcePage || readerOpen || text.isNotEmpty() || NovelPlayback.state?.queue?.readerAudio == false -> NovelDisplay.Immersive
        searching || currentBook != null || (shelfVisible && shelfState.managing) -> NovelDisplay.Content
        !shelf && !isRootTab -> NovelDisplay.Content
        else -> NovelDisplay.Home
    }
    LaunchedEffect(display) { if (embedded) onDisplayChange(display) }
    DisposableEffect(Unit) { onDispose { if (embedded) onDisplayChange(NovelDisplay.Home) } }
    fun work(block: suspend () -> Unit) = vm.work(block)
    fun launchRead(block: suspend () -> Unit) = vm.launchRead(block)
    DisposableEffect(Unit) {
        onDispose {
            rankGeneration++
            vm.cancelRead()
            rankJob?.cancel()
            prefetchJob?.cancel()
            searchResults.clear()
        }
    }
    fun saveSources(): Job? {
        if (!sourcesReady) return null
        return SourceMemo.save(prefs, sources.filterNot { it.isPlugin })
    }
    fun toggleSources(ids: Set<String>, on: Boolean) {
        if (!on) vm.stopSourceTasks(ids)
        val plugins = sources.filter { it.isPlugin && it.id in ids }
        if (plugins.isNotEmpty()) {
            val disabled = prefs.getStringSet("disabledNovelPlugins", emptySet()).orEmpty()
            val targets = plugins.mapTo(HashSet()) { it.id }
            prefs.edit().putStringSet("disabledNovelPlugins", if (on) disabled - targets else disabled + targets).apply()
            if (on) pluginStore.setEnabledBatch(plugins.mapNotNullTo(HashSet()) { it.pluginId }, true)
        }
        val updated = sources.map { item ->
            if (item.id in ids && item.enabled != on) NovelSource(JSONObject(item.json.toString()).put("enabled", on)) else item
        }
        sources.clear(); sources.addAll(updated)
        if (sources.any { !it.isPlugin && it.id in ids }) saveSources()
    }
    fun deleteSources(ids: Set<String>) {
        sources.removeAll { !it.isPlugin && it.id in ids }
        if (selected in ids) selected = pickSource()
        saveSources()
    }
    suspend fun addSources(raw: String) {
        awaitSources()
        val report = withContext(Dispatchers.Default) { NovelSources.importReport(raw) }
        val parsed = report.sources.filterNot { it.isPlugin }.distinctBy { it.id }
        require(parsed.isNotEmpty()) { if(report.unsupported>0)report.message else "没有可用的 Legado 文本/媒体/RSS 源" }
        val replaced = parsed.mapTo(HashSet()) { it.id }
        sources.removeAll { it.id in replaced }; sources.addAll(parsed)
        saveSources()?.join(); selected = parsed.first().id; importResult = report.message
        importText.value = ""
    }
    fun applyLoadedLocal(loaded: LocalNovelLibrary.Loaded, message: String? = null) {
        readMatch = null
        importing = false
        sourcePage = false
        val entry = loaded.entry
        val progMap = localProgress()
        val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrDefault(JSONObject())
        val isLast = last.optString("source") == "local" && (last.optString("url") == entry.id || (last.optString("url") == "local" && (last.optString("name") == entry.title || last.optString("name").isEmpty())))
        val resolved = LocalNovelLibrary.resolveProgress(
            byBookId = localSavedPos(progMap, "local|${entry.id}"),
            byTitle = localSavedPos(progMap, "local|${entry.title}"),
            byLegacy = if (entry.title == "本地小说") localSavedPos(progMap, "local|local") else null,
            lastChapter = if (isLast) last.optInt("chapter", -1) else -1,
            chapterCount = entry.chapters.size,
            bookAddedAt = entry.addedAt,
        )
        val startChapter = resolved?.first ?: 0
        val startOffset = resolved?.second ?: 0
        localBookId = entry.id
        localText = loaded.text
        localRanges = entry.chapters
        localTitle = entry.title
        localAuthor = entry.author
        chapters = entry.chapters.mapIndexed { i, c -> NovelChapter(c.title, "local:$i", i) }
        chapterIndex = startChapter
        val range = entry.chapters[startChapter]
        text = loaded.text.substring(range.start, range.end).ifBlank { "${chapters.getOrNull(startChapter)?.title.orEmpty()}\n（本章暂无内容）" }
        if (startOffset > 0 && prefs.getInt("reader.offset.local|${entry.id}.$startChapter", 0) <= 0) {
            prefs.edit().putInt("reader.offset.local|${entry.id}.$startChapter", startOffset).apply()
        }
        localBook = true; currentBook = null; readerOpen = true
        error = null
        if (message != null) importResult = message
        shelfRevision++
    }
    suspend fun openLocal(bytes: ByteArray, fileName: String) {
        val loaded = withContext(Dispatchers.IO) {
            migrateLegacyLocal()
            val imported = localLib.import(bytes, fileName)
            NovelProgressStore.clearDeletedBook(prefs, "local|${imported.entry.title}|${imported.entry.author}")
            imported
        }
        applyLoadedLocal(loaded, "已导入《${loaded.entry.title}》· ${loaded.entry.chapters.size} 章")
    }
    suspend fun loadText(sc: NovelSource, book: NovelHit, toc: List<NovelChapter>, index: Int): String {
        val chapter = toc[index]
        return withContext(Dispatchers.IO) {
            val active = currentCoroutineContext()
            cache.load(sc.id, book.url, chapter.url, checkActive = { active.ensureActive() }) {
                SourceMemo.requireEnabled(sc)
                NovelSources.content(sc, chapter, toc.getOrNull(index + 1)?.url, book.url, book.name)
            }
        }
    }
    suspend fun openChapter(sc: NovelSource, book: NovelHit, toc: List<NovelChapter>, index: Int, beforeOpen: suspend () -> Unit = {}) {
        val token = readGeneration
        val resolve = { position: Int ->
            SourceMemo.requireEnabled(sc)
            LegadoMedia.resolve(sc, toc[position].copy(index = position), book.url, toc.getOrNull(position + 1)?.url)
        }
        val video = if (sc.isMedia && sc.bookSourceType == 4) runInterruptible(Dispatchers.IO) { resolve(index) } else null
        val body = if (sc.isMedia) "" else loadText(sc, book, toc, index)
        if (token != readGeneration) throw CancellationException("Reading session changed")
        beforeOpen()
        if (token != readGeneration) throw CancellationException("Reading session changed")
        val key = "${sc.id}|${book.url}"
        if (sc.isMedia) {
            val queue = NovelPlayback.Queue(key, book.name, sc.bookSourceType, toc.map { it.title }, book.cover, sc, resolve)
            NovelPlayback.start(context, queue, index, video)
        }
        prefetchJob?.cancel()
        chapterIndex = index
        localBook = false
        readerOpen = !sc.isMedia
        text = body
        if (sc.isMedia) return
        val chapter = toc[index]
        val last = JSONObject().put("source", sc.id).put("name", book.name).put("author", book.author).put("url", book.url).put("chapter", index)
        val savedOffset = NovelProgressStore.offset(prefs, key, index)
        sc.pluginId?.let { pid ->
            com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.notePluginChapter(pid, book.url, index, chapter.url)
        }
        NovelProgressStore.record(prefs, key, "web|$key", index, savedOffset, chapter.title, last)
        vm.prefetchFrom(cache, sc, book, toc, index, prefetch)
    }
    suspend fun read(index: Int, selectedSource: NovelSource? = source, bookToSave: NovelHit? = currentBook) {
        NovelProgressStore.flush()
        if (localBook) {
            val range = localRanges.getOrNull(index) ?: return
            chapterIndex = index
            text = localText.substring(range.start, range.end).ifBlank { "${chapters.getOrNull(index)?.title.orEmpty()}\n（本章暂无内容）" }
            readerOpen = true
            return
        }
        awaitSources()
        if (index in chapters.indices) openChapter(selectedSource ?: sourceState.value ?: return, bookToSave ?: return, chapters, index)
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work {
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) { val n = stream.read(buffer); if (n < 0) break; require(out.size() + n <= 20 * 1024 * 1024) { "文件超过 20 MB" }; out.write(buffer, 0, n) }
                out.toByteArray()
            } ?: error("无法读取文件") }
            val name = withContext(Dispatchers.IO) { context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else "本地小说.txt" } ?: "本地小说.txt" }
            if (sourceFile) addSources(withContext(Dispatchers.Default) { NovelImport.decode(bytes) }) else {
                require(!name.endsWith(".js", true) && !name.endsWith(".json", true)) { "请在书源中导入此文件" }
                openLocal(bytes, name)
            }
        }
    }
    suspend fun cachedChapters(): Set<Int> {
        val book = currentBook ?: return emptySet()
        val id = bookSource
        val toc = chapters
        return withContext(Dispatchers.IO) { cache.cachedIndices(id, book.url, toc) }
    }
    suspend fun searchChapters(term: String): List<NovelCache.SearchHit> {
        if (localBook) {
            val ranges = localRanges
            val whole = localText
            return withContext(Dispatchers.Default) {
                ranges.mapIndexedNotNull { index, range ->
                    ensureActive()
                    val content = ReaderText.clean(whole.substring(range.start, range.end))
                    val at = content.indexOf(term, ignoreCase = true)
                    if (at < 0) null else NovelCache.SearchHit(index, at, content.substring((at - 16).coerceAtLeast(0)).take(60).replace('\n', ' '))
                }
            }
        }
        val book = currentBook ?: return emptyList()
        val id = bookSource
        val toc = chapters
        return runInterruptible(Dispatchers.IO) { cache.search(id, book.url, toc, term) }
    }
    // Saves the book to the shelf (cache + tombstone + plugin sync) and refreshes the shelf.
    suspend fun persistShelf(book: NovelHit) {
        val id = bookSource
        val toc = chapters
        val details = bookDetails
        withContext(Dispatchers.IO) { cache.saveBook(id, book, toc, details); NovelProgressStore.clearDeletedBook(prefs, "web|$id|${book.url}") }
        if (currentBook?.url == book.url && bookSource == id) savedBook = true
        com.iduanju.jiebudiao.core.plugin.PluginNovelSource.pluginIdOf(id)?.let { pid ->
            com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.syncNovelShelfItemAsync(pid, book.url, true)
        }
        shelfRevision++
    }
    suspend fun switchEdition(origin: Int, sc: NovelSource, book: NovelHit) {
        val title = chapters.getOrNull(origin)?.title?.replace(Blanks, "")
        val details = runInterruptible(Dispatchers.IO) { NovelSources.details(sc, book.url) }
        val toc = details.chapters
        require(toc.isNotEmpty()) { "该源目录为空" }
        val match = withContext(Dispatchers.Default) {
            val found = if (title.isNullOrEmpty()) -1 else toc.indexOfFirst { it.title.replace(Blanks, "") == title }
            if (found >= 0) found else origin.coerceIn(toc.indices)
        }
        suspend fun save() = withContext(Dispatchers.IO) {
            cache.saveBook(sc.id, book, toc, details)
            NovelProgressStore.clearDeletedBook(prefs, "web|${sc.id}|${book.url}")
        }
        if (readerOpen) openChapter(sc, book, toc, match, ::save) else {
            save()
            chapterIndex = if (origin >= 0) match else -1
        }
        bookSource = sc.id
        currentBook = book
        bookDetails = details
        chapters = toc
        savedBook = true
        shelfRevision++
        visibleChapter = -1
        readMatch = null
        error = null
        switchFrom = null
    }
    suspend fun prepareResult(id: String, book: NovelHit) {
        val saved = withContext(Dispatchers.IO) { cache.savedBook(id, book.url) }
        continuingFromShelf = false
        visibleChapter = -1
        localBook = false
        readMatch = null
        chapterIndex = NovelProgressStore.readAll(prefs)["$id|${book.url}"]?.chapter ?: run {
            val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrNull()
            if (last?.optString("source") == id && last.optString("url") == book.url) last.optInt("chapter", -1) else -1
        }
        bookSource = id
        currentBook = book
        val toc = saved?.chapters.orEmpty()
        bookDetails = saved?.details
        chapters = toc
        savedBook = saved != null
        error = null
    }
    fun openResult(id: String, book: NovelHit) = launchRead { prepareResult(id, book) }
    fun back() {
        vm.cancelRead()
        prefetchJob?.cancel()
        when {
            readerOpen || text.isNotEmpty() -> {
                NovelProgressStore.flush()
                if (visibleChapter in chapters.indices) chapterIndex = visibleChapter
                visibleChapter = -1
                readMatch = null
                if (!localBook) {
                    val sc = source
                    val bk = currentBook
                    val pid = sc?.pluginId
                    if (pid != null && sc.enabled && bk != null && chapterIndex in chapters.indices) {
                        com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.reportNovelProgressAsync(
                            pid, bk.url, chapterIndex, chapters.size, chapters[chapterIndex].url, force = true,
                        )
                    }
                }
                readerOpen = false
                text = ""
                if (continuingFromShelf) { continuingFromShelf = false; currentBook = null }
            }
            currentBook != null -> { currentBook = null; chapters = emptyList(); error = null }
            sourcePage -> sourcePage = false
            searching -> {
                searchResults.clear()
                val previous = authorHistory.removeLastOrNull()
                searching = previous?.searching == true
                query = previous?.query.orEmpty()
                searchSource = previous?.scope.orEmpty()
                if (previous != null) {
                    if (searching) submitSearch(record = false)
                    openResult(previous.source, previous.book)
                }
            }
            !shelf -> shelf = true
            else -> onBack()
        }
    }
    androidx.activity.compose.BackHandler(enabled=!embedded || !shelf || sourcePage || searching || currentBook!=null || readerOpen || text.isNotEmpty()) { back() }
    NovelPlayback.state?.takeUnless { it.queue.readerAudio }?.let { active ->
        NovelMediaPlayer(active) {
            if (active.queue.key == "${source?.id}|${currentBook?.url}") chapterIndex = active.index
            vm.cancelRead(); NovelPlayback.stop()
            if (continuingFromShelf) { continuingFromShelf = false; currentBook = null }
        }
        return
    }
    NovelScreenBody {
    val c=IdjThemeColors
    if (!sourcePage && (readerOpen || text.isNotEmpty())) {
        val book=currentBook
        val id=if(localBook)"local|$localBookId" else source?.id.orEmpty()+"|"+(book?.url?:"local")
        key(id) {
            NovelReaderScreen(id,if(localBook)localTitle else book?.name?:"本地小说",if(localBook)localAuthor else book?.author.orEmpty(),book?.cover.orEmpty(),if (localBook) "本地文件" else source?.name.orEmpty(),chapters,chapterIndex,text,busy,error,
                initialMatch = readMatch, cached = ::cachedChapters,
                addedAt=remember(id,shelfEntries){shelfEntries.firstOrNull{if(localBook) it.isLocal&&it.book.url==localBookId else !it.isLocal&&it.sourceId==source?.id&&it.book.url==book?.url}?.addedAt?:0},
                initialOffset=remember(id, chapterIndex) {
                    readMatch?.takeIf { it.chapter == chapterIndex }?.offset ?: NovelProgressStore.offset(prefs, id, chapterIndex.coerceAtLeast(0))
                },
                source=if(localBook) null else source,
                bookUrl=book?.url.orEmpty(),
                onBack = { atEnd ->
                    if (atEnd) shelfState.finished[id] = chapters.size else shelfState.finished.remove(id)
                    back()
                },onChapter={i->launchRead{read(i)}},
                onUseVisibleChapter = { index, content ->
                    chapterIndex = index
                    text = content
                    readMatch = null
                },
                onDownload={ showDownload=true }, onSwitch={ switchFrom = it },
                onPosition={i,offset->
                    visibleChapter = i
                    val chTitle = chapters.getOrNull(i)?.title.orEmpty()
                    if(localBook){
                        val last = JSONObject().put("source", "local").put("name", localTitle).put("url", localBookId).put("chapter", i)
                        NovelProgressStore.record(prefs, id, "local|$localTitle|$localAuthor", i, offset, chTitle, last, "local|$localTitle")
                    }
                    else if(book!=null&&source!=null){
                        val last = JSONObject().put("source", source.id).put("name", book.name).put("author", book.author).put("url", book.url).put("chapter", i)
                        source.pluginId?.takeIf { source.enabled }?.let { pid ->
                            chapters.getOrNull(i)?.url?.let { cid ->
                                com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.notePluginChapter(pid, book.url, i, cid)
                            }
                        }
                        NovelProgressStore.record(prefs, id, "web|$id", i, offset, chTitle, last)
                    }},
                onSearch = ::searchChapters,
                onLoadChapter={i->
                    if (localBook) {
                        val range=localRanges.getOrNull(i)?:error("章节不存在")
                        localText.substring(range.start,range.end)
                    } else {
                        loadText(source ?: error("书源不存在"), book ?: error("书籍不存在"), chapters, i)
                    }
                },
                onPrefetch={i->val sc=source;val b=book;val toc=chapters.toList();prefetchJob?.cancel()
                    if(!localBook&&sc!=null&&b!=null&&prefetch>0)vm.prefetchFrom(cache,sc,b,toc,i,prefetch)}
            )
        }
    }
    if (!sourcePage && currentBook != null && !readerOpen && text.isEmpty()) {
        val book = currentBook!!
        var attempt by remember(book.url, bookSource) { mutableIntStateOf(0) }
        var fetching by remember(book.url, bookSource) { mutableStateOf(bookDetails == null) }
        LaunchedEffect(book.url, bookSource, attempt) {
            val id = bookSource
            fetching = true
            error = null
            try {
                awaitSources()
                val sc = sources.firstOrNull { it.id == id } ?: error("书源已删除")
                if (!sc.enabled && chapters.isNotEmpty()) return@LaunchedEffect
                SourceMemo.requireEnabled(sc)
                val details = runInterruptible(Dispatchers.IO) { NovelSources.details(sc, book.url) }
                if (bookSource != id || currentBook?.url != book.url) return@LaunchedEffect
                bookDetails = details
                if (details.chapters.isNotEmpty()) {
                    chapters = details.chapters
                    withContext(Dispatchers.IO) { cache.refreshBook(id, book, details) }
                } else if (chapters.isEmpty()) error = "这本书没有可读目录，可切换书源后重试。"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "详情加载失败" }
            finally { fetching = false }
        }
        val position = chapterIndex.coerceAtMost(chapters.lastIndex)
        NovelBookDetail(
            book = book,
            info = bookDetails,
            source = source,
            chapters = chapters,
            loading = fetching || busy,
            error = error,
            onShelf = savedBook,
            current = position,
            onSearch = ::searchChapters,
            cached = ::cachedChapters,
            onAuthor = { author ->
                authorHistory.add(AuthorReturn(book, bookSource, searching, query, searchSource))
                currentBook = null
                searching = true
                searchSource = ""
                query = author
                submitSearch()
            },
            onBack = { back() },
            onSwitch = { switchFrom = position },
            onAdd = { work { persistShelf(book) } },
            onDownload = { showDownload = true },
            onRead = { index, match ->
                launchRead {
                    persistShelf(book)
                    readMatch = match
                    read(index)
                }
            },
            onRetry = { attempt++ },
            mediaType = source?.json?.optInt("bookSourceType") ?: 0,
        )
    }
    if (!sourcePage && currentBook == null && !readerOpen && text.isEmpty()) NovelLibraryLayout(
        modifier = Modifier
            .fillMaxSize()
            .homeBackground(c.bg)
            .then(if (!searching && (!shelf || !embedded || isRootTab)) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (shelf && !searching) {
            val pluginSyncNotes = sources.mapNotNull { sc ->
                val pid = sc.pluginId ?: return@mapNotNull null
                val note = com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.lastSyncNote[pid]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                "${sc.name}：$note"
            }
            fun openLocalEntry(entry: ShelfEntry) = work {
                val loaded = withContext(Dispatchers.IO) {
                    migrateLegacyLocal()
                    localLib.load(entry.book.url)
                } ?: error("本地书籍文件不存在")
                applyLoadedLocal(loaded)
            }
            NovelShelf(
                state = shelfState,
                entries = shelfEntries,
                loading = shelfLoading,
                loadFailed = shelfLoadFailed,
                onRetry = { shelfRevision++ },
                error = error,
                syncNote = pluginSyncNotes.joinToString(" · "),
                sourceName = { id -> sources.firstOrNull { it.id == id }?.name },
                cloud = cloudShelfRows,
                onAdopt = { pid, row ->
                    vm.launchTask {
                        val expected = shelfSessions[pid] ?: return@launchTask
                        val added = accounts.adoptCloudShelfItem(pid, row, expected)
                        if (accounts.session(pid) != expected) return@launchTask
                        if (added) {
                            error = null
                            cloudShelfRows = cloudShelfRows.filterNot { it.first == pid && it.second.id == row.id }
                            shelfRevision++
                        } else {
                            error = "加入失败：云端目录没有返回"
                        }
                    }
                },
                onContinue = { entry ->
                    if (entry.isLocal) {
                        openLocalEntry(entry)
                    } else {
                        launchRead {
                            prepareResult(entry.sourceId, entry.book)
                            if (chapters.isEmpty()) return@launchRead
                            awaitSources()
                            val sc = sources.firstOrNull { it.id == entry.sourceId } ?: return@launchRead
                            val savedRec = NovelProgressStore.readAll(prefs)["${entry.sourceId}|${entry.book.url}"]
                            val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrDefault(JSONObject())
                            val index = when {
                                savedRec != null -> savedRec.chapter
                                last.optString("source") == entry.sourceId && last.optString("url") == entry.book.url -> last.optInt("chapter")
                                else -> 0
                            }
                            read(index.coerceIn(chapters.indices), sc, entry.book)
                            continuingFromShelf = true
                        }
                    }
                },
                onBook = { entry -> if (entry.isLocal) openLocalEntry(entry) else openResult(entry.sourceId, entry.book) },
                onDelete = { targets ->
                    val gone = targets.mapTo(HashSet()) { it.key }
                    shelfEntries = shelfEntries.filterNot { it.key in gone }
                    vm.launchTask {
                        vm.stopBookTasks(gone)
                        NovelProgressStore.flushForBackup()
                        var failed = 0
                        // A cached book is one file per chapter.
                        withContext(NonCancellable + Dispatchers.IO) {
                            val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrDefault(JSONObject())
                            val lastSrc = last.optString("source")
                            val lastUrl = last.optString("url")
                            var clearLast = false
                            for (entry in targets) {
                                if (entry.isLocal) {
                                    if (!localLib.remove(entry.book.url)) {
                                        failed++
                                        continue
                                    }
                                    val sameTitleLeft = localLib.list().any { it.title == entry.book.name }
                                    if (!sameTitleLeft) {
                                        if (prefs.getString("localName", null) == entry.book.name) {
                                            prefs.edit().remove("localName").remove("localAuthor").apply()
                                        }
                                    }
                                    NovelProgressStore.markDeleted(prefs, "local|${entry.book.name}", "local|${entry.book.name}|${entry.book.author}",
                                        entry.addedAt, "local|${entry.book.url}", sameTitleLeft)
                                    if (lastSrc == "local" && (lastUrl == entry.book.url || lastUrl == "local")) clearLast = true
                                } else {
                                    if (!cache.removeBook(entry.sourceId, entry.book.url)) {
                                        failed++
                                        continue
                                    }
                                    NovelProgressStore.markDeleted(prefs, "${entry.sourceId}|${entry.book.url}", "web|${entry.sourceId}|${entry.book.url}", entry.addedAt)
                                    com.iduanju.jiebudiao.core.plugin.PluginNovelSource.pluginIdOf(entry.sourceId)?.let { pid ->
                                        com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.syncNovelShelfItemAsync(pid, entry.book.url, false)
                                    }
                                    if (lastSrc == entry.sourceId && lastUrl == entry.book.url) clearLast = true
                                }
                            }
                            if (clearLast) prefs.edit().remove("last").apply()
                        }
                        if (failed > 0) error = "有 $failed 本书删除失败，已保留阅读进度"
                        ShelfMemo.invalidate()
                        shelfRevision++
                    }
                },
                onImport = { importResult = null; error = null; importing = true },
                onSearch = { searching = true },
                onRank = { shelf = false; searching = false },
                onSources = { sourcePage = true },
            )
        } else if (searching) {
            NovelSearchPage(query, { query = it; searchResults.clear(); searchList.requestScrollToItem(0) },
                searchResults, searchHistory, searchList, searchable, searchSource, shelfEntries,
                if (searchSource.isEmpty() || searchSource == discovery.source?.id) discovery.hits else emptyList(),
                onScope = { id ->
                    searchSource = id
                    if (searchResults.total > 0) submitSearch(record = false)
                },
                onSubmit = { query = it; submitSearch() }, onBack = { back() },
                onSources = { sourcePage = true }, onOpen = ::openResult)
        } else {
            NovelDiscovery(discovery, enabled, sourcesReady, { selected = it }, { shelf = true },
                { searching = true }, { sourcePage = true }, ::openResult)
        }
    }
    if(sourcePage)NovelSourcesPage(
        sources.toList(),
        onBack = { sourcePage = false },
        onAdd = { importResult = null; error = null; importing = true },
        revision = sourceRevision,
        onToggle = { item, on -> toggleSources(setOf(item.id), on) },
        onToggleBatch = ::toggleSources,
        onDelete = { deleteSources(setOf(it.id)) },
        onDeleteBatch = ::deleteSources,
        loading = !sourcesReady,
        onLogin = { loginSource = it },
        onDebug = { debugSource = it },
        onEdit = { editSource = it },
        onCheckAll = { showBatchCheck = true },
        onReplaceRules = { showReplaceRules = true },
    )
    loginSource?.let { sc -> NovelSourceLoginSheet(sc) { loginSource = null; sourceRevision++ } }
    debugSource?.let { sc -> NovelSourceDebugSheet(sc) { debugSource = null } }
    editSource?.let { sc ->
        NovelSourceEditorSheet(sc, onSave = { updated ->
            require(updated.id.isNotBlank() && updated.name.isNotBlank() && !updated.isPlugin) { "请检查书源名称和地址" }
            require(sc.id == updated.id || sources.none { it.id == updated.id }) { "此地址已存在" }
            if (selected == sc.id) selected = updated.id
            val i = sources.indexOfFirst { it.id == sc.id }
            if (i >= 0) sources[i] = updated else sources.add(updated)
            saveSources()
        }) { editSource = null }
    }
    if (showBatchCheck) NovelSourceCheckSheet(
        sources = sources.filter { it.enabled },
        onDisableInvalid = { toggleSources(it, false) },
        onDeleteInvalid = ::deleteSources,
        onDismiss = { showBatchCheck = false; sourceRevision++ },
    )
    if (showReplaceRules) NovelReplaceRulesSheet { showReplaceRules = false }

    if (showDownload && currentBook != null && source != null) {
        val book = currentBook!!
        NovelDownloadPage(book, source, chapters, visibleChapter.takeIf { it in chapters.indices } ?: chapterIndex, prefetch, vm, ::cachedChapters,
            onPrefetch = { prefetch = it; prefs.edit().putInt("prefetch", it).apply() },
            onDownload = { range -> vm.download(cache, source, book, chapters, range) { persistShelf(book) } },
            onBack = { showDownload = false })
    }
    switchFrom?.let { origin ->
        val book = currentBook ?: return@let
        NovelEditionDialog(book, bookSource, searchable, searchResults.groups, busy, { switchFrom = null }) { sc, edition ->
            switchEdition(origin, sc, edition)
        }
    }
    if(importing)NovelImportPage(
        importText,busy,importResult,error,sourcePage,
        onFile={ sourceFile = it; filePicker.launch(arrayOf("*/*")) },
        onReset={ importResult = null; error = null },
        onViewSources={ importing = false; sourcePage = true },
        onDismiss={ importing=false; error=null },
    ){work{
        val raw=importText.value.trim()
        val data=if(raw.startsWith("https://")||raw.startsWith("http://"))withContext(Dispatchers.IO){NovelSources.fetch(raw,NovelSource(JSONObject().put("bookSourceUrl",raw)))}else raw
        addSources(data)
    }}
    }
}
