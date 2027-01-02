package com.iduanju.jiebudiao.ui.home

import android.content.Context
import android.util.Base64
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.iduanju.jiebudiao.ui.components.*
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal object FolderFallbackPassword {
    private const val SALT = "stv.folderLock.pw.salt"; private const val HASH = "stv.folderLock.pw.hash"
    private const val ITER = "stv.folderLock.pw.iter"; private const val ALGO = "stv.folderLock.pw.algo"
    private const val FAIL = "stv.folderLock.guard.failCount"; private const val UNTIL = "stv.folderLock.guard.lockedUntil"; private const val LEVEL = "stv.folderLock.guard.level"
    data class Guard(val failures: Int, val level: Int, val lockedUntil: Long)
    fun nextGuard(current: Guard, now: Long): Guard {
        if (current.lockedUntil > now) return current
        val count = current.failures + 1
        if (count < 5) return current.copy(failures = count, lockedUntil = 0)
        val level = (current.level + 1).coerceAtMost(3)
        val cooldown = listOf(60_000L, 300_000L, 1_800_000L)[level - 1]
        return Guard(0, level, now + cooldown)
    }
    fun isSet(context: Context) = context.getSharedPreferences("idj", 0).contains(HASH)
    fun derive(password: CharArray, salt: ByteArray, iterations: Int, algorithm: String): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try { SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    fun create(password: CharArray, random: SecureRandom = SecureRandom()): Pair<ByteArray, ByteArray> {
        val (salt, hash, _) = createWithAlgorithm(password, random)
        return salt to hash
    }
    private fun createWithAlgorithm(password: CharArray, random: SecureRandom): Triple<ByteArray, ByteArray, String> {
        val salt = ByteArray(16).also(random::nextBytes)
        val preferred = if (android.os.Build.VERSION.SDK_INT >= 26) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
        return try { Triple(salt, derive(password, salt, 120000, preferred), preferred) }
        catch (_: Exception) { Triple(salt, derive(password, salt, 120000, "PBKDF2WithHmacSHA1"), "PBKDF2WithHmacSHA1") }
    }
    fun save(context: Context, password: CharArray) {
        val (salt, hash, algorithm) = createWithAlgorithm(password, SecureRandom())
        context.getSharedPreferences("idj", 0).edit().putString(SALT, Base64.encodeToString(salt, Base64.NO_WRAP)).putString(HASH, Base64.encodeToString(hash, Base64.NO_WRAP)).putInt(ITER, 120000).putString(ALGO, algorithm).apply()
    }
    fun verify(context: Context, password: CharArray): Boolean {
        val sp = context.getSharedPreferences("idj", 0)
        return try {
            val salt = Base64.decode(sp.getString(SALT, null), Base64.NO_WRAP); val expected = Base64.decode(sp.getString(HASH, null), Base64.NO_WRAP)
            val algo = sp.getString(ALGO, "PBKDF2WithHmacSHA1")!!
            MessageDigest.isEqual(expected, derive(password, salt, sp.getInt(ITER, 120000).coerceIn(1, 2_000_000), algo))
        } catch (_: Exception) { false }
    }
    fun guard(context: Context, now: Long = System.currentTimeMillis()): Guard = context.getSharedPreferences("idj", 0).let { Guard(it.getInt(FAIL, 0), it.getInt(LEVEL, 0), it.getLong(UNTIL, 0L)).let { g -> if (g.lockedUntil <= now) g.copy(lockedUntil = 0) else g } }
    fun failed(context: Context, now: Long = System.currentTimeMillis()): Guard {
        val sp = context.getSharedPreferences("idj", 0)
        return nextGuard(Guard(sp.getInt(FAIL, 0), sp.getInt(LEVEL, 0), sp.getLong(UNTIL, 0L)), now).also {
            sp.edit().putInt(FAIL, it.failures).putInt(LEVEL, it.level).putLong(UNTIL, it.lockedUntil).apply()
        }
    }
    fun succeeded(context: Context) { context.getSharedPreferences("idj", 0).edit().remove(FAIL).remove(UNTIL).remove(LEVEL).apply() }
}

@Composable
internal fun FolderFallbackPasswordDialog(context: Context, setup: Boolean, onDismiss: () -> Unit, onSuccess: () -> Unit) {
    val c = IdjThemeColors; val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf("") }; var second by remember { mutableStateOf("") }; var old by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }; var message by remember { mutableStateOf("") }; var guard by remember { mutableStateOf(FolderFallbackPassword.guard(context)) }; var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    VisibleEffect(guard.lockedUntil) {
        while (guard.lockedUntil > 0) {
            now = System.currentTimeMillis()
            if (guard.lockedUntil <= now) {
                guard = FolderFallbackPassword.guard(context, now)
                message = ""
                break
            }
            delay(minOf(1000L, guard.lockedUntil - now))
        }
    }
    GlassDialog(onDismiss, title = if (setup) "设置兜底密码" else "验证兜底密码") {
        Text(if (setup) "全局密码，对所有已锁文件夹生效。请牢记，忘记无法找回。" else "输入兜底密码", color = c.secondary)
        val passwordKeyboard = KeyboardOptions(keyboardType = KeyboardType.Password)
        if (setup && FolderFallbackPassword.isSet(context)) GlassTextField(old, { old = it.take(32) }, placeholder = "原兜底密码",
            enabled = !busy, secure = true, keyboardOptions = passwordKeyboard)
        GlassTextField(first, { first = it.take(32) }, placeholder = if (setup) "新密码（至少 6 位字母或数字）" else "密码",
            enabled = !busy, secure = true, keyboardOptions = passwordKeyboard)
        if (setup) GlassTextField(second, { second = it.take(32) }, placeholder = "再次输入新密码",
            enabled = !busy, secure = true, keyboardOptions = passwordKeyboard)
        if (guard.lockedUntil > now) message = "请等待 ${((guard.lockedUntil - now + 999) / 1000)} 秒后重试"
        if (message.isNotEmpty()) Text(message, color = c.danger)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton("取消", Modifier.weight(1f), ButtonTone.Glass) { onDismiss() }
            GlassButton(if (busy) "处理中…" else if (setup) "保存" else "验证", Modifier.weight(1f), ButtonTone.Tinted, enabled = !busy && guard.lockedUntil <= now) {
                message = ""; busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        if (setup && FolderFallbackPassword.isSet(context)) FolderFallbackPassword.verify(context, old.toCharArray())
                        else if (!setup) FolderFallbackPassword.verify(context, first.toCharArray()) else true
                    }
                    if (!ok) { guard = FolderFallbackPassword.failed(context); message = "原密码错误" }
                    else if (setup && (first.length < 6 || !first.all { it.isLetterOrDigit() } || first != second)) message = "密码需为 6–32 位字母或数字，且两次一致"
                    else {
                        if (setup) withContext(Dispatchers.IO) { FolderFallbackPassword.save(context, first.toCharArray()) }
                        FolderFallbackPassword.succeeded(context); onSuccess()
                    }
                    busy = false
                }
            }
        }
    }
}
