package com.pixel.buttonremapper.ui

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.pixel.buttonremapper.R
import com.pixel.buttonremapper.data.MappingRepository
import com.pixel.buttonremapper.model.ActionType
import com.pixel.buttonremapper.model.ButtonCombination
import com.pixel.buttonremapper.model.ButtonMapping
import com.pixel.buttonremapper.model.GestureOperation
import com.pixel.buttonremapper.model.ShortcutAction
import com.pixel.buttonremapper.model.TriggerSpec

/**
 * Main dashboard for Pixel Button Remapper.
 * Displays Accessibility Service status, one-tap presets (including Vol+ & Vol− -> Google Pay),
 * filterable 6×5 (30-trigger) combination matrix, and live event feed.
 */
class MainActivity : AppCompatActivity() {

    private enum class FilterMode(val label: String) {
        ALL("All (30)"),
        ACTIVE("Active Only"),
        VOLUME_UP_DOWN("Vol+ & Vol−"),
        VOLUME_UP("Vol +"),
        VOLUME_DOWN("Vol −"),
        POWER("Power"),
        POWER_VOLUME_UP("Power + Vol+"),
        POWER_VOLUME_DOWN("Power + Vol−")
    }

    private var selectedFilter: FilterMode = FilterMode.ALL

    private lateinit var statusCard: LinearLayout
    private lateinit var statusTitle: TextView
    private lateinit var statusSubtitle: TextView
    private lateinit var statusActionBtn: Button
    private lateinit var masterSwitch: Switch
    private lateinit var summaryStatsText: TextView
    private lateinit var filterRow: LinearLayout
    private lateinit var matrixContainer: LinearLayout
    private lateinit var eventLogText: TextView

    private val configListener: () -> Unit = {
        runOnUiThread { renderDashboard() }
    }

    private val logListener: (List<String>) -> Unit = { logs ->
        runOnUiThread { renderLogs(logs) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MappingRepository.ensureDefaults(this)
        setContentView(buildRootView())
    }

    override fun onResume() {
        super.onResume()
        MappingRepository.addConfigListener(configListener)
        MappingRepository.addLogListener(logListener)
        renderDashboard()
        renderLogs(MappingRepository.getRecentEvents())
    }

    override fun onPause() {
        MappingRepository.removeConfigListener(configListener)
        MappingRepository.removeLogListener(logListener)
        super.onPause()
    }

    private fun buildRootView(): View {
        val scrollView = ScrollView(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.bg_primary))
            isFillViewport = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(28))
        }
        scrollView.addView(root)

        // Header bar
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val appTitle = TextView(this).apply {
            text = "Pixel Button Remapper"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        }
        val appSub = TextView(this).apply {
            text = "3 buttons • (3C1 + 3C2) × 5 ops = 30 triggers"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 12.5f
        }
        titleCol.addView(appTitle)
        titleCol.addView(appSub)
        headerRow.addView(
            titleCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val simBtn = Button(this).apply {
            text = "Test"
            isAllCaps = false
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_blue))
            setBackgroundResource(R.drawable.bg_button_secondary)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { LiveSimulatorDialog.show(this@MainActivity) }
        }
        val settingsBtn = Button(this).apply {
            text = "Timing"
            isAllCaps = false
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_blue))
            setBackgroundResource(R.drawable.bg_button_secondary)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener {
                SettingsDialog.show(this@MainActivity) { renderDashboard() }
            }
        }
        headerRow.addView(
            simBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
        )
        headerRow.addView(
            settingsBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            headerRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        )

        // Accessibility Service Status & Master Switch Card
        statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val statusTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val statusTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        statusTitle = TextView(this).apply {
            textSize = 15.5f
            setTypeface(typeface, Typeface.BOLD)
        }
        statusSubtitle = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 12.5f
        }
        statusTextCol.addView(statusTitle)
        statusTextCol.addView(statusSubtitle)

        masterSwitch = Switch(this).apply {
            setOnCheckedChangeListener { _, isChecked ->
                val current = MappingRepository.getSettings(this@MainActivity)
                if (current.masterEnabled != isChecked) {
                    MappingRepository.setMasterEnabled(this@MainActivity, isChecked)
                }
            }
        }
        statusTopRow.addView(
            statusTextCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        )
        statusTopRow.addView(masterSwitch)
        statusCard.addView(statusTopRow)

        val hudBadge = TextView(this).apply {
            text = "Volume OSD is automatically suppressed whenever a remapped button/combo is triggered."
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
            textSize = 12f
        }
        statusCard.addView(
            hudBadge,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )

        statusActionBtn = Button(this).apply {
            text = "Enable Accessibility Service"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_on_accent))
            setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_button_primary)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { openAccessibilitySettings() }
        }
        statusCard.addView(
            statusActionBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )
        root.addView(
            statusCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        )

        // Quick Presets Strip
        val presetsLabel = TextView(this).apply {
            text = "QUICK PRESETS"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
        }
        root.addView(
            presetsLabel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        )

        val presetsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val presetsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        presetsScroll.addView(presetsRow)

        fun addPresetChip(label: String, onClick: () -> Unit) {
            val chip = TextView(this).apply {
                text = label
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_blue))
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(R.drawable.bg_pill)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener { onClick() }
            }
            presetsRow.addView(
                chip,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            )
        }

        addPresetChip("Vol+ & Vol− Tap → Pick App") {
            AppPickerDialog.show(this) { pkg, label ->
                MappingRepository.upsertMapping(
                    this,
                    ButtonMapping(
                        trigger = TriggerSpec(ButtonCombination.VOLUME_UP_DOWN, GestureOperation.TAP),
                        action = ShortcutAction(ActionType.LAUNCH_APP, pkg, label),
                        enabled = true
                    )
                )
                Toast.makeText(this, "Mapped Vol+ & Vol− Tap → $label", Toast.LENGTH_SHORT).show()
                renderDashboard()
            }
        }
        addPresetChip("Vol+ Hold → Flashlight") {
            MappingRepository.upsertMapping(
                this,
                ButtonMapping(
                    trigger = TriggerSpec(ButtonCombination.VOLUME_UP, GestureOperation.HOLD),
                    action = ShortcutAction(ActionType.TOGGLE_FLASHLIGHT),
                    enabled = true
                )
            )
            Toast.makeText(this, "Mapped Vol+ Hold → Flashlight", Toast.LENGTH_SHORT).show()
            renderDashboard()
        }
        addPresetChip("Vol− Double Tap → Play/Pause") {
            MappingRepository.upsertMapping(
                this,
                ButtonMapping(
                    trigger = TriggerSpec(ButtonCombination.VOLUME_DOWN, GestureOperation.DOUBLE_TAP),
                    action = ShortcutAction(ActionType.MEDIA_PLAY_PAUSE),
                    enabled = true
                )
            )
            Toast.makeText(this, "Mapped Vol− Double Tap → Play/Pause", Toast.LENGTH_SHORT).show()
            renderDashboard()
        }
        addPresetChip("Power Triple Tap → Camera") {
            MappingRepository.upsertMapping(
                this,
                ButtonMapping(
                    trigger = TriggerSpec(ButtonCombination.POWER, GestureOperation.TRIPLE_TAP),
                    action = ShortcutAction(ActionType.OPEN_CAMERA),
                    enabled = true
                )
            )
            Toast.makeText(this, "Mapped Power Triple Tap → Camera", Toast.LENGTH_SHORT).show()
            renderDashboard()
        }
        root.addView(
            presetsScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        )

        // Summary line + Filter Pills
        summaryStatsText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 12f
        }
        root.addView(
            summaryStatsText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        )

        val filterScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        filterScroll.addView(filterRow)
        root.addView(
            filterScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        )

        // 6×5 Trigger Matrix Container
        matrixContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(
            matrixContainer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        )

        // Live Event Feed Card
        val logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val logHeader = TextView(this).apply {
            text = "RECENT INTERCEPTED EVENTS"
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 11.5f
            setTypeface(typeface, Typeface.BOLD)
        }
        eventLogText = TextView(this).apply {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_green))
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
        }
        logCard.addView(logHeader)
        logCard.addView(
            eventLogText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        )
        root.addView(logCard)

        return scrollView
    }

    private fun renderDashboard() {
        val settings = MappingRepository.getSettings(this)
        val mappingMap = MappingRepository.getMappingMap(this)
        val activeCount = mappingMap.values.count { it.enabled }
        val serviceActive = isAccessibilityServiceEnabledInSettings(this)

        masterSwitch.isChecked = settings.masterEnabled

        if (serviceActive && settings.masterEnabled) {
            statusCard.setBackgroundResource(R.drawable.bg_card_active)
            statusTitle.text = "Service Active & Intercepting"
            statusTitle.setTextColor(ContextCompat.getColor(this, R.color.accent_green))
            statusSubtitle.text =
                "Chord: ${settings.timing.chordWindowMs}ms • Multi-tap: ${settings.timing.multiTapWindowMs}ms • Hold: ${settings.timing.holdDurationMs}ms"
            statusActionBtn.visibility = View.GONE
        } else if (serviceActive && !settings.masterEnabled) {
            statusCard.setBackgroundResource(R.drawable.bg_card)
            statusTitle.text = "Remapping Paused"
            statusTitle.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            statusSubtitle.text = "All hardware buttons pass directly through to Android."
            statusActionBtn.visibility = View.GONE
        } else {
            statusCard.setBackgroundResource(R.drawable.bg_card_warning)
            statusTitle.text = "Accessibility Service Not Enabled"
            statusTitle.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
            statusSubtitle.text =
                "Enable 'Pixel Button Remapper' in Accessibility Settings to intercept Volume keys and suppress the volume HUD."
            statusActionBtn.visibility = View.VISIBLE
        }

        summaryStatsText.text =
            "TRIGGER MATRIX • $activeCount active of 30 slots (6 combinations × 5 operations)"

        renderFilterPills()
        renderMatrix(mappingMap)
    }

    private fun renderFilterPills() {
        filterRow.removeAllViews()
        for (mode in FilterMode.values()) {
            val isSelected = mode == selectedFilter
            val pill = TextView(this).apply {
                text = mode.label
                textSize = 12.5f
                setTypeface(typeface, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (isSelected) R.color.text_on_accent else R.color.text_primary
                    )
                )
                setBackgroundResource(if (isSelected) R.drawable.bg_pill_selected else R.drawable.bg_pill)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setOnClickListener {
                    selectedFilter = mode
                    renderDashboard()
                }
            }
            filterRow.addView(
                pill,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            )
        }
    }

    private fun renderMatrix(mappingMap: Map<TriggerSpec, ButtonMapping>) {
        matrixContainer.removeAllViews()

        // Put the signature Volume Up + Volume Down combo at the very top when showing All!
        val orderedCombos = listOf(
            ButtonCombination.VOLUME_UP_DOWN,
            ButtonCombination.VOLUME_UP,
            ButtonCombination.VOLUME_DOWN,
            ButtonCombination.POWER,
            ButtonCombination.POWER_VOLUME_UP,
            ButtonCombination.POWER_VOLUME_DOWN
        )

        val visibleCombos = when (selectedFilter) {
            FilterMode.ALL, FilterMode.ACTIVE -> orderedCombos
            FilterMode.VOLUME_UP_DOWN -> listOf(ButtonCombination.VOLUME_UP_DOWN)
            FilterMode.VOLUME_UP -> listOf(ButtonCombination.VOLUME_UP)
            FilterMode.VOLUME_DOWN -> listOf(ButtonCombination.VOLUME_DOWN)
            FilterMode.POWER -> listOf(ButtonCombination.POWER)
            FilterMode.POWER_VOLUME_UP -> listOf(ButtonCombination.POWER_VOLUME_UP)
            FilterMode.POWER_VOLUME_DOWN -> listOf(ButtonCombination.POWER_VOLUME_DOWN)
        }

        var shownAnyCard = false

        for (combo in visibleCombos) {
            val operations = GestureOperation.values().filter { op ->
                if (selectedFilter == FilterMode.ACTIVE) {
                    mappingMap[TriggerSpec(combo, op)]?.enabled == true
                } else {
                    true
                }
            }
            if (operations.isEmpty()) continue
            shownAnyCard = true

            val mappedInCombo = GestureOperation.values().count { op ->
                mappingMap[TriggerSpec(combo, op)]?.enabled == true
            }

            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(if (mappedInCombo > 0) R.drawable.bg_card_active else R.drawable.bg_card)
                setPadding(dp(14), dp(12), dp(14), dp(10))
            }

            val cardHeader = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val comboTitle = TextView(this).apply {
                text = combo.displayName
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 15.5f
                setTypeface(typeface, Typeface.BOLD)
            }
            val countPill = TextView(this).apply {
                text = if (combo.isChord) "2-Key Chord • $mappedInCombo/5" else "Single Key • $mappedInCombo/5"
                textSize = 11.5f
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (mappedInCombo > 0) R.color.accent_green else R.color.text_secondary
                    )
                )
            }
            cardHeader.addView(
                comboTitle,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            cardHeader.addView(countPill)
            card.addView(
                cardHeader,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            )

            for (op in operations) {
                val trigger = TriggerSpec(combo, op)
                val mapping = mappingMap[trigger]
                card.addView(buildOperationRow(trigger, mapping))
            }

            matrixContainer.addView(
                card,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            )
        }

        if (!shownAnyCard) {
            val empty = TextView(this).apply {
                text = "No active shortcuts match this filter. Switch to 'All (30)' or tap a Quick Preset above."
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                textSize = 13.5f
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            matrixContainer.addView(empty)
        }
    }

    private fun buildOperationRow(trigger: TriggerSpec, mapping: ButtonMapping?): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_button_secondary)
            setPadding(dp(12), dp(10), dp(10), dp(10))
            setOnClickListener {
                ShortcutEditorDialog.show(this@MainActivity, trigger, mapping) {
                    renderDashboard()
                }
            }
        }

        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val opLabel = TextView(this).apply {
            text = trigger.operation.displayName
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        }
        val actionLabel = TextView(this).apply {
            text = mapping?.action?.summary() ?: "Not assigned — tap to configure"
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    when {
                        mapping == null -> R.color.text_secondary
                        mapping.enabled -> R.color.accent_blue
                        else -> R.color.text_secondary
                    }
                )
            )
            textSize = 12.5f
        }
        leftCol.addView(opLabel)
        leftCol.addView(actionLabel)

        row.addView(
            leftCol,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        )

        if (mapping != null) {
            val toggle = Switch(this).apply {
                isChecked = mapping.enabled
                setOnCheckedChangeListener { _, isChecked ->
                    MappingRepository.setMappingEnabled(this@MainActivity, trigger, isChecked)
                }
            }
            row.addView(toggle)
        } else {
            val addHint = TextView(this).apply {
                text = "+ Set"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.accent_blue))
                textSize = 12.5f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(8), dp(4), dp(6), dp(4))
            }
            row.addView(addHint)
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            )
        }
    }

    private fun renderLogs(logs: List<String>) {
        eventLogText.text = if (logs.isEmpty()) {
            "No shortcuts triggered yet. Enable the Accessibility Service and press Vol+ & Vol− together!"
        } else {
            logs.take(10).joinToString("\n")
        }
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure {
            Toast.makeText(
                this,
                "Open Android Settings → Accessibility → Pixel Button Remapper",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
