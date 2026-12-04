package com.example.data.telemetry

import com.example.data.local.TelemetryDateUtils
import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
data class AccessibilityCoordinatorSnapshot(
    val dateKey: String = "",
    val lastRawSignalMillis: Long = 0L,
    val lastAcceptedDwellMillis: Long = 0L,
    val consecutivePacedCount: Int = 0,
    val rawSignalsObserved: Int = 0,
    val suppressedSignalsCount: Int = 0,
    val confidenceSum: Float = 0f,
    val acceptedConfidenceCount: Int = 0,
    val windowContextName: String = WindowScrollContext.UNKNOWN.name,
    val lastWindowClassName: String? = null,
    val lastScrollClassName: String? = null,
    val lastWindowId: Int = -1,
    val lastFromIndex: Int = -1,
    val lastToIndex: Int = -1,
    val lastScrollX: Int = -1,
    val lastScrollY: Int = -1
)

/**
 * Pure-Kotlin confidence-based gate and context classifier for optional
 * Android Accessibility signals (`canRetrieveWindowContent = false`).
 *
 * Strictly ensures raw `TYPE_VIEW_SCROLLED` events NEVER translate 1:1 into
 * confirmed Reel counts:
 * - Deduplicates identical or sub-650ms echo scroll events
 * - Filters horizontal carousels / Story scrubs
 * - Suppresses scrolls inside non-Reel overlay/dialog/comment/DM/profile contexts
 * - Debounces rapid scroll bursts (< MIN_REEL_DWELL_MS)
 * - Scores accepted paced transitions via measurable dwell, scroll geometry,
 *   fullscreen context, and cadence continuity components in [0.0f, 1.0f]
 * - Supports full state snapshot serialization across process restarts
 */
class AccessibilitySignalCoordinator {

    private var activeDateKey: String = ""
    private var lastRawSignalMillis: Long = 0L
    private var lastAcceptedDwellMillis: Long = 0L
    private var consecutivePacedCount: Int = 0
    private var rawSignalsObserved: Int = 0
    private var suppressedSignalsCount: Int = 0
    private var confidenceSum: Float = 0f
    private var acceptedConfidenceCount: Int = 0

    private var windowContext: WindowScrollContext = WindowScrollContext.UNKNOWN
    private var lastWindowClassName: String? = null
    private var lastScrollClassName: String? = null
    private var lastWindowId: Int = -1
    private var lastFromIndex: Int = -1
    private var lastToIndex: Int = -1
    private var lastScrollX: Int = -1
    private var lastScrollY: Int = -1

    data class Evaluation(
        val decision: ScrollSignalDecision,
        val assistedSignalIncrement: Int,
        val rawSignalsObserved: Int,
        val suppressedSignalsCount: Int = 0,
        val eventConfidence: Float = 0f,
        val meanAcceptedConfidence: Float = 0f,
        val windowContext: WindowScrollContext = WindowScrollContext.UNKNOWN
    )

    @Synchronized
    fun onWindowStateChanged(signal: WindowStateSignal): WindowScrollContext {
        val nextContext = classifyWindowContext(signal)
        val previousContext = windowContext
        windowContext = nextContext
        lastWindowClassName = signal.className

        // Returning from a comments/share/dialog overlay back to main window should
        // re-establish the dwell baseline rather than counting closing an overlay as a Reel.
        if (previousContext == WindowScrollContext.NON_REEL_OVERLAY_OR_DIALOG &&
            nextContext == WindowScrollContext.FULLSCREEN_FEED_OR_REEL_CANDIDATE
        ) {
            lastAcceptedDwellMillis = 0L
            consecutivePacedCount = 0
        }
        return nextContext
    }

    @Synchronized
    fun evaluateScrollSignal(
        timestampMillis: Long,
        isTrackingPaused: Boolean,
        isScreenInteractive: Boolean,
        hasValidatedForegroundSession: Boolean
    ): Evaluation {
        return evaluateScrollSignal(
            sample = ScrollSignalSample(timestampMillis = timestampMillis),
            isTrackingPaused = isTrackingPaused,
            isScreenInteractive = isScreenInteractive,
            hasValidatedForegroundSession = hasValidatedForegroundSession,
            usageAccessConfirmed = hasValidatedForegroundSession
        )
    }

    @Synchronized
    fun evaluateScrollSignal(
        sample: ScrollSignalSample,
        isTrackingPaused: Boolean,
        isScreenInteractive: Boolean,
        hasValidatedForegroundSession: Boolean,
        usageAccessConfirmed: Boolean = hasValidatedForegroundSession
    ): Evaluation {
        val ts = sample.timestampMillis
        rollOverDayIfNeeded(ts)

        if (isTrackingPaused) {
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_TRACKING_PAUSED,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }
        if (!isScreenInteractive) {
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_SCREEN_NON_INTERACTIVE,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }
        if (!hasValidatedForegroundSession) {
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_NO_FOREGROUND_SESSION,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }
        if (ts < lastRawSignalMillis) {
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_OUT_OF_ORDER_TIMESTAMP,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }

        // Capture event arrival
        val prevRawMillis = lastRawSignalMillis
        val isEchoDuplicate = isDuplicateScrollEvent(sample, prevRawMillis)

        lastRawSignalMillis = ts
        rawSignalsObserved += 1

        if (isEchoDuplicate) {
            suppressedSignalsCount += 1
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_DUPLICATE_EVENT,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }

        if (isHorizontalCarouselScroll(sample)) {
            suppressedSignalsCount += 1
            rememberGeometry(sample)
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_HORIZONTAL_SCROLL,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }

        val sampleSignalsOverlay = !sample.isFullScreen || hasOverlayClassHint(sample.className)
        if (windowContext == WindowScrollContext.NON_REEL_OVERLAY_OR_DIALOG || sampleSignalsOverlay) {
            suppressedSignalsCount += 1
            rememberGeometry(sample)
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_OVERLAY_CONTEXT,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = if (sampleSignalsOverlay) {
                    WindowScrollContext.NON_REEL_OVERLAY_OR_DIALOG
                } else {
                    windowContext
                }
            )
        }

        if (lastAcceptedDwellMillis > 0L && (ts - lastAcceptedDwellMillis) < MIN_REEL_DWELL_MS) {
            suppressedSignalsCount += 1
            rememberGeometry(sample)
            return Evaluation(
                decision = ScrollSignalDecision.IGNORED_COOLDOWN_DEBOUNCED,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }

        val gapSinceLast = ts - lastAcceptedDwellMillis
        if (lastAcceptedDwellMillis == 0L || gapSinceLast > MAX_CADENCE_GAP_MS) {
            // First paced interaction in session/after idle gap establishes baseline anchor.
            lastAcceptedDwellMillis = ts
            consecutivePacedCount = 1
            rememberGeometry(sample)
            return Evaluation(
                decision = ScrollSignalDecision.AWAITING_PACED_CADENCE,
                assistedSignalIncrement = 0,
                rawSignalsObserved = rawSignalsObserved,
                suppressedSignalsCount = suppressedSignalsCount,
                meanAcceptedConfidence = meanConfidenceLocked(),
                windowContext = windowContext
            )
        }

        val confidence = computeTransitionConfidence(
            sample = sample,
            dwellMillis = gapSinceLast,
            usageAccessConfirmed = usageAccessConfirmed
        )

        lastAcceptedDwellMillis = ts
        consecutivePacedCount += 1
        confidenceSum += confidence
        acceptedConfidenceCount += 1
        rememberGeometry(sample)

        return Evaluation(
            decision = ScrollSignalDecision.SIGNAL_ACCEPTED_ASSISTED,
            assistedSignalIncrement = 1,
            rawSignalsObserved = rawSignalsObserved,
            suppressedSignalsCount = suppressedSignalsCount,
            eventConfidence = confidence,
            meanAcceptedConfidence = meanConfidenceLocked(),
            windowContext = windowContext
        )
    }

    @Synchronized
    fun onForegroundSessionEnded() {
        lastAcceptedDwellMillis = 0L
        consecutivePacedCount = 0
        windowContext = WindowScrollContext.UNKNOWN
        lastWindowId = -1
        lastFromIndex = -1
        lastToIndex = -1
        lastScrollX = -1
        lastScrollY = -1
    }

    @Synchronized
    fun reset() {
        activeDateKey = ""
        lastRawSignalMillis = 0L
        lastAcceptedDwellMillis = 0L
        consecutivePacedCount = 0
        rawSignalsObserved = 0
        suppressedSignalsCount = 0
        confidenceSum = 0f
        acceptedConfidenceCount = 0
        windowContext = WindowScrollContext.UNKNOWN
        lastWindowClassName = null
        lastScrollClassName = null
        lastWindowId = -1
        lastFromIndex = -1
        lastToIndex = -1
        lastScrollX = -1
        lastScrollY = -1
    }

    @Synchronized
    fun currentStats(): AccessibilityStatsSnapshot {
        return AccessibilityStatsSnapshot(
            rawSignalsObserved = rawSignalsObserved,
            suppressedSignalsCount = suppressedSignalsCount,
            meanAcceptedConfidence = meanConfidenceLocked(),
            acceptedConfidenceCount = acceptedConfidenceCount,
            windowContext = windowContext
        )
    }

    @Synchronized
    fun exportSnapshot(todayDateKey: String = activeDateKey): AccessibilityCoordinatorSnapshot {
        val resolvedKey = activeDateKey.ifBlank { todayDateKey }
        return AccessibilityCoordinatorSnapshot(
            dateKey = resolvedKey,
            lastRawSignalMillis = lastRawSignalMillis,
            lastAcceptedDwellMillis = lastAcceptedDwellMillis,
            consecutivePacedCount = consecutivePacedCount,
            rawSignalsObserved = rawSignalsObserved,
            suppressedSignalsCount = suppressedSignalsCount,
            confidenceSum = confidenceSum,
            acceptedConfidenceCount = acceptedConfidenceCount,
            windowContextName = windowContext.name,
            lastWindowClassName = lastWindowClassName,
            lastScrollClassName = lastScrollClassName,
            lastWindowId = lastWindowId,
            lastFromIndex = lastFromIndex,
            lastToIndex = lastToIndex,
            lastScrollX = lastScrollX,
            lastScrollY = lastScrollY
        )
    }

    @Synchronized
    fun restoreSnapshot(
        snapshot: AccessibilityCoordinatorSnapshot,
        todayDateKey: String,
        isSessionOpen: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (snapshot.dateKey.isBlank() || snapshot.dateKey != todayDateKey) {
            reset()
            activeDateKey = todayDateKey
            return
        }
        activeDateKey = snapshot.dateKey
        lastRawSignalMillis = snapshot.lastRawSignalMillis
        rawSignalsObserved = snapshot.rawSignalsObserved.coerceAtLeast(0)
        suppressedSignalsCount = snapshot.suppressedSignalsCount.coerceAtLeast(0)
        confidenceSum = snapshot.confidenceSum.coerceAtLeast(0f)
        acceptedConfidenceCount = snapshot.acceptedConfidenceCount.coerceAtLeast(0)
        lastWindowClassName = snapshot.lastWindowClassName
        lastScrollClassName = snapshot.lastScrollClassName
        lastWindowId = snapshot.lastWindowId
        lastFromIndex = snapshot.lastFromIndex
        lastToIndex = snapshot.lastToIndex
        lastScrollX = snapshot.lastScrollX
        lastScrollY = snapshot.lastScrollY
        windowContext = runCatching {
            WindowScrollContext.valueOf(snapshot.windowContextName)
        }.getOrDefault(WindowScrollContext.UNKNOWN)

        val withinCadenceWindow = snapshot.lastAcceptedDwellMillis > 0L &&
            (nowMillis - snapshot.lastAcceptedDwellMillis) in 0L..MAX_CADENCE_GAP_MS
        if (isSessionOpen && withinCadenceWindow) {
            lastAcceptedDwellMillis = snapshot.lastAcceptedDwellMillis
            consecutivePacedCount = snapshot.consecutivePacedCount.coerceAtLeast(0)
        } else {
            lastAcceptedDwellMillis = 0L
            consecutivePacedCount = 0
        }
    }

    data class AccessibilityStatsSnapshot(
        val rawSignalsObserved: Int,
        val suppressedSignalsCount: Int,
        val meanAcceptedConfidence: Float,
        val acceptedConfidenceCount: Int,
        val windowContext: WindowScrollContext
    )

    private fun rollOverDayIfNeeded(timestampMillis: Long) {
        if (timestampMillis <= 0L) return
        val key = TelemetryDateUtils.dateKeyFromMillis(timestampMillis)
        if (activeDateKey.isBlank()) {
            activeDateKey = key
            return
        }
        if (key != activeDateKey) {
            // Preserve live session cadence anchor if crossing midnight within cadence window,
            // while resetting per-day counters cleanly at the midnight boundary.
            activeDateKey = key
            rawSignalsObserved = 0
            suppressedSignalsCount = 0
            confidenceSum = 0f
            acceptedConfidenceCount = 0
        }
    }

    private fun isDuplicateScrollEvent(sample: ScrollSignalSample, prevRawMillis: Long): Boolean {
        if (prevRawMillis <= 0L) return false
        val dt = sample.timestampMillis - prevRawMillis
        if (dt in 0L until DUPLICATE_EVENT_WINDOW_MS) {
            return true
        }
        val sameClass = !sample.className.isNullOrBlank() && sample.className == lastScrollClassName
        val sameWindow = sample.windowId >= 0 && sample.windowId == lastWindowId
        val hasValidIndex = sample.fromIndex >= 0 && sample.toIndex >= 0
        val sameIndices = hasValidIndex &&
            sample.fromIndex == lastFromIndex &&
            sample.toIndex == lastToIndex
        val sameScrollY = sample.scrollY >= 0 && sample.scrollY == lastScrollY
        val zeroDeltaY = sample.scrollDeltaY == 0
        val sameScrollX = sample.scrollX < 0 || lastScrollX < 0 || sample.scrollX == lastScrollX
        val zeroDeltaX = sample.scrollDeltaX == 0 || sample.scrollDeltaX == -1

        if ((sameClass || sameWindow) && sameIndices && (sameScrollY || zeroDeltaY) && sameScrollX && zeroDeltaX) {
            return true
        }
        return false
    }

    private fun isHorizontalCarouselScroll(sample: ScrollSignalSample): Boolean {
        val dx = sample.scrollDeltaX
        val dy = sample.scrollDeltaY
        if (dx != -1 && dy != -1) {
            if (abs(dx) > 0 && abs(dx) > abs(dy)) return true
        }
        val movedXOnly = sample.scrollX >= 0 && lastScrollX >= 0 &&
            sample.scrollX != lastScrollX &&
            (sample.scrollY < 0 || sample.scrollY == lastScrollY) &&
            (sample.scrollDeltaY <= 0)
        return movedXOnly
    }

    private fun computeTransitionConfidence(
        sample: ScrollSignalSample,
        dwellMillis: Long,
        usageAccessConfirmed: Boolean
    ): Float {
        // 1. Dwell plausibility (max 0.35)
        val dwellScore = when {
            dwellMillis in MIN_REEL_DWELL_MS..90_000L -> 0.35f
            dwellMillis <= MAX_CADENCE_GAP_MS -> 0.20f
            else -> 0.10f
        }

        // 2. Vertical geometry / pager advance (max 0.30)
        val indexDelta = if (sample.toIndex >= 0 && lastToIndex >= 0) {
            sample.toIndex - lastToIndex
        } else {
            -1
        }
        val isPagerClass = sample.className?.contains("ViewPager", ignoreCase = true) == true ||
            sample.className?.contains("Pager", ignoreCase = true) == true
        val hasPositiveVerticalMove = sample.scrollDeltaY > 0 ||
            (sample.scrollY >= 0 && lastScrollY >= 0 && sample.scrollY > lastScrollY)
        val geometryScore = when {
            indexDelta == 1 || (isPagerClass && hasPositiveVerticalMove) -> 0.30f
            indexDelta > 1 || hasPositiveVerticalMove -> 0.20f
            else -> 0.10f // Geometry unavailable on OEM or untagged view; penalize honestly
        }

        // 3. Context certainty (max 0.25)
        val contextScore = if (usageAccessConfirmed && sample.isFullScreen &&
            windowContext != WindowScrollContext.NON_REEL_OVERLAY_OR_DIALOG
        ) {
            0.25f
        } else {
            0.12f
        }

        // 4. Cadence continuity (max 0.10)
        val cadenceScore = if (consecutivePacedCount >= 2) 0.10f else 0.06f

        return (dwellScore + geometryScore + contextScore + cadenceScore).coerceIn(0f, 1f)
    }

    private fun rememberGeometry(sample: ScrollSignalSample) {
        if (!sample.className.isNullOrBlank()) {
            lastScrollClassName = sample.className
        }
        if (sample.windowId >= 0) {
            lastWindowId = sample.windowId
        }
        if (sample.fromIndex >= 0) {
            lastFromIndex = sample.fromIndex
        }
        if (sample.toIndex >= 0) {
            lastToIndex = sample.toIndex
        }
        if (sample.scrollX >= 0) {
            lastScrollX = sample.scrollX
        }
        if (sample.scrollY >= 0) {
            lastScrollY = sample.scrollY
        }
    }

    private fun meanConfidenceLocked(): Float {
        if (acceptedConfidenceCount <= 0) return 0f
        return (confidenceSum / acceptedConfidenceCount.toFloat()).coerceIn(0f, 1f)
    }

    companion object {
        const val DUPLICATE_EVENT_WINDOW_MS = 650L
        const val MIN_REEL_DWELL_MS = 4_000L
        const val MAX_CADENCE_GAP_MS = 120_000L

        private val OVERLAY_CLASS_HINTS = listOf(
            "dialog",
            "bottomsheet",
            "popupwindow",
            "comment",
            "share",
            "composer",
            "direct",
            "profile",
            "search",
            "camera",
            "story",
            "inputmethod",
            "menu",
            "drawer"
        )

        fun hasOverlayClassHint(className: String?): Boolean {
            if (className.isNullOrBlank()) return false
            val lower = className.lowercase()
            return OVERLAY_CLASS_HINTS.any { lower.contains(it) }
        }

        fun classifyWindowContext(signal: WindowStateSignal): WindowScrollContext {
            if (!signal.isFullScreen || hasOverlayClassHint(signal.className)) {
                return WindowScrollContext.NON_REEL_OVERLAY_OR_DIALOG
            }
            return WindowScrollContext.FULLSCREEN_FEED_OR_REEL_CANDIDATE
        }
    }
}
