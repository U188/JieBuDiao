package com.iduanju.jiebudiao.ui.profile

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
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
        return androidx.compose.runtime.remember(saturation) {
            ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(saturation) })
        }
    }

@Composable
internal fun Modifier.profileCover(): Modifier {
    val colors = IdjThemeColors
    if (!homeSkin.profileToned) return background(colors.surface)
    val wash = lerp(colors.surface, colors.accent, if (colors.dark) .24f else .16f)
    return background(Brush.linearGradient(0f to colors.surface, .55f to colors.selectionFill, 1f to wash))
}

@Composable
internal fun Modifier.profileIllustratedSurface(): Modifier {
    val colors = IdjThemeColors
    if (homeSkin.profileToned) return profileCover()
    return background(Brush.linearGradient(listOf(colors.surface, colors.hairline)))
}

@Composable
internal fun Modifier.profileLayer(hero: Boolean = false): Modifier {
    val shape = RoundedCornerShape(if (hero) 22.dp else 18.dp)
    val shadow = if (hero) Shadow(24.dp, Color(0x2917354B), offset = DpOffset(0.dp, 10.dp))
        else Shadow(16.dp, Color(0x1C223F55), offset = DpOffset(0.dp, 6.dp))
    return dropShadow(shape, shadow).clip(shape)
        .then(if (IdjThemeColors.dark) Modifier.border(1.dp, IdjThemeColors.glassBorder, shape) else Modifier)
}

@Composable
internal fun ProfileHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    val colors = IdjThemeColors
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        val toned = homeSkin.profileToned
        PlainIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "返回",
            Modifier.background(if (toned) colors.selectionFill else colors.surface, CircleShape),
            tint = if (toned) colors.accent else colors.text, onClick = onBack)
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
    BoxWithConstraints(Modifier.fillMaxWidth().background(if (solid) colors.surface else colors.hairline, RoundedCornerShape(15.dp)).padding(horizontal = 4.dp)) {
        val compact = labels.size > 3
        val minWidth = maxOf(DesignTokens.Icons.target, (if (solid) 49.dp else 37.dp) * scale)
        val capacity = if (compact) (maxWidth / minWidth).toInt() else labels.size
        ProfileChoiceRows(labels, capacity) { index, label ->
            ProfileChoice(label, selected == index, Modifier.weight(1f),
                fill = if (solid) colors.selectionFill else colors.surface,
                ink = if (solid) colors.accent else colors.text, compact = compact) { onSelect(index) }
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
    label: String, active: Boolean, modifier: Modifier = Modifier, fill: Color = IdjThemeColors.selectionFill,
    ink: Color = IdjThemeColors.accent, compact: Boolean = true, onSelect: () -> Unit,
) {
    val amount by animateFloatAsState(if (active) 1f else 0f,
        if (LocalReduceMotion.current) snap() else tween(DesignTokens.Motion.STATE_MS), label = "profileChoice")
    Box(modifier.clip(RoundedCornerShape(12.dp)).selectable(active, role = Role.Tab, onClick = onSelect)
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(vertical = 4.dp)
        .background(fill.copy(alpha = amount), RoundedCornerShape(12.dp)).padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center) {
        Text(label, color = lerp(IdjThemeColors.secondary, ink, amount), textAlign = TextAlign.Center,
            style = if (compact) profileSubtitle else IdjType.action,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
internal fun Modifier.clipProfilePanel(first: Boolean = true, last: Boolean = true): Modifier {
    val top = if (first) 18.dp else 0.dp
    val bottom = if (last) 18.dp else 0.dp
    return clip(RoundedCornerShape(top, top, bottom, bottom)).background(IdjThemeColors.surface)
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
        val colors = IdjThemeColors
        Text(title, Modifier.semantics { heading() }, color = if (homeSkin.profileToned && colors.overlayColors != null) colors.accent else colors.text,
            style = IdjType.sectionTitle, fontWeight = FontWeight.Bold)
        end(this)
    }
}

@Composable
internal fun ProfileNote(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp, vertical = 8.dp), color = IdjThemeColors.tertiary, style = IdjType.meta)
}

@Composable
internal fun ProfileScene(content: @Composable BoxScope.() -> Unit) {
    val height = (LocalConfiguration.current.screenHeightDp.dp * .18f).coerceIn(108.dp, 175.dp)
    Box(Modifier.fillMaxWidth().padding(bottom = 16.dp).height(height).profileLayer(hero = true)) {
        Image(painterResource(R.drawable.profile_coast), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        if (homeSkin.profileToned) {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, IdjThemeColors.accent.copy(alpha = .36f)))))
        }
        content()
    }
}
