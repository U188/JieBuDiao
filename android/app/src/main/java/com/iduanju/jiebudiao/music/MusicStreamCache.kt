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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.security.MessageDigest

internal const val MUSIC_CACHE_MIN_BYTES = 16_001L
internal const val MUSIC_CACHE_LIMIT = 45L * 1024 * 1024
internal val musicCacheFormats = listOf("flac", "wav", "m4a", "mp3", "aac")

internal fun musicCacheStem(track: MusicTrack, digest: MessageDigest = MessageDigest.getInstance("SHA-256")): String =
    digest.digest(track.id.toByteArray()).toHexString(0, 12)

internal fun wholeMusicResponse(code: Int, length: Long, range: String?): Boolean {
    if (length != -1L && length !in MUSIC_CACHE_MIN_BYTES..MUSIC_CACHE_LIMIT) return false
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

internal class MusicCacheCapture(val track: MusicTrack, val url: String) {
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

    override fun open(dataSpec: DataSpec): Long {
        expected = upstream.open(dataSpec)
        val range = upstream.responseHeaders.entries.firstOrNull { it.key.equals("Content-Range", true) }?.value?.firstOrNull()
        if (!capture.cancelled && dataSpec.position == 0L && dataSpec.uri.toString() == capture.url &&
            dataSpec.length == C.LENGTH_UNSET.toLong() && wholeMusicResponse(upstream.responseCode, expected, range)) {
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
        if (capture.cancelled || received + count > MUSIC_CACHE_LIMIT) {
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
