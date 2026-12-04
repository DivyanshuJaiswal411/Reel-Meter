package com.example.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.ScrollSignalSample
import com.example.data.telemetry.UsageTelemetryManager
import com.example.data.telemetry.WindowStateSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional privacy-preserving Accessibility hook (canRetrieveWindowContent="false").
 *
 * Strictly observes package-level window state class/fullscreen metadata and
 * scroll timing + public scroll geometry signals inside com.instagram.android without
 * reading view hierarchy nodes, screen text, messages, usernames, or media.
 * All deduplication, context filtering, and confidence scoring are owned by ReelTrackingEngine.
 */
class ReelAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var trackingEngine: ReelTrackingEngine

    override fun onCreate() {
        super.onCreate()
        trackingEngine = ReelTrackingEngine.getInstance(applicationContext)
        scope.launch {
            runCatching { trackingEngine.refreshStatus() }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val evt = event ?: return
        if (evt.packageName?.toString() != UsageTelemetryManager.INSTAGRAM_PACKAGE) return
        val timestamp = System.currentTimeMillis()
        val engine = if (::trackingEngine.isInitialized) {
            trackingEngine
        } else {
            ReelTrackingEngine.getInstance(applicationContext)
        }

        when (evt.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val windowSignal = WindowStateSignal(
                    timestampMillis = timestamp,
                    className = evt.className?.toString(),
                    isFullScreen = evt.isFullScreen,
                    windowId = evt.windowId
                )
                engine.onAccessibilityWindowChanged(windowSignal)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val deltaX = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) evt.scrollDeltaX else -1
                val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) evt.scrollDeltaY else -1
                val sample = ScrollSignalSample(
                    timestampMillis = timestamp,
                    className = evt.className?.toString(),
                    isFullScreen = evt.isFullScreen,
                    windowId = evt.windowId,
                    fromIndex = evt.fromIndex,
                    toIndex = evt.toIndex,
                    itemCount = evt.itemCount,
                    scrollX = evt.scrollX,
                    scrollY = evt.scrollY,
                    scrollDeltaX = deltaX,
                    scrollDeltaY = deltaY,
                    maxScrollY = evt.maxScrollY
                )
                scope.launch {
                    engine.onAccessibilityScrollSignal(sample)
                }
            }
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
