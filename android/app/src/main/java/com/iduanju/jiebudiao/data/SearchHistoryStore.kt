package com.iduanju.jiebudiao.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray

internal class SearchHistoryStore(private val prefs: SharedPreferences, private val key: String, private val limit: Int = 20) {
    constructor(context: Context, key: String, limit: Int = 20) : this(context.getSharedPreferences("idj_search_history", Context.MODE_PRIVATE), key, limit)

    var entries by mutableStateOf(load())
        private set

    private fun load(): List<String> = runCatching {
        val rows = JSONArray(prefs.getString(key, null) ?: "[]")
        (0 until rows.length()).mapNotNull { rows.opt(it) as? String }
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(limit)
    }.getOrDefault(emptyList())

    fun add(query: String) {
        val term = query.trim()
        if (term.isEmpty()) return
        update((listOf(term) + entries.filterNot { it == term }).take(limit))
    }

    fun remove(query: String) = update(entries.filterNot { it == query.trim() })

    fun clear() = update(emptyList())

    private fun update(next: List<String>) {
        if (next == entries) return
        entries = next
        prefs.edit().putString(key, JSONArray(next).toString()).apply()
    }
}
