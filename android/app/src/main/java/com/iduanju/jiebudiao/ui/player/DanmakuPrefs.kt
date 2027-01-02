package com.iduanju.jiebudiao.ui.player

import android.content.Context
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.hongguo.HGCommentSign
import com.iduanju.jiebudiao.core.hongguo.HGDanmakuClient
import kotlin.math.roundToInt

/** Persisted reactive danmaku settings (stored in SharedPreferences("idj") under `stv.danmaku.*`). */
object DanmakuPrefs {
    private const val PREF_NAME = "idj"
    private const val KEY_AREA_LEVEL = "stv.danmaku.areaLevel"
    private const val KEY_OPACITY = "stv.danmaku.opacity"
    private const val KEY_FONT_SCALE = "stv.danmaku.fontScale"
    private const val KEY_SPEED_LEVEL = "stv.danmaku.speedLevel"
    private const val KEY_SPEED_KEY = "stv.danmaku.speedKey"
    private const val KEY_AVOID_SUBTITLE = "stv.danmaku.avoidSubtitle"
    private const val KEY_BLOCK_COLOR = "stv.danmaku.blockColor"
    private const val KEY_MERGE_DUPLICATES = "stv.danmaku.mergeDuplicates"
    private const val KEY_LIKES_PRIORITY = "stv.danmaku.likesPriority"
    private const val KEY_BLOCK_WORDS = "stv.danmaku.blockWords"

    const val DEFAULT_AREA_LEVEL = 1
    const val DEFAULT_OPACITY = 0.85f
    const val DEFAULT_FONT_SCALE = 1.0f
    const val DEFAULT_SPEED_LEVEL = 3
    const val DEFAULT_AVOID_SUBTITLE = true
    const val DEFAULT_BLOCK_COLOR = false
    const val DEFAULT_MERGE_DUPLICATES = true
    const val DEFAULT_LIKES_PRIORITY = true
    const val BASE_FONT_SP = 16f
    const val MIN_FONT_SCALE = 0.60f
    const val MAX_FONT_SCALE = 2.50f

    val AREA_STEPS = listOf("1/4", "1/3", "半屏", "3/4", "全屏")
    val AREA_LABELS = listOf("1/4屏", "1/3屏", "半屏", "3/4屏", "全屏")
    val AREA_FRACTIONS = listOf(0.25f, 0.34f, 0.50f, 0.75f, 1.0f)

    val FONT_PRESETS: List<Pair<String, Float>> = listOf(
        "小" to 0.80f,
        "标准" to 1.00f,
        "大" to 1.30f,
        "特大" to 1.65f,
        "超大" to 2.00f,
        "巨幕" to 2.50f,
    )
    val TV_FONT_PRESETS: List<Pair<String, Float>> = listOf(
        "较小 · 13sp" to 0.80f,
        "标准 · 16sp" to 1.00f,
        "偏大 · 21sp" to 1.30f,
        "大号 · 26sp" to 1.65f,
        "超大 · 32sp" to 2.00f,
        "客厅大屏 · 36sp" to 2.25f,
        "巨幕 · 40sp" to 2.50f,
    )

    val SPEED_KEYS = listOf("ultraSlow", "verySlow", "slow", "medium", "fast", "veryFast", "turbo")
    val SPEED_LABELS = listOf("超慢", "极慢", "较慢", "适中", "较快", "极快", "飞速")
    val SPEED_DURATIONS = listOf(16.0, 12.5, 10.5, 8.5, 6.5, 5.0, 3.8)
    val SPEED_DURATION_LABELS = listOf("16s", "12.5s", "10.5s", "8.5s", "6.5s", "5s", "3.8s")

    private val sp by lazy { IdjApp.instance.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }

    private fun parseBlockWords(raw: String?): List<String> =
        raw.orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    private fun loadSavedSpeedLevel(): Int {
        val savedKey = sp.getString(KEY_SPEED_KEY, null)
        if (!savedKey.isNullOrEmpty()) {
            val idx = SPEED_KEYS.indexOf(savedKey)
            if (idx >= 0) return idx
        }
        if (sp.contains(KEY_SPEED_LEVEL)) {
            // Migrate legacy 5-step index (0..4: 极慢..极快) into 7-step index (1..5) so saved user speeds never shift.
            return (sp.getInt(KEY_SPEED_LEVEL, 2).coerceIn(0, 4) + 1).coerceIn(0, SPEED_LABELS.lastIndex)
        }
        return DEFAULT_SPEED_LEVEL
    }

    private fun savedArea() = sp.getInt(KEY_AREA_LEVEL, DEFAULT_AREA_LEVEL).coerceIn(0, 4)
    private fun savedOpacity() = sp.getFloat(KEY_OPACITY, DEFAULT_OPACITY).coerceIn(0.20f, 1.0f)
    private fun savedFontScale() = sp.getFloat(KEY_FONT_SCALE, DEFAULT_FONT_SCALE).coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
    private val areaLevelState by lazy { mutableIntStateOf(savedArea()) }
    private val opacityState by lazy { mutableFloatStateOf(savedOpacity()) }
    private val fontScaleState by lazy { mutableFloatStateOf(savedFontScale()) }
    private val speedLevelState by lazy {
        mutableIntStateOf(loadSavedSpeedLevel())
    }
    private val avoidSubtitleState by lazy {
        mutableStateOf(sp.getBoolean(KEY_AVOID_SUBTITLE, DEFAULT_AVOID_SUBTITLE))
    }
    private val blockColorState by lazy {
        mutableStateOf(sp.getBoolean(KEY_BLOCK_COLOR, DEFAULT_BLOCK_COLOR))
    }
    private val mergeDuplicatesState by lazy {
        mutableStateOf(sp.getBoolean(KEY_MERGE_DUPLICATES, DEFAULT_MERGE_DUPLICATES))
    }
    private val likesPriorityState by lazy {
        mutableStateOf(sp.getBoolean(KEY_LIKES_PRIORITY, DEFAULT_LIKES_PRIORITY))
    }
    private val blockWordsState by lazy {
        mutableStateOf(parseBlockWords(sp.getString(KEY_BLOCK_WORDS, null)))
    }

    internal fun reloadFromPrefs() {
        areaLevelState.intValue = savedArea()
        opacityState.floatValue = savedOpacity()
        fontScaleState.floatValue = savedFontScale()
        speedLevelState.intValue = loadSavedSpeedLevel()
        avoidSubtitleState.value = sp.getBoolean(KEY_AVOID_SUBTITLE, DEFAULT_AVOID_SUBTITLE)
        blockColorState.value = sp.getBoolean(KEY_BLOCK_COLOR, DEFAULT_BLOCK_COLOR)
        mergeDuplicatesState.value = sp.getBoolean(KEY_MERGE_DUPLICATES, DEFAULT_MERGE_DUPLICATES)
        likesPriorityState.value = sp.getBoolean(KEY_LIKES_PRIORITY, DEFAULT_LIKES_PRIORITY)
        blockWordsState.value = parseBlockWords(sp.getString(KEY_BLOCK_WORDS, null))
    }

    var areaLevel: Int
        get() = areaLevelState.intValue
        set(value) {
            val v = value.coerceIn(0, 4)
            if (areaLevelState.intValue != v) {
                areaLevelState.intValue = v
                sp.edit().putInt(KEY_AREA_LEVEL, v).apply()
            }
        }

    var opacity: Float
        get() = opacityState.floatValue
        set(value) {
            previewOpacity(value)
            saveOpacity()
        }

    fun previewOpacity(value: Float) { opacityState.floatValue = value.coerceIn(.2f, 1f) }
    fun saveOpacity() {
        if (opacity != savedOpacity()) sp.edit().putFloat(KEY_OPACITY, opacity).apply()
    }

    var fontScale: Float
        get() = fontScaleState.floatValue
        set(value) {
            previewFontScale(value)
            saveFontScale()
        }

    fun previewFontScale(value: Float) { fontScaleState.floatValue = value.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE) }
    fun saveFontScale() {
        if (fontScale != savedFontScale()) sp.edit().putFloat(KEY_FONT_SCALE, fontScale).apply()
    }

    var speedLevel: Int
        get() = speedLevelState.intValue
        set(value) {
            val v = value.coerceIn(0, SPEED_LABELS.lastIndex)
            if (speedLevelState.intValue != v) {
                speedLevelState.intValue = v
                sp.edit()
                    .putString(KEY_SPEED_KEY, SPEED_KEYS[v])
                    .putInt(KEY_SPEED_LEVEL, (v - 1).coerceIn(0, 4))
                    .apply()
            }
        }

    var avoidSubtitle: Boolean
        get() = avoidSubtitleState.value
        set(value) {
            if (avoidSubtitleState.value != value) {
                avoidSubtitleState.value = value
                sp.edit().putBoolean(KEY_AVOID_SUBTITLE, value).apply()
            }
        }

    var blockColor: Boolean
        get() = blockColorState.value
        set(value) {
            if (blockColorState.value != value) {
                blockColorState.value = value
                sp.edit().putBoolean(KEY_BLOCK_COLOR, value).apply()
            }
        }

    var mergeDuplicates: Boolean
        get() = mergeDuplicatesState.value
        set(value) {
            if (mergeDuplicatesState.value != value) {
                mergeDuplicatesState.value = value
                sp.edit().putBoolean(KEY_MERGE_DUPLICATES, value).apply()
            }
        }

    var likesPriority: Boolean
        get() = likesPriorityState.value
        set(value) {
            if (likesPriorityState.value != value) {
                likesPriorityState.value = value
                sp.edit().putBoolean(KEY_LIKES_PRIORITY, value).apply()
            }
        }

    var blockWords: List<String>
        get() = blockWordsState.value
        set(value) {
            val normalized = value.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (blockWordsState.value != normalized) {
                blockWordsState.value = normalized
                sp.edit().putString(KEY_BLOCK_WORDS, normalized.joinToString("\n")).apply()
            }
        }

    val areaFraction: Float get() = AREA_FRACTIONS[areaLevel.coerceIn(0, 4)]
    val areaLabel: String get() = AREA_LABELS[areaLevel.coerceIn(0, 4)]
    val durationSec: Double get() = SPEED_DURATIONS[speedLevel.coerceIn(0, SPEED_DURATIONS.lastIndex)]
    val speedLabel: String get() = SPEED_LABELS[speedLevel.coerceIn(0, SPEED_LABELS.lastIndex)]
    val speedDurationLabel: String get() = SPEED_DURATION_LABELS[speedLevel.coerceIn(0, SPEED_DURATION_LABELS.lastIndex)]
    val fontSp: Float get() = BASE_FONT_SP * fontScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
    val fontPercent: Int get() = (fontScale.coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE) * 100f).roundToInt()

    fun summary(): String = "$areaLabel · ${fontSp.roundToInt()}sp · $speedLabel"

    fun addBlockWord(word: String): Boolean {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) return false
        if (blockWords.any { it.equals(trimmed, ignoreCase = true) }) return false
        blockWords = blockWords + trimmed
        return true
    }

    fun removeBlockWord(word: String) {
        blockWords = blockWords.filterNot { it == word }
    }

    fun resetDefaults() {
        areaLevelState.intValue = DEFAULT_AREA_LEVEL
        opacityState.floatValue = DEFAULT_OPACITY
        fontScaleState.floatValue = DEFAULT_FONT_SCALE
        speedLevelState.intValue = DEFAULT_SPEED_LEVEL
        avoidSubtitleState.value = DEFAULT_AVOID_SUBTITLE
        blockColorState.value = DEFAULT_BLOCK_COLOR
        mergeDuplicatesState.value = DEFAULT_MERGE_DUPLICATES
        likesPriorityState.value = DEFAULT_LIKES_PRIORITY
        blockWordsState.value = emptyList()
        sp.edit()
            .putInt(KEY_AREA_LEVEL, DEFAULT_AREA_LEVEL)
            .putFloat(KEY_OPACITY, DEFAULT_OPACITY)
            .putFloat(KEY_FONT_SCALE, DEFAULT_FONT_SCALE)
            .putString(KEY_SPEED_KEY, SPEED_KEYS[DEFAULT_SPEED_LEVEL])
            .putInt(KEY_SPEED_LEVEL, (DEFAULT_SPEED_LEVEL - 1).coerceIn(0, 4))
            .putBoolean(KEY_AVOID_SUBTITLE, DEFAULT_AVOID_SUBTITLE)
            .putBoolean(KEY_BLOCK_COLOR, DEFAULT_BLOCK_COLOR)
            .putBoolean(KEY_MERGE_DUPLICATES, DEFAULT_MERGE_DUPLICATES)
            .putBoolean(KEY_LIKES_PRIORITY, DEFAULT_LIKES_PRIORITY)
            .remove(KEY_BLOCK_WORDS)
            .apply()
    }

    val client by lazy {
        HGDanmakuClient {
            val a = sp.getString("stv.danmaku.did", null)
            val b = sp.getString("stv.danmaku.iid", null)
            if (a?.length == 19 && b?.length == 19) a to b
            else (HGCommentSign.newDeviceId() to HGCommentSign.newDeviceId()).also {
                sp.edit().putString("stv.danmaku.did", it.first).putString("stv.danmaku.iid", it.second).apply()
            }
        }
    }
}
