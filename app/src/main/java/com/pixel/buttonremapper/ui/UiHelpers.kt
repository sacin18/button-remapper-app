package com.pixel.buttonremapper.ui

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.TypedValue
import com.pixel.buttonremapper.data.MappingRepository
import com.pixel.buttonremapper.service.ButtonRemapperAccessibilityService

internal fun Context.dp(value: Int): Int =
    TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

internal fun isAccessibilityServiceEnabledInSettings(context: Context): Boolean {
    if (MappingRepository.isAccessibilityServiceConnected) return true
    val expected = ComponentName(context, ButtonRemapperAccessibilityService::class.java)
        .flattenToString()
    val enabledServices = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabledServices.split(':').any { entry ->
        entry.equals(expected, ignoreCase = true) ||
            entry.endsWith("/${ButtonRemapperAccessibilityService::class.java.name}", ignoreCase = true)
    }
}
