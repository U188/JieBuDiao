package com.iduanju.jiebudiao.plugin

import android.content.SharedPreferences
import com.iduanju.jiebudiao.core.plugin.PluginEndpoint
import com.iduanju.jiebudiao.core.plugin.PluginHost
import com.iduanju.jiebudiao.core.plugin.PluginManifest
import org.json.JSONObject
import java.io.File

/**
 * Per-plugin user settings declared in `manifest.settings` (text/select/secret), persisted in the
 * app prefs under `plugin_settings.<id>` as one JSON object of string values.
 *
 * Secret values live only in this store: [hostFor] passes them to [PluginHost] through its
 * `secrets` provider (the `@@secret:key@@` substitution path) and never puts a secret key into
 * the plain `settings` map, so `settings.all` in JS only ever sees the `@@secret:key@@` handle.
 * The `plugin_settings.` prefix is device-local (see SyncPrefKeys), so backups, restores and
 * three-way sync never carry these values off the device.
 */
class PluginSettingsStore(private val sp: SharedPreferences) {

    /** Stored values for [id]; missing or malformed JSON degrades to an empty map. */
    fun get(id: String): Map<String, String> {
        val raw = sp.getString(key(id), null) ?: return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            val out = LinkedHashMap<String, String>()
            for (k in o.keys()) {
                if (o.isNull(k)) continue
                out[k] = o.get(k).toString()
            }
            out
        }.getOrDefault(emptyMap())
    }

    /** Replaces all stored values for [id] with [values]. */
    fun setAll(id: String, values: Map<String, String>) {
        val o = JSONObject()
        for ((k, v) in values) o.put(k, v)
        sp.edit().putString(key(id), o.toString()).apply()
    }

    /** Drops stored keys that [allowedKeys] no longer declares (e.g. after a plugin update). */
    fun prune(id: String, allowedKeys: Set<String>) {
        val current = get(id)
        if (current.isEmpty()) return
        val kept = current.filterKeys { it in allowedKeys }
        if (kept.size == current.size) return
        if (kept.isEmpty()) remove(id) else setAll(id, kept)
    }

    /** Deletes every stored value for [id] (uninstall / clear-data path). */
    fun remove(id: String) {
        sp.edit().remove(key(id)).apply()
    }

    /**
     * Builds the [PluginHost] for [manifest] wired to this store: the plain settings map holds
     * only stored values for keys the manifest declares as non-secret, while secret values are
     * reachable solely through the host's secret substitution.
     */
    fun hostFor(
        manifest: PluginManifest,
        dir: File,
        extraDomains: List<String> = emptyList(),
        grantedEndpoints: Collection<String> = emptyList(),
        onEndpointPermissionRequired: ((PluginEndpoint) -> Boolean)? = null,
        log: (String) -> Unit = {},
    ): PluginHost {
        val stored = get(manifest.id)
        val nonSecretKeys = manifest.settings.filter { it.type != "secret" }.map { it.key }.toSet()
        return PluginHost(
            manifest,
            dir,
            settings = stored.filterKeys { it in nonSecretKeys },
            extraDomains = extraDomains,
            secrets = { stored[it] },
            log = log,
            grantedEndpoints = grantedEndpoints.toSet(),
            onEndpointPermissionRequired = onEndpointPermissionRequired,
        )
    }

    companion object {
        const val KEY_PREFIX = "plugin_settings."
        fun key(id: String) = KEY_PREFIX + id
    }
}

/** Removes [id] from [live] and closes it; returns false when no live instance exists. */
internal fun <T> invalidateLive(live: MutableMap<String, T>, id: String, close: (T) -> Unit): Boolean {
    val removed = live.remove(id) ?: return false
    runCatching { close(removed) }
    return true
}
