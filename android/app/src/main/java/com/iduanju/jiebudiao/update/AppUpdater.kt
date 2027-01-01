package com.iduanju.jiebudiao.update

import kotlinx.coroutines.launch

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.iduanju.jiebudiao.core.plugin.PluginInstallHttp
import com.iduanju.jiebudiao.core.update.AppRelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.security.MessageDigest

/**
 * Checks GitHub Releases for a newer `*-android` build, downloads its APK and hands it to the system installer.
 * Auto checks (app start) are throttled and silent on failure; 我的 → 检查更新 reports every outcome.
 */
class AppUpdater(private val ctx: Context) {
    /** App-lifetime scope (ctx is the Application): dialogs closing or rotating never cancel a download. */
    private val asyncScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private val cleanup = asyncScope.launch(Dispatchers.IO) { File(ctx.cacheDir, "updates/download.part").delete() }
    private var downloadJob: Job? = null
    @Volatile private var downloadCall: okhttp3.Call? = null

    fun downloadAsync(release: AppRelease) {
        if (phase is Phase.Downloading) return
        downloadJob = asyncScope.launch { download(release) }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadCall?.cancel()
    }
    /** Result of the last manual check for the UI to show once (no UI callback is held at app scope). */
    var pendingCheckMessage by mutableStateOf<String?>(null)
    fun manualCheckAsync() = asyncScope.launch { manualCheck()?.let { pendingCheckMessage = it } }
    sealed interface Phase {
        data object Idle : Phase
        data class Downloading(val read: Long, val total: Long) : Phase
        data class Ready(val file: File) : Phase
        data class Failed(val message: String) : Phase
    }

    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)
    private val http get() = PluginInstallHttp.updateClient
    private val dir get() = File(ctx.cacheDir, "updates").apply { mkdirs() }

    /** Release shown in the update dialog (null = no dialog). */
    var offer by mutableStateOf<AppRelease?>(null)
    var phase by mutableStateOf<Phase>(Phase.Idle)
    var checking by mutableStateOf(false)
        private set
    var autoCheckEnabled by mutableStateOf(sp.getBoolean(KEY_AUTO_CHECK, false))
        private set
    var mirrorPrefix by mutableStateOf(
        runCatching { AppRelease.normalizeMirrorPrefix(sp.getString(KEY_MIRROR, "").orEmpty()).orEmpty() }.getOrDefault(""),
    )
        private set

    fun updateAutoCheckEnabled(enabled: Boolean) {
        autoCheckEnabled = enabled
        sp.edit().putBoolean(KEY_AUTO_CHECK, enabled).apply()
    }

    val mirrorLabel: String
        get() = mirrorPrefix.takeIf { it.isNotEmpty() }?.let { AppRelease.mirrorHost(it).ifEmpty { "已配置" } } ?: "直连 GitHub"

    /** Validates and persists the optional GitHub mirror prefix; returns error message on invalid input or null on success. */
    fun setMirrorPrefix(raw: String): String? = try {
        val norm = AppRelease.normalizeMirrorPrefix(raw).orEmpty()
        mirrorPrefix = norm
        sp.edit().putString(KEY_MIRROR, norm).apply()
        null
    } catch (e: IllegalArgumentException) {
        e.message ?: "更新加速镜像格式无效"
    }

    val currentVersion: List<Int> by lazy {
        val name = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
        AppRelease.parseVersion(name) ?: emptyList()
    }

    /** Launch check: respects [autoCheckEnabled], throttled to [AUTO_INTERVAL_MS], skips ignored tag, silent on failure. */
    suspend fun autoCheck() {
        val now = System.currentTimeMillis()
        if (!AppRelease.shouldAutoCheck(autoCheckEnabled, sp.getLong(KEY_LAST, 0), now, AUTO_INTERVAL_MS)) return
        val release = try {
            fetchNewer()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return
        }
        if (!autoCheckEnabled) return
        sp.edit().putLong(KEY_LAST, now).apply()
        if (release != null && release.tag != sp.getString(KEY_IGNORED, null)) present(release)
    }

    /** 我的 → 检查更新: always queries, ignores 忽略此版本, returns a footer message when there is no dialog. */
    suspend fun manualCheck(): String? {
        if (checking) return null
        checking = true
        return try {
            val r = fetchNewer()
            sp.edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
            if (r == null) "已是最新版本（${currentVersion.joinToString(".")}）" else { present(r); null }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val hint = if (mirrorPrefix.isEmpty()) "（国内网络可在「更新加速镜像」配置 GitHub 加速前缀）" else ""
            "检查更新失败：${e.message ?: e.javaClass.simpleName}$hint"
        } finally { checking = false }
    }

    fun ignore(r: AppRelease) { sp.edit().putString(KEY_IGNORED, r.tag).apply(); dismiss() }
    fun dismiss() { offer = null; if (phase !is Phase.Downloading) phase = Phase.Idle }

    fun selectRelease(r: AppRelease) {
        present(r)
    }

    private fun present(r: AppRelease) {
        if (offer != null || phase is Phase.Downloading) return
        offer = r
        val f = apkFile(r)
        phase = if (f.isFile && f.length() == r.apkSize) Phase.Ready(f) else Phase.Idle
    }

    private suspend fun fetchReleasesJson(): String = withContext(Dispatchers.IO) {
        val mirror = mirrorPrefix
        val urls = buildList {
            if (mirror.isNotEmpty()) add(AppRelease.applyMirror(AppRelease.API, mirror))
            add(AppRelease.API)
        }.distinct()
        var lastError: Exception? = null
        for (url in urls) {
            try {
                val req = Request.Builder().url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "iDuanJu-Android")
                    .build()
                return@withContext http.newCall(req).execute().use { resp ->
                    if (resp.code == 403 || resp.code == 429) error("GitHub 请求过于频繁，请稍后再试")
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    resp.body!!.string()
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("无法连接更新服务器")
    }

    suspend fun fetchReleaseList(): List<AppRelease> = AppRelease.allAndroid(fetchReleasesJson())

    private suspend fun fetchNewer(): AppRelease? =
        AppRelease.newestAndroid(fetchReleasesJson())?.takeIf { AppRelease.compare(it.version, currentVersion) > 0 }

    private fun apkFile(r: AppRelease) = File(dir, "iDuanJu-${r.versionName}-android.apk")

    private suspend fun download(r: AppRelease) {
        phase = Phase.Downloading(0, r.apkSize)
        phase = try {
            cleanup.join()
            withContext(Dispatchers.IO) {
                dir.listFiles()?.forEach { it.delete() } // old APKs
                val part = File(dir, "download.part")
                val mirror = mirrorPrefix
                // Third-party mirrors are ONLY used when GitHub provides a verifiable SHA-256 digest.
                val candidates = buildList {
                    if (mirror.isNotEmpty() && !r.sha256.isNullOrBlank()) {
                        add(AppRelease.applyMirror(r.apkUrl, mirror) to true)
                    }
                    add(r.apkUrl to false)
                }.distinctBy { it.first }
                var lastError: Exception? = null
                for ((targetUrl, viaMirror) in candidates) {
                    try {
                        part.delete()
                        val md = MessageDigest.getInstance("SHA-256")
                        val call = http.newCall(Request.Builder().url(targetUrl).header("User-Agent", "iDuanJu-Android").build())
                        downloadCall = call
                        ensureActive()
                        call.execute().use { resp ->
                            if (!resp.isSuccessful) error("HTTP ${resp.code}")
                            val body = resp.body!!
                            val total = body.contentLength().takeIf { it > 0 } ?: r.apkSize
                            var read = 0L
                            var lastPost = 0L
                            body.byteStream().use { inp ->
                                part.outputStream().use { out ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        ensureActive()
                                        val n = inp.read(buf); if (n < 0) break
                                        out.write(buf, 0, n); md.update(buf, 0, n); read += n
                                        if (read - lastPost > 256 * 1024) { lastPost = read; withContext(Dispatchers.Main) { phase = Phase.Downloading(read, total) } }
                                    }
                                }
                            }
                        }
                        val hex = md.digest().joinToString("") { "%02x".format(it) }
                        if (viaMirror && r.sha256.isNullOrBlank()) {
                            part.delete()
                            error("缺少校验摘要，已拒绝镜像安装包")
                        }
                        if (r.sha256 != null && hex != r.sha256) {
                            part.delete()
                            error("校验失败（SHA-256 不一致）")
                        }
                        ensureActive()
                        val f = apkFile(r)
                        check(part.renameTo(f)) { "保存安装包失败" }
                        return@withContext Phase.Ready(f)
                    } catch (e: Exception) {
                        ensureActive()
                        lastError = e
                    } finally {
                        downloadCall = null
                        part.delete()
                    }
                }
                throw lastError ?: IllegalStateException("下载失败")
            }
        } catch (cancelled: CancellationException) {
            phase = Phase.Idle
            throw cancelled
        } catch (failure: Exception) {
            val hint = if (mirrorPrefix.isEmpty()) "（可在「我的 → 关于与更新 → 更新加速镜像」配置加速前缀）" else ""
            Phase.Failed("下载失败：${failure.message ?: failure.javaClass.simpleName}$hint")
        }
    }

    fun install(file: File): String? {
        if (!file.isFile) {
            phase = Phase.Failed("安装包已被清理，请重新下载")
            return null
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ctx.packageManager.canRequestPackageInstalls()) {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "请允许 戒不掉「安装未知应用」，返回后再点一次「安装」。"
            } else {
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
                null
            }
        } catch (_: ActivityNotFoundException) {
            "此设备无法打开安装页面，请使用系统安装器手动安装"
        } catch (_: SecurityException) {
            "系统已阻止安装，请检查安装权限"
        }
    }

    companion object {
        private const val KEY_LAST = "update.lastCheck"
        private const val KEY_IGNORED = "update.ignoredTag"
        private const val KEY_MIRROR = "update.mirrorPrefix"
        private const val KEY_AUTO_CHECK = "update.autoCheck"
        const val AUTO_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}
