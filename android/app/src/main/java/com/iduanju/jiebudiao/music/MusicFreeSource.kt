package com.iduanju.jiebudiao.music

import java.util.UUID

// ── MusicFree Plugin Models (100% Serverless Local Sandbox) ────────────────

data class MusicFreePluginConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val version: String = "1.0.0",
    val author: String = "",
    val srcUrl: String? = null,
    val sourceURL: String? = null,
    val script: String,
    val enabled: Boolean = true,
    val capabilities: List<String> = emptyList(),
    val supportedSearchType: List<String> = listOf("music"),
    val addedAt: Long = System.currentTimeMillis(),
) {
    val pluginID: String get() = "mf:$id"

    fun supports(cap: String): Boolean = cap in capabilities

    val capabilityBadges: List<String>
        get() {
            val map = listOf(
                "search" to "搜歌",
                "topLists" to "榜单",
                "recommendSheets" to "歌单",
                "mediaSource" to "播放",
                "lyric" to "歌词",
            )
            return map.mapNotNull { (k, label) -> if (k in capabilities) label else null }
        }
}

data class MusicFreeSubscription(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val name: String,
    val updatedAt: Long = System.currentTimeMillis(),
    val pluginCount: Int = 0,
)

data class MusicFreeImportSummary(
    val plugins: List<MusicFreePluginConfig>,
    val subscription: MusicFreeSubscription?,
    val failedCount: Int,
)
