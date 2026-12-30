package com.iduanju.jiebudiao.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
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
                val entry = entries.getJSONObject(index)
                val id = entry.label("id", "definitions[$index]")
                require(id.matches(Regex("[a-z][a-z0-9_-]*")) && id !in this) { "无效或重复的皮肤 ID: $id" }
                val version = entry.opt("version")
                require(version is Int && version > 0) { "$id.version: 需要正整数" }
                val saturation = entry.optJSONObject("assets")?.opt("profileArtSaturation") ?: 1
                require(saturation is Number && saturation.toFloat().isFinite() && saturation.toFloat() >= 0f) {
                    "$id.assets.profileArtSaturation: 无效饱和度"
                }
                val glass = entry.getJSONObject("glass")
                val strength = glass.getDouble("strength").toFloat()
                require(strength in 0f..1f) { "$id.glass.strength: 通透度应在 0 到 1 之间" }
                val light = BranchInput(entry, id, "light")
                val dark = BranchInput(entry, id, "dark")
                put(id, SkinDefinition(id, version, entry.label("name", id), entry.label("description", id),
                    entry.optString("badge"), saturation.toFloat(), glass.getBoolean("liquid"), strength,
                    light.resolve(dark), dark.resolve(light)))
            }
        }
        for (id in listOf("original", "palette", defaultId)) require(id in catalog) { "未注册皮肤: $id" }
        definitions = catalog.values.toList()
    }

    fun resolve(id: String?): SkinDefinition = catalog[id ?: defaultId] ?: original
}

@Immutable
internal class SkinDefinition(
    val id: String, val version: Int, val name: String, val description: String, val badge: String,
    val artSaturation: Float, val liquidGlass: Boolean, val glassStrength: Float,
    private val light: SkinBranch, private val dark: SkinBranch,
) {
    fun branch(night: Boolean) = if (night) dark else light
}

@Immutable
internal class SkinBranch(
    val base: IdjColors, val legacy: IdjColors, accents: Map<String, Map<String, Color>>,
    scopes: Map<String, Map<String, Color>>,
) {
    private val film = accents["video"].orEmpty()
    private val detail = scopes["videoDetail"].orEmpty()
    val video = base.local(film)
    val legacyVideo = if (legacy === base) video else legacy.local(film)
    val marker = film["marker"] ?: base.accent
    val signal = film["detail"] ?: base.accent
    val tagFill = film["detail"]?.let { lerp(base.surface, it, .1f) }
    private val warmFill = tagFill?.copy(alpha = .7f)
    val ticketStub = warmFill ?: base.selectionFill.copy(alpha = .6f)
    val hero = film["hero"] ?: base.selectionFill
    val heroEnd = film["hero2"] ?: base.surface
    val heroInk = film["heroInk"] ?: base.text
    val heroMuted = film["heroMuted"] ?: base.secondary
    val ticket = if (film.isEmpty()) SolidColor(base.glass) else Brush.linearGradient(.25f to base.surface, 1f to hero)
    val detailPencil = detail["pencil"] ?: film["marker"] ?: signal
    val markerInk = detail["pencil"] ?: signal
    val hotLabelFill = warmFill ?: markerInk.copy(alpha = .12f)
    val detailStamp = detail["stamp"] ?: signal
    val detailFavorite = markerInk
    private val shuttle = scopes["shuttle"].orEmpty()
    val speedTick = shuttle["tick"] ?: detailPencil
    val shuttleActive = shuttle["active"] ?: video.accent
    val shuttleProgress = shuttle["progress"] ?: lerp(video.accent, base.mediaInk, .45f)
    val detailToned = film.isNotEmpty()
    val filmEdge = if (detailToned) lerp(base.surface, video.accent, .18f) else base.hairline

    private val record = accents["music"].orEmpty()
    val musicToned = record.isNotEmpty()
    val music = base.local(record)
    val musicLibrary = base.local(record, "library", tintSelection = true)
    val musicSearch = base.local(record, "search", tintSelection = true)
    val musicSettings = base.local(record, "settings", tintSelection = true)
    val musicEffects = base.local(record, "effects", tintSelection = true)
    val musicSleep = base.local(record, "sleep", tintSelection = true)
    val playerFavorite = scopes["musicPlayer"]?.get("favorite") ?: music.favorite
    private val daily = scopes["musicDaily"].orEmpty()
    val dailyLabel = daily["label"] ?: music.accent
    val dailyCover = Brush.linearGradient(listOf(
        daily["start"] ?: lerp(music.accent, base.mediaBase, if (base.dark) .46f else .08f),
        daily["end"] ?: lerp(music.accent, base.mediaBase, .72f),
    ))
    private val wash = record["wash"] ?: base.selectionFill
    val musicSearchField = if (!musicToned) musicSearch else musicSearch.copy(
        hairline = lerp(base.surface, musicSearch.accent, .32f), secondary = musicSearch.accent,
    )
    val tapeInk = if (musicToned) lerp(musicLibrary.accent, base.mediaBase, if (base.dark) .76f else .56f) else null
    val tapeMarker = record["tapeMarker"] ?: base.mediaInk
    val sleeve = if (record.isEmpty()) Brush.linearGradient(listOf(base.surface, wash.copy(.45f)))
        else Brush.linearGradient(listOf(lerp(base.surface, wash, .4f), wash))
    val blush = record["blush"] ?: Color.Transparent
    val petal = record["detail"] ?: base.secondary
    val channelStart = record["detail"] ?: base.accent
    val channel = record["channel"] ?: base.accent
    fun settingsCover(colors: IdjColors) = if (musicToned) Brush.linearGradient(
        0f to lerp(base.surface, colors.accent, if (base.dark) .18f else .12f),
        .66f to base.surface, 1f to colors.selectionFill,
    ) else Brush.horizontalGradient(listOf(base.selectionFill, base.surface))

    private val sport = accents["sports"].orEmpty()
    val sports = if ("primary" in sport) base.local(sport, tintSelection = true) else base
    val sportsDetail = sport["detail"] ?: sports.accent
    val sportsIndicator = sport["indicator"] ?: base.liveDot
    val sportsLiveSurface = sport["liveSurface"] ?: sports.selectionFill
    val sportsPhase = sport["phase"] ?: base.mediaInk
    val sportsPanel = sport["tint"]?.let { lerp(base.surface, it, if (base.dark) .18f else .10f) } ?: base.surface
    val sportsShadow = sport["shadow"] ?: if (sport["tint"] == null) Color(0xFF1B3C60) else lerp(sportsPanel, sportsDetail, .28f)
    val sportsFieldShadow = sport["fieldShadow"] ?: if (sport["tint"] == null) Color(0xFF0A182D)
        else lerp(sport["fieldMid"] ?: Color(0xFF0A182D), base.mediaBase, .18f)
    val sportsField = Brush.verticalGradient(
        0f to (sport["field"] ?: Color(0xFF102439)),
        .29f to (sport["fieldMid"] ?: Color(0xFF172E47)),
        .76f to sportsFieldShadow,
        1f to (sport["fieldEnd"] ?: Color(0xFF152A42)),
    )
    val sportsAction = sport["action"] ?: base.mediaInk
    val sportsActionInk = sport["actionInk"] ?: Color(0xFF223648)

    private val books = accents["novel"].orEmpty()
    val novel = base.local(books)
    val legacyNovel = if (legacy === base) novel else legacy.local(books)
    val sage = books["sage"] ?: base.surface
    val bookmark = books["tab"] ?: base.selectionFill
    val bookmarkInk = books["detail"] ?: base.accent
    val readingTrack = if (books.isEmpty()) base.hairline else lerp(base.surface, novel.accent, .18f)

    private val spoken = accents["audio"].orEmpty()
    val audio = base.local(spoken)
    val audioLibrary = base.local(spoken, tintSelection = true, tintSurface = true,
        surfaceTone = "apricot", raisedTone = "teal")
    val audioSearch = base.local(spoken, "detail", tintSelection = true, tintSurface = true,
        surfaceTone = "teal", raisedTone = "apricot").let { colors ->
        spoken["teal"]?.let { teal -> colors.copy(selectionFill = lerp(colors.surface, teal, if (base.dark) .14f else .08f)) }
            ?: colors
    }
    val audioDetailPage = audioSearch
    val apricot = spoken["apricot"]
    val teal = spoken["teal"] ?: base.selectionFill
    val audioDetail = spoken["detail"] ?: base.accent
    val directoryInk = spoken["detail"] ?: base.secondary
    val audioProgress = audio.copy(accent = audioDetail)

    private val mine = accents["mine"].orEmpty()
    val profileToned = mine.isNotEmpty()
    val profile = base.local(mine, tintSelection = true, tintSurface = true)
    val navigation = base.local(mine, "iris", tintSelection = true, tintSurface = true, surfaceTone = "iris", raisedTone = "iris")
    val sync = base.local(mine, "slate", tintSelection = true, tintSurface = true, surfaceTone = "slate", raisedTone = "slate")
    val legacyProfile = if (legacy === base) profile else legacy.local(mine, tintSelection = true)
    val collection = base.local(mine, "detail", tintSelection = true, tintSurface = true, surfaceTone = "shell", raisedTone = "peach")
    val historyMarker = mine["detail"] ?: detailPencil
    val historyFrame = scopes["history"]?.get("frame") ?: collection.accent
    val collectionMarker = mine["detail"] ?: base.liveDot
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

    private fun IdjColors.local(
        overrides: Map<String, Color>, role: String = "primary", tintSelection: Boolean = false,
        tintSurface: Boolean = false, surfaceTone: String = "sea", raisedTone: String = "foam",
    ): IdjColors {
        if (overrides.isEmpty()) return this
        val primary = overrides[role] ?: accent
        val panel = if (tintSurface) lerp(surface, overrides[surfaceTone] ?: surface, if (dark) .18f else .10f) else surface
        val raised = if (tintSurface) lerp(elevated, overrides[raisedTone] ?: elevated, if (dark) .15f else .08f) else elevated
        val line = if (tintSurface) lerp(hairline, primary, if (dark) .20f else .12f) else hairline
        val placeholderTone = if (tintSurface) lerp(placeholder, overrides[surfaceTone] ?: placeholder, if (dark) .14f else .07f) else placeholder
        val selected = overrides["selected"] ?: if (tintSelection) lerp(panel, primary, if (dark) .14f else .08f)
            else overrides["wash"] ?: selectionFill
        val panelGlass = panel.copy(alpha = if (dark) .86f else .82f)
        return copy(surface = panel, elevated = raised, hairline = line, placeholder = placeholderTone,
            glass = panelGlass, card = panel, cardBorder = line, thumb = raised, sheet = panel,
            accent = primary, selectionFill = selected, overlayColors = this,
            favorite = overrides["detail"] ?: primary, accentSoft = primary.copy(alpha = accentSoft.alpha),
            accentLine = primary.copy(alpha = accentLine.alpha))
    }
}

private class BranchInput(entry: JSONObject, id: String, mode: String) {
    private val dark = mode == "dark"
    private val original = id == "original"
    private val path = "$id.$mode"
    private val branch = requireNotNull(entry.optJSONObject(mode)) { "$path: 缺少分支" }
    private val base = branch.colors(path, setOf("scopes", "contentAccents"))
    private val scopes = groups("scopes")
    private val legacy = scopes["legacy"]
    private val accents = groups("contentAccents")

    init {
        for (key in listOf("bg", "surface", "surfaceSelected", "text", "secondary", "tertiary", "accent", "onAccent", "hairline", "tabbar")) {
            require(key in base) { "$path.$key: 缺少颜色" }
        }
    }

    private fun groups(key: String): Map<String, Map<String, Color>> {
        if (!branch.has(key)) return emptyMap()
        val group = branch.getJSONObject(key)
        return group.keys().asSequence().associateWith { group.getJSONObject(it).colors("$path.$key.$it") }
    }

    fun resolve(other: BranchInput): SkinBranch {
        val common = colors(base, other.base.getValue("accent"), false)
        val old = legacy?.let { colors(base + it, other.legacy?.get("accent") ?: other.base.getValue("accent"), true) }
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
            tabbar = tabbar, miniSurface = if (original) tabbar.copy(alpha = .84f) else tabbar,
            dockSelection = if (original) Color.Transparent else selection,
            ornamentGold = values["ornamentGold"] ?: if (legacy) tone(0xFFC5A06A, 0xFFCDA871) else tone(0xFF8AA9BE, 0xFF7096AE),
            success = values["success"] ?: if (legacy) tone(0xFF366849, 0xFF91C9A0) else tone(0xFF306A59, 0xFF8FCEB5),
            warning = values["warning"] ?: tone(0xFF875F1C, 0xFFE9B975),
            danger = values["danger"] ?: if (legacy) tone(0xFFAA372D, 0xFFFF8A7B) else tone(0xFFAC404A, 0xFFFFA1A5),
            liveDot = values["liveDot"] ?: tone(0xFFD85C52, 0xFFFF8A7B),
            favorite = values["favorite"] ?: if (legacy) tone(0xFFAD4146, 0xFFF69B9E) else accent,
        )
    }
}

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
