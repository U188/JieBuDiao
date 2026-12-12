package com.iduanju.jiebudiao.ui.home

import com.iduanju.jiebudiao.data.SyncPrefKeys
import com.iduanju.jiebudiao.data.AppBackup
import com.iduanju.jiebudiao.data.shouldBackupPrefKey
import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

class FolderLockAuthTest {
    @Test fun hashVerifiesCorrectAndRejectsWrongPassword() {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val expected = FolderFallbackPassword.derive("correct1".toCharArray(), salt, 120000, "PBKDF2WithHmacSHA256")
        assertTrue(java.security.MessageDigest.isEqual(expected, FolderFallbackPassword.derive("correct1".toCharArray(), salt, 120000, "PBKDF2WithHmacSHA256")))
        assertFalse(java.security.MessageDigest.isEqual(expected, FolderFallbackPassword.derive("wrong123".toCharArray(), salt, 120000, "PBKDF2WithHmacSHA256")))
    }

    @Test fun saltsAreRandom() {
        val first = FolderFallbackPassword.create("secret1".toCharArray()).first
        val second = FolderFallbackPassword.create("secret1".toCharArray()).first
        assertFalse(first.contentEquals(second))
    }

    @Test fun guardHasIncreasingCooldownAndCapsAtThirtyMinutes() {
        var state = FolderFallbackPassword.Guard(0, 0, 0)
        repeat(4) { state = FolderFallbackPassword.nextGuard(state, 1000) }
        state = FolderFallbackPassword.nextGuard(state, 1000)
        assertEquals(61_000L, state.lockedUntil)
        state = FolderFallbackPassword.nextGuard(state.copy(lockedUntil = 0), 70_000)
        assertEquals(1, state.failures)
        repeat(4) { state = FolderFallbackPassword.nextGuard(state, 80_000) }
        assertEquals(380_000L, state.lockedUntil)
        state = state.copy(lockedUntil = 0)
        repeat(5) { state = FolderFallbackPassword.nextGuard(state, 400_000) }
        assertEquals(2_200_000L, state.lockedUntil)
        state = state.copy(lockedUntil = 0)
        repeat(5) { state = FolderFallbackPassword.nextGuard(state, 2_300_000) }
        assertEquals(3, state.level)
        assertEquals(4_100_000L, state.lockedUntil)
    }

    @Test fun passwordKeysRemainPortableAndGuardKeysAreDeviceLocal() {
        assertFalse(SyncPrefKeys.isDeviceLocal("idj", "stv.folderLock.pw.hash"))
        assertTrue(SyncPrefKeys.isDeviceLocal("idj", "stv.folderLock.guard.failCount"))
        assertTrue(AppBackup.shouldBackupPrefKey("idj", "stv.folderLock.pw.hash"))
        assertFalse(AppBackup.shouldBackupPrefKey("idj", "stv.folderLock.guard.failCount"))
    }
}
