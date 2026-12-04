package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.analytics.GeneratedInsight
import com.example.domain.analytics.InsightCategory
import com.example.domain.analytics.InsightsReport
import com.example.ui.theme.Error
import com.example.ui.theme.OnPrimary
import com.example.ui.theme.OnPrimaryContainer
import com.example.ui.theme.OnSecondary
import com.example.ui.theme.OnSecondaryContainer
import com.example.ui.theme.OnTertiary
import com.example.ui.theme.OnTertiaryContainer
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.SecondaryContainer
import com.example.ui.theme.SurfaceContainer
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.SurfaceContainerLowest
import com.example.ui.theme.Tertiary
import com.example.ui.theme.TertiaryContainer
import com.example.ui.viewmodel.InsightFilter
import com.example.ui.viewmodel.InsightsOperationalState
import com.example.ui.viewmodel.InsightsUiState
import com.example.ui.viewmodel.formatHour24

@Composable
fun InsightsScreen(
    uiState: InsightsUiState,
    onSelectFilter: (InsightFilter) -> Unit,
    onToggleSleepGuard: () -> Unit,
    onToggleMindfulPause: () -> Unit,
    onSyncTelemetry: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val filter = uiState.selectedFilter
    val report = uiState.report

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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Dynamic Telemetry Status Bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val dotColor = when (uiState.operationalState) {
                        InsightsOperationalState.READY -> Secondary
                        InsightsOperationalState.PERMISSION_REQUIRED,
                        InsightsOperationalState.TRACKING_PAUSED -> Tertiary
                        InsightsOperationalState.ERROR -> Error
                        else -> Outline
                    }
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                    Text(
                        text = report?.statusSummaryLabel ?: "ON-DEVICE TELEMETRY",
                        style = ReelMeterTextStyles.LabelCaps,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Filled.Sync, contentDescription = "Refresh telemetry", tint = Primary, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (uiState.isSyncing) "Syncing..." else "Sync: ${uiState.lastSyncLabel}",
                            style = ReelMeterTextStyles.BodySm,
                            color = Primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Title & Summary
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Behavioral Insights", style = ReelMeterTextStyles.HeadlineLgMobile, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = "Observations and optional suggestions derived strictly from your recorded local telemetry.",
                    style = ReelMeterTextStyles.BodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                InsightFilter.entries.forEach { chip ->
                    val isSelected = chip == filter
                    Surface(
                        shape = CircleShape,
                        color = if (isSelected) SurfaceContainerHigh else SurfaceContainerLow,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { onSelectFilter(chip) }
                            .testTag("insights_filter_${chip.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) PrimaryContainer else Color.Transparent)
                            )
                            Text(
                                text = chip.label,
                                style = ReelMeterTextStyles.BodySm.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Loading / Error / Empty Coverage State
            if (uiState.operationalState == InsightsOperationalState.LOADING) {
                Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Primary)
                        Text("Analyzing stored telemetry...", style = ReelMeterTextStyles.BodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (uiState.operationalState == InsightsOperationalState.ERROR) {
                Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("INSIGHTS UNAVAILABLE", style = ReelMeterTextStyles.LabelCaps, color = Error)
                        Text(uiState.errorMessage ?: "Unable to evaluate telemetry insights.", style = ReelMeterTextStyles.BodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (uiState.filteredInsights.isEmpty()) {
                val warning = report?.coverageWarning
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("insights_empty_state")
                ) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = Primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = warning?.title ?: "No insights in ${filter.label} yet",
                                style = ReelMeterTextStyles.HeadlineSm,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = warning?.message ?: "More recorded local sessions are needed before this category has verified observations.",
                            style = ReelMeterTextStyles.BodyMd,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        warning?.actionHint?.let { hint ->
                            Text(
                                text = "Next step: $hint",
                                style = ReelMeterTextStyles.BodySm,
                                color = Secondary
                            )
                        }
                    }
                }
            }

            // Dynamic Insight Cards generated by InsightEngine
            uiState.filteredInsights.forEach { insight ->
                DynamicInsightCard(
                    insight = insight,
                    report = report,
                    sleepGuardEnabled = uiState.preferences.sleepGuardEnabled,
                    sleepGuardStartHour = uiState.preferences.sleepGuardStartHour,
                    onToggleSleepGuard = onToggleSleepGuard
                )
            }

            // Session Depth Card (only when recorded sessions exist in last 7 days)
            if ((filter == InsightFilter.ALL || filter == InsightFilter.HABITS) &&
                report != null &&
                report.totalSessionsCount > 0
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(SurfaceContainerHighest)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text("SESSION DEPTH", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Filled.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                    Text("7-Day Breakdown", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text("${report.totalSessionsCount} Sessions", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        Text(
                            text = if (report.longestSessionMinutes > 0) {
                                "Longest recorded stretch: ${report.longestSessionMinutes} minutes (${report.longestSessionDayLabel})."
                            } else {
                                "${report.totalSessionsCount} sessions recorded across the past 7 days."
                            },
                            style = ReelMeterTextStyles.HeadlineMd,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Observation: ${report.quickSessionsCount} quick (<2m), ${report.mediumSessionsCount} medium (2–15m), and ${report.deepSessionsCount} longer (>15m) Instagram sessions were recorded.",
                            style = ReelMeterTextStyles.BodyMd,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.weight(1f)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("QUICK CHECK-INS", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                                        Text(report.quickSessionsCount.toString(), style = ReelMeterTextStyles.DisplayStatMobile, color = MaterialTheme.colorScheme.onSurface)
                                        Text("opens", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
                                    }
                                    Text("< 2 minutes each", style = ReelMeterTextStyles.BodySm, color = Secondary)
                                }
                            }
                            Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.weight(1f)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("LONGEST STRETCH", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                                        Text(report.longestSessionMinutes.toString(), style = ReelMeterTextStyles.DisplayStatMobile, color = Primary)
                                        Text("min", style = ReelMeterTextStyles.BodySm, color = Primary, modifier = Modifier.padding(bottom = 6.dp))
                                    }
                                    Text(report.longestSessionDayLabel, style = ReelMeterTextStyles.BodySm, color = Tertiary)
                                }
                            }
                        }
                    }
                }
            }

            // Mindful Pause Control Card (clean operational copy without unverified clinical claims)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = SurfaceContainerHigh,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(PrimaryContainer.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Science, contentDescription = null, tint = Primary, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text("MINDFUL FRICTION TOOL", style = ReelMeterTextStyles.LabelCaps, color = Primary)
                            Text("Pre-Launch Breathing Pause", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    Text(
                        text = "Adds a ${uiState.preferences.breathingDelaySeconds.toInt()}-second intentional pause before launching Reels so you can choose consciously whether to continue scrolling.",
                        style = ReelMeterTextStyles.BodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Surface(shape = RoundedCornerShape(10.dp), color = SurfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(Secondary))
                                Text("Pre-Launch Intercept", style = ReelMeterTextStyles.LabelMono, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Text(
                                text = if (uiState.preferences.softFrictionEnabled) "Active (${uiState.preferences.breathingDelaySeconds.toInt()}s)" else "Paused",
                                style = ReelMeterTextStyles.LabelMono,
                                color = Secondary
                            )
                        }
                    }

                    val pauseActive = uiState.preferences.softFrictionEnabled
                    val pauseBg by animateColorAsState(if (pauseActive) Secondary else PrimaryContainer, label = "pause_bg")
                    val pauseFg by animateColorAsState(if (pauseActive) OnSecondary else OnPrimary, label = "pause_fg")

                    Button(
                        onClick = onToggleMindfulPause,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = pauseBg, contentColor = pauseFg),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .testTag("insights_activate_pause_btn")
                    ) {
                        Icon(
                            imageVector = if (pauseActive) Icons.Filled.Spa else Icons.Filled.Air,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (pauseActive) "Mindful Pause Active (${uiState.preferences.breathingDelaySeconds.toInt()}s Delay)" else "Activate Mindful Pause",
                            style = ReelMeterTextStyles.HeadlineSm
                        )
                    }
                }
            }

            // Footer Banner
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SurfaceContainerLowest,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Filled.Psychology, contentDescription = null, tint = Secondary, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Insights are computed locally on-device from your recorded UsageEvents and optional signal estimates.",
                        style = ReelMeterTextStyles.BodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun DynamicInsightCard(
    insight: GeneratedInsight,
    report: InsightsReport?,
    sleepGuardEnabled: Boolean,
    sleepGuardStartHour: Int,
    onToggleSleepGuard: () -> Unit
) {
    val (badgeBg, badgeFg, accentIcon) = when (insight.category) {
        InsightCategory.CIRCADIAN -> Triple(TertiaryContainer, OnTertiaryContainer, Icons.Filled.NightlightRound)
        InsightCategory.HABITS -> Triple(PrimaryContainer, OnPrimaryContainer, Icons.AutoMirrored.Filled.TrendingUp)
        InsightCategory.WINS -> Triple(SecondaryContainer, OnSecondaryContainer, Icons.Filled.Verified)
        InsightCategory.COVERAGE -> Triple(SurfaceContainerHighest, Tertiary, Icons.Filled.Warning)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("insight_card_${insight.id}")
    ) {
        Box {
            if (insight.category == InsightCategory.CIRCADIAN) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(120.dp)
                        .background(Brush.radialGradient(listOf(Tertiary.copy(alpha = 0.12f), Color.Transparent)))
                )
            }
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(badgeBg)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(insight.badge, style = ReelMeterTextStyles.LabelCaps, color = badgeFg)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(accentIcon, contentDescription = null, tint = Primary, modifier = Modifier.size(14.dp))
                            Text(
                                text = insight.subLabel ?: insight.category.label,
                                style = ReelMeterTextStyles.BodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(insight.metricLabel, style = ReelMeterTextStyles.LabelMono, color = Primary)
                }

                Text(insight.headline, style = ReelMeterTextStyles.HeadlineMd, color = MaterialTheme.colorScheme.onSurface)

                // Observation (fact-based)
                Text(
                    text = "Observation: ${insight.observation}",
                    style = ReelMeterTextStyles.BodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Circadian bar chart when real hourly telemetry is present
                if (insight.id == "circadian_peak_window" && report != null && report.circadianBars.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Recorded 24h Distribution", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    text = report.eveningSharePercent?.let { "$it% Evening (8 PM+)" } ?: report.peakWindowLabel,
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = Tertiary
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = "Recorded 24-hour circadian distribution chart. ${report.eveningSharePercent?.let { "$it percent in evening" } ?: report.peakWindowLabel}"
                                    },
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.Bottom
                            ) {
                                report.circadianBars.forEach { bar ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height((36f * bar.normalizedHeight).dp.coerceAtLeast(4.dp))
                                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                            .background(if (bar.isPeak) Tertiary else SurfaceContainerHighest)
                                    )
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("00:00", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("08:00", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("16:00", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("22:00", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                // Real comparison progress rows (for Week-over-Week / Usage Trend)
                if (insight.progressRows.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            insight.progressRows.forEach { row ->
                                ComparisonProgressRow(
                                    title = row.label,
                                    status = row.valueLabel,
                                    progress = row.progress,
                                    color = if (row.isHighlighted) Tertiary else Secondary
                                )
                            }
                        }
                    }
                }

                // Real 7-day compliance strip (for Consistency & Quota insight)
                if (insight.id == "consistency_and_quota" && report != null && report.weeklyQuotaComplianceDays.isNotEmpty()) {
                    Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            report.weeklyQuotaComplianceDays.forEach { day ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(day.shortLetter, style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    !day.hasTelemetry -> SurfaceContainerHighest
                                                    day.withinQuota -> SecondaryContainer
                                                    else -> SurfaceContainerHigh
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        when {
                                            !day.hasTelemetry -> Text(
                                                text = "–",
                                                style = ReelMeterTextStyles.LabelMono,
                                                color = Outline
                                            )
                                            day.withinQuota -> Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = "Within quota",
                                                tint = OnSecondaryContainer,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            else -> Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Over quota",
                                                tint = Tertiary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Recommendation (distinct from observation)
                insight.recommendation?.let { rec ->
                    Surface(shape = RoundedCornerShape(10.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Secondary, modifier = Modifier.size(16.dp))
                            Text(
                                text = "Suggestion: $rec",
                                style = ReelMeterTextStyles.BodySm,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (insight.id == "circadian_peak_window") {
                    val btnBg by animateColorAsState(if (sleepGuardEnabled) SecondaryContainer else Tertiary, label = "sg_bg")
                    val btnFg by animateColorAsState(if (sleepGuardEnabled) OnSecondaryContainer else OnTertiary, label = "sg_fg")

                    Button(
                        onClick = onToggleSleepGuard,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = btnBg, contentColor = btnFg),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("insights_sleep_guard_btn")
                    ) {
                        Icon(
                            imageVector = if (sleepGuardEnabled) Icons.Filled.CheckCircle else Icons.Filled.Bedtime,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (sleepGuardEnabled) {
                                "Sleep-Guard Active at ${formatHour24(sleepGuardStartHour)}"
                            } else {
                                "Enable Sleep-Guard Friction at ${formatHour24(sleepGuardStartHour)}"
                            },
                            style = ReelMeterTextStyles.BodyMd.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparisonProgressRow(
    title: String,
    status: String,
    progress: Float,
    color: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurface)
            Text(status, style = ReelMeterTextStyles.LabelMono.copy(fontSize = 11.sp), color = color)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(SurfaceContainerHigh)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}
