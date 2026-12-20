package com.pixel.buttonremapper.action

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.view.KeyEvent
import android.widget.Toast
import com.pixel.buttonremapper.data.MappingRepository
import com.pixel.buttonremapper.model.ActionType
import com.pixel.buttonremapper.model.HardwareButton
import com.pixel.buttonremapper.model.RemapperSettings
import com.pixel.buttonremapper.model.ShortcutAction

/**
 * Executes remapped shortcut actions as well as clean native volume fallback adjustments
 * and tactile haptic confirmation.
 */
class ActionExecutor(
    private val context: Context,
    private val accessibilityService: AccessibilityService? = null
) {
    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val cameraManager: CameraManager =
        context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    @Volatile
    private var torchEnabled: Boolean = false

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchEnabled = enabled
        }
    }

    init {
        runCatching {
            cameraManager.registerTorchCallback(torchCallback, null)
        }
    }

    fun release() {
        runCatching {
            cameraManager.unregisterTorchCallback(torchCallback)
        }
    }

    fun executeAction(action: ShortcutAction, settings: RemapperSettings) {
        if (settings.hapticFeedback && action.type != ActionType.BLOCK) {
            performHapticClick()
        }

        when (action.type) {
            ActionType.LAUNCH_APP -> launchApp(action.packageName, action.appLabel)
            ActionType.TOGGLE_FLASHLIGHT -> toggleFlashlight()
            ActionType.OPEN_CAMERA -> openCamera()
            ActionType.MEDIA_PLAY_PAUSE -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            ActionType.MEDIA_NEXT -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            ActionType.MEDIA_PREVIOUS -> sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            ActionType.TAKE_SCREENSHOT -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            ActionType.TOGGLE_RINGER_MODE -> cycleRingerMode()
            ActionType.GLOBAL_HOME -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            ActionType.GLOBAL_BACK -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            ActionType.GLOBAL_RECENTS -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            ActionType.GLOBAL_NOTIFICATIONS -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            ActionType.GLOBAL_QUICK_SETTINGS -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            ActionType.GLOBAL_LOCK_SCREEN -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            ActionType.GLOBAL_SPLIT_SCREEN -> performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            ActionType.BLOCK -> {
                // Intentionally consume and do nothing.
            }
        }
    }

    /**
     * Replays a normal single volume step when a volume button was buffered for potential chord/multi-tap
     * detection and turned out to be an unmapped regular volume press.
     */
    fun performNativeFallback(button: HardwareButton, settings: RemapperSettings) {
        val direction = when (button) {
            HardwareButton.VOLUME_UP -> AudioManager.ADJUST_RAISE
            HardwareButton.VOLUME_DOWN -> AudioManager.ADJUST_LOWER
            HardwareButton.POWER -> return
        }
        val flags = if (settings.showVolumeUiOnFallback) AudioManager.FLAG_SHOW_UI else 0
        runCatching {
            audioManager.adjustSuggestedStreamVolume(
                direction,
                AudioManager.USE_DEFAULT_STREAM_TYPE,
                flags
            )
        }
    }

    private fun launchApp(packageName: String?, label: String?) {
        if (packageName.isNullOrBlank()) {
            showToast("No app selected for this shortcut")
            return
        }
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(packageName)
        if (intent == null) {
            // If user kept default GPay package and has another GPay variant installed, try fallback auto-detection
            if (MappingRepository.GOOGLE_PAY_CANDIDATES.any { it.first == packageName }) {
                for ((candidatePkg, _) in MappingRepository.GOOGLE_PAY_CANDIDATES) {
                    val altIntent = pm.getLaunchIntentForPackage(candidatePkg)
                    if (altIntent != null) {
                        startAppIntent(altIntent)
                        return
                    }
                }
            }
            showToast("App not installed: ${label ?: packageName}")
            return
        }
        startAppIntent(intent)
    }

    private fun startAppIntent(intent: Intent) {
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        runCatching {
            context.startActivity(intent)
        }.onFailure { err ->
            showToast("Could not launch app: ${err.localizedMessage ?: "unknown error"}")
        }
    }

    private fun toggleFlashlight() {
        runCatching {
            val backFlashCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val isBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && isBack
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (backFlashCameraId != null) {
                val nextState = !torchEnabled
                cameraManager.setTorchMode(backFlashCameraId, nextState)
                torchEnabled = nextState
            } else {
                showToast("No flashlight available")
            }
        }.onFailure {
            showToast("Unable to toggle flashlight")
        }
    }

    private fun openCamera() {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            showToast("Could not open camera")
        }
    }

    private fun sendMediaKey(keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun cycleRingerMode() {
        val next = when (audioManager.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        runCatching {
            audioManager.ringerMode = next
        }.onFailure {
            // Silent mode can require Do Not Disturb access on Android; fall back to toggling Normal <-> Vibrate
            val safeNext = if (audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
                AudioManager.RINGER_MODE_VIBRATE
            } else {
                AudioManager.RINGER_MODE_NORMAL
            }
            runCatching { audioManager.ringerMode = safeNext }
        }
    }

    private fun performGlobalAction(actionId: Int) {
        val service = accessibilityService
        if (service == null) {
            showToast("Enable Accessibility Service for system actions")
            return
        }
        service.performGlobalAction(actionId)
    }

    @Suppress("DEPRECATION")
    private fun performHapticClick() {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator != null && vibrator.hasVibrator()) {
                val effect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                } else {
                    VibrationEffect.createOneShot(25L, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            }
        }
    }

    private fun showToast(message: String) {
        runCatching {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
