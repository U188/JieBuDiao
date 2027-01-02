package com.iduanju.jiebudiao.ui.profile

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.webkit.WebViewFeature
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.IdjApp
import com.iduanju.jiebudiao.plugin.PluginQrSession
import com.iduanju.jiebudiao.plugin.PluginQrStatus
import com.iduanju.jiebudiao.plugin.PluginCookieImportPolicy
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Universal login dialog for ANY idj1 plugin declaring `permissions.login: true`.
 * Supports plugin QR login and manually imported cookies verified by accountProfile.
 */
@Composable
fun PluginLoginDialog(
    pluginId: String,
    onDismiss: () -> Unit,
    onLoggedIn: (String) -> Unit = {},
) {
    androidx.compose.runtime.key(pluginId) { PluginLoginContent(pluginId, onDismiss, onLoggedIn) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PluginLoginContent(pluginId: String, onDismiss: () -> Unit, onLoggedIn: (String) -> Unit) {
    val c = IdjThemeColors
    val ctx = LocalContext.current
    val ia = IdjApp.instance
    val accounts = ia.pluginAccounts
    androidx.compose.runtime.DisposableEffect(pluginId) {
        ia.plugins.loginActive(pluginId, true)
        onDispose { ia.plugins.loginActive(pluginId, false) }
    }
    val scope = rememberCoroutineScope()
    val pluginName = remember(pluginId) { ia.plugins.manifest(pluginId)?.name ?: "插件" }
    val supportsQr = remember(pluginId) { accounts.supportsQrLogin(pluginId) }

    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusText by remember { mutableStateOf("正在获取登录二维码…") }
    var expired by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var useManualCookie by remember { mutableStateOf(!supportsQr) }
    var manualCookie by remember { mutableStateOf("") }
    var savingCookie by remember { mutableStateOf(false) }
    var showWebLogin by remember { mutableStateOf(false) }
    val webLoginUrl = remember(pluginId) {
        accounts.loginUrl(pluginId)?.takeIf(PluginCookieImportPolicy::isValidLoginUrl)
    }

    if (showWebLogin && webLoginUrl != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
        PluginWebLoginDialog(
            pluginId = pluginId,
            loginUrl = webLoginUrl,
            onDismiss = { showWebLogin = false },
            onVerified = { nickname -> onLoggedIn(nickname); onDismiss() },
        )
    }

    fun submitManualCookie() {
        val raw = manualCookie.trim()
        if (raw.isEmpty() || savingCookie) return
        savingCookie = true
        scope.launch {
            val prof = try {
                val count = withContext(Dispatchers.IO) { ia.plugins.importManualCookies(pluginId, raw) }
                if (count <= 0) {
                    errorText = "未解析出有效 Cookie，请检查格式"
                    return@launch
                }
                accounts.refreshProfile(pluginId, pullAfter = true, fresh = true)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorText = "登录验证失败，请重试"
                return@launch
            } finally {
                savingCookie = false
            }
            if (prof != null) {
                onLoggedIn(prof.nickname)
                onDismiss()
            } else {
                errorText = "Cookie 已保存，但插件未确认有效账号信息"
            }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pluginId, generation, supportsQr, useManualCookie, showWebLogin, lifecycle) {
        if (!supportsQr || useManualCookie || showWebLogin) return@LaunchedEffect
        loading = true
        expired = false
        errorText = null
        statusText = "正在获取登录二维码…"
        qrBitmap = null
        val session: PluginQrSession = try {
            accounts.startQrLogin(pluginId)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            loading = false
            errorText = e.message?.let { com.iduanju.jiebudiao.diagnosticText(it) } ?: "获取二维码失败"
            return@LaunchedEffect
        }
        qrBitmap = withContext(Dispatchers.Default) {
            session.qrImageBase64?.let(::decodeQrBitmap)
                ?: session.qrUrl?.let { com.iduanju.jiebudiao.music.LocalQrCode.encodeBitmap(it, 384) }
        }
        loading = false
        if (qrBitmap == null) {
            errorText = "二维码无法显示，请刷新或改用其他登录方式"
            return@LaunchedEffect
        }
        statusText = "请扫码并在手机上确认登录"
        val deadline = System.currentTimeMillis() + session.expiresIn * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(2000L)
            lifecycle.withResumed { }
            if (System.currentTimeMillis() >= deadline) break
            when (val st = accounts.pollQrLogin(session)) {
                is PluginQrStatus.Waiting -> statusText = "请扫码并在手机上确认登录"
                is PluginQrStatus.Scanned -> statusText = "已扫码，请在手机上点击确认…"
                is PluginQrStatus.Confirmed -> {
                    statusText = "扫码已确认，正在验证账号信息…"
                    val prof = accounts.refreshProfile(pluginId, pullAfter = true, fresh = true)
                    if (prof != null) {
                        onLoggedIn(prof.nickname)
                        onDismiss()
                        return@LaunchedEffect
                    }
                    errorText = "扫码已确认，但插件未返回有效账号信息"
                    statusText = "请确认登录状态后重试"
                    return@LaunchedEffect
                }
                is PluginQrStatus.Expired -> {
                    expired = true
                    statusText = "二维码已过期，请点击刷新"
                    return@LaunchedEffect
                }
                is PluginQrStatus.Failed -> statusText = st.message
            }
        }
        expired = true
        statusText = "二维码已过期，请点击刷新"
    }

    GlassDialog(onDismiss, title = "$pluginName 登录", maxWidth = 380.dp, contentPadding = PaddingValues(0.dp)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("$pluginName 登录", color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            Text(
                ia.plugins.manifest(pluginId)?.loginInstructions
                    ?: if (useManualCookie) "粘贴浏览器登录后的 Cookie" else "使用对应官方 App 扫码确认",
                color = c.secondary,
                fontSize = 13.sp,
            )

            if (useManualCookie) {
                OutlinedTextField(
                    value = manualCookie,
                    onValueChange = { manualCookie = it; errorText = null },
                    placeholder = { Text("粘贴 key1=val1; key2=val2 或 JSON Cookie…") },
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (errorText != null) {
                    Text(errorText!!, color = c.danger, fontSize = 12.sp, textAlign = TextAlign.Center)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                    GlassButton(
                        if (savingCookie) "校验中…" else "保存 Cookie",
                        size = ButtonSize.Small,
                        enabled = !savingCookie && manualCookie.isNotBlank(),
                        onClick = { submitManualCookie() },
                    )
                    GlassButton("关闭", tone = ButtonTone.Glass, size = ButtonSize.Small, onClick = onDismiss)
                }
                if (supportsQr) {
                    GlassTextButton("改用扫码登录", color = c.accent, fontSize = 13.sp, enabled = !savingCookie) {
                        errorText = null
                        useManualCookie = false
                    }
                }
            } else {
                Box(
                    Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = qrBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "登录二维码",
                            modifier = Modifier.size(196.dp).alpha(if (expired) 0.25f else 1f),
                            contentScale = ContentScale.Fit,
                        )
                    } else if (loading) {
                        GlassSpinner(size = 28.dp)
                    }
                    if (expired) {
                        GlassButton("刷新二维码", size = ButtonSize.Small) { generation++ }
                    }
                }

                Text(
                    errorText ?: statusText,
                    color = if (errorText != null) c.danger else c.secondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                    val bmp = qrBitmap
                    if (bmp != null && !expired) {
                        GlassButton("保存相册", tone = ButtonTone.Glass, size = ButtonSize.Small) {
                            val saved = saveBitmapToGallery(ctx, bmp, "idj_${pluginId.substringAfterLast('.')}_qr")
                            GlassToast.show(if (saved) "二维码已保存到相册" else "保存失败")
                        }
                    }
                    if (!expired) GlassButton("刷新", tone = ButtonTone.Glass, size = ButtonSize.Small, enabled = !loading) { generation++ }
                    GlassButton("关闭", tone = ButtonTone.Glass, size = ButtonSize.Small, onClick = onDismiss)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
                    GlassTextButton("手动导入 Cookie", color = c.secondary, fontSize = 13.sp) {
                        errorText = null
                        useManualCookie = true
                    }
                }
                if (webLoginUrl != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    GlassTextButton("网页登录", color = c.accent, fontSize = 13.sp) {
                        showWebLogin = true
                    }
                }
            }

            Text(
                if (webLoginUrl != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
                    "网页登录使用独立 WebKit Profile；完成登录后仅回收声明域 Cookie，并验证账号状态。"
                else "网页登录需要当前 Android System WebView 支持独立 Profile；可使用扫码或手动导入 Cookie。",
                color = c.tertiary,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun saveBitmapToGallery(ctx: Context, bmp: Bitmap, baseName: String): Boolean = runCatching {
    val fileName = "${baseName}_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/JieBuDiao")
        }
    }
    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    ctx.contentResolver.openOutputStream(uri)?.use { out ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
    } ?: return false
    true
}.getOrDefault(false)
