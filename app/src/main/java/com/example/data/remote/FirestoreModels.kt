package com.example.data.remote

import androidx.annotation.Keep
import com.example.data.preferences.UserPreferences
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val handle: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    val dailyReelQuota: Long = 150L,
    val dailyMinuteQuota: Long = 120L,
    @com.google.firebase.firestore.ServerTimestamp val createdAt: Timestamp? = null,
    @com.google.firebase.firestore.ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toCreateMap(): Map<String, Any> {
        val raw = linkedMapOf<String, Any?>(
            "userId" to userId,
            "displayName" to displayName.trim().ifBlank { "Mindful User" }.take(60),
            "handle" to handle.trim().ifBlank { "@user" }.take(40),
            "email" to email.trim().take(120),
            "photoUrl" to photoUrl?.trim()?.takeIf { it.isNotEmpty() }?.take(500),
            "dailyReelQuota" to dailyReelQuota.coerceIn(10L, 1000L),
            "dailyMinuteQuota" to dailyMinuteQuota.coerceIn(10L, 720L),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }
}

@Keep
@IgnoreExtraProperties
data class CloudDailyStat(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val dayEpochMillis: Long = 0L,
    val instagramForegroundSeconds: Long = 0L,
    val estimatedReelSeconds: Long = 0L,
    val reelsDetected: Long = 0L,
    val reelsEstimated: Long = 0L,
    val accuracyTier: String = "USAGE_ESTIMATE",
    val sessionsCount: Long = 0L,
    val longestSessionSeconds: Long = 0L,
    val peakHour: Long = -1L,
    val clientUpdatedAtMillis: Long = 0L,
    @com.google.firebase.firestore.ServerTimestamp val createdAt: Timestamp? = null,
    @com.google.firebase.firestore.ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudScrollSession(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val startTimeMillis: Long = 0L,
    val endTimeMillis: Long = 0L,
    val instagramForegroundSeconds: Long = 0L,
    val estimatedReelSeconds: Long = 0L,
    val reelsDetected: Long = 0L,
    val reelsEstimated: Long = 0L,
    val accuracyTier: String = "USAGE_ESTIMATE",
    val source: String = "USAGE_EVENTS",
    val category: String = "Quick peek",
    val deleted: Boolean = false,
    val clientUpdatedAtMillis: Long = 0L,
    @com.google.firebase.firestore.ServerTimestamp val createdAt: Timestamp? = null,
    @com.google.firebase.firestore.ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudUserSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dailyReelQuota: Long = 150L,
    val dailyMinuteQuota: Long = 120L,
    val thresholdLowMax: Long = 30L,
    val thresholdModerateMax: Long = 75L,
    val thresholdHighMax: Long = 150L,
    val softFrictionEnabled: Boolean = false,
    val breathingDelaySeconds: Double = 5.0,
    val sleepGuardEnabled: Boolean = false,
    val sleepGuardStartHour: Long = 21L,
    val sleepGuardEndHour: Long = 7L,
    val reelIslandEnabled: Boolean = true,
    val islandAlignment: String = "CENTER",
    val islandOpacity: Double = 0.85,
    val islandScale: String = "COMPACT",
    val quotaAlertsEnabled: Boolean = true,
    val themeMode: String = "Obsidian Dark (System Default)",
    val clientUpdatedAtMillis: Long = 0L,
    @com.google.firebase.firestore.ServerTimestamp val createdAt: Timestamp? = null,
    @com.google.firebase.firestore.ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        fun fromPreferences(uid: String, prefs: UserPreferences, nowMillis: Long = System.currentTimeMillis()): CloudUserSettings {
            val thresholds = prefs.emojiThresholds.normalized()
            return CloudUserSettings(
                userId = uid,
                dailyReelQuota = prefs.dailyReelQuota.toLong().coerceIn(10L, 1000L),
                dailyMinuteQuota = prefs.dailyMinuteQuota.toLong().coerceIn(10L, 720L),
                thresholdLowMax = thresholds.lowMax.toLong(),
                thresholdModerateMax = thresholds.moderateMax.toLong(),
                thresholdHighMax = thresholds.highMax.toLong(),
                softFrictionEnabled = prefs.softFrictionEnabled,
                breathingDelaySeconds = prefs.breathingDelaySeconds.toDouble().coerceIn(1.0, 60.0),
                sleepGuardEnabled = prefs.sleepGuardEnabled,
                sleepGuardStartHour = prefs.sleepGuardStartHour.toLong().coerceIn(0L, 23L),
                sleepGuardEndHour = prefs.sleepGuardEndHour.toLong().coerceIn(0L, 23L),
                reelIslandEnabled = prefs.reelIslandEnabled,
                islandAlignment = prefs.islandAlignment.name,
                islandOpacity = prefs.islandOpacity.toDouble().coerceIn(0.1, 1.0),
                islandScale = prefs.islandScale.name,
                quotaAlertsEnabled = prefs.quotaAlertsEnabled,
                themeMode = prefs.themeMode.ifBlank { "Obsidian Dark (System Default)" }.take(80),
                clientUpdatedAtMillis = if (prefs.settingsUpdatedAtMillis > 0L) prefs.settingsUpdatedAtMillis else nowMillis
            )
        }
    }

    fun toCreateMap(): Map<String, Any> = linkedMapOf(
        "userId" to userId,
        "dailyReelQuota" to dailyReelQuota.coerceIn(10L, 1000L),
        "dailyMinuteQuota" to dailyMinuteQuota.coerceIn(10L, 720L),
        "thresholdLowMax" to thresholdLowMax.coerceIn(5L, 500L),
        "thresholdModerateMax" to thresholdModerateMax.coerceIn(thresholdLowMax + 1L, 750L),
        "thresholdHighMax" to thresholdHighMax.coerceIn(thresholdModerateMax + 1L, 1000L),
        "softFrictionEnabled" to softFrictionEnabled,
        "breathingDelaySeconds" to breathingDelaySeconds.coerceIn(1.0, 60.0),
        "sleepGuardEnabled" to sleepGuardEnabled,
        "sleepGuardStartHour" to sleepGuardStartHour.coerceIn(0L, 23L),
        "sleepGuardEndHour" to sleepGuardEndHour.coerceIn(0L, 23L),
        "reelIslandEnabled" to reelIslandEnabled,
        "islandAlignment" to islandAlignment,
        "islandOpacity" to islandOpacity.coerceIn(0.1, 1.0),
        "islandScale" to islandScale,
        "quotaAlertsEnabled" to quotaAlertsEnabled,
        "themeMode" to themeMode.take(80),
        "clientUpdatedAtMillis" to clientUpdatedAtMillis.coerceAtLeast(0L),
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )

    fun toUpdateMap(): Map<String, Any> = linkedMapOf(
        "dailyReelQuota" to dailyReelQuota.coerceIn(10L, 1000L),
        "dailyMinuteQuota" to dailyMinuteQuota.coerceIn(10L, 720L),
        "thresholdLowMax" to thresholdLowMax.coerceIn(5L, 500L),
        "thresholdModerateMax" to thresholdModerateMax.coerceIn(thresholdLowMax + 1L, 750L),
        "thresholdHighMax" to thresholdHighMax.coerceIn(thresholdModerateMax + 1L, 1000L),
        "softFrictionEnabled" to softFrictionEnabled,
        "breathingDelaySeconds" to breathingDelaySeconds.coerceIn(1.0, 60.0),
        "sleepGuardEnabled" to sleepGuardEnabled,
        "sleepGuardStartHour" to sleepGuardStartHour.coerceIn(0L, 23L),
        "sleepGuardEndHour" to sleepGuardEndHour.coerceIn(0L, 23L),
        "reelIslandEnabled" to reelIslandEnabled,
        "islandAlignment" to islandAlignment,
        "islandOpacity" to islandOpacity.coerceIn(0.1, 1.0),
        "islandScale" to islandScale,
        "quotaAlertsEnabled" to quotaAlertsEnabled,
        "themeMode" to themeMode.take(80),
        "clientUpdatedAtMillis" to clientUpdatedAtMillis.coerceAtLeast(0L),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}
