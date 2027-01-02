package com.iduanju.jiebudiao.plugin

import com.iduanju.jiebudiao.core.plugin.PluginException
import com.iduanju.jiebudiao.core.plugin.PluginSubscription
import java.util.IdentityHashMap
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException

/** Automatic checks are throttled; explicit/manual refreshes bypass this policy. */
internal object SubscriptionRefreshPolicy {
    fun shouldRun(automatic: Boolean, lastAutomaticRefreshMs: Long, nowMs: Long, hasSubscriptions: Boolean): Boolean =
        hasSubscriptions && (!automatic || lastAutomaticRefreshMs <= 0L || nowMs - lastAutomaticRefreshMs >= PluginStore.AUTO_SUB_REFRESH_INTERVAL_MS)
}

internal class SubscriptionRefreshMutex {
    private val locked = AtomicBoolean(false)
    fun tryLock(): Boolean = locked.compareAndSet(false, true)
    fun unlock() { locked.set(false) }
}

internal fun PluginSubscription.refreshed(load: (String) -> String): PluginSubscription = try {
    PluginSubscription.apply(load(url), url)
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (interrupted: InterruptedException) {
    Thread.currentThread().interrupt()
    throw interrupted
} catch (failure: Exception) {
    copy(error = (failure as? PluginException)?.friendly ?: failure.message ?: "刷新失败")
}

internal fun refreshBatch(
    snapshot: List<PluginSubscription>, automatic: Boolean, load: (String) -> String,
): Map<PluginSubscription, PluginSubscription>? {
    val workers = Executors.newFixedThreadPool(minOf(6, snapshot.size))
    try {
        val futures = workers.invokeAll(snapshot.map { original -> Callable { original.refreshed(load) } })
        val updates = IdentityHashMap<PluginSubscription, PluginSubscription>(snapshot.size)
        snapshot.forEachIndexed { index, original ->
            updates[original] = try {
                futures[index].get()
            } catch (failure: ExecutionException) {
                val cause = failure.cause
                if (cause is CancellationException) throw cause
                if (cause is Error) throw cause
                original.copy(error = cause?.message ?: "刷新失败")
            }
        }
        return updates
    } catch (interrupted: InterruptedException) {
        Thread.currentThread().interrupt()
        if (automatic) return null
        throw PluginException("E_INSTALL", "订阅刷新已中断")
    } finally {
        workers.shutdownNow()
    }
}
