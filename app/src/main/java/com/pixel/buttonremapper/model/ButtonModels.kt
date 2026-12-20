package com.pixel.buttonremapper.model

/**
 * The 3 physical hardware buttons on a Google Pixel phone.
 */
enum class HardwareButton(
    val keyCode: Int,
    val displayName: String,
    val shortLabel: String
) {
    VOLUME_UP(24, "Volume Up", "Vol +"),
    VOLUME_DOWN(25, "Volume Down", "Vol −"),
    POWER(26, "Power", "Power");

    companion object {
        fun fromKeyCode(keyCode: Int): HardwareButton? =
            values().firstOrNull { it.keyCode == keyCode }
    }
}

/**
 * All 3C1 + 3C2 = 6 button combinations across the 3 hardware buttons.
 */
enum class ButtonCombination(
    val buttons: Set<HardwareButton>,
    val displayName: String,
    val shortLabel: String,
    val requiresPowerButton: Boolean
) {
    VOLUME_UP(
        buttons = setOf(HardwareButton.VOLUME_UP),
        displayName = "Volume Up",
        shortLabel = "Vol +",
        requiresPowerButton = false
    ),
    VOLUME_DOWN(
        buttons = setOf(HardwareButton.VOLUME_DOWN),
        displayName = "Volume Down",
        shortLabel = "Vol −",
        requiresPowerButton = false
    ),
    POWER(
        buttons = setOf(HardwareButton.POWER),
        displayName = "Power",
        shortLabel = "Power",
        requiresPowerButton = true
    ),
    VOLUME_UP_DOWN(
        buttons = setOf(HardwareButton.VOLUME_UP, HardwareButton.VOLUME_DOWN),
        displayName = "Volume Up + Volume Down",
        shortLabel = "Vol + & Vol −",
        requiresPowerButton = false
    ),
    POWER_VOLUME_UP(
        buttons = setOf(HardwareButton.POWER, HardwareButton.VOLUME_UP),
        displayName = "Power + Volume Up",
        shortLabel = "Power + Vol +",
        requiresPowerButton = true
    ),
    POWER_VOLUME_DOWN(
        buttons = setOf(HardwareButton.POWER, HardwareButton.VOLUME_DOWN),
        displayName = "Power + Volume Down",
        shortLabel = "Power + Vol −",
        requiresPowerButton = true
    );

    val isChord: Boolean
        get() = buttons.size > 1

    fun singleButtonOrNull(): HardwareButton? =
        if (buttons.size == 1) buttons.first() else null

    companion object {
        fun single(button: HardwareButton): ButtonCombination = when (button) {
            HardwareButton.VOLUME_UP -> VOLUME_UP
            HardwareButton.VOLUME_DOWN -> VOLUME_DOWN
            HardwareButton.POWER -> POWER
        }

        fun fromButtons(buttons: Set<HardwareButton>): ButtonCombination? =
            values().firstOrNull { it.buttons == buttons }
    }
}

/**
 * All 5 supported gesture operations for every button combination.
 */
enum class GestureOperation(
    val displayName: String,
    val description: String
) {
    TAP("Tap", "Single quick press"),
    DOUBLE_TAP("Double Tap", "Two quick presses"),
    TRIPLE_TAP("Triple Tap", "Three quick presses"),
    HOLD("Hold", "Press and hold"),
    TAP_AND_HOLD("Tap + Hold", "Quick tap, then press and hold")
}

/**
 * A unique trigger slot in the 6 × 5 = 30 combination matrix.
 */
data class TriggerSpec(
    val combination: ButtonCombination,
    val operation: GestureOperation
) {
    val storageKey: String
        get() = "${combination.name}:${operation.name}"

    val displayTitle: String
        get() = "${combination.displayName} • ${operation.displayName}"

    val shortTitle: String
        get() = "${combination.shortLabel} • ${operation.displayName}"

    companion object {
        fun allTriggers(): List<TriggerSpec> =
            ButtonCombination.values().flatMap { combo ->
                GestureOperation.values().map { op ->
                    TriggerSpec(combo, op)
                }
            }

        fun fromStorageKey(key: String): TriggerSpec? {
            val parts = key.split(":")
            if (parts.size != 2) return null
            val combo = runCatching { ButtonCombination.valueOf(parts[0]) }.getOrNull() ?: return null
            val op = runCatching { GestureOperation.valueOf(parts[1]) }.getOrNull() ?: return null
            return TriggerSpec(combo, op)
        }
    }
}

enum class ActionType(
    val displayName: String,
    val description: String,
    val requiresAppSelection: Boolean = false
) {
    LAUNCH_APP("Launch App", "Open any installed app (e.g. Google Pay)", requiresAppSelection = true),
    TOGGLE_FLASHLIGHT("Toggle Flashlight", "Turn camera torch on or off"),
    OPEN_CAMERA("Open Camera", "Launch default camera app"),
    MEDIA_PLAY_PAUSE("Play / Pause Media", "Toggle media playback"),
    MEDIA_NEXT("Next Track", "Skip to next media track"),
    MEDIA_PREVIOUS("Previous Track", "Return to previous media track"),
    TAKE_SCREENSHOT("Take Screenshot", "Capture screen via Accessibility"),
    TOGGLE_RINGER_MODE("Cycle Ring / Vibrate / Silent", "Switch phone ringer profile"),
    GLOBAL_HOME("Home", "Go to home screen"),
    GLOBAL_BACK("Back", "Navigate back"),
    GLOBAL_RECENTS("Recent Apps", "Open app switcher"),
    GLOBAL_NOTIFICATIONS("Notifications", "Pull down notification shade"),
    GLOBAL_QUICK_SETTINGS("Quick Settings", "Open Pixel Quick Settings panel"),
    GLOBAL_LOCK_SCREEN("Lock Screen", "Turn off and lock display"),
    GLOBAL_SPLIT_SCREEN("Split Screen", "Toggle split-screen multitasking"),
    BLOCK("Block / Do Nothing", "Silently swallow press without OS action")
}

data class ShortcutAction(
    val type: ActionType,
    val packageName: String? = null,
    val appLabel: String? = null
) {
    fun summary(): String = when (type) {
        ActionType.LAUNCH_APP -> {
            val label = appLabel?.takeIf { it.isNotBlank() } ?: packageName ?: "Choose App"
            "Open $label"
        }
        else -> type.displayName
    }
}

data class ButtonMapping(
    val trigger: TriggerSpec,
    val action: ShortcutAction,
    val enabled: Boolean = true
)

data class TimingConfig(
    val chordWindowMs: Long = 140L,
    val multiTapWindowMs: Long = 320L,
    val holdDurationMs: Long = 450L,
    val fallbackRepeatIntervalMs: Long = 80L
)

data class RemapperSettings(
    val masterEnabled: Boolean = true,
    val hapticFeedback: Boolean = true,
    val showVolumeUiOnFallback: Boolean = true,
    val powerScreenToggleEnabled: Boolean = false,
    val timing: TimingConfig = TimingConfig()
)
