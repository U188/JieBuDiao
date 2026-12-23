package com.iduanju.jiebudiao.core.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PluginSportsBundleTest {
    @Test
    fun bundled88SportsPluginHasIndependentSportsManifest() {
        val file = File("../../STV/Resources/Plugins/com.iduanju.sports.kq88-1.0.7.idjplugin")
        val bundle = PluginBundle.parse(file.readText())
        assertEquals("com.iduanju.sports.kq88", bundle.manifest.id)
        assertEquals(PluginType.sports, bundle.manifest.type)
        assertEquals(setOf("leagues", "matches", "match", "play"), bundle.manifest.capabilities.toSet())
        assertTrue(bundle.source.contains("async leagues()"))
        assertTrue(bundle.source.contains("const legacy"))
        assertFalse(bundle.manifest.capabilities.any { it in setOf("standings", "teams", "team", "player", "news") })
    }

    @Test
    fun legacyVideoBundleRemainsReadableAlongsideSportsBundle() {
        val file = File("../../STV/Resources/Plugins/com.iduanju.video.kq88-1.0.7.idjplugin")
        val bundle = PluginBundle.parse(file.readText())
        assertEquals("com.iduanju.video.kq88", bundle.manifest.id)
        assertEquals(PluginType.video, bundle.manifest.type)
        assertEquals(setOf("home", "category", "detail", "play"), bundle.manifest.capabilities.toSet())
        assertTrue(bundle.source.contains("export default"))
    }
}
