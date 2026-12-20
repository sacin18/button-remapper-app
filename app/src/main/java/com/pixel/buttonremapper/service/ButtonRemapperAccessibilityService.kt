package com.pixel.buttonremapper.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import com.pixel.buttonremapper.action.ActionExecutor
import com.pixel.buttonremapper.data.MappingRepository
import com.pixel.buttonremapper.engine.ButtonGestureEngine
import com.pixel.buttonremapper.engine.EngineScheduler
import com.pixel.buttonremapper.engine.GestureEngineListener
import com.pixel.buttonremapper.engine.PowerScreenToggleDetector
import com.pixel.buttonremapper.model.ButtonMapping
import com.pixel.buttonremapper.model.HardwareButton
import com.pixel.buttonremapper.model.RemapperSettings
import com.pixel.buttonremapper.model.TriggerSpec

/**
 * Core AccessibilityService that intercepts Pixel hardware button events BEFORE the system
 * volume dialog or default handlers can run.
 *
 * Returning true from [onKeyEvent] completely suppresses the volume slider HUD whenever a button
 * participates in a remapped shortcut or 2-button chord.
 */
class ButtonRemapperAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scheduler = HandlerEngineScheduler(mainHandler)

    private lateinit var actionExecutor: ActionExecutor
    private lateinit var gestureEngine: ButtonGestureEngine
    private lateinit var powerScreenToggleDetector: PowerScreenToggleDetector

    @Volatile
    private var currentSettings: RemapperSettings = RemapperSettings()

    @Volatile
    private var activeMappings: Map<TriggerSpec, ButtonMapping> = emptyMap()

    private val configListener: () -> Unit = {
        mainHandler.post { reloadConfiguration() }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_SCREEN_OFF || action == Intent.ACTION_SCREEN_ON) {
                // Reset any stuck key state when display transitions.
                gestureEngine.reset()
                if (currentSettings.masterEnabled && currentSettings.powerScreenToggleEnabled) {
                    powerScreenToggleDetector.onScreenStateChanged(SystemClock.uptimeMillis())
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()

        // Ensure key-event filtering is explicitly enabled at runtime in addition to XML config.
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }

        actionExecutor = ActionExecutor(this, this)

        gestureEngine = ButtonGestureEngine(
            scheduler = scheduler,
            listener = object : GestureEngineListener {
                override fun onTrigger(trigger: TriggerSpec) {
                    handleTriggerFired(trigger, source = "Hardware Key")
                }

                override fun onFallbackPassthrough(button: HardwareButton, isRepeat: Boolean) {
                    actionExecutor.performNativeFallback(button, currentSettings)
                }
            }
        )

        powerScreenToggleDetector = PowerScreenToggleDetector(
            scheduler = scheduler,
            onTrigger = { trigger ->
                handleTriggerFired(trigger, source = "Power Screen-Toggle")
            }
        )

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        MappingRepository.addConfigListener(configListener)
        reloadConfiguration()
        MappingRepository.setServiceConnected(true)
        MappingRepository.recordEvent("Accessibility service connected")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!currentSettings.masterEnabled) {
            return false
        }

        val button = HardwareButton.fromKeyCode(event.keyCode) ?: return false
        val nowMs = event.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis()

        return when (event.action) {
            KeyEvent.ACTION_DOWN -> gestureEngine.onKeyDown(button, nowMs)
            KeyEvent.ACTION_UP -> gestureEngine.onKeyUp(button, nowMs)
            else -> false
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed — we only listen to hardware KeyEvents.
    }

    override fun onInterrupt() {
        if (::gestureEngine.isInitialized) {
            gestureEngine.reset()
        }
    }

    override fun onDestroy() {
        MappingRepository.removeConfigListener(configListener)
        MappingRepository.setServiceConnected(false)
        MappingRepository.recordEvent("Accessibility service disconnected")
        runCatching { unregisterReceiver(screenReceiver) }
        if (::gestureEngine.isInitialized) gestureEngine.reset()
        if (::powerScreenToggleDetector.isInitialized) powerScreenToggleDetector.reset()
        if (::actionExecutor.isInitialized) actionExecutor.release()
        super.onDestroy()
    }

    private fun reloadConfiguration() {
        currentSettings = MappingRepository.getSettings(this)
        activeMappings = if (currentSettings.masterEnabled) {
            MappingRepository.getEnabledMappingsMap(this)
        } else {
            emptyMap()
        }

        val activeTriggers = activeMappings.keys
        if (::gestureEngine.isInitialized) {
            gestureEngine.updateConfiguration(activeTriggers, currentSettings.timing)
        }
        if (::powerScreenToggleDetector.isInitialized) {
            if (currentSettings.masterEnabled && currentSettings.powerScreenToggleEnabled) {
                powerScreenToggleDetector.updateTriggers(activeTriggers)
            } else {
                powerScreenToggleDetector.updateTriggers(emptySet())
            }
        }
    }

    private fun handleTriggerFired(trigger: TriggerSpec, source: String) {
        val mapping = activeMappings[trigger] ?: return
        MappingRepository.recordEvent(
            "[$source] ${trigger.shortTitle} -> ${mapping.action.summary()}"
        )
        actionExecutor.executeAction(mapping.action, currentSettings)
    }

    private class HandlerEngineScheduler(private val handler: Handler) : EngineScheduler {
        override fun schedule(delayMs: Long, task: () -> Unit): EngineScheduler.Cancellable {
            val runnable = Runnable { task() }
            handler.postDelayed(runnable, delayMs.coerceAtLeast(0L))
            return object : EngineScheduler.Cancellable {
                override fun cancel() {
                    handler.removeCallbacks(runnable)
                }
            }
        }
    }
}
