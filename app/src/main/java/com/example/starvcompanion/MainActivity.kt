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
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import com.example.starvcompanion.space.ScreenCaptureService
import com.example.starvcompanion.space.VirtualDisplayExplorerActivity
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
import com.example.starvcompanion.ui.screens.StereoExplorerScreen
import com.example.starvcompanion.ui.screens.VrTrackingScreen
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
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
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
            composable("arspace") {
                val context=LocalContext.current
                val sharing by ScreenCaptureService.active.collectAsState()
                SpaceControlSurface {
                    ArSpaceScreen(vm, onOpenImu = { navController.navigate("imu") },
                        onOpenSpace = { navController.navigate("spacepreview") },
                        onOpenDisplayExplorer = { context.startActivity(Intent(context,VirtualDisplayExplorerActivity::class.java)) },
                        displayExplorerEnabled = !sharing, onOpenStereo = { navController.navigate("stereo") }, onOpenVr = { navController.navigate("vrtracking") })
                }
            }
            composable("spacepreview") {
                SpaceControlSurface { SpacePreviewScreen(onBack = { navController.popBackStack() }) }
            }
            composable("stereo") { SpaceControlSurface { StereoExplorerScreen(onBack={navController.popBackStack()}) } }
            composable("vrtracking") { SpaceControlSurface { VrTrackingScreen(onBack={navController.popBackStack()}) } }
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

// Explicit high-contrast control surface for the AR pages.
private val SpaceControlColors=darkColorScheme(
    primary=Color(0xFF89CCFF),onPrimary=Color(0xFF08253C),
    secondary=Color(0xFFB9CDE3),secondaryContainer=Color(0xFF28465E),
    onSecondaryContainer=Color(0xFFF2F7FF),
    background=Color(0xFF101923),onBackground=Color(0xFFF2F6FA),
    surface=Color(0xFF101923),onSurface=Color(0xFFF2F6FA),
    surfaceVariant=Color(0xFF263849),onSurfaceVariant=Color(0xFFCEDAE5),
    surfaceContainer=Color(0xFF1B2A38),surfaceContainerHigh=Color(0xFF233647),
    surfaceContainerHighest=Color(0xFF2B4154),outline=Color(0xFF99ADC0))
@Composable
private fun SpaceControlSurface(content:@Composable ()->Unit){
    MaterialTheme(colorScheme=SpaceControlColors){
        Surface(modifier=Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface,
            contentColor=MaterialTheme.colorScheme.onSurface){content()}
    }
}
