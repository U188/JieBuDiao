package com.iduanju.jiebudiao.data

import com.iduanju.jiebudiao.core.tvbox.RepoRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class PythonBackupExportTest {
    private val sourceId = "a".repeat(12)
    private val url = "clan://localhost/python-$sourceId.json"
    private val repoId = RepoRecord.id(url)

    @Test
    fun requiredPathsPairUrlConfigWithRepoSnapshotAndDeduplicateScripts() {
        val script = "tvbpy-${"b".repeat(64)}.py"
        assertEquals(
            setOf("local/python-$sourceId.json", "repos/$repoId.json", "local/$script"),
            pythonBackupRequiredPaths(repoId, url, setOf(script, script, "not-a-script.py")),
        )
    }

    @Test
    fun mismatchedRepoIdAndPythonUrlFails() {
        val otherUrl = "clan://localhost/python-${"c".repeat(12)}.json"
        try {
            pythonBackupRequiredPaths(repoId, otherUrl)
            throw AssertionError("mismatched Python URL must fail")
        } catch (e: AppBackup.BackupException) {
            assertTrue(e.message.orEmpty().contains("仓库记录 ID"))
        }
    }

    @Test
    fun malformedPythonConfigUrlsAreRejected() {
        val invalidUrls = listOf(
            "clan://localhost/python-$sourceId.json/extra",
            "clan://localhost/python-$sourceId.json?download=1",
            "clan://localhost.evil/python-$sourceId.json",
            "clan://localhost/python-${sourceId.uppercase()}.json",
        )
        invalidUrls.forEach { badUrl ->
            try {
                pythonBackupRequiredPaths(RepoRecord.id(badUrl), badUrl)
                throw AssertionError("invalid URL must fail: $badUrl")
            } catch (e: AppBackup.BackupException) {
                assertTrue(e.message.orEmpty().contains("配置 URL 无效"))
            }
        }
    }

    @Test
    fun requiredBudgetRejectsOversizedSingleFileAndAggregate() {
        try {
            validatePythonBackupBudget(0, listOf((4 shl 20) + 1))
            throw AssertionError("oversized file must fail")
        } catch (e: AppBackup.BackupException) {
            assertTrue(e.message.orEmpty().contains("单文件"))
        }
        try {
            validatePythonBackupBudget(23 shl 20, listOf(1 shl 20, 1))
            throw AssertionError("oversized aggregate must fail")
        } catch (e: AppBackup.BackupException) {
            assertTrue(e.message.orEmpty().contains("总大小"))
        }
    }

    @Test
    fun initialBudgetRejectsIntMaxValueBeforeInspectingFiles() {
        try {
            validatePythonBackupBudget(Int.MAX_VALUE, emptyList())
            throw AssertionError("oversized initial budget must fail")
        } catch (e: AppBackup.BackupException) {
            assertTrue(e.message.orEmpty().contains("总大小"))
        }
    }

    @Test
    fun aggregateBudgetRejectsSizesWhoseIntSumWouldWrapToZero() {
        validatePythonBackupBudget(0, List(6) { 4 shl 20 })
        try {
            validatePythonBackupBudget(0, List(1024) { 4 shl 20 })
            throw AssertionError("wrapped aggregate must fail")
        } catch (e: AppBackup.BackupException) {
            assertTrue(e.message.orEmpty().contains("总大小"))
        }
    }

    @Test
    fun ordinaryAttachmentBudgetRejectsHugeLengthsAndGrowthAfterStat() {
        assertFalse(fitsTvboxAttachmentBudget(0, Int.MAX_VALUE.toLong() + 1))
        assertFalse(fitsTvboxAttachmentBudget(Int.MAX_VALUE, 1))
        assertTrue(fitsTvboxAttachmentBudget(23 shl 20, 1L shl 20))
        assertFalse(fitsTvboxAttachmentBudget(23 shl 20, (1L shl 20) + 1))
        assertFalse(fitsTvboxAttachmentBudget(0, (8L shl 20) + 1))
    }

    @Test
    fun collectorReturnsAllRequiredFilesAndRejectsMissingPath() {
        val root = Files.createTempDirectory("python-backup").toFile()
        try {
            val local = java.io.File(root, "local").apply { mkdirs() }
            val repos = java.io.File(root, "repos").apply { mkdirs() }
            java.io.File(local, "python-$sourceId.json").writeText("config")
            java.io.File(repos, "$repoId.json").writeText("repo")
            val paths = setOf("local/python-$sourceId.json", "repos/$repoId.json")
            assertEquals(paths, collectPythonBackupFiles(root, paths, 0).keys)
            java.io.File(repos, "$repoId.json").delete()
            try {
                collectPythonBackupFiles(root, paths, 0)
                throw AssertionError("missing required path must fail")
            } catch (e: AppBackup.BackupException) {
                assertTrue(e.message.orEmpty().contains("缺少或无法读取"))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun collectorRejectsAggregateBudgetBeforeReadingPayloads() {
        val root = Files.createTempDirectory("python-budget").toFile()
        try {
            val local = java.io.File(root, "local").apply { mkdirs() }
            val payload = ByteArray(4 shl 20)
            java.io.File(local, "a.py").writeBytes(payload)
            java.io.File(local, "b.py").writeBytes(payload)
            try {
                collectPythonBackupFiles(root, setOf("local/a.py", "local/b.py"), 17 shl 20)
                throw AssertionError("aggregate overflow must fail")
            } catch (e: AppBackup.BackupException) {
                assertTrue(e.message.orEmpty().contains("总大小"))
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
