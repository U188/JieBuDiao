package com.iduanju.jiebudiao.ui.player

import java.io.IOException

/**
 * Failure-degrade ladder (C1), pure state machine: Normal → Degraded when a block's normal
 * retries are exhausted (the open continues on a single connection after a short backoff);
 * Degraded stays Degraded on success for the rest of the open; only a failure of the
 * degraded single-connection retry reaches Failed, which the data source turns into its
 * existing terminal failure. A non-206 probe never enters this machine — it falls back to
 * the delegate data source exactly as before.
 */
internal class RangeDegradeStateMachine {
    enum class State { Normal, Degraded, Failed }

    var state: State = State.Normal
        private set

    /**
     * Whether this open has ever entered Degraded (E4 evidence): set on the
     * transition into Degraded and cleared only by [reset], so a degraded
     * success (which stays Degraded) and even a later failure keep the fact
     * that this open degraded at some point.
     */
    var everDegraded: Boolean = false
        private set

    /** 1 while degraded/failed (single connection), null in Normal (adaptive limit rules). */
    val activeLimitOverride: Int? get() = if (state == State.Normal) null else AdaptiveConnections.MIN_FAILURE_CONNECTIONS

    fun reset() { state = State.Normal; everDegraded = false }

    /** A block exhausted its normal retries: degrade (or stay degraded for its degraded retry). */
    fun onRetriesExhausted(): State {
        if (state == State.Normal) state = State.Degraded
        if (state == State.Degraded) everDegraded = true
        return state
    }

    /** The degraded single-connection retry landed: stay degraded for this open. */
    fun onDegradedSuccess(): State = state

    /** The degraded retry failed too: terminal. */
    fun onDegradedFailure(): State {
        state = State.Failed
        return state
    }

    companion object {
        const val DEGRADED_BACKOFF_MS = 300L
    }
}

/**
 * A fetch aborted because its connection stalled (D1): the watchdog judged the session
 * stalled via [StallTracker] and cancelled its Call, discarding the partial block whole
 * (no resume — a restart re-reads the full range). Distinct from ordinary failures so
 * stall restarts can be budgeted separately from fetchBlock's 2-attempt failure budget.
 */
internal class StallException(message: String = "range fetch stalled") : IOException(message)

/**
 * Bounded stall-restart accounting (D1), pure logic so the counting rules are unit-tested
 * without sockets:
 * - a stall restart never consumes fetchBlock's 2-attempt failure budget;
 * - one block may restart at most [MAX_STALL_RESTARTS_PER_BLOCK] times per fetch phase;
 * - stalls also count globally: [CONSECUTIVE_STALL_DEGRADE_THRESHOLD] consecutive stalls
 *   (any block's success clears the count) degrade the open through the existing
 *   RangeDegradeStateMachine ladder, exactly like exhausted retries.
 *
 * Request bound: one fetch phase issues at most maxAttempts + MAX_STALL_RESTARTS_PER_BLOCK
 * + 1 fetches (each fetch is one upstream request on a cache miss, zero on a hit), so
 * restarts cannot silently amplify request counts on any entry path that funnels through
 * fetchOnce — demand reads and degraded retries alike.
 */
internal class StallRestartPolicy {
    var consecutiveStalls: Int = 0
        private set

    /**
     * Every stall recorded since the last [reset] (E4 evidence): unlike
     * [consecutiveStalls], neither [onSuccess] nor [beginDegradedPhase]
     * clears it — those spend only the consecutive budget. Only [reset]
     * (a fresh open) zeroes it, which is exactly why the attempt-level
     * total is pushed onto the StartupLog trace instead of pulled from here.
     */
    var totalStalls: Int = 0
        private set

    /** Records one stall; returns true when the consecutive threshold says "degrade now". */
    @Synchronized
    fun onStall(): Boolean {
        consecutiveStalls++
        totalStalls++
        return consecutiveStalls >= CONSECUTIVE_STALL_DEGRADE_THRESHOLD
    }

    /** Any block's success clears the consecutive-stall count. */
    @Synchronized
    fun onSuccess() {
        consecutiveStalls = 0
    }

    /**
     * Enters the degraded single-connection retry phase with a fresh consecutive
     * budget: the stalls that triggered the degrade transition are spent by that
     * transition, so the degraded phase judges its own consecutive run (still
     * bounded per block by [MAX_STALL_RESTARTS_PER_BLOCK]). Without this reset a
     * degrade triggered by [CONSECUTIVE_STALL_DEGRADE_THRESHOLD] stalls would leave
     * the count at the threshold and the degraded retry's first stall would fail
     * the whole open instead of restarting the block.
     */
    @Synchronized
    fun beginDegradedPhase() {
        consecutiveStalls = 0
    }

    @Synchronized
    fun reset() {
        consecutiveStalls = 0
        totalStalls = 0
    }

    companion object {
        const val MAX_STALL_RESTARTS_PER_BLOCK = 3
        const val CONSECUTIVE_STALL_DEGRADE_THRESHOLD = 3
    }
}

/**
 * Runs [fetch] with stall restarts layered over a plain attempt budget (D1): ordinary
 * failures consume one of [maxAttempts] attempts (fetchBlock's 2, the degraded retry's
 * 1); a [StallException] instead restarts the fetch without touching that budget, up to
 * [StallRestartPolicy.MAX_STALL_RESTARTS_PER_BLOCK] restarts. Exhausting the restarts —
 * or [StallRestartPolicy.onStall] reporting the consecutive threshold — rethrows the
 * StallException, which the caller treats exactly like exhausted retries (degrade, or
 * terminal failure inside the degraded retry). Success clears the consecutive count.
 *
 * [isActive] is the caller's currency guard (the data source is still open on the
 * same generation): once it reports false the loop stops immediately — no further
 * fetch is issued, and neither a stall nor a success is recorded against the
 * policy, so a worker orphaned by close() cannot spend upstream requests or
 * pollute a reopened source's stall accounting.
 *
 * [onStallEvent] (optional, default null so existing call sites and tests keep
 * their signatures) fires once per stall actually recorded against [policy] —
 * the data source uses it to push the stall onto the attempt's StartupLog
 * trace at record time. A stall discarded by the [isActive] guard records
 * nothing and fires nothing.
 */
internal fun <T> fetchWithStallRestarts(
    maxAttempts: Int,
    policy: StallRestartPolicy,
    isActive: () -> Boolean = { true },
    onStallEvent: (() -> Unit)? = null,
    fetch: () -> T,
): T {
    var last: Exception = IOException("range fetch aborted: data source closed")
    var failures = 0
    var stallRestarts = 0
    while (failures < maxAttempts) {
        if (!isActive()) throw last
        try {
            val result = fetch()
            if (!isActive()) throw IOException("range fetch aborted: data source closed")
            policy.onSuccess()
            return result
        } catch (e: StallException) {
            if (!isActive()) throw e
            val degradeNow = policy.onStall()
            onStallEvent?.invoke()
            if (degradeNow || stallRestarts >= StallRestartPolicy.MAX_STALL_RESTARTS_PER_BLOCK) throw e
            stallRestarts++
        } catch (e: Exception) {
            if (!isActive()) throw e
            last = e
            failures++
        }
    }
    throw last
}
