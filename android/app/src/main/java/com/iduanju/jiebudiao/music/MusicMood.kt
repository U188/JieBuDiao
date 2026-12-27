package com.iduanju.jiebudiao.music

/** Curated search-led listening scenes. These are search terms, not provider mood recommendations. */
internal data class MusicMood(val id: String, val title: String, val keyword: String, val colors: List<Long>)

internal val curatedMusicMoods = listOf(
    MusicMood("focus", "专注", "纯音乐 专注", listOf(0xFF476963, 0xFF718E7C, 0xFF1E403D)),
    MusicMood("emo", "深夜 EMO", "深夜 伤感", listOf(0xFF393C57, 0xFF656281, 0xFF28263C)),
    MusicMood("drive", "驾车", "车载 节奏", listOf(0xFF38546B, 0xFF728797, 0xFF263748)),
    MusicMood("heal", "治愈", "治愈 轻柔", listOf(0xFF4C6A50, 0xFF829578, 0xFF354A3A)),
    MusicMood("chill", "Chill", "Chill R&B", listOf(0xFF584764, 0xFF867592, 0xFF39314D)),
    MusicMood("sport", "运动燃脂", "运动 燃", listOf(0xFF90442A, 0xFFB37447, 0xFF612819)),
    MusicMood("nostalgic", "怀旧经典", "经典 老歌", listOf(0xFF89643E, 0xFFAB835B, 0xFF634129)),
    MusicMood("sleep", "助眠", "助眠 轻音乐", listOf(0xFF464362, 0xFF6D708F, 0xFF343047)),
    MusicMood("rain", "雨天", "雨天 民谣", listOf(0xFF325C6A, 0xFF678A95, 0xFF234352)),
    MusicMood("electronic", "电子派对", "电音 节奏", listOf(0xFF594E75, 0xFF8877A2, 0xFF413B5E)),
    MusicMood("happy", "开心", "轻快 开心", listOf(0xFF94632A, 0xFFB58C4F, 0xFF664820)),
    MusicMood("ktv", "KTV 热唱", "KTV 热门", listOf(0xFF814B3F, 0xFFA47265, 0xFF56322B)),
    MusicMood("chinese", "国风韵律", "国风 古风", listOf(0xFF7D3B2C, 0xFF9A654B, 0xFF512C23)),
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
