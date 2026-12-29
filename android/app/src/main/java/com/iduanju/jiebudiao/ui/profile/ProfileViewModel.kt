package com.iduanju.jiebudiao.ui.profile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Runs [ProfileScreen] actions (backup/restore, update check, account sync/logout, maintenance rows) in
 * [viewModelScope] so a rotation never cancels a half-written backup. Work must only capture the
 * application context, never the Activity.
 */
class ProfileViewModel : ViewModel() {
    var backupBusy by mutableStateOf(false)
    val scope: CoroutineScope get() = viewModelScope
    var maintenanceBusy by mutableStateOf(false)
        private set

    fun maintain(work: suspend () -> String, onDone: (String) -> Unit) {
        if (maintenanceBusy) return
        maintenanceBusy = true
        viewModelScope.launch {
            val message = try {
                work()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                error.message ?: "操作失败"
            } finally {
                maintenanceBusy = false
            }
            onDone(message)
        }
    }
}
