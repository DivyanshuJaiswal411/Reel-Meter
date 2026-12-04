package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.telemetry.AccessibilityCoordinatorSnapshot
import com.example.data.telemetry.DailySourceSnapshot
import com.example.domain.intervention.InterventionPersistenceState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "reelmeter_prefs")

enum class IslandAlignment(val label: String) {
    LEFT("Top Left"),
    CENTER("Top Center (Default)"),
    RIGHT("Top Right"),
    FREE("Free Float (Draggable)")
}

enum class IslandScale(val label: String, val heightLabel: String) {
    COMPACT("Compact", "28dp H"),
    STANDARD("Standard", "34dp H"),
    LARGE("Large", "40dp H")
}

data class EmojiThresholds(
    val lowMax: Int = 30,
    val moderateMax: Int = 75,
    val highMax: Int = 150
) {
    fun normalized(): EmojiThresholds {
        val low = lowMax.coerceIn(5, 500)
        val moderate = moderateMax.coerceIn(low + 5, 750)
        val high = highMax.coerceIn(moderate + 5, 1000)
        return EmojiThresholds(lowMax = low, moderateMax = moderate, highMax = high)
    }

    fun emojiFor(count: Int): String {
        val safeCount = count.coerceAtLeast(0)
        return when {
            safeCount <= lowMax -> "😊"
            safeCount <= moderateMax -> "😐"
            safeCount <= highMax -> "😵"
            else -> "🥵"
        }
    }

    fun labelFor(count: Int): String {
        val safeCount = count.coerceAtLeast(0)
        return when {
            safeCount == 0 -> "No activity logged"
            safeCount <= lowMax -> "Mindful pace"
            safeCount <= moderateMax -> "Moderate scrolling"
            safeCount <= highMax -> "Elevated usage"
            else -> "High volume threshold"
        }
    }

    fun rangeLabelForTier(tierIndex: Int): String {
        return when (tierIndex) {
            0 -> "0-$lowMax Low usage"
            1 -> "${lowMax + 1}-$moderateMax Moderate"
            2 -> "${moderateMax + 1}-$highMax High usage"
            else -> "${highMax + 1}+ Friction alert"
        }
    }
}

@Serializable
data class NotificationLedgerState(
    val lastEvaluatedDateKey: String = "",
    val firedDailyThresholdKeys: Set<String> = emptySet(),
    val lastMindfulReminderAtMillis: Long = 0L,
    val lastMindfulReminderReason: String = "",
    val lastReminderDismissedAtMillis: Long = 0L
)

data class UserPreferences(
    val onboardingCompleted: Boolean = false,
    val userName: String = "Mindful User",
    val userHandle: String = "@local",
    val userEmail: String = "",
    val dailyReelQuota: Int = 150,
    val dailyMinuteQuota: Int = 120,
    val softFrictionEnabled: Boolean = false,
    val breathingDelaySeconds: Float = 5.0f,
    val sleepGuardEnabled: Boolean = false,
    val sleepGuardStartHour: Int = 21,
    val sleepGuardEndHour: Int = 7,
    val reelIslandEnabled: Boolean = true,
    val islandAlignment: IslandAlignment = IslandAlignment.CENTER,
    val islandOpacity: Float = 0.85f,
    val islandScale: IslandScale = IslandScale.COMPACT,
    val notificationsEnabled: Boolean = true,
    val quotaAlertsEnabled: Boolean = true,
    val mindfulRemindersEnabled: Boolean = true,
    val quietHoursEnabled: Boolean = false,
    val quietHoursStartHour: Int = 22,
    val quietHoursEndHour: Int = 7,
    val reminderCooldownMinutes: Int = 60,
    val notificationPermissionRequested: Boolean = false,
    val notificationPermissionDenied: Boolean = false,
    val themeMode: String = "Obsidian Dark (System Default)",
    val emojiThresholds: EmojiThresholds = EmojiThresholds(),
    val trackingPaused: Boolean = false,
    val settingsUpdatedAtMillis: Long = 0L
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_HANDLE = stringPreferencesKey("user_handle")
        val USER_EMAIL = stringPreferencesKey("user_email")
        val DAILY_REEL_QUOTA = intPreferencesKey("daily_reel_quota")
        val DAILY_MINUTE_QUOTA = intPreferencesKey("daily_minute_quota")
        val SOFT_FRICTION_ENABLED = booleanPreferencesKey("soft_friction_enabled")
        val BREATHING_DELAY_SECONDS = floatPreferencesKey("breathing_delay_seconds")
        val SLEEP_GUARD_ENABLED = booleanPreferencesKey("sleep_guard_enabled")
        val SLEEP_GUARD_START_HOUR = intPreferencesKey("sleep_guard_start_hour")
        val SLEEP_GUARD_END_HOUR = intPreferencesKey("sleep_guard_end_hour")
        val REEL_ISLAND_ENABLED = booleanPreferencesKey("reel_island_enabled")
        val ISLAND_ALIGNMENT = stringPreferencesKey("island_alignment")
        val ISLAND_OPACITY = floatPreferencesKey("island_opacity")
        val ISLAND_SCALE = stringPreferencesKey("island_scale")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val QUOTA_ALERTS_ENABLED = booleanPreferencesKey("quota_alerts_enabled")
        val MINDFUL_REMINDERS_ENABLED = booleanPreferencesKey("mindful_reminders_enabled")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_HOURS_START_HOUR = intPreferencesKey("quiet_hours_start_hour")
        val QUIET_HOURS_END_HOUR = intPreferencesKey("quiet_hours_end_hour")
        val REMINDER_COOLDOWN_MINUTES = intPreferencesKey("reminder_cooldown_minutes")
        val NOTIFICATION_PERMISSION_REQUESTED = booleanPreferencesKey("notification_permission_requested")
        val NOTIFICATION_PERMISSION_DENIED = booleanPreferencesKey("notification_permission_denied")
        val NOTIFICATION_LEDGER_JSON = stringPreferencesKey("notification_ledger_json")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THRESHOLD_LOW_MAX = intPreferencesKey("threshold_low_max")
        val THRESHOLD_MODERATE_MAX = intPreferencesKey("threshold_moderate_max")
        val THRESHOLD_HIGH_MAX = intPreferencesKey("threshold_high_max")
        val TRACKING_PAUSED = booleanPreferencesKey("tracking_paused")
        val OPEN_IG_SESSION_START_MILLIS = longPreferencesKey("open_ig_session_start_millis")
        val DAILY_SOURCE_SNAPSHOTS_JSON = stringPreferencesKey("daily_source_snapshots_json")
        val ACCESSIBILITY_COORDINATOR_JSON = stringPreferencesKey("accessibility_coordinator_json")
        val SETTINGS_UPDATED_AT = longPreferencesKey("settings_updated_at")
        val INTERVENTION_LAST_DISMISSED_AT = longPreferencesKey("intervention_last_dismissed_at")
        val INTERVENTION_DISMISSED_SESSION_START = longPreferencesKey("intervention_dismissed_session_start")
        val INTERVENTION_DISMISSED_TIER = intPreferencesKey("intervention_dismissed_tier")
        val INTERVENTION_CONTINUE_UNTIL = longPreferencesKey("intervention_continue_until")
        val INTERVENTION_ACK_TIER = intPreferencesKey("intervention_ack_tier")
        val INTERVENTION_ACK_SESSION_START = longPreferencesKey("intervention_ack_session_start")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val rawThresholds = EmojiThresholds(
            lowMax = prefs[Keys.THRESHOLD_LOW_MAX] ?: 30,
            moderateMax = prefs[Keys.THRESHOLD_MODERATE_MAX] ?: 75,
            highMax = prefs[Keys.THRESHOLD_HIGH_MAX] ?: 150
        ).normalized()

        UserPreferences(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            userName = prefs[Keys.USER_NAME] ?: "Mindful User",
            userHandle = prefs[Keys.USER_HANDLE] ?: "@local",
            userEmail = prefs[Keys.USER_EMAIL] ?: "",
            dailyReelQuota = prefs[Keys.DAILY_REEL_QUOTA] ?: 150,
            dailyMinuteQuota = prefs[Keys.DAILY_MINUTE_QUOTA] ?: 120,
            softFrictionEnabled = prefs[Keys.SOFT_FRICTION_ENABLED] ?: false,
            breathingDelaySeconds = prefs[Keys.BREATHING_DELAY_SECONDS] ?: 5.0f,
            sleepGuardEnabled = prefs[Keys.SLEEP_GUARD_ENABLED] ?: false,
            sleepGuardStartHour = prefs[Keys.SLEEP_GUARD_START_HOUR] ?: 21,
            sleepGuardEndHour = prefs[Keys.SLEEP_GUARD_END_HOUR] ?: 7,
            reelIslandEnabled = prefs[Keys.REEL_ISLAND_ENABLED] ?: true,
            islandAlignment = prefs[Keys.ISLAND_ALIGNMENT]?.let {
                runCatching { IslandAlignment.valueOf(it) }.getOrNull()
            } ?: IslandAlignment.CENTER,
            islandOpacity = prefs[Keys.ISLAND_OPACITY] ?: 0.85f,
            islandScale = prefs[Keys.ISLAND_SCALE]?.let {
                runCatching { IslandScale.valueOf(it) }.getOrNull()
            } ?: IslandScale.COMPACT,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            quotaAlertsEnabled = prefs[Keys.QUOTA_ALERTS_ENABLED] ?: true,
            mindfulRemindersEnabled = prefs[Keys.MINDFUL_REMINDERS_ENABLED] ?: true,
            quietHoursEnabled = prefs[Keys.QUIET_HOURS_ENABLED] ?: false,
            quietHoursStartHour = prefs[Keys.QUIET_HOURS_START_HOUR] ?: 22,
            quietHoursEndHour = prefs[Keys.QUIET_HOURS_END_HOUR] ?: 7,
            reminderCooldownMinutes = (prefs[Keys.REMINDER_COOLDOWN_MINUTES] ?: 60).coerceIn(15, 240),
            notificationPermissionRequested = prefs[Keys.NOTIFICATION_PERMISSION_REQUESTED] ?: false,
            notificationPermissionDenied = prefs[Keys.NOTIFICATION_PERMISSION_DENIED] ?: false,
            themeMode = prefs[Keys.THEME_MODE] ?: "Obsidian Dark (System Default)",
            emojiThresholds = rawThresholds,
            trackingPaused = prefs[Keys.TRACKING_PAUSED] ?: false,
            settingsUpdatedAtMillis = prefs[Keys.SETTINGS_UPDATED_AT] ?: 0L
        )
    }

    val interventionStateFlow: Flow<InterventionPersistenceState> = context.dataStore.data.map { prefs ->
        InterventionPersistenceState(
            lastDismissedAtMillis = prefs[Keys.INTERVENTION_LAST_DISMISSED_AT] ?: 0L,
            dismissedSessionStartMillis = prefs[Keys.INTERVENTION_DISMISSED_SESSION_START] ?: 0L,
            dismissedTierIndex = prefs[Keys.INTERVENTION_DISMISSED_TIER] ?: -1,
            continueUntilMillis = prefs[Keys.INTERVENTION_CONTINUE_UNTIL] ?: 0L,
            lastAcknowledgedTierIndex = prefs[Keys.INTERVENTION_ACK_TIER] ?: -1,
            acknowledgedSessionStartMillis = prefs[Keys.INTERVENTION_ACK_SESSION_START] ?: 0L
        )
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit {
            it[Keys.ONBOARDING_COMPLETED] = completed
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun updateProfile(name: String, handle: String, email: String) {
        context.dataStore.edit {
            it[Keys.USER_NAME] = name.trim().ifEmpty { "Mindful User" }
            it[Keys.USER_HANDLE] = handle.trim().ifEmpty { "@local" }
            it[Keys.USER_EMAIL] = email.trim()
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun updateQuota(reelQuota: Int, minuteQuota: Int) {
        context.dataStore.edit {
            it[Keys.DAILY_REEL_QUOTA] = reelQuota.coerceIn(20, 500)
            it[Keys.DAILY_MINUTE_QUOTA] = minuteQuota.coerceIn(15, 360)
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun updateEmojiThresholds(thresholds: EmojiThresholds) {
        val clean = thresholds.normalized()
        context.dataStore.edit {
            it[Keys.THRESHOLD_LOW_MAX] = clean.lowMax
            it[Keys.THRESHOLD_MODERATE_MAX] = clean.moderateMax
            it[Keys.THRESHOLD_HIGH_MAX] = clean.highMax
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setSoftFriction(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.SOFT_FRICTION_ENABLED] = enabled
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setBreathingDelay(seconds: Float) {
        context.dataStore.edit {
            it[Keys.BREATHING_DELAY_SECONDS] = seconds.coerceIn(1f, 6f)
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setSleepGuard(enabled: Boolean, startHour: Int = 21, endHour: Int = 7) {
        context.dataStore.edit {
            it[Keys.SLEEP_GUARD_ENABLED] = enabled
            it[Keys.SLEEP_GUARD_START_HOUR] = startHour
            it[Keys.SLEEP_GUARD_END_HOUR] = endHour
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setReelIslandEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.REEL_ISLAND_ENABLED] = enabled
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setIslandAlignment(alignment: IslandAlignment) {
        context.dataStore.edit {
            it[Keys.ISLAND_ALIGNMENT] = alignment.name
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setIslandOpacity(opacity: Float) {
        context.dataStore.edit {
            it[Keys.ISLAND_OPACITY] = opacity.coerceIn(0.4f, 1.0f)
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setIslandScale(scale: IslandScale) {
        context.dataStore.edit {
            it[Keys.ISLAND_SCALE] = scale.name
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.NOTIFICATIONS_ENABLED] = enabled
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setQuotaAlertsEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.QUOTA_ALERTS_ENABLED] = enabled
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setMindfulRemindersEnabled(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.MINDFUL_REMINDERS_ENABLED] = enabled
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setQuietHours(enabled: Boolean, startHour: Int = 22, endHour: Int = 7) {
        context.dataStore.edit {
            it[Keys.QUIET_HOURS_ENABLED] = enabled
            it[Keys.QUIET_HOURS_START_HOUR] = startHour.coerceIn(0, 23)
            it[Keys.QUIET_HOURS_END_HOUR] = endHour.coerceIn(0, 23)
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setReminderCooldownMinutes(minutes: Int) {
        context.dataStore.edit {
            it[Keys.REMINDER_COOLDOWN_MINUTES] = minutes.coerceIn(15, 240)
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun recordNotificationPermissionResult(granted: Boolean, denied: Boolean) {
        context.dataStore.edit {
            it[Keys.NOTIFICATION_PERMISSION_REQUESTED] = true
            it[Keys.NOTIFICATION_PERMISSION_DENIED] = !granted && denied
        }
    }

    suspend fun getNotificationLedgerState(): NotificationLedgerState {
        val raw = context.dataStore.data.first()[Keys.NOTIFICATION_LEDGER_JSON].orEmpty()
        if (raw.isBlank()) return NotificationLedgerState()
        return runCatching {
            snapshotJson.decodeFromString(NotificationLedgerState.serializer(), raw)
        }.getOrDefault(NotificationLedgerState())
    }

    suspend fun saveNotificationLedgerState(ledger: NotificationLedgerState) {
        val encoded = snapshotJson.encodeToString(NotificationLedgerState.serializer(), ledger)
        context.dataStore.edit {
            it[Keys.NOTIFICATION_LEDGER_JSON] = encoded
        }
    }

    suspend fun recordReminderDismissed(nowMillis: Long = System.currentTimeMillis()) {
        val current = getNotificationLedgerState()
        saveNotificationLedgerState(
            current.copy(lastReminderDismissedAtMillis = maxOf(current.lastReminderDismissedAtMillis, nowMillis))
        )
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit {
            it[Keys.THEME_MODE] = mode
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setTrackingPaused(paused: Boolean) {
        context.dataStore.edit {
            it[Keys.TRACKING_PAUSED] = paused
            it[Keys.SETTINGS_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun getOpenInstagramSessionStartMillis(): Long {
        return context.dataStore.data.first()[Keys.OPEN_IG_SESSION_START_MILLIS] ?: 0L
    }

    suspend fun setOpenInstagramSessionStartMillis(startMillis: Long) {
        context.dataStore.edit {
            it[Keys.OPEN_IG_SESSION_START_MILLIS] = startMillis
        }
    }

    suspend fun getDailySourceSnapshots(): Map<String, DailySourceSnapshot> {
        val raw = context.dataStore.data.first()[Keys.DAILY_SOURCE_SNAPSHOTS_JSON].orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            snapshotJson.decodeFromString(snapshotMapSerializer, raw)
        }.getOrDefault(emptyMap())
    }

    suspend fun saveDailySourceSnapshots(updated: Map<String, DailySourceSnapshot>) {
        // Keep most recent 30 days to bound DataStore payload size cleanly.
        val pruned = if (updated.size > 30) {
            updated.toSortedMap().entries.toList().takeLast(30).associate { it.key to it.value }
        } else {
            updated
        }
        val encoded = snapshotJson.encodeToString(snapshotMapSerializer, pruned)
        context.dataStore.edit {
            it[Keys.DAILY_SOURCE_SNAPSHOTS_JSON] = encoded
        }
    }

    suspend fun getAccessibilityCoordinatorSnapshot(): AccessibilityCoordinatorSnapshot? {
        val raw = context.dataStore.data.first()[Keys.ACCESSIBILITY_COORDINATOR_JSON].orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            snapshotJson.decodeFromString(AccessibilityCoordinatorSnapshot.serializer(), raw)
        }.getOrNull()
    }

    suspend fun saveAccessibilityCoordinatorSnapshot(snapshot: AccessibilityCoordinatorSnapshot) {
        val encoded = snapshotJson.encodeToString(AccessibilityCoordinatorSnapshot.serializer(), snapshot)
        context.dataStore.edit {
            it[Keys.ACCESSIBILITY_COORDINATOR_JSON] = encoded
        }
    }

    suspend fun clearDailySourceSnapshots() {
        context.dataStore.edit {
            it.remove(Keys.DAILY_SOURCE_SNAPSHOTS_JSON)
            it.remove(Keys.ACCESSIBILITY_COORDINATOR_JSON)
            it.remove(Keys.NOTIFICATION_LEDGER_JSON)
            it[Keys.OPEN_IG_SESSION_START_MILLIS] = 0L
        }
    }

    suspend fun recordInterventionDismissed(
        tierIndex: Int,
        sessionStartMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        context.dataStore.edit {
            it[Keys.INTERVENTION_LAST_DISMISSED_AT] = nowMillis
            it[Keys.INTERVENTION_DISMISSED_SESSION_START] = sessionStartMillis
            it[Keys.INTERVENTION_DISMISSED_TIER] = tierIndex
        }
    }

    suspend fun recordIntentionalContinue(
        tierIndex: Int,
        sessionStartMillis: Long,
        cooldownUntilMillis: Long
    ) {
        context.dataStore.edit {
            it[Keys.INTERVENTION_CONTINUE_UNTIL] = cooldownUntilMillis
            it[Keys.INTERVENTION_ACK_TIER] = tierIndex
            it[Keys.INTERVENTION_ACK_SESSION_START] = sessionStartMillis
        }
    }

    suspend fun clearInterventionCooldown() {
        context.dataStore.edit {
            it.remove(Keys.INTERVENTION_LAST_DISMISSED_AT)
            it.remove(Keys.INTERVENTION_DISMISSED_SESSION_START)
            it.remove(Keys.INTERVENTION_DISMISSED_TIER)
            it.remove(Keys.INTERVENTION_CONTINUE_UNTIL)
            it.remove(Keys.INTERVENTION_ACK_TIER)
            it.remove(Keys.INTERVENTION_ACK_SESSION_START)
        }
    }

    suspend fun resetAll() {
        context.dataStore.edit { it.clear() }
    }

    companion object {
        private val snapshotJson = Json { ignoreUnknownKeys = true }
        private val snapshotMapSerializer = MapSerializer(String.serializer(), DailySourceSnapshot.serializer())
    }
}
