package com.iduanju.jiebudiao.ui.components

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashLogTest {

    private fun tempDir(): File = Files.createTempDirectory("crashlog-test").toFile()

    private fun thrown(message: String): RuntimeException =
        runCatching { throw IllegalStateException(message) }.exceptionOrNull() as RuntimeException

    private fun entry(tag: String, fillerLines: Int = 0): String = buildString {
        appendLine(StartupCrashLog.ENTRY_MARKER)
        appendLine("time=2026-12-12 08:00:00")
        appendLine("versionName=1.2.3")
        appendLine("exception=java.lang.IllegalStateException")
        appendLine("message=$tag")
        repeat(fillerLines) { appendLine("stack-filler-$tag-$it") }
        appendLine("end-$tag")
    }

    private fun utf8Size(text: String): Int = text.toByteArray(Charsets.UTF_8).size

    // ---- formatCrashEntry ----

    @Test
    fun formatContainsClassMessageStackTimeAndVersion() {
        val text = StartupCrashLog.formatCrashEntry(
            throwable = thrown("boom-42"),
            timestamp = "2026-12-12 08:20:08",
            versionName = "3.4.5",
            threadName = "main",
            deviceInfo = "device=TestPhone",
        )
        assertTrue(text.startsWith(StartupCrashLog.ENTRY_MARKER))
        assertTrue(text.contains("time=2026-12-12 08:20:08"))
        assertTrue(text.contains("versionName=3.4.5"))
        assertTrue(text.contains("exception=java.lang.IllegalStateException"))
        assertTrue(text.contains("message=boom-42"))
        assertTrue(text.contains("thread=main"))
        assertTrue(text.contains("device=TestPhone"))
        // Full stack trace: exception header plus frames from this test class.
        assertTrue(text.contains("java.lang.IllegalStateException: boom-42"))
        assertTrue(text.contains("CrashLogTest"))
        assertTrue(text.endsWith("\n"))
    }

    @Test
    fun formatHandlesNullMessageAndEmptyOptionals() {
        val text = StartupCrashLog.formatCrashEntry(
            throwable = RuntimeException(),
            timestamp = "2026-12-12 08:20:08",
            versionName = "3.4.5",
        )
        assertTrue(text.contains("exception=java.lang.RuntimeException"))
        assertTrue(text.contains("message=\n"))
        assertFalse(text.contains("thread="))
    }

    // ---- append order ----

    @Test
    fun appendContentKeepsOrderAndBothEntries() {
        val first = entry("first")
        val second = entry("second")
        val combined = StartupCrashLog.appendToCrashLogContent(first, second)
        assertEquals(first + second, combined)
        assertTrue(combined.indexOf("message=first") < combined.indexOf("message=second"))
    }

    @Test
    fun appendToFileAccumulatesInOrder() {
        val dir = tempDir()
        StartupCrashLog.appendCrashEntry(dir, entry("alpha"))
        StartupCrashLog.appendCrashEntry(dir, entry("beta"))
        val text = StartupCrashLog.readCrashLog(dir)
        assertTrue(text.contains("message=alpha"))
        assertTrue(text.contains("message=beta"))
        assertTrue(text.indexOf("message=alpha") < text.indexOf("message=beta"))
    }

    // ---- truncateCrashLog ----

    @Test
    fun truncateUnderLimitReturnsContentUnchanged() {
        val content = entry("small", fillerLines = 3)
        assertEquals(content, StartupCrashLog.truncateCrashLog(content, maxBytes = 10_000))
    }

    @Test
    fun truncateExactlyAtLimitReturnsContentUnchanged() {
        val content = entry("exact", fillerLines = 5)
        assertEquals(content, StartupCrashLog.truncateCrashLog(content, maxBytes = utf8Size(content)))
    }

    @Test
    fun truncateOverLimitDropsOldestAndKeepsNewestEntryWhole() {
        val old = entry("oldest", fillerLines = 40)
        val mid = entry("middle", fillerLines = 40)
        val newest = entry("newest", fillerLines = 5)
        val content = old + mid + newest
        val maxBytes = utf8Size(newest) + utf8Size(mid) / 2
        val result = StartupCrashLog.truncateCrashLog(content, maxBytes = maxBytes)
        assertTrue(utf8Size(result) <= maxBytes)
        assertTrue(result.startsWith(StartupCrashLog.ENTRY_MARKER))
        assertTrue(result.contains(newest))
        assertTrue(result.endsWith("end-newest\n"))
        assertFalse(result.contains("message=oldest"))
    }

    @Test
    fun truncateUsesDefaultCapOf256Kb() {
        assertEquals(256 * 1024, StartupCrashLog.MAX_CRASH_LOG_BYTES)
        val big = entry("big-old", fillerLines = 20_000) + entry("big-new", fillerLines = 5)
        assertTrue(utf8Size(big) > StartupCrashLog.MAX_CRASH_LOG_BYTES)
        val result = StartupCrashLog.truncateCrashLog(big)
        assertTrue(utf8Size(result) <= StartupCrashLog.MAX_CRASH_LOG_BYTES)
        assertTrue(result.contains("message=big-new"))
        assertTrue(result.endsWith("end-big-new\n"))
    }

    @Test
    fun truncateCountsUtf8BytesNotChars() {
        // Each Chinese char is 3 UTF-8 bytes: char count fits the budget, byte count does not.
        val chinese = "崩溃日志截断测试中文内容填充"
        val oldEntry = entry("旧条目", fillerLines = 0) + chinese.repeat(30) + "\n"
        val newEntry = entry("新条目", fillerLines = 0)
        val content = oldEntry + newEntry
        val maxBytes = utf8Size(newEntry) + 10
        assertTrue(utf8Size(content) > maxBytes)
        // A naive char-count truncation to maxBytes chars would keep multibyte chars and blow the byte budget.
        assertTrue(utf8Size(content.take(maxBytes)) > maxBytes)
        val result = StartupCrashLog.truncateCrashLog(content, maxBytes = maxBytes)
        assertTrue(utf8Size(result) <= maxBytes)
        assertTrue(result.contains("message=新条目"))
        assertFalse(result.contains("message=旧条目"))
        assertFalse(result.contains('�'))
    }

    @Test
    fun truncateSingleOversizedEntryKeepsHeaderWithinBudget() {
        val huge = entry("huge", fillerLines = 2_000)
        val result = StartupCrashLog.truncateCrashLog(huge, maxBytes = 512)
        assertTrue(utf8Size(result) <= 512)
        assertTrue(result.startsWith(StartupCrashLog.ENTRY_MARKER))
        assertTrue(result.contains("exception=java.lang.IllegalStateException"))
        assertTrue(result.contains("message=huge"))
    }

    @Test
    fun truncateMarkerlessContentKeepsNewestTail() {
        val content = (1..200).joinToString("\n") { "line-$it" } + "\n"
        val result = StartupCrashLog.truncateCrashLog(content, maxBytes = 200)
        assertTrue(utf8Size(result) <= 200)
        assertTrue(result.endsWith("line-200\n"))
        assertFalse(result.contains("line-1\n"))
        assertTrue(result.startsWith("line-"))
    }

    @Test
    fun truncateEmptyAndNonPositiveBudget() {
        assertEquals("", StartupCrashLog.truncateCrashLog("", maxBytes = 100))
        assertEquals("", StartupCrashLog.truncateCrashLog(entry("x"), maxBytes = 0))
    }

    @Test
    fun appendFileTruncatesWhenCapExceeded() {
        val dir = tempDir()
        val maxBytes = 600
        StartupCrashLog.appendCrashEntry(dir, entry("one", fillerLines = 20), maxBytes = maxBytes)
        StartupCrashLog.appendCrashEntry(dir, entry("two", fillerLines = 20), maxBytes = maxBytes)
        StartupCrashLog.appendCrashEntry(dir, entry("three", fillerLines = 2), maxBytes = maxBytes)
        val file = StartupCrashLog.crashLogFile(dir)
        assertTrue(file.length() <= maxBytes)
        val text = StartupCrashLog.readCrashLog(dir)
        assertTrue(text.contains("message=three"))
        assertTrue(text.endsWith("end-three\n"))
        assertFalse(text.contains("message=one"))
    }

    // ---- read / clear / missing file ----

    @Test
    fun readMissingFileReturnsEmpty() {
        val dir = tempDir()
        assertEquals("", StartupCrashLog.readCrashLog(dir))
        assertFalse(StartupCrashLog.crashLogFile(dir).exists())
    }

    @Test
    fun clearRemovesLogAndReadReturnsEmpty() {
        val dir = tempDir()
        StartupCrashLog.appendCrashEntry(dir, entry("to-clear"))
        assertTrue(StartupCrashLog.readCrashLog(dir).isNotEmpty())
        assertTrue(StartupCrashLog.clearCrashLog(dir))
        assertEquals("", StartupCrashLog.readCrashLog(dir))
        // Clearing again (now missing) is a no-op success, and appending afterwards works.
        assertTrue(StartupCrashLog.clearCrashLog(dir))
        StartupCrashLog.appendCrashEntry(dir, entry("after-clear"))
        assertTrue(StartupCrashLog.readCrashLog(dir).contains("message=after-clear"))
    }

    // ---- recordCrash integration (handler logic layer, no handler installation) ----

    @Test
    fun recordCrashWritesLegacyFileAndAppendsLog() {
        val dir = tempDir()
        StartupCrashLog.recordCrash(
            dir = dir,
            threadName = "main",
            throwable = thrown("first-crash"),
            timestamp = "2026-12-12 08:00:00",
            versionName = "3.4.5",
            versionCode = 345,
            deviceInfo = "device=TestPhone",
        )
        StartupCrashLog.recordCrash(
            dir = dir,
            threadName = "worker",
            throwable = thrown("second-crash"),
            timestamp = "2026-12-12 09:00:00",
            versionName = "3.4.5",
            versionCode = 345,
            deviceInfo = "device=TestPhone",
        )
        // Legacy file keeps only the newest crash, in the original shape.
        val legacy = File(dir, StartupCrashLog.LAST_CRASH_FILE_NAME).readText()
        assertTrue(legacy.contains("time=2026-12-12 09:00:00"))
        assertTrue(legacy.contains("thread=worker"))
        assertTrue(legacy.contains("app=3.4.5 (345)"))
        assertTrue(legacy.contains("second-crash"))
        assertFalse(legacy.contains("first-crash"))
        // crash.log keeps both, oldest first.
        val log = StartupCrashLog.readCrashLog(dir)
        assertTrue(log.contains("message=first-crash"))
        assertTrue(log.contains("message=second-crash"))
        assertTrue(log.indexOf("message=first-crash") < log.indexOf("message=second-crash"))
        assertEquals(2, log.split(StartupCrashLog.ENTRY_MARKER).size - 1)
    }

    @Test
    fun recordCrashSwallowsWriteFailures() {
        // dir points at a regular file, so every write underneath it fails.
        val notADir = File(tempDir(), "plain-file").apply { writeText("x") }
        StartupCrashLog.recordCrash(
            dir = notADir,
            threadName = "main",
            throwable = thrown("unwritable"),
            timestamp = "2026-12-12 08:00:00",
            versionName = "3.4.5",
        )
        // Reaching here without an exception is the assertion: the original crash is never masked.
        assertEquals("", StartupCrashLog.readCrashLog(notADir))
    }
}
