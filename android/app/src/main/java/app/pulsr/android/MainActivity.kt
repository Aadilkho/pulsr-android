package app.pulsr.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.pulsr.android.data.HealthConnectSource
import app.pulsr.android.data.PulsrViewModel
import app.pulsr.android.ui.*

class MainActivity : ComponentActivity() {
    private val vm: PulsrViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { PulsrTheme { PulsrApp(vm) } }
    }

    fun openHealthConnect() {
        val intent = Intent("androidx.health.ACTION_HEALTH_CONNECT_SETTINGS")
        runCatching { startActivity(intent) }.onFailure {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.apps.healthdata")))
        }
    }
}

private val tabs = listOf(
    Triple("today", "Home", Icons.Default.Home),
    Triple("healthTab", "Health", Icons.Default.MonitorHeart),
    Triple("trends", "Trends", Icons.AutoMirrored.Filled.ShowChart),
    Triple("journal", "Journal", Icons.Default.Book),
)

@Composable
fun PulsrApp(vm: PulsrViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val activity = androidx.compose.ui.platform.LocalContext.current as MainActivity
    val permissionLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { vm.refresh() }

    LifecycleResumeEffect(Unit) {
        vm.refreshIfStale()
        onPauseOrDispose { }
    }

    if (!s.onboarded) {
        OnboardingScreen(
            s,
            onConnect = { permissionLauncher.launch(HealthConnectSource.permissions) },
            onInstallHc = { activity.openHealthConnect() },
            onSave = vm::updateProfile,
            onDone = vm::finishOnboarding,
        )
        return
    }

    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val back: () -> Unit = { nav.popBackStack() }
    val open: (String) -> Unit = { r ->
        if (r == "data") vm.loadDiagnostics()
        nav.navigate(r)
    }

    Scaffold(
        containerColor = P.screen,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (route in tabs.map { it.first }) {
                NavigationBar(containerColor = Color(0xFF0A0E24), tonalElevation = 0.dp) {
                    tabs.forEach { (r, label, icon) ->
                        NavigationBarItem(
                            selected = route == r,
                            onClick = {
                                nav.navigate(r) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true; restoreState = true
                                }
                            },
                            icon = { Icon(icon, label) },
                            label = { Text(label.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = P.text, indicatorColor = Color.Transparent,
                                unselectedIconColor = P.tertiary, unselectedTextColor = P.tertiary, selectedTextColor = P.text,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "today", modifier = Modifier.padding(pad)) {
            composable("today") {
                if (!s.hasPermissions && !s.isLoading && s.days.isEmpty()) {
                    OnboardingScreen(s, { permissionLauncher.launch(HealthConnectSource.permissions) }, activity::openHealthConnect, vm::updateProfile) {}
                } else TodayScreen(s, vm::step, vm::load, open, vm::toggleRingStyle)
            }
            composable("healthTab") { HealthTabScreen(s, open) }
            composable("trends") { TrendsScreen(s) }
            composable("trend/{key}") { e -> TrendDetailScreen(s, e.arguments?.getString("key") ?: "recovery", back) }
            composable("journal") { JournalScreen(s, vm::setJournal) { nav.navigate("journalInsights") } }
            composable("journalInsights") { JournalInsightsScreen(s, back) }
            composable("recovery") { RecoveryScreen(s, back) }
            composable("sleep") { SleepScreen(s, back) }
            composable("strain") { StrainScreen(s, back) }
            composable("stress") { StressScreen(s, back) }
            composable("health") { HealthScreen(s, back) }
            composable("bodyAge") { BodyAgeScreen(s, back) }
            composable("data") { DataScreen(s, back, activity::openHealthConnect, vm::reloadAll) }
            composable("settings") { SettingsScreen(s, back, vm::updateProfile, vm::setHistoryDays) }
        }
    }
}
