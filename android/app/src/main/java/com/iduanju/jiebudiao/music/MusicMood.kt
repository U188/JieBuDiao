package com.iduanju.jiebudiao.music

/** Curated search-led listening scenes. These are search terms, not provider mood recommendations. */
internal data class MusicMood(val id: String, val title: String, val keyword: String, val colors: List<Long>)

internal val curatedMusicMoods = listOf(
    MusicMood("focus", "专注", "纯音乐 专注", listOf(0xFF12799C, 0xFF55C2D6, 0xFF07324F)),
    MusicMood("emo", "深夜 EMO", "深夜 伤感", listOf(0xFF3A5FC0, 0xFF8FA3E8, 0xFF14204F)),
    MusicMood("drive", "驾车", "车载 节奏", listOf(0xFF2B6BFF, 0xFF85B8FF, 0xFF0B2A94)),
    MusicMood("heal", "治愈", "治愈 轻柔", listOf(0xFF00B596, 0xFF7FE8C8, 0xFF045E5C)),
    MusicMood("chill", "Chill", "Chill R&B", listOf(0xFFFF3F7F, 0xFFFF9EB8, 0xFFA0104F)),
    MusicMood("sport", "运动燃脂", "运动 燃", listOf(0xFFFF3B1F, 0xFFFF9A3D, 0xFF9A0A14)),
    MusicMood("nostalgic", "怀旧经典", "经典 老歌", listOf(0xFFC8662B, 0xFFF2B26A, 0xFF66280F)),
    MusicMood("sleep", "助眠", "助眠 轻音乐", listOf(0xFF3B3FD8, 0xFF8F7BFF, 0xFF140F5E)),
    MusicMood("rain", "雨天", "雨天 民谣", listOf(0xFF0A8BFF, 0xFF5FD6FF, 0xFF00409E)),
    MusicMood("electronic", "电子派对", "电音 节奏", listOf(0xFF8A2BFF, 0xFFFF4FD8, 0xFF2A0A7A)),
    MusicMood("happy", "开心", "轻快 开心", listOf(0xFFFF8A00, 0xFFFFCB3A, 0xFFB83A00)),
    MusicMood("ktv", "KTV 热唱", "KTV 热门", listOf(0xFFC81F9E, 0xFFFF7AB8, 0xFF4A0A6B)),
    MusicMood("chinese", "国风韵律", "国风 古风", listOf(0xFFD6283A, 0xFFF2A65A, 0xFF6E0F1E)),
)

internal fun moodQueue(results: List<MusicTrack>): List<MusicTrack> = results.distinctBy { it.id }

internal data class MiniSeekState(val enabled: Boolean, val progress: Float, val seekSeconds: Double?)

internal fun miniSeekState(positionSeconds: Double, durationSeconds: Double, dragProgress: Float? = null): MiniSeekState {
    val valid = durationSeconds.isFinite() && durationSeconds > 0.0
    if (!valid) return MiniSeekState(enabled = false, progress = 0f, seekSeconds = null)
    val progress = (dragProgress?.toDouble() ?: (positionSeconds / durationSeconds))
        .let { if (it.isFinite()) it else 0.0 }.coerceIn(0.0, 1.0)
    return MiniSeekState(enabled = true, progress = progress.toFloat(), seekSeconds = progress * durationSeconds)
}
