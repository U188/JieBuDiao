package com.iduanju.jiebudiao.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.iduanju.jiebudiao.core.huangguo.HuangguoClient
import com.iduanju.jiebudiao.core.util.Bytes
import com.iduanju.jiebudiao.core.util.ContentFilter

class ContentFilterStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("idj", Context.MODE_PRIVATE)

    var cjk by mutableStateOf(read(KEY_CJK))
        private set
    var latin by mutableStateOf(read(KEY_LATIN))
        private set
    var nonConsent by mutableStateOf(read(KEY_NON_CONSENT))
        private set
    var updatedAtMs: Long = sp.getLong(KEY_UPDATED_AT, 0L)
        private set

    /** 把已保存的词表推入 core 的过滤器；启动时与每次保存后调用。 */
    fun apply() {
        ContentFilter.update(cjk, latin)
        HuangguoClient.nonConsent = nonConsent
    }

    fun save(cjk: List<String>, latin: List<String>, nonConsent: List<String>, stampMs: Long? = null) {
        val c = ContentFilter.normalize(cjk)
        val l = ContentFilter.normalize(latin)
        val n = ContentFilter.normalize(nonConsent)
        val ts = stampMs ?: maxOf(System.currentTimeMillis(), updatedAtMs + 1L)
        this.cjk = c
        this.latin = l
        this.nonConsent = n
        this.updatedAtMs = ts
        sp.edit()
            .putString(KEY_CJK, ContentFilter.encode(c))
            .putString(KEY_LATIN, ContentFilter.encode(l))
            .putString(KEY_NON_CONSENT, ContentFilter.encode(n))
            .putLong(KEY_UPDATED_AT, ts)
            .apply()
        apply()
    }

    fun reloadFromPrefs() {
        cjk = read(KEY_CJK)
        latin = read(KEY_LATIN)
        nonConsent = read(KEY_NON_CONSENT)
        updatedAtMs = sp.getLong(KEY_UPDATED_AT, 0L)
        apply()
    }

    fun mergeFromSync(cjk: List<String>, latin: List<String>, nonConsent: List<String>, incTs: Long) {
        if (incTs <= 0L || incTs < updatedAtMs) return
        save(withoutLegacyDefaults(cjk), withoutLegacyDefaults(latin), withoutLegacyDefaults(nonConsent), stampMs = incTs)
    }

    private fun read(key: String): List<String> {
        val raw = sp.getString(key, null) ?: return emptyList()
        return withoutLegacyDefaults(ContentFilter.parse(raw))
    }

    private fun withoutLegacyDefaults(words: List<String>): List<String> {
        if (words.isEmpty()) return words
        val digest = Bytes.sha256(ContentFilter.encode(words).toByteArray())
        return if (digest.toHexString() in legacyDefaultDigests) emptyList() else words
    }

    private companion object {
        val legacyDefaultDigests = setOf(
            "cdd26c515b639de17f28fedb07d9c3579222761a0f1be2c7841ec2d9be67d441",
            "931b3ed6ff7f050d4b21933e12af2711ca025e308d99e43245ace443ea255e54",
            "127e4f412741ad84f9df2335ff2ecb36e22383231eaf96ca0127c3becddc7019",
        )
        const val KEY_CJK = "stv.contentFilter.cjk"
        const val KEY_LATIN = "stv.contentFilter.latin"
        const val KEY_NON_CONSENT = "stv.contentFilter.nonConsent"
        const val KEY_UPDATED_AT = "stv.contentFilter.updatedAt"
    }
}
