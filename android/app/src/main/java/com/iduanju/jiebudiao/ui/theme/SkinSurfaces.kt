package com.iduanju.jiebudiao.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

private fun IdjColors.featureColors(art: Map<String, Color>, panel: Map<String, Color>?, fill: Color): IdjColors {
    val ink = art["text"]
    val detail = panel?.get("secondary") ?: ink?.let { art["detail"] ?: it }
    val button = panel?.get("button") ?: ink ?: art["primary"] ?: accent
    return copy(
        text = panel?.get("text") ?: ink ?: text, secondary = detail ?: secondary,
        tertiary = detail ?: tertiary, accent = button, onAccent = panel?.get("onButton") ?: if (ink != null) fill else onAccent,
        favorite = panel?.get("button") ?: ink ?: art["detail"] ?: art["primary"] ?: favorite,
        accentSoft = button.copy(alpha = accentSoft.alpha), accentLine = button.copy(alpha = accentLine.alpha),
        overlayColors = this,
    )
}

@Immutable
internal class SleeveStyle(music: IdjColors, record: Map<String, Color>, surface: Map<String, Color>?) {
    private val wash = record["wash"] ?: music.selectionFill
    private val blush = record["blush"] ?: Color.Transparent
    val colors = music.featureColors(record, surface, wash)
    val background = when {
        surface != null -> Brush.horizontalGradient(.13f to wash, .64f to surface.getValue("middle"), 1f to blush)
        "wash" in record && "blush" in record -> Brush.linearGradient(.18f to wash, 1f to blush)
        "wash" !in record -> Brush.linearGradient(listOf(music.surface, wash.copy(.45f)))
        else -> Brush.linearGradient(listOf(lerp(music.surface, wash, .4f), wash))
    }
    val glow = if (surface == null && "wash" !in record) record["blush"] else null
    val rings = surface?.get("groove")
    val inactiveStop = (surface?.get("text") ?: record["text"])?.copy(.32f) ?: music.tertiary.copy(.27f)
    val vinyl = surface?.let {
        listOf(colors.onAccent, wash, it.getValue("vinyl"), wash, colors.accent.copy(.2f), colors.onAccent)
    } ?: listOf(Color(0xFF0D1921), Color(0xFF435366), Color(0xFF101921), Color(0xFF0C151C),
        Color(0xFF263641), Color(0xFF13202B), Color(0xFF4E6476), Color(0xFF0D1921))
    val groove = surface?.get("button")?.copy(.16f) ?: Color(0x40E8F6FF)
    val edge = surface?.get("onButton") ?: Color(0xFF121D27)
}

@Immutable
internal class BookCoverStyle(novel: IdjColors, books: Map<String, Color>, surface: Map<String, Color>?) {
    private val tone = books["sage"] ?: novel.surface
    val colors = novel.featureColors(books, surface, tone)
    val background = when {
        surface != null -> Brush.linearGradient(.1f to surface.getValue("start"), .65f to tone, 1f to surface.getValue("end"))
        "text" in books -> Brush.linearGradient(listOf(tone, lerp(tone, novel.surface, .1f)))
        else -> Brush.linearGradient(0f to tone, .76f to lerp(tone, novel.surface, .5f), 1f to novel.surface)
    }
    val frame = surface?.get("frame")
    val track = surface?.get("text")?.copy(.28f) ?: books["text"]?.copy(.22f)
        ?: books["primary"]?.let { lerp(novel.surface, it, .18f) } ?: novel.hairline
    val binding = surface?.get("onButton") ?: Color(0xFF718599)
    val pages = surface?.get("button") ?: Color(0xFFE6E9EE)
    val shadow = surface?.get("end")?.copy(if (novel.dark) .46f else .24f)
        ?: if (novel.dark) Color(0x4D091623) else Color(0x1F143753)
}

@Immutable
internal class AudioShelfStyle(audio: IdjColors, spoken: Map<String, Color>, header: Map<String, Color>?) {
    private val warm = spoken["apricot"]
    private val cool = spoken["teal"] ?: audio.selectionFill
    private val ink = spoken["primary"] ?: audio.accent
    val headerColors = header?.let { audio.copy(text = it.getValue("text"), secondary = it.getValue("secondary"), overlayColors = audio) }
    val background = header?.let {
        Brush.horizontalGradient(listOf(warm ?: ink, it.getValue("middle"), it.getValue("end")))
    }
    val wave = header?.get("wave")
    val desk = when {
        header != null -> Brush.linearGradient(listOf(cool, audio.surface))
        warm != null && "teal" in spoken -> Brush.linearGradient(listOf(cool, warm))
        warm != null -> Brush.linearGradient(0f to warm, .69f to lerp(warm, audio.surface, .52f), 1f to audio.surface)
        else -> null
    }
    val ribbon = spoken["ribbon"] ?: cool
    val ribbonInk = spoken["onRibbon"] ?: spoken["detail"] ?: ink
    val saved = spoken["ribbon"] ?: audio.surface
    val savedInk = spoken["onRibbon"] ?: ink
    val progress = audio.copy(accent = spoken["detail"] ?: audio.accent, tertiary = audio.secondary)
}

@Immutable
internal class ProfileHeroStyle(mine: Map<String, Color>, surface: Map<String, Color>?) {
    private val bay = mine["bay"]
    private val mist = mine["mist"]
    private val sunset = mine["sunset"]
    val skyFill = if (mist != null && sunset != null) mine["sky"]?.let {
        Brush.linearGradient(listOf(it, mist, sunset), Offset.Zero, Offset(30f, 205f))
    } else null
    val bayFill = if (bay != null && mist != null && sunset != null) {
        Brush.linearGradient(listOf(sunset, mist, bay), Offset(0f, 191f), Offset(7f, 336f))
    } else null
    val horizontal = when {
        surface != null -> Brush.horizontalGradient(0f to surface.getValue("start"), .35f to surface.getValue("middle").copy(.76f), 1f to Color.Transparent)
        bay != null -> Brush.horizontalGradient(.05f to bay, .88f to bay.copy(alpha = 0f))
        else -> Brush.horizontalGradient(listOf(Color(0xEB191F24), Color(0x99232A30), Color.Transparent))
    }
    val vertical = if (surface == null && bay != null) Brush.verticalGradient(.35f to bay.copy(alpha = 0f), 1f to bay)
        else Brush.verticalGradient(listOf(Color.Transparent, surface?.get("bottom")?.copy(.67f) ?: Color(0x8F161D24)))
    val button = surface?.get("button") ?: mine["button"] ?: Color.White.copy(alpha = .94f)
    val buttonInk = surface?.get("onButton") ?: bay ?: Color(0xFF1E2B34)
    val artTint = surface?.get("artTint")
}
