package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.DailyTelemetryEntity
import com.example.data.preferences.IslandAlignment
import com.example.data.preferences.IslandScale
import com.example.data.preferences.UserPreferences
import com.example.data.repository.ReelMeterRepository
import com.example.data.telemetry.PermissionStatusHelper
import com.example.data.telemetry.ReelTrackingEngine
import com.example.data.telemetry.TrackingEngineState
import com.example.data.telemetry.TrackingStatus
import com.example.domain.intervention.InterventionPersistenceState
import com.example.domain.intervention.InterventionSeverity
import com.example.domain.intervention.MindfulInterventionEngine
import com.example.domain.intervention.MindfulInterventionEvaluation
import com.example.domain.intervention.OverlayLayoutRenderKey
import com.example.domain.intervention.OverlayVisibilityDecision
import com.example.domain.intervention.OverlayVisibilityInput
import com.example.domain.intervention.ReelIslandDisplaySnapshot
import com.example.domain.intervention.ReelIslandVisibilityPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Lifecycle-aware floating WindowManager service for Reel Island (Stage 5).
 *
 * - Attaches overlay ONLY when Instagram (com.instagram.android) is genuinely in foreground,
 *   screen is interactive & unlocked, tracking is active, and Overlay + Usage Access are granted.
 * - Immediately removes overlay on background transition, screen off, keyguard lock, pause, or revocation.
 * - Provides compact pill + expandable Obsidian Dark telemetry card + non-judgmental mindful prompts.
 */
class ReelIslandOverlayService : Service() {

    private data class DeviceScreenState(
        val isInteractive: Boolean = true,
        val isKeyguardLocked: Boolean = false
    ) {
        val isUnlockedAndInteractive: Boolean get() = isInteractive && !isKeyguardLocked
    }

    private data class OverlayRenderBundle(
        val today: DailyTelemetryEntity?,
        val prefs: UserPreferences,
        val engineState: TrackingEngineState,
        val persistence: InterventionPersistenceState,
        val screenState: DeviceScreenState,
        val isExpanded: Boolean
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private lateinit var repository: ReelMeterRepository
    private lateinit var trackingEngine: ReelTrackingEngine

    private val screenStateFlow = MutableStateFlow(DeviceScreenState())
    private val isExpandedFlow = MutableStateFlow(false)

    private var rootContainer: LinearLayout? = null
    private var pillRow: LinearLayout? = null
    private var emojiTextView: TextView? = null
    private var countTextView: TextView? = null
    private var alertDotView: View? = null

    private var expandedCard: LinearLayout? = null
    private var cardStatusTitleView: TextView? = null
    private var cardAccuracyBadgeView: TextView? = null
    private var cardFgTimeValueView: TextView? = null
    private var cardReelTimeValueView: TextView? = null
    private var cardCountsLineView: TextView? = null

    private var interventionBox: LinearLayout? = null
    private var interventionHeadlineView: TextView? = null
    private var interventionBodyView: TextView? = null
    private var btnTakeBreak: TextView? = null
    private var btnContinue: TextView? = null
    private var btnDismiss: TextView? = null

    private var layoutParams: WindowManager.LayoutParams? = null
    private var isOverlayAttached: Boolean = false
    private var pollingJob: Job? = null
    private var observerJob: Job? = null

    private var lastRenderKey: OverlayLayoutRenderKey? = null
    private var lastNotificationStatus: String? = null
    private var lastAutoSurfacedPromptKey: String? = null
    private var currentEvaluation: MindfulInterventionEvaluation? = null
    private var currentSessionStartMillis: Long = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                Intent.ACTION_SCREEN_OFF -> {
                    screenStateFlow.value = DeviceScreenState(
                        isInteractive = false,
                        isKeyguardLocked = true
                    )
                    isExpandedFlow.value = false
                    detachOverlayIfAttached()
                    serviceScope.launch(Dispatchers.IO) {
                        trackingEngine.onScreenLockStateChanged(isInteractive = false)
                    }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    val refreshed = readCurrentScreenState()
                    screenStateFlow.value = refreshed
                    if (!refreshed.isUnlockedAndInteractive) {
                        detachOverlayIfAttached()
                    }
                    serviceScope.launch(Dispatchers.IO) {
                        trackingEngine.onScreenLockStateChanged(
                            isInteractive = refreshed.isUnlockedAndInteractive
                        )
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        repository = ReelMeterRepository.getInstance(applicationContext)
        trackingEngine = ReelTrackingEngine.getInstance(applicationContext)
        screenStateFlow.value = readCurrentScreenState()

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(TrackingStatus.USAGE_BASED.label))

        if (!PermissionStatusHelper.hasOverlayPermission(this) ||
            !PermissionStatusHelper.hasUsageAccess(this)
        ) {
            stopSelf()
            return
        }

        registerScreenReceiver()
        buildOverlayHierarchy()
        observeTelemetry()
        startPeriodicTrackingSync()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            detachOverlayIfAttached()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        pollingJob?.cancel()
        observerJob?.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        detachOverlayIfAttached()
        rootContainer = null
        layoutParams = null
        serviceScope.cancel()
    }

    private fun readCurrentScreenState(): DeviceScreenState {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val interactive = powerManager?.isInteractive ?: true
        val locked = PermissionStatusHelper.isKeyguardLocked(this)
        return DeviceScreenState(isInteractive = interactive, isKeyguardLocked = locked)
    }

    private fun registerScreenReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun startPeriodicTrackingSync() {
        pollingJob?.cancel()
        pollingJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                // Suspend cleanly while screen is off or locked instead of draining battery
                screenStateFlow.first { it.isUnlockedAndInteractive }
                val prefs = repository.preferences.preferencesFlow.first()
                if (prefs.reelIslandEnabled && !prefs.trackingPaused) {
                    trackingEngine.syncUsageEvents()
                }
                val pollDelay = if (trackingEngine.state.value.isInstagramInForeground) {
                    FOREGROUND_SYNC_POLL_MS
                } else {
                    IDLE_SYNC_POLL_MS
                }
                delay(pollDelay)
            }
        }
    }

    private fun buildOverlayHierarchy() {
        val density = resources.displayMetrics.density
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        // Compact Floating Pill Row
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44, density)
            setPadding(dp(12, density), dp(5, density), dp(12, density), dp(5, density))
            elevation = 8f * density
            contentDescription = "Reel Island overlay pill. Tap to expand details or drag to reposition."
        }

        val emojiView = TextView(this).apply {
            text = "😊"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, dp(6, density), 0)
        }

        val countView = TextView(this).apply {
            text = "0"
            setTextColor(Color.parseColor("#E2E2E9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.MONOSPACE
        }

        val dotView = View(this).apply {
            val sizePx = dp(6, density)
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                marginStart = dp(6, density)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#F59E0B"))
            }
            visibility = View.GONE
        }

        pill.addView(emojiView)
        pill.addView(countView)
        pill.addView(dotView)
        root.addView(pill)

        // Expandable Obsidian Dark Telemetry & Mindful Intervention Card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14, density), dp(12, density), dp(14, density), dp(12, density))
            elevation = 10f * density
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                dp(276, density),
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8, density)
            }
        }

        // Card Header Row
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val statusTitle = TextView(this).apply {
            setTextColor(Color.parseColor("#E2E2E9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val accuracyBadge = TextView(this).apply {
            setTextColor(Color.parseColor("#C8BFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setPadding(dp(8, density), dp(3, density), dp(8, density), dp(3, density))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f * density
                setColor(Color.argb(45, 200, 191, 255))
            }
        }

        val collapseBtn = TextView(this).apply {
            text = "✕"
            gravity = Gravity.CENTER
            minWidth = dp(48, density)
            minHeight = dp(48, density)
            contentDescription = "Collapse Reel Island card"
            setTextColor(Color.parseColor("#9CA3AF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(8, density), dp(8, density), dp(8, density), dp(8, density))
            setOnClickListener {
                isExpandedFlow.value = false
            }
        }

        headerRow.addView(statusTitle)
        headerRow.addView(accuracyBadge)
        headerRow.addView(collapseBtn)
        card.addView(headerRow)

        // Separated Telemetry Row: IG Foreground vs Estimated Reel Time
        val metricsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10, density)
            }
        }

        val fgColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fgLabel = TextView(this).apply {
            text = "IG FOREGROUND"
            setTextColor(Color.parseColor("#9CA3AF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
        }
        val fgValue = TextView(this).apply {
            text = "0m"
            setTextColor(Color.parseColor("#E2E2E9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
        }
        fgColumn.addView(fgLabel)
        fgColumn.addView(fgValue)

        val reelColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val reelLabel = TextView(this).apply {
            text = "EST. REEL TIME"
            setTextColor(Color.parseColor("#9CA3AF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
        }
        val reelValue = TextView(this).apply {
            text = "0m"
            setTextColor(Color.parseColor("#C8BFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
        }
        reelColumn.addView(reelLabel)
        reelColumn.addView(reelValue)

        metricsRow.addView(fgColumn)
        metricsRow.addView(reelColumn)
        card.addView(metricsRow)

        val countsLine = TextView(this).apply {
            setTextColor(Color.parseColor("#A7B0C0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6, density)
            }
        }
        card.addView(countsLine)

        // Mindful Intervention Box (shown when MindfulInterventionEngine triggers)
        val promptBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10, density), dp(10, density), dp(10, density), dp(10, density))
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(Color.parseColor("#181C26"))
                setStroke(dp(1, density), Color.argb(90, 245, 158, 11))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10, density)
            }
        }

        val promptHeadline = TextView(this).apply {
            setTextColor(Color.parseColor("#F59E0B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setTypeface(typeface, Typeface.BOLD)
        }
        val promptBody = TextView(this).apply {
            setTextColor(Color.parseColor("#D1D5DB"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4, density)
            }
        }
        promptBox.addView(promptHeadline)
        promptBox.addView(promptBody)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10, density)
            }
        }

        val takeBreakBtn = buildPillActionButton(
            label = "Take Break",
            bgColor = Color.argb(46, 124, 232, 180),
            textColor = Color.parseColor("#7CE8B4"),
            density = density
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6, density)
            }
            setOnClickListener { onTakeBreakClicked() }
        }

        val continueBtn = buildPillActionButton(
            label = "Continue",
            bgColor = Color.argb(40, 200, 191, 255),
            textColor = Color.parseColor("#C8BFFF"),
            density = density
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6, density)
            }
            setOnClickListener { onContinueIntentionallyClicked() }
        }

        val dismissBtn = buildPillActionButton(
            label = "Dismiss",
            bgColor = Color.argb(35, 156, 163, 175),
            textColor = Color.parseColor("#D1D5DB"),
            density = density
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { onDismissPromptClicked() }
        }

        actionRow.addView(takeBreakBtn)
        actionRow.addView(continueBtn)
        actionRow.addView(dismissBtn)
        promptBox.addView(actionRow)
        card.addView(promptBox)

        // Footer quick link to open ReelMeter Dashboard
        val openAppBtn = TextView(this).apply {
            text = "Open ReelMeter Details →"
            contentDescription = "Open ReelMeter dashboard details"
            gravity = Gravity.CENTER
            minHeight = dp(48, density)
            setTextColor(Color.parseColor("#C8BFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(8, density), dp(10, density), dp(8, density), dp(8, density))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8, density)
            }
            setOnClickListener {
                isExpandedFlow.value = false
                openReelMeterRoute(MainActivity.ROUTE_EXTRA_HOME)
            }
        }
        card.addView(openAppBtn)

        root.addView(card)

        val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(36, density)
        }

        // Distinguish tap (expand/collapse) vs drag cleanly
        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        var hasDragged = false

        pill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    hasDragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchStartX
                    val dy = event.rawY - touchStartY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        hasDragged = true
                        params.x = initialX + dx.toInt()
                        params.y = initialY + dy.toInt()
                        if (isOverlayAttached) {
                            runCatching { windowManager.updateViewLayout(root, params) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!hasDragged) {
                        isExpandedFlow.value = !isExpandedFlow.value
                    }
                    true
                }
                else -> false
            }
        }

        rootContainer = root
        pillRow = pill
        emojiTextView = emojiView
        countTextView = countView
        alertDotView = dotView
        expandedCard = card
        cardStatusTitleView = statusTitle
        cardAccuracyBadgeView = accuracyBadge
        cardFgTimeValueView = fgValue
        cardReelTimeValueView = reelValue
        cardCountsLineView = countsLine
        interventionBox = promptBox
        interventionHeadlineView = promptHeadline
        interventionBodyView = promptBody
        btnTakeBreak = takeBreakBtn
        btnContinue = continueBtn
        btnDismiss = dismissBtn
        layoutParams = params
    }

    private fun buildPillActionButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        density: Float
    ): TextView {
        return TextView(this).apply {
            text = label
            contentDescription = label
            gravity = Gravity.CENTER
            minHeight = dp(48, density)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10, density), dp(10, density), dp(10, density), dp(10, density))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10f * density
                setColor(bgColor)
            }
        }
    }

    private fun observeTelemetry() {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            val baseFlow = combine(
                repository.observeTodayTelemetry(),
                repository.preferences.preferencesFlow,
                trackingEngine.state,
                repository.preferences.interventionStateFlow
            ) { today, prefs, engineState, persistence ->
                Quad(today, prefs, engineState, persistence)
            }

            combine(
                baseFlow,
                screenStateFlow,
                isExpandedFlow
            ) { quad, screenState, isExpanded ->
                OverlayRenderBundle(
                    today = quad.today,
                    prefs = quad.prefs,
                    engineState = quad.engineState,
                    persistence = quad.persistence,
                    screenState = screenState,
                    isExpanded = isExpanded
                )
            }.collect { bundle ->
                applyRenderBundle(bundle)
            }
        }
    }

    private data class Quad(
        val today: DailyTelemetryEntity?,
        val prefs: UserPreferences,
        val engineState: TrackingEngineState,
        val persistence: InterventionPersistenceState
    )

    private fun applyRenderBundle(bundle: OverlayRenderBundle) {
        val prefs = bundle.prefs
        val engineState = bundle.engineState
        val overlayGranted = PermissionStatusHelper.hasOverlayPermission(this)
        val usageGranted = PermissionStatusHelper.hasUsageAccess(this)
        val liveScreen = readCurrentScreenState()

        val decision: OverlayVisibilityDecision = ReelIslandVisibilityPolicy.evaluate(
            OverlayVisibilityInput(
                reelIslandEnabled = prefs.reelIslandEnabled,
                overlayPermissionGranted = overlayGranted,
                usageAccessGranted = usageGranted,
                isInstagramInstalled = engineState.isInstagramInstalled,
                isTrackingPaused = prefs.trackingPaused || engineState.isTrackingPaused,
                isInstagramInForeground = engineState.isInstagramInForeground,
                isScreenInteractive = liveScreen.isInteractive && bundle.screenState.isInteractive,
                isKeyguardLocked = liveScreen.isKeyguardLocked || bundle.screenState.isKeyguardLocked
            )
        )

        if (!decision.shouldKeepServiceRunning) {
            detachOverlayIfAttached()
            stopSelf()
            return
        }

        val statusLabel = engineState.trackingStatus.label
        if (lastNotificationStatus != statusLabel) {
            lastNotificationStatus = statusLabel
            val notifManager = getSystemService(NotificationManager::class.java)
            notifManager?.notify(NOTIFICATION_ID, buildNotification(statusLabel))
        }

        if (!decision.shouldShowOverlay) {
            if (bundle.isExpanded) {
                isExpandedFlow.value = false
            }
            detachOverlayIfAttached()
            return
        }

        attachOverlayIfNeeded()

        val display = ReelIslandDisplaySnapshot.from(
            today = bundle.today,
            prefs = prefs,
            engineState = engineState
        )

        val now = System.currentTimeMillis()
        val evaluation = MindfulInterventionEngine.evaluate(
            today = bundle.today,
            prefs = prefs,
            engineState = engineState,
            persistence = bundle.persistence,
            nowMillis = now
        )
        currentEvaluation = evaluation
        currentSessionStartMillis = engineState.activeSessionStartMillis

        // Auto-expand once per new qualifying prompt so user notices gentle reflection cleanly
        if (evaluation.shouldShowPrompt) {
            val promptKey = "${engineState.activeSessionStartMillis}:${evaluation.tierIndex}:${evaluation.triggerReason.name}"
            val shouldAutoExpand = evaluation.tierIndex >= 2 || prefs.softFrictionEnabled
            if (shouldAutoExpand && lastAutoSurfacedPromptKey != promptKey) {
                lastAutoSurfacedPromptKey = promptKey
                if (!bundle.isExpanded) {
                    isExpandedFlow.value = true
                }
            }
        }

        // Update compact pill & card text (cheap text updates)
        emojiTextView?.text = display.statusEmoji
        countTextView?.text = display.compactPillText
        pillRow?.contentDescription = "Reel Island overlay: ${display.compactPillText}, ${display.statusLabel}. Tap to expand or collapse."
        alertDotView?.visibility = if (evaluation.shouldShowPrompt) View.VISIBLE else View.GONE

        cardStatusTitleView?.text = "${display.statusEmoji} ${display.statusLabel}"
        cardAccuracyBadgeView?.text = if (display.isEstimated && display.detectionConfidencePercent > 0) {
            "${display.accuracyLabel} • ~${display.detectionConfidencePercent}%"
        } else {
            display.accuracyLabel
        }
        cardFgTimeValueView?.text = display.foregroundTimeLabel
        cardReelTimeValueView?.text = display.estimatedReelTimeLabel
        cardCountsLineView?.text = display.countBreakdownLabel

        if (evaluation.shouldShowPrompt) {
            interventionBox?.visibility = View.VISIBLE
            interventionHeadlineView?.text = evaluation.headline
            interventionBodyView?.text = evaluation.message
        } else {
            interventionBox?.visibility = View.GONE
        }

        expandedCard?.visibility = if (isExpandedFlow.value) View.VISIBLE else View.GONE

        // Update expensive WindowManager layout & drawables ONLY when visual config changes
        val renderKey = OverlayLayoutRenderKey(
            alignment = prefs.islandAlignment,
            opacity = prefs.islandOpacity,
            scale = prefs.islandScale,
            tierIndex = display.tierIndex,
            isExpanded = isExpandedFlow.value,
            showInterventionCard = evaluation.shouldShowPrompt
        )

        if (renderKey != lastRenderKey) {
            lastRenderKey = renderKey
            applyStyledLayout(renderKey, evaluation.severity)
        }
    }

    private fun applyStyledLayout(
        key: OverlayLayoutRenderKey,
        severity: InterventionSeverity
    ) {
        val density = resources.displayMetrics.density
        val (hPad, vPad, textSp) = when (key.scale) {
            IslandScale.COMPACT -> Triple(12, 4, 13f)
            IslandScale.STANDARD -> Triple(16, 6, 15f)
            IslandScale.LARGE -> Triple(20, 8, 17f)
        }
        pillRow?.setPadding(
            dp(hPad, density),
            dp(vPad, density),
            dp(hPad, density),
            dp(vPad, density)
        )
        countTextView?.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)

        val alphaInt = (key.opacity.coerceIn(0.4f, 1.0f) * 255).toInt()
        val bgColor = Color.argb(alphaInt, 12, 14, 19)
        val strokeColor = when (key.tierIndex) {
            3 -> Color.argb(145, 248, 113, 113)
            2 -> Color.argb(135, 245, 158, 11)
            1 -> Color.argb(115, 200, 191, 255)
            else -> Color.argb(90, 200, 191, 255)
        }

        pillRow?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * density
            setColor(bgColor)
            setStroke(dp(1, density), strokeColor)
        }

        expandedCard?.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f * density
            setColor(Color.argb(242, 15, 18, 25))
            setStroke(dp(1, density), strokeColor)
        }

        if (key.showInterventionCard) {
            val promptAccent = when (severity) {
                InterventionSeverity.MINDFUL_CHECK_IN -> Color.parseColor("#F87171")
                InterventionSeverity.PAUSE_AND_REFLECT -> Color.parseColor("#F59E0B")
                InterventionSeverity.GENTLE_AWARENESS -> Color.parseColor("#C8BFFF")
                InterventionSeverity.NONE -> Color.parseColor("#C8BFFF")
            }
            interventionHeadlineView?.setTextColor(promptAccent)
            interventionBox?.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(Color.parseColor("#181C26"))
                setStroke(dp(1, density), Color.argb(105, Color.red(promptAccent), Color.green(promptAccent), Color.blue(promptAccent)))
            }
        }

        layoutParams?.let { params ->
            if (key.alignment != IslandAlignment.FREE) {
                params.gravity = when (key.alignment) {
                    IslandAlignment.LEFT -> Gravity.TOP or Gravity.START
                    IslandAlignment.CENTER -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                    IslandAlignment.RIGHT -> Gravity.TOP or Gravity.END
                    IslandAlignment.FREE -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
                }
                params.x = if (key.alignment == IslandAlignment.CENTER) 0 else dp(16, density)
            }
            val view = rootContainer
            if (isOverlayAttached && view != null) {
                runCatching { windowManager.updateViewLayout(view, params) }
            }
        }
    }

    private fun onDismissPromptClicked() {
        val eval = currentEvaluation ?: return
        val sessionStart = currentSessionStartMillis
        isExpandedFlow.value = false
        serviceScope.launch {
            repository.preferences.recordInterventionDismissed(
                tierIndex = eval.tierIndex,
                sessionStartMillis = sessionStart,
                nowMillis = System.currentTimeMillis()
            )
        }
    }

    private fun onContinueIntentionallyClicked() {
        val eval = currentEvaluation ?: return
        val sessionStart = currentSessionStartMillis
        val now = System.currentTimeMillis()
        isExpandedFlow.value = false
        serviceScope.launch {
            repository.preferences.recordIntentionalContinue(
                tierIndex = eval.tierIndex,
                sessionStartMillis = sessionStart,
                cooldownUntilMillis = now + MindfulInterventionEngine.DEFAULT_COOLDOWN_MS
            )
        }
    }

    private fun onTakeBreakClicked() {
        val eval = currentEvaluation
        val sessionStart = currentSessionStartMillis
        isExpandedFlow.value = false
        serviceScope.launch {
            if (eval != null && eval.tierIndex > 0) {
                repository.preferences.recordInterventionDismissed(
                    tierIndex = eval.tierIndex,
                    sessionStartMillis = sessionStart,
                    nowMillis = System.currentTimeMillis()
                )
            }
            openReelMeterRoute(MainActivity.ROUTE_EXTRA_OPPORTUNITY)
        }
    }

    private fun openReelMeterRoute(routeExtra: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(MainActivity.EXTRA_TARGET_ROUTE, routeExtra)
        }
        runCatching { startActivity(intent) }
    }

    private fun attachOverlayIfNeeded() {
        val view = rootContainer ?: return
        val params = layoutParams ?: return
        if (isOverlayAttached || view.isAttachedToWindow) {
            isOverlayAttached = true
            return
        }
        runCatching {
            windowManager.addView(view, params)
            isOverlayAttached = true
        }.onFailure {
            isOverlayAttached = false
        }
    }

    private fun detachOverlayIfAttached() {
        val view = rootContainer
        if (view != null && (isOverlayAttached || view.isAttachedToWindow)) {
            runCatching {
                windowManager.removeViewImmediate(view)
            }.onFailure {
                runCatching { windowManager.removeView(view) }
            }
        }
        isOverlayAttached = false
        lastRenderKey = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusLabel: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText("$statusLabel • ${getString(R.string.overlay_notification_text)}")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun dp(value: Int, density: Float): Int = (value * density).toInt()

    companion object {
        private const val CHANNEL_ID = "reel_island_overlay"
        private const val NOTIFICATION_ID = 4102
        private const val FOREGROUND_SYNC_POLL_MS = 5_000L
        private const val IDLE_SYNC_POLL_MS = 12_000L
        const val ACTION_STOP = "com.example.action.STOP_REEL_ISLAND"

        fun start(context: Context) {
            if (!PermissionStatusHelper.hasOverlayPermission(context) ||
                !PermissionStatusHelper.hasUsageAccess(context)
            ) {
                return
            }
            val intent = Intent(context, ReelIslandOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ReelIslandOverlayService::class.java))
        }

        fun syncServiceState(
            context: Context,
            reelIslandEnabled: Boolean,
            overlayGranted: Boolean,
            usageAccessGranted: Boolean,
            isInstagramInstalled: Boolean,
            isTrackingPaused: Boolean
        ) {
            val decision = ReelIslandVisibilityPolicy.evaluate(
                OverlayVisibilityInput(
                    reelIslandEnabled = reelIslandEnabled,
                    overlayPermissionGranted = overlayGranted,
                    usageAccessGranted = usageAccessGranted,
                    isInstagramInstalled = isInstagramInstalled,
                    isTrackingPaused = isTrackingPaused,
                    isInstagramInForeground = false,
                    isScreenInteractive = true,
                    isKeyguardLocked = false
                )
            )
            if (decision.shouldKeepServiceRunning) {
                start(context)
            } else {
                stop(context)
            }
        }
    }
}
