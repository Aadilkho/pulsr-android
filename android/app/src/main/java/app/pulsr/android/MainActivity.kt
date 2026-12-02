package app.pulsr.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
        setContent {
            val s by vm.state.collectAsStateWithLifecycle()
            PulsrTheme(s.themeMode) {
                // Dark status-bar icons on the white theme, light ones on the night sky.
                val light = P.isLight
                LaunchedEffect(light) {
                    val style = if (light) SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    enableEdgeToEdge(style, style)
                }
                PulsrApp(vm)
            }
        }
        applyWeatherPreview(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        applyWeatherPreview(intent)
    }

    /** `--es sky RAIN --ez day false` from adb previews a weather animation. */
    private fun applyWeatherPreview(i: Intent?) {
        val name = i?.getStringExtra("sky") ?: return
        val sky = runCatching { app.pulsr.android.data.Sky.valueOf(name.uppercase()) }.getOrNull() ?: return
        vm.previewWeather(sky, i.getBooleanExtra("day", true))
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

    // Weather background: ask for location once; without it the weather shows Cape Town.
    val locationLauncher = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { vm.locationAnswered() }
    LaunchedEffect(s.onboarded, s.weatherMode) {
        if (s.onboarded && vm.shouldAskLocation) locationLauncher.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
    }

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
    val scope = rememberCoroutineScope()
    val tabPager = rememberPagerState { tabs.size }
    val back: () -> Unit = { nav.popBackStack() }
    val open: (String) -> Unit = { r ->
        when {
            r == "data" -> { vm.loadDiagnostics(); nav.navigate(r) }
            r in DETAIL_PAGES -> nav.navigate("detail/$r")
            else -> nav.navigate(r)
        }
    }

    Scaffold(
        containerColor = P.screen,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (route == "main") {
                NavigationBar(containerColor = P.navBar, tonalElevation = 0.dp) {
                    tabs.forEachIndexed { i, (_, label, icon) ->
                        NavigationBarItem(
                            selected = tabPager.currentPage == i,
                            onClick = { scope.launch { tabPager.animateScrollToPage(i) } },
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
        NavHost(nav, startDestination = "main", modifier = Modifier.padding(pad)) {
            composable("main") {
                // Swipe left/right between Home, Health, Trends and Journal.
                HorizontalPager(tabPager, beyondViewportPageCount = 1) { page ->
                    when (tabs[page].first) {
                        "today" -> if (!s.hasPermissions && !s.isLoading && s.days.isEmpty()) {
                            OnboardingScreen(s, { permissionLauncher.launch(HealthConnectSource.permissions) }, activity::openHealthConnect, vm::updateProfile) {}
                        } else TodayScreen(s, vm::step, vm::load, open, vm::toggleRingStyle)
                        "healthTab" -> HealthTabScreen(s, open)
                        "trends" -> TrendsScreen(s)
                        else -> JournalScreen(s, vm::setJournal) { nav.navigate("journalInsights") }
                    }
                }
            }
            composable("trend/{key}") { e -> TrendDetailScreen(s, e.arguments?.getString("key") ?: "recovery", back) }
            composable("journalInsights") { JournalInsightsScreen(s, back) }
            composable("detail/{page}") { e ->
                // Swipe left/right between Sleep, Recovery, Strain, Stress and Health.
                val start = DETAIL_PAGES.indexOf(e.arguments?.getString("page")).coerceAtLeast(0)
                val pager = rememberPagerState(initialPage = start) { DETAIL_PAGES.size }
                HorizontalPager(pager, beyondViewportPageCount = 1) { page ->
                    CompositionLocalProvider(LocalPagerDots provides (page to DETAIL_PAGES.size)) {
                        when (DETAIL_PAGES[page]) {
                            "sleep" -> SleepScreen(s, back)
                            "recovery" -> RecoveryScreen(s, back)
                            "strain" -> StrainScreen(s, back, vm::setReflection)
                            "stress" -> StressScreen(s, back)
                            else -> HealthScreen(s, back)
                        }
                    }
                }
            }
            composable("bodyAge") { BodyAgeScreen(s, back) }
            composable("data") { DataScreen(s, back, activity::openHealthConnect, vm::reloadAll, vm::setSourcePref) }
            composable("coach") { CoachArchiveScreen(s, back) }
            composable("load") { TrainingLoadScreen(s, back) }
            composable("settings") { SettingsScreen(s, back, vm::updateProfile, vm::setHistoryDays, vm::setTheme, vm::setWeatherCity) { m ->
                vm.setWeatherMode(m)
                if (m == app.pulsr.android.data.WeatherMode.LOCATION && !app.pulsr.android.data.PhoneLocation.granted(activity)) locationLauncher.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
            } }
        }
    }
}

private val DETAIL_PAGES = listOf("sleep", "recovery", "strain", "stress", "health")
