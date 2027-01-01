package com.iduanju.jiebudiao.music

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.iduanju.jiebudiao.IdjApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.security.MessageDigest

internal const val MUSIC_CACHE_MIN_BYTES = 16_001L
internal val musicCacheFormats = listOf("flac", "wav", "m4a", "mp3", "aac")

internal fun MusicTrack.onlineEnabled(lxSourceId: String? = null): Boolean {
    val app = IdjApp.instance
    if (lxSourceId != null && app.lxMusicStore.sources.none { it.id == lxSourceId && it.enabled }) return false
    if (source.isNAS) return app.musicStore.nasConfigs.any { it.id == libraryDevice && it.kind == source && it.enabled }
    val provider = routedToInstalledPlugin().pluginId ?: return source != MusicSourceKind.PLUGIN
    if (provider.startsWith("mf:")) return app.musicFreeStore.plugin(provider)?.enabled == true
    return app.plugins.plugins.any { it.id == provider && it.enabled && it.type == "music" }
}

internal fun musicCacheStem(
    track: MusicTrack, digest: MessageDigest = MessageDigest.getInstance("SHA-256"), lxSourceId: String? = null,
): String? {
    if (track.libraryLocal || track.id.isBlank()) return null
    val app = IdjApp.instance
    val provider = track.routedToInstalledPlugin().pluginId
    val owner = when {
        track.source.isNAS -> {
            val device = app.musicStore.nasConfigs.firstOrNull { it.id == track.libraryDevice && it.kind == track.source } ?: return null
            device.cacheOwner()
        }
        provider == null -> return null
        provider.startsWith("mf:") -> listOf(provider, "public")
        else -> {
            val accounts = app.pluginAccounts
            val profile = accounts.profile(provider)
            if (profile == null) listOf(provider, "guest")
            else if (profile.id.isBlank() || !accounts.isLoggedIn(provider)) return null
            else listOf(provider, "account", profile.id)
        }
    }
    return musicRecordingKey(track, owner, lxSourceId, digest)
}

internal fun MusicNASConfig.cacheOwner(): List<String> {
    val device = listOf("nas", id, serverURL.trimEnd('/'), username)
    if (username.isNotBlank()) return device
    return device + MessageDigest.getInstance("SHA-256").digest(passwordOrToken.trim().toByteArray()).toHexString(0, 16)
}

internal fun musicRecordingKey(track: MusicTrack, owner: List<String>, lxSourceId: String?, digest: MessageDigest): String {
    val parts = owner + listOf(lxSourceId.orEmpty(), track.sourceId, track.id, track.sourceTrackId,
        track.extraMeta?.get("hash").orEmpty(), track.albumId.orEmpty(), track.title, track.artist)
    val key = parts.joinToString("") { "${it.length}:$it" }
    return "v2-" + digest.digest(key.toByteArray()).toHexString(0, 16)
}

internal fun musicQuality(label: String): MusicAudioQuality? {
    val value = label.substringBefore('·').trim().lowercase()
    return when {
        value.contains("hi-res") || value.contains("hires") || value.contains("24bit") || value.contains("24-bit") ||
            value == "master" || value.contains("母带") -> MusicAudioQuality.HIRES
        value.contains("flac") || value.contains("无损") || value == "lossless" || value == "sq" -> MusicAudioQuality.LOSSLESS
        value.contains("320") || value == "exhigh" || value == "hq" || value == "high" -> MusicAudioQuality.EXHIGH
        value.contains("128") || value.startsWith("标准") || value == "standard" -> MusicAudioQuality.STANDARD
        else -> null
    }
}

internal fun preferredLxSource(track: MusicTrack): String? {
    val store = IdjApp.instance.lxMusicStore
    if (!store.preferLXSource || track.source.isNAS || !track.streamURL.isNullOrBlank()) return null
    val platform = LXMusicRuntime.lxSourceKey(track) ?: return null
    return store.sources.firstOrNull { it.enabled && it.supports(platform, "musicUrl") }?.id
}

internal fun wholeMusicResponse(code: Int, length: Long, range: String?): Boolean {
    if (length != -1L && length < MUSIC_CACHE_MIN_BYTES) return false
    return when (code) {
        200 -> range == null
        206 -> length > 0 && range == "bytes 0-${length - 1}/$length"
        else -> false
    }
}

@Suppress("DEPRECATION")
internal fun Context.musicNetwork(wifi: Boolean): Boolean {
    val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    if (Build.VERSION.SDK_INT < 23) {
        val info = manager.activeNetworkInfo ?: return false
        return info.isConnected && (!wifi || info.type == ConnectivityManager.TYPE_WIFI)
    }
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return if (wifi) capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        else capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

internal class MusicCacheCapture(
    val track: MusicTrack, val url: String, val stem: String, val quality: MusicAudioQuality?, val lxSourceId: String?,
) {
    val ready = CompletableDeferred<Boolean>()
    @Volatile private var pending: Channel<ByteArray>? = null
    @Volatile var cancelled = false
        private set

    @Synchronized
    fun begin(): Channel<ByteArray>? {
        if (cancelled) return null
        pending?.cancel()
        return Channel<ByteArray>(8).also { pending = it }
    }

    fun isCurrent(chunks: Channel<ByteArray>) = !cancelled && pending === chunks

    @Synchronized
    fun publish(chunks: Channel<ByteArray>, partial: File, target: File): Boolean =
        isCurrent(chunks) && partial.renameTo(target)

    @Synchronized
    fun cancel() {
        cancelled = true
        pending?.cancel()
        ready.complete(false)
    }
}

@OptIn(UnstableApi::class)
internal class MusicStreamCache(
    private val upstream: HttpDataSource,
    private val store: MusicStore,
    private val capture: MusicCacheCapture,
) : DataSource by upstream {
    private var chunks: Channel<ByteArray>? = null
    private var block = ByteArray(0)
    private var used = 0
    private var received = 0L
    private var expected = 0L
    private val budget = store.musicCacheBudget

    override fun open(dataSpec: DataSpec): Long {
        expected = upstream.open(dataSpec)
        val range = upstream.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull()
        if (!capture.cancelled && dataSpec.position == 0L && dataSpec.uri.toString() == capture.url &&
            dataSpec.length == C.LENGTH_UNSET.toLong() && expected <= budget && wholeMusicResponse(upstream.responseCode, expected, range)) {
            val channel = capture.begin() ?: return expected
            received = 0L
            used = 0
            block = ByteArray(64 * 1024)
            chunks = channel
            store.writeMusicCache(capture, channel)
        }
        return expected
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = upstream.read(buffer, offset, length)
        val channel = chunks ?: return count
        if (capture.cancelled || received + count > budget) {
            discard()
            return count
        }
        if (count > 0) {
            received += count
            var copied = 0
            while (copied < count) {
                val size = minOf(count - copied, block.size - used)
                buffer.copyInto(block, used, offset + copied, offset + copied + size)
                used += size
                copied += size
                if (used == block.size) {
                    if (!channel.trySend(block).isSuccess) {
                        discard()
                        return count
                    }
                    block = ByteArray(64 * 1024)
                    used = 0
                }
            }
        }
        if (received == expected || count == C.RESULT_END_OF_INPUT) {
            val complete = received >= MUSIC_CACHE_MIN_BYTES && (expected == -1L || received == expected)
            if (complete && (used == 0 || channel.trySend(block.copyOf(used)).isSuccess)) channel.close()
            else channel.cancel()
            chunks = null
        }
        return count
    }

    private fun discard() {
        chunks?.cancel()
        chunks = null
    }

    override fun close() {
        discard()
        upstream.close()
    }
}
