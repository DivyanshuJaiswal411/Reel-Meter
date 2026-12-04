package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StackedBarChart
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.components.QuotaRingGauge
import com.example.ui.components.ReelMeterMediaUrls
import com.example.ui.components.WeeklyPulseHistogram
import com.example.ui.theme.OnPrimary
import com.example.ui.theme.OnSecondary
import com.example.ui.theme.OnSecondaryContainer
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.SecondaryContainer
import com.example.ui.theme.SecondaryFixed
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.Tertiary
import com.example.ui.theme.TertiaryContainer
import com.example.data.local.TelemetryDateUtils
import com.example.data.local.effectiveInstagramMinutes
import com.example.data.telemetry.TrackingStatus
import com.example.ui.theme.Error
import com.example.ui.viewmodel.DashboardOperationalState
import com.example.ui.viewmodel.DashboardUiState
import com.example.ui.viewmodel.formatMinutesToHoursMins
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

@Composable
fun HomeDashboardScreen(
    uiState: DashboardUiState,
    onOpenReelIslandConfig: () -> Unit,
    onOpenOpportunityCost: () -> Unit,
    onOpenInsights: () -> Unit,
    onOpenProfile: () -> Unit,
    onSyncTelemetry: () -> Unit,
    onToggleSoftFriction: () -> Unit,
    onLogQuickSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedPulseIndex by remember(uiState.weeklyPulse.size) {
        mutableIntStateOf((uiState.weeklyPulse.lastIndex).coerceAtLeast(0))
    }
    val scrollState = rememberScrollState()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Dynamic Island Persistent Pill Floating Tray
            Surface(
                shape = CircleShape,
                color = SurfaceContainerHigh.copy(alpha = 0.92f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenReelIslandConfig)
                    .testTag("home_reel_island_pill")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(SecondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SmartDisplay,
                                contentDescription = null,
                                tint = OnSecondaryContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = "REEL ISLAND",
                            style = ReelMeterTextStyles.LabelCaps,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val pillStatusText = when {
                            uiState.trackingStatus == TrackingStatus.INSTAGRAM_NOT_INSTALLED -> "Instagram not found"
                            uiState.trackingStatus == TrackingStatus.TRACKING_PAUSED -> "Tracking paused"
                            uiState.trackingStatus == TrackingStatus.PERMISSION_UNAVAILABLE -> "Usage access needed"
                            uiState.preferences.reelIslandEnabled -> "Tracking live"
                            else -> "Overlay paused"
                        }
                        val pillActive = uiState.preferences.reelIslandEnabled &&
                            (uiState.trackingStatus == TrackingStatus.USAGE_BASED ||
                                uiState.trackingStatus == TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE ||
                                uiState.trackingStatus == TrackingStatus.ESTIMATED)
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (pillActive) Secondary else Outline)
                        )
                        Text(
                            text = pillStatusText,
                            style = ReelMeterTextStyles.LabelMono,
                            color = if (pillActive) Secondary else Outline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(SurfaceContainerHighest)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${uiState.todayReels} cnt",
                                style = ReelMeterTextStyles.LabelMono,
                                color = Primary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .minimumInteractiveComponentSize()
                                .clip(CircleShape)
                                .background(SurfaceContainerHighest)
                                .clickable(onClick = onOpenReelIslandConfig)
                                .testTag("home_island_tune_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = "Configure Reel Island",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Greeting Header Section
            val greetingPrefix = remember {
                when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
                    in 5..11 -> "Good morning"
                    in 12..16 -> "Good afternoon"
                    else -> "Good evening"
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$greetingPrefix, ${uiState.preferences.userName}.",
                        style = ReelMeterTextStyles.HeadlineMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        val statusDotColor = when (uiState.trackingStatus) {
                            TrackingStatus.USAGE_BASED,
                            TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE -> Secondary
                            TrackingStatus.ESTIMATED,
                            TrackingStatus.TRACKING_PAUSED -> Tertiary
                            TrackingStatus.PERMISSION_UNAVAILABLE,
                            TrackingStatus.INSTAGRAM_NOT_INSTALLED -> Outline
                        }
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusDotColor)
                        )
                        Text(
                            text = "${TelemetryDateUtils.formatFullDateSubtitle(uiState.todayDateKey)} • ${uiState.trackingStatus.label}",
                            style = ReelMeterTextStyles.LabelMono,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(SurfaceContainerHigh)
                            .clickable(onClick = onLogQuickSession)
                            .testTag("home_notifications_log_btn"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Notifications,
                            contentDescription = "Log check-in session",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 10.dp, end = 10.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Tertiary)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(SurfaceContainerHighest)
                            .clickable(onClick = onOpenProfile)
                            .padding(2.dp)
                    ) {
                        AsyncImage(
                            model = ReelMeterMediaUrls.AVATAR_HEADER,
                            contentDescription = uiState.preferences.userName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                        )
                    }
                }
            }

            // Operational State Banner
            if (uiState.operationalState == DashboardOperationalState.LOADING) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().testTag("home_loading_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Primary)
                        Text(
                            text = "Loading local telemetry...",
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (uiState.operationalState != DashboardOperationalState.READY) {
                val (bannerTitle, bannerBody, bannerColor) = when (uiState.operationalState) {
                    DashboardOperationalState.PERMISSION_REQUIRED -> Triple(
                        "Usage Access Needed",
                        "Grant Usage Access in Profile -> Permissions to track Instagram foreground sessions.",
                        Tertiary
                    )
                    DashboardOperationalState.TRACKING_PAUSED -> Triple(
                        "Tracking Paused",
                        "Telemetry collection is paused. Stored records remain visible.",
                        Tertiary
                    )
                    DashboardOperationalState.INSTAGRAM_NOT_INSTALLED -> Triple(
                        "Instagram Not Detected",
                        "com.instagram.android is not installed on this device.",
                        Outline
                    )
                    DashboardOperationalState.EMPTY -> Triple(
                        "No Telemetry Recorded Yet",
                        "Use Instagram normally or tap Live Sync after a session to populate metrics.",
                        Primary
                    )
                    DashboardOperationalState.ERROR -> Triple(
                        "Telemetry Read Error",
                        uiState.errorMessage ?: "Unable to read local telemetry.",
                        Error
                    )
                    else -> Triple("", "", Outline)
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (uiState.operationalState == DashboardOperationalState.PERMISSION_REQUIRED ||
                                uiState.operationalState == DashboardOperationalState.TRACKING_PAUSED
                            ) {
                                onOpenProfile()
                            } else {
                                onSyncTelemetry()
                            }
                        }
                        .testTag("home_operational_state_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(bannerTitle, style = ReelMeterTextStyles.LabelCaps, color = bannerColor)
                        Text(bannerBody, style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Main Hero Card: Today's Reel Consumption
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = SurfaceContainerLow,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // Ambient Glow Corners
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(160.dp)
                            .background(
                                Brush.radialGradient(
                                    listOf(Primary.copy(alpha = 0.14f), Color.Transparent)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .size(140.dp)
                            .background(
                                Brush.radialGradient(
                                    listOf(Secondary.copy(alpha = 0.12f), Color.Transparent)
                                )
                            )
                    )

                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "TODAY'S REEL CONSUMPTION",
                                    style = ReelMeterTextStyles.LabelCaps,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Tertiary))
                            }

                            Surface(
                                shape = CircleShape,
                                color = SurfaceContainerHigh,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable(onClick = onSyncTelemetry)
                                    .testTag("home_live_sync_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Sync,
                                        contentDescription = "Refresh telemetry",
                                        tint = if (uiState.isSyncing) Secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (uiState.isSyncing) "SYNCING..." else "LIVE SYNC",
                                        style = ReelMeterTextStyles.LabelCaps,
                                        color = if (uiState.isSyncing) Secondary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.Bottom,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = uiState.todayReels.toString(),
                                        style = ReelMeterTextStyles.HeroCounter,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "/ ${uiState.preferences.dailyReelQuota} max",
                                        style = ReelMeterTextStyles.LabelMono,
                                        color = Outline,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(bottom = 10.dp)
                                    )
                                }
                                val breakdownText = when {
                                    uiState.operationalState == DashboardOperationalState.PERMISSION_REQUIRED && uiState.today == null ->
                                        "Usage Access required to estimate Reels today"
                                    uiState.operationalState == DashboardOperationalState.INSTAGRAM_NOT_INSTALLED && uiState.today == null ->
                                        "Instagram unavailable on this device"
                                    uiState.todayConfidencePercent > 0 && uiState.todayReelsDetected > 0 ->
                                        "Manual/Det: ${uiState.todayReelsDetected} • Est: ~${uiState.todayReelsEstimated} (${uiState.todayConfidencePercent}% conf.)"
                                    uiState.todayConfidencePercent > 0 ->
                                        "Estimated: ~${uiState.todayReelsEstimated} today (${uiState.todayConfidencePercent}% conf.)"
                                    else ->
                                        "Manual/Det: ${uiState.todayReelsDetected} • Est: ~${uiState.todayReelsEstimated} today"
                                }
                                Text(
                                    text = breakdownText,
                                    style = ReelMeterTextStyles.BodyMd,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(TertiaryContainer.copy(alpha = 0.28f))
                                        .padding(horizontal = 12.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "${uiState.currentStatusEmoji}  ${uiState.currentStatusLabel}",
                                        style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 11.sp),
                                        color = Tertiary
                                    )
                                }
                            }

                            QuotaRingGauge(
                                progress = uiState.quotaProgress,
                                percentInt = uiState.quotaPercentInt
                            )
                        }

                        // Linear Progress & Trend
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceContainerHighest)
                            ) {
                                if (uiState.quotaProgress > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(uiState.quotaProgress.coerceIn(0.04f, 1f))
                                            .height(6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                Brush.horizontalGradient(
                                                    listOf(Secondary, Primary, Tertiary)
                                                )
                                            )
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.NorthEast,
                                        contentDescription = null,
                                        tint = Tertiary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    val vsYesterdayText = when (val pct = uiState.todayVsYesterdayForegroundPercent) {
                                        null -> "Baseline day • no prior data"
                                        0 -> "Same Instagram pace as yesterday"
                                        in 1..Int.MAX_VALUE -> "$pct% more Instagram time than yesterday"
                                        else -> "${abs(pct)}% less Instagram time than yesterday"
                                    }
                                    Text(
                                        text = vsYesterdayText,
                                        style = ReelMeterTextStyles.LabelMono,
                                        color = Tertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "SYNC: ${uiState.lastSyncLabel.uppercase()}",
                                    style = ReelMeterTextStyles.LabelCaps,
                                    color = Outline,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Secondary Statistics Grid (2x2)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatGridTile(
                        label = "INSTAGRAM TIME",
                        icon = Icons.Filled.HourglassBottom,
                        iconTint = Tertiary,
                        value = formatMinutesToHoursMins(uiState.todayForegroundMinutes),
                        footnote = "Est. Reels: ${formatMinutesToHoursMins(uiState.todayEstimatedReelMinutes)} • Goal < ${formatMinutesToHoursMins(uiState.preferences.dailyMinuteQuota)}",
                        modifier = Modifier.weight(1f)
                    )
                    StatGridTile(
                        label = "DAILY AVERAGE",
                        icon = Icons.Filled.StackedBarChart,
                        iconTint = Secondary,
                        value = formatMinutesToHoursMins(uiState.weeklyDailyAvgForegroundMinutes),
                        footnote = "Past 7 days (active)",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatGridTile(
                        label = "LONGEST SESSION",
                        icon = Icons.Filled.Timelapse,
                        iconTint = Primary,
                        value = "${uiState.todayLongestSessionMin}m",
                        footnote = "Peak: ${uiState.todayPeakTime}",
                        modifier = Modifier.weight(1f)
                    )
                    StatGridTile(
                        label = "SCROLL SESSIONS",
                        icon = Icons.Filled.TouchApp,
                        iconTint = SecondaryFixed,
                        value = uiState.todaySessions.toString(),
                        footnote = if (uiState.todaySessions > 0) {
                            "~${(uiState.todayReels / uiState.todaySessions)} reels/session"
                        } else {
                            "No sessions today"
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Weekly Usage Pulse Histogram
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Equalizer, contentDescription = null, tint = Primary, modifier = Modifier.size(18.dp))
                            Text("Weekly Usage Pulse", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                        }
                        val windowLabel = if (uiState.weeklyPulse.size >= 2) {
                            "${uiState.weeklyPulse.first().dateLabel.uppercase()} - ${uiState.weeklyPulse.last().dateLabel.uppercase()}"
                        } else {
                            "LAST 7 DAYS"
                        }
                        Text(windowLabel, style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val peakDay = uiState.weeklyPeakDay
                    Text(
                        text = if (peakDay != null) {
                            "${peakDay.fullDayName} was your highest Instagram activity day (${formatMinutesToHoursMins(peakDay.effectiveInstagramMinutes())})."
                        } else {
                            "No Instagram telemetry recorded in the past 7 days yet."
                        },
                        style = ReelMeterTextStyles.BodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (uiState.weeklyPulse.isNotEmpty()) {
                        WeeklyPulseHistogram(
                            weekly = uiState.weeklyPulse,
                            todayDateKey = uiState.todayDateKey,
                            selectedIndex = selectedPulseIndex,
                            onSelectIndex = { selectedPulseIndex = it }
                        )
                    }
                }
            }

            // Opportunity Cost Section: "Where did your time go?" (strictly based on estimatedReelSeconds)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenOpportunityCost)
                    .testTag("home_opportunity_cost_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.SwapHoriz, contentDescription = null, tint = Secondary, modifier = Modifier.size(18.dp))
                            Text("Where did your time go?", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Icon(Icons.Filled.NorthEast, contentDescription = "Open full analysis", tint = Primary, modifier = Modifier.size(18.dp))
                    }
                    val opp = uiState.todayOpportunityCost
                    val estReelMins = uiState.todayEstimatedReelMinutes
                    Text(
                        text = when {
                            !uiState.permissions.usageAccessGranted && estReelMins <= 0 ->
                                "Usage Access is required to estimate today's Reel time equivalents."
                            estReelMins > 0 ->
                                "${formatMinutesToHoursMins(estReelMins)} of estimated Reel time today is hypothetically equivalent to:"
                            else ->
                                "No estimated Reel time logged yet today."
                        },
                        style = ReelMeterTextStyles.BodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val deepWorkItem = opp?.equivalents?.getOrNull(0)
                    val readingItem = opp?.equivalents?.getOrNull(1)
                    OpportunityRowItem(
                        icon = Icons.Filled.Psychology,
                        iconTint = Secondary,
                        iconBg = SecondaryContainer.copy(alpha = 0.25f),
                        title = deepWorkItem?.title ?: "0 45-min deep work blocks (est.)",
                        subtitle = deepWorkItem?.description ?: "Hypothetical estimate based on estimated Reel time"
                    )
                    OpportunityRowItem(
                        icon = Icons.AutoMirrored.Filled.MenuBook,
                        iconTint = Primary,
                        iconBg = PrimaryContainer.copy(alpha = 0.2f),
                        title = readingItem?.title ?: "0 pages (est.)",
                        subtitle = readingItem?.description ?: "Tap to inspect assumptions and hypothetical time equivalents"
                    )

                    Text(
                        text = "HYPOTHETICAL ESTIMATES (EST. REEL TIME) • TAP TO CONFIGURE",
                        style = ReelMeterTextStyles.LabelCaps,
                        color = Outline
                    )
                }
            }

            // Your Scrolling Patterns Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenInsights)
                    .testTag("home_patterns_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Insights, contentDescription = null, tint = Primary, modifier = Modifier.size(18.dp))
                            Text("Your scrolling patterns", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Icon(Icons.Filled.NorthEast, contentDescription = "View insights", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }

                    val peakDayLabel = uiState.weeklyPeakDay?.let {
                        "${it.fullDayName} (${formatMinutesToHoursMins(it.effectiveInstagramMinutes())})"
                    } ?: "--"
                    val avgSessLabel = if (uiState.avgSessionMinutes > 0f) {
                        String.format(Locale.US, "%.1f minutes", uiState.avgSessionMinutes)
                    } else {
                        "--"
                    }
                    PatternRow(Icons.Filled.DarkMode, "Most active time", uiState.weeklyPeakWindowLabel, MaterialTheme.colorScheme.onSurface)
                    PatternRow(Icons.Filled.CalendarToday, "Peak day", peakDayLabel, Tertiary)
                    PatternRow(Icons.Filled.Speed, "Average session", avgSessLabel, Secondary)
                }
            }

            // Ambient Action Card: Engage Soft Friction
            val frictionActive = uiState.preferences.softFrictionEnabled
            val btnContainer by animateColorAsState(
                if (frictionActive) Secondary else Primary,
                label = "friction_bg"
            )
            val btnTextColor by animateColorAsState(
                if (frictionActive) OnSecondary else OnPrimary,
                label = "friction_fg"
            )

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Shield, contentDescription = null, tint = Primary, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text("Engage Soft Friction", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                text = "Adds a ${uiState.preferences.breathingDelaySeconds.toInt()}s mindful pause before Reels open",
                                style = ReelMeterTextStyles.BodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Button(
                        onClick = onToggleSoftFriction,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = btnContainer,
                            contentColor = btnTextColor
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("home_toggle_friction_btn")
                    ) {
                        Text(
                            text = if (frictionActive) "ACTIVE" else "ENABLE",
                            style = ReelMeterTextStyles.LabelMono.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatGridTile(
    label: String,
    icon: ImageVector,
    iconTint: Color,
    value: String,
    footnote: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceContainerLow,
        modifier = modifier.heightIn(min = 114.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = ReelMeterTextStyles.LabelCaps,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            Text(
                text = value,
                style = ReelMeterTextStyles.HeadlineMd.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = footnote,
                style = ReelMeterTextStyles.BodySm,
                color = Outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OpportunityRowItem(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SurfaceContainerHigh.copy(alpha = 0.65f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(title, style = ReelMeterTextStyles.HeadlineSm.copy(fontSize = 15.sp), color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
private fun PatternRow(
    icon: ImageVector,
    label: String,
    value: String,
    valueColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = Outline, modifier = Modifier.size(18.dp))
            Text(label, style = ReelMeterTextStyles.BodyMd, color = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            text = value,
            style = ReelMeterTextStyles.LabelMono.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor
        )
    }
}
