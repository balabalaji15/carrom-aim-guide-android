package com.carromguide.app.ui

import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carromguide.app.model.AimSession
import com.carromguide.app.theme.CarromTheme

@Composable
fun HomeScreen(
    session: AimSession,
    onOpenAssistant: () -> Unit,
    onOpenLive: () -> Unit,
    onOpenCalibrate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, _, _ ->
                        decoder.isMutableRequired = true
                    }
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                }
                session.importBitmap(bmp)
                onOpenAssistant()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CarromTheme.Background)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "CARROM AIM GUIDE",
            color = CarromTheme.Lime,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.6.sp
        )
        Text(
            text = "Android Port",
            color = CarromTheme.TextPrimary,
            fontSize = 32.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Text(
            text = "Real-time board & coin detection, multi-coin chain collisions, ghost-ball prediction, and a transparent floating overlay.",
            color = CarromTheme.TextSecondary,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )

        // Hero Live Overlay card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1D2912), CarromTheme.Surface)
                    )
                )
                .border(1.dp, CarromTheme.Lime.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                .padding(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Layers, contentDescription = null, tint = CarromTheme.Lime, modifier = Modifier.size(28.dp))
                    Text("Live Transparent Overlay", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    "Uses MediaProjection + WindowManager to draw smooth aim lines, ghost balls, and coin trajectories directly above your board while you play.",
                    color = CarromTheme.TextSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
                Button(
                    onClick = onOpenLive,
                    colors = ButtonDefaults.buttonColors(containerColor = CarromTheme.Lime, contentColor = CarromTheme.Ink),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text("Open Live Overlay", fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.PhotoLibrary,
                title = "Import",
                subtitle = "Pick screenshot",
                accent = CarromTheme.Cyan,
                onClick = { picker.launch("image/*") }
            )
            ActionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.AutoFixHigh,
                title = "Demo Board",
                subtitle = "Practice & play",
                accent = CarromTheme.Amber,
                onClick = {
                    session.loadDemoBoard()
                    onOpenAssistant()
                }
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.CropFree,
                title = "Calibrate",
                subtitle = "Adjust 4 corners",
                accent = CarromTheme.Mint,
                onClick = onOpenCalibrate
            )
            ActionCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Settings,
                title = "Settings",
                subtitle = "Lines & physics",
                accent = CarromTheme.Blue,
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun ActionCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(CarromTheme.Surface)
            .border(1.dp, CarromTheme.Stroke, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = accent)
        }
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(subtitle, color = CarromTheme.TextSecondary, fontSize = 12.sp)
    }
}
