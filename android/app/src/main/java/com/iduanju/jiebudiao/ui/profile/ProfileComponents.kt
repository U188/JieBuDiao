package com.iduanju.jiebudiao.ui.profile

import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.wallGlass
import com.iduanju.jiebudiao.ui.theme.WallRole

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.RenderVectorGroup
import androidx.compose.ui.graphics.vector.VectorConfig
import androidx.compose.ui.graphics.vector.VectorProperty
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.R
import com.iduanju.jiebudiao.ui.LocalBottomInset
import com.iduanju.jiebudiao.ui.components.DesignTokens
import com.iduanju.jiebudiao.ui.components.LocalReduceMotion
import com.iduanju.jiebudiao.ui.components.PlainIconButton
import com.iduanju.jiebudiao.ui.components.WallCaption
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.ui.theme.LocalSkin
import com.iduanju.jiebudiao.ui.theme.homeSkin

internal val profileHeroTitle = IdjType.heroTitle.copy(fontSize = 24.sp, lineHeight = 32.sp)
internal val profileRowTitle = IdjType.category.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
internal val profileSubtitle = IdjType.meta.copy(fontSize = 13.sp, lineHeight = 18.sp)
internal val profileArtFilter: ColorFilter
    @Composable get() {
        val saturation = LocalSkin.current.artSaturation
        val tint = homeSkin.profileHero.artTint
        return remember(saturation, tint) {
            ColorFilter.colorMatrix(ColorMatrix().apply {
                setToSaturation(saturation)
                if (tint != null) {
                    val channels = floatArrayOf(tint.red, tint.green, tint.blue)
                    for (row in channels.indices) {
                        for (column in 0..2) this[row, column] *= .80f
                        this[row, 4] = channels[row] * 51f
                    }
                }
            })
        }
    }

@Composable
internal fun Modifier.profileCover(): Modifier = background(IdjThemeColors.card)

@Composable
internal fun Modifier.profileIllustratedSurface(): Modifier = background(homeSkin.profileIllustration)

@Composable
internal fun Modifier.profileLayer(hero: Boolean = false): Modifier {
    val shape = RoundedCornerShape(if (hero) 22.dp else 18.dp)
    val shadow = if (hero) Shadow(24.dp, Color(0x2917354B), offset = DpOffset(0.dp, 10.dp))
        else Shadow(16.dp, Color(0x1C223F55), offset = DpOffset(0.dp, 6.dp))
    return dropShadow(shape, shadow).clip(shape)
        .then(if (IdjThemeColors.dark) Modifier.border(1.dp, IdjThemeColors.glassBorder, shape) else Modifier)
}

@Composable
internal fun CompactHeaderIcon(
    icon: ImageVector, label: String, background: Color = Color.Transparent, tint: Color = IdjThemeColors.text,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    val modifier = if (background == Color.Transparent) Modifier else {
        val fill = if (enabled) background else IdjThemeColors.surface
        Modifier.drawBehind { drawCircle(fill, radius = 18.dp.toPx()) }
    }
    PlainIconButton(icon, label, modifier, tint = tint, iconSize = 18.dp, enabled = enabled, onClick = onClick)
}

@Composable
internal fun ProfileHeader(
    title: String, onBack: () -> Unit, compactIcons: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        if (compactIcons) {
            CompactHeaderIcon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "返回", background = colors.surface, onClick = onBack)
        } else {
            PlainIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "返回",
                Modifier.background(colors.surface, CircleShape), tint = colors.text, onClick = onBack)
        }
        Text(title, Modifier.weight(1f).padding(start = 10.dp).semantics { heading() }, color = colors.text,
            style = IdjType.navigationTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun ProfilePage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.(Boolean) -> Unit) {
    val colors = IdjThemeColors
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.bg).statusBarsPadding().padding(bottom = LocalBottomInset.current),
        contentAlignment = Alignment.TopCenter) {
        val pin = maxHeight >= 450.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(Modifier.widthIn(max = 540.dp).fillMaxSize().padding(horizontal = 16.dp)) {
            ProfileHeader(title, onBack)
            content(pin)
        }
    }
}

@Composable
internal fun ProfileSettingsPage(
    title: String, onBack: () -> Unit, tab: Int = 0, top: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    ProfilePage(title, onBack) { pin ->
        if (pin) top()
        key(tab) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
                if (!pin) top()
                content()
            }
        }
    }
}

@Composable
internal fun ProfileTabs(labels: List<String>, selected: Int, solid: Boolean = false, onSelect: (Int) -> Unit) {
    val colors = IdjThemeColors
    val scale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(15.dp)).padding(horizontal = 4.dp)) {
        val compact = labels.size > 3
        val minWidth = maxOf(DesignTokens.Icons.target, (if (solid) 49.dp else 37.dp) * scale)
        val capacity = if (compact) (maxWidth / minWidth).toInt() else labels.size
        ProfileChoiceRows(labels, capacity) { index, label ->
            ProfileChoice(label, selected == index, Modifier.weight(1f), compact = compact) { onSelect(index) }
        }
    }
}

@Composable
internal fun <T> ProfileChoiceRows(items: List<T>, capacity: Int, choice: @Composable RowScope.(Int, T) -> Unit) {
    val columns = capacity.coerceAtLeast(1)
    val lines = (items.size + columns - 1) / columns
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(lines) { line ->
            val start = line * (items.size / lines) + minOf(line, items.size % lines)
            val end = start + items.size / lines + if (line < items.size % lines) 1 else 0
            Row(Modifier.fillMaxWidth()) {
                for (index in start until end) choice(index, items[index])
            }
        }
    }
}

@Composable
internal fun ProfileChoice(
    label: String, active: Boolean, modifier: Modifier = Modifier, compact: Boolean = true, onSelect: () -> Unit,
) {
    val colors = IdjThemeColors
    val amount by animateFloatAsState(if (active) 1f else 0f,
        if (LocalReduceMotion.current) snap() else tween(DesignTokens.Motion.STATE_MS), label = "profileChoice")
    Box(modifier.clip(RoundedCornerShape(12.dp)).selectable(active, role = Role.Tab, onClick = onSelect)
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(vertical = 4.dp)
        .background(colors.selectionFill.copy(alpha = colors.selectionFill.alpha * amount), RoundedCornerShape(12.dp)).padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = lerp(colors.secondary, colors.accent, amount), textAlign = TextAlign.Center,
            style = if (compact) profileSubtitle else IdjType.action,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
internal fun Modifier.clipProfilePanel(first: Boolean = true, last: Boolean = true): Modifier {
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    return if (LocalHomeWallpaper.current != null) wallGlass(shape) else clip(shape).background(IdjThemeColors.surface)
}

@Composable
internal fun ProfileCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clipProfilePanel(), content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileSection(title: String, compact: Boolean = false, end: @Composable RowScope.() -> Unit = {}) {
    FlowRow(Modifier.fillMaxWidth().padding(start = 2.dp, top = if (compact) 16.dp else 24.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        WallCaption(title, Modifier.semantics { heading() }, role = WallRole.Section, color = IdjThemeColors.text,
            style = IdjType.sectionTitle, fontWeight = FontWeight.Bold)
        end(this)
    }
}

@Composable
internal fun ProfileNote(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp, vertical = 8.dp), color = IdjThemeColors.tertiary, style = IdjType.meta)
}

private class CoastFill(private val brush: Brush) : VectorConfig {
    @Suppress("UNCHECKED_CAST")
    override fun <Value> getOrDefault(property: VectorProperty<Value>, defaultValue: Value): Value =
        if (property == VectorProperty.Fill) brush as Value else defaultValue
}

@Composable
internal fun ProfileCoast(modifier: Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val hero = homeSkin.profileHero
    val fills = remember(hero) {
        buildMap {
            hero.skyFill?.let { put("sky", CoastFill(it)) }
            hero.bayFill?.let { put("bay", CoastFill(it)) }
        }
    }
    val painter = with(ImageVector.vectorResource(R.drawable.profile_coast)) {
        rememberVectorPainter(defaultWidth, defaultHeight, viewportWidth, viewportHeight, autoMirror = false) { _, _ ->
            RenderVectorGroup(root, fills)
        }
    }
    Image(painter, null, modifier, contentScale = contentScale, colorFilter = hero.artTint?.let { profileArtFilter })
}

@Composable
internal fun ProfileScene(content: @Composable BoxScope.() -> Unit) {
    val height = (LocalConfiguration.current.screenHeightDp.dp * .18f).coerceIn(108.dp, 175.dp)
    Box(Modifier.fillMaxWidth().padding(bottom = 16.dp).height(height).profileLayer(hero = true)) {
        ProfileCoast(Modifier.matchParentSize())
        homeSkin.profileSceneShade?.let { Box(Modifier.matchParentSize().background(it)) }
        content()
    }
}
