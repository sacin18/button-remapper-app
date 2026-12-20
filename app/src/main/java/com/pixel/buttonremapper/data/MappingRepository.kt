package com.pixel.buttonremapper.data

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import com.pixel.buttonremapper.model.ActionType
import com.pixel.buttonremapper.model.ButtonCombination
import com.pixel.buttonremapper.model.ButtonMapping
import com.pixel.buttonremapper.model.GestureOperation
import com.pixel.buttonremapper.model.RemapperSettings
import com.pixel.buttonremapper.model.ShortcutAction
import com.pixel.buttonremapper.model.TimingConfig
import com.pixel.buttonremapper.model.TriggerSpec
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Shared singleton repository persisting button mappings and timing settings in SharedPreferences
 * and broadcasting live configuration/event updates to both the AccessibilityService and UI.
 */
object MappingRepository {
    private const val PREFS_NAME = "pixel_button_remapper_prefs"
    private const val KEY_INITIALIZED = "initialized_v1"
    private const val KEY_MAPPINGS_JSON = "mappings_json"
    private const val KEY_MASTER_ENABLED = "master_enabled"
    private const val KEY_HAPTIC_FEEDBACK = "haptic_feedback"
    private const val KEY_SHOW_VOLUME_UI_FALLBACK = "show_volume_ui_fallback"
    private const val KEY_POWER_SCREEN_TOGGLE = "power_screen_toggle"
    private const val KEY_CHORD_WINDOW_MS = "chord_window_ms"
    private const val KEY_MULTI_TAP_WINDOW_MS = "multi_tap_window_ms"
    private const val KEY_HOLD_DURATION_MS = "hold_duration_ms"

    /**
     * Known Google Pay / Google Wallet package names (GPay India, Global Wallet, legacy GPay).
     */
    val GOOGLE_PAY_CANDIDATES = listOf(
        "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "com.google.android.apps.walletnfcrel" to "Google Wallet",
        "com.google.android.apps.gmoney" to "Google Pay"
    )

    private val configListeners = CopyOnWriteArrayList<() -> Unit>()
    private val logListeners = CopyOnWriteArrayList<(List<String>) -> Unit>()
    private val recentEvents = ArrayDeque<String>()
    private const val MAX_LOG_ENTRIES = 30

    @Volatile
    var isAccessibilityServiceConnected: Boolean = false
        private set

    fun setServiceConnected(connected: Boolean) {
        isAccessibilityServiceConnected = connected
        notifyConfigChanged()
    }

    fun addConfigListener(listener: () -> Unit) {
        if (!configListeners.contains(listener)) {
            configListeners.add(listener)
        }
    }

    fun removeConfigListener(listener: () -> Unit) {
        configListeners.remove(listener)
    }

    fun addLogListener(listener: (List<String>) -> Unit) {
        if (!logListeners.contains(listener)) {
            logListeners.add(listener)
        }
    }

    fun removeLogListener(listener: (List<String>) -> Unit) {
        logListeners.remove(listener)
    }

    fun recordEvent(message: String) {
        val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        synchronized(recentEvents) {
            recentEvents.addFirst("[$stamp] $message")
            while (recentEvents.size > MAX_LOG_ENTRIES) {
                recentEvents.removeLast()
            }
        }
        val snapshot = getRecentEvents()
        logListeners.forEach { it(snapshot) }
    }

    fun getRecentEvents(): List<String> = synchronized(recentEvents) {
        recentEvents.toList()
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Seeds sensible starter mapping on first launch:
     * Volume Up + Volume Down (Tap) -> Google Pay / Google Wallet (auto-detected if installed).
     */
    fun ensureDefaults(context: Context) {
        val sp = prefs(context)
        if (sp.getBoolean(KEY_INITIALIZED, false)) return

        val (gpayPkg, gpayLabel) = detectGooglePayPackage(context.packageManager)
        val starter = listOf(
            ButtonMapping(
                trigger = TriggerSpec(ButtonCombination.VOLUME_UP_DOWN, GestureOperation.TAP),
                action = ShortcutAction(
                    type = ActionType.LAUNCH_APP,
                    packageName = gpayPkg,
                    appLabel = gpayLabel
                ),
                enabled = true
            )
        )
        saveMappings(context, starter)
        sp.edit().putBoolean(KEY_INITIALIZED, true).apply()
    }

    fun detectGooglePayPackage(pm: PackageManager): Pair<String, String> {
        for ((pkg, fallbackLabel) in GOOGLE_PAY_CANDIDATES) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                val label = runCatching {
                    val info = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(info).toString()
                }.getOrDefault(fallbackLabel)
                return pkg to label
            }
        }
        // Default to GPay India package name so the user can see and edit it immediately
        return GOOGLE_PAY_CANDIDATES.first()
    }

    fun getMappings(context: Context): List<ButtonMapping> {
        ensureDefaults(context)
        val raw = prefs(context).getString(KEY_MAPPINGS_JSON, null) ?: return emptyList()
        return parseMappingsJson(raw)
    }

    fun getMappingMap(context: Context): Map<TriggerSpec, ButtonMapping> =
        getMappings(context).associateBy { it.trigger }

    fun getEnabledMappingsMap(context: Context): Map<TriggerSpec, ButtonMapping> =
        getMappings(context).filter { it.enabled }.associateBy { it.trigger }

    fun upsertMapping(context: Context, mapping: ButtonMapping) {
        val current = getMappings(context).toMutableList()
        val idx = current.indexOfFirst { it.trigger == mapping.trigger }
        if (idx >= 0) {
            current[idx] = mapping
        } else {
            current.add(mapping)
        }
        saveMappings(context, current)
    }

    fun removeMapping(context: Context, trigger: TriggerSpec) {
        val current = getMappings(context).filterNot { it.trigger == trigger }
        saveMappings(context, current)
    }

    fun setMappingEnabled(context: Context, trigger: TriggerSpec, enabled: Boolean) {
        val current = getMappings(context).map {
            if (it.trigger == trigger) it.copy(enabled = enabled) else it
        }
        saveMappings(context, current)
    }

    fun saveMappings(context: Context, mappings: List<ButtonMapping>) {
        val json = serializeMappingsJson(mappings)
        prefs(context).edit().putString(KEY_MAPPINGS_JSON, json).apply()
        notifyConfigChanged()
    }

    fun getSettings(context: Context): RemapperSettings {
        val sp = prefs(context)
        return RemapperSettings(
            masterEnabled = sp.getBoolean(KEY_MASTER_ENABLED, true),
            hapticFeedback = sp.getBoolean(KEY_HAPTIC_FEEDBACK, true),
            showVolumeUiOnFallback = sp.getBoolean(KEY_SHOW_VOLUME_UI_FALLBACK, true),
            powerScreenToggleEnabled = sp.getBoolean(KEY_POWER_SCREEN_TOGGLE, false),
            timing = TimingConfig(
                chordWindowMs = sp.getLong(KEY_CHORD_WINDOW_MS, 140L),
                multiTapWindowMs = sp.getLong(KEY_MULTI_TAP_WINDOW_MS, 320L),
                holdDurationMs = sp.getLong(KEY_HOLD_DURATION_MS, 450L)
            )
        )
    }

    fun saveSettings(context: Context, settings: RemapperSettings) {
        prefs(context).edit()
            .putBoolean(KEY_MASTER_ENABLED, settings.masterEnabled)
            .putBoolean(KEY_HAPTIC_FEEDBACK, settings.hapticFeedback)
            .putBoolean(KEY_SHOW_VOLUME_UI_FALLBACK, settings.showVolumeUiOnFallback)
            .putBoolean(KEY_POWER_SCREEN_TOGGLE, settings.powerScreenToggleEnabled)
            .putLong(KEY_CHORD_WINDOW_MS, settings.timing.chordWindowMs)
            .putLong(KEY_MULTI_TAP_WINDOW_MS, settings.timing.multiTapWindowMs)
            .putLong(KEY_HOLD_DURATION_MS, settings.timing.holdDurationMs)
            .apply()
        notifyConfigChanged()
    }

    fun setMasterEnabled(context: Context, enabled: Boolean) {
        val current = getSettings(context)
        saveSettings(context, current.copy(masterEnabled = enabled))
    }

    private fun notifyConfigChanged() {
        configListeners.forEach { it() }
    }

    private fun serializeMappingsJson(mappings: List<ButtonMapping>): String {
        val arr = JSONArray()
        for (m in mappings) {
            val obj = JSONObject()
            obj.put("trigger", m.trigger.storageKey)
            obj.put("actionType", m.action.type.name)
            obj.put("packageName", m.action.packageName ?: JSONObject.NULL)
            obj.put("appLabel", m.action.appLabel ?: JSONObject.NULL)
            obj.put("enabled", m.enabled)
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun parseMappingsJson(raw: String): List<ButtonMapping> {
        val result = mutableListOf<ButtonMapping>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val trigger = TriggerSpec.fromStorageKey(obj.optString("trigger")) ?: continue
                val actionType = runCatching {
                    ActionType.valueOf(obj.optString("actionType"))
                }.getOrNull() ?: continue
                val pkg = if (obj.isNull("packageName")) null else obj.optString("packageName")
                val label = if (obj.isNull("appLabel")) null else obj.optString("appLabel")
                val enabled = obj.optBoolean("enabled", true)
                result.add(
                    ButtonMapping(
                        trigger = trigger,
                        action = ShortcutAction(actionType, pkg, label),
                        enabled = enabled
                    )
                )
            }
        }
        return result
    }
}
