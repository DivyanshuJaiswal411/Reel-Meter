package com.example.data.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.ReelMeterDatabase
import com.example.data.local.TelemetryDateUtils
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.telemetry.PermissionStatusHelper
import com.example.data.telemetry.ReelTrackingEngine
import com.example.service.NotificationActionReceiver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.TimeZone

object ReelMeterNotificationManager {

    private val evaluationMutex = Mutex()

    fun ensureNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channels = ReelMeterNotificationChannels.allChannels.map { spec ->
            NotificationChannel(spec.id, spec.name, spec.importance).apply {
                description = spec.description
            }
        }
        manager.createNotificationChannels(channels)
    }

    suspend fun evaluateAndNotify(
        context: Context,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): NotificationPolicyDecision {
        val appContext = context.applicationContext
        ensureNotificationChannels(appContext)

        return evaluationMutex.withLock {
            val dao = ReelMeterDatabase.getInstance(appContext).telemetryDao()
            val prefsRepo = UserPreferencesRepository(appContext)
            val trackingState = ReelTrackingEngine.getInstance(appContext).state.value
            val prefs = prefsRepo.preferencesFlow.first()
            val interventionPersistence = prefsRepo.interventionStateFlow.first()
            val ledger = prefsRepo.getNotificationLedgerState()
            val dateKey = TelemetryDateUtils.dateKeyFromMillis(nowMillis, timeZone)
            val today = dao.getDailyByKeyOnce(dateKey)
            val permissionGranted = PermissionStatusHelper.hasNotificationPermission(appContext)

            val decision = NotificationPolicyEngine.evaluate(
                today = today,
                prefs = prefs,
                trackingState = trackingState,
                interventionPersistence = interventionPersistence,
                ledger = ledger,
                permissionGranted = permissionGranted,
                nowMillis = nowMillis,
                timeZone = timeZone
            )

            if (decision.updatedLedger != ledger) {
                prefsRepo.saveNotificationLedgerState(decision.updatedLedger)
            }

            if (permissionGranted && decision.notificationsToPost.isNotEmpty()) {
                val compatManager = NotificationManagerCompat.from(appContext)
                if (compatManager.areNotificationsEnabled()) {
                    decision.notificationsToPost.forEach { candidate ->
                        postCandidate(appContext, compatManager, candidate)
                    }
                }
            }

            decision
        }
    }

    suspend fun dismissReminderNotification(
        context: Context,
        notificationId: Int,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val appContext = context.applicationContext
        evaluationMutex.withLock {
            NotificationManagerCompat.from(appContext).cancel(notificationId)
            UserPreferencesRepository(appContext).recordReminderDismissed(nowMillis)
        }
    }

    private fun postCandidate(
        context: Context,
        manager: NotificationManagerCompat,
        candidate: NotificationCandidate
    ) {
        val primaryPendingIntent = buildActivityPendingIntent(
            context = context,
            requestCode = candidate.notificationId * 10 + 1,
            routeExtra = candidate.primaryRouteExtra
        )
        val dashboardPendingIntent = buildActivityPendingIntent(
            context = context,
            requestCode = candidate.notificationId * 10 + 2,
            routeExtra = MainActivity.ROUTE_EXTRA_HOME
        )
        val analyticsPendingIntent = buildActivityPendingIntent(
            context = context,
            requestCode = candidate.notificationId * 10 + 3,
            routeExtra = MainActivity.ROUTE_EXTRA_ANALYTICS
        )

        val priority = if (candidate.channelId == ReelMeterNotificationChannels.CHANNEL_QUOTA_REACHED) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        val builder = NotificationCompat.Builder(context, candidate.channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(candidate.title)
            .setContentText(candidate.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(candidate.body))
            .setContentIntent(primaryPendingIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(priority)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .addAction(0, "View Dashboard", dashboardPendingIntent)
            .addAction(0, "View Analytics", analyticsPendingIntent)

        if (candidate.includeDismissAction) {
            val dismissIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = NotificationActionReceiver.ACTION_DISMISS_REMINDER
                putExtra(NotificationActionReceiver.EXTRA_NOTIFICATION_ID, candidate.notificationId)
            }
            val dismissPendingIntent = PendingIntent.getBroadcast(
                context,
                candidate.notificationId * 10 + 4,
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Dismiss", dismissPendingIntent)
        }

        runCatching {
            manager.notify(candidate.notificationId, builder.build())
        }
    }

    fun buildActivityPendingIntent(
        context: Context,
        requestCode: Int,
        routeExtra: String
    ): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = "com.example.action.OPEN_ROUTE_$routeExtra"
            putExtra(MainActivity.EXTRA_TARGET_ROUTE, routeExtra)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
