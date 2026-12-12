package com.iduanju.jiebudiao.ui.home

import com.iduanju.jiebudiao.core.cms.CMSCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards plugin-update cache invalidation: updating a plugin must drop only its own feed
 * categories/selection/buckets (so its home reloads fresh categories without an app restart),
 * while a same-version reinstall and a first install must not invalidate.
 */
class FeedGridCacheTest {

    private fun seed(pluginId: String) {
        val key = "plugin:$pluginId"
        FeedGridCache.categories[key] = listOf("" to "推荐", "a" to "分类A")
        FeedGridCache.catTrees[key] = listOf(CMSCategory("a", "分类A"))
        FeedGridCache.selectedTab[key] = 1
        FeedGridCache.selectedPath[key] = listOf("a")
        FeedGridCache.selectedChild["$key|a"] = "a1"
        FeedGridCache.buckets["$key|"] = FeedGridCache.Bucket(loaded = true)
        FeedGridCache.buckets["$key|a"] = FeedGridCache.Bucket(loaded = true)
    }

    @Test
    fun invalidateClearsOnlyTargetPlugin() {
        val target = "test.feedcache.target"
        val other = "test.feedcache.other"
        seed(target)
        seed(other)
        val otherBucket = FeedGridCache.buckets["plugin:$other|a"]

        FeedGridCache.invalidate(target)

        val key = "plugin:$target"
        assertNull(FeedGridCache.categories[key])
        assertNull(FeedGridCache.catTrees[key])
        assertNull(FeedGridCache.selectedTab[key])
        assertNull(FeedGridCache.selectedPath[key])

        val otherKey = "plugin:$other"
        assertEquals(listOf("" to "推荐", "a" to "分类A"), FeedGridCache.categories[otherKey])
        assertEquals(listOf(CMSCategory("a", "分类A")), FeedGridCache.catTrees[otherKey])
        assertEquals(1, FeedGridCache.selectedTab[otherKey])
        assertEquals(listOf("a"), FeedGridCache.selectedPath[otherKey])
        assertEquals("a1", FeedGridCache.selectedChild["$otherKey|a"])
        assertSame(otherBucket, FeedGridCache.buckets["$otherKey|a"])
    }

    @Test
    fun invalidateClearsPrefixedChildAndBucketKeys() {
        val target = "test.feedcache.prefix"
        // Shares the id as a text prefix; the "|" delimiter must keep it out of the sweep.
        val neighbour = "test.feedcache.prefix2"
        seed(target)
        seed(neighbour)
        val staleBucket = FeedGridCache.buckets["plugin:$target|"]

        FeedGridCache.invalidate(target)

        assertNull(FeedGridCache.selectedChild["plugin:$target|a"])
        assertNull(FeedGridCache.buckets["plugin:$target|"])
        assertNull(FeedGridCache.buckets["plugin:$target|a"])
        // The neighbour whose id merely starts with the target id keeps its prefixed keys.
        assertEquals("a1", FeedGridCache.selectedChild["plugin:$neighbour|a"])
        assertTrue(FeedGridCache.buckets.containsKey("plugin:$neighbour|"))
        assertTrue(FeedGridCache.buckets.containsKey("plugin:$neighbour|a"))

        // After invalidation the cache hands out a fresh, not-yet-loaded bucket.
        val fresh = FeedGridCache.bucket("plugin:$target", "")
        assertNotSame(staleBucket, fresh)
        assertFalse(fresh.loaded)
        assertTrue(fresh.items.isEmpty())
    }

    @Test
    fun invalidateIncrementsGenerationPerKey() {
        val target = "test.feedcache.generation"
        val other = "test.feedcache.generation-other"
        val key = "plugin:$target"
        val before = FeedGridCache.generation(key)
        val otherBefore = FeedGridCache.generation("plugin:$other")

        FeedGridCache.invalidate(target)
        assertEquals(before + 1, FeedGridCache.generation(key))
        assertEquals("other keys keep their generation", otherBefore, FeedGridCache.generation("plugin:$other"))

        FeedGridCache.invalidate(target)
        assertEquals(before + 2, FeedGridCache.generation(key))
        assertEquals("an unknown key starts at generation 0", 0, FeedGridCache.generation("plugin:test.feedcache.never-seen"))
    }

    @Test
    fun shouldInvalidateOnlyOnVersionChange() {
        assertTrue("version change must invalidate", FeedGridCache.shouldInvalidate("1.0.1", "1.0.2"))
        assertFalse("same-version reinstall must not invalidate", FeedGridCache.shouldInvalidate("1.0.2", "1.0.2"))
        assertFalse("first install has nothing to invalidate", FeedGridCache.shouldInvalidate(null, "1.0.2"))
    }
}
