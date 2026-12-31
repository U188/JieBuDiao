package com.iduanju.jiebudiao.data

import android.content.Context
import com.iduanju.jiebudiao.core.sync.SyncDocument
import com.iduanju.jiebudiao.core.sync.ThreeWayMerger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Android 侧的归档层：本机导出、基线、三方合并、写回 R'、恢复与上传前写删除记录。
 * 与 `shared/sync/README.md` 的规则一一对应，传输（v1 单文件或 v2 分片）都只通过 [SyncV2Gateway] 使用它。
 */
internal class SyncMergeSession(
    private val ctx: Context,
    private val baseStore: SyncBaseStore,
    private val target: String,
) : SyncV2Gateway {
    private val merger = ThreeWayMerger()

    override suspend fun localDoc(): SyncDocument =
        docOf(withContext(Dispatchers.IO) { AppBackup.createBackupJson(ctx, preserving = null, forDocOnly = true) })

    override suspend fun docOf(root: JSONObject): SyncDocument = withContext(Dispatchers.IO) { ConfigDocExtractor.extract(root) }

    override suspend fun baseDoc(requireV2: Boolean): SyncDocument? =
        withContext(Dispatchers.IO) { baseStore.load(target, requireV2) }

    override suspend fun merge(local: SyncDocument, base: SyncDocument?, remote: SyncDocument): SyncDocument =
        withContext(Dispatchers.IO) { merger.merge(local, base, remote, System.currentTimeMillis()) }

    override suspend fun applyMerged(remoteRoot: JSONObject, local: SyncDocument, merged: SyncDocument): AppBackup.RestoreSummary {
        withContext(Dispatchers.IO) { ConfigDocWriter.apply(remoteRoot, merged) }
        return try {
            AppBackup.restore(ctx, remoteRoot, local, merged)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            throw AppBackup.BackupException("本机可能仅应用了部分内容，请重试：${failure.message.orEmpty()}")
        }
    }

    override suspend fun stampTombstones(
        root: JSONObject,
        tombstones: Map<String, Map<String, Long>>,
    ): Pair<SyncDocument, Map<String, Map<String, Long>>> {
        val doc = docOf(root)
        val kept = tombstones.mapValues { (name, entries) -> entries.filterKeys { doc.item(name, it) == null } }.filterValues { it.isNotEmpty() }
        ConfigDocWriter.putTombstones(root, kept)
        return doc to kept
    }

    override suspend fun saveBase(doc: SyncDocument, tombstones: Map<String, Map<String, Long>>) {
        withContext(Dispatchers.IO) {
            baseStore.save(doc.copy(tombstones = tombstones), target)
        }
    }

    override suspend fun export(carryover: AppBackup.RemoteCarryover?): JSONObject =
        withContext(Dispatchers.IO) { AppBackup.createBackupJson(ctx, carryover, excludeSyncV2LargeFiles = true) }

    override fun isBackupArchive(bytes: ByteArray): Boolean = AppBackup.isBackupData(bytes)

    override fun parseArchive(bytes: ByteArray): JSONObject = AppBackup.parseArchive(bytes)
}
