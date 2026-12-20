package com.pixel.buttonremapper.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.pixel.buttonremapper.R
import com.pixel.buttonremapper.data.MappingRepository
import com.pixel.buttonremapper.engine.ButtonGestureEngine
import com.pixel.buttonremapper.engine.EngineScheduler
import com.pixel.buttonremapper.engine.GestureEngineListener
import com.pixel.buttonremapper.model.HardwareButton
import com.pixel.buttonremapper.model.TriggerSpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Interactive sandbox dialog wired to the real [ButtonGestureEngine] so users can test
 * any of the 30 combinations (single keys, chords, double/triple taps, hold, tap+hold)
 * directly on screen and verify volume-HUD suppression before relying on them.
 */
object LiveSimulatorDialog {

    @SuppressLint("ClickableViewAccessibility")
    fun show(context: Context) {
        val handler = Handler(Looper.getMainLooper())
        val mappings = MappingRepository.getEnabledMappingsMap(context)
        val settings = MappingRepository.getSettings(context)
        // Enable ALL 30 triggers inside the simulator so user can test even unmapped slots,
        // while highlighting which ones have a real action assigned!
        val allTriggers = TriggerSpec.allTriggers().toSet()

        val logLines = ArrayDeque<String>()
        lateinit var logText: TextView

        fun appendLog(line: String) {
            val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            logLines.addFirst("[$stamp] $line")
            while (logLines.size > 25) logLines.removeLast()
            logText.text = logLines.joinToString("\n")
        }

        val scheduler = object : EngineScheduler {
            override fun schedule(delayMs: Long, task: () -> Unit): EngineScheduler.Cancellable {
                val r = Runnable { task() }
                handler.postDelayed(r, delayMs.coerceAtLeast(0L))
                return object : EngineScheduler.Cancellable {
                    override fun cancel() {
                        handler.removeCallbacks(r)
                    }
                }
            }
        }

        val engine = ButtonGestureEngine(
            scheduler = scheduler,
            listener = object : GestureEngineListener {
                override fun onTrigger(trigger: TriggerSpec) {
                    val assigned = mappings[trigger]
                    val actionInfo = assigned?.action?.summary() ?: "(unmapped slot)"
                    appendLog("TRIGGER: ${trigger.shortTitle} -> $actionInfo [HUD SUPPRESSED]")
                }

                override fun onFallbackPassthrough(button: HardwareButton, isRepeat: Boolean) {
                    val tag = if (isRepeat) "repeat" else "step"
                    appendLog("FALLBACK: ${button.shortLabel} native volume $tag")
                }
            },
            initialTriggers = allTriggers,
            initialTiming = settings.timing
        )

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
            setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
        }

        val hint = TextView(context).apply {
            text = "Tap, double-tap, triple-tap, hold, or tap+hold the virtual Pixel buttons below (multi-touch supported, or use the chord buttons)."
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 12f
        }
        root.addView(
            hint,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(12) }
        )

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        fun makeVirtualKey(label: String, buttons: List<HardwareButton>): Button =
            Button(context).apply {
                text = label
                isAllCaps = false
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_button_secondary)
                setPadding(context.dp(8), context.dp(14), context.dp(8), context.dp(14))
                setOnTouchListener { v, event ->
                    val now = SystemClock.uptimeMillis()
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            buttons.forEach { engine.onKeyDown(it, now) }
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            v.isPressed = false
                            buttons.forEach { engine.onKeyUp(it, now) }
                            true
                        }
                        else -> false
                    }
                }
            }

        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = context.dp(6)
        }
        btnRow.addView(makeVirtualKey("Vol +", listOf(HardwareButton.VOLUME_UP)), lp)
        btnRow.addView(makeVirtualKey("Vol −", listOf(HardwareButton.VOLUME_DOWN)), lp)
        btnRow.addView(
            makeVirtualKey("Power", listOf(HardwareButton.POWER)),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(
            btnRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(8) }
        )

        val chordRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        chordRow.addView(
            makeVirtualKey(
                "Vol+ & Vol−",
                listOf(HardwareButton.VOLUME_UP, HardwareButton.VOLUME_DOWN)
            ),
            lp
        )
        chordRow.addView(
            makeVirtualKey(
                "Pwr + Vol+",
                listOf(HardwareButton.POWER, HardwareButton.VOLUME_UP)
            ),
            lp
        )
        chordRow.addView(
            makeVirtualKey(
                "Pwr + Vol−",
                listOf(HardwareButton.POWER, HardwareButton.VOLUME_DOWN)
            ),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(
            chordRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(12) }
        )

        logText = TextView(context).apply {
            text = "Ready. Press buttons above to test all 30 gesture combinations..."
            setTextColor(ContextCompat.getColor(context, R.color.accent_green))
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setPadding(context.dp(10), context.dp(10), context.dp(10), context.dp(10))
        }
        val logScroll = ScrollView(context).apply {
            setBackgroundResource(R.drawable.bg_card)
            addView(logText)
        }
        root.addView(
            logScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(200))
        )

        val dialog = AlertDialog.Builder(context)
            .setTitle("Live 6×5 Gesture Simulator")
            .setView(root)
            .setNeutralButton("Clear", null)
            .setPositiveButton("Close", null)
            .create()

        dialog.setOnDismissListener { engine.reset() }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            logLines.clear()
            logText.text = "Cleared."
        }
    }
}
