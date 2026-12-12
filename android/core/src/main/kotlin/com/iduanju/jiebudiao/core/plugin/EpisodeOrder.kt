package com.iduanju.jiebudiao.core.plugin

/**
 * 集数顺序解析与乱序纠正：从分集标题解析 (集数, 上中下) 排序键，仅当列表被判定为
 * 「编号集列表且确已乱序」时才重排，其余情况原样透传。
 *
 * 纯函数、零副作用、零网络请求，不触碰插件调用的时间与请求数预算。
 * 解析口径与夸克插件 episodeSortKey 对齐，宿主侧额外防御大小段残留的小数误读；
 * 门控模式沿用 core 侧 SeasonParser 的纯 object + explicit 判定思路：
 * 证据不足（解析率不够高）或已单调时一律不动作，零误伤优先。
 *
 * 已知边界（继承夸克，不处理）：H264/x265 编码段、八位日期段、中文数字集数、
 * 第X回写法。中文数字解析为无键，只会拉低解析率走向透传，落在安全侧。
 */
object EpisodeOrder {

    /** 集数排序键：num 为集数（季折算后），part 为上/中/下分段序。 */
    data class Key(val num: Int, val part: Int)

    /**
     * 可解析比例门槛 80%：只有绝大多数标题都能解析出集数，才证明该线路确为
     * 编号集列表，此时重排才有依据；比例不足说明多半是电影/合集/特别篇混排，
     * 透传原序。判定用整数运算 parseable*5 >= total*4，避免浮点表示边界
     * （如 4/5 与 0.8 的舍入差异）导致临界列表判定漂移。
     */
    const val MIN_PARSEABLE_RATIO: Double = 0.8

    /** 门槛比例分子（4/5 = 80%），与 [MIN_PARSEABLE_RATIO] 同义，整数判定用。 */
    private const val MIN_PARSEABLE_RATIO_NUMERATOR: Int = 4

    /** 门槛比例分母（4/5 = 80%），与 [MIN_PARSEABLE_RATIO] 同义，整数判定用。 */
    private const val MIN_PARSEABLE_RATIO_DENOMINATOR: Int = 5

    /** 上集分段序。 */
    private const val PART_UP: Int = 0

    /** 中集与无分段标记的分段序（同集数时二者同键，靠原下标保序）。 */
    private const val PART_MIDDLE: Int = 1

    /** 下集分段序。 */
    private const val PART_DOWN: Int = 2

    /**
     * 季折算步长：num = (季-1)*步长 + 集。S01 与纯数字集数同序混排
     * （S01E162 排在 156 与 164 之间），S02 起整季排在 S01/纯数字之后，
     * S00 特别篇整季排在最前。步长取 100000 远大于单季集数上限，不会串季。
     */
    private const val SEASON_STRIDE: Long = 100000L

    /** 四位年份段范围：命中即跳过，不当集数。 */
    private val YEAR_RANGE: IntRange = 1900..2099

    /** p/P 后缀的分辨率高度段：命中即跳过，不当集数。 */
    private val RESOLUTION_HEIGHTS: Set<Int> = setOf(360, 480, 720, 1080, 1440, 2160, 4320)

    /** k/K 后缀的 K 制段（2K/4K/8K）：命中即跳过，不当集数。 */
    private val K_VALUES: Set<Int> = setOf(2, 4, 8)

    /** 大小单位字母：数字段后紧跟即视为大小段残留，跳过。 */
    private val SIZE_UNIT_LETTERS: Set<Char> = setOf('G', 'M', 'K')

    /**
     * 剥离用扩展名清单（24 项），与夸克 STRIP_EXT_RE 原样一致：
     * 含 MP4/M3U8 等带数字词，否则无集数文件会被扩展名里的数字误判为集数。
     * 仅供剥离判定，不扩任何 format 白名单。
     */
    private val EXT_WORDS: List<String> = listOf(
        "mp4", "mkv", "ts", "m2ts", "iso", "rmvb", "rm", "avi", "mov", "mpeg", "mpg", "wmv",
        "3gp", "asf", "m4v", "flv", "vob", "strm", "tp", "f4v", "webm", "ogv", "m3u8", "mpd",
    )

    /** 尾部大小段：如 1.0G、700M、512KB。 */
    private val SIZE_SEGMENT_RE: Regex = Regex("""^\d+(\.\d+)?[GMK]B?$""", RegexOption.IGNORE_CASE)

    /** 尾部带点扩展名：其他插件可能传原始文件名，同样剥离。 */
    private val DOTTED_EXT_RE: Regex =
        Regex("""\.(${EXT_WORDS.joinToString("|")})$""", RegexOption.IGNORE_CASE)

    /** 上集标记：(上)/（上）/上集。 */
    private val PART_UP_RE: Regex = Regex("""[\(（]上[\)）]|上集""")

    /** 下集标记：(下)/（下）/下集。 */
    private val PART_DOWN_RE: Regex = Regex("""[\(（]下[\)）]|下集""")

    /** 中集标记：(中)/（中）/中集；与无标记同键，仅为口径显式化。 */
    private val PART_MIDDLE_RE: Regex = Regex("""[\(（]中[\)）]|中集""")

    /** SxxExx 季集写法（优先级最高）。 */
    private val SEASON_EPISODE_RE: Regex = Regex("""S(\d+)E(\d+)""", RegexOption.IGNORE_CASE)

    /** 第N集/第N话写法。 */
    private val EPISODE_CN_RE: Regex = Regex("""第\s*(\d+)\s*[集话]""")

    /** EP/E + 数字写法；词边界避免把 2024E05 的 E 当标记（该例由数字段兜底）。 */
    private val EPISODE_EN_RE: Regex = Regex("""\b(?:EP|E)\s*(\d+)""", RegexOption.IGNORE_CASE)

    /** 独立数字段扫描。 */
    private val DIGITS_RE: Regex = Regex("""\d+""")

    /**
     * 从标题解析集数排序键；无集数返回 null。
     *
     * 先反复剥尾部「 · 段」装饰（大小段与扩展名大写词，夸克 episodeLabel 的
     * 拼接产物），再剥尾部带点扩展名（原始文件名），避免装饰里的数字被误读。
     * 集数按优先级命中即停：SxxExx > 第N集/话 > EP/E+N > 首个合格独立数字段。
     */
    fun parseKey(title: String?): Key? {
        val raw = title?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val base = stripTrailingDecorations(raw)
        if (base.isEmpty()) return null
        val num = numOf(base) ?: return null
        return Key(num, partOf(base))
    }

    /**
     * 仅当列表确为乱序的编号集列表时才按集数重排，否则原样透传 [items]。
     *
     * 触发条件（全部满足才排序）：条数 >= 2；可解析比例 >= 80%（整数运算判定）；
     * 可解析子序列按 (num, part) 字典序非单调非递减。无键条目不参与单调判定，
     * 如 [无键, 1..9] 按已单调透传，零误伤取向。
     *
     * 排序为稳定排序：有键在前按 num、part 升序，无键置后彼此保原序
     * （part 不参与无键间比较），末位以原下标兜底，不依赖引擎排序稳定性。
     */
    fun <T> sortedIfDisordered(items: List<T>, titleOf: (T) -> String?): List<T> {
        val total = items.size
        if (total < 2) return items
        val keys = items.map { parseKey(titleOf(it)) }
        val parseable = keys.count { it != null }
        // 整数运算判定解析率 >= 80%，避免浮点边界。
        if (parseable.toLong() * MIN_PARSEABLE_RATIO_DENOMINATOR <
            total.toLong() * MIN_PARSEABLE_RATIO_NUMERATOR
        ) {
            return items
        }
        if (!isDisordered(keys)) return items
        return items.indices
            .sortedWith { a, b -> compareKeys(keys[a], a, keys[b], b) }
            .map { items[it] }
    }

    /** 可解析子序列是否非单调非递减（无键跳过，不参与判定）。 */
    private fun isDisordered(keys: List<Key?>): Boolean {
        var previous: Key? = null
        for (key in keys) {
            if (key == null) continue
            val prev = previous
            if (prev != null &&
                (key.num < prev.num || (key.num == prev.num && key.part < prev.part))
            ) {
                return true
            }
            previous = key
        }
        return false
    }

    /** 排序比较：无键置后且彼此保原序；有键按 num、part 升序，原下标兜底。 */
    private fun compareKeys(a: Key?, aIndex: Int, b: Key?, bIndex: Int): Int {
        if (a == null && b == null) return aIndex.compareTo(bIndex)
        if (a == null) return 1
        if (b == null) return -1
        if (a.num != b.num) return a.num.compareTo(b.num)
        if (a.part != b.part) return a.part.compareTo(b.part)
        return aIndex.compareTo(bIndex)
    }

    /**
     * 反复剥尾部装饰：先剥「 · 段」（段为大小或扩展名词），再剥带点扩展名，
     * 交替进行直到无变化，覆盖「05.mkv · 1.0G · MKV」这类叠加装饰。
     */
    private fun stripTrailingDecorations(raw: String): String {
        var base = raw
        while (true) {
            var changed = false
            while (true) {
                val dotIndex = base.lastIndexOf('·')
                if (dotIndex < 0) break
                val segment = base.substring(dotIndex + 1).trim()
                val strippable = segment.isEmpty() ||
                    SIZE_SEGMENT_RE.matches(segment) ||
                    segment.uppercase() in EXT_WORDS_UPPER
                if (!strippable) break
                base = base.substring(0, dotIndex).trimEnd()
                changed = true
            }
            val extMatch = DOTTED_EXT_RE.find(base)
            if (extMatch != null) {
                base = base.substring(0, extMatch.range.first).trimEnd()
                changed = true
            }
            if (!changed) break
        }
        return base
    }

    /** 扩展名大写词集合：尾部「 · 段」的扩展名段按大写词比对（大小写不敏感）。 */
    private val EXT_WORDS_UPPER: Set<String> = EXT_WORDS.map { it.uppercase() }.toSet()

    /** 分段序：按上、下、中顺序 else-if 判定，中集与无标记同为中键。 */
    private fun partOf(base: String): Int = when {
        PART_UP_RE.containsMatchIn(base) -> PART_UP
        PART_DOWN_RE.containsMatchIn(base) -> PART_DOWN
        PART_MIDDLE_RE.containsMatchIn(base) -> PART_MIDDLE
        else -> PART_MIDDLE
    }

    /** 集数解析：优先级命中即停，无集数返回 null。 */
    private fun numOf(base: String): Int? {
        SEASON_EPISODE_RE.find(base)?.let { m ->
            val season = m.groupValues[1].toLongOrNull()
            val episode = m.groupValues[2].toLongOrNull()
            if (season != null && episode != null) {
                // (季-1)*步长+集：S01 与纯数字同序混排，S00 整季最前。
                return ((season - 1) * SEASON_STRIDE + episode)
                    .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            }
        }
        EPISODE_CN_RE.find(base)?.let { m ->
            m.groupValues[1].toLongOrNull()?.let { return clampToInt(it) }
        }
        EPISODE_EN_RE.find(base)?.let { m ->
            m.groupValues[1].toLongOrNull()?.let { return clampToInt(it) }
        }
        return firstQualifiedNumber(base)
    }

    /**
     * 首个合格独立数字段：跳过年份、分辨率、K 制段；
     * 宿主额外跳过大小小数头（段后紧跟「.数字」且小数后带 G/M/K 单位，
     * 如 1.0G 的 1）、大小小数尾（段前紧跟「.」且该点为大小小数点，
     * 如 1.0G 的 0）与大小段残留（段后紧跟 G/M/K 单位字母），防 1.0G
     * 之类被误读为集数。小数头尾均限定带单位：剧名.05、EP.05 这类
     * 点分隔集数段前虽为「.」，该点并非大小小数点，05 须保留为集数；
     * 2024E05.2160p 的 .2160p 是分辨率段而非小数尾，05 亦须保留。
     * 不跳过段前紧跟 ASCII 字母的段，否则 2024E05 的 05 会被误杀。
     */
    private fun firstQualifiedNumber(base: String): Int? {
        for (m in DIGITS_RE.findAll(base)) {
            val segment = m.value
            val value = segment.toLongOrNull() ?: continue
            if (value > Int.MAX_VALUE) continue
            val start = m.range.first
            val end = m.range.last + 1
            val before: Char? = if (start > 0) base[start - 1] else null
            val after: Char? = if (end < base.length) base[end] else null
            val afterNext: Char? = if (end + 1 < base.length) base[end + 1] else null
            if (segment.length == 4 && value.toInt() in YEAR_RANGE) continue
            if ((after == 'p' || after == 'P') && value.toInt() in RESOLUTION_HEIGHTS) continue
            if ((after == 'k' || after == 'K') && value.toInt() in K_VALUES) continue
            if (before == '.' && isSizeDecimalHead(base, start - 1)) continue
            if (after == '.' && afterNext != null && afterNext in '0'..'9' &&
                isSizeDecimalHead(base, end)
            ) continue
            if (after != null && after.uppercaseChar() in SIZE_UNIT_LETTERS) continue
            return value.toInt()
        }
        return null
    }

    /**
     * 段后「.数字」是否为大小小数：小数位数字串之后紧跟 G/M/K 单位字母
     * 才算 1.0G 型大小残留；.2160p 这类分辨率段不算，段头集数保留。
     * [dotIndex] 为小数点下标（即数字段的结束下标）。
     */
    private fun isSizeDecimalHead(base: String, dotIndex: Int): Boolean {
        var i = dotIndex + 1
        while (i < base.length && base[i] in '0'..'9') i++
        return i < base.length && base[i].uppercaseChar() in SIZE_UNIT_LETTERS
    }

    /** 超大集数钳制到 Int 范围，避免溢出回绕破坏顺序。 */
    private fun clampToInt(value: Long): Int =
        value.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
}
