package com.pixel.buttonremapper.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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
 * Dialog for editing or creating a shortcut mapping for any of the 30 trigger slots.
 */
object ShortcutEditorDialog {

    fun show(
        context: Context,
        trigger: TriggerSpec,
        existing: ButtonMapping?,
        onSaved: () -> Unit
    ) {
        val scroll = ScrollView(context).apply {
            setBackgroundColor(ContextCompat.getColor(context, R.color.bg_surface))
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(18), context.dp(16), context.dp(18), context.dp(16))
        }
        scroll.addView(container)

        val badge = TextView(context).apply {
            text = "${trigger.combination.displayName}  •  ${trigger.operation.displayName}"
            setTextColor(ContextCompat.getColor(context, R.color.text_on_accent))
            setTypeface(typeface, Typeface.BOLD)
            textSize = 13f
            setBackgroundResource(R.drawable.bg_pill_selected)
            setPadding(context.dp(14), context.dp(6), context.dp(14), context.dp(6))
        }
        container.addView(
            badge,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(10) }
        )

        val opDesc = TextView(context).apply {
            text = "Gesture: ${trigger.operation.description}"
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 13f
        }
        container.addView(
            opDesc,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(14) }
        )

        // Transparent note when configuring Power button triggers on stock Google Pixel
        if (trigger.combination.requiresPowerButton) {
            val powerNote = TextView(context).apply {
                text = when {
                    trigger.combination == ButtonCombination.POWER &&
                        trigger.operation == GestureOperation.HOLD ->
                        "Pixel Tip: On stock Pixel, set Settings → System → Gestures → Press & hold power button to Digital Assistant and choose Pixel Button Remapper as default assistant to run this Hold shortcut natively."
                    trigger.combination == ButtonCombination.POWER &&
                        (trigger.operation == GestureOperation.DOUBLE_TAP ||
                            trigger.operation == GestureOperation.TRIPLE_TAP) ->
                        "Pixel Tip: Stock Android restricts raw Power key interception. Enable 'Stock Pixel Power Multi-Tap Detector' in Settings to trigger this via rapid screen on/off presses."
                    else ->
                        "Pixel Note: Stock unrooted Android intercepts raw Power key chords at OS level (Screenshot / Power Menu). This rule executes automatically on devices/ROMs that forward KEYCODE_POWER to Accessibility, and can be tested in the Live Simulator."
                }
                setTextColor(ContextCompat.getColor(context, R.color.accent_amber))
                textSize = 12f
                setBackgroundResource(R.drawable.bg_card_warning)
                setPadding(context.dp(12), context.dp(10), context.dp(12), context.dp(10))
            }
            container.addView(
                powerNote,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = context.dp(14) }
            )
        }

        val actionLabel = TextView(context).apply {
            text = "Action"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setTypeface(typeface, Typeface.BOLD)
            textSize = 14f
        }
        container.addView(
            actionLabel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(6) }
        )

        val actionTypes = ActionType.values().toList()
        val spinnerLabels = actionTypes.map { "${it.displayName} — ${it.description}" }
        val spinner = Spinner(context).apply {
            setBackgroundResource(R.drawable.bg_button_secondary)
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                spinnerLabels
            )
        }
        val initialType = existing?.action?.type ?: ActionType.LAUNCH_APP
        spinner.setSelection(actionTypes.indexOf(initialType).coerceAtLeast(0))
        container.addView(
            spinner,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(14) }
        )

        // App selection section (visible only when LAUNCH_APP is selected)
        var selectedPackage: String? = existing?.action?.packageName
        var selectedAppLabel: String? = existing?.action?.appLabel

        val appSection = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
        }

        val selectedAppText = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        }
        val selectedPkgText = TextView(context).apply {
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            textSize = 12f
        }
        fun refreshSelectedAppUi() {
            selectedAppText.text = selectedAppLabel ?: "No app chosen yet"
            selectedPkgText.text = selectedPackage ?: "Tap 'Choose Installed App' below"
        }
        refreshSelectedAppUi()

        appSection.addView(selectedAppText)
        appSection.addView(
            selectedPkgText,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(10) }
        )

        val appBtnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val pickAppBtn = Button(context).apply {
            text = "Choose Installed App"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(context, R.color.text_on_accent))
            setBackgroundResource(R.drawable.bg_button_primary)
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
            setOnClickListener {
                AppPickerDialog.show(context) { pkg, label ->
                    selectedPackage = pkg
                    selectedAppLabel = label
                    refreshSelectedAppUi()
                }
            }
        }
        val gpayBtn = Button(context).apply {
            text = "Google Pay"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(context, R.color.accent_blue))
            setBackgroundResource(R.drawable.bg_button_secondary)
            setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
            setOnClickListener {
                val (pkg, label) = MappingRepository.detectGooglePayPackage(context.packageManager)
                selectedPackage = pkg
                selectedAppLabel = label
                refreshSelectedAppUi()
            }
        }

        appBtnRow.addView(
            pickAppBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(8)
            }
        )
        appBtnRow.addView(
            gpayBtn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        appSection.addView(appBtnRow)

        container.addView(
            appSection,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(14) }
        )

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val type = actionTypes[pos]
                appSection.visibility = if (type.requiresAppSelection) View.VISIBLE else View.GONE
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        appSection.visibility = if (initialType.requiresAppSelection) View.VISIBLE else View.GONE

        val enabledCheck = CheckBox(context).apply {
            text = "Shortcut enabled"
            setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            isChecked = existing?.enabled ?: true
        }
        container.addView(enabledCheck)

        val builder = AlertDialog.Builder(context)
            .setTitle(if (existing == null) "Assign Shortcut" else "Edit Shortcut")
            .setView(scroll)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)

        if (existing != null) {
            builder.setNeutralButton("Remove") { _, _ ->
                MappingRepository.removeMapping(context, trigger)
                onSaved()
            }
        }

        val dialog = builder.create()
        dialog.show()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val chosenType = actionTypes[spinner.selectedItemPosition]
            if (chosenType.requiresAppSelection && selectedPackage.isNullOrBlank()) {
                Toast.makeText(context, "Please select an app to launch", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val mapping = ButtonMapping(
                trigger = trigger,
                action = ShortcutAction(
                    type = chosenType,
                    packageName = if (chosenType.requiresAppSelection) selectedPackage else null,
                    appLabel = if (chosenType.requiresAppSelection) selectedAppLabel else null
                ),
                enabled = enabledCheck.isChecked
            )
            MappingRepository.upsertMapping(context, mapping)
            dialog.dismiss()
            onSaved()
        }
    }
}
