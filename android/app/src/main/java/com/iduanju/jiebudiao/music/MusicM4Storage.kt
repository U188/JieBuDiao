package com.iduanju.jiebudiao.music

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.iduanju.jiebudiao.ui.components.GlassToast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

internal data class LibraryNetwork(val connected: Boolean, val online: Boolean)

@Suppress("DEPRECATION")
private fun ConnectivityManager.libraryNetwork(): LibraryNetwork {
    if (Build.VERSION.SDK_INT < 23) {
        val connected = activeNetworkInfo?.isConnected == true
        return LibraryNetwork(connected, connected)
    }
    val active = activeNetwork
    val capabilities = active?.let(::getNetworkCapabilities)
    return LibraryNetwork(active != null, capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
}

@Composable
internal fun rememberLibraryNetwork(): LibraryNetwork {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager }
    var network by remember(manager) { mutableStateOf(manager.libraryNetwork()) }
    DisposableEffect(manager) {
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(next: Network) { network = manager.libraryNetwork() }
            override fun onLost(previous: Network) { network = manager.libraryNetwork() }
            override fun onCapabilitiesChanged(next: Network, capabilities: NetworkCapabilities) {
                network = manager.libraryNetwork()
            }
        }
        if (Build.VERSION.SDK_INT >= 24) manager.registerDefaultNetworkCallback(listener)
        else manager.registerNetworkCallback(NetworkRequest.Builder().build(), listener)
        onDispose { manager.unregisterNetworkCallback(listener) }
    }
    return network
}

internal class LibraryFiles(
    val tracks: Map<String, MusicTrack> = emptyMap(),
    val loading: Boolean = false,
    val error: String? = null,
    val retry: () -> Unit = {},
)

@Composable
internal fun rememberLibraryFiles(localIds: List<String>): LibraryFiles {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resolver = context.contentResolver
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    fun granted() = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    var allowed by remember { mutableStateOf(granted()) }
    var version by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { result ->
        allowed = result
        if (!result) GlassToast.show("未授权读取音乐，可在系统应用权限中开启")
    }
    DisposableEffect(lifecycle) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = granted()
        }
        lifecycle.addObserver(listener)
        onDispose { lifecycle.removeObserver(listener) }
    }
    if (!allowed) return LibraryFiles(error = "需要授权才能查找本地音乐") { request.launch(permission) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean) { version++ }
        }
        resolver.registerContentObserver(Media.EXTERNAL_CONTENT_URI, true, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    val files by produceState(LibraryFiles(loading = true), resolver, version, localIds) {
        value = try {
            LibraryFiles(tracks = withContext(Dispatchers.IO) { readLibraryFiles(resolver, localIds) })
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: SecurityException) {
            allowed = false
            LibraryFiles()
        } catch (_: Exception) {
            LibraryFiles(error = "读取本地音乐失败") { version++ }
        }
    }
    return files
}

@Suppress("DEPRECATION")
private suspend fun readLibraryFiles(resolver: ContentResolver, localIds: List<String>): Map<String, MusicTrack> {
    val collection = Media.EXTERNAL_CONTENT_URI
    val columns = arrayOf(Media._ID, Media.TITLE, Media.ARTIST, Media.ALBUM, Media.ALBUM_ID, Media.DURATION,
        Media.DISPLAY_NAME, Media.DATE_ADDED, Media.SIZE, if (Build.VERSION.SDK_INT >= 29) Media.RELATIVE_PATH else Media.DATA)
    val ids = localIds.takeIf { it.size in 1..900 }
    val selection = "${Media.IS_MUSIC} != 0" + if (ids == null) "" else " AND ${Media._ID} IN (${ids.joinToString { "?" }})"
    val cursor = resolver.query(collection, columns, selection, ids?.toTypedArray(), "${Media.DATE_ADDED} DESC")
        ?: error("音乐目录不可用")
    val files = LinkedHashMap<String, MusicTrack>()
    val job = currentCoroutineContext()
    cursor.use {
        while (it.moveToNext()) {
            job.ensureActive()
            val mediaId = it.getLong(0)
            val file = it.getString(6).orEmpty()
            val path = it.getString(9).orEmpty()
            val folder = (if (Build.VERSION.SDK_INT >= 29) path.trimEnd('/') else File(path).parentFile?.name.orEmpty())
                .ifBlank { "其他目录" }
            val id = "local:$mediaId:${it.getLong(7)}:${it.getLong(8)}"
            val albumId = it.getLong(4)
            files[id] = MusicTrack(
                id = id, title = it.getString(1).orEmpty().ifBlank { file.substringBeforeLast('.') },
                artist = it.getString(2)?.takeUnless { artist -> artist == MediaStore.UNKNOWN_STRING } ?: "未知歌手",
                album = it.getString(3).orEmpty(), duration = it.getLong(5) / 1000.0,
                coverURL = if (albumId > 0) "content://media/external/audio/albumart/$albumId" else "",
                sourceId = MusicSourceKind.PLUGIN.id, sourceTrackId = mediaId.toString(),
                streamURL = ContentUris.withAppendedId(collection, mediaId).toString(),
                qualityLabel = file.substringAfterLast('.', "").uppercase().ifBlank { "本地" },
                entitlementName = MusicEntitlement.FULL.name,
                extraMeta = mapOf("sourceName" to "本地", "folder" to folder, "fileName" to file),
            )
        }
    }
    return files
}

internal fun libraryCache(directory: File, tracks: List<MusicTrack>): Map<String, String> {
    val files = directory.listFiles()?.asSequence()
        ?.filter { it.extension in musicCacheFormats && it.isFile && it.length() >= MUSIC_CACHE_MIN_BYTES }
        ?.associate { it.nameWithoutExtension to it.extension }.orEmpty()
    if (files.isEmpty()) return emptyMap()
    val digest = MessageDigest.getInstance("SHA-256")
    return buildMap {
        for (track in tracks) {
            if (track.libraryLocal) continue
            val stem = musicCacheStem(track, digest)
            files[stem]?.let { put(track.id, it) }
        }
    }
}

internal suspend fun MusicM4LibraryState.syncLibraryNas(store: MusicStore, device: String) {
    for (config in store.nasConfigs.filter { it.enabled && (device.isEmpty() || device == it.id) }) {
        val tracks = MusicProviderHub.fetchNASTracks(config)
        currentCoroutineContext().ensureActive()
        if (config !in store.nasConfigs) continue
        if (tracks.isEmpty()) {
            failedNas += config.id
        } else {
            store.updateNASTracks(tracks, config.id)
            failedNas -= config.id
        }
    }
}
