package com.iduanju.jiebudiao.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import com.iduanju.jiebudiao.core.novel.NovelHit

@Composable
internal fun NovelHeader(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        PlainIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = onBack)
        Text(title, Modifier.weight(1f), color = IdjThemeColors.text, style = IdjType.navigationTitle,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

@Composable
internal fun <Item> NovelStrip(items: List<Item>, current: Item?, label: (Item) -> String, modifier: Modifier = Modifier,
                             onSelect: (Item) -> Unit) {
    val colors = IdjThemeColors
    val state = rememberLazyListState()
    LaunchedEffect(current, items) {
        val index = items.indexOf(current)
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == index && it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }) {
            state.scrollToItem(index)
        }
    }
    LazyRow(modifier, state = state, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(items) { item ->
            val selected = current == item
            Box(Modifier.selectable(selected, role = Role.Tab) { onSelect(item) }.sizeIn(minHeight = 48.dp, minWidth = 48.dp),
                contentAlignment = Alignment.Center) {
                Text(label(item), Modifier.widthIn(max = 190.dp)
                    .background(if (selected) colors.surface else Color.Transparent, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
                    color = if (selected) colors.text else colors.secondary, style = IdjType.action,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun NovelWindow(onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest=onBack, properties=DialogProperties(usePlatformDefaultWidth=false, decorFitsSystemWindows=false)) {
        val view = LocalView.current
        val dark = IdjThemeColors.dark
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            }
        }
        Box(Modifier.fillMaxSize().background(IdjThemeColors.bg), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize().navigationBarsPadding().imePadding(), content = content)
        }
    }
}

@Composable
internal fun NovelPage(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    NovelWindow(onBack) {
        NovelHeader(title, onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
    }
}

@Composable
internal fun Modifier.novelPaper(radius: Dp = 18.dp): Modifier {
    val colors = IdjThemeColors
    val shape = RoundedCornerShape(radius)
    return dropShadow(shape, Shadow(18.dp, if (colors.dark) Color(0x46061421) else Color(0x19163B54), offset = DpOffset(0.dp, 6.dp)))
        .background(colors.surface, shape)
}

@Composable
internal fun NovelPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().novelPaper().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
internal fun NovelCover(book: NovelHit, width: Dp, featured: Boolean = false, tilt: Float = 0f) {
    val dark = IdjThemeColors.dark
    val shade = if (featured) Shadow(24.dp, if (dark) Color(0x75061320) else Color(0x30113B54), offset = DpOffset(0.dp, 12.dp))
        else Shadow(8.dp, if (dark) Color(0x48071522) else Color(0x1D153854), offset = DpOffset(0.dp, 3.dp))
    NovelPoster(book, Modifier.width(width).aspectRatio(.71f).graphicsLayer {
        rotationZ = tilt
        rotationY = if (tilt != 0f) 8f else 0f
        cameraDistance = 580.dp.toPx()
    }.dropShadow(RoundedCornerShape(6.dp), shade), corner = 6.dp, thumb = width)
}
