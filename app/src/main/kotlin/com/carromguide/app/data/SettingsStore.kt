package com.carromguide.app.data

import android.content.Context
import android.content.SharedPreferences
import com.carromguide.engine.AimSettings
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.Vec2
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persists [AimSettings], haptics, and manually locked live pocket/board corners. */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("carrom_aim_guide_prefs", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AimSettings> = _settings.asStateFlow()

    private val _hapticsEnabled = MutableStateFlow(prefs.getBoolean(KEY_HAPTICS, true))
    val hapticsEnabled: StateFlow<Boolean> = _hapticsEnabled.asStateFlow()

    private val _lockedQuad = MutableStateFlow(loadLockedQuad())
    val lockedQuad: StateFlow<BoardQuad?> = _lockedQuad.asStateFlow()

    private fun loadLockedQuad(): BoardQuad? {
        if (!prefs.getBoolean(KEY_QUAD_LOCKED, false)) return null
        val tlx = prefs.getFloat("q_tlx", -1f).toDouble()
        val tly = prefs.getFloat("q_tly", -1f).toDouble()
        val trx = prefs.getFloat("q_trx", -1f).toDouble()
        val tryY = prefs.getFloat("q_try", -1f).toDouble()
        val brx = prefs.getFloat("q_brx", -1f).toDouble()
        val bry = prefs.getFloat("q_bry", -1f).toDouble()
        val blx = prefs.getFloat("q_blx", -1f).toDouble()
        val bly = prefs.getFloat("q_bly", -1f).toDouble()
        if (listOf(tlx, tly, trx, tryY, brx, bry, blx, bly).any { it < 0.0 || it > 1.0 }) return null
        val quad = BoardQuad(Vec2(tlx, tly), Vec2(trx, tryY), Vec2(brx, bry), Vec2(blx, bly))
        return if (quad.isConvex) quad else null
    }

    fun setLockedQuad(quad: BoardQuad?) {
        _lockedQuad.value = quad
        val editor = prefs.edit()
        if (quad == null) {
            editor.putBoolean(KEY_QUAD_LOCKED, false)
        } else {
            editor.putBoolean(KEY_QUAD_LOCKED, true)
                .putFloat("q_tlx", quad.topLeft.x.toFloat())
                .putFloat("q_tly", quad.topLeft.y.toFloat())
                .putFloat("q_trx", quad.topRight.x.toFloat())
                .putFloat("q_try", quad.topRight.y.toFloat())
                .putFloat("q_brx", quad.bottomRight.x.toFloat())
                .putFloat("q_bry", quad.bottomRight.y.toFloat())
                .putFloat("q_blx", quad.bottomLeft.x.toFloat())
                .putFloat("q_bly", quad.bottomLeft.y.toFloat())
        }
        editor.apply()
    }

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
        private const val KEY_QUAD_LOCKED = "quad_locked"
    }
}
