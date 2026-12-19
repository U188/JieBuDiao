package com.iduanju.jiebudiao.ui.player

import android.content.Context
import android.util.Xml
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CancellationException as JavaCancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

internal data class DlnaDevice(val name: String, val address: String, val controlUrl: String, val serviceType: String, val connectionManagerUrl: String? = null, val connectionManagerType: String? = null, val audioOnly: Boolean = false)

/**
 * Cleanup must outlive an individual player session: a blocking SetURI/Play may
 * finish after dispose() has already requested Stop, and its late completion
 * must still be able to request another Stop. This scope intentionally lives
 * for the lifetime of the process so repeated cleanup is never cancelled with
 * a session.
 */
private object DlnaCleanup {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun stop(device: DlnaDevice, generation: Long) {
        scope.launch { runCatching { Dlna.stopIfCurrent(device, generation) } }
    }
}

@Stable
internal class DlnaCastState(private val context: Context, private val session: PlayerSession, private val scope: CoroutineScope) {
    var devices by mutableStateOf<List<DlnaDevice>>(emptyList()); private set
    var active by mutableStateOf<DlnaDevice?>(null); private set
    var loading by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var dialog by mutableStateOf(false)
    private var job: Job? = null
    private var savedPosition = 0L
    private var wasPlaying = false
    private var operation = 0L
    private var pendingDevice: DlnaDevice? = null
    private var pendingGeneration: Long? = null
    private var pendingObsolete: AtomicBoolean? = null
    private var activeGeneration: Long? = null
    private var proxy: DlnaProxy? = null
    private var disposed = false
    val canShowButton get() = active != null || available
    val available get() = Dlna.eligible(session.stream)
    private fun invalidatePendingCast() {
        val pending = pendingDevice
        pendingObsolete?.set(true)
        pendingObsolete = null
        pendingDevice = null
        val generation = pendingGeneration
        pendingGeneration = null
        if (pending != null) {
            // A proxy exists only after cast startup; discovery must not keep its server alive.
            proxy?.stop()
            proxy = null
            // Stop only this cast attempt; never create a fresh generation to clean up stale work.
            if (generation != null) DlnaCleanup.stop(pending, generation)
        }
    }
    fun onEpisodeChanged() {
        val pending = pendingDevice
        val generation = pendingGeneration
        pendingObsolete?.set(true)
        pendingObsolete = null
        job?.cancel(); job = null
        operation++
        proxy?.stop(); proxy = null
        active?.let { device -> activeGeneration?.let { DlnaCleanup.stop(device, it) } }
        if (pending != null && generation != null) DlnaCleanup.stop(pending, generation)
        pendingDevice = null
        pendingGeneration = null
        active = null; activeGeneration = null
        loading = false
    }
    fun open() { dialog = true; error = null; discover() }
    fun discover() {
        invalidatePendingCast()
        job?.cancel(); loading = true; error = null
        val token = ++operation
        job = scope.launch { try { devices = Dlna.discover(context); if (devices.isEmpty()) error = "未发现投屏设备，请确认手机与电视连接同一 Wi-Fi。" } catch (t: CancellationException) { throw t } catch (t: Throwable) { error = t.message ?: "搜索投屏设备失败" } finally { if (operation == token) loading = false } }
    }
    fun cast(device: DlnaDevice) {
        if (disposed) return
        val currentStream = session.stream
        val source = session.dlnaSource ?: run {
            android.util.Log.w("DLNA", "Cast rejected before proxy: streamPresent=${currentStream != null}, kind=${currentStream?.kind}, streamUrlScheme=${runCatching { URI(currentStream?.url.orEmpty()).scheme }.getOrNull()}")
            error = if (currentStream?.kind == com.iduanju.jiebudiao.core.hongguo.HGStreamKind.mp4Cenc)
                "当前视频为 CENC 加密流，不支持 DLNA 投屏。"
            else "当前视频地址无法通过 DLNA 代理播放。"
            return
        }
        val startAt = if (session.live) 0L else session.clock.pos
        val wasPlayingBeforeCast = session.active.isPlaying || session.active.playWhenReady
        val previousDevice = active
        val previousGeneration = activeGeneration
        pendingObsolete?.set(true)
        proxy?.stop(); proxy = null
        job?.cancel(); loading = true; error = null
        val token = ++operation
        val obsolete = AtomicBoolean(false)
        pendingObsolete = obsolete
        pendingDevice = device
        pendingGeneration = null
        job = scope.launch {
            var ownedProxy: DlnaProxy? = null
            var ownedGeneration: Long? = null
            var publishedActive = false
            var remoteCommandStarted = false
            try {
                if (previousDevice != null && previousGeneration != null) {
                    Dlna.stopAndGetPosition(previousDevice, previousGeneration)
                    if (disposed || operation != token || obsolete.get()) return@launch
                    active = null; activeGeneration = null
                }
                val generation = Dlna.beginPlay(device)
                ownedGeneration = generation
                if (operation == token && pendingDevice == device) pendingGeneration = generation
                val castProxy = DlnaProxy.start(context, session.stream ?: throw IllegalStateException("视频流已失效"), session.endpointPluginId, device.controlUrl)
                ownedProxy = castProxy
                if (disposed || operation != token || obsolete.get()) {
                    castProxy.stop()
                    return@launch
                }
                proxy = castProxy
                // Pair the proxy publication with a second fence: invalidation can race
                // between the first check and this assignment.
                if (disposed || operation != token || obsolete.get()) {
                    castProxy.stop()
                    if (proxy === castProxy) proxy = null
                    return@launch
                }
                remoteCommandStarted = true
                val result = Dlna.play(device, castProxy.url, source.second, session.stream, startAt, generation, castProxy.cover(session.detail?.cover)) { obsolete.get() }
                if (disposed || operation != token) {
                    castProxy.stop(); if (proxy === castProxy) proxy = null
                    return@launch
                }
                savedPosition = startAt
                wasPlaying = wasPlayingBeforeCast
                active = device; dialog = false
                activeGeneration = generation
                publishedActive = true
                pendingDevice = null
                pendingGeneration = null
                pendingObsolete = null
                error = result.warning
                result.warning?.let { session.hint = it }
                session.pauseForDlna()
                wasPlaying = wasPlayingBeforeCast
            } catch (t: CancellationException) {
                ownedProxy?.stop()
                if (proxy === ownedProxy) proxy = null
                throw t
            } catch (t: Throwable) {
                ownedProxy?.stop()
                if (proxy === ownedProxy) proxy = null
                android.util.Log.w("DLNA", "Cast startup failed: ${t.javaClass.simpleName}: ${t.message.orEmpty().take(200)}")
                if (operation == token && !disposed) {
                    error = t.message ?: "投屏启动失败"
                    pendingDevice = null
                    pendingGeneration = null
                    pendingObsolete = null
                }
            } finally {
                if (!publishedActive) {
                    ownedProxy?.stop()
                    if (proxy === ownedProxy) proxy = null
                    if (remoteCommandStarted) ownedGeneration?.let { DlnaCleanup.stop(device, it) }
                }
                if (!disposed && operation == token) loading = false
            }
        }
    }

    fun disconnect() {
        val device = active ?: return
        val generation = activeGeneration
        proxy?.stop(); proxy = null
        pendingObsolete?.set(true)
        pendingObsolete = null
        pendingDevice = null
        pendingGeneration = null
        job?.cancel(); loading = true
        val token = ++operation
        job = scope.launch {
            try {
                val remote = Dlna.stopAndGetPosition(device, generation)
                if (disposed || operation != token) return@launch
                session.resumeAfterDlna(remote ?: savedPosition, wasPlaying)
                active = null
                activeGeneration = null
                error = null
            } catch (t: CancellationException) {
                throw t
            } catch (t: Throwable) {
                if (!disposed && operation == token) error = t.message ?: "断开投屏失败"
            } finally { if (!disposed && operation == token) loading = false }
        }
    }
    fun dispose() {
        if (disposed) return
        disposed = true
        pendingObsolete?.set(true)
        job?.cancel()
        job = null
        operation++
        loading = false
        val deviceToStop = active
        val generationToStop = activeGeneration
        active = null
        proxy?.stop(); proxy = null
        activeGeneration = null
        pendingDevice = null
        pendingGeneration = null
        pendingObsolete = null
        if (deviceToStop != null && generationToStop != null) DlnaCleanup.stop(deviceToStop, generationToStop)
    }
}

/** Small, dependency-free UPnP AVTransport client. Network work is always called from IO. */
internal object Dlna {
    private const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    private const val SSDP = "239.255.255.250"
    internal const val SEEK_ATTEMPTS = 4
    internal const val SEEK_RETRY_DELAY_MS = 500L
    internal const val SEEK_WARNING = "设备不支持从当前位置投屏，已从头开始播放"
    private val rendererLocks = ConcurrentHashMap<String, ReentrantLock>()
    private val rendererGenerations = ConcurrentHashMap<String, AtomicLong>()

    internal fun rendererLock(controlUrl: String): ReentrantLock =
        rendererLocks.computeIfAbsent(controlUrl) { ReentrantLock(true) }

    internal fun beginPlay(device: DlnaDevice): Long =
        rendererGenerations.computeIfAbsent(device.controlUrl) { AtomicLong() }.incrementAndGet()

    internal fun shouldStopGeneration(current: Long, requested: Long): Boolean = current == requested

    internal data class PlayResult(val seekSucceeded: Boolean) {
        val warning: String? get() = if (seekSucceeded) null else SEEK_WARNING
    }

    internal fun seekRetryDelays(attempts: Int = SEEK_ATTEMPTS, delayMs: Long = SEEK_RETRY_DELAY_MS): List<Long> =
        List((attempts - 1).coerceAtLeast(0)) { delayMs.coerceAtLeast(0L) }

    fun eligible(stream: com.iduanju.jiebudiao.core.hongguo.HGStream?): Boolean {
        return stream != null && stream.kind != com.iduanju.jiebudiao.core.hongguo.HGStreamKind.mp4Cenc
    }

    internal fun validatedHttpUri(uri: URI): URI? = uri.takeIf {
        it.scheme?.lowercase() in setOf("http", "https") && !it.host.isNullOrBlank() && it.rawUserInfo == null &&
            (it.port == -1 || it.port in 1..65535) && !literalAddressIsLocal(it.host)
    }
    private fun literalAddressIsLocal(host: String): Boolean {
        val literal = host.removePrefix("[").removeSuffix("]")
        val isLiteral = literal.contains(':') || literal.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))
        if (!isLiteral) return false
        return runCatching { InetAddress.getByName(literal) }.getOrNull()?.let {
            it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isMulticastAddress
        } ?: true
    }

    internal fun validServiceType(value: String): Boolean = Regex("^urn:schemas-upnp-org:service:AVTransport:\\d+$").matches(value.trim())
    internal fun sameEndpointHost(expected: String?, candidate: String?): Boolean {
        if (expected.isNullOrBlank() || candidate.isNullOrBlank()) return false
        if (expected.equals(candidate, true)) return true
        val expectedAddresses = runCatching { InetAddress.getAllByName(expected).map { it.hostAddress }.toSet() }.getOrNull()
        val candidateAddresses = runCatching { InetAddress.getAllByName(candidate).map { it.hostAddress }.toSet() }.getOrNull()
        val same = expectedAddresses != null && candidateAddresses != null && expectedAddresses.any { it in candidateAddresses }
        return same
    }
    internal fun resolveControlUrl(location: URI, base: URI, control: String): URI? {
        return runCatching {
            val safeLocation = validatedHttpUri(location) ?: return null
            val safeBase = validatedHttpUri(safeLocation.resolve(base)) ?: return null
            val reference = runCatching { URI(control) }.getOrElse {
                // Some renderers publish a relative path beginning with `_urn:`. URI treats
                // the colon as a scheme separator, but `_urn` is not a legal scheme. Force
                // path-reference interpretation; the resolved host is still checked below.
                if (control.startsWith("_") && !control.contains("://") && !control.startsWith("//")) {
                    URI("./$control")
                } else throw it
            }
            val resolved = validatedHttpUri(safeBase.resolve(reference)) ?: return null
            resolved.takeIf { sameEndpointHost(safeLocation.host, it.host) }
        }.getOrNull()
    }
    internal fun mimeType(stream: com.iduanju.jiebudiao.core.hongguo.HGStream?, uri: String): String =
        if (stream?.kind == com.iduanju.jiebudiao.core.hongguo.HGStreamKind.hls || stream?.format?.lowercase() in setOf("hls", "m3u8") || uri.substringBefore('?').endsWith(".m3u8", true)) "application/vnd.apple.mpegurl" else "video/mp4"
    internal fun shouldResumeAfterCast(wasPlaying: Boolean): Boolean = wasPlaying
    internal fun formatTimestamp(positionMs: Long): String? {
        if (positionMs <= 0L) return null
        val totalSeconds = positionMs / 1000
        val hours = totalSeconds / 3600
        val minutes = totalSeconds / 60 % 60
        val seconds = totalSeconds % 60
        return "%02d:%02d:%02d".format(java.util.Locale.ROOT, hours, minutes, seconds)
    }
    internal fun parseTimestamp(value: String): Long? {
        val match = Regex("^(\\d+):([0-5]\\d):([0-5]\\d)(?:\\.(\\d+))?$").matchEntire(value) ?: return null
        return runCatching {
            val hours = match.groupValues[1].toLong()
            val minutes = match.groupValues[2].toLong()
            val seconds = match.groupValues[3].toLong()
            val totalSeconds = Math.addExact(Math.multiplyExact(hours, 3600L), minutes * 60L + seconds)
            val milliseconds = Math.multiplyExact(totalSeconds, 1000L)
            val fraction = match.groupValues[4]
            val fractionalMillis = if (fraction.isEmpty()) 0L else fraction.take(3).padEnd(3, '0').toLong()
            Math.addExact(milliseconds, fractionalMillis)
        }.getOrNull()
    }

    suspend fun discover(context: Context): List<DlnaDevice> = withContext(Dispatchers.IO) {
        // Android Wi-Fi normally filters multicast packets; hold the lock only for the short SSDP scan.
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        val lock = wifi?.createMulticastLock("idj-dlna-discovery")
        try { lock?.setReferenceCounted(false); lock?.acquire(); discoverBlocking() }
        finally { if (lock?.isHeld == true) lock.release() }
    }
    suspend fun play(device: DlnaDevice, uri: String, title: String, stream: com.iduanju.jiebudiao.core.hongguo.HGStream? = null, startAtMs: Long = 0L, generation: Long = beginPlay(device), coverUrl: String? = null, isObsolete: () -> Boolean = { false }): PlayResult = withContext(Dispatchers.IO) {
        withRendererLock(device) {
            if (isObsolete()) return@withRendererLock PlayResult(seekSucceeded = false)
            soapUnlocked(device, "SetAVTransportURI", "<InstanceID>0</InstanceID><CurrentURI>${escape(uri)}</CurrentURI><CurrentURIMetaData>${escape(didl(title, uri, mimeType(stream, uri), coverUrl))}</CurrentURIMetaData>")
            if (isObsolete()) { soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>"); return@withRendererLock PlayResult(seekSucceeded = false) }
            soapUnlocked(device, "Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
            if (isObsolete()) { soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>"); return@withRendererLock PlayResult(seekSucceeded = false) }
            val target = formatTimestamp(startAtMs) ?: return@withRendererLock PlayResult(seekSucceeded = true)
            for (attempt in 0 until SEEK_ATTEMPTS) {
                if (isObsolete()) { soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>"); return@withRendererLock PlayResult(seekSucceeded = false) }
                try {
                    soapUnlocked(device, "Seek", "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>$target</Target>")
                    if (isObsolete()) { soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>"); return@withRendererLock PlayResult(seekSucceeded = false) }
                    return@withRendererLock PlayResult(seekSucceeded = true)
                } catch (e: JavaCancellationException) {
                    Thread.currentThread().interrupt()
                    throw CancellationException("DLNA seek interrupted", e)
                } catch (_: java.io.IOException) {
                    if (isObsolete()) { soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>"); return@withRendererLock PlayResult(seekSucceeded = false) }
                    if (attempt < SEEK_ATTEMPTS - 1) try { Thread.sleep(SEEK_RETRY_DELAY_MS) } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw CancellationException("DLNA seek interrupted", e)
                    }
                } catch (_: IllegalStateException) {
                    if (isObsolete()) { soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>"); return@withRendererLock PlayResult(seekSucceeded = false) }
                    if (attempt < SEEK_ATTEMPTS - 1) try { Thread.sleep(SEEK_RETRY_DELAY_MS) } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw CancellationException("DLNA seek interrupted", e)
                    }
                }
            }
            if (isObsolete()) soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>")
            PlayResult(seekSucceeded = false)
        }
    }
    suspend fun stop(device: DlnaDevice) = withContext(Dispatchers.IO) {
        withRendererLock(device) { soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>") }
    }
    suspend fun stopAndGetPosition(device: DlnaDevice, generation: Long? = null): Long? = withContext(Dispatchers.IO) {
        withRendererLock(device) {
            val position = try {
                val body = soapUnlocked(device, "GetPositionInfo", "<InstanceID>0</InstanceID>")
                element(body, "RelTime")?.let(::parseTimestamp)
            } catch (t: CancellationException) {
                throw t
            } catch (_: Throwable) {
                null
            }

            val isCurrent = generation == null ||
                shouldStopGeneration(rendererGenerations[device.controlUrl]?.get() ?: 0L, generation)
            if (isCurrent) {
                try {
                    soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>")
                } catch (t: CancellationException) {
                    throw t
                } catch (_: Throwable) {
                    // Position is still useful when a renderer rejects or loses Stop.
                }
            }
            position
        }
    }
    internal suspend fun stopIfCurrent(device: DlnaDevice, generation: Long) = withContext(Dispatchers.IO) {
        withRendererLock(device) {
            val current = rendererGenerations[device.controlUrl]?.get() ?: 0L
            if (shouldStopGeneration(current, generation)) soapUnlocked(device, "Stop", "<InstanceID>0</InstanceID>")
        }
    }
    suspend fun position(device: DlnaDevice): Long? = withContext(Dispatchers.IO) {
        withRendererLock(device) {
            val body = soapUnlocked(device, "GetPositionInfo", "<InstanceID>0</InstanceID>")
            val text = element(body, "RelTime") ?: return@withRendererLock null
            parseTimestamp(text)
        }
    }

    private fun discoverBlocking(): List<DlnaDevice> {
        val request = "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n".toByteArray(StandardCharsets.US_ASCII)
        val locations = linkedSetOf<String>()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            socket.soTimeout = 500
            val group = InetAddress.getByName(SSDP)
            socket.send(DatagramPacket(request, request.size, group, 1900))
            android.util.Log.i("DLNA", "SSDP M-SEARCH sent")
            val end = System.currentTimeMillis() + 3_000
            val buf = ByteArray(8192)
            while (System.currentTimeMillis() < end) {
                try {
                    val packet = DatagramPacket(buf, buf.size)
                    socket.receive(packet)
                    val headers = packet.data.copyOfRange(0, packet.length).toString(StandardCharsets.UTF_8)
                    Regex("(?im)^LOCATION:\\s*([^\\r\\n]+)").find(headers)?.groupValues?.get(1)?.trim()?.let { candidate ->
                        runCatching { URI(candidate) }.getOrNull()?.let { parsed ->
                            if (validatedHttpUri(parsed) != null) {
                                locations.add(candidate)
                                android.util.Log.d("DLNA", "SSDP LOCATION accepted from ${packet.address.hostAddress}")
                            } else android.util.Log.w("DLNA", "SSDP LOCATION rejected by URI validation")
                        } ?: android.util.Log.w("DLNA", "SSDP LOCATION parse failed")
                    } ?: android.util.Log.w("DLNA", "SSDP reply had no LOCATION")
                } catch (_: java.net.SocketTimeoutException) { }
            }
        }
        android.util.Log.i("DLNA", "SSDP scan found ${locations.size} unique descriptions")
        val found = locations.mapNotNull { location ->
            try {
                deviceAt(location).also { device ->
                    if (device == null) android.util.Log.w("DLNA", "Device description rejected by renderer/service validation")
                    else android.util.Log.i("DLNA", "Renderer accepted: ${device.name}, audioOnly=${device.audioOnly}")
                }
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                android.util.Log.w("DLNA", "Device description fetch/parse failed: ${t.javaClass.simpleName}")
                null
            }
        }.distinctBy { it.controlUrl }
        val result = found.filterNot { it.audioOnly }
        android.util.Log.i("DLNA", "Discovery returned ${result.size} renderers (${found.size} parsed)")
        return result
    }

    private fun deviceAt(location: String): DlnaDevice? {
        val parsedLocation = runCatching { URI(location) }.getOrNull()
        val locationUri = parsedLocation?.let(::validatedHttpUri) ?: run {
            android.util.Log.w("DLNA", "Description rejected: invalid LOCATION URI")
            return null
        }
        val locationUrl = locationUri.toURL()
        val xml = request(locationUrl, null)
        val rawBase = element(xml, "URLBase")?.takeIf { it.isNotBlank() }
        val baseUri = if (rawBase == null) locationUri else runCatching { URI(rawBase) }.getOrNull() ?: run {
            android.util.Log.w("DLNA", "Description rejected: malformed URLBase")
            return null
        }
        val resolvedBase = validatedHttpUri(locationUri.resolve(baseUri)) ?: run {
            android.util.Log.w("DLNA", "Description rejected: unsafe URLBase")
            return null
        }
        if (!sameEndpointHost(locationUri.host, resolvedBase.host)) {
            android.util.Log.w("DLNA", "URLBase host mismatch: location=${locationUri.host}, base=${resolvedBase.host}, locationIPs=${runCatching { InetAddress.getAllByName(locationUri.host).map { it.hostAddress } }.getOrNull()}, baseIPs=${runCatching { InetAddress.getAllByName(resolvedBase.host).map { it.hostAddress } }.getOrNull()}")
            return null
        }
        val parser = Xml.newPullParser().apply { setInput(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)), "UTF-8") }
        var name = "DLNA 播放器"
        var renderer = false
        var connectionControl: String? = null
        var connectionType: String? = null
        var avControl: String? = null
        var avType: String? = null
        val serviceTypes = mutableListOf<String>()
        var currentServiceType: String? = null
        var currentControl: String? = null
        var field = ""
        val fieldText = StringBuilder()
        fun localName(value: String) = value.substringAfter(':')
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = localName(parser.name)
                    if (tag == "service") {
                        currentServiceType = null
                        currentControl = null
                    }
                    if (tag in setOf("friendlyName", "deviceType", "serviceType", "controlURL")) {
                        field = tag
                        fieldText.setLength(0)
                    }
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (field.isNotEmpty()) fieldText.append(parser.text)
                XmlPullParser.END_TAG -> {
                    val tag = localName(parser.name)
                    if (tag == field) {
                        val value = fieldText.toString().trim()
                        when (field) {
                            "friendlyName" -> if (value.isNotEmpty()) name = value
                            "deviceType" -> if (value.startsWith("urn:schemas-upnp-org:device:MediaRenderer:", true)) renderer = true
                            "serviceType" -> currentServiceType = value
                            "controlURL" -> currentControl = value
                        }
                        field = ""
                        fieldText.setLength(0)
                    }
                    if (tag == "service" && currentServiceType != null && currentControl != null) {
                        val serviceType = currentServiceType!!
                        val control = currentControl!!
                        serviceTypes += serviceType
                        when {
                            validServiceType(serviceType) -> { avControl = control; avType = serviceType }
                            serviceType.startsWith("urn:schemas-upnp-org:service:ConnectionManager:", true) -> { connectionControl = control; connectionType = serviceType }
                        }
                    }
                }
            }
            parser.next()
        }
        android.util.Log.d("DLNA", "Description isRenderer=$renderer, serviceTypes=${serviceTypes.joinToString()}, avControlPresent=${avControl != null}")
        if (!renderer) {
            android.util.Log.w("DLNA", "Description rejected: deviceType is not MediaRenderer")
            return null
        }
        val av = avControl ?: run {
            android.util.Log.w("DLNA", "Description rejected: no recognized AVTransport control service")
            return null
        }
        val avService = avType ?: run {
            android.util.Log.w("DLNA", "Description rejected: AVTransport service type missing")
            return null
        }
        val resolvedControl = resolveControlUrl(locationUri, baseUri, av) ?: run {
            val rawControl = runCatching { baseUri.resolve(URI(av)) }.getOrNull()
            val safeControl = av.substringBefore('?').substringBefore('#').take(160)
            android.util.Log.w("DLNA", "AVTransport control URL rejected: rawControl=$safeControl, baseScheme=${baseUri.scheme}, baseHost=${baseUri.host}, controlHost=${rawControl?.host}, locationHost=${locationUri.host}, controlIPs=${rawControl?.host?.let { host -> runCatching { InetAddress.getAllByName(host).map { it.hostAddress } }.getOrNull() }}, locationIPs=${runCatching { InetAddress.getAllByName(locationUri.host).map { it.hostAddress } }.getOrNull()}")
            return null
        }
        val resolvedConnection = connectionControl?.let { resolveControlUrl(locationUri, baseUri, it) }
        val audioOnly = if (resolvedConnection != null && connectionType != null) {
            runCatching { connectionSink(DlnaDevice(name, location, resolvedControl.toString(), avService, resolvedConnection.toString(), connectionType)) }
                .getOrNull()?.let(::shouldFilterBySink) == true
        } else false
        val candidate = DlnaDevice(name, location, resolvedControl.toString(), avService, resolvedConnection?.toString(), connectionType, audioOnly)
        return candidate
    }


    /** Filter only an explicit, standard http-get, audio-only Sink capability. */
    internal fun shouldFilterBySink(sink: String?): Boolean {
        if (sink.isNullOrBlank()) return false
        val records = sink.split(',').map(String::trim).filter(String::isNotEmpty)
        val parsed = records.map { it.split(':', limit = 4) }
        // Unknown/vendor protocol forms and non-audio MIME types stay visible: capability was
        // not explicit enough to safely classify the renderer as audio-only.
        return parsed.isNotEmpty() && parsed.all {
            it.size >= 3 && it[0].equals("http-get", true) && it[2].startsWith("audio/", true)
        }
    }

    private inline fun <T> withRendererLock(device: DlnaDevice, block: () -> T): T {
        val lock = rendererLock(device.controlUrl)
        lock.lock()
        try { return block() }
        finally { lock.unlock() }
    }

    private fun soapUnlocked(device: DlnaDevice, action: String, args: String): String {
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"${device.serviceType}\">$args</u:$action></s:Body></s:Envelope>"
        return request(URL(device.controlUrl), body, "${device.serviceType}#$action")
    }

    private fun connectionSink(device: DlnaDevice): String? {
        val url = device.connectionManagerUrl ?: return null
        val type = device.connectionManagerType ?: return null
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:GetProtocolInfo xmlns:u=\"$type\"></u:GetProtocolInfo></s:Body></s:Envelope>"
        return runCatching { element(request(URL(url), body, "$type#GetProtocolInfo"), "Sink") }.getOrNull()
    }

    private fun request(url: URL, body: String?, soapAction: String? = null): String {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 4_000; readTimeout = 5_000; requestMethod = if (body == null) "GET" else "POST"
            instanceFollowRedirects = false
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\""); setRequestProperty("SOAPAction", "\"$soapAction\"") }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { it.readBytes().toString(StandardCharsets.UTF_8) }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("设备请求失败 ($code)${element(response, "errorDescription")?.let { ": $it" } ?: ""}")
            return response
        } finally { connection.disconnect() }
    }

    private fun element(xml: String, sought: String): String? = runCatching {
        val parser = Xml.newPullParser().apply { setInput(ByteArrayInputStream(xml.toByteArray(StandardCharsets.UTF_8)), "UTF-8") }
        var found = false
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name.substringAfter(':') == sought) { found = true; return@runCatching parser.nextText() }
            parser.next()
        }
        null
    }.getOrNull()

    private fun didl(title: String, uri: String, mime: String, coverUrl: String?) = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"><item id=\"0\" parentID=\"0\" restricted=\"1\"><dc:title>${escape(title)}</dc:title><upnp:class>object.item.videoItem</upnp:class>${coverUrl?.let { "<upnp:albumArtURI>${escape(it)}</upnp:albumArtURI>" }.orEmpty()}<res protocolInfo=\"http-get:*:$mime:*\">${escape(uri)}</res></item></DIDL-Lite>"
    private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
}
