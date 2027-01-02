package com.iduanju.jiebudiao.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint as BitmapPaint
import android.graphics.Rect as BitmapRect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import com.iduanju.jiebudiao.data.WallpaperPhoto
import com.iduanju.jiebudiao.data.WallpaperStore
import com.iduanju.jiebudiao.ui.components.SystemBarIcons
import com.iduanju.jiebudiao.ui.home.findActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal val LocalHomeWallpaper = compositionLocalOf<HomeWallpaper?> { null }
internal val wallGlassColors: IdjColors @Composable get() = LocalHomeWallpaper.current?.colors ?: IdjThemeColors

private fun Bitmap.lensBrush(viewport: IntSize, size: Size, origin: IntOffset): Brush {
    val bend = size.minDimension * .18f
    val scaleX = size.width / (size.width + bend)
    val scaleY = size.height / (size.height + bend)
    val center = size.center
    val anchor = origin.toOffset() + center
    val clamp = android.graphics.Shader.TileMode.CLAMP
    val shader = BitmapShader(this, clamp, clamp)
    shader.setLocalMatrix(Matrix().apply {
        setScale(viewport.width * scaleX / width, viewport.height * scaleY / height)
        postTranslate(center.x - anchor.x * scaleX, center.y - anchor.y * scaleY)
    })
    return ShaderBrush(shader)
}

internal class HomeWallpaper(
    val photo: WallpaperPhoto, viewport: IntSize, density: Float, skin: SkinDefinition, val night: Boolean, statusBarHeight: Int,
) {
    val lighting: WallpaperLighting
    val colors get() = lighting.colors
    val tints: Map<WallRole, Paint>
    val frost: ImageBitmap
    val rim: Bitmap

    init {
        val source = photo.bitmap
        val crop = wallpaperCrop(source.width, source.height, viewport, photo.focus)
        val width = minOf(crop.width, (viewport.width / density).roundToInt().coerceAtLeast(1))
        val height = minOf(crop.height, (viewport.height / density).roundToInt().coerceAtLeast(1))
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val paint = BitmapPaint(BitmapPaint.FILTER_BITMAP_FLAG).apply { alpha = (photo.visibility * 255).roundToInt() }
        Canvas(bitmap).apply {
            drawColor(skin.branch(night).base.bg.toArgb())
            drawBitmap(source, BitmapRect(crop.left, crop.top, crop.right, crop.bottom), BitmapRect(0, 0, width, height), paint)
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        lighting = WallpaperLighting(pixels, width, height, viewport, density, skin, night, statusBarHeight)
        tints = WallRole.entries.associateWith { role -> Paint().apply { colorFilter = ColorFilter.tint(lighting.ink.color(role)) } }
        val grid = lighting.gridSize
        rim = Bitmap.createBitmap(lighting.reflections, grid.width, grid.height, Bitmap.Config.ARGB_8888)
        val frostSize = lighting.frostSize
        frost = Bitmap.createBitmap(lighting.frostLayer(), frostSize.width, frostSize.height, Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberHomeWallpaper(store: WallpaperStore, viewport: IntSize, visible: Boolean): HomeWallpaper? {
    if (!store.enabled || viewport.width <= 0 || viewport.height <= 0) return null
    if (visible && store.photo == null) LaunchedEffect(store) { store.load() }
    val photo = store.photo ?: return null
    val skin = LocalSkin.current
    val night = IdjThemeColors.dark
    val density = LocalDensity.current
    val statusBarHeight = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
    val cached = remember(photo, viewport, density.density, skin, night, statusBarHeight) { mutableStateOf<HomeWallpaper?>(null) }
    if (!visible) return null
    LaunchedEffect(cached) {
        if (cached.value == null) {
            cached.value = withContext(Dispatchers.Default) {
                HomeWallpaper(photo, viewport, density.density, skin, night, statusBarHeight)
            }
        }
    }
    return cached.value
}

@Composable
internal fun HomeWallpaperBars(wall: HomeWallpaper) {
    val density = LocalDensity.current
    val top = WindowInsets.statusBars.getTop(density)
    val bottom = WindowInsets.navigationBars.getBottom(density)
    val statusLight = remember(wall, top) { wall.lighting.lightBarIcons(top, bottom = false) }
    val navigationLight = remember(wall, bottom) { wall.lighting.lightBarIcons(bottom, bottom = true) }
    SystemBarIcons(LocalContext.current.findActivity()?.window, statusLight, navigationLight)
}

internal fun Modifier.wallpaperImage(photo: WallpaperPhoto?, base: Color): Modifier {
    if (photo == null) return background(base)
    val image = photo.bitmap.asImageBitmap()
    return background(base).drawBehind {
        val viewport = size.toIntSize()
        if (viewport.width == 0 || viewport.height == 0) return@drawBehind
        val crop = wallpaperCrop(image.width, image.height, viewport, photo.focus)
        drawImage(image, crop.topLeft, crop.size, dstSize = viewport, alpha = photo.visibility)
    }
}

@Composable
internal fun Modifier.homeBackground(base: Color): Modifier = if (LocalHomeWallpaper.current == null) background(base) else this

@Composable
internal fun Modifier.wallGlass(shape: Shape, lens: Boolean = false, joined: Boolean = false): Modifier {
    val wall = LocalHomeWallpaper.current ?: return this
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    val viewport = wall.lighting.viewport
    val light = wall.lighting.lightX
    val contact = if (lens) dropShadow(shape, Shadow(radius = 6.dp, color = wall.colors.heroShadow,
        offset = DpOffset(0.dp, 2.dp))) else this
    return contact.onGloballyPositioned { origin = it.positionInRoot().round() }.clip(shape).drawWithCache {
        val top = Size(size.width, minOf(16.dp.toPx(), size.height * .4f))
        val fade = if (joined || top.isEmpty()) null else Brush.verticalGradient(
            0f to Color.White, .5f to Color.White.copy(alpha = .25f), 1f to Color.Transparent, endY = top.height)
        val glow = fade?.let {
            val sheen = Color.White.copy(alpha = if (wall.night) .04f else .12f)
            val highlight = Brush.radialGradient(listOf(sheen, sheen.copy(alpha = 0f)),
                Offset(size.width * light, 0f), size.width * .7f)
            Brush.composite(highlight, it, BlendMode.DstIn)
        }
        val refraction = if (lens && fade != null) {
            Brush.composite(wall.rim.lensBrush(viewport, size, origin), fade, BlendMode.DstIn)
        } else null
        onDrawBehind {
            drawImage(wall.frost, dstOffset = -origin, dstSize = viewport)
            if (refraction != null) drawRect(refraction, size = top, alpha = if (wall.night) .06f else .09f)
            if (glow != null) drawRect(glow, size = top)
        }
    }
}

@Composable
internal fun Color.wallHeaderInk(role: WallRole = WallRole.Title, trailing: Boolean = false): Color {
    val lighting = LocalHomeWallpaper.current?.lighting ?: return this
    val right = trailing != (LocalLayoutDirection.current == LayoutDirection.Rtl)
    return (if (right) lighting.headerRight else lighting.headerLeft).color(role)
}

@Composable
internal fun Color.wallInk(role: WallRole = WallRole.Title): Color = LocalHomeWallpaper.current?.lighting?.ink?.color(role) ?: this

@Composable
internal fun Modifier.wallInk(role: WallRole = WallRole.Title): Modifier {
    val wall = LocalHomeWallpaper.current ?: return this
    val tint = wall.tints.getValue(role)
    return drawWithCache {
        val layer = Rect(Offset.Zero, size).inflate(2.dp.toPx())
        onDrawWithContent {
            drawContext.canvas.withSaveLayer(layer, tint) { drawContent() }
        }
    }
}
