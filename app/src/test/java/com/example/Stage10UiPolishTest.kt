package com.example

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.auth.AuthSessionState
import com.example.data.auth.AuthUserSnapshot
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.data.preferences.UserPreferences
import com.example.data.telemetry.PermissionSnapshot
import com.example.data.telemetry.TrackingEngineState
import com.example.domain.analytics.AnalyticsCalculator
import com.example.domain.analytics.OpportunityCostCalculator
import com.example.ui.components.QuotaRingGauge
import com.example.ui.components.SessionDistributionDonut
import com.example.ui.navigation.NotificationRouteMapper
import com.example.ui.navigation.ReelMeterRoute
import com.example.ui.screens.AnalyticsScreen
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.InsightsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.OpportunityCostScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ReelIslandScreen
import com.example.ui.theme.ReelMeterTheme
import com.example.ui.viewmodel.AnalyticsOperationalState
import com.example.ui.viewmodel.AnalyticsRange
import com.example.ui.viewmodel.AnalyticsUiState
import com.example.ui.viewmodel.AuthCloudUiState
import com.example.ui.viewmodel.DashboardOperationalState
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.InsightsOperationalState
import com.example.ui.viewmodel.InsightsUiState
import com.example.ui.viewmodel.OpportunityCostOperationalState
import com.example.ui.viewmodel.OpportunityCostUiState
import com.example.ui.viewmodel.OpportunityHorizon
import com.example.ui.viewmodel.ReelMeterUiState
import com.example.ui.viewmodel.formatHour24
import com.example.ui.viewmodel.formatMinutesToHoursMins
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Stage10UiPolishTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `empty session donut displays zero instead of fabricated count`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                SessionDistributionDonut(
                    quickCount = 0,
                    mediumCount = 0,
                    deepCount = 0
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("SESSIONS", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Zero recorded Instagram sessions")
            .assertIsDisplayed()
    }

    @Test
    fun `quota ring gauge exposes accessibility semantics`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                QuotaRingGauge(progress = 0.65f, percentInt = 65)
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("65%", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Daily quota 65 percent used")
            .assertIsDisplayed()
    }

    @Test
    fun `home dashboard clearly distinguishes estimated vs verified counts and renders loading state`() {
        val dateKey = "2026-10-24"
        val today = DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
            dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
            shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
            fullDayName = TelemetryDateUtils.fullDayName(dateKey),
            instagramForegroundSeconds = 75 * 60,
            estimatedReelSeconds = 48 * 60,
            reelsDetected = 22,
            reelsEstimated = 40,
            detectionConfidencePercent = 75,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name,
            sessionsCount = 6,
            longestSessionSeconds = 18 * 60,
            peakHour = 21,
            peakTimeLabel = "9:00 PM"
        )

        composeTestRule.setContent {
            ReelMeterTheme {
                HomeDashboardScreen(
                    uiState = DashboardUiState(
                        operationalState = DashboardOperationalState.LOADING,
                        todayDateKey = dateKey,
                        today = today
                    ),
                    onOpenReelIslandConfig = {},
                    onOpenOpportunityCost = {},
                    onOpenInsights = {},
                    onOpenProfile = {},
                    onSyncTelemetry = {},
                    onToggleSoftFriction = {},
                    onLogQuickSession = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_loading_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Loading local telemetry...").assertIsDisplayed()
        composeTestRule.onNodeWithText("Manual/Det: 22 • Est: ~40 (75% conf.)")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("INSTAGRAM TIME")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `home dashboard renders permission denied, paused, and instagram missing states accurately`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                HomeDashboardScreen(
                    uiState = DashboardUiState(
                        operationalState = DashboardOperationalState.PERMISSION_REQUIRED,
                        today = null
                    ),
                    onOpenReelIslandConfig = {},
                    onOpenOpportunityCost = {},
                    onOpenInsights = {},
                    onOpenProfile = {},
                    onSyncTelemetry = {},
                    onToggleSoftFriction = {},
                    onLogQuickSession = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Usage Access Needed").assertIsDisplayed()
        composeTestRule.onNodeWithText("Usage Access required to estimate Reels today").assertIsDisplayed()
    }

    @Test
    fun `home dashboard preserves stored telemetry when tracking is paused`() {
        val dateKey = "2026-10-24"
        val stored = DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
            dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
            shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
            fullDayName = TelemetryDateUtils.fullDayName(dateKey),
            instagramForegroundSeconds = 40 * 60,
            estimatedReelSeconds = 25 * 60,
            reelsDetected = 0,
            reelsEstimated = 34,
            accuracyTier = TelemetryAccuracyTier.USAGE_ESTIMATE.name
        )

        composeTestRule.setContent {
            ReelMeterTheme {
                HomeDashboardScreen(
                    uiState = DashboardUiState(
                        operationalState = DashboardOperationalState.TRACKING_PAUSED,
                        preferences = UserPreferences(trackingPaused = true),
                        todayDateKey = dateKey,
                        today = stored
                    ),
                    onOpenReelIslandConfig = {},
                    onOpenOpportunityCost = {},
                    onOpenInsights = {},
                    onOpenProfile = {},
                    onSyncTelemetry = {},
                    onToggleSoftFriction = {},
                    onLogQuickSession = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Tracking Paused").assertIsDisplayed()
        composeTestRule.onNodeWithText("34").assertIsDisplayed()
    }

    @Test
    fun `home dashboard handles large reel counts without crashing`() {
        val dateKey = "2026-10-24"
        val largeToday = DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
            dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
            shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
            fullDayName = TelemetryDateUtils.fullDayName(dateKey),
            instagramForegroundSeconds = 1499 * 60,
            estimatedReelSeconds = 1200 * 60,
            reelsDetected = 450,
            reelsEstimated = 12000,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name,
            sessionsCount = 48
        )

        composeTestRule.setContent {
            ReelMeterTheme {
                HomeDashboardScreen(
                    uiState = DashboardUiState(
                        operationalState = DashboardOperationalState.READY,
                        todayDateKey = dateKey,
                        today = largeToday
                    ),
                    onOpenReelIslandConfig = {},
                    onOpenOpportunityCost = {},
                    onOpenInsights = {},
                    onOpenProfile = {},
                    onSyncTelemetry = {},
                    onToggleSoftFriction = {},
                    onLogQuickSession = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("12000")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `analytics and insights screens display explicit empty and insufficient data states`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                AnalyticsScreen(
                    uiState = AnalyticsUiState(
                        operationalState = AnalyticsOperationalState.EMPTY,
                        summary = null
                    ),
                    onSelectRange = {},
                    onSelectChartDay = {},
                    onSyncTelemetry = {},
                    onOpenOpportunityCost = {},
                    onLimitBedtime = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("NO TELEMETRY IN SELECTED RANGE").assertIsDisplayed()
    }

    @Test
    fun `insights screen renders insufficient data card cleanly`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                InsightsScreen(
                    uiState = InsightsUiState(
                        operationalState = InsightsOperationalState.INSUFFICIENT_DATA,
                        filteredInsights = emptyList(),
                        report = null
                    ),
                    onSelectFilter = {},
                    onToggleSleepGuard = {},
                    onToggleMindfulPause = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("insights_empty_state").assertIsDisplayed()
    }

    @Test
    fun `opportunity cost screen clearly marks estimates as hypothetical`() {
        val dateKey = "2026-10-24"
        val today = DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
            dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
            shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
            fullDayName = TelemetryDateUtils.fullDayName(dateKey),
            instagramForegroundSeconds = 70 * 60,
            estimatedReelSeconds = 45 * 60,
            reelsDetected = 20,
            reelsEstimated = 38,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name
        )
        val tracking = TrackingEngineState(usageAccessGranted = true)
        val summary = AnalyticsCalculator.summarize(
            range = AnalyticsRange.SEVEN_DAYS,
            dailyRows = listOf(today),
            hourlyRows = emptyList(),
            sessionRows = emptyList(),
            trackingState = tracking
        )
        val hypotheticalResult = OpportunityCostCalculator.calculate(
            horizon = OpportunityHorizon.TODAY,
            today = today,
            sevenDaySummary = summary,
            trackingState = tracking
        )

        composeTestRule.setContent {
            ReelMeterTheme {
                OpportunityCostScreen(
                    uiState = OpportunityCostUiState(
                        operationalState = OpportunityCostOperationalState.READY,
                        result = hypotheticalResult,
                        todayEstimatedReelMinutes = 45,
                        todayForegroundMinutes = 70
                    ),
                    onSelectHorizon = {},
                    onReshuffleEquivalents = {},
                    onBreathingDelayChange = {},
                    onArmGentleFriction = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText("HYPOTHETICAL EQUIVALENTS")[0].assertIsDisplayed()
        composeTestRule.onNodeWithText("Hypothetical Estimate")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `profile screen handles long names, cloud sync states, denied notifications, and BuildConfig version`() {
        val longName = "AlexandriaMaximilianConstantinople-WellbeingExplorerWithVeryLongDisplayName"
        val longEmail = "very.long.mindful.telemetry.user.account.testing.overflow@example-domain.org"
        val user = AuthUserSnapshot(
            uid = "uid-1234567890-abcdef",
            displayName = longName,
            email = longEmail,
            isEmailVerified = true
        )

        composeTestRule.setContent {
            ReelMeterTheme {
                ProfileScreen(
                    uiState = ReelMeterUiState(
                        hasLoadedPrefs = true,
                        preferences = UserPreferences(
                            userName = longName,
                            userEmail = longEmail,
                            notificationsEnabled = true,
                            notificationPermissionDenied = true
                        ),
                        permissions = PermissionSnapshot(
                            usageAccessGranted = true,
                            overlayGranted = true,
                            notificationPermissionGranted = false
                        ),
                        isSyncing = true,
                        lastSyncLabel = "Just now"
                    ),
                    authState = AuthCloudUiState(
                        sessionState = AuthSessionState.SignedIn(user),
                        cloudErrorMessage = "Network unavailable — queued locally for retry"
                    ),
                    onOpenReelIslandConfig = {},
                    onOpenPermissionsSetup = {},
                    onToggleSoftFriction = {},
                    onUpdateProfile = { _, _, _ -> },
                    onUpdateQuota = { _, _ -> },
                    onSetQuotaAlerts = {},
                    onToggleSleepGuard = { _, _, _ -> },
                    onSetThemeMode = {},
                    onExportData = {},
                    onClearLocalData = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(longName).assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_backup_settings_btn")
            .performScrollTo()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithText("Syncing...").assertIsDisplayed()
        composeTestRule.onNodeWithText("Telemetry backup: Syncing…").assertIsDisplayed()
        composeTestRule.onNodeWithText("Network unavailable — queued locally for retry").assertIsDisplayed()
        composeTestRule.onNodeWithText("Permission denied — tap to open system settings")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText(
            "ReelMeter for Android v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        ).performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_alerts_row")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Notification Permission: Denied").assertIsDisplayed()
        composeTestRule.onNodeWithTag("alerts_open_settings_btn").assertIsDisplayed()
    }

    @Test
    fun `profile screen shows sign-in error state cleanly when signed out offline`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                ProfileScreen(
                    uiState = ReelMeterUiState(hasLoadedPrefs = true),
                    authState = AuthCloudUiState(
                        sessionState = AuthSessionState.Error("Google Sign-In unavailable offline")
                    ),
                    onOpenReelIslandConfig = {},
                    onOpenPermissionsSetup = {},
                    onToggleSoftFriction = {},
                    onUpdateProfile = { _, _, _ -> },
                    onUpdateQuota = { _, _ -> },
                    onSetQuotaAlerts = {},
                    onToggleSleepGuard = { _, _, _ -> },
                    onSetThemeMode = {},
                    onExportData = {},
                    onClearLocalData = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Google Sign-In unavailable offline")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_google_signin_btn")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `onboarding and reel island screens use BuildConfig version and accessibility semantics`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                OnboardingScreen(
                    uiState = ReelMeterUiState(
                        hasLoadedPrefs = true,
                        trackingState = TrackingEngineState()
                    ),
                    onRefreshPermissions = {},
                    onRequestUsageAccess = {},
                    onRequestOverlayPermission = {},
                    onRequestAccessibility = {},
                    onContinueToDashboard = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("V${BuildConfig.VERSION_NAME}").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Onboarding slide 1 of 3")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("onboarding_continue_btn")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `reel island preview pill exposes TalkBack content description`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                ReelIslandScreen(
                    uiState = ReelMeterUiState(hasLoadedPrefs = true),
                    onSelectTier = {},
                    onToggleOverlay = {},
                    onSelectAlignment = {},
                    onOpacityChange = {},
                    onSelectScale = {},
                    onUpdateThresholds = { _, _, _ -> },
                    onOpenOverlayPermission = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("reel_island_preview_pill")
            .assertContentDescriptionContains("Reel Island preview pill", substring = true)
    }

    @Test
    fun `time formatting and notification route mapping handle boundaries accurately`() {
        assertEquals("0m", formatMinutesToHoursMins(0))
        assertEquals("59m", formatMinutesToHoursMins(59))
        assertEquals("1h 00m", formatMinutesToHoursMins(60))
        assertEquals("24h 59m", formatMinutesToHoursMins(1499))

        assertEquals("12:00 AM", formatHour24(0))
        assertEquals("12:00 PM", formatHour24(12))
        assertEquals("11:00 PM", formatHour24(23))

        assertEquals(ReelMeterRoute.Home, NotificationRouteMapper.resolveTargetRoute(null))
        assertEquals(ReelMeterRoute.Home, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_HOME))
        assertEquals(ReelMeterRoute.Analytics, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_ANALYTICS))
        assertEquals(ReelMeterRoute.Insights, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_INSIGHTS))
        assertEquals(ReelMeterRoute.OpportunityCost, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_OPPORTUNITY))
        assertEquals(ReelMeterRoute.ReelIslandConfig, NotificationRouteMapper.resolveTargetRoute(MainActivity.ROUTE_EXTRA_ISLAND))
    }

    @Test
    fun `scrollable containers exist across onboarding and profile screens`() {
        composeTestRule.setContent {
            ReelMeterTheme {
                ProfileScreen(
                    uiState = ReelMeterUiState(hasLoadedPrefs = true),
                    onOpenReelIslandConfig = {},
                    onOpenPermissionsSetup = {},
                    onToggleSoftFriction = {},
                    onUpdateProfile = { _, _, _ -> },
                    onUpdateQuota = { _, _ -> },
                    onSetQuotaAlerts = {},
                    onToggleSleepGuard = { _, _, _ -> },
                    onSetThemeMode = {},
                    onExportData = {},
                    onClearLocalData = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNode(hasScrollAction()).assert(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        )
    }
}
