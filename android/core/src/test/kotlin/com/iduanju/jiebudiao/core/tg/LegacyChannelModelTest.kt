package com.iduanju.jiebudiao.core.tg

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LegacyChannelModelTest {
    @Test
    fun channelLegacyJsonRoundTripPreservesArchiveFields() {
        val json = JSONObject("""{
            "username":"Legacy_Channel","title":"旧频道","avatar":"https://example.com/avatar.jpg",
            "subscribers":"12.3K","about":"归档说明\n第二行","isAdult":true,"addedAt":1700000000123,
            "previewUnavailable":"预览不可用","adBlock":false
        }""")
        val channel = TGChannel.fromJSON(json)

        assertEquals(TGChannel(
            username = "Legacy_Channel", title = "旧频道", avatar = "https://example.com/avatar.jpg",
            subscribers = "12.3K", about = "归档说明\n第二行", isAdult = true, addedAt = 1700000000123L,
            previewUnavailable = "预览不可用", adBlock = false,
        ), channel)
        val exported = JSONObject(channel.toJSON().toString())
        for (key in json.keySet()) assertEquals(key, json.get(key), exported.get(key))
        assertEquals(channel, TGChannel.fromJSON(exported))
        assertEquals("legacy_channel", channel.id)
        assertEquals("旧频道", channel.displayName)
    }

    @Test
    fun ruleLegacyJsonRoundTripPreservesArchiveFields() {
        for (kind in TGRule.Kind.values()) {
            val json = JSONObject("""{
                "id":"legacy-rule-${kind.name}","kind":"${kind.name}","pattern":"旧规则.*example.com",
                "channel":"legacy_channel","enabled":false
            }""")
            val rule = TGRule.fromJSON(json)

            assertEquals(TGRule(kind, "旧规则.*example.com", "legacy_channel", false, "legacy-rule-${kind.name}"), rule)
            val exported = JSONObject(rule.toJSON().toString())
            for (key in json.keySet()) assertEquals(key, json.get(key), exported.get(key))
            assertEquals(rule, TGRule.fromJSON(exported))
        }
    }

    @Test
    fun olderJsonKeepsLegacyDefaultsAndOptionalFields() {
        val channel = TGChannel.fromJSON(JSONObject("""{"username":"legacy_channel"}"""))
        assertTrue(channel.adBlock)
        assertFalse(channel.isAdult)
        assertNull(channel.previewUnavailable)
        assertEquals("@legacy_channel", channel.displayName)
        assertEquals(channel, TGChannel.fromJSON(JSONObject(channel.toJSON().toString())))

        val rule = TGRule.fromJSON(JSONObject("""{"kind":"keyword","pattern":"旧规则","channel":null}"""))
        assertTrue(rule.enabled)
        assertNull(rule.channel)
        assertFalse(rule.id.isEmpty())
        assertEquals(rule, TGRule.fromJSON(JSONObject(rule.toJSON().toString())))
    }

    @Test
    fun normalizeAcceptsLegacyChannelNamesAndUrls() {
        for (raw in listOf(
            " Legacy_Channel ", "@Legacy_Channel", "t.me/Legacy_Channel",
            "https://t.me/s/Legacy_Channel?before=3", "https://t.me/Legacy_Channel/123#post",
            "https://www.t.me/s/Legacy_Channel", "http://telegram.me/Legacy_Channel",
        )) assertEquals(raw, "Legacy_Channel", TGChannel.normalize(raw))

        for (raw in listOf("", "ab", "频道名", "bad-name", "https://example.com/channel", "a".repeat(65))) {
            assertNull(raw, TGChannel.normalize(raw))
        }
    }
}
