package com.pixel.buttonremapper.engine

import com.pixel.buttonremapper.model.ButtonCombination
import com.pixel.buttonremapper.model.GestureOperation
import com.pixel.buttonremapper.model.HardwareButton
import com.pixel.buttonremapper.model.TimingConfig
import com.pixel.buttonremapper.model.TriggerSpec

/**
 * Scheduler abstraction so the gesture engine runs identically on Android's main Handler
 * and on a deterministic virtual clock in unit tests.
 */
interface EngineScheduler {
    interface Cancellable {
        fun cancel()
    }

    fun schedule(delayMs: Long, task: () -> Unit): Cancellable
}

/**
 * Output callbacks from [ButtonGestureEngine].
 */
interface GestureEngineListener {
    /**
     * Called when a configured [TriggerSpec] is recognized.
     * The underlying key events were already consumed so the system volume OSD never appears.
     */
    fun onTrigger(trigger: TriggerSpec)

    /**
     * Called when a single button was buffered because it participates in a chord or multi-tap,
     * and the press turned out not to match any mapped trigger. Allows clean native fallback
     * (e.g. adjusting volume via AudioManager).
     */
    fun onFallbackPassthrough(button: HardwareButton, isRepeat: Boolean)
}

/**
 * Pure-Kotlin state machine recognizing all (3C1 + 3C2) × 5 = 30 button-combination gestures:
 *  - Combinations: Vol+, Vol−, Power, Vol+ & Vol−, Power + Vol+, Power + Vol−
 *  - Operations: Tap, Double Tap, Triple Tap, Hold, Tap + Hold
 *
 * Key design properties:
 *  1. Zero-interference passthrough for buttons not involved in any enabled trigger.
 *  2. Strict key consumption for buttons in any enabled trigger so the volume HUD never flashes
 *     when executing shortcuts or forming 2-button chords.
 *  3. Zero extra multi-tap delay when no longer/higher-tap trigger competes for the same combo.
 *  4. Clean native fallback + continuous hold repeat when an unmapped single volume press occurs.
 */
class ButtonGestureEngine(
    private val scheduler: EngineScheduler,
    private val listener: GestureEngineListener,
    initialTriggers: Set<TriggerSpec> = emptySet(),
    initialTiming: TimingConfig = TimingConfig()
) {
    private var enabledTriggers: Set<TriggerSpec> = initialTriggers
    private var timing: TimingConfig = initialTiming

    private val pressedButtons = mutableSetOf<HardwareButton>()
    private var activeStroke: ActiveStroke? = null
    private var pendingTaps: PendingTapSequence? = null

    private var chordWindowTask: EngineScheduler.Cancellable? = null
    private var holdTask: EngineScheduler.Cancellable? = null
    private var multiTapTask: EngineScheduler.Cancellable? = null
    private var fallbackRepeatTask: EngineScheduler.Cancellable? = null

    private data class ActiveStroke(
        var combo: ButtonCombination,
        var startTimeMs: Long,
        var chordWindowExpired: Boolean = false,
        var holdFired: Boolean = false,
        var fallbackActive: Boolean = false,
        var chordPartiallyReleased: Boolean = false
    )

    private data class PendingTapSequence(
        val combo: ButtonCombination,
        val tapCount: Int,
        val lastReleaseTimeMs: Long
    )

    fun updateConfiguration(triggers: Set<TriggerSpec>, newTiming: TimingConfig) {
        enabledTriggers = triggers
        timing = newTiming
        // If no triggers remain active, clear any stale state cleanly.
        if (enabledTriggers.isEmpty()) {
            reset()
        }
    }

    fun reset() {
        cancelAllTimers()
        pressedButtons.clear()
        activeStroke = null
        pendingTaps = null
    }

    fun shouldIntercept(button: HardwareButton): Boolean =
        enabledTriggers.any { button in it.combination.buttons }

    /**
     * Handles a hardware key press.
     * @return true if the OS key event must be consumed (blocking volume HUD / default action).
     */
    fun onKeyDown(button: HardwareButton, nowMs: Long): Boolean {
        if (!shouldIntercept(button)) {
            return false
        }

        // Ignore OS auto-repeat ACTION_DOWN events while the key is already held.
        if (button in pressedButtons) {
            return true
        }
        pressedButtons.add(button)

        val currentStroke = activeStroke
        if (currentStroke == null) {
            handleFirstButtonDown(button, nowMs)
        } else {
            handleSecondButtonDown(currentStroke, button, nowMs)
        }
        return true
    }

    /**
     * Handles a hardware key release.
     * @return true if the OS key event must be consumed.
     */
    fun onKeyUp(button: HardwareButton, nowMs: Long): Boolean {
        val wasTracked = pressedButtons.remove(button)
        if (!wasTracked) {
            return shouldIntercept(button)
        }

        val stroke = activeStroke ?: return true

        // Stop hold / fallback-repeat immediately once any button lifts.
        cancelHoldTimer()
        cancelFallbackRepeatTimer()

        // For a 2-button chord, wait until both fingers have lifted before finalizing the stroke,
        // so slight release skew (10-50ms) never leaks a stray single-button tap.
        if (pressedButtons.isNotEmpty()) {
            stroke.chordPartiallyReleased = true
            cancelChordWindowTimer()
            return true
        }

        // All buttons are now up — finalize this stroke.
        cancelChordWindowTimer()
        activeStroke = null

        if (stroke.holdFired || stroke.fallbackActive) {
            return true
        }

        finalizeQuickTap(stroke.combo, nowMs)
        return true
    }

    private fun handleFirstButtonDown(button: HardwareButton, nowMs: Long) {
        val singleCombo = ButtonCombination.single(button)

        // Check compatibility with any pending tap sequence (for double-tap / triple-tap / tap+hold).
        val pending = pendingTaps
        if (pending != null) {
            if (button in pending.combo.buttons) {
                // Pause multi-tap expiration while the user executes the follow-up press.
                cancelMultiTapTimer()
            } else {
                // Different unrelated button pressed: flush pending taps immediately.
                flushPendingTaps()
            }
        }

        val stroke = ActiveStroke(combo = singleCombo, startTimeMs = nowMs)
        activeStroke = stroke

        val couldBecomeChord = hasAnyChordWith(button)
        if (couldBecomeChord) {
            // Wait up to chordWindowMs to see if the partner button arrives.
            chordWindowTask = scheduler.schedule(timing.chordWindowMs) {
                onChordWindowExpired(stroke)
            }
        } else {
            stroke.chordWindowExpired = true
            scheduleSingleHoldOrFallback(stroke, elapsedMs = 0L)
        }
    }

    private fun handleSecondButtonDown(
        stroke: ActiveStroke,
        secondButton: HardwareButton,
        nowMs: Long
    ) {
        // Can only upgrade to a 2-button chord if the stroke is still a single button within the chord window.
        if (stroke.combo.isChord ||
            stroke.chordWindowExpired ||
            stroke.holdFired ||
            stroke.fallbackActive ||
            stroke.chordPartiallyReleased
        ) {
            return
        }

        val candidateButtons = stroke.combo.buttons + secondButton
        val chordCombo = ButtonCombination.fromButtons(candidateButtons)
        if (chordCombo != null && hasAnyTriggerFor(chordCombo)) {
            cancelChordWindowTimer()
            cancelHoldTimer()

            stroke.combo = chordCombo
            stroke.startTimeMs = nowMs

            // If pendingTaps belonged to something else, flush it now.
            val pending = pendingTaps
            if (pending != null && pending.combo != chordCombo) {
                flushPendingTaps()
            }

            val prevTapCount = matchingPendingTapCount(chordCombo)
            if (canTriggerHoldFor(chordCombo, prevTapCount)) {
                holdTask = scheduler.schedule(timing.holdDurationMs) {
                    onHoldReached(stroke)
                }
            }
        }
    }

    private fun onChordWindowExpired(stroke: ActiveStroke) {
        chordWindowTask = null
        if (activeStroke !== stroke || stroke.combo.isChord || stroke.holdFired || stroke.fallbackActive) {
            return
        }

        stroke.chordWindowExpired = true

        // If we were waiting for the 2nd press of a chord's multi-tap, it didn't form a chord in time.
        val pending = pendingTaps
        if (pending != null && pending.combo.isChord) {
            flushPendingTaps()
        }

        scheduleSingleHoldOrFallback(stroke, elapsedMs = timing.chordWindowMs)
    }

    private fun scheduleSingleHoldOrFallback(stroke: ActiveStroke, elapsedMs: Long) {
        val combo = stroke.combo
        val prevTapCount = matchingPendingTapCount(combo)
        val remainingHoldMs = (timing.holdDurationMs - elapsedMs).coerceAtLeast(1L)

        if (canTriggerHoldFor(combo, prevTapCount)) {
            holdTask = scheduler.schedule(remainingHoldMs) {
                onHoldReached(stroke)
            }
        } else if (!hasAnyTapOrMultiTap(combo) && prevTapCount == 0) {
            // Single button has NO single-button triggers at all (only intercepted because of a chord),
            // and chord window has already expired while still held -> immediately start native volume hold!
            startFallbackHold(stroke)
        } else {
            // Single button has Tap/Double/Triple mapped, but NOT Hold/Tap+Hold:
            // If user keeps holding past holdDurationMs anyway, gracefully fall back to native repeat.
            holdTask = scheduler.schedule(remainingHoldMs) {
                onHoldReached(stroke)
            }
        }
    }

    private fun onHoldReached(stroke: ActiveStroke) {
        holdTask = null
        if (activeStroke !== stroke || stroke.holdFired || stroke.fallbackActive) {
            return
        }

        // Ensure all buttons of the stroke are still physically pressed.
        if (!pressedButtons.containsAll(stroke.combo.buttons)) {
            return
        }

        val combo = stroke.combo
        val prevTapCount = matchingPendingTapCount(combo)

        if (prevTapCount == 0 && TriggerSpec(combo, GestureOperation.HOLD) in enabledTriggers) {
            stroke.holdFired = true
            clearPendingTaps()
            listener.onTrigger(TriggerSpec(combo, GestureOperation.HOLD))
            return
        }

        if (prevTapCount == 1 && TriggerSpec(combo, GestureOperation.TAP_AND_HOLD) in enabledTriggers) {
            stroke.holdFired = true
            clearPendingTaps()
            listener.onTrigger(TriggerSpec(combo, GestureOperation.TAP_AND_HOLD))
            return
        }

        // No hold gesture matched. For a single button, fall back to native volume repeat.
        if (!combo.isChord) {
            if (pendingTaps != null) {
                flushPendingTaps()
            }
            startFallbackHold(stroke)
        }
    }

    private fun startFallbackHold(stroke: ActiveStroke) {
        val singleBtn = stroke.combo.singleButtonOrNull() ?: return
        stroke.fallbackActive = true
        listener.onFallbackPassthrough(singleBtn, isRepeat = false)
        scheduleNextFallbackRepeat(stroke, singleBtn)
    }

    private fun scheduleNextFallbackRepeat(stroke: ActiveStroke, button: HardwareButton) {
        fallbackRepeatTask = scheduler.schedule(timing.fallbackRepeatIntervalMs) {
            fallbackRepeatTask = null
            if (activeStroke === stroke && stroke.fallbackActive && button in pressedButtons) {
                listener.onFallbackPassthrough(button, isRepeat = true)
                scheduleNextFallbackRepeat(stroke, button)
            }
        }
    }

    private fun finalizeQuickTap(combo: ButtonCombination, nowMs: Long) {
        val pending = pendingTaps
        if (pending != null && pending.combo != combo) {
            flushPendingTaps()
        }

        val newTapCount = matchingPendingTapCount(combo) + 1
        val needsMoreTime = when (newTapCount) {
            1 -> hasTrigger(combo, GestureOperation.DOUBLE_TAP) ||
                hasTrigger(combo, GestureOperation.TRIPLE_TAP) ||
                hasTrigger(combo, GestureOperation.TAP_AND_HOLD)
            2 -> hasTrigger(combo, GestureOperation.TRIPLE_TAP)
            else -> false
        }

        if (!needsMoreTime) {
            clearPendingTaps()
            dispatchTapCount(combo, newTapCount)
        } else {
            pendingTaps = PendingTapSequence(combo, newTapCount, nowMs)
            cancelMultiTapTimer()
            multiTapTask = scheduler.schedule(timing.multiTapWindowMs) {
                multiTapTask = null
                flushPendingTaps()
            }
        }
    }

    private fun flushPendingTaps() {
        cancelMultiTapTimer()
        val seq = pendingTaps ?: return
        pendingTaps = null
        dispatchTapCount(seq.combo, seq.tapCount)
    }

    private fun dispatchTapCount(combo: ButtonCombination, tapCount: Int) {
        when {
            tapCount >= 3 -> {
                when {
                    hasTrigger(combo, GestureOperation.TRIPLE_TAP) ->
                        listener.onTrigger(TriggerSpec(combo, GestureOperation.TRIPLE_TAP))
                    hasTrigger(combo, GestureOperation.DOUBLE_TAP) ->
                        listener.onTrigger(TriggerSpec(combo, GestureOperation.DOUBLE_TAP))
                    hasTrigger(combo, GestureOperation.TAP) ->
                        listener.onTrigger(TriggerSpec(combo, GestureOperation.TAP))
                    !combo.isChord -> emitFallbackTaps(combo, tapCount)
                }
            }
            tapCount == 2 -> {
                when {
                    hasTrigger(combo, GestureOperation.DOUBLE_TAP) ->
                        listener.onTrigger(TriggerSpec(combo, GestureOperation.DOUBLE_TAP))
                    hasTrigger(combo, GestureOperation.TAP) ->
                        listener.onTrigger(TriggerSpec(combo, GestureOperation.TAP))
                    !combo.isChord -> emitFallbackTaps(combo, 2)
                }
            }
            else -> {
                when {
                    hasTrigger(combo, GestureOperation.TAP) ->
                        listener.onTrigger(TriggerSpec(combo, GestureOperation.TAP))
                    !combo.isChord -> emitFallbackTaps(combo, 1)
                }
            }
        }
    }

    private fun emitFallbackTaps(combo: ButtonCombination, count: Int) {
        val btn = combo.singleButtonOrNull() ?: return
        repeat(count) {
            listener.onFallbackPassthrough(btn, isRepeat = false)
        }
    }

    private fun matchingPendingTapCount(combo: ButtonCombination): Int {
        val pending = pendingTaps
        return if (pending != null && pending.combo == combo) pending.tapCount else 0
    }

    private fun hasAnyChordWith(button: HardwareButton): Boolean =
        enabledTriggers.any { it.combination.isChord && button in it.combination.buttons }

    private fun hasAnyTriggerFor(combo: ButtonCombination): Boolean =
        enabledTriggers.any { it.combination == combo }

    private fun hasTrigger(combo: ButtonCombination, operation: GestureOperation): Boolean =
        TriggerSpec(combo, operation) in enabledTriggers

    private fun hasAnyTapOrMultiTap(combo: ButtonCombination): Boolean =
        hasTrigger(combo, GestureOperation.TAP) ||
            hasTrigger(combo, GestureOperation.DOUBLE_TAP) ||
            hasTrigger(combo, GestureOperation.TRIPLE_TAP) ||
            hasTrigger(combo, GestureOperation.TAP_AND_HOLD)

    private fun canTriggerHoldFor(combo: ButtonCombination, prevTapCount: Int): Boolean =
        when (prevTapCount) {
            0 -> hasTrigger(combo, GestureOperation.HOLD)
            1 -> hasTrigger(combo, GestureOperation.TAP_AND_HOLD)
            else -> false
        }

    private fun clearPendingTaps() {
        cancelMultiTapTimer()
        pendingTaps = null
    }

    private fun cancelChordWindowTimer() {
        chordWindowTask?.cancel()
        chordWindowTask = null
    }

    private fun cancelHoldTimer() {
        holdTask?.cancel()
        holdTask = null
    }

    private fun cancelMultiTapTimer() {
        multiTapTask?.cancel()
        multiTapTask = null
    }

    private fun cancelFallbackRepeatTimer() {
        fallbackRepeatTask?.cancel()
        fallbackRepeatTask = null
    }

    private fun cancelAllTimers() {
        cancelChordWindowTimer()
        cancelHoldTimer()
        cancelMultiTapTimer()
        cancelFallbackRepeatTimer()
    }
}
