package com.iduanju.jiebudiao.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.iduanju.jiebudiao.IdjApp
import org.json.JSONObject

internal val bundledSkins by lazy {
    val path = "appearance/skins.json"
    val input = SkinRegistry::class.java.getResourceAsStream("/$path") ?: IdjApp.instance.assets.open(path)
    SkinRegistry(input.bufferedReader().use { it.readText() })
}

internal class SkinRegistry(json: String) {
    val defaultId: String
    val definitions: List<SkinDefinition>
    private val catalog: Map<String, SkinDefinition>
    val original: SkinDefinition get() = catalog.getValue("original")

    init {
        val root = JSONObject(json)
        require(root.get("schemaVersion") == 2) { "不支持的皮肤 schemaVersion" }
        defaultId = root.label("defaultId", "skins")
        val entries = root.getJSONArray("definitions")
        catalog = buildMap {
            repeat(entries.length()) { index ->
                val path = "definitions[$index]"
                val entry = requireNotNull(entries.optJSONObject(index)) { "$path: 需要皮肤定义" }
                val skin = parseSkinDefinition(entry, path)
                require(skin.id !in this) { "$path.id: 重复的皮肤 ID: ${skin.id}" }
                put(skin.id, skin)
            }
        }
        for (id in listOf("original", "palette", defaultId)) require(id in catalog) { "未注册皮肤: $id" }
        definitions = catalog.values.toList()
    }

    fun resolve(id: String?): SkinDefinition = catalog[id ?: defaultId] ?: original
}

internal val skinIdPattern = Regex("[a-z][a-z0-9_-]*")

internal fun parseSkinDefinition(entry: JSONObject, path: String = "skin"): SkinDefinition {
    val id = entry.label("id", path)
    require(id.matches(skinIdPattern)) { "$path.id: 无效的皮肤 ID: $id" }
    val version = entry.opt("version")
    require(version is Int && version > 0) { "$id.version: 需要正整数" }
    val assets = if (entry.has("assets")) entry.group("assets", id) else null
    val saturation = assets?.opt("profileArtSaturation") ?: 1
    require(saturation is Number && saturation.toFloat().isFinite() && saturation.toFloat() >= 0f) {
        "$id.assets.profileArtSaturation: 无效饱和度"
    }
    val glass = entry.group("glass", id)
    val liquid = glass.opt("liquid")
    require(liquid is Boolean) { "$id.glass.liquid: 需要布尔值" }
    val strength = glass.opt("strength")
    require(strength is Number && strength.toDouble() in 0.0..1.0) { "$id.glass.strength: 通透度应在 0 到 1 之间" }
    val light = BranchInput(entry, id, "light")
    val dark = BranchInput(entry, id, "dark")
    val author = if (entry.has("author")) entry.label("author", id) else null
    return SkinDefinition(id, version, entry.label("name", id), entry.label("description", id),
        entry.optString("badge"), saturation.toFloat(), liquid, strength.toFloat(), light.resolve(dark), dark.resolve(light), author)
}

@Immutable
internal class SkinDefinition(
    val id: String, val version: Int, val name: String, val description: String, val badge: String,
    val artSaturation: Float, val liquidGlass: Boolean, val glassStrength: Float,
    private val light: SkinBranch, private val dark: SkinBranch, val author: String?,
) {
    fun branch(night: Boolean) = if (night) dark else light
}

@Immutable
internal class SkinBranch(
    val base: IdjColors, val legacy: IdjColors, accents: Map<String, Map<String, Color>>,
    scopes: Map<String, Map<String, Color>>,
) {
    val dock = scopes["dock"]?.let {
        val selected = it.getValue("selected")
        base.copy(dockSelection = selected, accent = it.getValue("onSelected"), onAccent = selected,
            secondary = it["inactive"] ?: base.secondary, overlayColors = base)
    } ?: base
    private val film = accents["video"].orEmpty()
    private val detail = scopes["videoDetail"].orEmpty()
    private val filmInk = film["primary"] ?: base.accent
    private val marker = film["marker"] ?: base.accent
    val signal = film["detail"] ?: base.accent
    private val tint = film["detail"]?.let { lerp(base.surface, it, .1f) }
    val tagFill = film["tag"] ?: tint
    val tagInk = film["onTag"] ?: signal
    val rankWash = base.mediaBase.copy(alpha = .72f)
    val ticketStub = tint?.copy(alpha = .7f) ?: base.selectionFill.copy(alpha = .6f)
    private val hasHeroGradient = "hero" in film || "hero2" in film
    val hero = film["hero"] ?: base.selectionFill
    val heroEnd = film["hero2"] ?: base.surface
    val heroInk = film["heroInk"] ?: base.text
    val heroMuted = film["heroMuted"] ?: base.secondary
    private val header = scopes["videoHeader"]
    val headerBrush = header?.let { Brush.horizontalGradient(0f to heroEnd, .58f to hero, 1f to lerp(hero, marker, .4f)) }
    val headerColors = header?.let {
        base.copy(text = heroInk, secondary = heroMuted, card = it.getValue("control"),
            cardBorder = heroInk.copy(alpha = .2f), accent = heroEnd, accentSoft = it.getValue("indicator"))
    } ?: base
    val headerMarker = header?.get("indicator") ?: base.accentWarm
    val sampleBrush = headerBrush ?: Brush.linearGradient(listOf(hero, heroEnd))
    val tabIndicator = header?.get("indicator") ?: base.accent
    val posterShadow = header?.get("shadow") ?: if (base.dark) Color.Black else Color(0xFF203C55)
    val posterPlaceholder = if (header == null) hero else base.placeholder
    val detailHero = if (header == null) hero else lerp(base.surface, filmInk, if (base.dark) .16f else .10f)
    val detailHeroEnd = if (header == null) heroEnd else base.surface
    val detailWash = detailHero.takeIf { header != null || hasHeroGradient }
    val ticket = when {
        "ticketStart" in film || "ticketEnd" in film -> Brush.linearGradient(
            .25f to (film["ticketStart"] ?: base.surface),
            1f to (film["ticketEnd"] ?: hero),
        )
        film["tag"] != null -> Brush.horizontalGradient(.25f to base.surface, 1f to base.selectionFill.copy(.32f).compositeOver(base.surface))
        header != null -> Brush.horizontalGradient(.3f to base.surface, 1f to base.selectionFill)
        hasHeroGradient -> Brush.linearGradient(.25f to base.surface, 1f to hero)
        else -> SolidColor(base.glass)
    }
    val detailPencil = detail["pencil"] ?: film["marker"] ?: signal
    val detailStamp = detail["stamp"] ?: signal
    private val shuttle = scopes["shuttle"].orEmpty()
    val speedTick = shuttle["tick"] ?: detailPencil
    val shuttleActive = shuttle["active"] ?: filmInk
    val shuttleProgress = shuttle["progress"] ?: lerp(filmInk, base.mediaInk, .45f)
    val filmEdge = film["primary"]?.let { lerp(base.surface, it, .18f) } ?: base.hairline

    private val record = accents["music"].orEmpty()
    private val recordInk = record["primary"] ?: base.accent
    private val daily = scopes["musicDaily"].orEmpty()
    val dailyLabel = daily["label"] ?: recordInk
    val dailyCover = Brush.linearGradient(listOf(
        daily["start"] ?: lerp(recordInk, base.mediaBase, if (base.dark) .46f else .08f),
        daily["end"] ?: lerp(recordInk, base.mediaBase, .72f),
    ))
    val tapeInk = (record["library"] ?: record["primary"])?.let { lerp(it, base.mediaBase, if (base.dark) .76f else .56f) }
    val tapeMarker = record["tapeMarker"] ?: base.mediaInk
    val sleeve = SleeveStyle(base, record, scopes["musicSleeve"])
    val channel = record["channel"] ?: base.accent
    val channelStart = record["channel"] ?: record["detail"] ?: base.accent

    private val sport = accents["sports"].orEmpty()
    val sportsDetail = sport["detail"] ?: base.accent
    val sportsIndicator = sport["indicator"] ?: base.liveDot
    val sportsPhase = sport["phase"] ?: base.mediaInk
    private val arenaTint = sport["tint"]?.let { lerp(base.surface, it, if (base.dark) .18f else .10f) }
    val sportsField = Color.Black.copy(alpha = .22f).compositeOver(sport["field"] ?: Color(0xFF102439))
    val sportsAction = sport["action"] ?: base.mediaInk
    val sportsActionInk = sport["actionInk"] ?: Color(0xFF223648)
    private val arena = scopes["sportsArena"]
    val arenaShadow = arena?.get("shadow") ?: sport["shadow"] ?: arenaTint?.let { lerp(it, sportsDetail, .28f) } ?: Color(0xFF1B3C60)
    val arenaImageAlpha = if (arena == null) .72f else .43f
    val arenaLight = arena?.let {
        val edge = it.getValue("edge")
        Brush.linearGradient(0f to edge, .32f to Color.Transparent, .52f to it.getValue("shade"), .82f to Color.Transparent, 1f to edge)
    }
    val arenaButton = base.copy(accent = sportsAction, onAccent = sportsActionInk, overlayColors = base)

    private val books = accents["novel"].orEmpty()
    val bookCover = BookCoverStyle(base, books, scopes["novelCover"])
    val bookmark = books["tab"] ?: base.selectionFill
    val bookmarkInk = books["onTab"] ?: books["detail"] ?: base.accent

    private val spoken = accents["audio"].orEmpty()
    val audioDetail = spoken["detail"] ?: base.accent
    val audioShelf = AudioShelfStyle(base, spoken, scopes["audioHeader"])
    val directoryInk = spoken["detail"] ?: base.secondary

    private val mine = accents["mine"].orEmpty()
    val profileHero = ProfileHeroStyle(mine, scopes["profileHero"])
    val profileIllustration = Brush.linearGradient(listOf(base.surface, mine["sea"] ?: base.hairline))
    val profileSceneShade = mine["primary"]?.let { Brush.verticalGradient(listOf(Color.Transparent, it.copy(alpha = .36f))) }
    val historyMarker = mine["detail"] ?: detailPencil
    val historyFrame = scopes["history"]?.get("frame") ?: mine["detail"] ?: base.accent
    val jade = mine["primary"] ?: base.secondary
    val clay = mine["detail"] ?: base.secondary
    val iris = mine["iris"] ?: base.secondary
    val slate = mine["slate"] ?: base.secondary
    val spotlight = listOf(mine["sea"] ?: base.surface, mine["foam"] ?: base.hairline)
    val favorites = listOf(mine["shell"] ?: base.surface, mine["peach"] ?: base.surface)
    val spotInk = mine["spotInk"] ?: base.text
    val spotDetail = mine["spotDetail"] ?: base.secondary
    val favoriteInk = mine["favoriteInk"] ?: base.text
    val favoriteDetail = mine["favoriteDetail"] ?: base.secondary
}

private val requiredColors = setOf("bg", "surface", "surfaceSelected", "text", "secondary", "tertiary", "accent", "onAccent", "hairline", "tabbar")
private val branchColors = requiredColors + setOf("elevated", "placeholder", "ornamentGold", "success", "warning", "danger", "liveDot", "favorite")
private val surfaceFields = mapOf(
    "dock" to listOf("selected", "onSelected"),
    "videoHeader" to listOf("control", "indicator", "shadow"),
    "musicSleeve" to listOf("middle", "text", "secondary", "button", "onButton", "vinyl", "groove"),
    "novelCover" to listOf("start", "end", "text", "secondary", "button", "onButton", "frame"),
    "audioHeader" to listOf("middle", "end", "text", "secondary", "wave"),
    "sportsArena" to listOf("edge", "shade", "shadow"),
    "profileHero" to listOf("start", "middle", "bottom", "button", "onButton", "artTint"),
)

private class BranchInput(entry: JSONObject, id: String, mode: String) {
    private val dark = mode == "dark"
    private val path = "$id.$mode"
    private val branch = entry.group(mode, id)
    private val base = branch.colors(path, setOf("scopes", "contentAccents"))
    private val scopes = groups("scopes")
    private val legacy = scopes["legacy"]
    private val accents = groups("contentAccents")

    init {
        for (key in requiredColors) require(key in base) { "$path.$key: 缺少颜色" }
        for (key in base.keys) require(key in branchColors) { "$path.$key: 未知基础色" }
        for ((name, keys) in surfaceFields) {
            val surface = scopes[name] ?: continue
            for (key in keys) require(key in surface) { "$path.scopes.$name.$key: 缺少颜色" }
        }
        checkContrast("text", "bg", "surface", "surfaceSelected")
        checkContrast("secondary", "bg", "surface")
        checkContrast("tertiary", "bg", "surface")
        checkContrast("accent", "bg", "surface", "surfaceSelected")
        checkContrast("onAccent", "accent")
    }

    private fun checkContrast(foreground: String, vararg backgrounds: String) {
        for (background in backgrounds) {
            val fill = base.getValue(background).compositeOver(base.getValue("bg"))
            val ink = base.getValue(foreground).compositeOver(fill)
            val fillLevel = fill.luminance() + .05f
            val inkLevel = ink.luminance() + .05f
            require(maxOf(fillLevel, inkLevel) / minOf(fillLevel, inkLevel) >= 4.5f) {
                "$path.$foreground / $path.$background: 文字对比度低于 4.5:1"
            }
        }
    }

    private fun groups(key: String): Map<String, Map<String, Color>> {
        if (!branch.has(key)) return emptyMap()
        val group = branch.group(key, path)
        return group.keys().asSequence().associateWith { group.group(it, "$path.$key").colors("$path.$key.$it") }
    }

    fun resolve(other: BranchInput): SkinBranch {
        val common = colors(base, other.base.getValue("accent"), false)
        val old = legacy?.let {
            colors(base.filterKeys { key -> key in requiredColors } + it, other.legacy?.get("accent") ?: other.base.getValue("accent"), true)
        }
        return SkinBranch(common, old ?: common, accents, scopes)
    }

    private fun colors(values: Map<String, Color>, inverse: Color, legacy: Boolean): IdjColors {
        fun tone(light: Long, night: Long) = Color(if (dark) night else light)
        val accent = values.getValue("accent")
        val selection = values.getValue("surfaceSelected")
        val surface = values.getValue("surface")
        val tabbar = values.getValue("tabbar")
        return IdjColors(
            dark = dark, bg = values.getValue("bg"), surface = surface, elevated = values["elevated"] ?: surface,
            text = values.getValue("text"), secondary = values.getValue("secondary"), tertiary = values.getValue("tertiary"),
            accent = accent, onAccent = values.getValue("onAccent"), inversePrimary = inverse,
            selectionFill = selection, hairline = values.getValue("hairline"), placeholder = values["placeholder"] ?: selection,
            tabbar = tabbar, miniSurface = if (legacy) tabbar.copy(alpha = .84f) else tabbar,
            dockSelection = if (legacy) Color.Transparent else selection,
            ornamentGold = values["ornamentGold"] ?: if (legacy) tone(0xFFC5A06A, 0xFFCDA871) else tone(0xFF8AA9BE, 0xFF7096AE),
            success = values["success"] ?: if (legacy) tone(0xFF366849, 0xFF91C9A0) else tone(0xFF306A59, 0xFF8FCEB5),
            warning = values["warning"] ?: tone(0xFF875F1C, 0xFFE9B975),
            danger = values["danger"] ?: if (legacy) tone(0xFFAA372D, 0xFFFF8A7B) else tone(0xFFAC404A, 0xFFFFA1A5),
            liveDot = values["liveDot"] ?: tone(0xFFD85C52, 0xFFFF8A7B),
            favorite = values["favorite"] ?: if (legacy) tone(0xFFAD4146, 0xFFF69B9E) else accent,
        )
    }
}

private fun JSONObject.group(field: String, path: String): JSONObject =
    requireNotNull(optJSONObject(field)) { "$path.$field: 需要对象" }

private fun JSONObject.label(field: String, path: String): String {
    val value = opt(field)
    require(value is String && value.isNotBlank()) { "$path.$field: 不能为空" }
    return value
}

private val hex = Regex("#[0-9a-fA-F]{6}")
private val rgba = Regex("""rgba\(\s*(\d{1,3}),\s*(\d{1,3}),\s*(\d{1,3}),\s*(0?\.\d+|0|1)\s*\)""")

private fun JSONObject.colors(path: String, skip: Set<String> = emptySet()) =
    keys().asSequence().filterNot { it in skip }.associateWith { key ->
        val value = label(key, path)
        if (hex.matches(value)) Color(0xFF000000 or value.drop(1).toLong(16)) else {
            val match = requireNotNull(rgba.matchEntire(value)) { "$path.$key: 无效颜色" }
            val channels = match.groupValues.drop(1).map(String::toFloat)
            require(channels.take(3).all { it <= 255f }) { "$path.$key: 无效颜色" }
            Color(channels[0] / 255f, channels[1] / 255f, channels[2] / 255f, channels[3])
        }
    }
