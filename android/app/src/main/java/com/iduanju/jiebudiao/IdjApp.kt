package com.iduanju.jiebudiao

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.iduanju.jiebudiao.core.hongguo.HGPlayerDevice
import com.iduanju.jiebudiao.core.hongguo.HongguoClient
import com.iduanju.jiebudiao.data.LibraryStore
import com.iduanju.jiebudiao.data.SettingsStore
import com.iduanju.jiebudiao.music.AppAudioArbiter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private class LazyLibrary<Store : Any>(load: () -> Store) : Lazy<Store> by lazy(load) {
    private var published by mutableStateOf<Store?>(null)

    @Composable
    fun rememberLoaded(): Store? {
        val store = published
        if (store == null) LaunchedEffect(this) {
            published = withContext(Dispatchers.IO) { value }
        }
        return store
    }
}

class IdjApp : Application(), coil.ImageLoaderFactory {
    lateinit var settings: SettingsStore
        private set
    /** 用户可配置的内容过滤词表（我的 → 片源管理 → 内容过滤词表）；启动时把保存的词推入 core 过滤器。 */
    lateinit var contentFilter: com.iduanju.jiebudiao.data.ContentFilterStore
        private set
    val hongguo by lazy { HongguoClient(filesDir) }
    val hgWebAccount by lazy { com.iduanju.jiebudiao.data.HongguoWebAccount(this) }
    private val videoLibrary = LazyLibrary {
        LibraryStore(this) {
            android.os.Handler(mainLooper).post {
                com.iduanju.jiebudiao.ui.components.GlassToast.show("观看记录或收藏未保存，请检查存储空间。下次保存时将重试。", long = true)
            }
        }
    }
    val library by videoLibrary
    @Composable internal fun rememberLibrary() = videoLibrary.rememberLoaded()
    internal fun savePendingLibrary() {
        if (videoLibrary.isInitialized()) library.savePending()
    }
    val cms by lazy { com.iduanju.jiebudiao.data.CMSStore(this) }
    private val tvboxStore = lazy { com.iduanju.jiebudiao.tvbox.TVBoxStore(this) }
    val tvbox by tvboxStore
    private val pluginStore = lazy { com.iduanju.jiebudiao.plugin.PluginStore(this) }
    val plugins by pluginStore
    val pluginAccounts by lazy { com.iduanju.jiebudiao.plugin.PluginAccountManager(this) }
    val manga by lazy { com.iduanju.jiebudiao.manga.MangaStore(this) }
    internal val novelCacheDir by lazy { java.io.File(filesDir, "novel-cache-v2") }
    internal val localBooksDir by lazy { java.io.File(filesDir, "local-novels") }
    val novelCache by lazy { com.iduanju.jiebudiao.core.novel.NovelCache(novelCacheDir) }
    val localBooks by lazy { com.iduanju.jiebudiao.core.novel.LocalNovelLibrary(localBooksDir) }
    val huangguo by lazy {
        com.iduanju.jiebudiao.core.huangguo.HuangguoClient(filesDir, com.iduanju.jiebudiao.huangguo.PrefsMap(this), com.iduanju.jiebudiao.huangguo.WebViewCookieJar)
    }
    val updater by lazy { com.iduanju.jiebudiao.update.AppUpdater(this) }
    val webdav by lazy { com.iduanju.jiebudiao.data.WebDAVSync(this) }
    val musicStore by lazy { com.iduanju.jiebudiao.music.MusicStore(this) }
    private val lxSources = LazyLibrary { com.iduanju.jiebudiao.music.LXMusicSourceStore(this) }
    private val musicFreePlugins = LazyLibrary { com.iduanju.jiebudiao.music.MusicFreePluginStore(this) }
    val lxMusicStore by lxSources
    val musicFreeStore by musicFreePlugins
    @Composable internal fun rememberLxSources() = lxSources.rememberLoaded()
    @Composable internal fun rememberMusicFreePlugins() = musicFreePlugins.rememberLoaded()
    internal var existingMusicPlayer by mutableStateOf<com.iduanju.jiebudiao.music.MusicPlayerController?>(null)
        private set
    val musicPlayer by lazy {
        com.iduanju.jiebudiao.music.MusicPlayerController(this, musicStore).also { existingMusicPlayer = it }
    }
    internal val audiobookSearchHistory by lazy { com.iduanju.jiebudiao.data.SearchHistoryStore(this, "audiobook", Int.MAX_VALUE) }
    private val audioLibrary = LazyLibrary { com.iduanju.jiebudiao.audiobook.AudiobookStore(this) }
    val audiobookStore by audioLibrary
    @Composable internal fun rememberAudiobookStore() = audioLibrary.rememberLoaded()
    internal var existingAudiobookPlayer by mutableStateOf<com.iduanju.jiebudiao.audiobook.AudiobookPlayerController?>(null)
        private set
    val audiobookPlayer by lazy {
        com.iduanju.jiebudiao.audiobook.AudiobookPlayerController(this, audiobookStore).also { existingAudiobookPlayer = it }
    }
    internal val audioOverlayOpen get() = existingMusicPlayer?.showFullPlayer == true || existingAudiobookPlayer?.showPlayer == true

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

    internal fun resumeSessionBudget() {
        if (pluginStore.isInitialized()) plugins.resumeSessionBudget()
        if (tvboxStore.isInitialized()) tvbox.engine.resumeSessionBudget()
    }

    private fun trimCaches() {
        com.iduanju.jiebudiao.ui.home.BoardCache.trim(8)
        com.iduanju.jiebudiao.ui.home.FeedGridCache.trim(6)
        com.iduanju.jiebudiao.ui.player.EpisodeCache.trimMemory()
        com.iduanju.jiebudiao.ui.player.PlayerNextDrama.trimMemory()
        com.iduanju.jiebudiao.core.novel.LegadoFiles.trimMemory()
        if (pluginStore.isInitialized()) plugins.trimMemory()
        if (tvboxStore.isInitialized()) tvbox.engine.trimMemory()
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
        com.iduanju.jiebudiao.core.hls.HLSAdFilter.enabled = settings.adStripEnabled
        AppAudioArbiter.init(this)
        ContextCompat.registerReceiver(this, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
                AppAudioArbiter.handleHeadphoneUnplugged()
                existingMusicPlayer?.pausePlayback()
                if (AppAudioArbiter.activeOwner == AppAudioArbiter.Owner.AUDIOBOOK) existingAudiobookPlayer?.pause()
            }
        }, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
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
