package com.carromguide.app.data

import android.content.Context
import android.content.SharedPreferences
import com.carromguide.engine.AimSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persists [AimSettings] and app preferences in SharedPreferences. */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("carrom_aim_guide_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AimSettings> = _settings.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(prefs.getBoolean(KEY_HAPTICS, true))
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    private fun loadSettings(): AimSettings {
        val d = AimSettings.DEFAULT
        return AimSettings(
            lineColorHex = prefs.getString(KEY_COLOR, d.lineColorHex) ?: d.lineColorHex,
            lineWidth = prefs.getFloat(KEY_WIDTH, d.lineWidth.toFloat()).toDouble(),
            lineOpacity = prefs.getFloat(KEY_OPACITY, d.lineOpacity.toFloat()).toDouble(),
            guideLength = prefs.getFloat(KEY_LENGTH, d.guideLength.toFloat()).toDouble(),
            showArrow = prefs.getBoolean(KEY_ARROW, d.showArrow),
            showTrajectories = prefs.getBoolean(KEY_TRAJECTORIES, d.showTrajectories),
            showCollisionPrediction = prefs.getBoolean(KEY_COLLISIONS, d.showCollisionPrediction),
            showReboundPrediction = prefs.getBoolean(KEY_REBOUNDS, d.showReboundPrediction),
            reboundCount = prefs.getInt(KEY_REBOUND_COUNT, d.reboundCount),
            showLabels = prefs.getBoolean(KEY_LABELS, d.showLabels),
            sensitivity = prefs.getFloat(KEY_SENSITIVITY, d.sensitivity.toFloat()).toDouble(),
            pocketRadius = prefs.getFloat(KEY_POCKET_RADIUS, d.pocketRadius.toFloat()).toDouble(),
            pocketInset = prefs.getFloat(KEY_POCKET_INSET, d.pocketInset.toFloat()).toDouble()
        ).sanitized()
    }

    fun update(transform: (AimSettings) -> AimSettings) {
        val next = transform(_settings.value).sanitized()
        _settings.value = next
        prefs.edit()
            .putString(KEY_COLOR, next.lineColorHex)
            .putFloat(KEY_WIDTH, next.lineWidth.toFloat())
            .putFloat(KEY_OPACITY, next.lineOpacity.toFloat())
            .putFloat(KEY_LENGTH, next.guideLength.toFloat())
            .putBoolean(KEY_ARROW, next.showArrow)
            .putBoolean(KEY_TRAJECTORIES, next.showTrajectories)
            .putBoolean(KEY_COLLISIONS, next.showCollisionPrediction)
            .putBoolean(KEY_REBOUNDS, next.showReboundPrediction)
            .putInt(KEY_REBOUND_COUNT, next.reboundCount)
            .putBoolean(KEY_LABELS, next.showLabels)
            .putFloat(KEY_SENSITIVITY, next.sensitivity.toFloat())
            .putFloat(KEY_POCKET_RADIUS, next.pocketRadius.toFloat())
            .putFloat(KEY_POCKET_INSET, next.pocketInset.toFloat())
            .apply()
    }

    fun setHapticsEnabled(enabled: Boolean) {
        _hapticsEnabled.value = enabled
        prefs.edit().putBoolean(KEY_HAPTICS, enabled).apply()
    }

    fun resetDefaults() {
        update { AimSettings.DEFAULT }
        setHapticsEnabled(true)
    }

    companion object {
        private const val KEY_COLOR = "line_color"
        private const val KEY_WIDTH = "line_width"
        private const val KEY_OPACITY = "line_opacity"
        private const val KEY_LENGTH = "guide_length"
        private const val KEY_ARROW = "show_arrow"
        private const val KEY_TRAJECTORIES = "show_trajectories"
        private const val KEY_COLLISIONS = "show_collisions"
        private const val KEY_REBOUNDS = "show_rebounds"
        private const val KEY_REBOUND_COUNT = "rebound_count"
        private const val KEY_LABELS = "show_labels"
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_POCKET_RADIUS = "pocket_radius"
        private const val KEY_POCKET_INSET = "pocket_inset"
        private const val KEY_HAPTICS = "haptics_enabled"
    }
}
