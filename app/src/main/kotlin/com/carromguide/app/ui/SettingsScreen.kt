package com.carromguide.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carromguide.app.data.SettingsStore
import com.carromguide.app.model.AimSession
import com.carromguide.app.theme.CarromTheme
import com.carromguide.app.theme.parseHexColor
import com.carromguide.engine.AimSettings

@Composable
fun SettingsScreen(settingsStore: SettingsStore, session: AimSession) {
    val s by settingsStore.settings.collectAsState()
    val haptics by settingsStore.hapticsEnabled.collectAsState()

    fun update(block: (AimSettings) -> AimSettings) {
        settingsStore.update(block)
        session.refreshForSettings()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CarromTheme.Background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Aiming Settings", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)

        // Color presets
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CarromTheme.Surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Line Color", color = Color.White, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AimSettings.LINE_COLOR_PRESETS.forEach { hex ->
                    val color = parseHexColor(hex)
                    val selected = s.lineColorHex.equals(hex, ignoreCase = true)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(color)
                            .border(if (selected) 3.dp else 1.dp, if (selected) Color.White else Color.Transparent, CircleShape)
                            .clickable { update { it.copy(lineColorHex = hex) } }
                    )
                }
            }
        }

        // Sliders
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CarromTheme.Surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingSlider("Line Width", "${"%.1f".format(s.lineWidth)} dp", s.lineWidth.toFloat(), 1f..10f) { v ->
                update { it.copy(lineWidth = v.toDouble()) }
            }
            SettingSlider("Line Opacity", "${(s.lineOpacity * 100).toInt()}%", s.lineOpacity.toFloat(), 0.15f..1f) { v ->
                update { it.copy(lineOpacity = v.toDouble()) }
            }
            SettingSlider("Guide Length", "${s.guideLength.toInt()}", s.guideLength.toFloat(), 150f..1500f) { v ->
                update { it.copy(guideLength = v.toDouble()) }
            }
            SettingSlider("Rebound Count", "${s.reboundCount}", s.reboundCount.toFloat(), 0f..3f) { v ->
                update { it.copy(reboundCount = v.toInt()) }
            }
            SettingSlider("Pocket Radius", "${s.pocketRadius.toInt()}", s.pocketRadius.toFloat(), 20f..80f) { v ->
                update { it.copy(pocketRadius = v.toDouble()) }
            }
            SettingSlider("Pocket Inset", "${s.pocketInset.toInt()}", s.pocketInset.toFloat(), 20f..110f) { v ->
                update { it.copy(pocketInset = v.toDouble()) }
            }
        }

        // Toggles
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CarromTheme.Surface).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SettingToggle("Show Arrowheads", s.showArrow) { v -> update { it.copy(showArrow = v) } }
            SettingToggle("Show Trajectories", s.showTrajectories) { v -> update { it.copy(showTrajectories = v) } }
            SettingToggle("Collision & Chain Prediction", s.showCollisionPrediction) { v -> update { it.copy(showCollisionPrediction = v) } }
            SettingToggle("Cushion Rebounds", s.showReboundPrediction) { v -> update { it.copy(showReboundPrediction = v) } }
            SettingToggle("Show Labels (POT / cut°)", s.showLabels) { v -> update { it.copy(showLabels = v) } }
            SettingToggle("Haptic Feedback", haptics) { settingsStore.setHapticsEnabled(it) }
        }

        OutlinedButton(
            onClick = {
                settingsStore.resetDefaults()
                session.refreshForSettings()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Reset Defaults", color = CarromTheme.Coral)
        }
    }
}

@Composable
private fun SettingSlider(label: String, valueText: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = CarromTheme.TextSecondary, fontSize = 13.sp)
            Text(valueText, color = CarromTheme.Lime, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(thumbColor = CarromTheme.Lime, activeTrackColor = CarromTheme.Lime)
        )
    }
}

@Composable
private fun SettingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, fontSize = 14.sp)
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = CarromTheme.Ink, checkedTrackColor = CarromTheme.Lime)
        )
    }
}
