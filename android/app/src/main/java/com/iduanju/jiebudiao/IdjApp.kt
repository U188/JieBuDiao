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
    lateinit var tdlib: com.iduanju.jiebudiao.tg.TDLibService
        private set
    lateinit var tg: com.iduanju.jiebudiao.tg.TGStore
        private set
    lateinit var manga: com.iduanju.jiebudiao.manga.MangaStore
        private set
    lateinit var huangguo: com.iduanju.jiebudiao.core.huangguo.HuangguoClient
        private set
    lateinit var updater: com.iduanju.jiebudiao.update.AppUpdater
        private set
    lateinit var webdav: com.iduanju.jiebudiao.data.WebDAVSync
        private set
    lateinit var musicStore: com.iduanju.jiebudiao.music.MusicStore
        private set
    lateinit var lxMusicStore: com.iduanju.jiebudiao.music.LXMusicSourceStore
        private set
    lateinit var musicFreeStore: com.iduanju.jiebudiao.music.MusicFreePluginStore
        private set
    lateinit var musicPlayer: com.iduanju.jiebudiao.music.MusicPlayerController
        private set
    lateinit var audiobookStore: com.iduanju.jiebudiao.audiobook.AudiobookStore
        private set
    lateinit var audiobookPlayer: com.iduanju.jiebudiao.audiobook.AudiobookPlayerController
        private set

    /**
     * Covers: 黄果 CDNs obfuscate images (AES / XOR) — decoded in an OkHttp interceptor; TVBox covers carry request headers.
     * Bare-cover guard (network interceptor, so redirect hops are re-checked too): a bare
     * http(s) cover URL that exactly matches an installed plugin's declared IP endpoint has
     * no plugin attribution and must not bypass endpoint authorization — plugin covers are
     * forced through `idjimg://` refs, whose fetcher checks grant/revocation per hop on its
     * own client (never this one). Non-plugin bare covers (CMS/TVBox domains, TVBox LAN
     * pictures under their own guard) are unaffected.
     */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .okHttpClient {
            okhttp3.OkHttpClient.Builder()
                .addNetworkInterceptor { chain ->
                    val url = chain.request().url
                    val owner = if (com.iduanju.jiebudiao.core.util.NetGuard.isIPLiteral(url.host)) {
                        runCatching { plugins.declaredEndpointOwner(url) }.getOrNull()
                    } else null
                    if (owner != null) {
                        throw java.io.IOException(
                            "插件封面须经 idjimg 引用加载（端点授权校验）：${url.scheme}://${url.host}:${url.port}"
                        )
                    }
                    chain.proceed(chain.request())
                }
                .addInterceptor(com.iduanju.jiebudiao.huangguo.CoverDecryptInterceptor)
                .dns(com.iduanju.jiebudiao.tvbox.TVBoxPictureGuard).addNetworkInterceptor(com.iduanju.jiebudiao.tvbox.TVBoxPictureGuard).build()
        }
        .components {
            add(com.iduanju.jiebudiao.tvbox.TVBoxPictureInterceptor)
            add(com.iduanju.jiebudiao.plugin.PluginImageFetcher.Factory())
            add(com.iduanju.jiebudiao.tg.TDLibImageFetcher.Factory())
        }
        .crossfade(true).build()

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
        com.iduanju.jiebudiao.core.hls.HLSAdFilter.enabled = getSharedPreferences("idj", MODE_PRIVATE).getBoolean("stv.hls.adstrip", true)
        library = LibraryStore(this)
        cms = com.iduanju.jiebudiao.data.CMSStore(this)
        tvbox = com.iduanju.jiebudiao.tvbox.TVBoxStore(this)
        plugins = com.iduanju.jiebudiao.plugin.PluginStore(this)
        pluginAccounts = com.iduanju.jiebudiao.plugin.PluginAccountManager(this)
        tdlib = com.iduanju.jiebudiao.tg.TDLibService(this)
        tdlib.bootstrapAsync()
        tg = com.iduanju.jiebudiao.tg.TGStore(this)
        manga = com.iduanju.jiebudiao.manga.MangaStore(this)
        huangguo = com.iduanju.jiebudiao.core.huangguo.HuangguoClient(filesDir, com.iduanju.jiebudiao.huangguo.PrefsMap(this), com.iduanju.jiebudiao.huangguo.WebViewCookieJar)
        com.iduanju.jiebudiao.core.hls.HLSAdFilter.enabled = settings.adStripEnabled
        updater = com.iduanju.jiebudiao.update.AppUpdater(this)
        webdav = com.iduanju.jiebudiao.data.WebDAVSync(this)
        com.iduanju.jiebudiao.music.AppAudioArbiter.init(this)
        musicStore = com.iduanju.jiebudiao.music.MusicStore(this)
        lxMusicStore = com.iduanju.jiebudiao.music.LXMusicSourceStore(this)
        musicFreeStore = com.iduanju.jiebudiao.music.MusicFreePluginStore(this)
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
