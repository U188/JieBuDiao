package com.iduanju.jiebudiao.data

import com.iduanju.jiebudiao.music.MusicStore
import com.iduanju.jiebudiao.audiobook.AudiobookLibraryState
import com.iduanju.jiebudiao.novel.NovelProgressStore
import com.iduanju.jiebudiao.plugin.PluginSettingsStore
import com.iduanju.jiebudiao.plugin.PluginRestoreBatch
import com.iduanju.jiebudiao.plugin.PluginStore
import com.iduanju.jiebudiao.ui.player.PlaybackSettingsStore
import com.iduanju.jiebudiao.ui.sports.SportsFollowStore
import com.iduanju.jiebudiao.ui.sports.SportsReminderScheduler

/**
 * 原生设置（归档里的 `androidPrefsBase64`）中各键在 WebDAV 同步里的归属：
 * - 设备本地键：只属于本机，不导出也不导入；
 * - 时间戳键：已按时间戳和删除记录合并（进度、收藏、漫画、音乐、内容过滤、小说进度），不走三方合并；
 * - portable 承载的键：同一份配置在 portable 段或集合里有权威副本，同步恢复时跳过原生段里的这份；
 * - 其余键按分组 `android:<prefs 文件>` 做三方合并（完整快照）。
 */
internal object SyncPrefKeys {
    const val PREFS_IDJ = "idj"
    private const val PREFS_LIBRARY = "library"
    private const val PREFS_NOVEL = "novel"

    /** 设备 ID、引导页、更新检查、缓存与本机网络探测结果、页面选中记忆。 */
    private val deviceLocalKeys = mapOf(
        PREFS_IDJ to setOf(
            SettingsStore.KEY_SKIN_ID,
            PluginRestoreBatch.COMMITTED,
            "stv.onboarding.done", "update.lastCheck", "update.ignoredTag", "stv.danmaku.did", "stv.danmaku.iid",
            "hg.purePlayerDevice", "dev.playerSystemProxy", "playbackCacheMB", MusicStore.CLOUD_PLAYLISTS_KEY,
            // 播放缓冲偏好与本机内存/网络状况相关，设备本地不同步（三条 kind 新键 + 旧单值键）。
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS,
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_SHORTDRAMA,
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_VIDEO,
            PlaybackSettingsStore.KEY_RESUME_BUFFER_MS_LIVE,
            PlaybackSettingsStore.KEY_MAX_PREBUFFER_MB,
        ),
        PREFS_NOVEL to setOf("rankSource"),
        SportsFollowStore.PREFERENCES_NAME to setOf(
            SportsReminderScheduler.KEY_MATCHES, SportsReminderScheduler.KEY_ALARM_IDS, SportsReminderScheduler.KEY_SENT,
        ),
    )
    private val deviceLocalPrefixes = mapOf(
        // 插件设置（含 secret）与文件夹锁守卫只存本机：备份导出、恢复与三方同步都不带出。
        PREFS_IDJ to listOf("stv.huangguo.", PluginSettingsStore.KEY_PREFIX, "stv.folderLock.guard."),
        PREFS_NOVEL to listOf("cloudShelf."),
    )

    private val timestampKeys = mapOf(
        AudiobookLibraryState.PREFS to AudiobookLibraryState.KEYS,
        PREFS_LIBRARY to setOf("history", "historyMeta", "fav", "favMeta", "search", "searchMeta"),
        PREFS_IDJ to setOf(
            "stv.manga.favorites", "stv.manga.favMeta", "stv.manga.progress", "stv.manga.progressMeta",
            MusicStore.FAVORITES_KEY, MusicStore.RECENTS_KEY, MusicStore.PLAYLISTS_KEY,
            MusicStore.NAS_KEY, MusicStore.SOURCES_KEY, MusicStore.SYNC_META_KEY,
            "stv.contentFilter.cjk", "stv.contentFilter.latin", "stv.contentFilter.nonConsent", "stv.contentFilter.updatedAt",
        ),
        PREFS_NOVEL to setOf(NovelProgressStore.KEY_BOOK_PROGRESS, NovelProgressStore.KEY_SHELF_META, "last"),
    )
    private val timestampPrefixes = mapOf(PREFS_NOVEL to listOf("reader.time."))

    /** 插件索引例外：超过便携大小上限的插件只在原生索引里，这部分仍走原生段，见 [ConfigDocWriter]。 */
    private val portableOwnedKeys = mapOf(
        PREFS_IDJ to setOf(
            PluginStore.KEY, PluginStore.SUBS, CMSStore.KEY, LegacyChannelPrefs.KEY, LegacyChannelPrefs.RULES,
            "gate.adult", "stv.hls.adstrip", "adStrip",
            "stv.home.showChannels", "stv.home.showManga", "stv.home.showNovel", "stv.home.showMusic", "stv.home.showTVBox", "stv.home.showAudiobook",
            "stv.sources.enableCMS", "stv.home.sourceOrder", "stv.home.orderCustomized", "stv.home.hiddenSources", "stv.home.folders",
            "stv.home.sourceAliases", "stv.search.pinnedSources",
        ),
    )

    fun isDeviceLocal(prefName: String, key: String): Boolean = matches(prefName, key, deviceLocalKeys, deviceLocalPrefixes)

    /** 同一份配置在 portable 段有权威副本、原生段只是重复的键（插件索引除外：超便携上限的插件只存在原生索引里）。 */
    fun isPortableOwned(prefName: String, key: String): Boolean =
        key in portableOwnedKeys[prefName].orEmpty() && !(prefName == PREFS_IDJ && key == PluginStore.KEY)

    fun isTimestampMerged(prefName: String, key: String): Boolean = matches(prefName, key, timestampKeys, timestampPrefixes)

    fun isSportsFollow(prefName: String, key: String): Boolean =
        prefName == SportsFollowStore.PREFERENCES_NAME && key in SportsFollowStore.kinds

    /** 参与三方合并的普通设置键。 */
    fun isThreeWayScalar(prefName: String, key: String): Boolean =
        !isDeviceLocal(prefName, key) && !isTimestampMerged(prefName, key) && !isSportsFollow(prefName, key) &&
            key !in portableOwnedKeys[prefName].orEmpty()

    private fun matches(
        prefName: String,
        key: String,
        exact: Map<String, Set<String>>,
        prefixes: Map<String, List<String>>,
    ): Boolean = key in exact[prefName].orEmpty() || prefixes[prefName].orEmpty().any { key.startsWith(it) }
}
