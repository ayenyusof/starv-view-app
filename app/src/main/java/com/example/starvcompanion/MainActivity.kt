package com.example.starvcompanion

import com.example.starvcompanion.settings.tr

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.starvcompanion.glasses.GlassesViewModel
import com.example.starvcompanion.settings.AppSettings
import com.example.starvcompanion.ui.screens.ArSpaceScreen
import com.example.starvcompanion.ui.screens.SpacePreviewScreen
import com.example.starvcompanion.ui.screens.DeviceInfoScreen
import com.example.starvcompanion.ui.screens.HomeScreen
import com.example.starvcompanion.ui.screens.ImuExplorerScreen
import com.example.starvcompanion.ui.screens.SettingsScreen
import com.example.starvcompanion.ui.screens.TouchpadScreen
import com.example.starvcompanion.ui.theme.StarVPilotTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppSettings.init(this)
        enableEdgeToEdge()
        setContent {
            val theme by AppSettings.themeMode.collectAsState()
            StarVPilotTheme(themeMode = theme) {
                StarVApp()
            }
        }
    }
}

private data class Tab(
    val route: String,
    val label: String,
    val icon: @Composable () -> Unit,
)

@Composable
private fun StarVApp() {
    val navController = rememberNavController()
    val vm: GlassesViewModel = viewModel()

    val tabs = listOf(
        Tab("home", tr("Очки", "Glasses", "Cermin mata")) { Icon(Icons.Filled.Usb, null) },
        Tab("arspace", "AR Space") { Icon(Icons.Filled.ViewInAr, null) },
        Tab("touchpad", tr("Тачпад", "Touchpad", "Pad sentuh")) { Icon(Icons.Filled.DriveFileRenameOutline, null) },
    )

    Scaffold(
        bottomBar = {
            NavigationBar {
                val backStack by navController.currentBackStackEntryAsState()
                val current = backStack?.destination
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = current?.hierarchy?.any { it.route == tab.route } == true,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.startDestinationId)
                                launchSingleTop = true
                            }
                        },
                        icon = tab.icon,
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(padding),
        ) {
            composable("home") {
                HomeScreen(
                    vm,
                    onOpenSettings = { navController.navigate("settings") },
                    onOpenDeviceInfo = { navController.navigate("deviceinfo") },
                )
            }
            composable("arspace") { ArSpaceScreen(vm, onOpenImu = { navController.navigate("imu") }, onOpenSpace = { navController.navigate("spacepreview") }) }
            composable("spacepreview") { SpacePreviewScreen(onBack = { navController.popBackStack() }) }
            composable("imu") { ImuExplorerScreen(onBack = { navController.popBackStack() }) }
            composable("touchpad") { TouchpadScreen(vm) }
            composable("settings") { SettingsScreen() }
            composable("deviceinfo") {
                Column {
                    // шапка с возвратом
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = tr("Назад", "Back", "Kembali"),
                            )
                        }
                        Text(
                            tr("Об устройстве", "About device", "Maklumat peranti"),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    DeviceInfoScreen(vm)
                }
            }
        }
    }
}
