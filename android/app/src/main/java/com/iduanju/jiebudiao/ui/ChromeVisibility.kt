package com.iduanju.jiebudiao.ui

import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Chrome progress machine — API contract for the wiring group (group 2).
 * =====================================================================
 * Design basis: chrome-motion-redesign-plan.md §二 (single continuous
 * progress as the only source of truth) and Apple HIG motion.md
 * (feedback follows the gesture, brief/precise, cancellable, no added
 * motion on frequent interactions), toolbars.md (large title -> standard
 * title on scroll, back at top), tab-bars.md (hiding bars needs a reliable
 * way back), liquid-glass.md (glass only on the functional layer).
 *
 * State: [ChromeProgressState] = progress in [0,1] (0 expanded, 1 collapsed)
 * + phase ([ChromeProgressPhase]: Tracking 跟手 / Inertia 惯性 /
 * Settling 落位 / Locked 锁定) + targetProgress + settle initial velocity.
 * Every chrome element (header height, title morph, dock sink, toast
 * offset) must be a pure function of progress; nothing animates on its own.
 *
 * Inputs (all pure functions below, no Compose dependency, unit-testable):
 * - scroll delta: [onChromeProgressScroll] `consumedYDp`, same channel and
 *   sign as the legacy machine: `consumed.y` from
 *   `NestedScrollConnection.onPostScroll` in dp, negative while browsing
 *   forward (finger up, content moving down = collapse direction),
 *   positive scrolling back towards the top (expand direction).
 *   TODO(真机核对): sign convention inherited from the v33 channel; verify
 *   on device that collapse really arrives negative before tuning feel.
 * - `distanceFromTopDp` >= 0 and `headerHeightDp` (measured top-bar height):
 *   inside the forced zone (distance < headerHeight) progress may never
 *   exceed distance / headerHeight, so returning to the top walks progress
 *   monotonically and smoothly to 0 with no jump.
 * - `locked`: dialog / channel sheet / search open. Forces target 0.
 * - finger down/up: [onChromeFingerDown] / [onChromeFingerUp].
 * - fling velocity: [onChromeFingerUp] `browseVelocityDpPerSec`, positive =
 *   collapse direction, negative = expand direction, in dp/s.
 *   TODO(真机核对): the caller-side conversion from the nested-scroll fling
 *   velocity (sign and unit) and [ChromeMomentumDecelerationRate] (d=0.99
 *   starting value) are unverified guesses, not device conclusions.
 *
 * Caller duties:
 * 1. Tracking/Inertia: render state.progress directly (it follows the
 *    finger / fling deltas 1:1 through the 56dp/40dp mapping).
 * 2. Settling/Locked: run a spring (Motion.chromeSettle(fling), damping
 *    ratio 1.0 by default, 0.8 only on a momentum/fling release per
 *    emil-apple-design §4; do NOT use DS.select(), damping 0.86) from
 *    state.progress to state.targetProgress with initial velocity
 *    state.settleInitialVelocityProgressPerSec, and feed every animated
 *    value back via [onChromeProgressAnimated]. Settling with
 *    progress == targetProgress is the resting state.
 * 3. A scroll delta or finger-down during Settling/Locked-animation means
 *    the user took over: cancel the spring immediately (HIG: motion must
 *    be cancellable) — the machine has already switched phase.
 * 4. After a fling's inertia deltas stop, call [onChromeFingerUp] again
 *    (velocity 0 or the residual velocity) to re-decide the settle target.
 * 5. Reduced motion: do not follow the finger; use the legacy binary
 *    machine ([reduceChromeVisibility], 24/12dp) to decide the target and
 *    jump / 150ms-fade progress to it.
 * 6. Clamp progress to [0,1] when rendering (a spring carrying gesture
 *    velocity may briefly leave the range); consumers hiding chrome must
 *    still combine alpha + height collapse + disabling clicks.
 */

/**
 * Measured height of the overlay top chrome (status-bar inset excluded; the
 * provider decides what it includes, consumers must use the same value for
 * feed top `contentPadding`). Defaults to 0.dp before the header is measured
 * or on screens without overlay chrome, so lists simply get no extra padding.
 */
val LocalChromeHeaderHeight = compositionLocalOf { 0.dp }

/**
 * Chrome collapse progress as a [State]: 0f = fully expanded, 1f = fully
 * collapsed into the sticky (吸顶) state. Defaults to a constant 0f state,
 * so screens that never provide it (or only consume
 * [LocalChromeHeaderHeight]) render the chrome expanded.
 *
 * Deferred-read contract (structural jank fix, no device profiling yet —
 * code-suspicion ordering; emil-emil-design-eng Performance Rules: animate
 * transform/opacity only, emil-apple-design §1 Response / §3
 * Interruptibility / §11 Frame-level smoothness): consumers must NOT read
 * `.value` in composition per frame. Read it inside graphicsLayer / layout
 * / draw lambdas (invalidates only that phase), and derive composition-time
 * decisions (enabled, semantics, composed-or-not) through
 * `derivedStateOf { state.value <= 0.5f }`-style booleans so composition
 * only reruns when the boolean flips.
 *
 * Consumers hiding chrome with this progress must combine all three:
 * alpha fade + height collapse + disabling clicks. Alpha alone leaves a
 * blank band where the chrome was, and the invisible layer still intercepts
 * taps meant for the content underneath.
 */
val LocalChromeCollapseProgress = compositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }

// ── Progress machine (跟手进度, v34) ─────────────────────────────────────────

/** Collapse-direction scroll (dp) that walks progress 0 -> 1 while tracking. */
const val ChromeCollapseScrollDistanceDp = 56f

/** Expand-direction scroll (dp) that walks progress 1 -> 0; asymmetric so expanding feels more responsive. */
const val ChromeExpandScrollDistanceDp = 40f

/** On release, progress above this settles collapsed (1), otherwise expanded (0). */
const val ChromeSettleProgressThreshold = 0.5f

/**
 * Momentum-projection deceleration rate d (emil-apple-design §6 Momentum
 * projection: project(v) = (v/1000) * d/(1-d); 0.998 normal scroll feel,
 * 0.99 snappier). Chrome uses the snappier 0.99 as a starting value.
 * TODO(真机核对): d=0.99 is a guessed starting value, not device-verified.
 */
const val ChromeMomentumDecelerationRate = 0.99f

/** Phase of the chrome progress machine. */
enum class ChromeProgressPhase {
    /** 跟手: finger is down, progress follows scroll deltas directly. */
    Tracking,

    /** 惯性: finger is up but the list is still moving (fling / programmatic scroll); progress follows deltas. */
    Inertia,

    /** 落位: caller springs progress to [ChromeProgressState.targetProgress]; progress == target means resting. */
    Settling,

    /** 锁定: locked (dialog/sheet/search) or header unmeasured; caller springs progress to 0. */
    Locked,
}

/**
 * Chrome progress state. [progress] in [0,1] is the single source of truth;
 * [targetProgress] is only meaningful in Settling/Locked (0 or 1, or 0 when
 * locked); [settleInitialVelocityProgressPerSec] carries the gesture
 * velocity into the settle spring, in progress units per second.
 */
data class ChromeProgressState(
    val progress: Float = 0f,
    val phase: ChromeProgressPhase = ChromeProgressPhase.Settling,
    val targetProgress: Float = 0f,
    val settleInitialVelocityProgressPerSec: Float = 0f,
)

private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback

/** Forced-zone cap: progress may not exceed distance/header inside one header height of the top. */
private fun chromeProgressCap(distanceFromTopDp: Float, headerHeightDp: Float): Float =
    if (headerHeightDp > 0f) {
        (distanceFromTopDp.finiteOr(0f).coerceAtLeast(0f) / headerHeightDp).coerceIn(0f, 1f)
    } else {
        0f
    }

private fun ChromeProgressState.lockedState(): ChromeProgressState = copy(
    progress = progress.finiteOr(0f).coerceIn(0f, 1f),
    phase = ChromeProgressPhase.Locked,
    targetProgress = 0f,
    settleInitialVelocityProgressPerSec = 0f,
)

/**
 * Feed one scroll delta. [fingerDown] true -> Tracking, false -> Inertia
 * (fling or programmatic scroll such as scroll-to-top). A delta arriving
 * during Settling interrupts the settle (caller must cancel its spring).
 *
 * Mapping: collapse-direction delta / [ChromeCollapseScrollDistanceDp],
 * expand-direction delta / [ChromeExpandScrollDistanceDp], accumulated and
 * clamped to [0,1]. Only the part of the delta outside the forced zone
 * counts: inside the zone collapsing does not raise progress, a delta
 * crossing the zone boundary counts only its outside part, and the cap
 * `distance / headerHeight` additionally clamps progress so scrolling back
 * to the top returns it monotonically and smoothly to 0 with no jump.
 *
 * [locked] or an unmeasured header ([headerHeightDp] <= 0, mirroring the
 * legacy machine) forces Locked with target 0; progress itself is left for
 * the caller to spring/fade to 0.
 */
fun onChromeProgressScroll(
    state: ChromeProgressState,
    consumedYDp: Float,
    distanceFromTopDp: Float,
    headerHeightDp: Float,
    locked: Boolean,
    fingerDown: Boolean,
): ChromeProgressState {
    if (locked || headerHeightDp <= 0f || !headerHeightDp.isFinite()) return state.lockedState()
    if (!consumedYDp.isFinite()) return state

    val distance = distanceFromTopDp.finiteOr(0f).coerceAtLeast(0f)
    // Positive = browsing forward (collapse), negative = back (expand).
    val browseDeltaDp = -consumedYDp
    val previousDistanceDp = distance - browseDeltaDp

    // Signed portion of this delta travelled outside the forced zone.
    val effectiveDeltaDp = when {
        browseDeltaDp > 0f ->
            (distance - maxOf(previousDistanceDp, headerHeightDp)).coerceAtLeast(0f)
        browseDeltaDp < 0f ->
            -(previousDistanceDp - maxOf(distance, headerHeightDp)).coerceAtLeast(0f)
        else -> 0f
    }
    val progressDelta = if (effectiveDeltaDp >= 0f) {
        effectiveDeltaDp / ChromeCollapseScrollDistanceDp
    } else {
        effectiveDeltaDp / ChromeExpandScrollDistanceDp
    }
    val progress = (state.progress.finiteOr(0f).coerceIn(0f, 1f) + progressDelta)
        .coerceIn(0f, chromeProgressCap(distance, headerHeightDp))

    return ChromeProgressState(
        progress = progress,
        phase = if (fingerDown) ChromeProgressPhase.Tracking else ChromeProgressPhase.Inertia,
        targetProgress = progress,
        settleInitialVelocityProgressPerSec = 0f,
    )
}

/**
 * Finger touched the list: take over from any settle/lock animation at the
 * current progress (caller cancels its spring). Progress does not move.
 */
fun onChromeFingerDown(state: ChromeProgressState, locked: Boolean): ChromeProgressState =
    if (locked) {
        state.lockedState()
    } else {
        val progress = state.progress.finiteOr(0f).coerceIn(0f, 1f)
        ChromeProgressState(
            progress = progress,
            phase = ChromeProgressPhase.Tracking,
            targetProgress = progress,
            settleInitialVelocityProgressPerSec = 0f,
        )
    }

/**
 * Pure settle-target decision with momentum projection
 * (emil-apple-design §6 Momentum projection — animate to where the gesture
 * is going; §3 Interruptibility / §2 1:1 tracking unchanged: the caller
 * still takes over from the current on-screen progress): project the
 * resting progress as
 *   projected = p + project(v) / [ChromeCollapseScrollDistanceDp],
 *   project(v) = (v/1000) * d/(1-d), d = [ChromeMomentumDecelerationRate]
 * (0.99), then settle collapsed (1) when projected >
 * [ChromeSettleProgressThreshold], otherwise expanded (0). No velocity
 * sign/magnitude threshold: a small velocity only nudges the projection.
 * Inside the forced zone (or locked / header unmeasured) the target is
 * always 0, so the settle can never push progress past the forced-zone cap.
 *
 * Hand checks (d=0.99, d/(1-d)=99): v=400dp/s -> project = 0.4*99 = 39.6dp
 * = 39.6/56 ≈ 0.71 progress, so projected = p+0.71; v=0 -> project = 0,
 * projected = p; v=-400dp/s -> project = -39.6dp ≈ -0.71 progress,
 * projected = p-0.71 (symmetric).
 */
fun decideChromeSettleTarget(
    progress: Float,
    browseVelocityDpPerSec: Float,
    distanceFromTopDp: Float,
    headerHeightDp: Float,
    locked: Boolean,
): Float {
    if (locked || headerHeightDp <= 0f || !headerHeightDp.isFinite()) return 0f
    if (distanceFromTopDp.finiteOr(0f).coerceAtLeast(0f) < headerHeightDp) return 0f
    val velocity = browseVelocityDpPerSec.finiteOr(0f)
    val projectedDp = (velocity / 1000f) *
        ChromeMomentumDecelerationRate / (1f - ChromeMomentumDecelerationRate)
    val projected = progress.finiteOr(0f) + projectedDp / ChromeCollapseScrollDistanceDp
    return if (projected > ChromeSettleProgressThreshold) 1f else 0f
}

/**
 * Finger released (or fling inertia ended): decide the settle target via
 * [decideChromeSettleTarget] and enter Settling (Locked when [locked]).
 * [browseVelocityDpPerSec] is positive in the collapse direction; it is
 * converted to progress/sec for the settle spring's initial velocity.
 * TODO(真机核对): velocity sign/unit conversion on the caller side and
 * [ChromeMomentumDecelerationRate] (d=0.99 starting value) are unverified.
 */
fun onChromeFingerUp(
    state: ChromeProgressState,
    browseVelocityDpPerSec: Float,
    distanceFromTopDp: Float,
    headerHeightDp: Float,
    locked: Boolean,
): ChromeProgressState {
    if (locked || headerHeightDp <= 0f || !headerHeightDp.isFinite()) return state.lockedState()
    val progress = state.progress.finiteOr(0f).coerceIn(0f, 1f)
    val velocity = browseVelocityDpPerSec.finiteOr(0f)
    return ChromeProgressState(
        progress = progress,
        phase = ChromeProgressPhase.Settling,
        targetProgress = decideChromeSettleTarget(
            progress = progress,
            browseVelocityDpPerSec = velocity,
            distanceFromTopDp = distanceFromTopDp,
            headerHeightDp = headerHeightDp,
            locked = false,
        ),
        settleInitialVelocityProgressPerSec = if (velocity >= 0f) {
            velocity / ChromeCollapseScrollDistanceDp
        } else {
            velocity / ChromeExpandScrollDistanceDp
        },
    )
}

/**
 * Lock toggled. Locking forces Locked/target 0 (caller springs or fades
 * progress to 0). Unlocking keeps settling towards 0 — closing a dialog
 * must not spontaneously re-collapse the chrome; the next scroll delta
 * takes over from wherever progress currently is.
 */
fun onChromeLockChanged(state: ChromeProgressState, locked: Boolean): ChromeProgressState =
    if (locked) {
        state.lockedState()
    } else {
        ChromeProgressState(
            progress = state.progress.finiteOr(0f).coerceIn(0f, 1f),
            phase = ChromeProgressPhase.Settling,
            targetProgress = 0f,
            settleInitialVelocityProgressPerSec = 0f,
        )
    }

/**
 * Caller feeds back the spring-animated progress during Settling/Locked.
 * The value is clamped to [0,1] and to the forced-zone cap, so a settle
 * racing a scroll back to the top can never exceed the cap. Phase and
 * target are unchanged; Settling with progress == target is resting.
 */
fun onChromeProgressAnimated(
    state: ChromeProgressState,
    progress: Float,
    distanceFromTopDp: Float,
    headerHeightDp: Float,
): ChromeProgressState = state.copy(
    progress = progress.finiteOr(state.progress)
        .coerceIn(0f, chromeProgressCap(distanceFromTopDp, headerHeightDp)),
)

// ── Legacy binary machine (reduced motion) ──────────────────────────────────

/** Same-direction browsing scroll (dp) that collapses the chrome. */
const val ChromeHideThresholdDp = 24f

/** Same-direction scroll-back (dp) that expands the chrome again. */
const val ChromeShowThresholdDp = 12f

/**
 * Chrome (top bar + bottom dock, one shared machine) visibility state.
 *
 * [accumulatedDp] is signed in the browsing direction: positive counts
 * towards hiding, negative towards showing. It is 0 whenever the chrome has
 * just toggled, is locked, or is inside the forced-expand zone near the top.
 */
data class ChromeVisibilityState(
    val expanded: Boolean = true,
    val accumulatedDp: Float = 0f,
)

/**
 * Pure scroll state machine for the threshold-switch chrome (see
 * scroll-hide-nav-plan.md v5); no Compose dependency, unit-testable like
 * [decideTabAction]. Retained for reduced-motion mode, where progress does
 * not follow the finger and this machine decides the target instead.
 * The caller owns the state and feeds every scroll event:
 *
 * @param state previous state returned by this function.
 * @param consumedYDp `consumed.y` from `NestedScrollConnection.onPostScroll`,
 *   converted to dp. Sign follows Compose offsets: negative while browsing
 *   forward (finger up, content moving down), positive scrolling back
 *   towards the top. Horizontal pager gestures never reach this channel.
 * @param distanceFromTopDp how far the list is scrolled from its top, in dp
 *   (>= 0; 0 at the very top). Within one [headerHeightDp] of the top the
 *   chrome is forced expanded.
 * @param headerHeightDp measured top-bar height in dp. While unknown (<= 0)
 *   the chrome stays expanded rather than collapsing against a bogus zone.
 * @param locked true while a dialog / channel sheet / search is open: forces
 *   expanded and clears accumulation, so unlocking starts counting from 0.
 *
 * Rules: browsing accumulates towards [ChromeHideThresholdDp] to collapse,
 * scrolling back accumulates towards [ChromeShowThresholdDp] to expand;
 * reversing direction clears the accumulation and recounts from the current
 * delta. Crossing out of the forced-expand zone (previous position inside,
 * current outside, inferred from this delta) clears accumulation and does
 * not count the crossing delta, so the chrome cannot snap shut the moment
 * the line is passed. Toggling resets accumulation to 0.
 */
fun reduceChromeVisibility(
    state: ChromeVisibilityState,
    consumedYDp: Float,
    distanceFromTopDp: Float,
    headerHeightDp: Float,
    locked: Boolean,
): ChromeVisibilityState {
    if (locked || headerHeightDp <= 0f) return ChromeVisibilityState(expanded = true, accumulatedDp = 0f)
    if (distanceFromTopDp < headerHeightDp) return ChromeVisibilityState(expanded = true, accumulatedDp = 0f)

    // Positive = browsing forward (hide direction), negative = back (show).
    val browseDeltaDp = -consumedYDp
    if (browseDeltaDp == 0f) return state

    // Just crossed out of the forced-expand zone: this delta carried the list
    // across the one-header-height line, so it must not count towards hiding.
    val previousDistanceDp = distanceFromTopDp - browseDeltaDp
    if (previousDistanceDp < headerHeightDp) return ChromeVisibilityState(expanded = true, accumulatedDp = 0f)

    val accumulated = when {
        state.accumulatedDp == 0f -> browseDeltaDp
        // Direction reversal: clear and recount from the current delta.
        (state.accumulatedDp > 0f) != (browseDeltaDp > 0f) -> browseDeltaDp
        else -> state.accumulatedDp + browseDeltaDp
    }

    return when {
        accumulated >= ChromeHideThresholdDp -> ChromeVisibilityState(expanded = false, accumulatedDp = 0f)
        accumulated <= -ChromeShowThresholdDp -> ChromeVisibilityState(expanded = true, accumulatedDp = 0f)
        else -> state.copy(accumulatedDp = accumulated)
    }
}
