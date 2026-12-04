package com.example

import com.example.data.auth.AuthSessionState
import com.example.data.auth.AuthUserSnapshot
import com.example.data.auth.deriveHandleFromAuth
import com.example.data.auth.mapAuthThrowableMessage
import com.example.data.preferences.EmojiThresholds
import com.example.data.preferences.IslandAlignment
import com.example.data.preferences.IslandScale
import com.example.data.preferences.UserPreferences
import com.example.data.remote.CloudUserProfile
import com.example.data.remote.CloudUserSettings
import com.example.ui.viewmodel.AuthCloudUiState
import com.google.firebase.firestore.FieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage2AuthAndSchemaTest {

    @Test
    fun `auth state starts signed out for offline-first local startup`() {
        val state = AuthCloudUiState()
        assertFalse(state.isSignedIn)
        assertFalse(state.isAuthLoading)
        assertNull(state.signedInUser)
        assertNull(state.cloudProfile)
        assertEquals(AuthSessionState.SignedOut, state.sessionState)
    }

    @Test
    fun `auth state exposes signed in user cancelled and error cleanly`() {
        val user = AuthUserSnapshot(
            uid = "uid_abc123",
            displayName = "Alex River",
            email = "alex.river@example.com",
            photoUrl = null,
            isEmailVerified = true
        )
        val signedIn = AuthCloudUiState(sessionState = AuthSessionState.SignedIn(user))
        assertTrue(signedIn.isSignedIn)
        assertEquals("uid_abc123", signedIn.signedInUser?.uid)

        val loading = AuthCloudUiState(sessionState = AuthSessionState.Loading)
        assertTrue(loading.isAuthLoading)
        assertFalse(loading.isSignedIn)

        val cancelled = AuthCloudUiState(
            sessionState = AuthSessionState.Cancelled("Cancelled by user")
        )
        assertFalse(cancelled.isSignedIn)
        assertEquals("Cancelled by user", (cancelled.sessionState as AuthSessionState.Cancelled).message)

        val genericErr = mapAuthThrowableMessage(IllegalStateException("Play Services unavailable"))
        assertTrue(genericErr.contains("Play Services unavailable"))
        assertEquals("@alexriver", deriveHandleFromAuth("Alex River", "alex.river@example.com"))
    }

    @Test
    fun `cloud user profile map omits DocumentId id filters nulls and uses server timestamps`() {
        val profile = CloudUserProfile(
            id = "uid_abc123",
            userId = "uid_abc123",
            displayName = "   ",
            handle = "",
            email = "user@example.com",
            photoUrl = null,
            dailyReelQuota = 2000L,
            dailyMinuteQuota = 2L
        )
        val payload = profile.toCreateMap()

        assertFalse("Payload must never serialize @DocumentId field 'id'", payload.containsKey("id"))
        assertFalse("Null optional photoUrl must be filtered out", payload.containsKey("photoUrl"))
        assertEquals("uid_abc123", payload["userId"])
        assertEquals("Mindful User", payload["displayName"])
        assertEquals("@user", payload["handle"])
        assertEquals(1000L, payload["dailyReelQuota"])
        assertEquals(10L, payload["dailyMinuteQuota"])
        assertEquals(FieldValue.serverTimestamp(), payload["createdAt"])
        assertEquals(FieldValue.serverTimestamp(), payload["updatedAt"])
    }

    @Test
    fun `cloud user settings create and update maps match firestore rules invariants`() {
        val prefs = UserPreferences(
            dailyReelQuota = 120,
            dailyMinuteQuota = 90,
            softFrictionEnabled = true,
            breathingDelaySeconds = 8f,
            sleepGuardEnabled = true,
            sleepGuardStartHour = 22,
            sleepGuardEndHour = 7,
            reelIslandEnabled = true,
            islandAlignment = IslandAlignment.RIGHT,
            islandOpacity = 0.75f,
            islandScale = IslandScale.LARGE,
            quotaAlertsEnabled = false,
            themeMode = "Pure AMOLED Black",
            emojiThresholds = EmojiThresholds(lowMax = 25, moderateMax = 60, highMax = 120),
            settingsUpdatedAtMillis = 1761300000000L
        )
        val model = CloudUserSettings.fromPreferences(uid = "uid_abc123", prefs = prefs)

        val createMap = model.toCreateMap()
        assertFalse(createMap.containsKey("id"))
        assertEquals("uid_abc123", createMap["userId"])
        assertEquals(25L, createMap["thresholdLowMax"])
        assertEquals(60L, createMap["thresholdModerateMax"])
        assertEquals(120L, createMap["thresholdHighMax"])
        assertEquals("RIGHT", createMap["islandAlignment"])
        assertEquals("LARGE", createMap["islandScale"])
        assertEquals(FieldValue.serverTimestamp(), createMap["createdAt"])
        assertEquals(FieldValue.serverTimestamp(), createMap["updatedAt"])

        val updateMap = model.toUpdateMap()
        assertFalse("Partial update must not overwrite createdAt", updateMap.containsKey("createdAt"))
        assertFalse("Partial update must not mutate userId", updateMap.containsKey("userId"))
        assertFalse("Partial update must not contain id", updateMap.containsKey("id"))
        assertEquals(FieldValue.serverTimestamp(), updateMap["updatedAt"])
    }
}
