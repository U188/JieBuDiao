package com.iduanju.jiebudiao.ui.components

import com.iduanju.jiebudiao.diagnosticText

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.iduanju.jiebudiao.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Runtime circuit breaker and cold-start native-crash watchdog for GPU glass/blur effects
 * (AGSL [android.graphics.RuntimeShader], manual [android.graphics.RenderNode] backdrop recording,
 * Haze blur layers, and cross-window [android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND]).
 *
 * Why both layers are needed:
 * 1. Kotlin `try/catch` catches Java/Kotlin exceptions (e.g. strict AGSL shader compilation / uniform errors
 *    on Android 16 / HyperOS 3) and immediately falls back within the same frame.
 * 2. Native `SIGSEGV` crashes in `RenderThread` / `libhwui` / GPU drivers (e.g. Mali/Immortalis Vulkan on
 *    early Android 16 ROMs) terminate the process before any Kotlin `catch` block can execute. The synchronous
 *    cold-start probe persists `probe_in_flight=true` before Frame 1 and clears it only after 3 clean animation
 *    frames (or normal `onStop`). If the process dies mid-startup, the very next launch automatically starts in
 *    Safe Render Mode (pure translucent Compose surfaces without `RenderNode`/`RuntimeShader`/`Haze`/`FLAG_BLUR_BEHIND`)
 *    for the current `(Build.FINGERPRINT, VERSION_CODE)` pair.
 */
object GlassRenderSafety {
    private const val TAG = "IDJ-GlassSafety"
    private const val PREF_NAME = "idj_render_guard"
    private const val KEY_SAFE_BUILD = "safe_mode_build"
    private const val KEY_PROBE_IN_FLIGHT = "probe_in_flight"
    private const val KEY_PROBE_BUILD = "probe_build"
    private const val KEY_VERIFIED_BUILD = "verified_build"

    internal data class LaunchDecision(
        val safeModeActive: Boolean,
        val trippedFromPreviousCrash: Boolean,
    )

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var filesDirRef: File? = null
    @Volatile private var currentBuildKey: String = ""
    @Volatile private var verifiedBuildKey: String? = null
    @Volatile private var probeArmedInSession: Boolean = false

    /** Disables AGSL [android.graphics.RuntimeShader] surfaces and selection lenses (falls back to frosted/translucent). */
    var agslDisabled by mutableStateOf(false)
        private set

    /** Disables ALL hardware backdrop blur (`RenderNode` recording, AGSL, Haze blur, and `FLAG_BLUR_BEHIND`). */
    var hardwareBlurDisabled by mutableStateOf(false)
        private set

    /** True when the current launch automatically entered Safe Render Mode because the previous launch crashed on Frame 1. */
    var trippedFromPreviousCrash by mutableStateOf(false)
        private set

    val canUseAgsl: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !agslDisabled && !hardwareBlurDisabled

    val canUseBackdropBlur: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hardwareBlurDisabled

    val canUseHazeBlur: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hardwareBlurDisabled

    val canUseWindowBlur: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hardwareBlurDisabled

    /** Pure decision function for unit tests and startup evaluation. */
    internal fun evaluateLaunchState(
        currentBuildKey: String,
        savedSafeBuildKey: String?,
        savedProbeInFlight: Boolean,
        savedProbeBuildKey: String?,
    ): LaunchDecision {
        if (currentBuildKey.isEmpty()) {
            return LaunchDecision(safeModeActive = false, trippedFromPreviousCrash = false)
        }
        if (savedSafeBuildKey == currentBuildKey) {
            return LaunchDecision(safeModeActive = true, trippedFromPreviousCrash = false)
        }
        if (savedProbeInFlight && savedProbeBuildKey == currentBuildKey) {
            return LaunchDecision(safeModeActive = true, trippedFromPreviousCrash = true)
        }
        return LaunchDecision(safeModeActive = false, trippedFromPreviousCrash = false)
    }

    internal fun shouldArmStartupProbe(
        currentBuildKey: String,
        safeModeActive: Boolean,
        verifiedBuildKey: String?,
    ): Boolean = currentBuildKey.isNotEmpty() && !safeModeActive && verifiedBuildKey != currentBuildKey

    /** Call once from `IdjApp.onCreate()` before any Activity or Compose tree is created. */
    fun init(context: Context) {
        val app = context.applicationContext ?: context
        filesDirRef = app.filesDir
        val sp = runCatching { app.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }.getOrNull()
        prefs = sp
        val buildKey = "${Build.FINGERPRINT}|${BuildConfig.VERSION_CODE}"
        currentBuildKey = buildKey
        if (sp == null) return

        val savedSafe = sp.getString(KEY_SAFE_BUILD, null)
        val savedProbeInFlight = sp.getBoolean(KEY_PROBE_IN_FLIGHT, false)
        val savedProbeBuild = sp.getString(KEY_PROBE_BUILD, null)
        verifiedBuildKey = sp.getString(KEY_VERIFIED_BUILD, null)

        val decision = evaluateLaunchState(
            currentBuildKey = buildKey,
            savedSafeBuildKey = savedSafe,
            savedProbeInFlight = savedProbeInFlight,
            savedProbeBuildKey = savedProbeBuild,
        )
        hardwareBlurDisabled = decision.safeModeActive
        agslDisabled = decision.safeModeActive
        trippedFromPreviousCrash = decision.trippedFromPreviousCrash

        if (decision.trippedFromPreviousCrash) {
            runCatching { Log.w(TAG, "Previous cold start crashed during GPU render probe; enabling Safe Render Mode for $buildKey") }
            sp.edit()
                .putString(KEY_SAFE_BUILD, buildKey)
                .putBoolean(KEY_PROBE_IN_FLIGHT, false)
                .remove(KEY_VERIFIED_BUILD)
                .commit()
            recordDiagnostic("auto-safe-mode: previous cold start terminated during GPU render probe ($buildKey)")
        } else if (savedProbeInFlight && savedProbeBuild != buildKey) {
            // OS or app upgraded since an interrupted probe — clear stale flag so the new build probes cleanly.
            sp.edit().putBoolean(KEY_PROBE_IN_FLIGHT, false).apply()
        }
    }

    /**
     * Synchronously arms the cold-start probe before `MainActivity.setContent` renders Frame 1.
     * Uses `commit()` so the flag is on disk before `RenderThread` touches AGSL / `RenderNode` / `Haze`.
     * No-op once the current `(Build.FINGERPRINT, VERSION_CODE)` has already been verified healthy.
     */
    fun beginStartupRenderProbe() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!shouldArmStartupProbe(currentBuildKey, hardwareBlurDisabled, verifiedBuildKey)) return
        probeArmedInSession = true
        prefs?.edit()
            ?.putBoolean(KEY_PROBE_IN_FLIGHT, true)
            ?.putString(KEY_PROBE_BUILD, currentBuildKey)
            ?.commit()
    }

    /** Called after the root screen completes 3 clean animation frames without crashing. */
    fun markStartupRenderHealthy() {
        if (!probeArmedInSession) return
        probeArmedInSession = false
        verifiedBuildKey = currentBuildKey
        prefs?.edit()
            ?.putBoolean(KEY_PROBE_IN_FLIGHT, false)
            ?.putString(KEY_VERIFIED_BUILD, currentBuildKey)
            ?.apply()
    }

    /**
     * Called from `MainActivity.onStop()` so switching away before Frame 3 does not falsely
     * trip Safe Render Mode (a real native `SIGSEGV` or fatal UI crash never reaches `onStop()`).
     */
    fun cancelPendingStartupProbe() {
        if (!probeArmedInSession) return
        probeArmedInSession = false
        prefs?.edit()?.putBoolean(KEY_PROBE_IN_FLIGHT, false)?.apply()
    }

    /** Trips AGSL `RuntimeShader` fallback for the remainder of the session (keeps frosted/translucent). */
    fun tripAgsl(source: String, error: Throwable?) {
        if (!agslDisabled) {
            agslDisabled = true
            runCatching { Log.w(TAG, "Disabling AGSL Liquid Glass after error in $source", error) }
            recordDiagnostic("tripAgsl($source): ${error?.stackTraceToString() ?: "unknown"}")
        }
    }

    /** Trips full Safe Render Mode (disables AGSL, `RenderNode` backdrop, `Haze`, and `FLAG_BLUR_BEHIND`). */
    fun tripHardwareBlur(source: String, error: Throwable?) {
        val newlyTripped = !hardwareBlurDisabled
        agslDisabled = true
        hardwareBlurDisabled = true
        if (newlyTripped) {
            runCatching { Log.w(TAG, "Enabling Safe Render Mode after error in $source", error) }
            if (currentBuildKey.isNotEmpty()) {
                prefs?.edit()
                    ?.putString(KEY_SAFE_BUILD, currentBuildKey)
                    ?.putBoolean(KEY_PROBE_IN_FLIGHT, false)
                    ?.remove(KEY_VERIFIED_BUILD)
                    ?.apply()
            }
            recordDiagnostic("tripHardwareBlur($source): ${error?.stackTraceToString() ?: "unknown"}")
        }
    }

    internal fun resetForTest() {
        prefs = null
        filesDirRef = null
        currentBuildKey = ""
        verifiedBuildKey = null
        probeArmedInSession = false
        agslDisabled = false
        hardwareBlurDisabled = false
        trippedFromPreviousCrash = false
    }

    private fun recordDiagnostic(message: String) {
        val dir = filesDirRef ?: return
        runCatching {
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            File(dir, "last_render_fallback.txt").writeText(
                "time=$ts\nmodel=${Build.MANUFACTURER} ${Build.MODEL}\nsdk=${Build.VERSION.SDK_INT}\ndisplay=${Build.DISPLAY}\nfingerprint=${Build.FINGERPRINT}\nversion=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n\n$message\n"
            )
        }
    }
}

/**
 * Persists uncaught Java/Kotlin crashes before forwarding to the system handler so device-specific
 * startup failures can always be inspected without adb.
 *
 * Two files are maintained in `filesDir`:
 * - `last_crash.txt` (legacy): overwritten with the most recent crash only, format unchanged.
 * - `crash.log`: append-only history capped at [MAX_CRASH_LOG_BYTES] UTF-8 bytes. When the cap is
 *   exceeded the oldest entries are dropped at entry boundaries so the newest entry stays complete.
 */
object StartupCrashLog {
    private const val TAG = "IDJ-CrashLog"
    const val CRASH_LOG_FILE_NAME = "crash.log"
    const val LAST_CRASH_FILE_NAME = "last_crash.txt"
    const val MAX_CRASH_LOG_BYTES = 256 * 1024
    const val ENTRY_MARKER = "===== CRASH ENTRY ====="

    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val dir = (context.applicationContext ?: context).filesDir
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                recordCrash(
                    dir = dir,
                    threadName = thread.name,
                    throwable = throwable,
                    timestamp = ts,
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    deviceInfo = buildString {
                        appendLine("device=${Build.MANUFACTURER} ${Build.MODEL}")
                        appendLine("sdk=${Build.VERSION.SDK_INT} release=${Build.VERSION.RELEASE}")
                        appendLine("display=${Build.DISPLAY}")
                        append("renderSafeMode=${GlassRenderSafety.hardwareBlurDisabled} agslDisabled=${GlassRenderSafety.agslDisabled}")
                    },
                )
                Log.e(TAG, "Uncaught exception: ${throwable.javaClass.name}")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /**
     * Formats one crash entry for `crash.log`: marker line, time, versionName, exception class,
     * message, optional thread/device info, then the full stack trace. Pure and unit-testable.
     */
    fun formatCrashEntry(
        throwable: Throwable,
        timestamp: String,
        versionName: String,
        threadName: String = "",
        deviceInfo: String = "",
    ): String = buildString {
        appendLine(ENTRY_MARKER)
        appendLine("time=$timestamp")
        appendLine("versionName=$versionName")
        if (threadName.isNotEmpty()) appendLine("thread=$threadName")
        appendLine("exception=${throwable.javaClass.name}")
        appendLine("message=${throwable.message ?: ""}")
        if (deviceInfo.isNotEmpty()) appendLine(deviceInfo)
        append(throwable.stackTraceToString())
        if (!endsWith("\n")) appendLine()
    }.let(::diagnosticText)

    /**
     * Caps [content] at [maxBytes] UTF-8 bytes, dropping the oldest entries first. The result
     * starts at a complete entry boundary whenever one fits, so the newest entry stays whole.
     * Only when the newest entry alone exceeds the cap is it cut mid-entry (header kept, byte
     * budget respected); content without entry markers keeps its newest tail instead. Pure.
     */
    fun truncateCrashLog(content: String, maxBytes: Int = MAX_CRASH_LOG_BYTES): String {
        if (maxBytes <= 0) return ""
        if (content.isEmpty()) return content
        if (content.toByteArray(Charsets.UTF_8).size <= maxBytes) return content
        val starts = entryStartIndices(content)
        for (start in starts) {
            val suffix = content.substring(start)
            if (suffix.toByteArray(Charsets.UTF_8).size <= maxBytes) return suffix
        }
        if (starts.isNotEmpty()) return headWithinByteLimit(content.substring(starts.last()), maxBytes)
        return tailWithinByteLimit(content, maxBytes)
    }

    /** Pure append+truncate over in-memory content: [entry] goes last, cap enforced by [truncateCrashLog]. */
    fun appendToCrashLogContent(
        existing: String,
        entry: String,
        maxBytes: Int = MAX_CRASH_LOG_BYTES,
    ): String = truncateCrashLog(existing + entry, maxBytes)

    fun crashLogFile(dir: File): File = File(dir, CRASH_LOG_FILE_NAME)

    /** Appends [entry] to `crash.log` under [dir], rewriting truncated content only when the cap is exceeded. */
    fun appendCrashEntry(dir: File, entry: String, maxBytes: Int = MAX_CRASH_LOG_BYTES) {
        val file = crashLogFile(dir)
        file.appendText(entry, Charsets.UTF_8)
        if (file.length() > maxBytes) {
            file.writeText(truncateCrashLog(file.readText(Charsets.UTF_8), maxBytes), Charsets.UTF_8)
        }
    }

    /** Full `crash.log` text for UI display; empty string when the file is missing or unreadable. */
    fun readCrashLog(dir: File): String = runCatching {
        val file = crashLogFile(dir).takeIf { it.isFile && it.length() > 0 } ?: File(dir, LAST_CRASH_FILE_NAME)
        if (file.isFile) diagnosticText(file.readText(Charsets.UTF_8)) else ""
    }.getOrDefault("")

    fun readCrashLog(context: Context): String {
        val app = context.applicationContext ?: context
        return listOf(readCrashLog(app.filesDir), readSystemExits(app)).filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun readSystemExits(context: Context): String {
        if (Build.VERSION.SDK_INT < 30) return ""
        return runCatching {
            val clearedAt = File(context.filesDir, "exit-log-cleared-at").takeIf { it.isFile }
                ?.readText()?.toLongOrNull() ?: 0L
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 8)
                .filter { it.timestamp > clearedAt }
                .sortedBy { it.timestamp }
                .joinToString("\n") { exit ->
                    val reason = when (exit.reason) {
                        android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "低内存回收"
                        android.app.ApplicationExitInfo.REASON_CRASH -> "Java 崩溃"
                        android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "原生崩溃"
                        android.app.ApplicationExitInfo.REASON_ANR -> "ANR"
                        android.app.ApplicationExitInfo.REASON_USER_REQUESTED -> "用户或系统请求结束"
                        android.app.ApplicationExitInfo.REASON_SIGNALED -> "进程信号结束"
                        android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "资源使用超限"
                        else -> "其他原因"
                    }
                    buildString {
                        appendLine(ENTRY_MARKER)
                        appendLine("系统退出记录")
                        appendLine("time=${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(exit.timestamp))}")
                        appendLine("reason=$reason (${exit.reason}) status=${exit.status} importance=${exit.importance}")
                        appendLine("pssKiB=${exit.pss} rssKiB=${exit.rss}")
                    }
                }
        }.getOrDefault("")
    }

    @Synchronized fun clearCrashLog(dir: File): Boolean {
        fun remove(file: File) = runCatching { !file.exists() || file.delete() }.getOrDefault(false)
        return remove(crashLogFile(dir)) and remove(File(dir, LAST_CRASH_FILE_NAME))
    }

    fun clearCrashLog(context: Context): Boolean {
        val dir = (context.applicationContext ?: context).filesDir
        if (!clearCrashLog(dir)) return false
        return runCatching {
            File(dir, "exit-log-cleared-at").writeText(System.currentTimeMillis().toString())
            true
        }.getOrDefault(false)
    }

    /**
     * Records one crash: overwrites the legacy `last_crash.txt` and appends a formatted entry to
     * `crash.log`. Each write is isolated so a failure never propagates and masks the original crash.
     */
    @Synchronized fun recordCrash(
        dir: File,
        threadName: String,
        throwable: Throwable,
        timestamp: String,
        versionName: String,
        versionCode: Int = -1,
        deviceInfo: String = "",
    ) {
        runCatching {
            val legacy = buildString {
                appendLine("time=$timestamp")
                appendLine("thread=$threadName")
                if (deviceInfo.isNotEmpty()) appendLine(deviceInfo)
                appendLine(if (versionCode >= 0) "app=$versionName ($versionCode)" else "app=$versionName")
                appendLine()
                append(throwable.stackTraceToString())
            }
            File(dir, LAST_CRASH_FILE_NAME).writeText(diagnosticText(legacy))
        }
        runCatching {
            appendCrashEntry(
                dir,
                formatCrashEntry(
                    throwable = throwable,
                    timestamp = timestamp,
                    versionName = versionName,
                    threadName = threadName,
                    deviceInfo = deviceInfo,
                ),
            )
        }
    }

    private fun entryStartIndices(content: String): List<Int> {
        val starts = mutableListOf<Int>()
        var idx = content.indexOf(ENTRY_MARKER)
        while (idx >= 0) {
            if (idx == 0 || content[idx - 1] == '\n') starts.add(idx)
            idx = content.indexOf(ENTRY_MARKER, idx + 1)
        }
        return starts
    }

    private fun utf8Bytes(codePoint: Int): Int = when {
        codePoint < 0x80 -> 1
        codePoint < 0x800 -> 2
        codePoint < 0x10000 -> 3
        else -> 4
    }

    /** Longest prefix of [text] within [maxBytes] UTF-8 bytes, cut back to the last full line. */
    private fun headWithinByteLimit(text: String, maxBytes: Int): String {
        var bytes = 0
        var end = 0
        while (end < text.length) {
            val cp = text.codePointAt(end)
            val n = utf8Bytes(cp)
            if (bytes + n > maxBytes) break
            bytes += n
            end += Character.charCount(cp)
        }
        var head = text.substring(0, end)
        val lastNewline = head.lastIndexOf('\n')
        if (lastNewline > 0) head = head.substring(0, lastNewline + 1)
        return head
    }

    /** Newest suffix of [text] within [maxBytes] UTF-8 bytes, advanced past the first partial line. */
    private fun tailWithinByteLimit(text: String, maxBytes: Int): String {
        var bytes = 0
        var start = text.length
        while (start > 0) {
            val cp = text.codePointBefore(start)
            val n = utf8Bytes(cp)
            if (bytes + n > maxBytes) break
            bytes += n
            start -= Character.charCount(cp)
        }
        var tail = text.substring(start)
        val firstNewline = tail.indexOf('\n')
        if (firstNewline >= 0 && firstNewline < tail.length - 1) tail = tail.substring(firstNewline + 1)
        return tail
    }
}
