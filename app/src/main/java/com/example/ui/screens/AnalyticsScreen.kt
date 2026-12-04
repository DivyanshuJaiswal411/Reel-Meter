package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.HourlyUsageEntity
import com.example.data.local.effectiveInstagramMinutes
import com.example.data.local.effectiveReelCount
import com.example.data.local.estimatedReelMinutes
import com.example.data.telemetry.TrackingStatus
import com.example.domain.analytics.AnalyticsCalculator
import com.example.domain.analytics.TelemetryCoverageStatus
import com.example.ui.components.SessionDistributionDonut
import com.example.ui.components.VolumeVsDurationChart
import com.example.ui.theme.Error
import com.example.ui.theme.OnTertiary
import com.example.ui.theme.OnTertiaryContainer
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.PrimaryFixed
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.SurfaceContainer
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.SurfaceContainerLowest
import com.example.ui.theme.Tertiary
import com.example.ui.theme.TertiaryContainer
import com.example.ui.viewmodel.AnalyticsOperationalState
import com.example.ui.viewmodel.AnalyticsRange
import com.example.ui.viewmodel.AnalyticsUiState
import com.example.ui.viewmodel.formatMinutesToHoursMins
import java.util.Locale
import kotlin.math.abs

@Composable
fun AnalyticsScreen(
    uiState: AnalyticsUiState,
    onSelectRange: (AnalyticsRange) -> Unit,
    onSelectChartDay: (Int) -> Unit,
    onSyncTelemetry: () -> Unit,
    onOpenOpportunityCost: () -> Unit,
    onLimitBedtime: () -> Unit,
    modifier: Modifier = Modifier
) {
    val range = uiState.selectedRange
    val summary = uiState.summary
    val wow = uiState.weekComparison

    val sessionDist = summary?.sessionDistribution
    val quickCount = sessionDist?.quickCount ?: 0
    val mediumCount = sessionDist?.mediumCount ?: 0
    val deepCount = sessionDist?.deepCount ?: 0
    val quickPct = sessionDist?.quickPercent ?: 0
    val mediumPct = sessionDist?.mediumPercent ?: 0
    val deepPct = sessionDist?.deepPercent ?: 0

    val selectedDay = uiState.selectedDay

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Dynamic Telemetry Active Capsule
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val capsuleColor = when (uiState.trackingStatus) {
                    TrackingStatus.USAGE_BASED,
                    TrackingStatus.ACCESSIBILITY_ASSISTED_ESTIMATE -> Secondary
                    TrackingStatus.ESTIMATED,
                    TrackingStatus.TRACKING_PAUSED -> Tertiary
                    TrackingStatus.PERMISSION_UNAVAILABLE,
                    TrackingStatus.INSTAGRAM_NOT_INSTALLED -> Outline
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(capsuleColor))
                    Text(
                        text = uiState.trackingStatus.label.uppercase(),
                        style = ReelMeterTextStyles.LabelCaps,
                        color = capsuleColor
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = SurfaceContainerHigh,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onSyncTelemetry)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = "Refresh telemetry", tint = Primary, modifier = Modifier.size(13.dp))
                        Text(
                            text = if (uiState.isSyncing) "Syncing..." else "Sync: ${uiState.lastSyncLabel}",
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Header & Date Range Filter Pills
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text("TELEMETRY & TRENDS", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                        Text("Your Analytics", style = ReelMeterTextStyles.HeadlineLgMobile, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable(onClick = onOpenOpportunityCost)
                            .testTag("analytics_time_reclamation_btn")
                    ) {
                        Box(modifier = Modifier.padding(10.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.CalendarToday, contentDescription = "Open Opportunity Cost", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnalyticsRange.entries.forEach { item ->
                        val isSelected = item == range
                        Surface(
                            shape = CircleShape,
                            color = if (isSelected) SurfaceContainerHighest else SurfaceContainer,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectRange(item) }
                                .testTag("analytics_range_${item.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isSelected) {
                                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(PrimaryContainer))
                                }
                                Text(
                                    text = item.label,
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = if (isSelected) PrimaryFixed else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                if (summary != null) {
                    val windowInfo = buildString {
                        append("${summary.window.startDateKey} to ${summary.window.endDateKey}")
                        if (summary.window.isCurrentDayIncomplete) {
                            append(" • Today in progress")
                        }
                    }
                    Text(
                        text = windowInfo,
                        style = ReelMeterTextStyles.BodySm,
                        color = Outline
                    )
                }
            }

            // Operational / Coverage State Notice
            when (uiState.operationalState) {
                AnalyticsOperationalState.LOADING -> {
                    Surface(shape = RoundedCornerShape(14.dp), color = SurfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Primary)
                            Text("Loading local telemetry...", style = ReelMeterTextStyles.BodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                AnalyticsOperationalState.ERROR -> {
                    AnalyticsNoticeCard(
                        title = "UNABLE TO LOAD ANALYTICS",
                        body = uiState.errorMessage ?: "An error occurred reading telemetry.",
                        accent = Error
                    )
                }
                AnalyticsOperationalState.PERMISSION_REQUIRED -> {
                    AnalyticsNoticeCard(
                        title = "USAGE ACCESS REQUIRED",
                        body = "Grant Usage Access so ReelMeter can measure Instagram foreground sessions without fabricating data.",
                        accent = Tertiary
                    )
                }
                AnalyticsOperationalState.TRACKING_PAUSED -> {
                    AnalyticsNoticeCard(
                        title = "TRACKING PAUSED",
                        body = "Telemetry collection is paused. Charts reflect previously stored data only.",
                        accent = Tertiary
                    )
                }
                AnalyticsOperationalState.INSTAGRAM_NOT_INSTALLED -> {
                    AnalyticsNoticeCard(
                        title = "INSTAGRAM NOT INSTALLED",
                        body = "com.instagram.android is not present on this device.",
                        accent = Outline
                    )
                }
                AnalyticsOperationalState.EMPTY -> {
                    AnalyticsNoticeCard(
                        title = "NO TELEMETRY IN SELECTED RANGE",
                        body = "No Instagram or Reel activity has been recorded for ${range.label}.",
                        accent = Primary
                    )
                }
                AnalyticsOperationalState.READY -> {
                    if (summary?.coverageStatus == TelemetryCoverageStatus.PARTIAL) {
                        AnalyticsNoticeCard(
                            title = "PARTIAL COVERAGE (${summary.recordedDaysCount}/${summary.expectedCalendarDays} DAYS)",
                            body = "Daily averages reflect recorded active days only (${summary.recordedDaysCount} active day${if (summary.recordedDaysCount == 1) "" else "s"}).",
                            accent = Outline
                        )
                    }
                }
            }

            // Key Analytics Summary Horizontal Scroll (Instagram Time & Est. Reel Time strictly separated)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AnalyticsSummaryCard(
                    label = "INSTAGRAM TIME",
                    icon = Icons.Filled.Speed,
                    iconTint = Secondary,
                    value = formatMinutesToHoursMins(summary?.instagramForegroundMinutes ?: 0),
                    footnote = if ((summary?.recordedDaysCount ?: 0) > 0) {
                        "Avg: ${formatMinutesToHoursMins(summary?.dailyAvgForegroundMinutes ?: 0)}/active day"
                    } else {
                        "No foreground activity"
                    },
                    footnoteTint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AnalyticsSummaryCard(
                    label = "EST. REEL TIME",
                    icon = Icons.Filled.HourglassBottom,
                    iconTint = Tertiary,
                    value = formatMinutesToHoursMins(summary?.estimatedReelMinutes ?: 0),
                    footnote = if ((summary?.recordedDaysCount ?: 0) > 0) {
                        "Avg: ${formatMinutesToHoursMins(summary?.dailyAvgEstimatedReelMinutes ?: 0)}/day (est.)"
                    } else {
                        "Separate from IG time"
                    },
                    footnoteTint = Tertiary
                )
                AnalyticsSummaryCard(
                    label = "EST. & SIGNAL REELS",
                    icon = Icons.Filled.SmartDisplay,
                    iconTint = Primary,
                    value = (summary?.effectiveReelCount ?: 0).toString(),
                    footnote = if ((summary?.averageConfidencePercent ?: 0) > 0) {
                        "Man/Det: ${summary?.verifiedReelsDetected ?: 0} • Est: ~${summary?.reelsEstimated ?: 0} (${summary?.averageConfidencePercent ?: 0}%)"
                    } else {
                        "Man/Det: ${summary?.verifiedReelsDetected ?: 0} • Est: ~${summary?.reelsEstimated ?: 0}"
                    },
                    footnoteTint = Primary,
                    footnoteIcon = Icons.AutoMirrored.Filled.TrendingUp
                )
                AnalyticsSummaryCard(
                    label = "AVG SESSION",
                    icon = Icons.Filled.Timelapse,
                    iconTint = Outline,
                    value = if ((summary?.avgSessionMinutes ?: 0f) > 0f) {
                        String.format(Locale.US, "%.1fm", summary?.avgSessionMinutes ?: 0f)
                    } else "--",
                    footnote = "${summary?.sessionsCount ?: 0} recorded sessions",
                    footnoteTint = Secondary
                )
                AnalyticsSummaryCard(
                    label = "PEAK DAY",
                    icon = Icons.Filled.Warning,
                    iconTint = Error,
                    value = summary?.peakDay?.fullDayName ?: "--",
                    footnote = summary?.peakDay?.let {
                        "${formatMinutesToHoursMins(it.effectiveInstagramMinutes())} IG • ${it.effectiveReelCount()} reels"
                    } ?: "No records in range",
                    footnoteTint = Error
                )
            }

            // Section 1: Multi-Layer Volume vs Duration Chart
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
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
                        Column {
                            Text("VOLUME VS DURATION", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                            Text("${range.label} Trend", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(modifier = Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(Primary))
                                Text("Reels", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(modifier = Modifier.width(12.dp).height(2.dp).background(Secondary))
                                Text("IG Time", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    // Active Floating Callout
                    if (selectedDay != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Primary))
                                    Text(
                                        text = selectedDay.dateLabel,
                                        style = ReelMeterTextStyles.LabelMono.copy(fontWeight = FontWeight.SemiBold),
                                        color = Primary
                                    )
                                }
                                Text(
                                    text = "${selectedDay.effectiveReelCount()} Reels • ${formatMinutesToHoursMins(selectedDay.effectiveInstagramMinutes())} IG (${formatMinutesToHoursMins(selectedDay.estimatedReelMinutes())} est.)",
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(start = 8.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "Daily Cap: ${uiState.preferences.dailyReelQuota}",
                            style = ReelMeterTextStyles.LabelCaps,
                            color = Tertiary
                        )
                    }

                    val series = summary?.dailySeries.orEmpty()
                    if (series.isNotEmpty()) {
                        VolumeVsDurationChart(
                            weekly = series,
                            selectedDayIndex = uiState.selectedChartDayIndex.coerceIn(0, series.lastIndex),
                            dailyCap = uiState.preferences.dailyReelQuota,
                            onDaySelected = onSelectChartDay
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(100.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceContainerLowest),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No daily chart points recorded for ${range.label}.",
                                style = ReelMeterTextStyles.BodySm,
                                color = Outline
                            )
                        }
                    }
                }
            }

            // Section 2: 24-Hour Circadian Scrolling Heatmap (strictly filtered to selected date range)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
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
                        Column {
                            Text("CIRCADIAN PATTERN (${range.label.uppercase()})", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                            Text("24-Hour Scrolling Heatmap", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Icon(Icons.Filled.Bedtime, contentDescription = null, tint = Tertiary, modifier = Modifier.size(18.dp))
                    }

                    val hours = remember(summary?.hourlyAggregate) {
                        summary?.hourlyAggregate?.takeIf { it.isNotEmpty() }
                            ?: (0..23).map { HourlyUsageEntity("aggregate", it, 0, 0, 0, 0) }
                    }
                    val maxHourlyMetric = remember(hours) {
                        hours.maxOfOrNull {
                            maxOf(it.effectiveReelCount(), it.instagramForegroundSeconds / 60)
                        } ?: 0
                    }
                    HeatmapRow(hours.take(12), maxHourlyMetric)
                    HeatmapRow(hours.drop(12).take(12), maxHourlyMetric)

                    // Danger Zone Alert Capsule
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Filled.Bed, contentDescription = null, tint = Tertiary, modifier = Modifier.size(18.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Evening Window (8 PM – Midnight)",
                                    style = ReelMeterTextStyles.HeadlineSm.copy(fontSize = 13.sp),
                                    color = Tertiary
                                )
                                Text(
                                    text = summary?.eveningSharePercent?.let {
                                        "$it% of activity in ${range.label} occurred between 8 PM and midnight."
                                    } ?: "No hourly telemetry recorded in ${range.label} yet.",
                                    style = ReelMeterTextStyles.BodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (uiState.preferences.sleepGuardEnabled) Secondary.copy(alpha = 0.2f) else Tertiary.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable(onClick = onLimitBedtime)
                                    .testTag("analytics_limit_bedtime_btn")
                            ) {
                                Text(
                                    text = if (uiState.preferences.sleepGuardEnabled) "ARMED" else "LIMIT",
                                    style = ReelMeterTextStyles.LabelCaps,
                                    color = if (uiState.preferences.sleepGuardEnabled) Secondary else Tertiary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Section 3: Instagram Session Distribution Donut (filtered to selected date range)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column {
                        Text("SCROLL HABIT PROFILING (${range.label.uppercase()})", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                        Text("Instagram Session Distribution", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        SessionDistributionDonut(
                            quickCount = quickCount,
                            mediumCount = mediumCount,
                            deepCount = deepCount
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DonutLegendRow(Secondary, "Quick peeks", "$quickPct%", "(<2m • $quickCount)")
                            DonutLegendRow(PrimaryContainer, "Medium scrolls", "$mediumPct%", "(2-15m • $mediumCount)")
                            DonutLegendRow(Tertiary, "Deep binge", "$deepPct%", "(>15m • $deepCount)")
                        }
                    }
                }
            }

            // Section 4: Week-over-Week Delta Comparison (equivalent periods, partial week disclosure, safe zero division)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text("WEEK-OVER-WEEK COMPARISON", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                            Text("This Week vs Previous Week", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceContainerHighest)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = wow?.comparisonPeriodLabel ?: "Awaiting Data",
                                style = ReelMeterTextStyles.BodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val hasPrevEq = wow?.hasEquivalentPreviousData == true
                    val fgDeltaSec = wow?.foregroundDeltaSeconds ?: 0
                    val estReelDeltaSec = wow?.estimatedReelDeltaSeconds ?: 0
                    val fgDeltaIcon = if (fgDeltaSec >= 0) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward
                    val fgDeltaTint = if (fgDeltaSec <= 0 && hasPrevEq) Secondary else Tertiary

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("INSTAGRAM DELTA", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                                    Icon(fgDeltaIcon, contentDescription = null, tint = fgDeltaTint, modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = if (hasPrevEq) {
                                        val prefix = if (fgDeltaSec >= 0) "+" else "-"
                                        "$prefix${AnalyticsCalculator.formatDurationSeconds(abs(fgDeltaSec))}"
                                    } else "--",
                                    style = ReelMeterTextStyles.HeadlineMd,
                                    color = fgDeltaTint
                                )
                                Text(
                                    text = if (wow != null && hasPrevEq) {
                                        "${AnalyticsCalculator.formatDurationSeconds(wow.currentForegroundSeconds)} vs ${AnalyticsCalculator.formatDurationSeconds(wow.previousEquivalentForegroundSeconds)}"
                                    } else {
                                        "${AnalyticsCalculator.formatDurationSeconds(wow?.currentForegroundSeconds ?: 0)} this week"
                                    },
                                    style = ReelMeterTextStyles.BodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("EST. REEL DELTA", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                                    Icon(Icons.Filled.Schedule, contentDescription = null, tint = Primary, modifier = Modifier.size(16.dp))
                                }
                                Text(
                                    text = if (hasPrevEq) {
                                        val prefix = if (estReelDeltaSec >= 0) "+" else "-"
                                        "$prefix${AnalyticsCalculator.formatDurationSeconds(abs(estReelDeltaSec))}"
                                    } else "--",
                                    style = ReelMeterTextStyles.HeadlineMd,
                                    color = Primary
                                )
                                Text(
                                    text = if (wow != null && hasPrevEq) {
                                        "${AnalyticsCalculator.formatDurationSeconds(wow.currentEstimatedReelSeconds)} vs ${AnalyticsCalculator.formatDurationSeconds(wow.previousEquivalentEstimatedReelSeconds)} est."
                                    } else {
                                        "${AnalyticsCalculator.formatDurationSeconds(wow?.currentEstimatedReelSeconds ?: 0)} est. this week"
                                    },
                                    style = ReelMeterTextStyles.BodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (wow?.isCurrentWeekIncomplete == true && wow.hasFullPreviousWeekData) {
                        Text(
                            text = "Current week is in progress (${wow.currentDaysElapsed} of 7 days). Above deltas compare equal day spans; full prior week totaled ${AnalyticsCalculator.formatDurationSeconds(wow.previousFullWeekForegroundSeconds)} IG time.",
                            style = ReelMeterTextStyles.BodySm,
                            color = Outline
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val fgPct = wow?.foregroundPercentageChange
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Equivalent-period change", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = when {
                                    fgPct != null -> {
                                        val prefix = if (fgPct >= 0f) "+" else ""
                                        String.format(Locale.US, "%s%.1f%% IG Time", prefix, fgPct)
                                    }
                                    wow?.hasCurrentData == true -> "Undefined (prior period 0)"
                                    else -> "No comparison data"
                                },
                                style = ReelMeterTextStyles.LabelMono,
                                color = Tertiary
                            )
                        }
                        val currShare = wow?.currentShareOfEquivalentComparison ?: 0f
                        val prevShare = wow?.previousShareOfEquivalentComparison ?: 0f
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(SurfaceContainerHighest)
                        ) {
                            if (currShare > 0f || prevShare > 0f) {
                                if (currShare > 0f) {
                                    Box(modifier = Modifier.weight(currShare.coerceAtLeast(0.02f)).height(8.dp).background(Primary))
                                }
                                if (prevShare > 0f) {
                                    Box(modifier = Modifier.weight(prevShare.coerceAtLeast(0.02f)).height(8.dp).background(Secondary))
                                }
                            }
                        }
                        if (currShare > 0f || prevShare > 0f) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("This period (${(currShare * 100).toInt()}%)", style = ReelMeterTextStyles.LabelCaps, color = Primary)
                                Text("Prior period (${(prevShare * 100).toInt()}%)", style = ReelMeterTextStyles.LabelCaps, color = Secondary)
                            }
                        }
                    }
                }
            }

            // Dynamic Insight Banner driven by InsightEngine (no hardcoded advice/numbers)
            val featured = uiState.featuredInsight
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenOpportunityCost)
                    .testTag("analytics_opportunity_banner")
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(PrimaryContainer.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Psychology, contentDescription = null, tint = Primary, modifier = Modifier.size(20.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = featured?.headline ?: "Explore Time Reclamation",
                            style = ReelMeterTextStyles.HeadlineSm.copy(fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = featured?.observation ?: "View hypothetical equivalents calculated from your estimated Reel time.",
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsNoticeCard(
    title: String,
    body: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = SurfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = ReelMeterTextStyles.LabelCaps, color = accent)
            Text(body, style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AnalyticsSummaryCard(
    label: String,
    icon: ImageVector,
    iconTint: Color,
    value: String,
    footnote: String,
    footnoteTint: Color,
    footnoteIcon: ImageVector? = null
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceContainerLow,
        modifier = Modifier.widthIn(min = 176.dp, max = 216.dp).heightIn(min = 114.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = ReelMeterTextStyles.LabelCaps, color = Outline)
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            Text(value, style = ReelMeterTextStyles.HeadlineLgMobile, color = MaterialTheme.colorScheme.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (footnoteIcon != null) {
                    Icon(footnoteIcon, contentDescription = null, tint = footnoteTint, modifier = Modifier.size(14.dp))
                }
                Text(footnote, style = ReelMeterTextStyles.BodySm, color = footnoteTint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun HeatmapRow(items: List<HourlyUsageEntity>, maxHourlyMetric: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items.forEach { item ->
            val metric = maxOf(item.effectiveReelCount(), item.instagramForegroundSeconds / 60)
            val ratio = if (maxHourlyMetric > 0) metric.toFloat() / maxHourlyMetric.toFloat() else 0f
            val bgColor = when {
                metric <= 0 -> SurfaceContainerLowest
                ratio >= 0.78f && item.hour in 20..23 -> Tertiary
                ratio >= 0.65f -> TertiaryContainer
                ratio >= 0.40f -> PrimaryContainer.copy(alpha = 0.72f)
                ratio >= 0.15f -> PrimaryContainer.copy(alpha = 0.42f)
                else -> SurfaceContainerHighest.copy(alpha = 0.55f)
            }
            val textColor = when {
                metric <= 0 -> Outline
                ratio >= 0.78f && item.hour in 20..23 -> OnTertiary
                ratio >= 0.65f -> OnTertiaryContainer
                ratio >= 0.15f -> PrimaryFixed
                else -> Outline
            }
            val mins = item.instagramForegroundSeconds / 60
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 26.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(bgColor)
                    .semantics {
                        contentDescription = "Hour ${item.hour}: $mins minutes, ${item.effectiveReelCount()} reels"
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = item.hour.toString().padStart(2, '0'),
                    style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 8.sp, letterSpacing = 0.sp),
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun DonutLegendRow(
    dotColor: Color,
    title: String,
    percent: String,
    range: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(dotColor))
            Text(title, style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurface)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(percent, style = ReelMeterTextStyles.LabelMono.copy(fontWeight = FontWeight.SemiBold), color = dotColor)
            Text(range, style = ReelMeterTextStyles.BodySm, color = Outline)
        }
    }
}
