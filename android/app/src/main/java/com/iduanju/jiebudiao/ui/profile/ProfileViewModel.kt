package com.iduanju.jiebudiao.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iduanju.jiebudiao.data.WallpaperPhoto
import com.iduanju.jiebudiao.ui.components.GlassToast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal class ProfileViewModel : ViewModel() {
    var operation by mutableStateOf<String?>(null)
        private set
    var restoreError by mutableStateOf<String?>(null)
    val wallpaperDraft = mutableStateOf<WallpaperPhoto?>(null)

    fun perform(label: String, restoring: Boolean = false, work: suspend () -> String?) {
        if (operation != null) return
        operation = label
        viewModelScope.launch {
            try {
                work()?.let { GlassToast.show(it, long = true) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = error.message ?: "操作失败"
                if (restoring) restoreError = message else GlassToast.show("${label}失败：$message", long = true)
            } finally {
                operation = null
            }
        }
    }
}
