package com.iduanju.jiebudiao.plugin

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionRefreshPolicyTest {
    @Test fun automaticRefreshIsLimitedToSixHoursAndRequiresSubscriptions() {
        assertFalse(SubscriptionRefreshPolicy.shouldRun(true, 0L, 10_000L, false))
        assertTrue(SubscriptionRefreshPolicy.shouldRun(true, 0L, 10_000L, true))
        assertFalse(SubscriptionRefreshPolicy.shouldRun(true, 100_000L, 100_000L + PluginStore.AUTO_SUB_REFRESH_INTERVAL_MS - 1, true))
        assertTrue(SubscriptionRefreshPolicy.shouldRun(true, 100_000L, 100_000L + PluginStore.AUTO_SUB_REFRESH_INTERVAL_MS, true))
    }

    @Test fun manualRefreshIgnoresAutomaticWindow() {
        assertTrue(SubscriptionRefreshPolicy.shouldRun(false, 100_000L, 100_001L, true))
    }

    @Test fun refreshMutexRejectsConcurrentAndAllowsLaterRequests() {
        val mutex = SubscriptionRefreshMutex()
        assertTrue(mutex.tryLock())
        assertFalse(mutex.tryLock())
        mutex.unlock()
        assertTrue(mutex.tryLock())
        mutex.unlock()
    }
}
