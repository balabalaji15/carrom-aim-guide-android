package com.carromguide.app.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carromguide.app.data.SettingsStore
import com.carromguide.app.live.LiveOverlayService
import com.carromguide.app.theme.CarromTheme

@Composable
fun LiveAssistScreen(settingsStore: SettingsStore) {
    val context = LocalContext.current
    val isRunning by LiveOverlayService.isRunning.collectAsState()
    val latest by LiveOverlayService.latestResult.collectAsState()
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    val projectionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            LiveOverlayService.start(context, result.resultCode, result.data!!)
        }
    }

    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasOverlayPermission = Settings.canDrawOverlays(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CarromTheme.Background)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Live Overlay Assist", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "On Android, this app renders a true transparent, touch-through overlay above your screen using MediaProjection + WindowManager.",
            color = CarromTheme.TextSecondary,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )

        // Status Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(CarromTheme.Surface)
                .border(1.dp, if (isRunning) CarromTheme.Mint else CarromTheme.Stroke, RoundedCornerShape(20.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (isRunning) "● ACTIVE — Detecting in real time" else "○ Idle",
                color = if (isRunning) CarromTheme.Mint else CarromTheme.TextSecondary,
                fontWeight = FontWeight.Bold
            )
            Text(latest.summary, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Board: ${if (latest.boardDetected) "Locked" else "Searching"}", color = CarromTheme.TextSecondary, fontSize = 12.sp)
                Text("Coins: ${latest.coins.size}", color = CarromTheme.TextSecondary, fontSize = 12.sp)
                Text("Striker: ${if (latest.striker != null) "Yes" else "No"}", color = CarromTheme.TextSecondary, fontSize = 12.sp)
            }
        }

        if (!hasOverlayPermission) {
            OutlinedButton(
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    overlayPermissionLauncher.launch(intent)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Grant 'Display over other apps' Permission")
            }
        }

        Button(
            onClick = {
                hasOverlayPermission = Settings.canDrawOverlays(context)
                if (isRunning) {
                    LiveOverlayService.stop(context)
                } else if (!hasOverlayPermission) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:${context.packageName}")
                    )
                    overlayPermissionLauncher.launch(intent)
                } else {
                    val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(mpm.createScreenCaptureIntent())
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isRunning) CarromTheme.Danger else CarromTheme.Lime,
                contentColor = if (isRunning) Color.White else CarromTheme.Ink
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (isRunning) "Stop Live Overlay" else "Start Live Overlay", fontWeight = FontWeight.Bold)
        }

        val lockedQuad by settingsStore.lockedQuad.collectAsState()
        if (lockedQuad != null) {
            OutlinedButton(
                onClick = { settingsStore.setLockedQuad(null) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Unlock / Reset Saved Pockets")
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(CarromTheme.SurfaceHigh)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("How it works", color = CarromTheme.Lime, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("1. Grant overlay permission once & tap Start Live Overlay.", color = CarromTheme.TextSecondary, fontSize = 12.sp)
            Text("2. On the game screen, tap SET → drag P1..P4 circles directly over the 4 pocket holes → tap SAVE.", color = CarromTheme.TextSecondary, fontSize = 12.sp)
            Text("3. Pockets stay 100% FIXED. Aim lines turn ON automatically whenever you drag/aim the striker!", color = CarromTheme.TextSecondary, fontSize = 12.sp)
            Text("4. Tap ALL / W / R / B to filter which coin trajectories to highlight.", color = CarromTheme.TextSecondary, fontSize = 12.sp)
        }
    }
}
