package com.iduanju.jiebudiao.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

@Composable
internal fun ColumnScope.MusicM4PlaylistPicker(track: MusicTrack, close: () -> Unit) {
    val store = IdjApp.instance.musicStore
    val colors = IdjThemeColors
    val list = rememberLazyListState()
    val playlists = remember(store.playlists) { store.playlists.filterNot { it.isCloud } }
    val included = remember(playlists, track.id) {
        playlists.filter { sheet -> sheet.tracks.any { it.id == track.id } }.mapTo(HashSet()) { it.id }
    }
    var chosen by rememberSaveable(track.id) { mutableStateOf(emptyList<String>()) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val selected = playlists.filter { it.id in chosen && it.id !in included }
    LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list) {
        item { M4TrackStub(track, false) }
        item {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("本机歌单", Modifier.weight(1f), style = IdjType.workTitle, color = colors.text)
                TextButton({ creating = !creating }) {
                    if (!creating) Icon(Icons.Filled.Add, null, Modifier.size(19.dp), tint = colors.accent)
                    Text(if (creating) "取消" else "新建", style = IdjType.action, color = colors.accent)
                }
            }
            if (creating) {
                val requester = remember { FocusRequester() }
                val duplicate = playlists.any { it.name == name.trim() }
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassTextField(name, { name = it }, Modifier.weight(1f), placeholder = "给歌单取个名字",
                        fieldModifier = Modifier.focusRequester(requester), error = if (duplicate) "歌单已存在" else null)
                    LibraryAction("创建", enabled = name.isNotBlank() && !duplicate) {
                        val sheet = store.createPlaylist(name.trim())
                        chosen = chosen + sheet.id
                        name = ""
                        creating = false
                        list.requestScrollToItem(0)
                    }
                }
                LaunchedEffect(Unit) { requester.requestFocus() }
            }
        }
        items(playlists, key = { it.id }) { sheet ->
            val added = sheet.id in included
            val checked = !added && sheet.id in chosen
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).toggleable(checked || added, enabled = !added,
                role = Role.Checkbox) { chosen = if (it) chosen + sheet.id else chosen - sheet.id },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                PlaylistPocket(sheet, track, checked)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(sheet.name, style = IdjType.workTitle, color = if (added) colors.secondary else colors.text,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${sheet.displayTrackCount} 首", style = IdjType.meta, color = colors.secondary)
                }
                if (added) Text("已加入", style = IdjType.meta, color = colors.secondary)
                else Box(Modifier.size(23.dp).then(if (checked) Modifier.background(colors.accent, CircleShape)
                    else Modifier.border(1.dp, colors.tertiary, CircleShape)), contentAlignment = Alignment.Center) {
                    if (checked) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = colors.onAccent)
                }
            }
        }
    }
    GlassButton(if (selected.isEmpty()) "选择歌单" else "加入 ${selected.size} 个本机歌单",
        Modifier.fillMaxWidth(), shape = CircleShape, enabled = selected.isNotEmpty()) {
        selected.forEach { store.addTrack(track, it.id) }
        close()
        GlassToast.show("已加入 ${selected.size} 个本机歌单")
    }
}

@Composable
private fun PlaylistPocket(sheet: MusicPlaylist, track: MusicTrack, checked: Boolean) {
    val colors = IdjThemeColors
    val tone = when (Math.floorMod(sheet.id.hashCode(), 4)) {
        0 -> Color(0xFFB58A69)
        1 -> Color(0xFF8B82B6)
        2 -> Color(0xFF61978D)
        else -> colors.accent
    }
    val tint = lerp(colors.selectionFill, tone, .6f)
    val shape = RoundedCornerShape(4.dp)
    Box(Modifier.size(57.dp, 50.dp), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.fillMaxWidth().height(41.dp).align(Alignment.BottomCenter).background(tint, shape))
        YMCoverImage(sheet.displayCoverURL, Modifier.size(44.dp).rotate(-6f).border(1.dp, colors.surface, shape), corner = 4.dp)
        val cover = @Composable {
            YMCoverImage(track.coverURL, Modifier.size(44.dp).offset(5.dp, (-4).dp).rotate(10f)
                .border(1.dp, colors.surface, shape), corner = 4.dp)
        }
        if (LocalReduceMotion.current) {
            if (checked) cover()
        } else {
            AnimatedVisibility(checked, enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut()) { cover() }
        }
        Canvas(Modifier.matchParentSize().clip(shape)) {
            val flap = Path().apply {
                moveTo(0f, size.height * .42f)
                lineTo(size.width * .34f, size.height * .42f)
                lineTo(size.width * .48f, size.height * .53f)
                lineTo(size.width, size.height * .53f)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(flap, Brush.verticalGradient(listOf(lerp(tint, colors.surface, .6f), tint)))
        }
    }
}
