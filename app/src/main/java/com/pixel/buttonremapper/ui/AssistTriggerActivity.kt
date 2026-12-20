package com.pixel.buttonremapper.ui

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.pixel.buttonremapper.action.ActionExecutor
import com.pixel.buttonremapper.data.MappingRepository
import com.pixel.buttonremapper.model.ButtonCombination
import com.pixel.buttonremapper.model.GestureOperation
import com.pixel.buttonremapper.model.TriggerSpec

/**
 * Transparent Digital Assistant entry point for stock Google Pixel phones.
 *
 * When the user configures Pixel Settings -> System -> Gestures -> Press & hold power button
 * to "Digital Assistant" and selects Pixel Button Remapper as the default assistant app,
 * holding the hardware Power button invokes this activity and executes the configured
 * [ButtonCombination.POWER] + [GestureOperation.HOLD] shortcut with zero root required.
 */
class AssistTriggerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val settings = MappingRepository.getSettings(this)
        val trigger = TriggerSpec(ButtonCombination.POWER, GestureOperation.HOLD)
        val mapping = MappingRepository.getEnabledMappingsMap(this)[trigger]

        if (settings.masterEnabled && mapping != null) {
            MappingRepository.recordEvent(
                "[Pixel Power-Hold Assist] ${trigger.shortTitle} -> ${mapping.action.summary()}"
            )
            val executor = ActionExecutor(this)
            executor.executeAction(mapping.action, settings)
            executor.release()
        } else {
            Toast.makeText(
                this,
                "Configure a 'Power • Hold' shortcut in Pixel Button Remapper",
                Toast.LENGTH_SHORT
            ).show()
        }

        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
