package com.iduanju.jiebudiao.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/** Alternative-source lookup for the now-playing overlay; runs in viewModelScope, latest request wins. */
internal class MusicAltsViewModel : androidx.lifecycle.ViewModel() {
    var alts by mutableStateOf<List<MusicAlternative>>(emptyList()); private set
    var loadingAlts by mutableStateOf(false); private set
    private var job: kotlinx.coroutines.Job? = null
    private var gen = 0

    fun clear() {
        gen++
        job?.cancel()
        job = null
        alts = emptyList()
        loadingAlts = false
    }

    fun load(fetch: suspend () -> List<MusicAlternative>) {
        job?.cancel()
        val g = ++gen
        loadingAlts = true
        job = viewModelScope.launch {
            try { val r = fetch(); if (g == gen) alts = r }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { if (g == gen) alts = emptyList() }
            finally { if (g == gen) loadingAlts = false }
        }
    }
}
