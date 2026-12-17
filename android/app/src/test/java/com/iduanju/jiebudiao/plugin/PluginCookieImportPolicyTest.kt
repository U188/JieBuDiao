package com.iduanju.jiebudiao.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray

class PluginCookieImportPolicyTest {
    @Test fun sharedWebViewCookiesCannotBeImportedWithoutAnIsolatedProfile() {
        var importCount = 0
        val imported = PluginCookieImportPolicy.importSharedWebViewCookies { importCount++ }
        assertFalse(imported)
        assertEquals(0, importCount)
    }

    @Test fun hostOnlyCookieImportsStillRequireDeclaredCookieDomain() {
        val rules = listOf("*.example.com")
        assertTrue(PluginCookieImportPolicy.allowsHostCookie(rules, "www.example.com"))
        assertFalse(PluginCookieImportPolicy.allowsHostCookie(rules, "example.net"))
        assertFalse(PluginCookieImportPolicy.allowsHostCookie(rules, ""))
    }

    @Test fun profileCookieProbeMustUseAuthorizedHttpsOrigin() {
        val rules = listOf("*.example.com")
        assertTrue(PluginCookieImportPolicy.allowsProfileCookieUrl(rules, "https://login.example.com/"))
        assertFalse(PluginCookieImportPolicy.allowsProfileCookieUrl(rules, "http://login.example.com/"))
        assertFalse(PluginCookieImportPolicy.allowsProfileCookieUrl(rules, "https://attacker.test/"))
        assertFalse(PluginCookieImportPolicy.allowsProfileCookieUrl(rules, "javascript:alert(1)"))
    }

    @Test fun loginUrlMayBeHttpOrHttpsAndNeedNotBeInCookieRules() {
        assertTrue(PluginCookieImportPolicy.isValidLoginUrl("https://auth.provider.test/login"))
        assertTrue(PluginCookieImportPolicy.isValidLoginUrl("http://legacy.provider.test/login"))
        assertFalse(PluginCookieImportPolicy.isValidLoginUrl("javascript:alert(1)"))
        assertFalse(PluginCookieImportPolicy.isValidLoginUrl("https://user:pass@auth.provider.test/login"))
        assertFalse(PluginCookieImportPolicy.allowsProfileCookieUrl(emptyList(), "https://auth.provider.test/"))
    }

    @Test fun profileCookieRulesFallBackToHttpDomainsAndMergeExtras() {
        assertEquals(
            listOf("*.http.example", "extra.example"),
            PluginCookieImportPolicy.cookieAuthorizationRules(emptyList(), listOf("*.http.example"), listOf("extra.example")),
        )
        assertEquals(
            listOf("cookie.example", "extra.example"),
            PluginCookieImportPolicy.cookieAuthorizationRules(listOf("cookie.example"), listOf("ignored.example"), listOf("extra.example")),
        )
    }

    @Test fun loginNavigationAllowsDeclaredOriginsAndBlocksUnrelatedHostsAndSchemes() {
        val rules = listOf("*.example.com")
        assertTrue(PluginCookieImportPolicy.allowsLoginNavigation(rules, "https://login.example.com/", "https://auth.example.com/callback"))
        assertTrue(PluginCookieImportPolicy.allowsLoginNavigation(emptyList(), "https://login.example.com/", "https://login.example.com/next"))
        assertFalse(PluginCookieImportPolicy.allowsLoginNavigation(rules, "https://login.example.com/", "https://attacker.test/"))
        assertFalse(PluginCookieImportPolicy.allowsLoginNavigation(rules, "https://login.example.com/", "javascript:alert(1)"))
        assertFalse(PluginCookieImportPolicy.allowsLoginNavigation(rules, "file:///tmp/login", "https://login.example.com/"))
    }

    @Test fun domainlessCookieEditorEntriesUseAuthorizedFallbackHost() {
        val input = JSONArray().put(cookie("session", "abc"))
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = input,
            fallbackHost = "login.example.com",
            allowsDomain = { false },
        )

        assertEquals(1, filtered.length())
        assertEquals("login.example.com", filtered.getJSONObject(0).getString("domain"))
    }

    @Test fun mixedCookieEditorEntriesBindDomainlessAndFilterUnauthorizedDomains() {
        val input = JSONArray()
            .put(cookie("session", "abc"))
            .put(cookie("account", "xyz").put("domain", ".example.com"))
            .put(cookie("other", "nope").put("domain", ".attacker.test"))
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = input,
            fallbackHost = "login.example.com",
            allowsDomain = { PluginCookieImportPolicy.allowsHostCookie(listOf("*.example.com"), it) },
            allowsWildcardDomain = { PluginCookieImportPolicy.allowsHostCookie(listOf("*.example.com"), it) },
        )

        assertEquals(2, filtered.length())
        assertEquals("login.example.com", filtered.getJSONObject(0).getString("domain"))
        assertEquals(".example.com", filtered.getJSONObject(1).getString("domain"))
    }

    @Test fun exactCookieDomainDoesNotBecomeSubdomainDomainCookie() {
        val input = JSONArray().put(cookie("session", "abc").put("domain", ".example.com"))
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = input,
            fallbackHost = "example.com",
            allowsDomain = { it.trimStart('.') == "example.com" },
            allowsWildcardDomain = { false },
        )
        assertEquals(0, filtered.length())
    }

    @Test fun expirationSecondsAreConvertedToMilliseconds() {
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = JSONArray().put(cookie("session", "abc").put("expirationDate", 1_700_000_001)),
            fallbackHost = "login.example.com",
            allowsDomain = { false },
            nowMs = 1_700_000_000_000,
        )

        assertEquals(1_700_000_001_000L, filtered.getJSONObject(0).getLong("expiresMs"))
    }

    @Test fun expirationMillisecondsAreRetained() {
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = JSONArray().put(cookie("session", "abc").put("expires", 1_700_000_001_000L)),
            fallbackHost = "login.example.com",
            allowsDomain = { false },
            nowMs = 1_700_000_000_000,
        )

        assertEquals(1_700_000_001_000L, filtered.getJSONObject(0).getLong("expiresMs"))
    }

    @Test fun expiredNullAndNonNumericExpiriesAreSkipped() {
        val input = JSONArray()
            .put(cookie("expired", "a").put("expirationDate", 1_700_000_000))
            .put(cookie("null", "b").put("expires", org.json.JSONObject.NULL))
            .put(cookie("invalid", "c").put("expirationDate", "later"))
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = input,
            fallbackHost = "login.example.com",
            allowsDomain = { false },
            nowMs = 1_700_000_000_000,
        )

        assertEquals(0, filtered.length())
    }

    @Test fun expirationAtLongOverflowBoundaryIsSkipped() {
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = JSONArray().put(cookie("session", "abc").put("expires", 9_223_372_036_854_775_808.0)),
            fallbackHost = "login.example.com",
            allowsDomain = { false },
            nowMs = 1_700_000_000_000,
        )

        assertEquals(0, filtered.length())
    }

    @Test fun absentExpiryRemainsAbsent() {
        val filtered = PluginCookieImportPolicy.filterCookieEditorCookies(
            input = JSONArray().put(cookie("session", "abc")),
            fallbackHost = "login.example.com",
            allowsDomain = { false },
            nowMs = 1_700_000_000_000,
        )

        assertFalse(filtered.getJSONObject(0).has("expiresMs"))
    }

    private fun cookie(name: String, value: String) =
        org.json.JSONObject().put("name", name).put("value", value)
}
