package com.iduanju.jiebudiao.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.IdjSerifFamily
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.hazeEffect

// 戒不掉 redesign building blocks — Compose twin of iOS DesignKit.swift. Every size is the spec's pt value as dp.

object DS {
    /** Selection (tabs / segments / chips) and panel springs; same feel as the iOS springs. */
    fun <T> select() = spring<T>(dampingRatio = 0.86f, stiffness = 380f)
    fun <T> panel() = spring<T>(dampingRatio = 0.88f, stiffness = 230f)
    fun <T> press() = spring<T>(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)

    /** "512.6 万", "1.2 亿". */
    fun count(n: Long): String = when {
        n >= 100_000_000 -> String.format("%.1f 亿", n / 100_000_000.0)
        n >= 10_000 -> String.format("%.1f 万", n / 10_000.0)
        else -> n.toString()
    }

    /** "更新至24集" → "更新至 24 集". */
    fun spaced(t: String): String {
        val out = StringBuilder(); var prev: Boolean? = null
        for (ch in t) {
            val d = ch.isDigit() || ch == '.'
            if (prev != null && prev != d && ch != ' ' && out.lastOrNull() != ' ') out.append(' ')
            out.append(ch); prev = if (ch == ' ') null else d
        }
        return out.toString()
    }
}

// MARK: surfaces

/**
 * Editorial/Porcelain card: dark is transparent with a solid hairline (no
 * fill, no sketch border); light is solid warm white with a 1dp gold-brown
 * cardBorder, large radius, soft downward shadow. Default radius follows
 * the theme radius set; an explicit
 * caller radius is honoured.
 */
@Composable
fun Modifier.dsCard(radius: Dp = 20.dp): Modifier {
    val c = IdjThemeColors
    val r = if (radius == 20.dp) c.radiusCard else radius
    val shape = RoundedCornerShape(r)
    return if (c.dark) {
        this.clip(shape).border(0.7.dp, c.hairline, shape)
    } else {
        this.shadow(c.cardElevation, shape, ambientColor = c.shadowSoft, spotColor = c.shadowSoft)
            .clip(shape).background(c.card).border(1.dp, c.cardBorder, shape)
    }
}

/**
 * Retired hand-drawn dashed rim, kept for signature compatibility with
 * existing callers: now a solid hairline capsule border. [dash]/[gap] are
 * accepted and ignored.
 */
@Suppress("UNUSED_PARAMETER")
internal fun Modifier.dashedCapsuleBorder(color: Color, width: Dp = 1.dp, dash: Dp = 5.dp, gap: Dp = 3.5.dp): Modifier =
    this.drawWithContent {
        drawContent()
        val sw = width.toPx()
        val r = size.height / 2f
        drawRoundRect(
            color = color,
            topLeft = Offset(sw / 2f, sw / 2f),
            size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw),
        )
    }

/** Retired scribble ellipse: a plain solid hairline ellipse, no wobble. */
@Suppress("UNUSED_PARAMETER")
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawScribbleEllipse(
    color: Color,
    strokeWidth: Float,
    seed: Int = 19,
    inset: Float = 0f,
) {
    drawOval(
        color = color,
        topLeft = Offset(inset, inset),
        size = androidx.compose.ui.geometry.Size(
            (size.width - inset * 2f).coerceAtLeast(1f),
            (size.height - inset * 2f).coerceAtLeast(1f),
        ),
        style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeWidth),
    )
}

/** Retired doodle sparkle: renders nothing, keeps its layout size for callers. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun DoodleSparkle(color: Color, size: Dp = 11.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size))
}

/**
 * Retired crayon wave: a single straight hairline rule in [color].
 * Signature kept for music callers; [waves]/[durationMs]/[active] ignored.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun DoodleCrayonWave(
    color: Color,
    waves: Int = 3,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 1.9.dp,
    durationMs: Int = 2600,
    active: Boolean = true,
) {
    Box(modifier.drawBehind {
        val y = size.height / 2f
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
    })
}

/** Fine-line tab glyph outlines (geometry shared with iOS `YMTabGlyph`). */
enum class YMTabGlyph {
    HOME, TVBOX, DISCOVER, MUSIC, PROFILE, SEARCH;

    fun subpaths(s: Float): List<androidx.compose.ui.graphics.Path> = when (this) {
        HOME -> listOf(
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0.50f * s, 0.14f * s)
                lineTo(0.88f * s, 0.46f * s)
                lineTo(0.78f * s, 0.46f * s)
                lineTo(0.78f * s, 0.86f * s)
                lineTo(0.56f * s, 0.86f * s)
                lineTo(0.56f * s, 0.62f * s)
                lineTo(0.44f * s, 0.62f * s)
                lineTo(0.44f * s, 0.86f * s)
                lineTo(0.22f * s, 0.86f * s)
                lineTo(0.22f * s, 0.46f * s)
                lineTo(0.12f * s, 0.46f * s)
                close()
            },
        )
        TVBOX -> listOf(
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0.34f * s, 0.14f * s); lineTo(0.50f * s, 0.30f * s)
            },
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0.66f * s, 0.14f * s); lineTo(0.50f * s, 0.30f * s)
            },
            androidx.compose.ui.graphics.Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = 0.14f * s, top = 0.30f * s, right = 0.86f * s, bottom = 0.84f * s,
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(0.14f * s, 0.14f * s),
                    ),
                )
            },
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0.44f * s, 0.47f * s)
                lineTo(0.62f * s, 0.57f * s)
                lineTo(0.44f * s, 0.67f * s)
                close()
            },
        )
        DISCOVER -> {
            val r = androidx.compose.ui.geometry.CornerRadius(0.08f * s, 0.08f * s)
            listOf(
                androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0.16f * s, 0.16f * s, 0.44f * s, 0.44f * s, r)) },
                androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0.56f * s, 0.16f * s, 0.84f * s, 0.44f * s, r)) },
                androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0.16f * s, 0.56f * s, 0.44f * s, 0.84f * s, r)) },
                androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0.56f * s, 0.56f * s, 0.84f * s, 0.84f * s, r)) },
            )
        }
        MUSIC -> listOf(
            androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(0.17f * s, 0.63f * s, 0.39f * s, 0.81f * s)) },
            androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(0.55f * s, 0.56f * s, 0.77f * s, 0.74f * s)) },
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0.38f * s, 0.71f * s)
                lineTo(0.38f * s, 0.22f * s)
                lineTo(0.76f * s, 0.16f * s)
                lineTo(0.76f * s, 0.64f * s)
            },
        )
        PROFILE -> listOf(
            androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(0.32f * s, 0.13f * s, 0.68f * s, 0.49f * s)) },
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0.16f * s, 0.87f * s)
                quadraticTo(0.50f * s, 0.49f * s, 0.84f * s, 0.87f * s)
            },
        )
        SEARCH -> listOf(
            androidx.compose.ui.graphics.Path().apply { addOval(androidx.compose.ui.geometry.Rect(0.18f * s, 0.14f * s, 0.70f * s, 0.66f * s)) },
            androidx.compose.ui.graphics.Path().apply {
                moveTo(0.62f * s, 0.58f * s)
                lineTo(0.86f * s, 0.84f * s)
            },
        )
    }
}

/** Fine-line tab glyph: single thin stroke, champagne gold when active, ivory/ink at 62% otherwise. */
@Composable
fun YMTabIcon(glyph: YMTabGlyph, size: Dp = 21.dp, active: Boolean = false, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    val ink = if (active) c.accent else c.text.copy(alpha = 0.62f)
    val scale by animateFloatAsState(
        targetValue = if (active) 1.04f else 1f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f),
        label = "ymTabScale",
    )
    androidx.compose.foundation.Canvas(modifier.size(size).scale(scale)) {
        val lw = (if (active) 1.7.dp else 1.45.dp).toPx()
        val style = androidx.compose.ui.graphics.drawscope.Stroke(
            width = lw,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round,
        )
        glyph.subpaths(this.size.minDimension).forEach { p -> drawPath(p, color = ink, style = style) }
    }
}

/**
 * Floating dock surface: real-time AGSL Liquid Glass on API 33+ when [GlassStylePref.style] == [GlassStyle.LIQUID]
 * and a [GlassBackdropState] is available (explicit or via [LocalGlassBackdrop]); otherwise obsidian/warm-paper
 * warm translucent surface with a solid hairline rim; selected glow is champagne gold.
 *
 * [veil] only dampens live-glass see-through (forwarded to liquidGlass); the default 0f keeps every
 * existing caller unchanged. [translucent] is the root dock's frosted-glass档 (reference dock:
 * content reads through the pill, labels stay legible). One tint alpha governs every path: it
 * mirrors liquidGlass's live AGSL veil tint exactly — max((0.44 dark / 0.40 light) *
 * (1 - strength), veil * 0.72). The root dock passes veil 0.9, so the veil term
 * dominates: tint alpha ~0.65 (0.9 * 0.72 = 0.648) in both modes at any strength,
 * muting behind-text to a tint while the pill stays translucent frosted, not solid.
 * The flat fallback fill and liquidGlass's not-yet-drawn / FROSTED fill are
 * pinned to that same alpha, so backdrop-not-ready -> AGSL first frame, FROSTED, no-backdrop
 * and the offscreen preview (flat path) all read at the device's translucency instead of
 * popping to a different density on every path switch. Legibility comes from the rim + inner
 * highlight edge below, not from fill opacity: a narrow white top inner-highlight gradient
 * (0.26 -> 0.03 by 18% height) and a clearer rim sit over whichever glass path drew, and the
 * soft shadow deepens for the floating read. The flat path adds no second hairline rim on top
 * of that sheen rim (the live path has none either), so border weight matches too. Every other
 * caller keeps the default opaque-leaning surface untouched (liquid-glass.md / tab-bars.md:
 * glass stays legible over busy content, restraint over full transparency).
 */
@Composable
fun Modifier.ymDockSurface(
    shape: Shape = CircleShape,
    shadowElevation: Dp = 16.dp,
    backdrop: GlassBackdropState? = null,
    veil: Float = 0f,
    translucent: Boolean = false,
): Modifier {
    val c = IdjThemeColors
    val effectiveBackdrop = backdrop ?: LocalGlassBackdrop.current
    val useLiveGlass = effectiveBackdrop != null &&
        shape is androidx.compose.foundation.shape.CornerBasedShape &&
        GlassRenderSafety.canUseBackdropBlur
    // The one translucent档 tint alpha, mirroring liquidGlass's live AGSL
    // veil tint formula (LiquidGlassModifiers: ((0.44 dark / 0.40 light) *
    // (1 - strength)).coerceAtLeast(veil * 0.72)). Flat fallback and the
    // pinned fallbackFillAlpha below use this exact value, so no path
    // switch (backdrop warming up, FROSTED, no backdrop, offscreen
    // preview) changes the pill's density at any strength setting.
    val translucentAlpha = maxOf(
        (if (c.dark) 0.44f else 0.40f) * (1f - GlassStylePref.strength.coerceIn(0f, 1f)),
        veil * 0.72f,
    ).coerceIn(0f, 0.82f)
    // Dock frosted档 overlay: top inner highlight + clearer rim, drawn
    // over the glass but under the caller's icon/label layer (the dock
    // surface is its own layer in RootScreen / PreviewDock).
    val dockSheen = if (translucent) {
        Modifier
            .clip(shape)
            .background(
                // Narrow ease-out sheen: 0.26 at the top edge fading
                // to 0.03 by 18% height (multi-stop so no visible seam
                // where the gradient flattens). Kept low/narrow so the
                // pill reads as clear frosted glass, not milky white;
                // the inner highlight stroke below + the caller's 1dp
                // border carry the edge definition and label legibility.
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.26f),
                    0.08f to Color.White.copy(alpha = 0.13f),
                    0.18f to Color.White.copy(alpha = 0.03f),
                    1f to Color.White.copy(alpha = 0.01f),
                ),
            )
            .drawWithContent {
                drawContent()
                val sw = 1.dp.toPx()
                val innerSize = androidx.compose.ui.geometry.Size(
                    (size.width - sw).coerceAtLeast(1f),
                    (size.height - sw).coerceAtLeast(1f),
                )
                val outline = shape.createOutline(innerSize, layoutDirection, this)
                translate(sw / 2f, sw / 2f) {
                    drawOutline(
                        outline = outline,
                        color = if (c.dark) Color.White.copy(alpha = 0.38f) else Color(0xFF161514).copy(alpha = 0.14f),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw),
                    )
                }
            }
    } else {
        Modifier
    }
    if (useLiveGlass && shape is androidx.compose.foundation.shape.CornerBasedShape) {
        return this.liquidGlass(
            backdrop = effectiveBackdrop,
            shape = shape,
            dark = c.dark,
            shadow = shadowElevation > 0.dp,
            shadowRadius = shadowElevation,
            strength = GlassStylePref.strength,
            veil = veil,
            // Pin the not-yet-drawn / frost fallback fill to the live
            // AGSL tint alpha itself (translucentAlpha), so the pill
            // does not pop denser before the first AGSL frame or when
            // switched to FROSTED; null keeps other callers as-is.
            fallbackFillAlpha = if (translucent) translucentAlpha else null,
        ).then(dockSheen)
    }
    val fill = when {
        // Same alpha as the live AGSL tint / fallbackFillAlpha above —
        // every glass path reads as the same translucent pill, and the
        // offscreen preview now shows device translucency, not a
        // milkier stand-in.
        translucent && c.dark -> Color(0xFF1D1A16).copy(alpha = translucentAlpha)
        translucent -> Color(0xFFFBF7EE).copy(alpha = translucentAlpha)
        c.dark -> Color(0xE61D1A16)
        else -> Color(0xF2FBF7EE)
    }
    val rim = c.hairline
    val shadowCol = Color(0xFF0D0B09).copy(
        alpha = if (translucent) (if (c.dark) 0.50f else 0.16f) else (if (c.dark) 0.45f else 0.12f),
    )
    return this
        .shadow(shadowElevation, shape, ambientColor = shadowCol, spotColor = shadowCol)
        .clip(shape)
        .background(fill)
        .then(dockSheen)
        // Translucent档: dockSheen already draws the 1dp inner rim (as it
        // does over live AGSL), so the flat path must not stack a second
        // hairline rim — that doubled border weight vs the device.
        // Non-translucent callers keep their hairline rim unchanged.
        .then(
            if (translucent) {
                Modifier
            } else {
                Modifier.drawWithContent {
                    drawContent()
                    val sw = 1.dp.toPx()
                    val innerSize = androidx.compose.ui.geometry.Size(
                        (size.width - sw).coerceAtLeast(1f),
                        (size.height - sw).coerceAtLeast(1f),
                    )
                    val outline = shape.createOutline(innerSize, layoutDirection, this)
                    translate(sw / 2f, sw / 2f) {
                        drawOutline(
                            outline = outline,
                            color = rim,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw),
                        )
                    }
                }
            },
        )
}

/**
 * Warm control surface for search pills, nav circles, toolbar capsules and
 * heart buttons: warm-black/cream translucency with a solid hairline rim.
 */
@Composable
fun Modifier.ymControlSurface(
    shape: Shape = CircleShape,
    onMedia: Boolean = false,
    floating: Boolean = true,
): Modifier {
    val c = IdjThemeColors
    val isDark = onMedia || c.dark
    val fill = when {
        onMedia -> Color(0x990D0B09)
        floating -> if (isDark) Color(0xD91D1A16) else Color(0xEBFBF7EE)
        else -> c.card
    }
    val rim = when {
        onMedia -> Color(0xFFEFE8DC).copy(alpha = 0.22f)
        else -> c.hairline
    }
    val shadowElev = when {
        onMedia -> 6.dp
        floating -> if (isDark) 8.dp else 5.dp
        else -> if (isDark) 0.dp else 3.dp
    }
    val shadowCol = Color(0xFF0D0B09).copy(alpha = if (onMedia) 0.26f else if (isDark) 0.28f else 0.08f)
    return this
        .then(if (shadowElev > 0.dp) Modifier.shadow(shadowElev, shape, ambientColor = shadowCol, spotColor = shadowCol) else Modifier)
        .clip(shape)
        .background(fill)
        .ymDashedRim(shape, rim, strokeWidth = 0.8.dp)
}

/**
 * Inset solid hairline rim along any Compose [Shape]. Name and dash
 * parameters kept for existing callers; the sketch dash is retired.
 */
@Suppress("UNUSED_PARAMETER")
fun Modifier.ymDashedRim(
    shape: Shape,
    color: Color,
    strokeWidth: Dp = 1.dp,
    dashOn: Dp = 6.dp,
    dashOff: Dp = 4.dp,
): Modifier = this.drawWithContent {
    drawContent()
    val sw = strokeWidth.toPx()
    val innerSize = androidx.compose.ui.geometry.Size(
        (size.width - sw).coerceAtLeast(1f),
        (size.height - sw).coerceAtLeast(1f),
    )
    val outline = shape.createOutline(innerSize, layoutDirection, this)
    translate(sw / 2f, sw / 2f) {
        drawOutline(
            outline = outline,
            color = color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw),
        )
    }
}

/** Floating glass bar (tab bar, sticky strip, play bar). Real blur on API 31+ through Haze. */
@Composable
fun Modifier.dsBar(radius: Dp, haze: HazeState? = null): Modifier {
    val c = IdjThemeColors; val s = RoundedCornerShape(radius)
    val blur = haze != null && GlassRenderSafety.canUseHazeBlur
    return this
        .shadow(20.dp, s, ambientColor = c.barShadow, spotColor = c.barShadow)
        .clip(s)
        .then(if (blur) Modifier.hazeEffect(haze!!, HazeStyle(c.bar, emptyList(), 22.dp, noiseFactor = 0f)) else Modifier.background(c.sheet.copy(alpha = 0.94f)))
        .background(if (blur) Color.Transparent else c.bar)
        .border(0.7.dp, c.hairline, s)
}

/**
 * Pinned header plate + bottom hairline; fades in with [on].
 *
 * With a [haze] state (and blur available) it is the frosted plate: page
 * colour tint over backdrop blur. Passing `haze = null` opts out of sampling
 * entirely and draws the solid plate — opaque [IdjThemeColors.bg], the same
 * solid top plate as the home header — so scroll frames never pay for a
 * backdrop blur under this bar (glass stays on the functional layer,
 * emil-apple-design §12; solid fallback also covers reduced transparency,
 * §14). The solid plate is likewise the fallback when blur is unavailable.
 */
@Composable
fun Modifier.dsPinned(on: Boolean, haze: HazeState? = null): Modifier {
    val c = IdjThemeColors
    val a by animateFloatAsState(if (on) 1f else 0f, label = "pin")
    val blur = haze != null && GlassRenderSafety.canUseHazeBlur && on
    return this
        .then(if (blur) Modifier.hazeEffect(haze!!, HazeStyle(c.pin, emptyList(), 20.dp, noiseFactor = 0f)) else Modifier)
        .drawWithContent {
            if (blur) {
                drawRect(c.pin.copy(alpha = c.pin.alpha * a))
            } else {
                drawRect(c.bg.copy(alpha = a))
            }
            drawRect(c.hairline.copy(alpha = c.hairline.alpha * a), topLeft = Offset(0f, size.height - 1.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()))
            drawContent()
        }
}

/**
 * Immersive-header gradient scrim: page colour at 70 % opacity fading
 * vertically to transparent, [headerHeight] + 24 dp tall so the fade extends
 * below the overlay top bar with no hard edge. Draw-only independent layer —
 * place it as a sibling under the header in the same top-aligned Box; it has
 * no clickable / pointer input, so touches pass through to the content.
 * Replaces [dsPinned]'s solid plate on immersive screens; [dsPinned] itself
 * is unchanged for detail pages and other pinned headers.
 */
@Composable
fun DsImmersiveHeaderScrim(headerHeight: Dp, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    Box(
        modifier
            .fillMaxWidth()
            .height(headerHeight.coerceAtLeast(0.dp) + 24.dp)
            .background(
                Brush.verticalGradient(
                    0f to c.bg.copy(alpha = 0.70f),
                    1f to c.bg.copy(alpha = 0f),
                ),
            ),
    )
}

/** Warm champagne-gold micro-glow over the top 380 dp; [cool] is retired and ignored. */
@Composable
fun AmbientGlow(cool: Boolean = false, visible: Boolean = true, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    val cs = c.ambientWarm
    val a by animateFloatAsState(if (visible) 1f else 0f, label = "amb")
    Box(modifier.fillMaxWidth().height(380.dp).graphicsLayer { alpha = a }.drawWithContent {
        drawRect(ambientBrush(cs, false, size.width, size.height))
    })
}

/** [DSPage]'s ground and glow as a background, for screens whose root is a Column rather than a Box. */
@Composable
fun Modifier.dsAmbient(cool: Boolean = false): Modifier {
    val c = IdjThemeColors
    val cs = c.ambientWarm
    return drawBehind {
        drawRect(c.bg)
        val h = 380.dp.toPx()
        drawRect(ambientBrush(cs, false, size.width, h), size = androidx.compose.ui.geometry.Size(size.width, minOf(h, size.height)))
    }
}

private fun ambientBrush(cs: List<Color>, cool: Boolean, width: Float, height: Float) =
    Brush.radialGradient(0f to cs[0], (if (cool) 0.40f else 0.36f) to cs[1], 0.72f to cs[1].copy(alpha = 0f),
        center = Offset(width * 0.25f, -height * 0.08f), radius = width * 1.3f)

/** Page ground + top glow. */
@Composable
fun DSPage(cool: Boolean = false, glow: Boolean = true, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(IdjThemeColors.bg)) {
        AmbientGlow(cool, glow)
        content()
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(IdjThemeColors.hairline))

/** Press feedback (spec "按下"): scale 0.96 and 85 % opacity. The animated scale is read in the layer block only. */
fun Modifier.pressClick(scale: Float = 0.96f, enabled: Boolean = true, label: String? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    this.pressScale(src, scale, 0.85f)
        .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
}

/** Tap + long-press with the same press feedback. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressLongClick(scale: Float = 0.96f, label: String? = null, longLabel: String? = null, onLongClick: () -> Unit, onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    return this.pressScale(src, scale, 0.85f)
        .combinedClickable(src, null, role = Role.Button, onLongClickLabel = longLabel, onLongClick = onLongClick, onClick = onClick)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier)
}

/** Press feedback of a full-width row inside a card: a quiet wash instead of a ripple or a scale. */
@Composable
fun Modifier.pressWash(source: InteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val k = animateFloatAsState(if (pressed) 1f else 0f, DS.press(), label = "pressWash")
    val ink = IdjThemeColors.text
    return this.drawBehind { if (k.value > 0.01f) drawRect(ink.copy(alpha = 0.07f * k.value.coerceIn(0f, 1f))) }
}

/** Tappable card row (button role, [pressWash]). */
@Composable
fun Modifier.rowClick(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    return this.pressWash(src).clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
}

// MARK: level 1 — underline tabs (`.ttabs`)

@Composable
fun <T> UnderlineTabs(items: List<T>, selected: T, label: (T) -> String, small: Boolean = false, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    val d = LocalDensity.current
    val pos = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val idx = items.indexOf(selected).coerceAtLeast(0)
    val target = pos[idx]
    val uw = if (small) 22.dp else 26.dp
    val x by animateDpAsState(with(d) { target?.let { (l, w) -> if (small) (l + (w - uw.toPx()) / 2).toDp() else (l + 1.dp.toPx()).toDp() } ?: 0.dp }, DS.select(), label = "ux")
    Box(modifier.height(if (small) 34.dp else 40.dp)) {
        Row(Modifier.align(if (small) Alignment.CenterStart else Alignment.BottomStart), horizontalArrangement = Arrangement.spacedBy(if (small) 24.dp else 22.dp), verticalAlignment = Alignment.Bottom) {
            items.forEachIndexed { i, it ->
                val on = i == idx
                Text(label(it),
                    color = if (on) c.text else c.secondary,
                    fontFamily = if (small) FontFamily.SansSerif else FontFamily.Serif,
                    fontSize = if (on) (if (small) 18.sp else 24.sp) else (if (small) 16.sp else 17.sp),
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    modifier = Modifier.onGloballyPositioned { pos[i] = it.positionInParent().x to it.size.width.toFloat() }
                        .padding(bottom = if (small) 0.dp else 6.dp)
                        .selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(it) }
                        .testTag("tabs.${label(it)}"))
            }
        }
        if (target != null) Box(
            Modifier.align(Alignment.BottomStart).offset(x = x, y = 0.dp)
                .size(uw, 2.dp).clip(CircleShape).background(c.accent),
        )
    }
}

/** A fixed-height control that still grows with the system font. */
@Composable
private fun scaledHeight(base: Dp): Dp = base * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

// MARK: level 2 — segmented control (`.seg`): 40 dp, radius 14, padding 3, thumb radius 11
// compact=true (opt-in, category page header only) shrinks the track to 34 dp; default keeps 40 dp everywhere else.
// LIQUID: sheer glass track with a specular rim + glossy refractive thumb; FROSTED: frosted track + solid thumb.

@Composable
fun <T> SegmentedTabs(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = IdjThemeColors
    val liquid = GlassStylePref.style == GlassStyle.LIQUID
    val idx = items.indexOf(selected).coerceAtLeast(0)
    val trackShape = CircleShape
    val thumbShape = CircleShape
    val track = Modifier.clip(trackShape).background(if (c.dark) Color.Transparent else c.chip).border(0.8.dp, c.hairline, trackShape)
    BoxWithConstraints(modifier.fillMaxWidth().height(scaledHeight(if (compact) 34.dp else 40.dp)).then(track).padding(3.5.dp)) {
        val w = maxWidth / items.size.coerceAtLeast(1)
        val x by animateDpAsState(w * idx, DS.select(), label = "seg")
        val thumbMod = if (liquid) {
            Modifier.glassPill(thumbShape, selected = true, dark = c.dark)
        } else {
            Modifier
                .clip(thumbShape)
                .background(c.accent)
                .border(0.8.dp, c.accentLine, thumbShape)
        }
        Box(Modifier.offset(x = x).width(w).fillMaxHeight().then(thumbMod))
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, it ->
                val on = i == idx
                val activeInk = if (liquid) c.accent else c.onAccent
                val col by animateColorAsState(if (on) activeInk else c.secondary, label = "segc")
                Box(Modifier.weight(1f).fillMaxHeight().selectable(on, remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(it) }
                    .semantics { contentDescription = "seg.${label(it)}" }, contentAlignment = Alignment.Center) {
                    Text(label(it), color = col, fontSize = 13.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

// MARK: level 3 — tone chips (`.chip`): gold outline, gold selected, hairline unselected

@Composable
fun ToneChip(title: String, on: Boolean, neutral: Boolean = false, small: Boolean = false, count: Int? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val c = IdjThemeColors
    // Selected: gold border + gold text on a transparent/accent-soft fill
    // (neutral "全部" keeps the ivory solid). Unselected: hairline only.
    val fill by animateColorAsState(
        when {
            on && neutral -> c.chipSelected
            on -> c.accentSoft
            else -> if (c.dark) Color.Transparent else c.chip
        }, label = "chip",
    )
    val ink by animateColorAsState(
        when {
            on && neutral -> c.onChipSelected
            on -> c.accent
            else -> c.secondary
        }, label = "chipInk",
    )
    val borderCol = when {
        on && !neutral -> c.accentLine
        on -> Color.Transparent
        else -> c.hairline
    }
    Row(Modifier
        .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
        .clip(CircleShape).background(fill)
        .border(0.8.dp, borderCol, CircleShape)
        .pressClick(0.97f, enabled, onClick = onClick)
        .semantics { selected = on }
        .testTag("chip.$title")
        .heightIn(min = if (small) 28.dp else 32.dp).padding(horizontal = if (small) 12.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = ink, fontSize = if (small) 12.5.sp else 13.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        if (count != null) Text("$count", color = ink.copy(alpha = ink.alpha * 0.72f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

/** One scrolling chip row; right edge fades (`.chips.fade`). */
@Composable
fun <T> ChipRow(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, neutral: (T) -> Boolean = { false },
                small: Boolean = false, fade: Boolean = true, start: Dp = 16.dp, modifier: Modifier = Modifier) {
    // fadeEnd renders offscreen and clips to its bounds; bleeding the row vertically keeps the
    // selected neutral chip's shadow (`.chip.all.on`) from being cut off.
    Row(modifier.fillMaxWidth().verticalBleed(6.dp).then(if (fade) Modifier.fadeEnd() else Modifier).horizontalScroll(rememberScrollState())
        .padding(start = start, end = 24.dp, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { ToneChip(label(it), it == selected, neutral(it), small) { onSelect(it) } }
    }
}

/** Measures the content [by] taller on each side than the space it reports, so shadows can draw into that margin. */
private fun Modifier.verticalBleed(by: Dp): Modifier = layout { measurable, constraints ->
    val px = by.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = 2 * px))
    layout(placeable.width, (placeable.height - 2 * px).coerceAtLeast(0)) { placeable.place(0, -px) }
}

fun Modifier.fadeEnd(from: Float = 0.84f): Modifier = this.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.horizontalGradient(from to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}

// MARK: buttons

enum class Tone { Glass, Accent, Overlay }

/** `.cbtn`: 36 dp round button. */
@Composable
fun RoundIconButton(icon: ImageVector, label: String, tone: Tone = Tone.Glass, size: Dp = 36.dp, onClick: () -> Unit) {
    val c = IdjThemeColors
    val bg = when (tone) { Tone.Accent -> Color.Transparent; Tone.Overlay -> Color(0xFF0D0B09).copy(0.30f); Tone.Glass -> Color.Transparent }
    val fg = when (tone) { Tone.Accent -> c.accent; Tone.Overlay -> Color.White; Tone.Glass -> c.text }
    val br = when (tone) { Tone.Accent -> c.accentLine; Tone.Overlay -> Color(0xFFEFE8DC).copy(0.22f); Tone.Glass -> c.hairline }
    Box(Modifier.size(size).clip(CircleShape).background(bg).border(0.8.dp, br, CircleShape).pressClick(label = label, onClick = onClick),
        contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp), tint = fg) }
}

@Composable
fun BackButton(tone: Tone = Tone.Glass, onClick: () -> Unit) =
    RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "返回", tone) { onClick() }

/** `.capbtn`: 36 dp capsule. */
@Composable
fun CapsuleButton(title: String, icon: ImageVector? = null, trailing: ImageVector? = null, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(Modifier.height(36.dp).clip(CircleShape).background(Color.Transparent).border(0.8.dp, c.hairline, CircleShape).pressClick(label = title, onClick = onClick)
        .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = c.accent)
        Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
        if (trailing != null) Icon(trailing, null, Modifier.size(14.dp), tint = c.secondary)
    }
}

/** [Play]: primary 播放 action — champagne-gold gradient with near-black text in both themes. */
enum class PillTone { Accent, Ink, White, Play }

private val PlayGradient = Brush.linearGradient(listOf(Color(0xFFE8D2A8), Color(0xFFD9B98C), Color(0xFFB8935A)))

/** `.btn`: 48 dp capsule (32 dp small). Accent = gold solid, Ink = ivory/ink solid, Play = gold gradient. */
@Composable
fun PillButton(title: String, modifier: Modifier = Modifier, icon: ImageVector? = null, tone: PillTone = PillTone.Accent, small: Boolean = false,
               height: Dp? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val c = IdjThemeColors
    val bg = when (tone) { PillTone.Accent -> c.accent; PillTone.Ink -> c.text; PillTone.White -> Color(0xFFEFE8DC); PillTone.Play -> c.accent }
    val fg = when (tone) {
        PillTone.Accent -> c.onAccent
        PillTone.Ink -> c.bg
        PillTone.White -> Color(0xFF14120F)
        PillTone.Play -> Color(0xFF14120F)
    }
    val line = when (tone) {
        PillTone.Play -> Color(0xFFEFE8DC).copy(alpha = 0.35f)
        PillTone.White -> c.hairline
        else -> Color.Transparent
    }
    val fill = if (tone == PillTone.Play) Modifier
        .clip(CircleShape).background(PlayGradient)
        .border(0.8.dp, line, CircleShape)
    else Modifier.clip(CircleShape).background(bg).border(0.8.dp, line, CircleShape)
    Row(modifier.height(height ?: if (small) 32.dp else 48.dp)
        .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
        .then(fill).pressClick(0.98f, enabled, title, onClick)
        .padding(horizontal = if (small) 14.dp else 22.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        if (icon != null) Icon(icon, null, Modifier.size(if (small) 14.dp else 18.dp), tint = fg)
        Text(title, color = fg, fontSize = if (small) 13.sp else 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** `.mini`: small accent capsule action. */
@Composable
fun MiniButton(title: String, onClick: () -> Unit) {
    val c = IdjThemeColors
    Box(Modifier.height(30.dp).clip(CircleShape).background(Color.Transparent).border(0.8.dp, c.accentLine, CircleShape).pressClick(label = title, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) { Text(title, color = c.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}

// MARK: nav / search / headers

/** `.nav`: 44 dp bar, 96 dp side slots, centred serif title, bottom hairline. */
@Composable
fun DSNavBar(title: String, modifier: Modifier = Modifier, titleAlpha: Float = 1f, leading: @Composable () -> Unit = {}, trailing: @Composable () -> Unit = {}) {
    val c = IdjThemeColors
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp)
            .drawBehind {
                drawLine(c.hairline, Offset(0f, size.height - 0.7.dp.toPx()), Offset(size.width, size.height - 0.7.dp.toPx()), strokeWidth = 0.7.dp.toPx())
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterStart) { leading() }
        Text(title, Modifier.weight(1f).graphicsLayer { alpha = titleAlpha }, color = c.text, fontFamily = FontFamily.Serif, fontSize = 17.sp, fontWeight = FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Box(Modifier.width(96.dp), contentAlignment = Alignment.CenterEnd) { trailing() }
    }
}

/** `.search`: 46 dp glass capsule (placeholder only; the real field lives in the search screens). */
@Composable
fun DSSearchBar(placeholder: String = "搜索你想看的作品", modifier: Modifier = Modifier, ink: Color? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    val c = IdjThemeColors
    Row(modifier.fillMaxWidth().height(46.dp).clip(CircleShape).background(if (c.dark) Color.Transparent else c.chip).border(0.8.dp, c.hairline, CircleShape).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = ink ?: c.accent)
        Text(placeholder, Modifier.weight(1f), color = ink ?: c.secondary, fontSize = 16.sp, maxLines = 1)
        trailing()
    }
}

/**
 * Editorial column head: serif title, optional tracked uppercase subtitle
 * ([note]), and a hairline rule running to the trailing slot. No sparkle,
 * no hand-drawn underline.
 *
 * [editorialPlain] is the home-shelf variant (reference layout): no long
 * hairline rule, a slightly smaller serif title (17 sp vs 19 sp), the
 * English [note] still tracked uppercase under the title, and the trailing
 * slot pushed to the right edge — pass the wording there, e.g.
 * `MoreLink("查看全部") { … }` or `MoreLink("更多") { … }` ([MoreLink]'s
 * own default stays "全部"). The default (`false`) keeps the existing
 * appearance and behaviour exactly for the ~20 shared callers （听书/小说/
 * TVBox/详情/我的）; only home shelves and their previews opt in.
 *
 * [compact] is the home height-budget tier (home shelves only): the
 * 17sp title stays weight 400 (IdjSerifFamily has no heavier档) with
 * tight tracking on a 20sp line, the English [note] steps down 10 -> 9sp on a 10sp line directly under
 * it — head height 30dp, so 10 top + 30 head + 6 gap = the 46dp
 * section segment (was 54dp; the 8dp compensates the taller hero).
 * Default (`false`) is pixel-identical for every existing caller.
 */
@Composable
fun SectionHeader2(title: String, note: String? = null, inset: Dp = 16.dp, editorialPlain: Boolean = false, compact: Boolean = false, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val c = IdjThemeColors
    Row(modifier.fillMaxWidth().padding(horizontal = inset), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Plain: the title column takes the free width so the trailing slot
        // stays pinned right without the hairline; a long title ellipsises
        // instead of squeezing it. Default: column wraps, hairline fills.
        Column(if (editorialPlain) Modifier.weight(1f) else Modifier) {
            Text(
                title, color = c.text, fontFamily = IdjSerifFamily,
                fontSize = if (editorialPlain) 17.sp else 19.sp,
                lineHeight = if (compact) 20.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                letterSpacing = if (compact) (-0.3).sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                fontWeight = FontWeight.Normal, maxLines = 1,
                overflow = if (editorialPlain) TextOverflow.Ellipsis else TextOverflow.Clip,
            )
            if (note != null) Text(
                note.uppercase(), color = if (editorialPlain) c.tertiary else c.accent,
                fontSize = if (compact) 9.sp else 10.sp, fontWeight = FontWeight.Medium,
                lineHeight = if (compact) 10.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                letterSpacing = 0.16.em, maxLines = 1,
                overflow = if (editorialPlain) TextOverflow.Ellipsis else TextOverflow.Clip,
                modifier = Modifier.padding(top = if (compact) 0.dp else 2.dp),
            )
        }
        if (!editorialPlain) Box(Modifier.weight(1f).height(0.7.dp).background(c.hairline))
        trailing()
    }
}

/**
 * "全部 ›" (`.more`). [compact] is the home-shelf tier only: the label
 * steps down 13 -> 11sp (chevron 14 -> 12dp) to sit under the compact
 * [SectionHeader2] without outweighing its 9sp English note. Default
 * (`false`) keeps every existing caller pixel-identical.
 */
@Composable
fun MoreLink(title: String = "全部", icon: ImageVector? = null, compact: Boolean = false, onClick: () -> Unit) {
    val c = IdjThemeColors
    Row(Modifier.pressClick(label = title, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp).padding(end = 3.dp), tint = c.secondary)
        Text(title, color = c.secondary, fontSize = if (compact) 11.sp else 13.sp)
        if (icon == null) Icon(Icons.Rounded.ChevronRight, null, Modifier.size(if (compact) 12.dp else 14.dp), tint = if (compact) c.secondary else c.accent)
    }
}

/** `.tag`: neutral 20 dp label. */
@Composable
fun DSTag(text: String) {
    val c = IdjThemeColors
    Box(Modifier.height(20.dp).clip(RoundedCornerShape(4.dp)).background(Color.Transparent).border(0.7.dp, c.hairline, RoundedCornerShape(4.dp)).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
        Text(text, color = c.secondary, fontSize = 11.sp, maxLines = 1)
    }
}

enum class StatusTone { Ok, Warn, Muted, Accent }

/** `.st`: status label. */
@Composable
fun DSStatus(text: String, tone: StatusTone) {
    val c = IdjThemeColors
    val (fg, bg) = when (tone) {
        StatusTone.Ok -> c.ok to c.okSoft; StatusTone.Warn -> c.accentWarm to c.warmSoft
        StatusTone.Muted -> c.tertiary to c.glass; StatusTone.Accent -> c.accent to c.accentSoft
    }
    Box(Modifier.height(20.dp).clip(RoundedCornerShape(4.dp)).background(bg).border(0.7.dp, fg.copy(alpha = 0.35f), RoundedCornerShape(4.dp)).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** `.bar`: 3 dp progress track. */
@Composable
fun DSProgressBar(value: Float, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    val v = animateFloatAsState(value.coerceIn(0f, 1f), label = "bar")
    Box(modifier.fillMaxWidth().height(2.dp).clip(CircleShape).drawBehind {
        drawRect(c.hairline)
        if (v.value > 0f) drawRoundRect(c.accent, size = androidx.compose.ui.geometry.Size(size.width * v.value, size.height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f, size.height / 2f))
    })
}

/** `.dot` / `.lico`: fine-line icon well — transparent fill, hairline/gold rim, gold glyph. */
@Composable
fun IconWell(icon: ImageVector, size: Dp = 34.dp, corner: Dp? = null) {
    val c = IdjThemeColors
    val shape = RoundedCornerShape(corner ?: (size / 2))
    Box(
        Modifier.size(size).clip(shape).background(Color.Transparent)
            .border(0.8.dp, c.accentLine, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint = c.accent)
    }
}

// MARK: posters

/** Rank numeral: serif italic, gold / warm silver / bronze for the top 3. */
@Composable
fun RankNumeral(rank: Int, size: Int = 20, modifier: Modifier = Modifier) {
    val c = IdjThemeColors
    Text("$rank", modifier, color = c.rankColor(rank), fontFamily = FontFamily.Serif, fontSize = size.sp, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic, maxLines = 1)
}

/**
 * Poster, borderless with theme thumb radius, bottom scrim, serif-italic
 * gold rank numeral. [corner] null (the default) means the theme
 * radiusThumb; an explicit value — including exactly 12.dp, the home
 * card corner — is honoured as-is. (12.dp used to be the sentinel for
 * radiusThumb, which made a true 12dp corner unexpressible.)
 */
@Composable
fun PosterArt(url: String, modifier: Modifier = Modifier, corner: Dp? = null, rank: Int? = null, badge: String? = null) {
    val c = IdjThemeColors
    val context = LocalContext.current
    val r = corner ?: c.radiusThumb
    // Per-request crossfade(false) overrides the app-wide ImageLoader
    // crossfade(true): posters stream in during scroll, and each fade is a
    // main-thread animation competing with the scroll frames.
    val request = remember(url, context) {
        ImageRequest.Builder(context).data(url).crossfade(false).build()
    }
    Box(modifier.clip(RoundedCornerShape(r)).background(c.thumb)) {
        AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.46f to Color.Transparent, 1f to Color(0xFF0D0B09).copy(0.62f))))
        if (rank != null) {
            val medal = when (rank) { 1 -> Color(0xFFD9B98C); 2 -> Color(0xFFC9BFAE); 3 -> Color(0xFFB07A4F); else -> Color(0xFFEFE8DC) }
            Text(
                "$rank",
                Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 4.dp),
                color = medal,
                fontFamily = FontFamily.Serif,
                fontSize = if (rank <= 3) 20.sp else 16.sp,
                fontWeight = FontWeight.Normal,
                fontStyle = FontStyle.Italic,
                maxLines = 1,
            )
        }
        if (!badge.isNullOrEmpty()) Text(badge, Modifier.align(Alignment.BottomStart).padding(8.dp), color = Color(0xFFEFE8DC).copy(0.92f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }

}
