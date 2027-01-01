package com.iduanju.jiebudiao.data

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.iduanju.jiebudiao.ui.theme.SkinDefinition
import com.iduanju.jiebudiao.ui.theme.SkinRegistry
import com.iduanju.jiebudiao.ui.theme.parseSkinDefinition
import okio.buffer
import okio.source
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipFile

private const val MAX_PACKAGE_BYTES = 1024L * 1024
private const val MAX_JSON_BYTES = 512L * 1024

internal fun InputStream.readSkinBytes(limit: Long = MAX_PACKAGE_BYTES): ByteArray = source().buffer().use { input ->
    require(!input.request(limit + 1)) { "皮肤包过大，压缩包限 1 MB，解压后限 512 KB" }
    input.readByteArray()
}

internal fun SkinRegistry.readPackage(file: File): SkinDefinition {
    require(file.length() <= MAX_PACKAGE_BYTES) { "皮肤包超过 1 MB" }
    val (manifest, skin) = try {
        ZipFile(file).use { zip ->
            require(zip.size() == 2) { "包内只能有 manifest.json 和 skin.json" }
            var remaining = MAX_JSON_BYTES
            fun read(name: String): JSONObject {
                val entry = requireNotNull(zip.getEntry(name)?.takeIf { it.name == name }) { "包根目录缺少 $name" }
                val bytes = zip.getInputStream(entry).readSkinBytes(remaining)
                remaining -= bytes.size
                require(entry.size == bytes.size.toLong() && entry.crc == CRC32().apply { update(bytes) }.value) {
                    "$name 已损坏"
                }
                return decodeObject(name, bytes)
            }
            read("manifest.json") to read("skin.json")
        }
    } catch (error: IOException) {
        throw IllegalArgumentException("无法读取皮肤包，请检查 ZIP 是否完整", error)
    }
    require(manifest.opt("formatVersion") == 1) { "manifest.json.formatVersion: 仅支持版本 1" }
    manifest.onlyFields("manifest.json", "formatVersion", "id", "name", "author", "description", "version")
    skin.onlyFields("skin.json", "glass", "light", "dark")
    skin.optJSONObject("glass")?.onlyFields("glass", "liquid", "strength")
    for (mode in listOf("light", "dark")) {
        require(skin.optJSONObject(mode)?.optJSONObject("scopes")?.has("legacy") != true) {
            "$mode.scopes.legacy: 仅供内置皮肤使用"
        }
    }
    for (field in listOf("id", "name", "author", "description", "version")) skin.put(field, manifest.opt(field))
    val definition = parseSkinDefinition(skin, "manifest.json")
    require(definitions.none { it.id == definition.id }) { "不能覆盖内置皮肤 ${definition.id}" }
    return definition
}

private fun JSONObject.onlyFields(path: String, vararg allowed: String) {
    for (key in keys()) require(key in allowed) { "$path.$key: 不支持此字段" }
}

private fun decodeObject(name: String, bytes: ByteArray): JSONObject = try {
    JsonReader(bytes.decodeToString(throwOnInvalidSequence = true).reader()).use { reader ->
        reader.strictness = Strictness.STRICT
        val result = reader.readFields(1)
        require(reader.peek() == JsonToken.END_DOCUMENT) { "$name: 多余的内容" }
        result
    }
} catch (error: IOException) {
    throw IllegalArgumentException("$name: 请使用 UTF-8 和标准 JSON", error)
}

private fun JsonReader.readFields(depth: Int): JSONObject {
    require(depth <= 4 && peek() == JsonToken.BEGIN_OBJECT) { "$path: 无效的皮肤结构" }
    val fields = JSONObject()
    beginObject()
    while (hasNext()) {
        val key = nextName()
        require(!fields.has(key)) { "$path: 字段重复" }
        val value = when (peek()) {
            JsonToken.BEGIN_OBJECT -> readFields(depth + 1)
            JsonToken.BOOLEAN -> nextBoolean()
            JsonToken.STRING -> nextString()
            JsonToken.NUMBER -> nextString().let { it.toIntOrNull() ?: it.toDouble() }
            else -> throw IllegalArgumentException("$path: 无效的字段值")
        }
        fields.put(key, value)
    }
    endObject()
    return fields
}
