package com.iduanju.jiebudiao.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType

internal val MusicTrack.m3Title: String
    get() {
        val version = extraMeta?.get("versionName").orEmpty().trim()
        return if (version.isBlank() || title.contains(version, ignoreCase = true)) title else "$title · $version"
    }

internal class M3PlaylistFind(private val list: LazyListState, private val tracks: List<MusicTrack>) {
    private val all = tracks.indices.toList()
    private val searchable by lazy { tracks.map { "${it.m3Title} ${it.artist} ${it.album} ${it.sourceDisplayLabel}".lowercase() } }
    private var index = 0
    private var offset = 0
    var stripHeight = 0
    var open by mutableStateOf(false)
        private set
    var field by mutableStateOf(TextFieldValue())
        private set
    var visible by mutableStateOf(all)
        private set

    fun begin() {
        index = list.firstVisibleItemIndex
        offset = list.firstVisibleItemScrollOffset
        open = true
    }

    fun edit(value: TextFieldValue) {
        val previous = field
        field = value
        if (value.composition != null || (previous.composition == null && value.text == previous.text)) return
        val term = value.text.trim().lowercase()
        if (term.isEmpty()) {
            visible = all
            list.requestScrollToItem(index, offset)
            return
        }
        visible = if (term.matches(Regex("#\\d+"))) {
            listOfNotNull(term.drop(1).toIntOrNull()?.takeIf { it in 1..tracks.size }?.minus(1))
        } else {
            val words = term.split(Regex("\\s+"))
            all.filter { slot -> words.all { it in searchable[slot] } }
        }
        list.requestScrollToItem(1)
    }

    fun close() {
        open = false
        field = TextFieldValue()
        visible = all
        list.requestScrollToItem(index, offset)
    }

    fun locate(trackIndex: Int) {
        if (open) close()
        list.requestScrollToItem(trackIndex + 2, -stripHeight)
    }
}

@Composable
internal fun M3PlaylistTools(
    tracks: List<MusicTrack>, choices: M3PlaylistSelection, find: M3PlaylistFind, sort: () -> Unit, listen: () -> Unit,
) {
    val colors = IdjThemeColors
    val focus = LocalFocusManager.current
    val order = choices.order
    fun finish() {
        focus.clearFocus()
        find.close()
    }
    Column(Modifier.fillMaxWidth().background(colors.bg)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 320.dp * LocalDensity.current.fontScale
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).onSizeChanged { find.stripHeight = it.height },
                verticalAlignment = Alignment.CenterVertically) {
                when {
                    !choices.picking -> Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text("曲目", Modifier.semantics { heading() }, color = colors.text, style = MusicType.section)
                        Text("${tracks.size} 首", Modifier.padding(start = 7.dp), color = colors.secondary, style = IdjType.meta,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    order.isEmpty() -> Text("已选 0 首", Modifier.weight(1f), color = colors.accent, style = IdjType.action)
                    else -> Row(Modifier.weight(1f).heightIn(min = 48.dp).pressClick(onClick = sort),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (!compact) Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy((-11).dp)) {
                            for (slot in order.take(3)) YMCoverImage(tracks[slot].coverURL,
                                Modifier.size(32.dp).border(2.dp, colors.bg, RoundedCornerShape(6.dp)), corner = 6.dp)
                        }
                        Text("${order.size} 首 · 排序", color = colors.accent, style = IdjType.action,
                            fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                IconButton({ if (find.open) finish() else find.begin() }, Modifier.semantics { selected = find.open }) {
                    Icon(Icons.Filled.Search, if (find.open) "结束查找" else "歌单内查找", tint = if (find.open) colors.accent else colors.secondary)
                }
                if (order.isNotEmpty()) M3ListenButton("串听", Modifier, compact, click = listen)
                Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).pressClick {
                    if (choices.picking) choices.cancel() else choices.picking = true
                }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    if (!choices.picking && !compact) Icon(Icons.Filled.LibraryMusic, null, Modifier.padding(end = 5.dp).size(19.dp), tint = colors.accent)
                    Text(if (choices.picking) "取消" else "列表多选", color = colors.accent, style = IdjType.action)
                }
            }
        }
        if (find.open) PlaylistField(find, ::finish)
        Hairline()
    }
}

@Composable
private fun PlaylistField(find: M3PlaylistFind, finish: () -> Unit) {
    val colors = IdjThemeColors
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    val shape = RoundedCornerShape(13.dp)
    LaunchedEffect(Unit) { requester.requestFocus() }
    Row(Modifier.fillMaxWidth().background(colors.surface, shape).border(1.dp, colors.accent, shape).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(find.field, find::edit, Modifier.weight(1f).focusRequester(requester)
            .semantics { contentDescription = "查找歌名、歌手、版本、专辑或序号" },
            textStyle = IdjType.body.copy(color = colors.text, fontSize = 16.sp), singleLine = true,
            cursorBrush = SolidColor(colors.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }), decorationBox = { input ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (find.field.text.isEmpty()) Text("歌名、歌手或 #序号", style = IdjType.action, color = colors.secondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            })
        if (find.field.text.isNotEmpty()) IconButton({ find.edit(TextFieldValue()); requester.requestFocus() }) {
            Icon(Icons.Filled.Close, "清空查找", tint = colors.secondary)
        }
        Box(Modifier.sizeIn(minWidth = 54.dp, minHeight = 48.dp).pressClick(onClick = finish), contentAlignment = Alignment.Center) {
            Text("完成", style = IdjType.action, color = colors.accent)
        }
    }
    if (find.field.text.isNotBlank()) {
        val result = if (find.visible.isEmpty()) "未找到歌曲" else "找到 ${find.visible.size} 首"
        Text(result, Modifier.padding(vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = IdjType.meta, color = colors.secondary)
    }
}

@Composable
internal fun M3PlaylistRow(tracks: List<MusicTrack>, index: Int, local: Boolean, choices: M3PlaylistSelection, active: Boolean) {
    val track = tracks[index]
    val colors = IdjThemeColors
    val player = IdjApp.instance.musicPlayer
    val playing = active && player.isPlaying
    val picking = choices.picking
    val rank = choices.order.indexOf(index) + 1
    var info by remember { mutableStateOf(false) }
    var actions by remember { mutableStateOf(false) }
    fun play() {
        if (active) player.togglePlayPause() else player.play(track, tracks)
    }
    val verb = when {
        picking -> if (rank > 0) "移除串听第 $rank 首" else "选入串听"
        playing -> "暂停"
        active -> "继续播放"
        else -> "从这首播放"
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 320.dp
        val withDuration = maxWidth >= 286.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val press = if (picking) Modifier.semantics { selected = rank > 0 }.pressClick(.99f) { choices.toggle(index) }
                else Modifier.pressLongClick(.99f, onClick = ::play, onLongClick = { actions = true })
            Row(Modifier.weight(1f).heightIn(min = 73.dp).semantics { onClick(verb, null) }.then(press).padding(vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(if (narrow) 7.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (active) Icon(if (playing) Icons.Filled.GraphicEq else Icons.Filled.Pause, "当前曲目，第 ${index + 1} 首",
                    Modifier.size(21.dp), tint = colors.accent)
                else Text((index + 1).toString().padStart(2, '0'), Modifier.widthIn(min = 21.dp), style = IdjType.meta, color = colors.secondary)
                YMCoverImage(track.coverURL, Modifier.size(if (narrow) 38.dp else 44.dp), corner = 10.dp)
                val credit = listOfNotNull(track.artist, track.album, if (local) track.sourceDisplayLabel else null)
                    .filter(String::isNotBlank).joinToString(" · ")
                M3PlaylistLabel(track.m3Title, credit, Modifier.weight(1f), active || rank > 0)
                if (picking) {
                    val fill = if (rank > 0) colors.accent else colors.bg
                    Box(Modifier.sizeIn(minWidth = 28.dp, minHeight = 28.dp).background(fill, CircleShape)
                        .border(1.dp, if (rank > 0) fill else colors.secondary, CircleShape), contentAlignment = Alignment.Center) {
                        if (rank > 0) Text("$rank", Modifier.padding(3.dp), style = IdjType.meta, color = colors.onAccent)
                    }
                } else if (withDuration && track.duration.isFinite() && track.duration > 0) {
                    Text(track.formattedDuration, style = IdjType.meta, color = colors.secondary)
                }
            }
            if (!picking) IconButton({ info = true }) {
                Icon(Icons.Filled.Info, "歌曲信息，${track.m3Title}", Modifier.size(19.dp), tint = colors.secondary)
            }
        }
        Hairline(Modifier.align(Alignment.BottomStart).padding(start = if (narrow) 73.dp else 83.dp))
    }
    if (actions) TrackMenu(track, tracks) { actions = false }
    if (info) M3TrackInfo(track, "歌单第 ${index + 1} 首", active, { info = false }, { actions = true }, ::play)
}

@Composable
internal fun M3TrackInfo(
    track: MusicTrack, position: String, active: Boolean, dismiss: () -> Unit, actions: () -> Unit, play: () -> Unit,
) {
    val colors = IdjThemeColors
    val playing = active && IdjApp.instance.musicPlayer.isPlaying
    PlayerBottomSheet("歌曲信息", dismiss) {
        M3PlaylistSummary(track.coverURL, track.m3Title, track.artist)
        if (track.album.isNotBlank()) Text("专辑　${track.album}", style = MusicType.body, color = colors.secondary)
        val time = track.formattedDuration.takeIf { track.duration.isFinite() && track.duration > 0 }
        Text(listOfNotNull(track.sourceDisplayLabel, position, time).filter(String::isNotBlank).joinToString(" · "),
            style = IdjType.meta, color = colors.secondary)
        M3Action("歌曲操作", Modifier.fillMaxWidth()) { dismiss(); actions() }
        val label = when { playing -> "暂停"; active -> "继续播放"; else -> "从这首播放" }
        M3ListenButton(label, Modifier.fillMaxWidth(), pause = playing) { dismiss(); play() }
    }
}

@Composable
internal fun M3PlaylistLabel(title: String, credit: String, modifier: Modifier, highlighted: Boolean = false) {
    val colors = IdjThemeColors
    Column(modifier) {
        Text(title, style = MusicType.row,
            color = if (highlighted) colors.accent else colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (credit.isNotBlank()) Text(credit, Modifier.padding(top = 5.dp), style = MusicType.credit,
            color = colors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun M3PlaylistSummary(cover: String, title: String, note: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        YMCoverImage(cover, Modifier.size(76.dp), corner = 11.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = IdjType.navigationTitle, color = IdjThemeColors.text)
            if (note.isNotBlank()) Text(note, Modifier.padding(top = 5.dp), style = MusicType.credit, color = IdjThemeColors.secondary)
        }
    }
}

@Composable
internal fun M3ListenButton(label: String, modifier: Modifier, compact: Boolean = false, pause: Boolean = false,
    capsule: Boolean = false, click: () -> Unit) {
    val colors = IdjThemeColors
    val shape = if (capsule) CircleShape else RoundedCornerShape(13.dp)
    Row(modifier.heightIn(min = 48.dp).pressClick(.98f, onClick = click)
        .padding(vertical = if (capsule) 4.dp else 0.dp).background(colors.accent, shape)
        .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (capsule) 6.dp else 0.dp, Alignment.CenterHorizontally)) {
        if (!compact) Icon(if (pause) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(19.dp), tint = colors.onAccent)
        Text(label, style = IdjType.action, color = colors.onAccent)
    }
}
