package com.pixel.buttonremapper.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.pixel.buttonremapper.R
import com.pixel.buttonremapper.data.MappingRepository
import com.pixel.buttonremapper.model.TimingConfig

/**
 * Dialog for configuring gesture timing windows, volume fallback behavior, haptic feedback,
 * and Google Pixel Power-button integration helpers.
 */
object SettingsDialog {

    fun show(context: Context, onSaved: () -> Unit) {
        val current = MappingRepository.getSettings(context)
        var chordMs = current.timing.chordWindowMs
        var multiTapMs = current.timing.multiTapWindowMs
        var holdMs = current.timing.holdDurationMs

        val scroll = ScrollView(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(18), context.dp(16), context.dp(18), context.dp(16))
        }
        scroll.addView(root)

        fun addSlider(
            title: String,
            subtitle: String,
            minVal: Int,
            maxVal: Int,
            initialVal: Int,
            onChanged: (Int) -> Unit
        ) {
            val header = TextView(context).apply {
                text = "$title: ${initialVal} ms"
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                setTypeface(typeface, Typeface.BOLD)
                textSize = 14f
            }
            val sub = TextView(context).apply {
                text = subtitle
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                textSize = 12f
            }
            val seekBar = SeekBar(context).apply {
                max = maxVal - minVal
                progress = (initialVal - minVal).coerceIn(0, max)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        val value = minVal + progress
                        header.text = "$title: ${value} ms"
                        onChanged(value)
                    }

                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }

            root.addView(header)
            root.addView(sub)
            root.addView(
                seekBar,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = context.dp(4)
                    bottomMargin = context.dp(14)
                }
            )
        }

        addSlider(
            title = "Simultaneous Chord Window",
            subtitle = "Max time between pressing Vol+ and Vol− to detect a 2-button combo",
            minVal = 60,
            maxVal = 260,
            initialVal = chordMs.toInt()
        ) { chordMs = it.toLong() }

        addSlider(
            title = "Multi-Tap Window",
            subtitle = "Max gap between taps for Double Tap, Triple Tap, and Tap + Hold",
            minVal = 180,
            maxVal = 520,
            initialVal = multiTapMs.toInt()
        ) { multiTapMs = it.toLong() }

        addSlider(
            title = "Long-Press Hold Duration",
            subtitle = "Time to hold button(s) to trigger Hold or Tap + Hold",
            minVal = 250,
            maxVal = 900,
            initialVal = holdMs.toInt()
        ) { holdMs = it.toLong() }

        val hapticCheck = CheckBox(context).apply {
            text = "Haptic click confirmation when shortcut fires"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            isChecked = current.hapticFeedback
        }
        root.addView(hapticCheck)

        val fallbackUiCheck = CheckBox(context).apply {
            text = "Show volume slider on normal unmapped single presses (remapped combos ALWAYS hide the volume slider)"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            isChecked = current.showVolumeUiOnFallback
        }
        root.addView(
            fallbackUiCheck,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(8) }
        )

        val powerScreenToggleCheck = CheckBox(context).apply {
            text = "Stock Pixel Power Multi-Tap Detector (detect rapid Power Double/Triple Tap via screen on/off toggles)"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            isChecked = current.powerScreenToggleEnabled
        }
        root.addView(
            powerScreenToggleCheck,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(8)
                bottomMargin = context.dp(14)
            }
        )

        val pixelAssistCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
        }
        val assistTitle = TextView(context).apply {
            text = "Google Pixel Power-Hold Shortcut Setup"
            setTextColor(ContextCompat.getColor(context, R.color.accent_blue))
            setTypeface(typeface, Typeface.BOLD)
            textSize = 13f
        }
        val assistDesc = TextView(context).apply {
            text = "To trigger your 'Power • Hold' shortcut on stock Pixel without root, set Pixel Button Remapper as your Digital Assistant app, then enable Settings → System → Gestures → Press & hold power button → Digital Assistant."
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 12f
        }
        val assistBtn = Button(context).apply {
            text = "Open Default Assistant Settings"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(context, R.color.accent_blue))
            setBackgroundResource(R.drawable.bg_button_secondary)
            setOnClickListener {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
                }.onFailure {
                    Toast.makeText(
                        context,
                        "Open Settings → Apps → Default apps → Digital assistant app",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        pixelAssistCard.addView(assistTitle)
        pixelAssistCard.addView(
            assistDesc,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = context.dp(4)
                bottomMargin = context.dp(8)
            }
        )
        pixelAssistCard.addView(assistBtn)
        root.addView(pixelAssistCard)

        AlertDialog.Builder(context)
            .setTitle("Timing & Pixel Settings")
            .setView(scroll)
            .setPositiveButton("Save") { _, _ ->
                val updated = current.copy(
                    hapticFeedback = hapticCheck.isChecked,
                    showVolumeUiOnFallback = fallbackUiCheck.isChecked,
                    powerScreenToggleEnabled = powerScreenToggleCheck.isChecked,
                    timing = TimingConfig(
                        chordWindowMs = chordMs,
                        multiTapWindowMs = multiTapMs,
                        holdDurationMs = holdMs
                    )
                )
                MappingRepository.saveSettings(context, updated)
                onSaved()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
