package com.iduanju.jiebudiao

import android.app.Application
import com.iduanju.jiebudiao.core.hongguo.HGPlayerDevice
import com.iduanju.jiebudiao.core.hongguo.HongguoClient
import com.iduanju.jiebudiao.data.LibraryStore
import com.iduanju.jiebudiao.data.SettingsStore

class IdjApp : Application(), coil.ImageLoaderFactory {
    lateinit var settings: SettingsStore
        private set
    /** 用户可配置的内容过滤词表（我的 → 片源管理 → 内容过滤词表）；启动时把保存的词推入 core 过滤器。 */
    lateinit var contentFilter: com.iduanju.jiebudiao.data.ContentFilterStore
        private set
    lateinit var hongguo: HongguoClient
        private set
    lateinit var hgWebAccount: com.iduanju.jiebudiao.data.HongguoWebAccount
        private set
    lateinit var library: LibraryStore
        private set
    lateinit var cms: com.iduanju.jiebudiao.data.CMSStore
    lateinit var tvbox: com.iduanju.jiebudiao.tvbox.TVBoxStore
        private set
    lateinit var plugins: com.iduanju.jiebudiao.plugin.PluginStore
        private set
    lateinit var pluginAccounts: com.iduanju.jiebudiao.plugin.PluginAccountManager
        private set
    val manga by lazy { com.iduanju.jiebudiao.manga.MangaStore(this) }
    internal val novelCacheDir by lazy { java.io.File(filesDir, "novel-cache-v2") }
    internal val localBooksDir by lazy { java.io.File(filesDir, "local-novels") }
    val novelCache by lazy { com.iduanju.jiebudiao.core.novel.NovelCache(novelCacheDir) }
    val localBooks by lazy { com.iduanju.jiebudiao.core.novel.LocalNovelLibrary(localBooksDir) }
    lateinit var huangguo: com.iduanju.jiebudiao.core.huangguo.HuangguoClient
        private set
    lateinit var updater: com.iduanju.jiebudiao.update.AppUpdater
        private set
    lateinit var webdav: com.iduanju.jiebudiao.data.WebDAVSync
        private set
    lateinit var musicStore: com.iduanju.jiebudiao.music.MusicStore
        private set
    val lxMusicStore by lazy { com.iduanju.jiebudiao.music.LXMusicSourceStore(this) }
    val musicFreeStore by lazy { com.iduanju.jiebudiao.music.MusicFreePluginStore(this) }
    lateinit var musicPlayer: com.iduanju.jiebudiao.music.MusicPlayerController
        private set
    internal val audiobookSearchHistory by lazy { com.iduanju.jiebudiao.data.SearchHistoryStore(this, "audiobook", Int.MAX_VALUE) }
    lateinit var audiobookStore: com.iduanju.jiebudiao.audiobook.AudiobookStore
        private set
    lateinit var audiobookPlayer: com.iduanju.jiebudiao.audiobook.AudiobookPlayerController
        private set

    @Volatile private var coverCache: coil.memory.MemoryCache? = null

    internal fun newCoverMemoryCache(): coil.memory.MemoryCache {
        val manager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
        return coil.memory.MemoryCache.Builder(this)
            .maxSizePercent(if (manager.isLowRamDevice) 0.075 else 0.10)
            .build()
    }

    /**
     * Covers: 黄果 CDNs obfuscate images (AES / XOR) — decoded in an OkHttp interceptor; TVBox covers carry request headers.
     * Plugin images arrive as `idjimg://` refs and are fetched by PluginImageFetcher on its
     * own client, outside this global client entirely: no TVBoxPictureGuard DNS/interceptor
     * private-address filtering and no endpoint/domain authorization on that path (any
     * http/https address loads directly). Bare covers on this client (CMS/TVBox) keep the
     * original TVBoxPictureGuard unchanged — the guard itself is not loosened.
     */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .memoryCache { newCoverMemoryCache().also { coverCache = it } }
        .okHttpClient {
            okhttp3.OkHttpClient.Builder()
                .addInterceptor(com.iduanju.jiebudiao.huangguo.CoverDecryptInterceptor)
                .dns(com.iduanju.jiebudiao.tvbox.TVBoxPictureGuard).addNetworkInterceptor(com.iduanju.jiebudiao.tvbox.TVBoxPictureGuard).build()
        }
        .components {
            add(com.iduanju.jiebudiao.tvbox.TVBoxPictureInterceptor)
            add(com.iduanju.jiebudiao.plugin.PluginImageFetcher.Factory())
        }
        .crossfade(true).build()

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            coverCache?.trimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
            com.iduanju.jiebudiao.music.DirectMusicCoil.cached?.memoryCache
                ?.trimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) trimCaches()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        trimCaches()
    }

    private fun trimCaches() {
        com.iduanju.jiebudiao.ui.home.BoardCache.trim(8)
        com.iduanju.jiebudiao.ui.home.FeedGridCache.trim(6)
        com.iduanju.jiebudiao.ui.player.EpisodeCache.trimMemory()
        com.iduanju.jiebudiao.ui.player.PlayerNextDrama.trimMemory()
        com.iduanju.jiebudiao.core.novel.LegadoFiles.trimMemory()
        plugins.trimMemory()
        tvbox.engine.trimMemory()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.iduanju.jiebudiao.ui.components.GlassRenderSafety.init(this)
        com.iduanju.jiebudiao.ui.components.StartupCrashLog.install(this)
        settings = SettingsStore(this)
        contentFilter = com.iduanju.jiebudiao.data.ContentFilterStore(this).also { it.apply() }
        com.iduanju.jiebudiao.core.novel.NovelSources.configureStorage(filesDir)
        HGPlayerDevice.storageDir = filesDir
        com.iduanju.jiebudiao.core.hongguo.HGNet.playerUsesSystemProxy = settings.playerUsesSystemProxy
        HGPlayerDevice.overrideProvider = {
            settings.playerDeviceOverride()?.let { it }
        }
        hongguo = HongguoClient(filesDir)
        hgWebAccount = com.iduanju.jiebudiao.data.HongguoWebAccount(this)
        com.iduanju.jiebudiao.core.hls.HLSAdFilter.enabled = settings.adStripEnabled
        library = LibraryStore(this)
        cms = com.iduanju.jiebudiao.data.CMSStore(this)
        tvbox = com.iduanju.jiebudiao.tvbox.TVBoxStore(this)
        plugins = com.iduanju.jiebudiao.plugin.PluginStore(this)
        pluginAccounts = com.iduanju.jiebudiao.plugin.PluginAccountManager(this)
        huangguo = com.iduanju.jiebudiao.core.huangguo.HuangguoClient(filesDir, com.iduanju.jiebudiao.huangguo.PrefsMap(this), com.iduanju.jiebudiao.huangguo.WebViewCookieJar)
        updater = com.iduanju.jiebudiao.update.AppUpdater(this)
        webdav = com.iduanju.jiebudiao.data.WebDAVSync(this)
        com.iduanju.jiebudiao.music.AppAudioArbiter.init(this)
        musicStore = com.iduanju.jiebudiao.music.MusicStore(this)
        musicPlayer = com.iduanju.jiebudiao.music.MusicPlayerController(this, musicStore)
        audiobookStore = com.iduanju.jiebudiao.audiobook.AudiobookStore(this)
        audiobookPlayer = com.iduanju.jiebudiao.audiobook.AudiobookPlayerController(this, audiobookStore)
        // idj1 novel plugins: core engine asks the app for a plugin instance; the reader's progress writes push
        // to the site's official bookshelf through the shared PluginAccountManager (SPEC_ZH §6.6).
        com.iduanju.jiebudiao.core.plugin.PluginNovelBridge.resolver = { id ->
            runCatching { plugins.novel(id) }.getOrNull()
        }
        com.iduanju.jiebudiao.core.novel.NovelSources.onChapterLoaded = { sourceId, bookId, chapterIndex, chapterId ->
            com.iduanju.jiebudiao.core.plugin.PluginNovelSource.pluginIdOf(sourceId)?.let { pid ->
                pluginAccounts.notePluginChapter(pid, bookId, chapterIndex, chapterId)
            }
        }
        com.iduanju.jiebudiao.core.novel.NovelSources.onProgress = { sourceId, bookId, chapterIndex, _ ->
            com.iduanju.jiebudiao.core.plugin.PluginNovelSource.pluginIdOf(sourceId)?.let { pid ->
                pluginAccounts.reportNovelProgressAsync(pid, bookId, chapterIndex)
            }
        }
        com.iduanju.jiebudiao.core.novel.LegadoWebView.backstage = com.iduanju.jiebudiao.novel.AndroidBackstageWebView(this)
        com.iduanju.jiebudiao.core.novel.LegadoCookies.bridge = object : com.iduanju.jiebudiao.core.novel.LegadoCookies.PlatformBridge {
            override fun getCookies(url: String): String? = runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull()
            override fun setCookie(url: String, cookieHeader: String) {
                runCatching {
                    val cm = android.webkit.CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setCookie(url, cookieHeader)
                    cm.flush()
                }
            }
            override fun removeCookiesForDomain(url: String) {
                runCatching {
                    val cm = android.webkit.CookieManager.getInstance()
                    val existing = cm.getCookie(url) ?: return
                    for (part in existing.split(';')) {
                        val name = part.substringBefore('=').trim()
                        if (name.isNotEmpty()) cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                    }
                    cm.flush()
                }
            }
        }
    }

    companion object {
        lateinit var instance: IdjApp
            private set
    }
}
