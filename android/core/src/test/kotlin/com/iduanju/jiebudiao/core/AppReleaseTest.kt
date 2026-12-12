package com.iduanju.jiebudiao.core

import com.iduanju.jiebudiao.core.update.AppRelease
import org.junit.Assert.*
import org.junit.Test

class AppReleaseTest {
    @Test fun usesJieBuDiaoReleaseRepository() {
        assertEquals("U188/iDuanJu", AppRelease.REPO)
    }

    private fun rel(tag: String, apk: Boolean = true, draft: Boolean = false, prerelease: Boolean = false) = """{"tag_name":"$tag","name":"n $tag","draft":$draft,"prerelease":$prerelease,
        "body":"### 修复\n- **a**\n\n### 校验\n```\nSHA256 x\n```","html_url":"https://github.com/x/$tag",
        "assets":[${if (apk) """{"name":"iDuanJu-$tag.apk","size":123,"digest":"sha256:ABCD","browser_download_url":"https://dl/$tag.apk"}""" else """{"name":"x.ipa"}"""}]}"""

    @Test fun parseAndCompare() {
        assertEquals(listOf(1, 5, 4), AppRelease.parseVersion("v1.5.4-android"))
        assertEquals(listOf(1, 5, 3), AppRelease.parseVersion("1.5.3-android"))
        assertNull(AppRelease.parseVersion("android-1"))
        assertTrue(AppRelease.compare(listOf(1, 5, 10), listOf(1, 5, 9)) > 0)
        assertEquals(0, AppRelease.compare(listOf(1, 5), listOf(1, 5, 0)))
        assertTrue(AppRelease.compare(listOf(1, 6), listOf(1, 5, 9)) > 0)
    }

    @Test fun betaSuffixParticipatesInComparison() {
        assertEquals(listOf(1, 5, -1, 15), AppRelease.parseVersion("v1.5b15-novel-ui"))
        assertEquals(listOf(1, 5, -1, 16), AppRelease.parseVersion("v1.5b16-novel-ui"))
        // Successive betas must not compare equal (previously both parsed to [1, 5]).
        assertTrue(AppRelease.compare(AppRelease.parseVersion("v1.5b16")!!, AppRelease.parseVersion("v1.5b15")!!) > 0)
        // A beta sorts below the release of the same base version, above the previous release.
        assertTrue(AppRelease.compare(AppRelease.parseVersion("v1.5b99")!!, AppRelease.parseVersion("v1.5")!!) < 0)
        assertTrue(AppRelease.compare(AppRelease.parseVersion("v1.5.1b2")!!, AppRelease.parseVersion("v1.5.1")!!) < 0)
        assertTrue(AppRelease.compare(AppRelease.parseVersion("v1.5.1b2")!!, AppRelease.parseVersion("v1.5")!!) > 0)
        assertTrue(AppRelease.isBetaTag("v1.5b15-novel-ui"))
        assertFalse(AppRelease.isBetaTag("v1.0.26-release"))
        assertFalse(AppRelease.isBetaTag("v1.5.4-android"))
    }

    @Test fun betaVersionNameRendersSuffix() {
        val r = AppRelease("v1.5b15-novel-ui", AppRelease.parseVersion("v1.5b15-novel-ui")!!,
            "n", "", "https://dl/x.apk", "x.apk", 1, null, "https://github.com/x")
        assertEquals("1.5b15", r.versionName)
    }

    @Test fun prereleaseAndBetaAreNotOfferedAsStableUpdate() {
        // Even a beta published with prerelease=false (the old workflow forced it)
        // must not be offered to all users; neither must a flagged prerelease.
        val json = "[" + listOf(rel("v1.6.0-release", prerelease = true), rel("v1.5b16-novel-ui"),
            rel("v1.0.26-release")).joinToString(",") + "]"
        assertEquals("v1.0.26-release", AppRelease.newestAndroid(json)!!.tag)
        val onlyBeta = "[" + listOf(rel("v1.5b16-novel-ui"), rel("v1.6.0-release", prerelease = true)).joinToString(",") + "]"
        assertNull(AppRelease.newestAndroid(onlyBeta))
    }

    @Test fun picksNewestAndroidWithApk() {
        val json = "[" + listOf(rel("v1.5b3-45d3971"), rel("v1.5.3-android"), rel("v1.5.10-android", apk = false),
            rel("v1.6.0-android", draft = true), rel("v1.5.4-android"), rel("v1.5.2-android")).joinToString(",") + "]"
        val r = AppRelease.newestAndroid(json)!!
        assertEquals("v1.5.4-android", r.tag)
        assertEquals("1.5.4", r.versionName)
        assertEquals("https://dl/v1.5.4-android.apk", r.apkUrl)
        assertEquals("abcd", r.sha256)
        assertEquals("修复\n- a", AppRelease.plainNotes(r.notes))
    }

    @Test fun picksUnifiedReleaseTagAboveLegacyAndroid() {
        val json = "[" + listOf(rel("v1.0.25-release-android"), rel("v1.0.28-release", apk = false),
            rel("v1.0.27-release", draft = true), rel("v1.0.26-release")).joinToString(",") + "]"
        val r = AppRelease.newestAndroid(json)!!
        assertEquals("v1.0.26-release", r.tag)
        assertEquals("1.0.26", r.versionName)
        assertEquals("https://dl/v1.0.26-release.apk", r.apkUrl)
    }

    @Test fun picksUnifiedMultiPlatformReleaseWithApk() {
        val unified = """{"tag_name":"v1.0.21-release","name":"i短剧 1.0.21","draft":false,"prerelease":false,
            "body":"统一发版","html_url":"https://github.com/x/v1.0.21-release",
            "assets":[{"name":"iDuanJu-1.0.21.ipa","size":456,"browser_download_url":"https://dl/1.0.21.ipa"},
                      {"name":"iDuanJu-1.0.21-release-android.apk","size":789,"digest":"sha256:BEEF","browser_download_url":"https://dl/1.0.21.apk"}]}"""
        val iosOnly = rel("v1.0.22-ios", apk = false)
        val json = "[" + listOf(rel("v1.0.20-release-android"), unified, iosOnly).joinToString(",") + "]"
        val r = AppRelease.newestAndroid(json)!!
        assertEquals("v1.0.21-release", r.tag)
        assertEquals("1.0.21", r.versionName)
        assertEquals("https://dl/1.0.21.apk", r.apkUrl)
        assertEquals("beef", r.sha256)

        val all = AppRelease.allAndroid(json)
        assertEquals(listOf("v1.0.21-release", "v1.0.20-release-android"), all.map { it.tag })
    }

    @Test fun noneWhenEmpty() { assertNull(AppRelease.newestAndroid("[]")) }

    @Test fun autoCheckRespectsToggleAndInterval() {
        val interval = 6 * 60 * 60 * 1000L
        assertFalse(AppRelease.shouldAutoCheck(autoCheckEnabled = false, lastCheckMs = 0L, nowMs = interval * 2, intervalMs = interval))
        assertFalse(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 10_000L, nowMs = 10_000L + interval - 1, intervalMs = interval))
        assertTrue(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 0L, nowMs = interval, intervalMs = interval))
        assertTrue(AppRelease.shouldAutoCheck(autoCheckEnabled = true, lastCheckMs = 10_000L, nowMs = 10_000L + interval, intervalMs = interval))
    }
}
