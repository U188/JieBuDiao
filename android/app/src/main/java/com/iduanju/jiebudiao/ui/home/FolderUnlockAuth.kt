package com.iduanju.jiebudiao.ui.home

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.hardware.fingerprint.FingerprintManager
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

internal object FolderUnlockAuth {
    enum class Preflight { BIOMETRIC, DEVICE_CREDENTIAL, FALLBACK_PASSWORD, NONE }
    enum class Result { Success, Cancelled, FallbackToPassword, Failed }
    private val mainHandler = Handler(Looper.getMainLooper())

    fun preflight(activity: Activity, hasPassword: Boolean): Preflight {
        val secure = (activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) it.isDeviceSecure else it.isKeyguardSecure
        } == true
        if (hasEnrolledBiometrics(activity)) return Preflight.BIOMETRIC
        if (secure) return Preflight.DEVICE_CREDENTIAL
        return if (hasPassword) Preflight.FALLBACK_PASSWORD else Preflight.NONE
    }

    fun authenticate(activity: Activity, folderName: String, launchLegacy: (Intent) -> Unit, onResult: (Result) -> Unit): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { authenticate(activity, folderName, launchLegacy, onResult) }; return true
        }
        if (activity.isFinishing || activity.isDestroyed) return false
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P && !hasEnrolledBiometrics(activity) || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            val keyguard = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val intent = try { @Suppress("DEPRECATION") keyguard?.createConfirmDeviceCredentialIntent("解锁私密文件夹", "验证身份以打开「$folderName」") } catch (_: Exception) { null }
            if (intent == null) { onResult(Result.FallbackToPassword); return true }
            return try { launchLegacy(intent); true } catch (_: Exception) { onResult(Result.FallbackToPassword); true }
        }
        return try {
            val completed = AtomicBoolean(false)
            var failures = 0
            val signal = CancellationSignal()
            val executor = Executor { mainHandler.post(it) }
            val prompt = BiometricPrompt.Builder(activity).setTitle("解锁私密文件夹")
                .setSubtitle("验证身份以打开「$folderName」")
                .apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setAllowedAuthenticators(
                        android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) { @Suppress("DEPRECATION") setDeviceCredentialAllowed(true) }
                    else setNegativeButton("使用兜底密码", executor) { _, _ -> if (completed.compareAndSet(false, true)) onResult(Result.FallbackToPassword) }
                }.build()
            prompt.authenticate(signal, executor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (completed.compareAndSet(false, true)) onResult(if (!activity.isFinishing && !activity.isDestroyed) Result.Success else Result.Cancelled)
                }
                override fun onAuthenticationFailed() {
                    if (++failures >= 2 && completed.compareAndSet(false, true)) {
                        signal.cancel(); onResult(Result.FallbackToPassword)
                    }
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P && errorCode == 13) return
                    if (completed.compareAndSet(false, true)) onResult(if (errorCode in setOf(1, 7, 9, 11, 13)) Result.FallbackToPassword else Result.Cancelled)
                }
            }); true
        } catch (_: Exception) { false }
    }

    private fun hasEnrolledBiometrics(activity: Activity): Boolean = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> activity.getSystemService(android.hardware.biometrics.BiometricManager::class.java)?.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> activity.getSystemService(android.hardware.biometrics.BiometricManager::class.java)?.canAuthenticate() == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> { @Suppress("DEPRECATION") val m = activity.getSystemService(Context.FINGERPRINT_SERVICE) as? FingerprintManager; m?.isHardwareDetected == true && m.hasEnrolledFingerprints() }
        else -> false
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) { is Activity -> this; is android.content.ContextWrapper -> baseContext?.findActivity(); else -> null }
