package com.example.ui.navigation

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.MainActivity
import com.example.data.notifications.NotificationScheduler
import com.example.service.ReelIslandOverlayService
import com.example.ui.components.BottomTab
import com.example.ui.components.ReelMeterBottomNav
import com.example.ui.components.ReelMeterNavigationRail
import com.example.ui.components.ReelMeterTopBar
import com.example.ui.screens.AnalyticsScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.InsightsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.OpportunityCostScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReelIslandScreen
import com.example.ui.theme.Surface
import com.example.ui.viewmodel.AnalyticsViewModel
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.DashboardViewModel
import com.example.ui.viewmodel.InsightsViewModel
import com.example.ui.viewmodel.OpportunityCostViewModel
import com.example.ui.viewmodel.ReelMeterViewModel
import kotlinx.serialization.Serializable

sealed interface ReelMeterRoute {
    @Serializable data object Onboarding : ReelMeterRoute
    @Serializable data object Home : ReelMeterRoute
    @Serializable data object Analytics : ReelMeterRoute
    @Serializable data object Insights : ReelMeterRoute
    @Serializable data object Profile : ReelMeterRoute
    @Serializable data object OpportunityCost : ReelMeterRoute
    @Serializable data object ReelIslandConfig : ReelMeterRoute
}

object NotificationRouteMapper {
    fun resolveTargetRoute(routeExtra: String?): ReelMeterRoute {
        return when (routeExtra) {
            MainActivity.ROUTE_EXTRA_ANALYTICS -> ReelMeterRoute.Analytics
            MainActivity.ROUTE_EXTRA_INSIGHTS -> ReelMeterRoute.Insights
            MainActivity.ROUTE_EXTRA_OPPORTUNITY -> ReelMeterRoute.OpportunityCost
            MainActivity.ROUTE_EXTRA_ISLAND -> ReelMeterRoute.ReelIslandConfig
            else -> ReelMeterRoute.Home
        }
    }
}

@Composable
fun ReelMeterApp(
    viewModel: ReelMeterViewModel,
    authViewModel: AuthViewModel,
    dashboardViewModel: DashboardViewModel,
    analyticsViewModel: AnalyticsViewModel,
    insightsViewModel: InsightsViewModel,
    opportunityCostViewModel: OpportunityCostViewModel,
    pendingTargetRoute: String? = null,
    onConsumeTargetRoute: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val authState by authViewModel.uiState.collectAsStateWithLifecycle()
    val dashboardState by dashboardViewModel.uiState.collectAsStateWithLifecycle()
    val analyticsState by analyticsViewModel.uiState.collectAsStateWithLifecycle()
    val insightsState by insightsViewModel.uiState.collectAsStateWithLifecycle()
    val opportunityCostState by opportunityCostViewModel.uiState.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
                dashboardViewModel.refreshPermissions(syncEngine = false)
                analyticsViewModel.refreshPermissions(syncEngine = false)
                insightsViewModel.refreshPermissions(syncEngine = false)
                opportunityCostViewModel.refreshPermissions(syncEngine = false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.statusBannerMessage) {
        val msg = uiState.statusBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    LaunchedEffect(dashboardState.bannerMessage) {
        val msg = dashboardState.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            dashboardViewModel.clearBanner()
        }
    }

    LaunchedEffect(analyticsState.bannerMessage) {
        val msg = analyticsState.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            analyticsViewModel.clearBanner()
        }
    }

    LaunchedEffect(insightsState.bannerMessage) {
        val msg = insightsState.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            insightsViewModel.clearBanner()
        }
    }

    LaunchedEffect(opportunityCostState.bannerMessage) {
        val msg = opportunityCostState.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            opportunityCostViewModel.clearBanner()
        }
    }

    LaunchedEffect(authState.bannerMessage) {
        val msg = authState.bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            authViewModel.clearBanner()
        }
    }

    if (!uiState.hasLoadedPrefs) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Surface)
        )
        return
    }

    LaunchedEffect(
        uiState.hasLoadedPrefs,
        uiState.preferences.reelIslandEnabled,
        uiState.permissions.overlayGranted,
        uiState.permissions.usageAccessGranted,
        uiState.trackingState.isInstagramInstalled,
        uiState.preferences.trackingPaused
    ) {
        ReelIslandOverlayService.syncServiceState(
            context = context,
            reelIslandEnabled = uiState.preferences.reelIslandEnabled,
            overlayGranted = uiState.permissions.overlayGranted,
            usageAccessGranted = uiState.permissions.usageAccessGranted,
            isInstagramInstalled = uiState.trackingState.isInstagramInstalled,
            isTrackingPaused = uiState.preferences.trackingPaused
        )
    }

    LaunchedEffect(
        uiState.hasLoadedPrefs,
        uiState.preferences.notificationsEnabled,
        uiState.preferences.quotaAlertsEnabled,
        uiState.preferences.mindfulRemindersEnabled,
        uiState.preferences.trackingPaused,
        uiState.permissions.notificationPermissionGranted
    ) {
        NotificationScheduler.syncMonitoringSchedule(
            context = context,
            prefs = uiState.preferences,
            hasNotificationPermission = uiState.permissions.notificationPermissionGranted
        )
    }

    LaunchedEffect(pendingTargetRoute, uiState.hasLoadedPrefs) {
        val target = pendingTargetRoute ?: return@LaunchedEffect
        val destination = NotificationRouteMapper.resolveTargetRoute(target)
        navController.navigate(destination) {
            popUpTo(ReelMeterRoute.Home) {
                inclusive = false
            }
            launchSingleTop = true
        }
        onConsumeTargetRoute()
    }

    val startDestination: ReelMeterRoute = if (uiState.preferences.onboardingCompleted) {
        ReelMeterRoute.Home
    } else {
        ReelMeterRoute.Onboarding
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isOnboarding = currentDestination?.hasRoute<ReelMeterRoute.Onboarding>() == true
    val isSubScreen = currentDestination?.hasRoute<ReelMeterRoute.OpportunityCost>() == true ||
        currentDestination?.hasRoute<ReelMeterRoute.ReelIslandConfig>() == true

    val activeTab = when {
        currentDestination?.hasRoute<ReelMeterRoute.Analytics>() == true -> BottomTab.ANALYTICS
        currentDestination?.hasRoute<ReelMeterRoute.OpportunityCost>() == true -> BottomTab.ANALYTICS
        currentDestination?.hasRoute<ReelMeterRoute.Insights>() == true -> BottomTab.INSIGHTS
        currentDestination?.hasRoute<ReelMeterRoute.Profile>() == true -> BottomTab.PROFILE
        else -> BottomTab.HOME
    }

    fun navigateToTab(tab: BottomTab) {
        val target: ReelMeterRoute = when (tab) {
            BottomTab.HOME -> ReelMeterRoute.Home
            BottomTab.ANALYTICS -> ReelMeterRoute.Analytics
            BottomTab.INSIGHTS -> ReelMeterRoute.Insights
            BottomTab.PROFILE -> ReelMeterRoute.Profile
        }
        navController.navigate(target) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().background(Surface)) {
        val useNavRail = maxWidth >= 600.dp && !isOnboarding

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail) {
                ReelMeterNavigationRail(
                    selectedTab = activeTab,
                    onTabSelected = ::navigateToTab
                )
            }

            Scaffold(
                containerColor = Surface,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    if (!isOnboarding) {
                        val subtitle = when {
                            currentDestination?.hasRoute<ReelMeterRoute.Analytics>() == true -> "Analytics"
                            currentDestination?.hasRoute<ReelMeterRoute.Insights>() == true -> "Insights"
                            currentDestination?.hasRoute<ReelMeterRoute.Profile>() == true -> "Profile"
                            currentDestination?.hasRoute<ReelMeterRoute.OpportunityCost>() == true -> "Time Reclamation"
                            currentDestination?.hasRoute<ReelMeterRoute.ReelIslandConfig>() == true -> "Reel Island HUD"
                            else -> null
                        }
                        val isHome = currentDestination?.hasRoute<ReelMeterRoute.Home>() == true
                        ReelMeterTopBar(
                            subtitle = subtitle,
                            showLiveBadge = isHome,
                            showOledShieldBadge = !isHome,
                            showBackButton = isSubScreen,
                            onBackClick = { navController.popBackStack() },
                            onProfileClick = { navigateToTab(BottomTab.PROFILE) }
                        )
                    }
                },
                bottomBar = {
                    if (!isOnboarding && !useNavRail) {
                        ReelMeterBottomNav(
                            selectedTab = activeTab,
                            onTabSelected = ::navigateToTab
                        )
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    enterTransition = { fadeIn() },
                    exitTransition = { fadeOut() },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    composable<ReelMeterRoute.Onboarding> {
                        OnboardingScreen(
                            uiState = uiState,
                            onRefreshPermissions = {
                                viewModel.refreshPermissions()
                                dashboardViewModel.refreshPermissions(syncEngine = false)
                                analyticsViewModel.refreshPermissions(syncEngine = false)
                                insightsViewModel.refreshPermissions(syncEngine = false)
                                opportunityCostViewModel.refreshPermissions(syncEngine = false)
                            },
                            onRequestUsageAccess = viewModel::openUsageAccessSettings,
                            onRequestOverlayPermission = viewModel::openOverlaySettings,
                            onRequestAccessibility = viewModel::openAccessibilitySettings,
                            onContinueToDashboard = {
                                viewModel.completeOnboarding()
                                navController.navigate(ReelMeterRoute.Home) {
                                    popUpTo<ReelMeterRoute.Onboarding> { inclusive = true }
                                }
                            }
                        )
                    }

                    composable<ReelMeterRoute.Home> {
                        HomeDashboardScreen(
                            uiState = dashboardState,
                            onOpenReelIslandConfig = { navController.navigate(ReelMeterRoute.ReelIslandConfig) },
                            onOpenOpportunityCost = { navController.navigate(ReelMeterRoute.OpportunityCost) },
                            onOpenInsights = { navigateToTab(BottomTab.INSIGHTS) },
                            onOpenProfile = { navigateToTab(BottomTab.PROFILE) },
                            onSyncTelemetry = dashboardViewModel::syncTelemetry,
                            onToggleSoftFriction = dashboardViewModel::toggleSoftFriction,
                            onLogQuickSession = dashboardViewModel::logMindfulCheckInSession
                        )
                    }

                    composable<ReelMeterRoute.Analytics> {
                        AnalyticsScreen(
                            uiState = analyticsState,
                            onSelectRange = analyticsViewModel::selectRange,
                            onSelectChartDay = analyticsViewModel::selectChartDay,
                            onSyncTelemetry = analyticsViewModel::syncTelemetry,
                            onOpenOpportunityCost = { navController.navigate(ReelMeterRoute.OpportunityCost) },
                            onLimitBedtime = analyticsViewModel::enableSleepGuard
                        )
                    }

                    composable<ReelMeterRoute.Insights> {
                        InsightsScreen(
                            uiState = insightsState,
                            onSelectFilter = insightsViewModel::selectFilter,
                            onToggleSleepGuard = insightsViewModel::toggleSleepGuard,
                            onToggleMindfulPause = insightsViewModel::toggleSoftFriction,
                            onSyncTelemetry = insightsViewModel::syncTelemetry
                        )
                    }

                    composable<ReelMeterRoute.Profile> {
                        val accountKey = authState.signedInUser?.uid ?: "local"
                        key(accountKey) {
                            ProfileScreen(
                                uiState = uiState,
                                authState = authState,
                                onSignInWithGoogle = authViewModel::signInWithGoogle,
                                onSignOut = authViewModel::signOut,
                                onBackupSettingsToCloud = authViewModel::backupSettingsToCloud,
                                onSyncTelemetryToCloud = viewModel::syncTelemetryToCloud,
                                onOpenReelIslandConfig = { navController.navigate(ReelMeterRoute.ReelIslandConfig) },
                                onOpenPermissionsSetup = { navController.navigate(ReelMeterRoute.Onboarding) },
                                onToggleSoftFriction = { viewModel.toggleSoftFriction(it) },
                                onUpdateProfile = { name, handle, email ->
                                    viewModel.updateUserProfile(name, handle, email)
                                    authViewModel.syncProfileUpdateIfSignedIn(
                                        name = name,
                                        handle = handle,
                                        email = email,
                                        dailyReelQuota = uiState.preferences.dailyReelQuota,
                                        dailyMinuteQuota = uiState.preferences.dailyMinuteQuota
                                    )
                                },
                                onUpdateQuota = { reels, mins ->
                                    viewModel.updateDailyQuota(reels, mins)
                                    val cloud = authState.cloudProfile
                                    authViewModel.syncProfileUpdateIfSignedIn(
                                        name = cloud?.displayName ?: uiState.preferences.userName,
                                        handle = cloud?.handle ?: uiState.preferences.userHandle,
                                        email = cloud?.email ?: uiState.preferences.userEmail,
                                        dailyReelQuota = reels,
                                        dailyMinuteQuota = mins
                                    )
                                },
                                onSetNotificationsEnabled = viewModel::setNotificationsEnabled,
                                onSetQuotaAlerts = viewModel::setQuotaAlerts,
                                onSetMindfulReminders = viewModel::setMindfulRemindersEnabled,
                                onSetQuietHours = viewModel::setQuietHours,
                                onSetReminderCooldownMinutes = viewModel::setReminderCooldownMinutes,
                                onNotificationPermissionResult = viewModel::onNotificationPermissionResult,
                                onOpenNotificationSettings = viewModel::openNotificationSettings,
                                onOpenNotificationChannelSettings = viewModel::openNotificationChannelSettings,
                                onToggleSleepGuard = viewModel::toggleSleepGuard,
                                onSetThemeMode = viewModel::setThemeMode,
                                onExportData = viewModel::shareExportedData,
                                onClearLocalData = viewModel::clearAllLocalData
                            )
                        }
                    }

                    composable<ReelMeterRoute.OpportunityCost> {
                        OpportunityCostScreen(
                            uiState = opportunityCostState,
                            onSelectHorizon = opportunityCostViewModel::selectHorizon,
                            onReshuffleEquivalents = opportunityCostViewModel::reshuffleEquivalents,
                            onUpdateAssumptions = opportunityCostViewModel::updateAssumptions,
                            onBreathingDelayChange = opportunityCostViewModel::setBreathingDelay,
                            onArmGentleFriction = opportunityCostViewModel::toggleSoftFriction
                        )
                    }

                    composable<ReelMeterRoute.ReelIslandConfig> {
                        ReelIslandScreen(
                            uiState = uiState,
                            onSelectTier = viewModel::selectPreviewTier,
                            onToggleOverlay = viewModel::toggleReelIslandOverlay,
                            onSelectAlignment = viewModel::setIslandAlignment,
                            onOpacityChange = viewModel::setIslandOpacity,
                            onSelectScale = viewModel::setIslandScale,
                            onUpdateThresholds = viewModel::updateEmojiThresholds,
                            onOpenOverlayPermission = viewModel::openOverlaySettings
                        )
                    }
                }
            }
        }
    }
}
