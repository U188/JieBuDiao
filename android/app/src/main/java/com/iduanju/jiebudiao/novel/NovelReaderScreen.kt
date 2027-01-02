package com.iduanju.jiebudiao.novel

import android.app.Activity
import android.content.ContextWrapper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.iduanju.jiebudiao.music.AppAudioArbiter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.iduanju.jiebudiao.core.novel.LegadoReview
import com.iduanju.jiebudiao.core.novel.NovelChapter
import com.iduanju.jiebudiao.core.novel.NovelSource
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.ProvideColors
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.util.Locale
import kotlin.math.roundToInt

private val themeNames=listOf("雾白","米黄","护眼绿","夜岩")
private val turns=listOf("curl" to "仿真","slide" to "滑动","cover" to "覆盖","none" to "无动画","scroll" to "上下滚动")
private val fontNames=listOf("system" to "系统字体","songti" to "宋体","kaiti" to "楷体","yuanti" to "圆体","wenkai" to "霞鹜文楷","sourceserif" to "思源宋体","sourcesans" to "思源黑体")

/** 刘海屏字段 `layoutInDisplayCutoutMode` 是 API 27 才有的：字段读写集中在带 SuppressLint 的函数里，外层先做版本判断。 */
private fun readCutoutMode(w: android.view.Window?): Int? {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O_MR1) return null
    return cutoutModeOf(w)
}

@android.annotation.SuppressLint("NewApi") // 仅在 SDK_INT >= O_MR1 分支调用，见 readCutoutMode
private fun cutoutModeOf(w: android.view.Window?): Int? = w?.attributes?.layoutInDisplayCutoutMode

private fun applyCutoutShortEdges(w: android.view.Window) {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O_MR1) return
    writeCutoutMode(w, android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES)
}

private fun restoreCutoutMode(w: android.view.Window, oldCutout: Int?) {
    if (oldCutout == null || android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O_MR1) return
    writeCutoutMode(w, oldCutout)
}

@android.annotation.SuppressLint("NewApi") // 仅在 SDK_INT >= O_MR1 分支调用，见 applyCutoutShortEdges / restoreCutoutMode
private fun writeCutoutMode(w: android.view.Window, mode: Int) {
    w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = mode }
}


@Composable
private fun rememberReaderCapabilities(pluginId: String?): Set<String> {
    if (pluginId == null) return emptySet()
    val store = com.iduanju.jiebudiao.IdjApp.instance.plugins
    val plugin = store.plugins.firstOrNull { it.id == pluginId } ?: return emptySet()
    val declared = plugin.capabilities ?: store.cachedManifest(plugin)?.capabilities
    if (declared == null) {
        LaunchedEffect(plugin) { store.loadManifest(plugin) }
        return emptySet()
    }
    return remember(declared) { declared.toSet() }
}

/** Native peer of current iOS NovelReader. Reader canvas and menus are overlaid, never stacked. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NovelReaderScreen(
    bookKey:String,bookTitle:String,author:String,cover:String,sourceName:String,
    chapters:List<NovelChapter>,chapterIndex:Int,body:String,busy:Boolean,error:String?,
    initialMatch: NovelMatch?, cached: suspend () -> Set<Int>,
    onUseVisibleChapter: (Int, String, Int) -> Unit,
    addedAt:Long=0,initialOffset:Int=0,source:NovelSource?=null,bookUrl:String="",onBack:(Boolean)->Unit,onChapter:(Int)->Unit,onDownload:(Int)->Unit,onSwitch:(Int)->Unit,
    onLoadChapter:suspend(Int)->String,onSearch:suspend(String)->List<com.iduanju.jiebudiao.core.novel.NovelCache.SearchHit>,onPrefetch:(Int)->Unit,onPosition:(Int,Int)->Unit
) {
    val context=LocalContext.current;val view=LocalView.current;val scope=rememberCoroutineScope()
    val musicPlayer = com.iduanju.jiebudiao.IdjApp.instance.existingMusicPlayer
    DisposableEffect(musicPlayer){
        musicPlayer?.enterImmersive("novelReader")
        onDispose{musicPlayer?.leaveImmersive("novelReader")}
    }
    val prefs=remember{context.getSharedPreferences("novel",0)}
    val dark = com.iduanju.jiebudiao.ui.theme.IdjThemeColors.dark
    var settings by remember { mutableStateOf(prefs.getString("reader.settings", null)?.let { ReaderSettings.read(it) }
        ?: ReaderSettings(theme = if (dark) 3 else 0)) }
    var highlight by remember(bookKey) { mutableStateOf(initialMatch) }
    var catalog by remember(bookKey) { mutableStateOf(false) }
    val pal=ReaderPalette.of(settings.theme);val bg=Color(pal.bg);val panel=Color(pal.panel);val ink=Color(pal.ink);val secondary=Color(pal.secondary)
    var menu by remember(bookKey){mutableStateOf(false)};var tab by remember(bookKey){mutableStateOf("")}
    var showReviews by remember(bookKey){mutableStateOf(false)}
    val pluginId = source?.pluginId
    val pluginCaps = rememberReaderCapabilities(pluginId)
    val pluginHasComments = pluginId != null && ("paragraphComments" in pluginCaps || "reviews" in pluginCaps)
    val pluginHasAudio = pluginId != null && "audioPlay" in pluginCaps
    val pluginAudioState = remember(bookKey, pluginHasAudio, source) {
        if (pluginHasAudio) PluginNovelAudioState(context.applicationContext, source, bookTitle) else null
    }
    DisposableEffect(pluginAudioState) {
        onDispose { pluginAudioState?.release() }
    }
    var showPluginComments by remember(bookKey){mutableStateOf(false)}
    var pluginToneId by remember(bookKey){mutableStateOf<String?>(null)}
    val hasReviews = remember(source?.id) { source != null && LegadoReview.isEnabled(source) }
    val hasImages = remember(body, source?.id) { source?.isImage == true || body.contains("<img", ignoreCase = true) }
    var endChapter by remember(bookKey){mutableIntStateOf(-1)};var page by remember{mutableIntStateOf(1)};var pages by remember{mutableIntStateOf(1)}
    var pageView by remember{mutableStateOf<NovelPageView?>(null)}
    var autoTurn by remember{mutableStateOf(false)};var brightness by remember{mutableFloatStateOf(.5f)}
    var listenError by remember{mutableStateOf<String?>(null)};var speech by remember{mutableStateOf<TextToSpeech?>(null)};var speaking by remember{mutableStateOf(false)};var rate by remember{mutableFloatStateOf(1f)}
    var fontBusy by remember{mutableStateOf<String?>(null)};var fontError by remember{mutableStateOf<String?>(null)};var fontRevision by remember{mutableIntStateOf(0)}
    var lastOffset by remember(bookKey){mutableIntStateOf(initialOffset)}
    var lastChapter by remember(bookKey){mutableIntStateOf(chapterIndex.coerceAtLeast(0))}
    var reported by remember(bookKey) { mutableStateOf(false) }
    fun reportPosition(index: Int, offset: Int) {
        if (reported && lastChapter == index && lastOffset == offset) return
        reported = true
        lastChapter = index
        lastOffset = offset
        onPosition(index, offset)
    }
    val scrolling = settings.turn == "scroll" || hasImages
    var scrollTarget by remember(bookKey, scrolling) {
        mutableStateOf(if (!scrolling) null else if (lastChapter == chapterIndex) lastChapter to lastOffset else chapterIndex to initialOffset)
    }
    var jumpTarget by remember(bookKey){mutableStateOf<Pair<Int,Int>?>(null)}
    val scrollLayouts = remember(bookKey) { mutableStateMapOf<Int, android.text.Layout?>() }
    val scrollState=rememberLazyListState(chapterIndex.coerceAtLeast(0))
    val texts = remember(bookKey) { mutableStateMapOf(chapterIndex to body) }
    val textErrors = remember(bookKey) { mutableStateMapOf<Int, String>() }
    fun prefixLength(index: Int) = chapters.getOrNull(index)?.title?.takeIf { it.isNotBlank() }?.let { it.length + 2 } ?: 0
    fun scrollPosition(): Pair<Int, Int>? {
        if (!scrolling || scrollTarget != null) return null
        val index = scrollState.firstVisibleItemIndex
        if (index !in scrollLayouts) return null
        val layout = scrollLayouts[index] ?: return index to 0
        val line = layout.getLineForVertical(scrollState.firstVisibleItemScrollOffset)
        return index to (layout.getLineStart(line) - prefixLength(index)).coerceAtLeast(0)
    }
    fun savePosition() {
        scrollPosition()?.let { (index, offset) -> reportPosition(index, offset) }
        NovelProgressStore.flush()
    }
    fun exitReader() {
        savePosition()
        val last = chapters.lastIndex
        val atEnd = last >= 0 && !busy && error == null && if (scrolling) {
            scrollTarget == null && !scrollState.canScrollForward &&
                scrollState.layoutInfo.visibleItemsInfo.lastOrNull()?.index == last &&
                !texts[last].isNullOrBlank() && last !in textErrors
        } else {
            reported && chapterIndex == last && lastChapter == last && body.isNotBlank() && page == pages
        }
        onBack(atEnd)
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { savePosition() }
    DisposableEffect(bookKey) { onDispose { NovelProgressStore.flush() } }
    val current=if(scrolling)scrollState.firstVisibleItemIndex.coerceIn(0,(chapters.size-1).coerceAtLeast(0)) else chapterIndex.coerceAtLeast(0)
    val title=chapters.getOrNull(current)?.title.orEmpty()
    val activity=remember(view){generateSequence(view.context){(it as? ContextWrapper)?.baseContext}.filterIsInstance<Activity>().firstOrNull()}
    val density=LocalDensity.current
    val compactTools = LocalConfiguration.current.screenWidthDp < 260 * density.fontScale
    val observedTop=maxOf(WindowInsets.statusBarsIgnoringVisibility.getTop(density),WindowInsets.displayCutout.getTop(density))
    val observedBottom=WindowInsets.navigationBars.getBottom(density)
    val stableTop=remember(bookKey){observedTop}
    val stableBottom=remember(bookKey){observedBottom}
    var readStart by remember(bookKey) { mutableStateOf<Long?>(null) }
    val timeKey = "reader.time.$bookKey"
    var elapsedBefore by remember(bookKey) { mutableStateOf(prefs.getLong(timeKey, 0L)) }
    fun readingTime() = elapsedBefore + (readStart?.let { android.os.SystemClock.elapsedRealtime() - it } ?: 0L)
    androidx.lifecycle.compose.LifecycleStartEffect(bookKey) {
        elapsedBefore = maxOf(elapsedBefore, prefs.getLong(timeKey, 0L))
        readStart = android.os.SystemClock.elapsedRealtime()
        onStopOrDispose {
            elapsedBefore = readingTime()
            readStart = null
            pageView?.cancelTurn()
            NovelProgressStore.mergeReadingTimes(prefs, mapOf(timeKey to elapsedBefore))
        }
    }
    fun change(s: ReaderSettings) {
        if (scrolling && settings.turn != s.turn && s.turn != "scroll") {
            val content = texts[current] ?: return
            savePosition()
            if (current != chapterIndex) onUseVisibleChapter(current, content, if (lastChapter == current) lastOffset else 0)
        }
        settings = s
        prefs.edit().putString("reader.settings", s.json()).apply()
    }
    // [tab] survives closing so the panel fades out with its content; opening always starts from the bare toolbar.
    fun closeMenu(){menu=false}
    fun toggleMenu(){if(menu)closeMenu() else {tab="";menu=true}}
    fun jump(index:Int,offset:Int=0, match:NovelMatch?=null){
        if(index !in chapters.indices)return
        highlight = match
        autoTurn=false
        if (scrolling) scrollTarget = index to offset
        else if(index==chapterIndex)pageView?.goToOffset(offset) else {endChapter=-1;jumpTarget=index to offset;onChapter(index)}
        closeMenu()
    }
    fun selectPanel(id:String){menu=true;tab=if(tab==id||(id=="font"&&tab in listOf("fonts","turn")))"" else id}
    SystemBarIcons(activity?.window, dark = settings.theme == 3)
    DisposableEffect(activity,view){
        val w=activity?.window;val old=w?.attributes?.screenBrightness;val oldNav=w?.navigationBarColor
        val oldStatus = w?.statusBarColor
        // layoutInDisplayCutoutMode 字段是 API 27 才有的，更低版本读写会 NoSuchFieldError，整段跳过
        val oldCutout=readCutoutMode(w)
        if(w!=null){WindowCompat.setDecorFitsSystemWindows(w,false);applyCutoutShortEdges(w)}
        onDispose{
            if (w != null) {
                WindowCompat.getInsetsController(w, view).show(WindowInsetsCompat.Type.statusBars())
                if (old != null) w.attributes = w.attributes.apply { screenBrightness = old }
                if (oldStatus != null) w.statusBarColor = oldStatus
                if (oldNav != null) w.navigationBarColor = oldNav
                restoreCutoutMode(w, oldCutout)
            }
        }
    }
    SideEffect {
        activity?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            window.statusBarColor = pal.bg
            window.navigationBarColor = pal.bg
            if (menu) controller.show(WindowInsetsCompat.Type.statusBars()) else controller.hide(WindowInsetsCompat.Type.statusBars())
        }
    }
    var speechGeneration by remember { mutableLongStateOf(0) }
    var lastUtterance by remember { mutableStateOf("") }
    fun endSpeech(manual: Boolean = false) {
        if (!speaking) return
        speaking = false
        speechGeneration++
        speech?.stop()
        AppAudioArbiter.release(AppAudioArbiter.Owner.NOVEL_TTS,
            inForeground = !manual && AppAudioArbiter.appInForeground, speaker = speech)
    }
    fun startSpeech() {
        val engine = speech ?: return
        val chunks = (texts[current] ?: body).chunked(TextToSpeech.getMaxSpeechInputLength())
        if (chunks.isEmpty()) return
        if (engine.setLanguage(Locale.SIMPLIFIED_CHINESE) < 0) {
            listenError = "当前设备未安装中文语音，可在系统文字转语音设置中安装"
            return
        }
        listenError = null
        AppAudioArbiter.claim(AppAudioArbiter.Owner.NOVEL_TTS, speaker = engine)
        engine.setSpeechRate(rate)
        speechGeneration++
        lastUtterance = "$speechGeneration:${chunks.lastIndex}"
        speaking = true
        for ((index, part) in chunks.withIndex()) {
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            if (engine.speak(part, mode, null, "$speechGeneration:$index") == TextToSpeech.ERROR) {
                listenError = "朗读失败，请重试"
                endSpeech()
                break
            }
        }
    }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { status -> if (status != TextToSpeech.SUCCESS) listenError = "朗读引擎不可用" }
        speech = engine
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) {
                scope.launch { if (id == lastUtterance) endSpeech() }
            }
            override fun onError(id: String) {
                scope.launch {
                    if (!speaking || !id.startsWith("$speechGeneration:")) return@launch
                    listenError = "朗读失败，请重试"
                    endSpeech()
                }
            }
        })
        AppAudioArbiter.interruptionHooks[engine] = AppAudioArbiter.Owner.NOVEL_TTS to { endSpeech(manual = true) }
        onDispose {
            AppAudioArbiter.interruptionHooks.remove(engine)
            endSpeech()
            engine.shutdown()
        }
    }
    LaunchedEffect(body,chapterIndex,scrolling){
        if (!scrolling) {
            texts.clear()
            textErrors.clear()
        }
        texts[chapterIndex.coerceAtLeast(0)]=body
        if(jumpTarget?.first==chapterIndex)jumpTarget=null
    }
    LaunchedEffect(scrollTarget) {
        val target = scrollTarget ?: return@LaunchedEffect
        val (index, offset) = target
        try {
            scrollState.scrollToItem(index)
            if (offset == 0) return@LaunchedEffect
            snapshotFlow { index in scrollLayouts || index in textErrors || scrollState.isScrollInProgress }.first { it }
            if (scrollState.isScrollInProgress) return@LaunchedEffect
            val layout = scrollLayouts[index] ?: return@LaunchedEffect
            val line = layout.getLineForOffset((offset + prefixLength(index)).coerceAtMost(layout.text.length))
            scrollState.scrollToItem(index, layout.getLineTop(line))
        } finally {
            if (scrollTarget == target) scrollTarget = null
        }
    }
    LaunchedEffect(bookKey, scrolling) {
        if (!scrolling) return@LaunchedEffect
        var prefetched = -1
        snapshotFlow { scrollPosition() }.collect { position ->
            val (index, offset) = position ?: return@collect
            reportPosition(index, offset)
            if (prefetched != index) {
                prefetched = index
                onPrefetch(index)
            }
        }
    }
    LaunchedEffect(autoTurn, scrolling, readStart, chapterIndex, busy) {
        val visibleSince = readStart ?: return@LaunchedEffect
        if (!autoTurn || scrolling || busy) return@LaunchedEffect
        while (isActive) {
            delay(8000)
            if (readStart != visibleSince || !autoTurn) return@LaunchedEffect
            pageView?.next()
        }
    }
    BackHandler { when { menu && tab.isNotEmpty() -> tab = ""; menu -> closeMenu(); else -> exitReader() } }
    val layoutMetrics = com.iduanju.jiebudiao.ui.components.LocalLayoutMetrics.current
    val readerModifier = if (layoutMetrics.readerMaxWidth != androidx.compose.ui.unit.Dp.Unspecified) {
        Modifier.widthIn(max = layoutMetrics.readerMaxWidth).fillMaxHeight()
    } else {
        Modifier.fillMaxSize()
    }
    val colors=readerColors(settings.theme)
    val backdrop=rememberGlassBackdrop(bg)
    val canGlass=android.os.Build.VERSION.SDK_INT>=33
    val menuState=remember(bookKey){MutableTransitionState(false)}
    menuState.targetState=menu
    Box(Modifier.fillMaxSize().background(bg).testTag("novel.reader"), contentAlignment = Alignment.TopCenter) {
        // Capture safe geometry once. System-bar visibility must not reflow or translate text.
        val contentPadding=with(density){PaddingValues(top=stableTop.toDp(),bottom=stableBottom.toDp())}
        // The page is recorded for the glass bars only while they are on screen, so page turns never pay for it.
        Box(Modifier.fillMaxSize().then(if(canGlass&&(menu||menuState.currentState))Modifier.glassBackdropSource(backdrop) else Modifier),contentAlignment=Alignment.TopCenter){
        if(settings.turn!="scroll" && !hasImages)AndroidView(factory={NovelPageView(it).also{v->pageView=v}},modifier=readerModifier.padding(contentPadding).testTag("novel.page").semantics{contentDescription=chapters.getOrNull(chapterIndex)?.title.orEmpty()+"\n"+body},update={v->
            v.onMenu={toggleMenu()};v.enabledTurns=!busy && readStart != null
            v.onEdge={d->val next=chapterIndex+d;if(next in chapters.indices){endChapter=if(d<0)next else -1;onChapter(next)}}
            v.onPosition={offset,p,n->page=p;pages=n;reportPosition(chapterIndex.coerceAtLeast(0), offset)}
            v.update(bookKey+"|"+chapterIndex+"|"+fontRevision,body,chapters.getOrNull(chapterIndex)?.title.orEmpty(),settings,if(jumpTarget?.first==chapterIndex)jumpTarget!!.second else if(endChapter==chapterIndex)Int.MAX_VALUE else if(lastChapter==chapterIndex)lastOffset else initialOffset, highlight?.takeIf { it.chapter == chapterIndex })
        }) else {
            Box(readerModifier.padding(contentPadding)) {
                val retryTick=remember(bookKey){mutableStateMapOf<Int,Int>()}
                LazyColumn(state=scrollState,modifier=Modifier.fillMaxSize().testTag("novel.scroll").pointerInput(menu){detectTapGestures{p->if(p.x<size.width/4f)scope.launch{scrollState.animateScrollBy(-size.height*.85f)} else if(p.x>size.width*3/4f)scope.launch{scrollState.animateScrollBy(size.height*.85f)} else toggleMenu()}},contentPadding=PaddingValues(start=(12+28*settings.margin).dp,end=(12+28*settings.margin).dp,top=32.dp,bottom=30.dp)) {
                    items(maxOf(1,chapters.size),key={"$it|"+(chapters.getOrNull(it)?.url?:"local")},contentType={"chapter"}){i->
                        DisposableEffect(bookKey, i) {
                            onDispose {
                                scrollLayouts.remove(i)
                                if (i != chapterIndex) texts.remove(i)
                            }
                        }
                        LaunchedEffect(bookKey,i,retryTick[i]?:0){
                            if(i !in texts)try{
                                textErrors.remove(i)
                                texts[i]=onLoadChapter(i).ifBlank{"${chapters.getOrNull(i)?.title.orEmpty()}\n（本章暂无内容）"}
                            }catch(e:CancellationException){throw e}catch(e:Exception){
                                textErrors[i]=e.message?:"章节读取失败"
                            }
                        }
                        val content = texts[i] ?: textErrors[i] ?: "正文读取中…"
                        val segments = remember(content) { splitChapterSegments(content) }
                        if (segments.firstOrNull() is ChapterSegment.ImageBlock) SideEffect { scrollLayouts[i] = null }
                        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                            segments.forEachIndexed { segIdx, seg ->
                                when (seg) {
                                    is ChapterSegment.ImageBlock -> NovelInlineImage(seg.url, source)
                                    is ChapterSegment.TextBlock -> {
                                        val segTitle = if (segIdx == 0) chapters.getOrNull(i)?.title.orEmpty() else ""
                                        AndroidView(factory = { android.widget.TextView(it) }, modifier = Modifier.fillMaxWidth(), update = { t ->
                                            val mark = highlight?.takeIf { it.chapter == i }
                                            val identity = Triple(seg.text, settings, fontRevision to mark)
                                            if (t.tag != identity) {
                                                t.tag = identity; t.text = ReaderText.content(seg.text, segTitle, settings, context.resources.displayMetrics.scaledDensity, mark)
                                                t.textSize = settings.font; t.typeface = ReaderText.typeface(context, settings.fontID); t.setTextColor(pal.ink); t.includeFontPadding = false
                                                // TextView#setJustificationMode 是 API 26 才有的，低版本保持默认左对齐
                                                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) t.justificationMode = android.text.Layout.JUSTIFICATION_MODE_INTER_WORD
                                                t.setLineSpacing(settings.font * context.resources.displayMetrics.scaledDensity * (.25f + .75f * settings.spacing), 1f)
                                            }
                                            if (segIdx == 0 && i in texts) t.doOnLayout { scrollLayouts[i] = t.layout }
                                        })
                                    }
                                }
                            }
                            if (i in textErrors) {
                                Box(Modifier.padding(top = 8.dp).clip(CircleShape).background(colors.glass).pressClick(.97f) {
                                    textErrors.remove(i); retryTick[i] = (retryTick[i] ?: 0) + 1
                                }.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp)) {
                                    Text("重新加载本章", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
                Text(title,color=secondary,fontSize=12.sp,modifier=Modifier.align(Alignment.TopStart).padding(horizontal=(12+28*settings.margin).dp))
                Text("${current+1}/${chapters.size}",color=secondary,fontSize=12.sp,modifier=Modifier.align(Alignment.BottomEnd).padding(horizontal=20.dp,vertical=8.dp))
            }
        }
        }
        ProvideColors(colors) {
        if(busy)GlassSpinner(Modifier.align(Alignment.Center),size=24.dp,color=colors.accent,stroke=2.dp)
        if(error!=null)Text(error,color=colors.danger,fontSize=13.sp,lineHeight=19.sp,modifier=Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top=56.dp).padding(horizontal=20.dp).widthIn(max=560.dp).clip(RoundedCornerShape(14.dp)).background(panel).padding(horizontal=14.dp,vertical=12.dp))
        AnimatedVisibility(menuState,Modifier.fillMaxSize(),enter=fadeIn(Motion.fade()),exit=fadeOut(Motion.fade())){Box(Modifier.fillMaxSize()){
            val glass=if(canGlass)backdrop else null
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = contentPadding.calculateTopPadding())
                .paperGlass(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp), glass, colors).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                PlainIconButton(Icons.Outlined.ChevronLeft, "返回", Modifier.testTag("novel.reader.back"), tint = ink, onClick = ::exitReader)
                Text(bookTitle, Modifier.weight(1f).heightIn(min = 48.dp).pressClick(label = "书籍信息") { selectPanel("info") }
                    .wrapContentHeight(), color = ink, fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (source != null) {
                    GlassTextButton("换源", color = secondary, enabled = !busy) { savePosition(); onSwitch(current) }
                    PlainIconButton(Icons.Outlined.DownloadForOffline,"缓存与下载",tint=secondary){onDownload(current)}
                }
                PlainIconButton(Icons.Outlined.Fullscreen, "沉浸阅读", tint = secondary, onClick = ::closeMenu)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(top=contentPadding.calculateTopPadding()+56.dp,start=12.dp,end=12.dp,bottom=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                if (tab.isEmpty()) Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(bottom = 8.dp)
                    .paperGlass(CircleShape, glass, colors), verticalAlignment = Alignment.CenterVertically) {
                    fun turn(direction: Int) {
                        if (scrolling) scope.launch { scrollState.animateScrollBy(scrollState.layoutInfo.viewportSize.height * .85f * direction) }
                        else pageView?.next(direction)
                        closeMenu()
                    }
                    PlainIconButton(Icons.Outlined.ChevronLeft, "上一页", tint = secondary, enabled = scrolling || page > 1 || current > 0) { turn(-1) }
                    val place = if (scrolling) "第 ${current + 1} 章 / ${chapters.size}" else "第 ${current + 1} 章 · $page / $pages 页"
                    GlassTextButton(place, Modifier.weight(1f), color = secondary, fontSize = 13.sp) { selectPanel("progress") }
                    PlainIconButton(Icons.Outlined.ChevronRight, "下一页", tint = secondary, enabled = scrolling || page < pages || current < chapters.lastIndex) { turn(1) }
                }
                com.iduanju.jiebudiao.music.ReaderMusicMiniBar(Modifier.widthIn(max=640.dp).fillMaxWidth().padding(bottom=8.dp))
                Column(Modifier.weight(1f,fill=false).widthIn(max=640.dp).fillMaxWidth().paperGlass(RoundedCornerShape(28.dp),glass,colors,18.dp)){
                    Box(Modifier.weight(1f,fill=false).fillMaxWidth().animateContentSize(DS.panel())){
                    val panelScroll=remember(tab){ScrollState(0)}
                    if(tab.isNotEmpty())Column(Modifier.fillMaxWidth().then(if(tab=="fonts")Modifier else Modifier.verticalScroll(panelScroll)).padding(start=18.dp,end=18.dp,top=18.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        @Composable fun header(t:String){Row(verticalAlignment=Alignment.CenterVertically){PlainIconButton(Icons.Outlined.ChevronLeft,"返回设置",Modifier.testTag("novel.panel.back"),tint=ink,iconSize=20.dp){tab="font"};Text(t,fontSize=15.sp,fontWeight=FontWeight.SemiBold,color=ink,modifier=Modifier.weight(1f))}}
                        @Composable fun pill(t:String,tag:String="",fill:Boolean=false,onClick:()->Unit){Box(Modifier.then(if(fill)Modifier.fillMaxWidth() else Modifier).clip(CircleShape).background(colors.glass).pressClick(.97f,onClick=onClick).heightIn(min=48.dp).padding(horizontal=14.dp,vertical=8.dp).testTag(tag),contentAlignment=Alignment.Center){Text(t,color=ink,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center)}}
                        when(tab){
                            "font"->{
                                ReaderPillSlider((settings.font-12)/18,{change(settings.copy(font=(12+it*18).roundToInt().toFloat()))},settings,"${settings.font.toInt()}","A","A",Modifier.testTag("novel.font.size"),name="字号")
                                Row(horizontalArrangement=Arrangement.spacedBy(14.dp)){ReaderPillSlider(settings.margin,{change(settings.copy(margin=it))},settings,"边距","","大",Modifier.weight(1f).testTag("novel.margin"));ReaderPillSlider(settings.spacing,{change(settings.copy(spacing=it))},settings,"行距","紧","松",Modifier.weight(1f).testTag("novel.spacing"))}
                                FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (compactTools) 2 else 3,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)){pill((fontNames.firstOrNull{it.first==settings.fontID}?.second?:"字体样式")+" ›","novel.fonts",true){tab="fonts"}}
                                    Box(Modifier.weight(1f)){pill(if(settings.indent)"首行缩进 ›" else "不缩进 ›","novel.indent",true){change(settings.copy(indent=!settings.indent))}}
                                    Box(Modifier.weight(1f)){pill((turns.first{it.first==settings.turn}.second)+" ›","novel.turn",true){tab="turn"}}
                                }
                            }
                            "turn"->{
                                header("翻页方式")
                                val columns = if (compactTools) 2 else 3
                                turns.chunked(columns).forEach{row->Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                    row.forEach{(id,name)->val on=settings.turn==id;val src=remember(id){MutableInteractionSource()};Box(Modifier.weight(1f).pressScale(src).clip(CircleShape).background(if(on)colors.bg else colors.glass).then(if(on)Modifier.border(1.dp,colors.accent,CircleShape) else Modifier).selectable(on,src,null,true,Role.RadioButton){autoTurn=false;change(settings.copy(turn=id))}.heightIn(min=48.dp).padding(horizontal=12.dp,vertical=6.dp).testTag("novel.turn.$id"),contentAlignment=Alignment.Center){Text(name,color=if(on)colors.accent else ink,fontSize=13.sp,lineHeight=16.sp,fontWeight=if(on)FontWeight.SemiBold else FontWeight.Normal)}}
                                    repeat(columns-row.size){Spacer(Modifier.weight(1f))}
                                }}
                            }
                            "light"->{ReaderPillSlider(brightness,{brightness=it;activity?.window?.let{w->w.attributes=w.attributes.apply{screenBrightness=brightness.coerceAtLeast(.01f)}}},settings,"","☀","",Modifier.testTag("novel.brightness"),name="亮度");Text("颜色",fontSize=12.sp,color=secondary);Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){(0..3).forEach{i->Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).background(Color(ReaderPalette.of(i).bg)).border(if(i==settings.theme)1.5.dp else .5.dp,if(i==settings.theme)colors.accent else Color.Gray.copy(alpha=.2f),RoundedCornerShape(12.dp)).selectable(i==settings.theme,role=Role.RadioButton){change(settings.copy(theme=i))}.semantics{contentDescription=themeNames[i]}.testTag("novel.theme.$i"),contentAlignment=Alignment.Center){if(i==3)Icon(Icons.Outlined.NightsStay,null,tint=Color(0xFFDCDFE4))}}}}
                            "info"->ReaderInfoPanel(bookTitle,author,cover,chapters.size,sourceName,addedAt,readingTime(),settings)
                            "progress"->{
                                val within = lastOffset.toFloat() / (texts[current] ?: body).length.coerceAtLeast(1)
                                val fraction = ((current + within.coerceIn(0f, 1f)) / chapters.size.coerceAtLeast(1)).coerceIn(0f, 1f)
                                // A drag only previews; the chapter is loaded once, when the finger lifts.
                                var scrub by remember{mutableStateOf<Float?>(null)}
                                val target=scrub?.let{(it*chapters.size).toInt().coerceAtMost(chapters.lastIndex)}
                                ReaderProgressStats(scrub?:fraction,target?:current,chapters.size,readingTime(),settings)
                                Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color(pal.track)),verticalAlignment=Alignment.CenterVertically){PlainIconButton(Icons.Outlined.ChevronLeft,"上一章",tint=ink,enabled=current>0){jump(current-1)};ReaderPillSlider(scrub?:fraction,{scrub=it},settings,"","","",Modifier.weight(1f).testTag("novel.progress.slider"),transparent=true,name="阅读进度",onDone={scrub?.let{v->jump((v*chapters.size).toInt().coerceAtMost(chapters.lastIndex))};scrub=null});PlainIconButton(Icons.Outlined.ChevronRight,"下一章",tint=ink,enabled=current<chapters.lastIndex){jump(current+1)}}
                                Row(horizontalArrangement=Arrangement.spacedBy(14.dp)){
                                    Box(Modifier.weight(1f)){pill("回到本章开头",fill=true){jump(current)}}
                                    if(!scrolling)Box(Modifier.weight(1f)){pill(if(autoTurn)"关闭自动翻页" else "开启自动翻页",fill=true){autoTurn=!autoTurn;if(autoTurn)closeMenu()}}
                                }
                            }
                            "fonts" -> {
                                header("字体样式")
                                fontError?.let{Text(it,color=colors.danger,fontSize=12.sp)}
                                val installed=remember(fontRevision,fontBusy){fontNames.map{it.first}.filterTo(HashSet()){java.io.File(context.filesDir,"novel-fonts/$it.font").isFile}}
                                Column(Modifier.weight(1f,fill=false).heightIn(max=330.dp).verticalScroll(panelScroll)) {
                                    fontNames.forEach { (id,name) ->
                                        Row(Modifier.fillMaxWidth().pressClick(.985f,enabled=fontBusy==null) {
                                            if(id in listOf("system","songti","kaiti","yuanti") || java.io.File(context.filesDir,"novel-fonts/$id.font").isFile) {
                                                change(settings.copy(fontID=id));fontRevision++
                                            } else {
                                                fontBusy=id;fontError=null
                                                scope.launch {
                                                    try {ReaderFontDownload.fetch(context.applicationContext,id);change(settings.copy(fontID=id));fontRevision++}
                                                    catch(e:CancellationException){throw e}
                                                    catch(e:Exception){fontError=e.message}
                                                    finally {fontBusy=null}
                                                }
                                            }
                                        }.heightIn(min=48.dp).padding(vertical=10.dp).testTag("novel.font.$id"),verticalAlignment=Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text(name,color=ink,fontSize=17.sp)
                                                Text(if(id in listOf("system","songti","kaiti","yuanti"))"系统字型 · 平台原生字体" else "SIL OFL 1.1 · 首次使用下载",fontSize=11.sp,color=secondary)
                                            }
                                            if(fontBusy==id)GlassSpinner(size=18.dp,color=colors.accent,stroke=2.dp)
                                            else if(settings.fontID==id)Icon(Icons.Outlined.Check,null,tint=colors.accent)
                                            else if(id in listOf("wenkai","sourceserif","sourcesans") && id !in installed)Text("下载",color=secondary,fontSize=12.sp,fontWeight=FontWeight.Medium)
                                        }
                                    }
                                }
                            }
                            "listen"->{Text("朗读", color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                if(pluginHasAudio&&pluginId!=null&&pluginAudioState!=null&&current in chapters.indices){
                                    val ch=chapters[current]
                                    PluginNovelListenPanel(pluginAudioState,pluginId,bookUrl,ch.url,ch.title,pluginToneId,{pluginToneId=it},Modifier.fillMaxWidth().testTag("novel.plugin.audio"))
                                    Spacer(Modifier.height(6.dp))
                                    Text("设备朗读（离线 TTS）",color=secondary,fontSize=11.sp)
                                }
                                listenError?.let { Text(it, color = colors.danger, fontSize = 12.sp) }
                                ReaderPillSlider((rate-.5f)/1.5f,{rate=.5f+it*1.5f;speech?.setSpeechRate(rate)},settings,"语速","慢","快")
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    pill(if (speaking) "暂停朗读" else "开始朗读") {
                                        if (speaking) endSpeech(manual = true) else startSpeech()
                                    }
                                    pill("停止") { endSpeech(manual = true) }
                                }
                            }
                        }
                    }
                    }
                    Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val comments = hasReviews || pluginHasComments
                        val tools = listOf(
                            Triple("toc", "目录", Icons.Outlined.FormatListBulleted),
                            if (comments) Triple("comments", "书评", Icons.Outlined.ChatBubbleOutline) else Triple("info", "书籍", BooksIcon),
                            Triple("font", "排版", Icons.Outlined.TextFields), Triple("light", "亮度", Icons.Outlined.WbSunny),
                            Triple("listen", if (speaking) "朗读中" else "朗读", Icons.Outlined.Headphones),
                        )
                        tools.forEach { (id, label, icon) ->
                            val active = tab == id || id == "font" && tab in listOf("fonts", "turn")
                            val color = if (active) colors.accent else secondary
                            Column(Modifier.weight(1f).heightIn(min = 50.dp).clip(CircleShape)
                                .background(if (active) colors.bg else Color.Transparent).pressClick {
                                    when (id) {
                                        "toc" -> { autoTurn = false; catalog = true }
                                        "comments" -> { if (pluginHasComments) showPluginComments = true else showReviews = true; closeMenu() }
                                        else -> selectPanel(id)
                                    }
                                }.testTag(if (id == "listen") "novel.listen" else "novel.menu.$id"),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Icon(icon, null, Modifier.size(20.dp), tint = color)
                                Text(label, color = color, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 2, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }}
        }
        if (catalog) NovelCatalog(bookTitle, chapters, current, false, source, cached, onSearch, { catalog = false }) { index, match ->
            catalog = false
            jump(index, match?.offset ?: 0, match)
        }
        if (showReviews && source != null && current in chapters.indices) {
            NovelReviewSheet(source, chapters[current], bookUrl, bookTitle) { showReviews = false }
        }
        if (showPluginComments && pluginId != null && current in chapters.indices) {
            PluginNovelCommentsSheet(
                pluginId = pluginId,
                capabilities = pluginCaps,
                bookId = bookUrl,
                chapterId = chapters[current].url,
                bookTitle = bookTitle,
                chapterTitle = chapters[current].title,
            ) { showPluginComments = false }
        }
    }
}

/** The reader's floating surface: the shared glass, washed with the paper's panel colour so text on it stays readable. */
@Composable
private fun Modifier.paperGlass(shape:CornerBasedShape,backdrop:GlassBackdropState?,colors:IdjColors,shadow:Dp=10.dp)=glassSurface(shape,backdrop=backdrop,dark=colors.dark,base=colors.surface,shadowRadius=shadow,activeOverlay=colors.surface.copy(alpha=.84f),fallbackAlpha=2f)

/** Pill track/label thumb matching existing iOS PillSlider, with accessible adjustable semantics. [onDone] runs when a drag or tap ends. */
@Composable
private fun ReaderPillSlider(value:Float,onValue:(Float)->Unit,s:ReaderSettings,label:String="",leading:String="",trailing:String="",modifier:Modifier=Modifier,transparent:Boolean=false,name:String=label,onDone:()->Unit={}){
    val p=ReaderPalette.of(s.theme)
    val handle by rememberUpdatedState(onValue);val done by rememberUpdatedState(onDone)
    // The label sits inside a fixed 40 dp thumb, so it does not follow the font scale.
    val thumbText=with(LocalDensity.current){13.dp.toSp()}
    Box(modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(if(transparent)Color.Transparent else Color(p.track)).semantics{if(name.isNotEmpty())contentDescription=name;progressBarRangeInfo=ProgressBarRangeInfo(value.coerceIn(0f,1f),0f..1f);setProgress{onValue(it.coerceIn(0f,1f));onDone();true}}.pointerInput(Unit){
        fun at(x:Float)=((x-22.dp.toPx())/(size.width-44.dp.toPx()).coerceAtLeast(1f)).coerceIn(0f,1f)
        awaitEachGesture{
            val down=awaitFirstDown()
            val drag=awaitHorizontalTouchSlopOrCancellation(down.id){c,_->c.consume()}
            if(drag!=null){handle(at(drag.position.x));horizontalDrag(drag.id){c->c.consume();handle(at(c.position.x))};done()}
            else if(currentEvent.changes.all{!it.pressed&&!it.isConsumed}){handle(at(down.position.x));done()}
        }
    }){
        Row(Modifier.fillMaxSize().padding(horizontal=16.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){Text(leading,color=Color(p.ink),fontSize=13.sp);Text(trailing,color=Color(p.ink),fontSize=15.sp)}
        Box(Modifier.align(BiasAlignment(value.coerceIn(0f,1f)*2f-1f,0f)).padding(3.dp).size(38.dp).shadow(3.dp,CircleShape).background(Color(p.thumb),CircleShape),contentAlignment=Alignment.Center){if(label.isNotEmpty())Text(label,color=Color(p.ink),fontSize=thumbText,fontWeight=FontWeight.Medium,maxLines=1,softWrap=false)}
    }
}
