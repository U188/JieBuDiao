package com.iduanju.jiebudiao.data

import com.iduanju.jiebudiao.core.sync.IdjsFileSet
import com.iduanju.jiebudiao.core.util.Base64Codec
import com.iduanju.jiebudiao.core.sync.SyncV2Archive
import com.iduanju.jiebudiao.core.sync.SyncV2BlobCache
import com.iduanju.jiebudiao.core.sync.SyncV2Deflate
import com.iduanju.jiebudiao.core.sync.SyncV2FormatException
import com.iduanju.jiebudiao.core.sync.SyncV2Hash
import com.iduanju.jiebudiao.core.sync.SyncV2Manifest
import com.iduanju.jiebudiao.core.sync.SyncV2Plan
import com.iduanju.jiebudiao.core.sync.SyncV2Planner
import com.iduanju.jiebudiao.core.sync.SyncV2Segment
import com.iduanju.jiebudiao.core.util.replaceAtomically
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 同步 v2（规格 `shared/sync/sync-v2.md`）：清单 + 内容寻址 blob 的增量传输，合并规则仍走 [SyncV2Gateway]
 * 背后的三方合并。云端没有 manifest 时先按只读兼容读 v1，再把本轮结果写成 `sync2/`，v1 文件不修改。
 */
internal class SyncV2Flow(
    private val transport: SyncV2Transport,
    private val gateway: SyncV2Gateway,
    private val cache: SyncV2BlobCache,
    private val pendingDeletes: File,
) {
    private class RemoteMeta(
        val manifest: SyncV2Manifest?,
        val snapshot: RemoteSnapshot?,
        val previous: SyncV2Manifest?,
        val previousFile: RemoteSnapshot?,
    )

    private class LoadedRemote(
        val root: JSONObject,
        val meta: RemoteMeta,
    )

    private class UploadCarryover(
        val carryover: AppBackup.RemoteCarryover,
        val createdAt: Any?,
        val appVersion: String?,
    )

    private class MergedRemoteStage(
        val meta: RemoteMeta,
        val preserved: UploadCarryover,
        val tombstones: Map<String, Map<String, Long>>,
        val summary: AppBackup.RestoreSummary,
    )

    private class StagedCommit(
        val doc: com.iduanju.jiebudiao.core.sync.SyncDocument,
        val kept: Map<String, Map<String, Long>>,
        val segments: Map<String, ByteArray>,
    )

    suspend fun syncNow(): SyncOutcome {
        repeat(MAX_ROUNDS) { syncRound()?.let { return it } }
        throw WebDAVSync.SyncException(CONFLICT_MESSAGE)
    }

    /** 仅拉取：不执行任何 PUT，云端优先合并后以云端内容写基线。 */
    suspend fun pullOnly(): AppBackup.RestoreSummary {
        val remote = loadRemote() ?: throw WebDAVSync.SyncException(NO_REMOTE_MESSAGE)
        val local = gateway.localDoc()
        val remoteDoc = gateway.docOf(remote.root)
        val merged = gateway.merge(local, null, remoteDoc)
        val summary = gateway.applyMerged(remote.root, local, merged)
        afterApply { saveCommittedBase(remoteDoc, remoteDoc.tombstones) }
        trimCache(remote.meta)
        return summary
    }

    /** 仅上传：M = merge(L, B, L) 只为生成本机删除对应的删除记录；返回上传字节数。 */
    suspend fun pushOnly(): Int {
        repeat(MAX_ROUNDS) { pushRound()?.let { return it } }
        throw WebDAVSync.SyncException(CONFLICT_MESSAGE)
    }

    private suspend fun syncRound(): SyncOutcome? {
        // Complete merge + restore in a dedicated frame so `remote.root` (multi-MB Base64 blobs) is GC-eligible
        // before local export and segment splitting begin.
        val stage = mergeAndApplyRemote() ?: return createFirstGeneration()
        afterApply {
            val staged = exportAndSplit(stage.preserved, stage.tombstones)
            commitStaged(stage.meta, staged) ?: return null
        }
        return SyncOutcome(hasMergedRemote = true, books = stage.summary.books, pulled = stage.summary.pulled)
    }

    private inline fun <Result> afterApply(block: () -> Result): Result = try {
        block()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        throw WebDAVSync.SyncException("已应用云端内容，同步未完成：${failure.message.orEmpty()}")
    }

    private suspend fun mergeAndApplyRemote(): MergedRemoteStage? {
        val remote = loadRemote() ?: return null
        val local = gateway.localDoc()
        val remoteDoc = gateway.docOf(remote.root)
        val merged = gateway.merge(local, gateway.baseDoc(requireV2 = remote.meta.manifest != null), remoteDoc)
        val summary = gateway.applyMerged(remote.root, local, merged)
        // 恢复后先保存云端基线，避免重试时把已拉取的改动误判为本机改动。
        return afterApply {
            saveCommittedBase(remoteDoc, merged.tombstones)
            val preserved = extractUploadCarryover(remote.root)
            MergedRemoteStage(remote.meta, preserved, merged.tombstones, summary)
        }
    }

    private suspend fun saveCommittedBase(doc: com.iduanju.jiebudiao.core.sync.SyncDocument, tombstones: Map<String, Map<String, Long>>) {
        withContext(NonCancellable) { gateway.saveBase(doc, tombstones) }
        currentCoroutineContext().ensureActive()
    }

    private suspend fun pushRound(): Int? {
        val remoteInfo = loadRemoteMetaForPush()
        val staged = exportAndSplitForPush(remoteInfo?.first, remoteInfo?.second)
        return commitStaged(remoteInfo?.first, staged)
    }

    private suspend fun loadRemoteMetaForPush(): Pair<RemoteMeta, UploadCarryover>? {
        val remote = loadRemote() ?: return null
        return remote.meta to extractUploadCarryover(remote.root)
    }

    /** 云端既没有 manifest 也没有 v1：把本机完整写成第一代 `sync2/`。 */
    private suspend fun createFirstGeneration(): SyncOutcome? {
        val staged = exportAndSplitForPush(meta = null, preserved = null)
        commitStaged(meta = null, staged = staged) ?: return null
        return SyncOutcome(hasMergedRemote = false, books = 0, pulled = emptyList())
    }

    private suspend fun exportAndSplit(
        preserved: UploadCarryover,
        tombstones: Map<String, Map<String, Long>>,
    ): StagedCommit {
        val root = exportForUpload(preserved)
        val (doc, kept) = gateway.stampTombstones(root, tombstones)
        val segments = splitOrFail(root)
        return StagedCommit(doc, kept, segments)
    }

    private suspend fun exportAndSplitForPush(
        meta: RemoteMeta?,
        preserved: UploadCarryover?,
    ): StagedCommit {
        val root = if (preserved == null) exportArchive(null) else exportForUpload(preserved)
        val local = gateway.docOf(root)
        val merged = gateway.merge(local, gateway.baseDoc(requireV2 = meta?.manifest != null), local)
        val (doc, kept) = gateway.stampTombstones(root, merged.tombstones)
        val segments = splitOrFail(root)
        return StagedCommit(doc, kept, segments)
    }

    /** 规划、上传缺失 blob、写前一代与当前 manifest；412 返回 null 由调用方整轮重来。 */
    private suspend fun commitStaged(meta: RemoteMeta?, staged: StagedCommit): Int? {
        val localManifest = SyncV2Archive.describe(staged.segments)
        checkBudget(localManifest)
        val plan = io {
            cache.rememberExport(localManifest.blobHashes())
            SyncV2Planner.plan(meta?.manifest, meta?.previous, localManifest, cache.hashes())
        }
        if (!plan.putManifest) {
            gateway.saveBase(staged.doc, staged.kept)
            trimCache(meta)
            if (meta?.previous != null && pendingDeletes.isFile) io {
                tryCleanup {
                    transport.acquireWriteLock()?.use { cleanRemote(localManifest, meta.previous, true) }
                }
            }
            return NO_UPLOAD
        }
        return io {
            val lock = if (meta?.manifest != null) transport.acquireWriteLock() else null
            val uploaded = lock.use {
                val size = publish(meta, staged, localManifest, plan, lock != null) ?: return@io null
                saveCommittedBase(staged.doc, staged.kept)
                if (meta?.manifest != null) tryCleanup {
                    cleanRemote(localManifest, meta.manifest, lock != null)
                }
                size
            }
            cache.prune(localManifest.blobHashes() + meta?.manifest?.blobHashes().orEmpty() + meta?.previous?.blobHashes().orEmpty())
            uploaded
        }
    }

    private fun precondition(snapshot: RemoteSnapshot?, locked: Boolean): UploadPrecondition = when {
        snapshot == null -> UploadPrecondition.IfAbsent
        snapshot.etag != null -> UploadPrecondition.IfMatch(snapshot.etag)
        locked -> UploadPrecondition.Locked
        else -> throw WebDAVSync.SyncException("服务器未提供强 ETag 或 WebDAV 写锁，已停止上传以免覆盖其他设备的更改。仍可使用「仅拉取」")
    }

    private suspend fun publish(
        meta: RemoteMeta?, staged: StagedCommit, localManifest: SyncV2Manifest, plan: SyncV2Plan, locked: Boolean,
    ): Int? {
        val condition = precondition(meta?.snapshot, locked)
        val prior = precondition(meta?.previousFile, locked)
        if (locked && !currentMatches(meta?.manifest)) return null
        if (prior == UploadPrecondition.Locked &&
            !transport.getPreviousManifest()?.bytes.contentEquals(meta?.previousFile?.bytes)) return null
        var uploaded = 0
        val candidates = linkedSetOf<String>()
        try {
            for (name in plan.uploads) {
                currentCoroutineContext().ensureActive()
                val raw = requireNotNull(staged.segments[name])
                val hash = localManifest.segment(name).sha256
                if (!transport.putBlob(hash, SyncV2Deflate.deflate(raw))) return null
                if (locked) candidates.add(hash)
                cache.store(raw)
                uploaded += raw.size
            }
            candidates.addAll(plan.obsoleteBlobs)
        } finally {
            if (candidates.isNotEmpty()) tryCleanup {
                savePending(readPending().apply { addAll(candidates) })
            }
        }
        if (meta?.snapshot != null) {
            if (!locked && !currentMatches(meta.manifest)) return null
            currentCoroutineContext().ensureActive()
            if (!transport.putFile(SyncV2Manifest.PREVIOUS_PATH, meta.snapshot.bytes, prior)) return null
        }
        currentCoroutineContext().ensureActive()
        if (!transport.putFile(SyncV2Manifest.MANIFEST_PATH, localManifest.encode(), condition)) return null
        return uploaded
    }

    private suspend fun currentMatches(expected: SyncV2Manifest?): Boolean =
        transport.getManifest()?.let { decodeManifest(it.bytes) } == expected

    private fun readPending(): MutableSet<String> {
        val pending = linkedSetOf<String>()
        if (pendingDeletes.isFile) pendingDeletes.useLines { lines -> lines.filter(SyncV2Hash::isDigest).toCollection(pending) }
        return pending
    }

    private fun savePending(pending: Set<String>) {
        if (pending.isEmpty()) pendingDeletes.delete()
        else pendingDeletes.replaceAtomically { it.writeText(pending.joinToString("\n")) }
    }

    private suspend fun cleanRemote(current: SyncV2Manifest, previous: SyncV2Manifest, locked: Boolean) {
        if (!pendingDeletes.isFile) return
        val pending = readPending()
        pending.removeAll(current.blobHashes() + previous.blobHashes())
        try {
            if (!locked) return
            for (sha in pending.take(SyncV2Manifest.SEGMENT_NAMES.size)) {
                currentCoroutineContext().ensureActive()
                val prior = transport.getPreviousManifest() ?: break
                if (decodeManifest(prior.bytes) != previous) break
                val latest = transport.getManifest() ?: break
                if (decodeManifest(latest.bytes) != current) break
                currentCoroutineContext().ensureActive()
                transport.deleteBlob(sha, latest.etag)
                pending.remove(sha)
            }
        } finally {
            savePending(pending)
        }
    }

    private suspend fun tryCleanup(action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val reason = if (failure is WebDAVSync.SyncException) com.iduanju.jiebudiao.diagnosticText(failure.message.orEmpty()) else failure.javaClass.simpleName
            android.util.Log.w("WebDAVSync", "云端同步段清理未完成：$reason")
        }
    }

    private suspend fun trimCache(meta: RemoteMeta?) {
        if (meta?.manifest == null || (meta.previousFile != null && meta.previous == null)) return
        io { cache.trimIfNeeded(meta.manifest.blobHashes() + meta.previous?.blobHashes().orEmpty()) }
    }

    private fun checkBudget(manifest: SyncV2Manifest) {
        if (manifest.segments.values.sumOf { it.bytes } > IdjsFileSet.MAX_SEGMENT_BYTES) {
            throw WebDAVSync.SyncException("同步段总大小超过 96 MiB，无法处理")
        }
    }

    private fun splitOrFail(root: JSONObject): Map<String, ByteArray> =
        runCatching { SyncV2Archive.split(root) }
            .getOrElse { throw WebDAVSync.SyncException("本机同步段无法生成：${it.message.orEmpty()}") }

    private fun extractUploadCarryover(remoteRoot: JSONObject): UploadCarryover = UploadCarryover(
        carryover = carryoverOf(remoteRoot),
        createdAt = remoteRoot.opt("createdAt"),
        appVersion = remoteRoot.optString("appVersion").takeIf { it.isNotEmpty() },
    )

    /** 上传归档保留云端的 `createdAt` 与 `appVersion`，否则仅元数据变化就会让 `prefs` 段变成伪变化。 */
    private suspend fun exportForUpload(preserved: UploadCarryover): JSONObject {
        val root = exportArchive(preserved.carryover)
        preserved.createdAt?.let { root.put("createdAt", it) }
        preserved.appVersion?.let { root.put("appVersion", it) }
        return root
    }

    /** 本机导出 + 去掉原生段里与 portable 重复的键；首次上传与仅上传也走同一条路径，避免第二轮才「变干净」。 */
    private suspend fun exportArchive(carryover: AppBackup.RemoteCarryover?): JSONObject =
        gateway.export(carryover).also { prunePortableDuplicates(it) }

    /**
     * 原生设置里与 portable 段重复的键（如 `stv.hls.adstrip`、`homePrefs` 系列）在恢复时由 portable 写入本机，
     * 留在 `prefs` 段只会让「只改了 portable 的值」变成整段重传；插件索引例外（超便携上限的插件只存在这里）。
     */
    private fun prunePortableDuplicates(root: JSONObject) {
        val encoded = root.optString(PREFS_FIELD, "")
        if (encoded.isEmpty()) return
        val prefs = runCatching { JSONObject(String(Base64Codec.decodeMime(encoded), Charsets.UTF_8)) }.getOrNull() ?: return
        var changed = false
        for (prefName in AppBackup.BACKUP_PREFS) {
            val entries = prefs.optJSONObject(prefName) ?: continue
            val stale = entries.keys().asSequence().filter { SyncPrefKeys.isPortableOwned(prefName, it) }.toList()
            if (stale.isEmpty()) continue
            stale.forEach { entries.remove(it) }
            if (entries.length() == 0) prefs.remove(prefName) else prefs.put(prefName, entries)
            changed = true
        }
        if (changed) root.put(PREFS_FIELD, Base64Codec.encode(prefs.toString().toByteArray(Charsets.UTF_8)))
    }

    /** 读 manifest（含前一代）；manifest 404 时只读兼容读 v1，两者都没有返回 null。 */
    private suspend fun loadRemote(): LoadedRemote? {
        val snapshot = io { transport.getManifest() }
        if (snapshot != null) {
            val manifest = decodeManifest(snapshot.bytes)
            checkBudget(manifest)
            val previousFile = io { transport.getPreviousManifest() }
            val previous = previousFile?.let { runCatching { SyncV2Manifest.decode(it.bytes) }.getOrNull() }
            val root = io {
                cache.preserveLegacyExports()
                val segments = download(manifest)
                currentCoroutineContext().ensureActive()
                runCatching { SyncV2Archive.join(segments) }
                    .getOrElse { throw WebDAVSync.SyncException("云端同步段无法还原：${it.message.orEmpty()}") }
                    .also { if (it.optString("magic") != AppBackup.MAGIC_STRING) throw WebDAVSync.SyncException("云端同步文件标识无效") }
            }
            return LoadedRemote(root, RemoteMeta(manifest, snapshot, previous, previousFile))
        }
        val v1 = io { transport.getV1() } ?: return null
        return LoadedRemote(parseV1(v1.bytes), RemoteMeta(null, null, null, null))
    }

    private fun decodeManifest(bytes: ByteArray): SyncV2Manifest =
        runCatching { SyncV2Manifest.decode(bytes) }
            .getOrElse { throw WebDAVSync.SyncException("云端同步清单无法识别：${it.message.orEmpty()}") }

    private fun parseV1(bytes: ByteArray): JSONObject {
        if (!gateway.isBackupArchive(bytes)) throw WebDAVSync.SyncException("云端文件不是有效的 i短剧 同步文件")
        return runCatching { gateway.parseArchive(bytes) }
            .getOrElse { throw WebDAVSync.SyncException(it.message ?: "云端同步文件已损坏") }
    }

    /** 网络与文件读写一律离开主线程：UI 路径直接调用 [syncNow] 时 Android 会抛 NetworkOnMainThreadException。 */
    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    /** 只下载缓存里没有（或缓存校验不过）的段；任一段失败都不返回半份归档。 */
    private suspend fun download(manifest: SyncV2Manifest): Map<String, ByteArray> {
        val segments = LinkedHashMap<String, ByteArray>()
        for (name in SyncV2Manifest.SEGMENT_NAMES) {
            currentCoroutineContext().ensureActive()
            val descriptor = manifest.segment(name)
            segments[name] = cache.read(descriptor.sha256, descriptor.bytes) ?: fetchSegment(name, descriptor)
        }
        return segments
    }

    private suspend fun fetchSegment(name: String, descriptor: SyncV2Segment): ByteArray {
        val context = currentCoroutineContext()
        context.ensureActive()
        val blob = transport.getBlob(descriptor)
        context.ensureActive()
        if (blob == null) throw WebDAVSync.SyncException("云端缺少同步段：$name")
        val raw = try {
            SyncV2Deflate.inflate(blob, descriptor.bytes) { context.ensureActive() }
        } catch (error: SyncV2FormatException) {
            throw WebDAVSync.SyncException("同步段 $name 解压失败：${error.message.orEmpty()}")
        }
        context.ensureActive()
        if (SyncV2Hash.mismatch(descriptor, raw)) throw WebDAVSync.SyncException("同步段 $name 校验失败，请先重新同步")
        context.ensureActive()
        cache.store(raw)
        return raw
    }

    /** 把 v2 归档里的对端原生段原样带给本机导出（与 v1 `extractCarryover` 等价）。 */
    private fun carryoverOf(root: JSONObject): AppBackup.RemoteCarryover {
        val plist = root.optString("defaultsPlistBase64", "").takeIf { it.isNotEmpty() }
        val pluginsIndex = root.optString("pluginsIndexBase64", "").takeIf { it.isNotEmpty() }
        val novels = LinkedHashMap<String, String>()
        root.optJSONObject(SyncV2Archive.KEY_NOVEL_FILES)?.let { files ->
            files.keys().forEach { path ->
                val keep = IdjsFileSet.isSafeRelativePath(path) && path != SyncV2Archive.EXCLUDED_NOVEL_PATH && !path.startsWith("android-books/")
                val data = files.optString(path, "")
                if (keep && data.isNotEmpty()) novels[path] = data
            }
        }
        val extraPlugins = LinkedHashMap<String, Map<String, String>>()
        root.optJSONObject(SyncV2Archive.KEY_PLUGIN_FILES)?.let { dirs ->
            dirs.keys().forEach { dir ->
                val filesObj = dirs.optJSONObject(dir) ?: return@forEach
                val fileMap = LinkedHashMap<String, String>()
                filesObj.keys().forEach { name ->
                    val data = filesObj.optString(name, "")
                    if (data.isNotEmpty()) fileMap[name] = data
                }
                if (fileMap.isNotEmpty()) extraPlugins[dir] = fileMap
            }
        }
        return AppBackup.RemoteCarryover(
            defaultsPlistBase64 = plist,
            pluginsIndexBase64 = pluginsIndex,
            extraNovelFiles = novels,
            extraPluginFiles = extraPlugins,
        )
    }

    companion object {
        private const val PREFS_FIELD = "androidPrefsBase64"
        const val MAX_ROUNDS = 3
        const val NO_UPLOAD = 0
        const val CONFLICT_MESSAGE = "同步期间云端文件被其他设备修改，已重试 $MAX_ROUNDS 次仍未成功，请稍后再试"
        const val NO_REMOTE_MESSAGE = "云端尚无同步文件，请先点击「立即双向同步」或「仅上传」"
    }
}
