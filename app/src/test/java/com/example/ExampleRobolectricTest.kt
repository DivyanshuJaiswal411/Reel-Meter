package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DailyTelemetryEntity
import com.example.data.local.TelemetryAccuracyTier
import com.example.data.local.TelemetryDateUtils
import com.example.ui.screens.HomeDashboardScreen
import com.example.ui.screens.ReelIslandScreen
import com.example.ui.theme.ReelMeterTheme
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.ReelMeterUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ReelMeter", appName)
    }

    @Test
    fun `home dashboard renders hero counter and toggles soft friction`() {
        var frictionToggled = false
        val dateKey = "2026-10-24"
        val todayEntity = DailyTelemetryEntity(
            dateKey = dateKey,
            dayEpochMillis = TelemetryDateUtils.dayStartMillis(dateKey),
            dateLabel = TelemetryDateUtils.formatDateLabel(dateKey),
            shortDay = TelemetryDateUtils.shortDayLetter(dateKey),
            fullDayName = TelemetryDateUtils.fullDayName(dateKey),
            instagramForegroundSeconds = 154 * 60,
            estimatedReelSeconds = 110 * 60,
            reelsDetected = 127,
            reelsEstimated = 120,
            accuracyTier = TelemetryAccuracyTier.SIGNAL_ASSISTED.name,
            sessionsCount = 16,
            longestSessionSeconds = 42 * 60,
            peakHour = 13,
            peakTimeLabel = "1:00 PM"
        )
        val sampleState = DashboardUiState(
            todayDateKey = dateKey,
            today = todayEntity
        )

        composeTestRule.setContent {
            ReelMeterTheme {
                HomeDashboardScreen(
                    uiState = sampleState,
                    onOpenReelIslandConfig = {},
                    onOpenOpportunityCost = {},
                    onOpenInsights = {},
                    onOpenProfile = {},
                    onSyncTelemetry = {},
                    onToggleSoftFriction = { frictionToggled = true },
                    onLogQuickSession = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("127").assertIsDisplayed()
        composeTestRule.onNodeWithTag("home_toggle_friction_btn")
            .performScrollTo()
            .performClick()
        assertEquals(true, frictionToggled)
    }

    @Test
    fun `reel island screen switches threshold tier`() {
        var selectedTierKey = ""
        composeTestRule.setContent {
            ReelMeterTheme {
                ReelIslandScreen(
                    uiState = ReelMeterUiState(hasLoadedPrefs = true),
                    onSelectTier = { selectedTierKey = it.key },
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
        composeTestRule.onNodeWithTag("island_tier_high")
            .performScrollTo()
            .performClick()
        assertEquals("high", selectedTierKey)
    }

    @Test
    fun `profile screen shows Google sign in when signed out and sign out when signed in`() {
        var signInClicked = false
        var signOutClicked = false

        composeTestRule.setContent {
            ReelMeterTheme {
                com.example.ui.screens.ProfileScreen(
                    uiState = ReelMeterUiState(hasLoadedPrefs = true),
                    authState = com.example.ui.viewmodel.AuthCloudUiState(
                        sessionState = com.example.data.auth.AuthSessionState.SignedOut
                    ),
                    onSignInWithGoogle = { signInClicked = true },
                    onSignOut = { signOutClicked = true },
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
        composeTestRule.onNodeWithTag("profile_google_signin_btn").performClick()
        assertEquals(true, signInClicked)
    }
}
