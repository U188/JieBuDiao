package com.iduanju.jiebudiao.music

import android.util.Base64
import com.iduanju.jiebudiao.core.plugin.PluginHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.InputStream
import java.util.Locale

internal val musicScriptWrites = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

internal fun InputStream.readMusicImport(limitMiB: Int): String {
    val limit = limitMiB shl 20
    val bytes = PluginHost.readCapped(this, limit + 1)
    require(bytes.size <= limit) { "文件过大（上限 $limitMiB MB）" }
    return bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
}

internal fun decodeText(text: String, enc: String): ByteArray = when (enc.lowercase(Locale.ROOT)) {
    "hex" -> text.chunked(2).mapNotNull { it.toIntOrNull(16)?.toByte() }.toByteArray()
    "base64" -> Base64.decode(text, Base64.DEFAULT)
    "latin1", "binary" -> text.toByteArray(Charsets.ISO_8859_1)
    else -> text.toByteArray(Charsets.UTF_8)
}

internal fun encodeBytes(bytes: ByteArray, enc: String): String = when (enc.lowercase(Locale.ROOT)) {
    "hex" -> bytes.joinToString("") { "%02x".format(it) }
    "base64" -> Base64.encodeToString(bytes, Base64.NO_WRAP)
    "latin1", "binary" -> String(bytes, Charsets.ISO_8859_1)
    else -> String(bytes, Charsets.UTF_8)
}
