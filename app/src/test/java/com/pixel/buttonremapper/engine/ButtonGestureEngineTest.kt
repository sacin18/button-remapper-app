package com.pixel.buttonremapper.engine

import com.pixel.buttonremapper.model.ButtonCombination
import com.pixel.buttonremapper.model.GestureOperation
import com.pixel.buttonremapper.model.HardwareButton
import com.pixel.buttonremapper.model.TimingConfig
import com.pixel.buttonremapper.model.TriggerSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.PriorityQueue

/**
 * Deterministic JVM unit tests verifying all (3C1 + 3C2) × 5 = 30 triggers,
 * volume-HUD key consumption, chord skew handling, native fallback passthrough,
 * and stock-Pixel Power screen-toggle detection.
 */
class ButtonGestureEngineTest {

    private class VirtualClockScheduler : EngineScheduler {
        private data class ScheduledTask(
            val runAtMs: Long,
            val seq: Long,
            val task: () -> Unit,
            var cancelled: Boolean = false
        ) : Comparable<ScheduledTask> {
            override fun compareTo(other: ScheduledTask): Int {
                val cmp = runAtMs.compareTo(other.runAtMs)
                return if (cmp != 0) cmp else seq.compareTo(other.seq)
            }
        }

        var nowMs: Long = 0L
            private set

        private var nextSeq = 0L
        private val queue = PriorityQueue<ScheduledTask>()

        override fun schedule(delayMs: Long, task: () -> Unit): EngineScheduler.Cancellable {
            val entry = ScheduledTask(nowMs + delayMs.coerceAtLeast(0L), nextSeq++, task)
            queue.add(entry)
            return object : EngineScheduler.Cancellable {
                override fun cancel() {
                    entry.cancelled = true
                }
            }
        }

        fun advanceBy(deltaMs: Long) {
            val target = nowMs + deltaMs
            while (true) {
                val next = queue.peek() ?: break
                if (next.cancelled) {
                    queue.poll()
                    continue
                }
                if (next.runAtMs > target) break
                queue.poll()
                nowMs = next.runAtMs
                next.task()
            }
            nowMs = target
        }
    }

    private class RecordingListener : GestureEngineListener {
        val triggers = mutableListOf<TriggerSpec>()
        val fallbacks = mutableListOf<Pair<HardwareButton, Boolean>>()

        override fun onTrigger(trigger: TriggerSpec) {
            triggers.add(trigger)
        }

        override fun onFallbackPassthrough(button: HardwareButton, isRepeat: Boolean) {
            fallbacks.add(button to isRepeat)
        }
    }

    private fun pressAndReleaseCombo(
        engine: ButtonGestureEngine,
        clock: VirtualClockScheduler,
        combo: ButtonCombination,
        holdMs: Long = 60L,
        skewDownMs: Long = 35L,
        skewUpMs: Long = 25L
    ): Boolean {
        val btns = combo.buttons.toList()
        var allConsumed = true
        if (btns.size == 1) {
            allConsumed = allConsumed && engine.onKeyDown(btns[0], clock.nowMs)
            clock.advanceBy(holdMs)
            allConsumed = allConsumed && engine.onKeyUp(btns[0], clock.nowMs)
        } else {
            allConsumed = allConsumed && engine.onKeyDown(btns[0], clock.nowMs)
            clock.advanceBy(skewDownMs)
            allConsumed = allConsumed && engine.onKeyDown(btns[1], clock.nowMs)
            clock.advanceBy(holdMs)
            allConsumed = allConsumed && engine.onKeyUp(btns[0], clock.nowMs)
            clock.advanceBy(skewUpMs)
            allConsumed = allConsumed && engine.onKeyUp(btns[1], clock.nowMs)
        }
        return allConsumed
    }

    @Test
    fun matrixHasExactThirtyUniqueTriggers() {
        assertEquals(3, HardwareButton.values().size)
        assertEquals(6, ButtonCombination.values().size)
        assertEquals(5, GestureOperation.values().size)
        val all = TriggerSpec.allTriggers()
        assertEquals(30, all.size)
        assertEquals(30, all.toSet().size)
    }

    @Test
    fun volumeChordTapFiresImmediatelyAndSuppressesVolumeHud() {
        val clock = VirtualClockScheduler()
        val listener = RecordingListener()
        val gpayTrigger = TriggerSpec(ButtonCombination.VOLUME_UP_DOWN, GestureOperation.TAP)
        val engine = ButtonGestureEngine(clock, listener, setOf(gpayTrigger), TimingConfig())

        val consumed = pressAndReleaseCombo(engine, clock, ButtonCombination.VOLUME_UP_DOWN)
        assertTrue("Every key event in Vol+ & Vol- chord must be consumed", consumed)
        assertEquals(listOf(gpayTrigger), listener.triggers)
        assertTrue("Must not emit native volume fallback on chord trigger", listener.fallbacks.isEmpty())
    }

    @Test
    fun unmappedSingleVolumeTapFallsBackCleanlyWhenChordActive() {
        val clock = VirtualClockScheduler()
        val listener = RecordingListener()
        val gpayTrigger = TriggerSpec(ButtonCombination.VOLUME_UP_DOWN, GestureOperation.TAP)
        val engine = ButtonGestureEngine(clock, listener, setOf(gpayTrigger), TimingConfig())

        val consumed = pressAndReleaseCombo(engine, clock, ButtonCombination.VOLUME_UP, holdMs = 50L)
        assertTrue(consumed)
        assertTrue(listener.triggers.isEmpty())
        assertEquals(listOf(HardwareButton.VOLUME_UP to false), listener.fallbacks)
    }

    @Test
    fun unmappedSingleVolumeHoldRepeatsNativeVolumeAfterChordWindow() {
        val clock = VirtualClockScheduler()
        val listener = RecordingListener()
        val gpayTrigger = TriggerSpec(ButtonCombination.VOLUME_UP_DOWN, GestureOperation.TAP)
        val engine = ButtonGestureEngine(clock, listener, setOf(gpayTrigger), TimingConfig())

        assertTrue(engine.onKeyDown(HardwareButton.VOLUME_DOWN, clock.nowMs))
        clock.advanceBy(140L)
        assertEquals(1, listener.fallbacks.size)
        assertEquals(HardwareButton.VOLUME_DOWN to false, listener.fallbacks[0])

        clock.advanceBy(240L) // 3 repeats @ 80ms
        assertEquals(4, listener.fallbacks.size)
        assertTrue(listener.fallbacks.drop(1).all { it == (HardwareButton.VOLUME_DOWN to true) })

        engine.onKeyUp(HardwareButton.VOLUME_DOWN, clock.nowMs)
        clock.advanceBy(200L)
        assertEquals(4, listener.fallbacks.size)
        assertTrue(listener.triggers.isEmpty())
    }

    @Test
    fun uninvolvedButtonPassesDirectlyThrough() {
        val clock = VirtualClockScheduler()
        val listener = RecordingListener()
        val engine = ButtonGestureEngine(
            clock,
            listener,
            setOf(TriggerSpec(ButtonCombination.VOLUME_UP_DOWN, GestureOperation.TAP)),
            TimingConfig()
        )
        assertFalse(engine.onKeyDown(HardwareButton.POWER, clock.nowMs))
        clock.advanceBy(50L)
        assertFalse(engine.onKeyUp(HardwareButton.POWER, clock.nowMs))
    }

    @Test
    fun allThirtyCombinationGestureTriggersFireAccurately() {
        val allTriggers = TriggerSpec.allTriggers().toSet()
        val timing = TimingConfig(chordWindowMs = 140L, multiTapWindowMs = 300L, holdDurationMs = 450L)

        for (combo in ButtonCombination.values()) {
            // 1. TAP
            run {
                val clock = VirtualClockScheduler()
                val listener = RecordingListener()
                val engine = ButtonGestureEngine(clock, listener, allTriggers, timing)
                assertTrue(pressAndReleaseCombo(engine, clock, combo))
                assertTrue(listener.triggers.isEmpty())
                clock.advanceBy(timing.multiTapWindowMs)
                assertEquals(listOf(TriggerSpec(combo, GestureOperation.TAP)), listener.triggers)
            }

            // 2. DOUBLE_TAP
            run {
                val clock = VirtualClockScheduler()
                val listener = RecordingListener()
                val engine = ButtonGestureEngine(clock, listener, allTriggers, timing)
                pressAndReleaseCombo(engine, clock, combo)
                clock.advanceBy(100L)
                pressAndReleaseCombo(engine, clock, combo)
                clock.advanceBy(timing.multiTapWindowMs)
                assertEquals(listOf(TriggerSpec(combo, GestureOperation.DOUBLE_TAP)), listener.triggers)
            }

            // 3. TRIPLE_TAP
            run {
                val clock = VirtualClockScheduler()
                val listener = RecordingListener()
                val engine = ButtonGestureEngine(clock, listener, allTriggers, timing)
                pressAndReleaseCombo(engine, clock, combo)
                clock.advanceBy(90L)
                pressAndReleaseCombo(engine, clock, combo)
                clock.advanceBy(90L)
                pressAndReleaseCombo(engine, clock, combo)
                assertEquals(listOf(TriggerSpec(combo, GestureOperation.TRIPLE_TAP)), listener.triggers)
            }

            // 4. HOLD
            run {
                val clock = VirtualClockScheduler()
                val listener = RecordingListener()
                val engine = ButtonGestureEngine(clock, listener, allTriggers, timing)
                val btns = combo.buttons.toList()
                engine.onKeyDown(btns[0], clock.nowMs)
                if (btns.size == 2) {
                    clock.advanceBy(30L)
                    engine.onKeyDown(btns[1], clock.nowMs)
                }
                clock.advanceBy(200L)
                btns.forEach { assertTrue(engine.onKeyDown(it, clock.nowMs)) }
                clock.advanceBy(timing.holdDurationMs - 200L)
                assertEquals(listOf(TriggerSpec(combo, GestureOperation.HOLD)), listener.triggers)
                btns.forEach { engine.onKeyUp(it, clock.nowMs) }
                clock.advanceBy(500L)
                assertEquals(1, listener.triggers.size)
            }

            // 5. TAP_AND_HOLD
            run {
                val clock = VirtualClockScheduler()
                val listener = RecordingListener()
                val engine = ButtonGestureEngine(clock, listener, allTriggers, timing)
                pressAndReleaseCombo(engine, clock, combo)
                clock.advanceBy(110L)
                val btns = combo.buttons.toList()
                engine.onKeyDown(btns[0], clock.nowMs)
                if (btns.size == 2) {
                    clock.advanceBy(35L)
                    engine.onKeyDown(btns[1], clock.nowMs)
                }
                clock.advanceBy(timing.holdDurationMs)
                assertEquals(listOf(TriggerSpec(combo, GestureOperation.TAP_AND_HOLD)), listener.triggers)
                btns.forEach { engine.onKeyUp(it, clock.nowMs) }
                clock.advanceBy(500L)
                assertEquals(1, listener.triggers.size)
            }
        }
    }

    @Test
    fun doubleTapOnUnmappedVolumeKeyReplaysTwoNativeStepsWhenOnlyTripleTapMapped() {
        val clock = VirtualClockScheduler()
        val listener = RecordingListener()
        val engine = ButtonGestureEngine(
            clock,
            listener,
            setOf(TriggerSpec(ButtonCombination.VOLUME_UP, GestureOperation.TRIPLE_TAP)),
            TimingConfig()
        )
        pressAndReleaseCombo(engine, clock, ButtonCombination.VOLUME_UP)
        clock.advanceBy(100L)
        pressAndReleaseCombo(engine, clock, ButtonCombination.VOLUME_UP)
        clock.advanceBy(350L)
        assertTrue(listener.triggers.isEmpty())
        assertEquals(2, listener.fallbacks.size)
    }

    @Test
    fun powerScreenToggleDetectorRecognizesDoubleAndTripleTap() {
        val clock = VirtualClockScheduler()
        val fired = mutableListOf<TriggerSpec>()
        val detector = PowerScreenToggleDetector(clock, { fired.add(it) }, windowMs = 800L)
        detector.updateTriggers(
            setOf(
                TriggerSpec(ButtonCombination.POWER, GestureOperation.DOUBLE_TAP),
                TriggerSpec(ButtonCombination.POWER, GestureOperation.TRIPLE_TAP)
            )
        )

        detector.onScreenStateChanged(clock.nowMs)
        clock.advanceBy(250L)
        detector.onScreenStateChanged(clock.nowMs)
        clock.advanceBy(250L)
        detector.onScreenStateChanged(clock.nowMs)
        assertEquals(listOf(TriggerSpec(ButtonCombination.POWER, GestureOperation.TRIPLE_TAP)), fired)

        fired.clear()
        clock.advanceBy(1000L)
        detector.onScreenStateChanged(clock.nowMs)
        clock.advanceBy(300L)
        detector.onScreenStateChanged(clock.nowMs)
        clock.advanceBy(800L)
        assertEquals(listOf(TriggerSpec(ButtonCombination.POWER, GestureOperation.DOUBLE_TAP)), fired)
    }
}
