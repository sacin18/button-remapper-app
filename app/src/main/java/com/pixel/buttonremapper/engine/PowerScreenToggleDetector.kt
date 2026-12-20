package com.pixel.buttonremapper.engine

import com.pixel.buttonremapper.model.ButtonCombination
import com.pixel.buttonremapper.model.GestureOperation
import com.pixel.buttonremapper.model.TriggerSpec

/**
 * Stock-Android Power-Button multi-tap detector.
 *
 * Because stock Android intercepts raw KEYCODE_POWER inside PhoneWindowManager before
 * AccessibilityService.onKeyEvent(), rapid Power button presses can still be detected on an
 * unrooted Google Pixel by observing rapid ACTION_SCREEN_OFF / ACTION_SCREEN_ON transitions.
 */
class PowerScreenToggleDetector(
    private val scheduler: EngineScheduler,
    private val onTrigger: (TriggerSpec) -> Unit,
    private val windowMs: Long = 900L
) {
    private var enabledTriggers: Set<TriggerSpec> = emptySet()
    private var toggleCount = 0
    private var lastToggleTimeMs = 0L
    private var settleTask: EngineScheduler.Cancellable? = null

    fun updateTriggers(triggers: Set<TriggerSpec>) {
        enabledTriggers = triggers.filter {
            it.combination == ButtonCombination.POWER &&
                (it.operation == GestureOperation.DOUBLE_TAP || it.operation == GestureOperation.TRIPLE_TAP)
        }.toSet()
        if (enabledTriggers.isEmpty()) {
            reset()
        }
    }

    fun onScreenStateChanged(nowMs: Long) {
        if (enabledTriggers.isEmpty()) return

        if (toggleCount > 0 && (nowMs - lastToggleTimeMs) > windowMs) {
            toggleCount = 0
        }

        toggleCount++
        lastToggleTimeMs = nowMs
        settleTask?.cancel()
        settleTask = null

        val hasTriple = TriggerSpec(ButtonCombination.POWER, GestureOperation.TRIPLE_TAP) in enabledTriggers
        val hasDouble = TriggerSpec(ButtonCombination.POWER, GestureOperation.DOUBLE_TAP) in enabledTriggers

        if (toggleCount >= 3 && hasTriple) {
            toggleCount = 0
            onTrigger(TriggerSpec(ButtonCombination.POWER, GestureOperation.TRIPLE_TAP))
            return
        }

        if (toggleCount == 2 && hasDouble && !hasTriple) {
            toggleCount = 0
            onTrigger(TriggerSpec(ButtonCombination.POWER, GestureOperation.DOUBLE_TAP))
            return
        }

        settleTask = scheduler.schedule(windowMs) {
            settleTask = null
            val count = toggleCount
            toggleCount = 0
            if (count == 2 && hasDouble) {
                onTrigger(TriggerSpec(ButtonCombination.POWER, GestureOperation.DOUBLE_TAP))
            } else if (count >= 3 && hasTriple) {
                onTrigger(TriggerSpec(ButtonCombination.POWER, GestureOperation.TRIPLE_TAP))
            }
        }
    }

    fun reset() {
        settleTask?.cancel()
        settleTask = null
        toggleCount = 0
        lastToggleTimeMs = 0L
    }
}
