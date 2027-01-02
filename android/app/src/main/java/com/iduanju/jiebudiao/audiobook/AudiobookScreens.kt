package com.iduanju.jiebudiao.audiobook

import com.iduanju.jiebudiao.ui.theme.homeBackground
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.core.plugin.*
import com.iduanju.jiebudiao.ui.LocalNavigate
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.home.rootBottomInset
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

internal fun audiobookDetailRoute(book: Audiobook) = "audiobook/book/${Uri.encode(book.pluginId)}/${Uri.encode(book.id)}"

internal fun audioTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%02d:%02d".format(seconds / 60, seconds % 60)
}

internal fun audioError(e: Exception) = (e as? PluginException)?.friendly ?: e.message ?: "加载失败，请重试"

@Composable
fun AudiobookDetailScreen(
    pluginId: String, bookId: String, openDirectory: Boolean = false, initialChapterId: String = "", onBack: () -> Unit,
) {
    val app = IdjApp.instance
    val go = LocalNavigate.current
    val colors = IdjThemeColors
    val source = app.plugins.audiobookPlugins().firstOrNull { it.id == pluginId }
    val revision = source?.let { "${it.version}:${it.entryHash}" }
    val model = viewModel<AudiobookDetailViewModel>()
    val store = app.rememberAudiobookStore()
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(pluginId, bookId, revision, retry) { model.load(pluginId, bookId, revision) }
    val book = model.book?.takeIf { it.pluginId == pluginId && it.id == bookId && model.revision == revision }
    Box(Modifier.fillMaxSize().homeBackground(colors.bg).testTag("audiobookDetail")
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(bottom = rootBottomInset()), contentAlignment = Alignment.TopCenter) {
        val content = Modifier.widthIn(max = 520.dp).fillMaxSize()
        if (source == null || book == null || store == null) {
            Column(content.verticalScroll(rememberScrollState())) {
                DetailTitle(onBack)
                when {
                    source == null -> EmptyState("听书源已停用或移除", note = "原有收藏和收听记录会保留。",
                        actionText = "管理听书源", onAction = { go("plugins") })
                    model.error != null -> ErrorState(model.error.orEmpty(), onRetry = { retry++ })
                    else -> GlassLoadingBar()
                }
            }
        } else key(book.key, revision) {
            AudiobookChapters(book, model.directory, content, onPage = { model.directory = it },
                initialChapterId = initialChapterId.takeIf { openDirectory }, detail = { openChapters ->
                    DetailTitle(onBack, openChapters)
                    BookDetails(book, source.name, model.directory)
                })
        }
    }
}

@Composable
private fun DetailTitle(onBack: () -> Unit, openChapters: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PlainIconButton(Icons.AutoMirrored.Filled.ArrowBack, "返回", Modifier.size(48.dp), onClick = onBack)
        Text("书籍详情", Modifier.weight(1f), style = audiobookHeading, color = IdjThemeColors.text)
        if (openChapters != null) GlassTextButton("章节目录", onClick = openChapters)
    }
}

@Composable
private fun BookDetails(book: Audiobook, source: String, directory: AudiobookDirectory) {
    val app = IdjApp.instance
    val store = app.audiobookStore
    val player = app.audiobookPlayer
    val progress = store.progress(book)
    val favorite = store.isFavorite(book)
    val colors = IdjThemeColors
    val layout = audiobookLayout()
    val missing = progress != null && directory.missing(progress.chapterId)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            AudiobookJacket(book, Modifier.width(layout.featuredCover), featured = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(book.title, style = IdjType.heroTitle, fontSize = if (layout.compact) 22.sp else 24.sp,
                    lineHeight = 32.sp, color = colors.text)
                if (book.author.isNotBlank()) Text("${book.author} 著", style = audiobookByline, color = colors.secondary)
                if (book.narrator.isNotBlank()) Text(book.narratorCredit(), style = audiobookListTitle, color = colors.accent)
                Text(source, style = audiobookByline, color = colors.secondary)
                if (book.chapterCount > 0) Text("共 ${book.chapterCount} 章", style = audiobookByline, color = colors.tertiary)
            }
        }
        if (progress != null) {
            val live = player.isCurrent(progress)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.surface).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${if (live) "当前" else "上次"} · ${progress.chapterTitle}", style = audiobookListTitle, color = colors.text)
                AudiobookProgressLine(progress, live, Modifier.fillMaxWidth(), bookmark = true)
                if (missing) Text("上次章节已移除，请从目录重新选择", style = audiobookByline, color = colors.warning)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassTextButton(if (favorite) "已收藏" else "加入收藏", Modifier.testTag("audiobookFavorite"),
                color = if (favorite) colors.favorite else colors.accent,
                icon = if (favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) { store.toggleFavorite(book) }
            if (!missing && directory.chapters.isNotEmpty()) {
                AudiobookListen(book, progress, Modifier.weight(1f), compact = layout.narrow, directory = directory)
            }
        }
        if (book.description.isNotBlank()) {
            var expanded by rememberSaveable { mutableStateOf(false) }
            var canExpand by remember { mutableStateOf(false) }
            Column {
                Text(book.description, style = IdjType.body, color = colors.secondary, maxLines = if (expanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis, onTextLayout = { if (!expanded) canExpand = it.hasVisualOverflow })
                if (canExpand || expanded) GlassTextButton(if (expanded) "收起简介" else "展开简介") { expanded = !expanded }
            }
        }
        Hairline()
    }
}

internal class AudiobookDetailViewModel : ViewModel() {
    var book by mutableStateOf<Audiobook?>(null); private set
    var directory by mutableStateOf(AudiobookDirectory())
    var error by mutableStateOf<String?>(null); private set
    var revision: String? = null; private set

    suspend fun load(pluginId: String, bookId: String, version: String?) {
        if (revision == version && book?.pluginId == pluginId && book?.id == bookId) return
        revision = version
        book = null
        directory = AudiobookDirectory()
        error = null
        if (version == null) return
        try {
            book = runInterruptible(Dispatchers.IO) { IdjApp.instance.plugins.audiobook(pluginId).detail(bookId) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = audioError(failure) }
    }
}
