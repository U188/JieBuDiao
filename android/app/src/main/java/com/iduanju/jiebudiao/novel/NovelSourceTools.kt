package com.iduanju.jiebudiao.novel

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.iduanju.jiebudiao.core.novel.*
import com.iduanju.jiebudiao.ui.components.*
import coil.compose.AsyncImage
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.IdjType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// MARK: - 1. Source Login Sheet (Login UI v1 + Login UI v2 + Built-in WebView Browser)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelSourceLoginSheet(
    source: NovelSource,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    val vm: NovelLoginViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "novel-login-${source.id}")
    remember(vm) { vm.initOnce(LegadoLogin.isLoggedIn(source)) }
    val scope = vm.scope
    val isV2 = remember(source.id) { LegadoLogin.isV2(source) }
    val loginPageUrl = remember(source.id) { LegadoLogin.loginPageUrl(source) }
    val hasLoginJs = remember(source.id) { LegadoLogin.loginJs(source) != null }

    var loggedIn by vm::loggedIn
    var v2StateJson by vm::v2StateJson
    var fields by vm::fields
    val values = vm.values
    val fieldErrors = vm.fieldErrors
    var busy by vm::busy
    var message by vm::message
    var openBrowserUrl by remember { mutableStateOf<String?>(null) }

    fun loadForm(stateJson: String = v2StateJson) {
        scope.launch {
            busy = true
            try {
                val loaded = withContext(Dispatchers.IO) {
                    if (isV2) LegadoLogin.renderV2(source, stateJson) else LegadoLogin.fieldsV1(source)
                }
                val saved = withContext(Dispatchers.IO) { LegadoLogin.loginInfo(source) }
                fields = loaded
                for (f in loaded) {
                    val existing = f.value ?: saved.optString(f.key).takeIf { it.isNotEmpty() } ?: f.defaultValue
                    if (f.key !in values || f.value != null) values[f.key] = existing
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                message = e.message ?: "登录表单加载失败"
            } finally {
                busy = false
                loggedIn = LegadoLogin.isLoggedIn(source)
            }
        }
    }

    LaunchedEffect(source.id) { if (!vm.formStarted) { vm.formStarted = true; loadForm("{}") } }
    LaunchedEffect(vm.closeRequested) { if (vm.closeRequested) { vm.resetOnClose(); onDismiss() } }
    val dismiss: () -> Unit = { vm.resetOnClose(); onDismiss() }

    GlassBottomSheet(dismiss, title = "书源登录 · ${source.name}", contentPadding = PaddingValues(horizontal = 16.dp)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Status row
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.glass).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (loggedIn) c.ok else c.tertiary))
                Text(
                    if (loggedIn) "已保存登录态 / Cookie" else "未登录",
                    color = if (loggedIn) c.ok else c.secondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                )
                if (isV2) DSStatus("Login UI v2", StatusTone.Accent)
                if (loggedIn) {
                    MiniButton("退出登录") {
                        LegadoLogin.logout(source)
                        values.clear(); fieldErrors.clear()
                        loggedIn = false; message = "已清除登录信息与 Cookie"
                    }
                }
            }

            if (loginPageUrl != null) {
                GlassButton("在内置浏览器里登录（自动同步 Cookie）", Modifier.fillMaxWidth(), ButtonTone.Tinted, icon = Icons.Rounded.Language) {
                    openBrowserUrl = loginPageUrl
                }
            }

            // Dynamic form rows
            val inputs = fields.filter { it.type != "button" }
            val buttons = fields.filter { it.type == "button" }
            for (f in inputs) {
                when (f.type) {
                    "label" -> Text(f.value ?: f.name, color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
                    "select", "toggle" -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(f.name, color = c.secondary, fontSize = 12.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (opt in f.options) {
                                    ToneChip(opt, values[f.key] == opt, small = true) { values[f.key] = opt }
                                }
                            }
                        }
                    }
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            GlassTextField(
                                value = values[f.key].orEmpty(),
                                onValueChange = { values[f.key] = it; fieldErrors.remove(f.key) },
                                placeholder = f.name,
                                singleLine = true,
                            )
                            fieldErrors[f.key]?.let { err -> Text(err, color = c.danger, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp)) }
                        }
                    }
                }
            }

            if (inputs.isNotEmpty() && !isV2) {
                GlassButton("保存表单", Modifier.fillMaxWidth(), ButtonTone.Glass) {
                    LegadoLogin.setLoginInfo(source, values.toMap())
                    loggedIn = LegadoLogin.isLoggedIn(source)
                    message = "已保存登录信息"
                }
            }

            // Action buttons (v1 or v2)
            for (b in buttons) {
                GlassButton(b.name, Modifier.fillMaxWidth(), ButtonTone.Tinted, enabled = !busy) {
                    scope.launch {
                        busy = true; message = null; fieldErrors.clear()
                        try {
                            if (isV2) {
                                val res = withContext(Dispatchers.IO) {
                                    LegadoLogin.performActionV2(source, b.action ?: b.key, v2StateJson, values.toMap())
                                }
                                fieldErrors.putAll(res.errors)
                                res.stateJson?.let { v2StateJson = it }
                                res.message?.let { message = it }
                                loggedIn = LegadoLogin.isLoggedIn(source)
                                if (res.close) { vm.closeRequested = true; return@launch }
                                val nextState = res.stateJson
                                if (nextState != null) loadForm(nextState)
                            } else {
                                LegadoLogin.setLoginInfo(source, values.toMap())
                                val out = withContext(Dispatchers.IO) { LegadoLogin.runActionV1(source, b.action.orEmpty()) }
                                message = out.ifBlank { "已执行" }
                                loggedIn = LegadoLogin.isLoggedIn(source)
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                            message = e.message ?: "执行失败"
                        } finally { busy = false }
                    }
                }
            }

            if (!isV2 && hasLoginJs) {
                GlassButton(if (busy) "登录中…" else "登录", Modifier.fillMaxWidth(), size = ButtonSize.Large, enabled = !busy, loading = busy) {
                    scope.launch {
                        busy = true; message = null
                        try {
                            LegadoLogin.setLoginInfo(source, values.toMap())
                            val out = withContext(Dispatchers.IO) { LegadoLogin.runActionV1(source) }
                            message = out.ifBlank { "登录完成" }
                            loggedIn = LegadoLogin.isLoggedIn(source)
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                            message = e.message ?: "登录失败"
                        } finally { busy = false }
                    }
                }
            }

            message?.let { Text(it, color = c.accent, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(vertical = 4.dp)) }
            Spacer(Modifier.height(16.dp))
        }
    }

    openBrowserUrl?.let { url ->
        NovelWebLoginDialog(
            url = url,
            title = "登录 · ${source.name}",
            userAgent = NovelSources.headers(source).optString("User-Agent").ifBlank { NovelSources.userAgent },
            onDone = { liveCookies ->
                if (!liveCookies.isNullOrBlank()) LegadoCookies.setManual(url, liveCookies)
                LegadoLogin.markWebLoggedIn(source)
                loggedIn = true
                message = "已从内置浏览器同步 Cookie"
                openBrowserUrl = null
            },
            onCancel = { openBrowserUrl = null },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun NovelWebLoginDialog(
    url: String,
    title: String,
    userAgent: String,
    onDone: (String?) -> Unit,
    onCancel: () -> Unit,
) {
    val c = IdjThemeColors
    var webRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(url) }
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlainIconButton(Icons.Rounded.Close, "取消", tint = c.text) { onCancel() }
                Text(title, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                PlainIconButton(Icons.Rounded.Refresh, "刷新", tint = c.secondary) { webRef?.reload() }
                MiniButton("完成") {
                    val cm = CookieManager.getInstance()
                    cm.flush()
                    val cookies = cm.getCookie(currentUrl) ?: cm.getCookie(url)
                    onDone(cookies)
                }
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = userAgent
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, u: String?) {
                                if (!u.isNullOrBlank()) currentUrl = u
                            }
                        }
                        loadUrl(url)
                        webRef = this
                    }
                },
                onRelease = { view ->
                    if (webRef === view) webRef = null
                    view.stopLoading()
                    view.destroy()
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }
}

// MARK: - 2. Single-Source Step-by-Step Debugger Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelSourceDebugSheet(
    source: NovelSource,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    var query by androidx.compose.runtime.saveable.rememberSaveable(source.id) { mutableStateOf(source.rules("ruleSearch").optString("checkKeyWord").ifBlank { "我的" }) }
    val vm: NovelDebugViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "novel-debug")
    val hostActivity = androidx.compose.ui.platform.LocalContext.current.novelFindActivity()
    // Really leaving (navigation / external close) stops the run; rotation keeps it going.
    androidx.compose.runtime.DisposableEffect(vm) { onDispose { if (hostActivity?.isChangingConfigurations != true) vm.reset() } }
    remember(vm, source.id) { vm.bind(source.id) }
    val busy = vm.busy
    val events = vm.events.toList()
    val succeeded = vm.succeeded
    fun runDebug() = vm.run(source, query)
    LaunchedEffect(source.id) { vm.startOnce(source, query) }
    val dismiss: () -> Unit = { vm.reset(); onDismiss() }

    GlassBottomSheet(dismiss, title = "调试 · ${source.name}", contentPadding = PaddingValues(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassTextField(query, { query = it }, Modifier.weight(1f), placeholder = "关键词或详情网址", singleLine = true)
            GlassTextButton(if (busy) "停止" else "调试", color = c.secondary) {
                if (busy) vm.stop() else runDebug()
            }
        }
        succeeded?.let { ok ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (ok) c.okSoft else c.warmSoft).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, Modifier.size(16.dp), tint = if (ok) c.ok else c.accentWarm)
                Text(if (ok) "调试通过（搜索/发现 → 详情 → 目录 → 正文）" else "调试失败，请查看下方错误定位", color = if (ok) c.ok else c.accentWarm, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(events) { ev ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.glass).padding(horizontal = 10.dp, vertical = 7.dp)) {
                    Text("[+${ev.timeMs}ms] ${ev.stage.uppercase()}", color = if (ev.isError) c.danger else c.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                    Text(ev.message, color = if (ev.isError) c.danger else c.text, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

// MARK: - 3. Batch Source Validator Sheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelSourceCheckSheet(
    sources: List<NovelSource>,
    onDisableInvalid: (Set<String>) -> Unit,
    onDeleteInvalid: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    var keyword by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("我的") }
    var filter by remember { mutableStateOf("全部") }
    val vm: NovelCheckViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "novel-check")
    val hostActivity = androidx.compose.ui.platform.LocalContext.current.novelFindActivity()
    // Really leaving (navigation / external close) stops the run; rotation keeps it going.
    androidx.compose.runtime.DisposableEffect(vm) { onDispose { if (hostActivity?.isChangingConfigurations != true) vm.reset() } }
    val busy = vm.busy
    val done = vm.done
    val total = if (vm.started) vm.total else sources.size
    val results = vm.results.toList()
    fun startCheck() = vm.start(sources, keyword.trim().ifBlank { "我的" })
    val dismiss: () -> Unit = { vm.reset(); onDismiss() }

    val okCount = results.count { it.status == LegadoTools.CheckStatus.OK }
    val badIds = results.filter { it.status != LegadoTools.CheckStatus.OK }.mapTo(HashSet()) { it.sourceId }
    val shown = when (filter) {
        "正常" -> results.filter { it.status == LegadoTools.CheckStatus.OK }
        "失效" -> results.filter { it.status != LegadoTools.CheckStatus.OK }
        else -> results
    }

    var deleting by remember { mutableStateOf(false) }
    val removable = sources.filter { it.id in badIds && !it.isPlugin }.mapTo(HashSet()) { it.id }
    NovelWindow(dismiss) {
        NovelHeader("批量校验", dismiss)
        if (total == 0) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { NovelNotice("没有已启用的书源") }
            return@NovelWindow
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(bottom = 28.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Box(Modifier.size(100.dp).background(c.surface, CircleShape), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(6.dp.toPx())
                            drawCircle(c.hairline, style = stroke)
                            drawArc(c.accent, -90f, 360f * done / total, false, style = stroke)
                        }
                        Text("$done / $total", color = c.text, style = IdjType.action, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        val stage = when { busy -> "校验中"; done == total -> "校验完成"; vm.started -> "已停止"; else -> "待校验" }
                        Text(stage, color = c.text, style = IdjType.sectionTitle)
                        Text(if (vm.started) "正常 $okCount · 失效 ${badIds.size}" else "$total 个已启用书源",
                            Modifier.padding(top = 6.dp), color = c.secondary, style = IdjType.action)
                    }
                }
                if (!busy) GlassTextField(keyword, { keyword = it }, label = "校验关键词", placeholder = "默认：我的")
                if (results.isNotEmpty()) NovelStrip(listOf("全部", "正常", "失效"), filter, { it }, Modifier.padding(top = 12.dp)) { filter = it }
                if (!busy && badIds.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
                    GlassTextButton("停用失效源", Modifier.weight(1f), color = c.secondary) { onDisableInvalid(badIds); dismiss() }
                    if (removable.isNotEmpty()) GlassTextButton("删除失效源", Modifier.weight(1f), color = c.danger) { deleting = true }
                }
            }
            items(shown, key = { it.sourceId }) { result ->
                Hairline()
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(result.sourceName, color = c.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${result.latencyMs} ms · ${result.detail}", Modifier.padding(top = 5.dp), color = c.secondary, style = IdjType.meta,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Text(result.status.label, color = if (result.status == LegadoTools.CheckStatus.OK) c.secondary else c.danger, style = IdjType.meta)
                }
            }
        }
        GlassButton(if (busy) "停止校验" else if (vm.started) "重新校验" else "开始校验",
            Modifier.padding(16.dp).fillMaxWidth(), shape = CircleShape) {
            if (busy) vm.stop() else { filter = "全部"; startCheck() }
        }
        if (deleting) GlassConfirm({ deleting = false }, "删除 ${removable.size} 个失效源？", "删除", { onDeleteInvalid(removable); dismiss() },
            message = "需要重新导入才能恢复，不会删除书架上的书籍。", destructive = true)
    }
}

// MARK: - 4. Replace / Purify Rules Sheet (with Live Preview + Legado JSON Import/Export)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelReplaceRulesSheet(onDismiss: () -> Unit) {
    val c = IdjThemeColors
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    val rules = remember(revision) { LegadoReplaceStore.all() }
    var editing by remember { mutableStateOf<LegadoReplaceRule?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    var importing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    fun newRule() { editing = LegadoReplaceRule(isRegex = false) }
    NovelWindow(onDismiss) {
        NovelHeader("替换净化", onDismiss) {
            if (rules.isNotEmpty()) GlassTextButton("新建", color = c.secondary, icon = Icons.Rounded.Add, onClick = ::newRule)
        }
        if (rules.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            NovelNotice("暂无净化规则", "新建规则", ::newRule)
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 18.dp)) {
            items(rules, key = { it.id }) { rule ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f).pressClick { editing = rule }.padding(vertical = 16.dp)) {
                        Text(rule.name.ifBlank { rule.pattern }, color = c.text, fontSize = 16.sp, lineHeight = 22.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val tags = listOfNotNull(if (rule.isRegex) "正则" else "文本", "标题".takeIf { rule.scopeTitle },
                            "正文".takeIf { rule.scopeContent }, rule.scope.ifBlank { "全部书籍" })
                        Text(tags.joinToString(" · "), Modifier.padding(top = 5.dp), style = IdjType.meta, color = c.secondary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${rule.pattern}  →  ${rule.replacement.ifEmpty { "删除" }}", Modifier.padding(top = 12.dp).fillMaxWidth()
                            .background(c.surface, RoundedCornerShape(12.dp)).padding(12.dp), style = IdjType.action, color = c.secondary,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    NovelSwitch(rule.isEnabled, rule.name) { LegadoReplaceStore.setEnabled(rule.id, it); revision++ }
                }
                Hairline()
            }
        }
        toastMsg?.let { Text(it, Modifier.padding(horizontal = 18.dp), style = IdjType.meta, color = c.secondary) }
        Row(Modifier.fillMaxWidth().padding(16.dp).novelPaper(32.dp).padding(6.dp)) {
            GlassTextButton("导入", Modifier.weight(1f), color = c.secondary, icon = Icons.Rounded.Download) { importing = true }
            if (rules.isNotEmpty()) GlassTextButton("复制导出", Modifier.weight(1f), color = c.secondary, icon = Icons.Rounded.ContentCopy) {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("replace-rules", LegadoReplaceStore.exportJson()))
                toastMsg = "已复制 ${rules.size} 条规则"
            }
        }
    }
    if (importing) GlassBottomSheet({ importing = false }, title = "导入净化规则", scroll = true) {
        var raw by remember { mutableStateOf("") }
        var problem by remember { mutableStateOf<String?>(null) }
        GlassTextField(raw, { raw = it; problem = null }, placeholder = "粘贴规则 JSON", singleLine = false, minLines = 5, error = problem)
        GlassButton("导入", Modifier.fillMaxWidth().padding(top = 14.dp), enabled = raw.isNotBlank(), shape = CircleShape) {
            runCatching {
                val parsed = LegadoReplaceStore.parseJson(raw)
                require(parsed.isNotEmpty() && parsed.all { it.scopeContent || it.scopeTitle })
                parsed.filter { it.isRegex }.forEach { Regex(it.pattern) }
                LegadoReplaceStore.importJson(raw)
            }.onSuccess { toastMsg = "已导入 $it 条规则"; revision++; importing = false }
                .onFailure { problem = "请检查规则、正则或 JSON 格式" }
        }
    }

    editing?.let { initial ->
        var name by remember(initial.id) { mutableStateOf(initial.name) }
        var pattern by remember(initial.id) { mutableStateOf(initial.pattern) }
        var replacement by remember(initial.id) { mutableStateOf(initial.replacement) }
        var scopeText by remember(initial.id) { mutableStateOf(initial.scope) }
        var isRegex by remember(initial.id) { mutableStateOf(initial.isRegex) }
        var scopeTitle by remember(initial.id) { mutableStateOf(initial.scopeTitle) }
        var scopeContent by remember(initial.id) { mutableStateOf(initial.scopeContent) }
        var sample by remember(initial.id) { mutableStateOf("") }

        val draft = initial.copy(name = name, pattern = pattern, replacement = replacement, scope = scopeText, isRegex = isRegex, scopeTitle = scopeTitle, scopeContent = scopeContent)
        val invalid = remember(pattern, isRegex) { isRegex && runCatching { Regex(pattern) }.isFailure }
        val preview by produceState("", draft, sample) {
            value = if (invalid || sample.isEmpty()) "" else withContext(Dispatchers.Default) { draft.applyTo(sample) }
        }
        val exists = rules.any { it.id == initial.id }

        GlassBottomSheet({ editing = null }, title = if (exists) "编辑净化规则" else "新建净化规则", contentPadding = PaddingValues(horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassTextField(name, { name = it }, placeholder = "规则名称", singleLine = true)
                GlassTextField(pattern, { pattern = it }, placeholder = "匹配内容（正则或纯文本）", singleLine = false, maxLines = 3,
                    error = if (invalid) "正则表达式无效" else null)
                GlassTextField(replacement, { replacement = it }, placeholder = "替换为（留空表示删除）", singleLine = false, maxLines = 2)
                GlassTextField(scopeText, { scopeText = it }, placeholder = "作用范围（书名或书源 URL，逗号分隔，留空全局生效）", singleLine = true)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("正则" to isRegex, "正文" to scopeContent, "标题" to scopeTitle).forEach { (label, active) ->
                        GlassTextButton(label, Modifier.weight(1f).background(if (active) c.bg else c.surface, CircleShape),
                            color = if (active) c.text else c.secondary, icon = if (active) Icons.Rounded.Check else null, fontSize = 14.sp) {
                            when (label) { "正则" -> isRegex = !isRegex; "正文" -> scopeContent = !scopeContent; else -> scopeTitle = !scopeTitle }
                        }
                    }
                }
                if (!scopeTitle && !scopeContent) Text("请选择标题或正文", color = c.danger, style = IdjType.meta)
                Text("实时预览样本", color = c.secondary, fontSize = 12.sp)
                GlassTextField(sample, { sample = it }, placeholder = "输入测试文本", singleLine = false, maxLines = 3)
                if (sample.isNotBlank() && !invalid) Column(Modifier.fillMaxWidth().background(c.bg, RoundedCornerShape(14.dp)).padding(14.dp)) {
                    Text("预览结果", color = c.secondary, style = IdjType.meta)
                    Text(preview, color = c.text, style = IdjType.body)
                }
                if (exists) GlassTextButton("删除规则", Modifier.fillMaxWidth(), color = c.danger) { deleting = true }
                GlassButton("保存规则", Modifier.fillMaxWidth(), size = ButtonSize.Large, shape = CircleShape,
                    enabled = name.isNotBlank() && pattern.isNotEmpty() && !invalid && (scopeTitle || scopeContent)) {
                    LegadoReplaceStore.upsert(draft)
                    revision++
                    editing = null
                }
                if (deleting) GlassConfirm({ deleting = false }, "删除此规则？", "删除", {
                    LegadoReplaceStore.remove(initial.id); revision++; deleting = false; editing = null
                }, message = "删除后不再处理匹配的文字。", destructive = true)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

// MARK: - 5. Source Code Editor Sheet (JSON or Single-File mainJs)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelSourceEditorSheet(
    source: NovelSource,
    onSave: (NovelSource) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    val isJs = source.isJsSource
    var text by remember(source.id) { mutableStateOf(if (isJs) source.mainJs else source.json.toString(2)) }
    var error by remember { mutableStateOf<String?>(null) }

    GlassBottomSheet(onDismiss, title = if (isJs) "编辑 JS 书源 · ${source.name}" else "编辑书源 JSON · ${source.name}", contentPadding = PaddingValues(horizontal = 16.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassTextField(
                value = text,
                onValueChange = { text = it; error = null },
                modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 420.dp),
                placeholder = if (isJs) "单文件 JS 书源脚本" else "Legado 书源 JSON",
                singleLine = false,
                maxLines = 24,
            )
            error?.let { Text(it, color = c.danger, fontSize = 12.sp) }
            GlassButton("校验并保存", Modifier.fillMaxWidth(), size = ButtonSize.Large) {
                runCatching {
                    val updated = if (isJs) LegadoJsSource.extract(text) else NovelSource(JSONObject(text))
                    onSave(updated)
                    onDismiss()
                }.onFailure { error = it.message ?: "格式错误" }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// MARK: - 6. Paragraph Review Sheet (段评)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NovelReviewSheet(
    source: NovelSource,
    chapter: NovelChapter,
    bookUrl: String,
    bookName: String,
    onDismiss: () -> Unit,
) {
    val c = IdjThemeColors
    val vm: NovelReviewViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "novel-review")
    remember(vm, source.id, chapter.url) { vm.bind("${source.id}|${chapter.url}") }
    LaunchedEffect(vm, source.id, chapter.url) { vm.loadOnce(source, chapter, bookUrl, bookName) }
    val summary = vm.summary
    val selectedPara = vm.selectedPara
    val detail = vm.detail
    val busy = vm.busy
    val error = vm.error

    GlassBottomSheet(onDismiss, title = "本章段评 · ${chapter.title}", contentPadding = PaddingValues(horizontal = 16.dp)) {
        if (busy) GlassLoadingBar(Modifier.padding(vertical = 12.dp))
        error?.let { Text(it, color = c.danger, fontSize = 13.sp) }
        val paras = summary?.counts?.entries?.sortedBy { it.key }.orEmpty()
        if (paras.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((idx, cnt) in paras) {
                    val label = if (idx < 0) "标题 ($cnt)" else "第${idx}段 ($cnt)"
                    ToneChip(label, selectedPara == idx, small = true) {
                        vm.select(source, chapter, idx, bookUrl, bookName)
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val itemsList = detail?.items.orEmpty()
            if (!busy && itemsList.isEmpty()) item { Text("暂无段评", color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(16.dp)) }
            items(itemsList, key = { it.id }) { cm ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.glass).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(cm.name, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (cm.time.isNotBlank()) Text(cm.time, color = c.tertiary, fontSize = 11.sp)
                        Spacer(Modifier.weight(1f))
                        if (cm.likeCount > 0) Text("赞 ${cm.likeCount}", color = c.secondary, fontSize = 11.sp)
                    }
                    Text(cm.content, color = c.text, fontSize = 14.sp, lineHeight = 20.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

// MARK: - 7. Inline Decoded Chapter Image Renderer (`<img src="..."/>` & Manga type=2)

internal sealed class ChapterSegment {
    data class TextBlock(val text: String) : ChapterSegment()
    data class ImageBlock(val url: String) : ChapterSegment()
}

private val imgTagRegex = Regex("""<img\s+src="([^"]+)"\s*/?>""", RegexOption.IGNORE_CASE)

internal fun splitChapterSegments(body: String): List<ChapterSegment> {
    if (!body.contains("<img", ignoreCase = true)) return listOf(ChapterSegment.TextBlock(body))
    val out = ArrayList<ChapterSegment>()
    var cursor = 0
    for (m in imgTagRegex.findAll(body)) {
        val before = body.substring(cursor, m.range.first).trim()
        if (before.isNotEmpty()) out += ChapterSegment.TextBlock(before)
        out += ChapterSegment.ImageBlock(m.groupValues[1])
        cursor = m.range.last + 1
    }
    val tail = body.substring(cursor).trim()
    if (tail.isNotEmpty()) out += ChapterSegment.TextBlock(tail)
    return out
}

@Composable
internal fun NovelInlineImage(
    url: String,
    source: NovelSource?,
    modifier: Modifier = Modifier,
) {
    val c = IdjThemeColors
    // 插件插图是 `idjimg://` 引用：交给 Coil 的 PluginImageFetcher（每跳都按该插件的 media 白名单校验）。
    if (source?.isPlugin == true && url.startsWith(com.iduanju.jiebudiao.core.plugin.PluginMedia.scheme)) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(8.dp)),
        )
        return
    }
    var bitmap by remember(url, source?.id) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(url, source?.id) { mutableStateOf(false) }

    LaunchedEffect(url, source?.id) {
        failed = false; bitmap = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val headers = source?.let { NovelSources.headers(it) }
                val resp = NovelSources.fetchBytes(url, "GET", headers, byteArrayOf(), source = source)
                require(resp.status in 200..299 && resp.bytes.isNotEmpty()) { "HTTP ${resp.status}" }
                val bytes = if (source != null) LegadoJsSource.decodeImageBytes(source, url, resp.bytes, isCover = false) else resp.bytes
                decodeBoundedBitmap(bytes)
            }.getOrNull()
        }
        if (loaded != null) bitmap = loaded else failed = true
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(8.dp)),
        )
    } else if (failed) {
        Box(modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(8.dp)).background(c.glass).padding(16.dp), contentAlignment = Alignment.Center) {
            Text("图片加载失败", color = c.secondary, fontSize = 12.sp)
        }
    } else {
        Box(modifier.fillMaxWidth().height(180.dp).padding(vertical = 6.dp).clip(RoundedCornerShape(8.dp)).background(c.glass), contentAlignment = Alignment.Center) {
            GlassSpinner(size = 20.dp)
        }
    }
}


private tailrec fun android.content.Context.novelFindActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.novelFindActivity()
    else -> null
}
