package com.iduanju.jiebudiao.novel

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.draw.clip
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.data.SearchHistoryStore
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.home.LocalHomeTopInset
import com.iduanju.jiebudiao.ui.home.ReportScrolled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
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
            .novelPlugins(com.iduanju.jiebudiao.IdjApp.instance.cms.adultUnlocked)
            .map { NovelSource(com.iduanju.jiebudiao.core.plugin.PluginNovelBridge.sourceJson(it.id, it.name)) }
    }.getOrDefault(emptyList())
    return base + injected
}

/** Imported sources and reading progress are private to this installation. */
@Composable
fun NovelScreen(
    onBack: () -> Unit,
    embedded: Boolean = false,
    onFullScreenChange: (Boolean) -> Unit = {},
    isRootTab: Boolean = false,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("novel", 0) }
    val searchHistory = remember(context) { SearchHistoryStore(context, "novel") }
    // Small collections are parsed in place; a big one (megabytes of JSON) off the main thread, see [awaitSources].
    val rawSources = remember { prefs.getString("sources", "[]")!! }
    val knownSources = remember { SourceMemo.peek(rawSources) ?: if (rawSources.length < 64_000) SourceMemo.parse(rawSources) else null }
    val sources = remember { mutableStateListOf<NovelSource>().apply { knownSources?.let { addAll(withPluginNovelSources(it)) } } }
    var sourcesReady by remember { mutableStateOf(knownSources != null) }
    val savedRank = remember { prefs.getString("rankSource", null) }
    fun pickSource() = savedRank?.takeIf { id -> sources.any { it.id == id } } ?: sources.firstOrNull()?.id ?: ""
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
            sources.addAll(withPluginNovelSources(parsed))
            if (sources.none { it.id == selected }) selected = pickSource()
            sourcesReady = true
            shelfRevision++
        }
    }
    LaunchedEffect(Unit) {
        if (!sourcesReady) {
            val parsed = withContext(Dispatchers.Default) { SourceMemo.parse(rawSources) }
            sources.addAll(withPluginNovelSources(parsed)); selected = pickSource(); sourcesReady = true
        }
    }
    LaunchedEffect(pluginNovelSig, adultUnlocked, sourcesReady) {
        if (!sourcesReady) return@LaunchedEffect
        val nonPlugin = sources.filterNot { it.isPlugin }
        val updated = withPluginNovelSources(nonPlugin)
        if (updated.map { "${it.id}:${it.name}" } != sources.map { "${it.id}:${it.name}" }) {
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
    val rankList = rememberLazyListState()
    val shelfList = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    val importText = remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="import") }
    var hits by remember { mutableStateOf<List<NovelHit>>(emptyList()) }
    var categories by remember { mutableStateOf<List<NovelCategory>>(emptyList()) }
    var category by remember { mutableStateOf<NovelCategory?>(null) }
    var page by remember { mutableIntStateOf(1) }
    var more by remember { mutableStateOf(false) }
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
    var busy by vm::busy
    var error by vm::error
    var downloadError by vm::downloadError
    var downloadBusy by vm::downloadBusy
    var downloadDone by vm::downloadDone
    var downloadTotal by vm::downloadTotal
    var downloadJob by vm::downloadJob
    var cachedCount by vm::cachedCount
    var prefetch by remember { mutableIntStateOf(prefs.getInt("prefetch",3)) }
    var showDownload by remember { mutableStateOf(false) }
    var showSwitch by remember { mutableStateOf(false) }
    var alternatives by vm::alternatives
    var switchBusy by vm::switchBusy
    var switchJob by vm::switchJob
    var readGeneration by vm::readGeneration
    var readJob by vm::readJob
    var readerOpen by remember { mutableStateOf(false) }
    var rankGeneration by vm::rankGeneration
    var rankJob by vm::rankJob
    var prefetchJob by remember { mutableStateOf<Job?>(null) }
    var selectedGroup by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="search") }
    var shelf by remember { mutableStateOf(!(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="rank")) }
    var sourcePage by remember { mutableStateOf(com.iduanju.jiebudiao.BuildConfig.DEBUG && com.iduanju.jiebudiao.ui.UiEvidence.page=="sources") }
    var rootSourcePicker by remember { mutableStateOf(false) }
    var loginSource by remember { mutableStateOf<NovelSource?>(null) }
    var debugSource by remember { mutableStateOf<NovelSource?>(null) }
    var editSource by remember { mutableStateOf<NovelSource?>(null) }
    var showBatchCheck by remember { mutableStateOf(false) }
    var showReplaceRules by remember { mutableStateOf(false) }
    var importResult by remember { mutableStateOf<String?>(null) }
    var requestFilePicker by remember { mutableStateOf(false) }
    val cacheRoot = remember { File(context.filesDir,"novel-cache-v2") }
    val cache = remember { NovelCache(cacheRoot) }
    val localLib = remember { LocalNovelLibrary(File(context.filesDir, "local-novels")) }
    var font by remember { mutableFloatStateOf(prefs.getFloat("font", 20f)) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val readerState = rememberLazyListState()
    val sourceState = remember { derivedStateOf { val id = if (currentBook == null) selected else bookSource; sources.firstOrNull { it.id == id } } }
    val source = sourceState.value
    val enabledCount by remember { derivedStateOf { sources.count { it.enabled } } }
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
                progMap[idKey] = legacyRec
                NovelProgressStore.writeAll(prefs, progMap)
                if (legacyRec.offset > 0) {
                    prefs.edit().putInt("reader.offset.$idKey.${legacyRec.chapter}", legacyRec.offset).apply()
                }
            }
        }
    }
    fun localSavedPos(progMap: Map<String, NovelProgressStore.Record>, key: String): LocalNovelLibrary.SavedPos? =
        progMap[key]?.let { LocalNovelLibrary.SavedPos(it.chapter, it.offset, it.updatedAt) }
    fun loadShelf(): List<ShelfEntry> {
        migrateLegacyLocal()
        val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrDefault(JSONObject())
        val lastSrc = last.optString("source")
        val lastUrl = last.optString("url")
        val lastName = last.optString("name")
        val lastCh = last.optInt("chapter", -1)
        val progMap = NovelProgressStore.readAll(prefs)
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
                groupName = saved.groupName, pinned = saved.pinned, sortOrder = saved.sortOrder,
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
    // Disk and JSON: the first frame only for a small shelf, every later refresh on IO while the old shelf stays up.
    val shelfHeavy = remember { ShelfMemo.heavy(cacheRoot) }
    var shelfEntries by remember { mutableStateOf(if (shelfHeavy) emptyList() else loadShelf()) }
    // 云端书架里、本机还没加入的插件书（`PluginAccountManager.cloudShelf`），点一下补目录并入架。
    var cloudShelfRows by remember { mutableStateOf<List<Pair<String, com.iduanju.jiebudiao.core.plugin.PluginNovelShelfItem>>>(emptyList()) }
    LaunchedEffect(shelfRevision, shelf, sourcesReady) {
        if (!shelf || !sourcesReady) return@LaunchedEffect
        val accounts = com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts
        val pids = sources.mapNotNull { it.pluginId }
        for (pid in pids) {
            if (accounts.isLoggedIn(pid)) {
                runCatching { accounts.syncNovelShelf(pid) }
            }
        }
        cloudShelfRows = withContext(Dispatchers.IO) {
            pids.flatMap { pid ->
                runCatching { accounts.cloudShelf(pid).map { pid to it } }
                    .getOrDefault(emptyList())
            }
        }
    }
    var shelfLoading by remember { mutableStateOf(shelfHeavy) }
    val shelfVisible = shelf && !searching && !sourcePage && currentBook == null && text.isEmpty()
    LaunchedEffect(shelfVisible, shelfRevision) {
        shelfEntries = withContext(Dispatchers.IO) { loadShelf() }
        shelfLoading = false
    }
    fun submitSearch() {
        val term = query.trim()
        if (term.isEmpty()) return
        query = term
        searchHistory.add(term)
        keyboard?.hide()
        focus.clearFocus()
        searchList.requestScrollToItem(0)
        vm.submitSearch(sources.toList(), query)
    }
    // The root tab keeps the same chrome for both shelf and discovery. Embedded copies
    // (e.g. the HomeScreen source page) retain their previous immersive behavior.
    // Embedded in HomeScreen, the visible list reports pinned and registers
    // the dock circle's tap-to-top; as a root tab the composition locals are
    // no-ops. Only the active list registers, so callbacks never fight.
    ReportScrolled(if (shelf && !searching) shelfList else if (searching) searchList else rankList)
    val fullScreen = searching || (!shelf && !isRootTab) || sourcePage || currentBook != null || readerOpen || text.isNotEmpty()
    LaunchedEffect(fullScreen) { if (embedded) onFullScreenChange(fullScreen) }
    DisposableEffect(Unit) { onDispose { if (embedded) onFullScreenChange(false) } }
    fun work(block: suspend () -> Unit) = vm.work(block)
    fun launchRead(block: suspend () -> Unit) = vm.launchRead(block)
    fun rankWork(block: suspend (Int) -> Unit) = vm.rankWork(block)
    DisposableEffect(Unit) {
        onDispose {
            rankGeneration++
            readGeneration++
            readJob?.cancel()
            rankJob?.cancel()
            switchJob?.cancel()
            prefetchJob?.cancel()
            searchResults.clear()
        }
    }
    fun saveSources(): Job? = if (sourcesReady) SourceMemo.save(prefs, sources.filterNot { it.isPlugin }) else null
    suspend fun addSources(raw: String) {
        awaitSources()
        val report = withContext(Dispatchers.Default) { NovelSources.importReport(raw) }
        val parsed = report.sources
        require(parsed.isNotEmpty()) { if(report.unsupported>0)report.message else "没有可用的 Legado 文本/媒体/RSS 源" }
        val replaced = parsed.mapTo(HashSet()) { it.id }
        sources.removeAll { it.id in replaced }; sources.addAll(parsed)
        saveSources()?.join(); selected = parsed.first().id; importResult = report.message
    }
    fun applyLoadedLocal(loaded: LocalNovelLibrary.Loaded, message: String? = null) {
        val entry = loaded.entry
        val progMap = NovelProgressStore.readAll(prefs)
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
    suspend fun read(index: Int, selectedSource: NovelSource? = source, bookToSave: NovelHit? = currentBook) {
        if (localBook) {
            val range = localRanges.getOrNull(index) ?: return
            chapterIndex = index
            text = localText.substring(range.start, range.end).ifBlank { "${chapters.getOrNull(index)?.title.orEmpty()}\n（本章暂无内容）" }
            readerOpen = true
            readerState.requestScrollToItem(0)
            return
        }
        awaitSources()
        val s = selectedSource ?: sourceState.value ?: return
        val chapter = chapters.getOrNull(index) ?: return
        val book = bookToSave ?: return
        val token = readGeneration
        prefetchJob?.cancel()
        if(s.isMedia){
            val toc=chapters.toList()
            val resolve={i:Int->LegadoMedia.resolve(s,toc[i].copy(index=i),book.url,toc.getOrNull(i+1)?.url)}
            val resolved=kotlinx.coroutines.runInterruptible(Dispatchers.IO){resolve(index)}
            // NovelPlayback drives ExoPlayer, which only accepts calls on the main thread.
            withContext(Dispatchers.Main.immediate){if(token==readGeneration){
                NovelPlayback.start(context,NovelPlayback.Queue("${s.id}|${book.url}",book.name,s.json.optInt("bookSourceType"),toc.map{it.title},book.cover,resolve),index,resolved)
                chapterIndex=index;localBook=false
            }}
            return
        }
        val job=currentCoroutineContext()
        val toc=chapters.toList()
        val body=withContext(Dispatchers.IO){
            cache.load(s.id,book.url,chapter.url,checkActive={job.ensureActive();if(token!=readGeneration)throw CancellationException("Reading session changed")}) {
                NovelSources.content(s,chapter,toc.getOrNull(index+1)?.url,book.url)
            }
        }
        if (token != readGeneration) return
        text = body.ifBlank { "${chapter.title}\n（本章暂无内容）" }; chapterIndex = index; localBook = false; readerOpen = true
        bookToSave?.let { book ->
            prefs.edit().putString("last", JSONObject().put("source", s.id).put("name", book.name).put("author", book.author).put("url", book.url).put("chapter", index).toString()).apply()
            val savedOffset = prefs.getInt("reader.offset.${s.id}|${book.url}.$index", 0)
            s.pluginId?.let { pid ->
                com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.notePluginChapter(pid, book.url, index, chapter.url)
            }
            NovelProgressStore.record(prefs, "${s.id}|${book.url}", "web|${s.id}|${book.url}", index, savedOffset, chapter.title)
        }
        // Chapter replacement and scroll reset must share the NEXT layout pass.
        // scrollToItem forces an immediate remeasure of a changing reader tree.
        readerState.requestScrollToItem(0)
        cachedCount = withContext(Dispatchers.IO) { cache.count(s.id,book.url,toc) }
        vm.prefetchFrom(cache, s, book.url, toc, index, prefetch)
    }
    fun search(reset: Boolean, cat: NovelCategory? = null) {
        if(searching){keyboard?.hide();focus.clearFocus()}
        rankWork { token ->
        val s = source ?: error("请先导入并选择书源")
        val nextPage = if (reset) 1 else page
        val chosen = if (reset) cat else category
        if (reset) { rankList.requestScrollToItem(0); hits = emptyList(); more = false; category = chosen }
        val result = withContext(Dispatchers.IO) { NovelSources.search(s, query, nextPage, chosen) }
        if (selected != s.id || token != rankGeneration) return@rankWork
        val existing = if (reset) emptyList() else hits
        val seen = existing.mapTo(HashSet()) { it.url }
        val fresh = result.filter { seen.add(it.url) }
        hits = existing + fresh; page = nextPage + 1; more = fresh.isNotEmpty(); category = chosen
    }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) work {
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { stream ->
                val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while (true) { val n = stream.read(buffer); if (n < 0) break; require(out.size() + n <= 20 * 1024 * 1024) { "文件超过 20 MB" }; out.write(buffer, 0, n) }
                out.toByteArray()
            } ?: error("无法读取文件") }
            val name = withContext(Dispatchers.IO) { context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else "本地小说.txt" } ?: "本地小说.txt" }
            val probe = bytes.toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            if (probe.startsWith('[') || probe.startsWith('{') || name.endsWith(".js", true) || LegadoJsSource.looksLikeJsSource(probe)) addSources(NovelImport.decode(bytes)) else openLocal(bytes, name)
        }
    }
    LaunchedEffect(importing, requestFilePicker) {
        if (!importing && requestFilePicker) {
            kotlinx.coroutines.delay(350)
            requestFilePicker = false
            filePicker.launch(arrayOf("*/*"))
        }
    }
    fun filterAction(control:NovelCategory,value:String?) {
        rankWork { token ->
            val sc=source?:return@rankWork
            val previous=category
            hits=emptyList();more=false;page=1
            val refreshed=withContext(Dispatchers.IO){NovelSources.categoryAction(sc,control,value);NovelSources.categories(sc)}
            if(selected!=sc.id || token!=rankGeneration)return@rankWork
            categories=refreshed
            val chosen=NovelSources.refreshedCategory(previous,refreshed,selectedGroup)
            category=chosen
            if(chosen!=null){
                selectedGroup=chosen.group
                val result=withContext(Dispatchers.IO){NovelSources.search(sc,"",1,chosen)}
                if(selected!=sc.id || token!=rankGeneration)return@rankWork
                hits=result.distinctBy{it.url};page=2;more=result.isNotEmpty()
            }
        }
    }
    LaunchedEffect(selected,shelf,sourcesReady) {
        if(!sourcesReady)return@LaunchedEffect
        rankJob?.cancel();val token=++rankGeneration
        prefs.edit().putString("rankSource", selected).apply()
        hits=emptyList();categories=emptyList();category=null;more=false;page=1;error=null;busy=false
        val sc=sources.firstOrNull { it.id == selected }
        // Match iOS: entering discovery and changing source opens its first real URL category.
        // Previously Android stopped after loading category buttons and left a blank results panel.
        if(sc!=null&&!shelf){
            busy=true
            try{
                val loaded=withContext(Dispatchers.IO){NovelSources.categories(sc)}
                if(token!=rankGeneration||selected!=sc.id)return@LaunchedEffect
                categories=loaded
                val first=loaded.firstOrNull{!it.isControl&&it.url.isNotBlank()}
                selectedGroup=first?.group?:loaded.firstOrNull()?.group.orEmpty();category=first
                if(first!=null){
                    val result=withContext(Dispatchers.IO){NovelSources.search(sc,"",1,first)}
                    if(token!=rankGeneration||selected!=sc.id)return@LaunchedEffect
                    hits=result.distinctBy{it.url};page=2;more=result.isNotEmpty()
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){if(token==rankGeneration)error=e.message}
            finally{if(token==rankGeneration)busy=false}
        }
    }
    fun download(count: Int?) {
        val book = currentBook ?: return; val s = sourceState.value ?: return; val toc = chapters.toList();val metadata=bookDetails
        if(downloadBusy)return
        val start=if(count==null)0 else chapterIndex.coerceAtLeast(0)
        val end=if(count==null)toc.size else minOf(toc.size,start+count)
        downloadBusy=true;downloadDone=0;downloadTotal=end-start;downloadError=null
        if (error?.contains("频繁") == true || error?.contains("最多") == true) error = null
        downloadJob=vm.launchTask {
            try {
                withContext(Dispatchers.IO) { cache.saveBook(s.id,book,toc,metadata) }
                val batchSize = if (s.supportsContentBatch) s.maxBatchSize.coerceAtLeast(2) else 1
                var i = start
                while (i < end) {
                    if (batchSize > 1) {
                        val chunkEnd = minOf(end, i + batchSize)
                        val chunk = toc.subList(i, chunkEnd)
                        val batchMap = runCatching { withContext(Dispatchers.IO) { NovelSources.contentBatch(s, chunk, book.url, book.name) } }.getOrDefault(emptyMap())
                        for (j in i until chunkEnd) {
                            withContext(Dispatchers.IO) {
                                val active = currentCoroutineContext()
                                cache.load(s.id, book.url, toc[j].url, checkActive = { active.ensureActive() }) {
                                    batchMap[toc[j].url] ?: NovelSources.content(s, toc[j], toc.getOrNull(j + 1)?.url, book.url, book.name)
                                }
                            }
                            downloadDone++
                        }
                        if (currentBook?.url == book.url && bookSource == s.id) cachedCount = withContext(Dispatchers.IO) { cache.count(s.id, book.url, toc) }
                        i = chunkEnd
                    } else {
                        withContext(Dispatchers.IO) {
                            val active = currentCoroutineContext()
                            try {
                                cache.load(s.id, book.url, toc[i].url, checkActive = { active.ensureActive() }) { NovelSources.content(s, toc[i], toc.getOrNull(i + 1)?.url, book.url, book.name) }
                            } catch (rateErr: Exception) {
                                val msg = rateErr.message.orEmpty()
                                if (msg.contains("频繁") || msg.contains("最多") || msg.contains("E_RATE_LIMIT")) {
                                    kotlinx.coroutines.delay(1800)
                                    cache.load(s.id, book.url, toc[i].url, checkActive = { active.ensureActive() }) { NovelSources.content(s, toc[i], toc.getOrNull(i + 1)?.url, book.url, book.name) }
                                } else throw rateErr
                            }
                        }
                        downloadDone++
                        if (currentBook?.url == book.url && bookSource == s.id) cachedCount = withContext(Dispatchers.IO) { cache.count(s.id, book.url, toc) }
                        i++
                    }
                }
            } catch(e:CancellationException){downloadError="下载已暂停，可继续";throw e} catch(e:Exception){downloadError="下载中断：${e.message}，已完成章节保留"}
            finally { downloadBusy=false }
        }
    }
    // Saves the book to the shelf (cache + tombstone + plugin sync) and refreshes the shelf.
    suspend fun persistShelf(book: NovelHit) {
        withContext(Dispatchers.IO) { cache.saveBook(bookSource, book, chapters, bookDetails); NovelProgressStore.clearDeletedBook(prefs, "web|$bookSource|${book.url}") }
        com.iduanju.jiebudiao.core.plugin.PluginNovelSource.pluginIdOf(bookSource)?.let { pid ->
            com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.syncNovelShelfItemAsync(pid, book.url, true)
        }
        shelfRevision++
    }
    fun addToShelf(book: NovelHit, openDownload: Boolean) {
        vm.launchTask { persistShelf(book); if (openDownload) showDownload = true }
    }
    fun findSources() {
        val target=currentBook ?: return
        val selectedSource = bookSource
        val known = searchResults.groups.firstOrNull { g -> g.editions.any { it.source.id == selectedSource && it.book.url == target.url } }?.editions.orEmpty().filter { it.source.id != selectedSource }
        val candidates = sources.filter { it.enabled && it.id != selectedSource && (it.isPlugin || it.isJsSource || it.json.optString("searchUrl").isNotBlank()) }.toList()
        showSwitch=true
        if(switchBusy)return
        switchBusy=true;alternatives=known.map { it.source to it.book }
        switchJob=vm.launchTask(Dispatchers.Default) {
            try {
                val accLock = Any()
                val acc = LinkedHashMap<String, Pair<NovelSource, NovelHit>>()
                known.forEach { acc[it.source.id + "|" + it.book.url] = it.source to it.book }
                val queue = kotlinx.coroutines.channels.Channel<NovelSource>(kotlinx.coroutines.channels.Channel.UNLIMITED)
                candidates.forEach { queue.trySend(it) }
                queue.close()
                val dirty = java.util.concurrent.atomic.AtomicBoolean(false)
                val flusher = launch {
                    while (isActive) {
                        kotlinx.coroutines.delay(250L)
                        if (dirty.getAndSet(false)) {
                            val snap = synchronized(accLock) { acc.values.toList() }
                            withContext(Dispatchers.Main.immediate) { alternatives = snap }
                        }
                    }
                }
                try {
                    val workers = List(minOf(4, candidates.size.coerceAtLeast(1))) {
                        launch(Dispatchers.IO) {
                            for (s in queue) {
                                ensureActive()
                                val found = try {
                                    withTimeoutOrNull(10_000L) {
                                        runInterruptible(Dispatchers.IO) { NovelSources.search(s, target.name, batchMode = true) }
                                    }.orEmpty()
                                } catch (e: CancellationException) { throw e } catch (_: Throwable) { emptyList() }
                                val matches = found.filter { it.name == target.name && (it.author == target.author || it.author.isBlank() || target.author.isBlank()) }
                                if (matches.isNotEmpty()) {
                                    synchronized(accLock) {
                                        matches.forEach { acc.putIfAbsent(s.id + "|" + it.url, s to it) }
                                        dirty.set(true)
                                    }
                                }
                            }
                        }
                    }
                    workers.forEach { it.join() }
                } finally {
                    flusher.cancel()
                    val finalSnap = synchronized(accLock) { acc.values.toList() }
                    withContext(NonCancellable + Dispatchers.Main.immediate) { alternatives = finalSnap }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Main.immediate) { switchBusy = false }
            }
        }
    }
    fun openResult(id: String, book: NovelHit) {
        continuingFromShelf = false
        bookSource = id
        currentBook = book
        val saved = ShelfMemo.books(cache, cacheRoot).firstOrNull { it.source == id && it.book.url == book.url }
        val toc = saved?.chapters.orEmpty()
        bookDetails = saved?.details
        chapters = toc
        cachedCount = 0
        if (toc.isNotEmpty()) vm.launchTask {
            val n = withContext(Dispatchers.IO) { cache.count(id, book.url, toc) }
            if (bookSource == id && currentBook?.url == book.url) cachedCount = n
        }
        error = null
    }
    fun back() {
        readGeneration++
        readJob?.cancel()
        prefetchJob?.cancel()
        when {
            readerOpen || text.isNotEmpty() -> {
                if (!localBook) {
                    val sc = source
                    val bk = currentBook
                    val pid = sc?.pluginId
                    if (pid != null && bk != null && chapterIndex in chapters.indices) {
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
            searching -> { searching = false; searchResults.clear(); query = "" }
            !shelf -> shelf = true
            else -> onBack()
        }
    }
    androidx.activity.compose.BackHandler(enabled=!embedded || !shelf || sourcePage || searching || currentBook!=null || readerOpen || text.isNotEmpty()) { back() }
    NovelPlayback.state?.let { active ->
        NovelMediaPlayer(active) {
            if (active.queue.key == "${source?.id}|${currentBook?.url}") chapterIndex = active.index
            readGeneration++; NovelPlayback.stop()
            if (continuingFromShelf) { continuingFromShelf = false; currentBook = null }
        }
        return
    }
    NovelScreenBody {
    val c=IdjThemeColors
    if (!sourcePage && (readerOpen || text.isNotEmpty())) {
        val book=currentBook
        val id=if(localBook)"local|$localBookId" else source?.id.orEmpty()+"|"+(book?.url?:"local")
        NovelReaderScreen(id,if(localBook)localTitle else book?.name?:"本地小说",if(localBook)localAuthor else book?.author.orEmpty(),book?.cover.orEmpty(),if (localBook) "本地文件" else source?.name.orEmpty(),chapters,chapterIndex,text,busy,error,cachedCount,
            addedAt=remember(id,shelfEntries){shelfEntries.firstOrNull{if(localBook) it.isLocal&&it.book.url==localBookId else !it.isLocal&&it.sourceId==source?.id&&it.book.url==book?.url}?.addedAt?:0},
            initialOffset=prefs.getInt("reader.offset.$id.${chapterIndex.coerceAtLeast(0)}", 0).let { off ->
                if (off > 0) off else {
                    val progMap = NovelProgressStore.readAll(prefs)
                    val rec = if (localBook) progMap["local|$localBookId"] ?: progMap["local|$localTitle"] else progMap["${source?.id.orEmpty()}|${book?.url.orEmpty()}"]
                    if (rec != null && rec.chapter == chapterIndex.coerceAtLeast(0)) rec.offset else 0
                }
            },
            source=if(localBook) null else source,
            bookUrl=book?.url.orEmpty(),
            onBack={back()},onChapter={i->launchRead{read(i)}},
            onDownload={i->work{if(i!=chapterIndex)read(i);showDownload=true}},onSwitch={i->work{if(i!=chapterIndex)read(i);findSources()}},
            onPosition={i,offset->prefs.edit().putInt("reader.offset.$id.$i",offset).apply()
                val chTitle = chapters.getOrNull(i)?.title.orEmpty()
                if(localBook){
                    prefs.edit().putString("last",JSONObject().put("source","local").put("name",localTitle).put("url",localBookId).put("chapter",i).toString()).apply()
                    NovelProgressStore.record(prefs, "local|$localBookId", "local|$localTitle|$localAuthor", i, offset, chTitle)
                    NovelProgressStore.record(prefs, "local|$localTitle", "local|$localTitle|$localAuthor", i, offset, chTitle)
                }
                else if(book!=null&&source!=null){
                    prefs.edit().putString("last",JSONObject().put("source",source.id).put("name",book.name).put("author",book.author).put("url",book.url).put("chapter",i).toString()).apply()
                    source.pluginId?.let { pid ->
                        chapters.getOrNull(i)?.url?.let { cid ->
                            com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.notePluginChapter(pid, book.url, i, cid)
                        }
                    }
                    NovelProgressStore.record(prefs, "${source.id}|${book.url}", "web|${source.id}|${book.url}", i, offset, chTitle)
                }},
            onSearch={q->if(localBook){val query=q.trim();val ranges=localRanges;val whole=localText;if(query.isEmpty())emptyList() else withContext(Dispatchers.Default){ranges.mapIndexedNotNull{index,range->val content=whole.substring(range.start,range.end);val at=content.indexOf(query,ignoreCase=true);if(at<0)null else NovelCache.SearchHit(index,at,content.substring((at-16).coerceAtLeast(0)).take(60).replace('\n',' '))}}}else{val sc=source?:error("书源不存在");val b=book?:error("书籍不存在");val toc=chapters.toList();withContext(Dispatchers.IO){cache.search(sc.id,b.url,toc,q)}}},
            onLoadChapter={i->
                if (localBook) {
                    val range=localRanges.getOrNull(i)?:error("章节不存在")
                    localText.substring(range.start,range.end)
                } else {
                    val sc=source?:error("书源不存在");val b=book?:error("书籍不存在");val toc=chapters.toList();val ch=toc.getOrNull(i)?:error("章节不存在");val active=currentCoroutineContext()
                    withContext(Dispatchers.IO){cache.load(sc.id,b.url,ch.url,{active.ensureActive()}){NovelSources.content(sc,ch,toc.getOrNull(i+1)?.url,b.url)}}
                }
            },
            onPrefetch={i->val sc=source;val b=book;val toc=chapters.toList();prefetchJob?.cancel()
                if(!localBook&&sc!=null&&b!=null&&prefetch>0)vm.prefetchFrom(cache,sc,b.url,toc,i,prefetch)}
        )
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
                val details = withContext(Dispatchers.IO) { NovelSources.details(sc, book.url) }
                bookDetails = details
                if (details.chapters.isNotEmpty()) {
                    chapters = details.chapters
                    withContext(Dispatchers.IO) {
                        if (ShelfMemo.books(cache, cacheRoot).any { it.source == id && it.book.url == book.url }) cache.saveBook(id, book, details.chapters, details)
                    }
                } else if (chapters.isEmpty()) error = "这本书没有可读目录，可切换书源后重试。"
                cachedCount = withContext(Dispatchers.IO) { cache.count(id, book.url, chapters) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "详情加载失败" }
            finally { fetching = false }
        }
        val knownSourceCount = remember(searchResults.groups, alternatives, book.url, bookSource) {
            val fromSearch = searchResults.groups.firstOrNull { g ->
                g.editions.any { it.source.id == bookSource && it.book.url == book.url }
            }?.editions?.size ?: 1
            maxOf(fromSearch, alternatives.size + 1, 1)
        }
        NovelBookDetail(
            book = book,
            info = bookDetails,
            sourceName = source?.name.orEmpty(),
            chapters = chapters,
            loading = fetching || busy,
            error = error,
            onShelf = remember(shelfEntries, book.url, bookSource) { shelfEntries.any { !it.isLocal && it.sourceId == bookSource && it.book.url == book.url } },
            downloading = downloadBusy,
            downloadProgress = if (downloadTotal == 0) 0f else downloadDone.toFloat() / downloadTotal,
            cachedCount = cachedCount,
            sourceCount = knownSourceCount,
            onBack = { back() },
            onSwitch = { findSources() },
            onAdd = { addToShelf(book, openDownload = false) },
            onDownload = {
                if (source?.isMedia == true) error = "媒体离线下载尚未实现，请使用原生播放"
                else addToShelf(book, openDownload = true)
            },
            onRead = { requestedChapter ->
                launchRead {
                    persistShelf(book)
                    val savedRec = NovelProgressStore.readAll(prefs)["$bookSource|${book.url}"]
                    val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrDefault(JSONObject())
                    val index = when {
                        savedRec != null -> savedRec.chapter.coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
                        last.optString("source") == bookSource && last.optString("url") == book.url -> last.optInt("chapter", 0).coerceIn(0, chapters.lastIndex.coerceAtLeast(0))
                        else -> 0
                    }
                    read(requestedChapter ?: index)
                }
            },
            onRetry = { attempt++ },
            mediaType = source?.json?.optInt("bookSourceType") ?: 0,
        )
    }
    if (!sourcePage && currentBook == null && !readerOpen && text.isEmpty()) NovelLibraryLayout(
        modifier = Modifier
            .fillMaxSize()
            .then(if (embedded && shelf && !searching) Modifier else Modifier.dsAmbient(cool = !shelf || searching))
            .then(if ((!embedded || isRootTab) && (shelf || isRootTab) && !searching) Modifier.statusBarsPadding() else Modifier)
            // Inside the home pager the floating header overlays this page:
            // start below it (fixed header, content does not slide under).
            .then(if (embedded && !isRootTab) Modifier.padding(top = LocalHomeTopInset.current) else Modifier)
    ) {
        val list = if (searching) searchList else rankList
        val pinned by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
        if (isRootTab && !searching) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("小说", color = c.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.weight(1f))
                if (!shelf) {
                    Box {
                        CapsuleButton(source?.name ?: "选择书源", trailing = Icons.Rounded.ExpandMore) { rootSourcePicker = true }
                        SourcePicker(rootSourcePicker, sources, enabledCount, selected, { rootSourcePicker = false }) { selected = it; rootSourcePicker = false }
                    }
                    RoundIconButton(Icons.Rounded.Search, "搜书") { searching = true }
                    RoundIconButton(Icons.Rounded.Tune, "管理书源") { sourcePage = true }
                } else {
                    RoundIconButton(Icons.Rounded.Search, "搜书") { searching = true }
                    RoundIconButton(Icons.Rounded.Add, "导入书籍") { importResult = null; importing = true }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp)) {
                UnderlineTabs(listOf(true, false), shelf, { if (it) "我的书架" else "发现" }, onSelect = {
                    if (it != shelf) {
                        shelf = it
                        searching = false
                        sourcePage = false
                        if (!it) hits = emptyList()
                    }
                })
            }
        }
        if (shelf && !searching) {
            error?.let { Text(it, color = c.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            val pluginSyncNotes = sources.mapNotNull { sc ->
                val pid = sc.pluginId ?: return@mapNotNull null
                val note = com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.lastSyncNote[pid]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                "${sc.name}：$note"
            }
            if (pluginSyncNotes.isNotEmpty()) {
                val noteText = pluginSyncNotes.joinToString(" · ")
                val warn = noteText.contains("未生效") || noteText.contains("未同步")
                Text(
                    noteText,
                    color = if (warn) c.danger else c.secondary,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            fun openLocalEntry(entry: ShelfEntry) = work {
                val loaded = withContext(Dispatchers.IO) {
                    migrateLegacyLocal()
                    localLib.load(entry.book.url)
                } ?: error("本地书籍文件不存在")
                applyLoadedLocal(loaded)
            }
            if (cloudShelfRows.isNotEmpty()) {
                SectionHeader2("云端书架", "点一下补全目录并加入本机书架")
                androidx.compose.foundation.lazy.LazyRow(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(cloudShelfRows, key = { "${it.first}|${it.second.id}" }) { entry ->
                        val (pid, row) = entry
                        Column(
                            Modifier
                                .width(158.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                                .background(c.card)
                                .clickable {
                                    vm.launchTask {
                                        val ok = withContext(Dispatchers.IO) {
                                            com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.adoptCloudShelfItem(pid, row)
                                        }
                                        if (ok) {
                                            shelfEntries = withContext(Dispatchers.IO) { loadShelf() }
                                            cloudShelfRows = cloudShelfRows.filterNot { it.second.id == row.id && it.first == pid }
                                            shelfRevision++
                                        } else {
                                            error = "加入失败：云端目录没有返回"
                                        }
                                    }
                                }
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(row.title, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            Text(
                                row.chapterIndex?.let { "第 ${it + 1} 章" } ?: "未开始",
                                color = c.secondary, fontSize = 11.5.sp,
                            )
                            Text("加入书架", color = c.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            NovelShelf(
                entries = shelfEntries,
                loading = shelfLoading,
                listState = shelfList,
                onContinue = { entry ->
                    if (entry.isLocal) {
                        openLocalEntry(entry)
                    } else {
                        openResult(entry.sourceId, entry.book)
                        if (chapters.isNotEmpty()) launchRead {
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
                        // A cached book is one file per chapter.
                        withContext(NonCancellable + Dispatchers.IO) {
                            val last = runCatching { JSONObject(prefs.getString("last", "{}")!!) }.getOrDefault(JSONObject())
                            val lastSrc = last.optString("source")
                            val lastUrl = last.optString("url")
                            var clearLast = false
                            for (entry in targets) {
                                if (entry.isLocal) {
                                    localLib.remove(entry.book.url)
                                    val legacy = File(context.filesDir, "novel-local.txt")
                                    if (legacy.isFile) legacy.delete()
                                    val sameTitleLeft = localLib.list().any { it.title == entry.book.name }
                                    if (!sameTitleLeft) {
                                        if (prefs.getString("localName", null) == entry.book.name) {
                                            prefs.edit().remove("localName").remove("localAuthor").apply()
                                        }
                                        NovelProgressStore.markDeleted(prefs, "local|${entry.book.name}", "local|${entry.book.name}|${entry.book.author}", entry.addedAt)
                                    }
                                    val progMap = NovelProgressStore.readAll(prefs)
                                    if (progMap.remove("local|${entry.book.url}") != null) {
                                        NovelProgressStore.writeAll(prefs, progMap)
                                    }
                                    if (lastSrc == "local" && (lastUrl == entry.book.url || lastUrl == "local")) clearLast = true
                                } else {
                                    cache.removeBook(entry.sourceId, entry.book.url)
                                    NovelProgressStore.markDeleted(prefs, "${entry.sourceId}|${entry.book.url}", "web|${entry.sourceId}|${entry.book.url}", entry.addedAt)
                                    com.iduanju.jiebudiao.core.plugin.PluginNovelSource.pluginIdOf(entry.sourceId)?.let { pid ->
                                        com.iduanju.jiebudiao.IdjApp.instance.pluginAccounts.syncNovelShelfItemAsync(pid, entry.book.url, false)
                                    }
                                    if (lastSrc == entry.sourceId && lastUrl == entry.book.url) clearLast = true
                                }
                            }
                            if (clearLast) prefs.edit().remove("last").apply()
                        }
                        shelfRevision++
                    }
                },
                onImport = { importResult = null; importing = true },
                onSearch = { searching = true },
                onRank = { shelf = false; searching = false; hits = emptyList() },
                onSources = { sourcePage = true },
                embedded = embedded,
            )
        } else if (searching) {
            NovelSearchPage(
                query = { query },
                onQuery = { query = it },
                results = searchResults,
                history = searchHistory,
                list = searchList,
                pinned = pinned,
                enabledSources = enabledCount,
                error = error,
                onSubmit = ::submitSearch,
                onBack = { back() },
                onSources = { sourcePage = true },
                onOpen = ::openResult,
            )
        } else {
            var expanded by remember { mutableStateOf(false) }
            val groups = remember(categories) { categories.map { it.group }.distinct() }
            val groupCats = remember(categories, selectedGroup) { categories.filter { it.group == selectedGroup && !it.isControl } }
            val groupControls = remember(categories, selectedGroup) { categories.filter { it.group == selectedGroup && it.isControl } }
            val rest = remember(hits) { if (hits.size >= 3) hits.drop(3) else hits }

            // Compact single-row rank header: Back + 小说榜单 + Source picker capsule + Search
            if (!isRootTab) Row(
                Modifier.fillMaxWidth().dsPinned(pinned).then(if (embedded) Modifier else Modifier.statusBarsPadding()).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BackButton { back() }
                Text("小说榜单", color = c.text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Box {
                    CapsuleButton(source?.name ?: "选择书源", trailing = Icons.Rounded.ExpandMore) { expanded = true }
                    SourcePicker(expanded, sources, enabledCount, selected, { expanded = false }) { selected = it; expanded = false }
                }
                RoundIconButton(Icons.Rounded.Search, "搜书") { searching = true }
            }
            error?.let { Text(it, color = c.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }

            // Full-width 2-tier horizontal navigation (no cramped 86dp left rail)
            if (groups.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 4.dp)) {
                    UnderlineTabs(groups, selectedGroup, { it }, small = true, onSelect = { group ->
                        if (!busy) {
                            selectedGroup = group
                            val first = categories.firstOrNull { it.group == group && !it.isControl && it.url.isNotBlank() }
                            if (first != null) search(true, first) else { hits = emptyList(); category = null; more = false }
                        }
                    })
                }
                if (groupCats.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        groupCats.forEach { cat ->
                            ToneChip(cat.title, cat == category, small = true, enabled = !busy) { search(true, cat) }
                        }
                    }
                }
            } else if (groupCats.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 8.dp)) {
                    UnderlineTabs(groupCats, category ?: groupCats.first(), { it.title }, small = true, onSelect = { cat ->
                        if (!busy) search(true, cat)
                    })
                }
            }

            NovelExploreControls(groupControls, !busy, ::filterAction)

            // 0-card full-width rankings: Top 3 visual podium + #4+ open hairline list
            LazyColumn(state = rankList, modifier = Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = 36.dp)) {
                if (error != null && category != null && hits.isEmpty()) {
                    item(key = "retry") {
                        Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                            MiniButton("重试加载榜单") { if (!busy) search(true, category) }
                        }
                    }
                }
                if (hits.isEmpty() && !busy && sourcesReady) {
                    item(key = "empty") {
                        EmptyNovel(
                            "书源推荐与榜单",
                            if (source == null) "添加书源后，即可搜索和浏览实时榜单。" else "选择上方榜单分类，查看书源实时推荐。",
                        )
                    }
                } else if (hits.isEmpty()) {
                    items(7, key = { "skeleton$it" }, contentType = { "skeleton" }) { RowSkeleton(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                } else {
                    if (hits.size >= 3) item(key = "podium", contentType = "podium") {
                        NovelRankPodium(hits) { book -> source?.let { openResult(it.id, book) } }
                        Hairline(Modifier.padding(horizontal = 16.dp))
                    }
                    val first = if (hits.size >= 3) 4 else 1
                    itemsIndexed(rest, key = { _, b -> b.url }, contentType = { _, _ -> "book" }) { idx, book ->
                        if (idx > 0) Hairline(Modifier.padding(start = 52.dp, end = 16.dp))
                        NovelRankRow(book, idx + first) { source?.let { openResult(it.id, book) } }
                    }
                }
                if (more) {
                    item(key = "more") {
                        if (error != null) {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                MiniButton("重试加载榜单") { if (!busy) search(false) }
                            }
                        } else {
                            if (busy) GlassLoadingBar(Modifier.padding(horizontal = 16.dp, vertical = 20.dp))
                            LaunchedEffect(page, category?.id, busy) { if (!busy) search(false) }
                        }
                    }
                }
            }
        }
    }
    if(sourcePage)NovelSourcesPage(
        sources.toList(),
        onBack = { sourcePage = false },
        onAdd = { importResult = null; importing = true },
        onToggle = { sc, on ->
            val i = sources.indexOfFirst { it.id == sc.id }
            if (i >= 0) sources[i] = NovelSource(JSONObject(sc.json.toString()).put("enabled", on))
            saveSources()
        },
        onToggleBatch = { ids, on ->
            if (ids.isNotEmpty()) {
                val updated = sources.map { sc ->
                    if (sc.id in ids && sc.enabled != on) NovelSource(JSONObject(sc.json.toString()).put("enabled", on)) else sc
                }
                sources.clear(); sources.addAll(updated)
                saveSources()
            }
        },
        onDelete = { sc ->
            sources.removeAll { it.id == sc.id }; saveSources()
            if (selected == sc.id) selected = sources.firstOrNull()?.id.orEmpty()
        },
        onDeleteBatch = { ids ->
            if (ids.isNotEmpty()) {
                sources.removeAll { it.id in ids }; saveSources()
                if (selected in ids) selected = sources.firstOrNull()?.id.orEmpty()
            }
        },
        onClearAll = {
            if (sources.isNotEmpty()) {
                sources.clear(); saveSources()
                selected = ""
            }
        },
        loading = !sourcesReady,
        onLogin = { loginSource = it },
        onDebug = { debugSource = it },
        onEdit = { editSource = it },
        onCheckAll = { showBatchCheck = true },
        onReplaceRules = { showReplaceRules = true },
    )
    loginSource?.let { sc -> NovelSourceLoginSheet(sc) { loginSource = null } }
    debugSource?.let { sc -> NovelSourceDebugSheet(sc) { debugSource = null } }
    editSource?.let { sc ->
        NovelSourceEditorSheet(sc, onSave = { updated ->
            val i = sources.indexOfFirst { it.id == sc.id }
            if (i >= 0) sources[i] = updated else sources.add(updated)
            saveSources()
        }) { editSource = null }
    }
    if (showBatchCheck) NovelSourceCheckSheet(
        sources = sources.filter { it.enabled },
        onDisableInvalid = { badIds ->
            val updated = sources.map { sc ->
                if (sc.id in badIds && sc.enabled) NovelSource(JSONObject(sc.json.toString()).put("enabled", false)) else sc
            }
            sources.clear(); sources.addAll(updated)
            saveSources()
        },
        onDeleteInvalid = { badIds ->
            sources.removeAll { it.id in badIds }
            saveSources()
            if (selected in badIds) selected = sources.firstOrNull()?.id.orEmpty()
        },
        onDismiss = { showBatchCheck = false },
    )
    if (showReplaceRules) NovelReplaceRulesSheet { showReplaceRules = false }

    if(showDownload) NovelPage("缓存与下载",{if(!downloadBusy)downloadError=null;showDownload=false}) {
        NovelPanel {
            Text(currentBook?.name.orEmpty(),color=c.text,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
            Text("已缓存 $cachedCount / ${chapters.size} 章",fontSize=13.sp,color=c.secondary)
            if(downloadBusy){
                GlassProgressBar({if(downloadTotal==0)0f else downloadDone.toFloat()/downloadTotal})
                Text("本次 $downloadDone / $downloadTotal",color=c.text,fontSize=13.sp)
                GlassButton("暂停下载",tone=ButtonTone.Glass){downloadJob?.cancel()}
            }
            downloadError?.let {Text(it,fontSize=13.sp,color=c.danger)}
        }
        NovelPanel {
            Text("离线下载",color=c.text,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                GlassButton("缓存后 50 章",Modifier.weight(1f),ButtonTone.Tinted,enabled=!downloadBusy){download(50)}
                GlassButton("缓存后 200 章",Modifier.weight(1f),ButtonTone.Tinted,enabled=!downloadBusy){download(200)}
            }
            GlassButton("下载全本 / 继续未完成下载",Modifier.fillMaxWidth(),size=ButtonSize.Large,enabled=!downloadBusy){download(null)}
        }
        NovelPanel {
            Text("提前缓存",color=c.text,fontSize=17.sp,fontWeight=FontWeight.SemiBold)
            GlassSegments(listOf(0,3,10,20).map{n->(if(n==0)"关闭" else "$n 章") to n},prefetch,{n->prefetch=n;prefs.edit().putInt("prefetch",n).apply()})
            Text("阅读时自动预取后续章节，减少翻页等待。",fontSize=12.sp,color=c.secondary)
        }
        Text("保持应用前台下载。已缓存章节可断网阅读，暂停或中断后可继续，已完成章节不会重复请求。",fontSize=12.sp,lineHeight=18.sp,color=c.secondary)
    }
    if(showSwitch)GlassDialog({switchJob?.cancel();showSwitch=false},title="切换书籍来源") {
        Text("切换书籍来源",color=c.text,fontSize=18.sp,lineHeight=24.sp,fontWeight=FontWeight.Bold)
        if(switchBusy||busy)GlassLoadingBar(Modifier.padding(top=12.dp))
        LazyColumn(Modifier.weight(1f,fill=false).fillMaxWidth().padding(top=10.dp)) {
            if(switchBusy)item(key="busy"){Text("正在搜索同名书籍…",color=c.secondary,fontSize=13.sp,modifier=Modifier.padding(horizontal=12.dp,vertical=8.dp))}
            items(alternatives,key={it.first.id+it.second.url},contentType={"source"}){(s,book)->SelectRow(s.name,selected=false){work{
                val oldTitle=chapters.getOrNull(chapterIndex)?.title
                val details=withContext(Dispatchers.IO){NovelSources.details(s,book.url)}
                val toc=details.chapters
                require(toc.isNotEmpty()){"该源目录为空"}
                val match=withContext(Dispatchers.Default){val plain=oldTitle?.replace(Blanks,"");toc.indexOfFirst{it.title.replace(Blanks,"")==plain}}.takeIf{it>=0} ?: chapterIndex.coerceIn(0,toc.lastIndex)
                withContext(Dispatchers.IO){cache.saveBook(s.id,book,toc,details)}
                switchJob?.cancel();bookSource=s.id;currentBook=book;bookDetails=details;chapters=toc;showSwitch=false;if(text.isNotEmpty())read(match,s,book)
            }}}
            if(!switchBusy&&alternatives.isEmpty())item(key="none"){Text("未找到同名同作者书籍，可启用更多书源后重试",color=c.secondary,fontSize=14.sp,lineHeight=20.sp,modifier=Modifier.padding(vertical=8.dp))}
        }
        GlassButton("关闭",Modifier.padding(top=16.dp).fillMaxWidth(),ButtonTone.Glass,shape=RoundedCornerShape(14.dp)){switchJob?.cancel();showSwitch=false}
    }
    if(importing)NovelImportSheet(
        importText,busy,importResult,error,
        onFile={requestFilePicker=true;importing=false},
        onDismiss={importing=false},
    ){work{
        val raw=importText.value.trim()
        val data=if(raw.startsWith("https://")||raw.startsWith("http://"))withContext(Dispatchers.IO){NovelSources.fetch(raw,NovelSource(JSONObject().put("bookSourceUrl",raw)))}else raw
        addSources(data)
    }}
    }
}
