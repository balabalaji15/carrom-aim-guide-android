package com.carromguide.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.carromguide.app.theme.CarromAimGuideTheme
import com.carromguide.app.theme.CarromTheme
import com.carromguide.app.ui.AssistantScreen
import com.carromguide.app.ui.CalibrationScreen
import com.carromguide.app.ui.HomeScreen
import com.carromguide.app.ui.LiveAssistScreen
import com.carromguide.app.ui.SettingsScreen

enum class Dest(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Rounded.Home),
    ASSISTANT("assistant", "Aim", Icons.Rounded.AutoFixHigh),
    LIVE("live", "Live", Icons.Rounded.Layers),
    CALIBRATE("calibrate", "Calibrate", Icons.Rounded.CropFree),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as CarromAimGuideApp
        setContent {
            CarromAimGuideTheme {
                CarromAppShell(app)
            }
        }
    }
}

@Composable
private fun CarromAppShell(app: CarromAimGuideApp) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentDest = backStack?.destination

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(CarromTheme.Background),
        containerColor = CarromTheme.Background,
        bottomBar = {
            NavigationBar(containerColor = CarromTheme.Surface) {
                Dest.entries.forEach { dest ->
                    val selected = currentDest?.hierarchy?.any { it.route == dest.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = CarromTheme.Ink,
                            selectedTextColor = CarromTheme.Lime,
                            indicatorColor = CarromTheme.Lime,
                            unselectedIconColor = CarromTheme.TextSecondary,
                            unselectedTextColor = CarromTheme.TextSecondary
                        )
                    )
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Dest.HOME.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(Dest.HOME.route) {
                HomeScreen(
                    session = app.session,
                    onOpenAssistant = { navController.navigate(Dest.ASSISTANT.route) },
                    onOpenLive = { navController.navigate(Dest.LIVE.route) },
                    onOpenCalibrate = { navController.navigate(Dest.CALIBRATE.route) },
                    onOpenSettings = { navController.navigate(Dest.SETTINGS.route) }
                )
            }
            composable(Dest.ASSISTANT.route) {
                AssistantScreen(session = app.session, settingsStore = app.settingsStore)
            }
            composable(Dest.LIVE.route) {
                LiveAssistScreen(settingsStore = app.settingsStore)
            }
            composable(Dest.CALIBRATE.route) {
                CalibrationScreen(
                    session = app.session,
                    settingsStore = app.settingsStore,
                    onApplied = { navController.navigate(Dest.ASSISTANT.route) }
                )
            }
            composable(Dest.SETTINGS.route) {
                SettingsScreen(settingsStore = app.settingsStore, session = app.session)
            }
        }
    }
}
