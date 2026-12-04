package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.analytics.OpportunityCostAssumptions
import com.example.domain.analytics.OpportunityCostCalculator
import com.example.ui.theme.Error
import com.example.ui.theme.OnPrimary
import com.example.ui.theme.OnSecondary
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.SurfaceBright
import com.example.ui.theme.SurfaceContainer
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.SurfaceContainerLowest
import com.example.ui.theme.Tertiary
import com.example.ui.viewmodel.OpportunityCostOperationalState
import com.example.ui.viewmodel.OpportunityCostUiState
import com.example.ui.viewmodel.OpportunityHorizon
import com.example.ui.viewmodel.formatMinutesToHoursMins
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun OpportunityCostScreen(
    uiState: OpportunityCostUiState,
    onSelectHorizon: (OpportunityHorizon) -> Unit,
    onReshuffleEquivalents: () -> Unit,
    onUpdateAssumptions: (OpportunityCostAssumptions) -> Unit = {},
    onBreathingDelayChange: (Float) -> Unit,
    onArmGentleFriction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val result = uiState.result
    val isWeek = uiState.selectedHorizon == OpportunityHorizon.WEEK
    val estReelMinutes = result?.estimatedReelMinutes ?: 0
    val fgMinutes = result?.instagramForegroundMinutes ?: 0
    val assumptions = result?.normalizedAssumptions ?: uiState.assumptions

    val statValue = formatMinutesToHoursMins(estReelMinutes)
    val statLabel = if (isWeek) {
        "WEEKLY ESTIMATED REEL TIME (HYPOTHETICAL BASIS)"
    } else {
        "TODAY'S ESTIMATED REEL TIME (HYPOTHETICAL BASIS)"
    }

    var showAssumptionsDialog by remember { mutableStateOf(false) }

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
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Dynamic Wellbeing Pill (shows estimated Reel time separately from IG foreground time)
            Surface(
                shape = CircleShape,
                color = SurfaceContainerHigh.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (uiState.operationalState == OpportunityCostOperationalState.READY) Secondary else Tertiary)
                        )
                        Text("HYPOTHETICAL EQUIVALENTS", style = ReelMeterTextStyles.LabelCaps, color = Secondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${uiState.todayEstimatedReelMinutes}m est.", style = ReelMeterTextStyles.LabelMono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("of ${uiState.todayForegroundMinutes}m IG", style = ReelMeterTextStyles.BodySm, color = Outline)
                    }
                }
            }

            // Header Section
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("TIME RECLAMATION", style = ReelMeterTextStyles.LabelCaps, color = Primary)
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = Primary, modifier = Modifier.size(14.dp))
                }
                Text("Time is valuable.", style = ReelMeterTextStyles.HeadlineLgMobile, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = when (uiState.operationalState) {
                        OpportunityCostOperationalState.PERMISSION_REQUIRED ->
                            "Usage Access is currently unavailable. Grant permission to calculate hypothetical equivalents from estimated Reel time."
                        OpportunityCostOperationalState.TRACKING_PAUSED ->
                            "Tracking is paused. Any previously recorded estimated Reel time in this window is shown below."
                        OpportunityCostOperationalState.INSTAGRAM_NOT_INSTALLED ->
                            "Instagram was not detected on this device."
                        OpportunityCostOperationalState.ZERO_USAGE ->
                            "Zero estimated Reel time recorded for ${if (isWeek) "the past 7 days" else "today"}."
                        else ->
                            "Your ${formatMinutesToHoursMins(estReelMinutes)} of estimated Reel time (separate from ${formatMinutesToHoursMins(fgMinutes)} total Instagram time) maps to these hypothetical equivalents."
                    },
                    style = ReelMeterTextStyles.BodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Operational State Banner when missing telemetry / loading / error
            if (uiState.operationalState == OpportunityCostOperationalState.LOADING) {
                Surface(shape = RoundedCornerShape(14.dp), color = SurfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Primary)
                        Text("Calculating hypothetical equivalents...", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else if (uiState.operationalState == OpportunityCostOperationalState.ERROR) {
                Surface(shape = RoundedCornerShape(14.dp), color = SurfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = uiState.errorMessage ?: "Unable to calculate opportunity cost.",
                        style = ReelMeterTextStyles.BodySm,
                        color = Error,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else if (uiState.operationalState == OpportunityCostOperationalState.PERMISSION_REQUIRED ||
                uiState.operationalState == OpportunityCostOperationalState.INSTAGRAM_NOT_INSTALLED
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().testTag("opportunity_missing_telemetry_card")
                ) {
                    Row(modifier = Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Info, contentDescription = null, tint = Tertiary, modifier = Modifier.size(18.dp))
                        Text(
                            text = if (uiState.operationalState == OpportunityCostOperationalState.PERMISSION_REQUIRED) {
                                "Missing telemetry: enable Usage Access in Profile -> Permissions so ReelMeter does not confuse missing data with zero Reel time."
                            } else {
                                "No Instagram telemetry is available because Instagram is not installed on this device."
                            },
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Hero Time Equivalency Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainer,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("OPPORTUNITY HORIZON", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(shape = CircleShape, color = SurfaceContainerLowest) {
                            Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                HorizonToggleChip(
                                    label = "Today",
                                    selected = !isWeek,
                                    onClick = { onSelectHorizon(OpportunityHorizon.TODAY) },
                                    testTag = "opportunity_horizon_today"
                                )
                                HorizonToggleChip(
                                    label = "This Week",
                                    selected = isWeek,
                                    onClick = { onSelectHorizon(OpportunityHorizon.WEEK) },
                                    testTag = "opportunity_horizon_week"
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = statValue,
                                style = ReelMeterTextStyles.DisplayStatMobile,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Secondary.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (estReelMinutes > 0) "Hypothetical Estimate" else "Zero Est. Reel Time",
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = if (estReelMinutes > 0) Secondary else Outline,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(statLabel, style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    // Segmented Multi-Category Distribution Bar (reflects configured assumptions)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(12.dp)
                                .clip(CircleShape)
                                .background(SurfaceContainerLowest)
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            if (estReelMinutes > 0) {
                                Box(modifier = Modifier.weight(assumptions.deepWorkShare.coerceAtLeast(0.02f)).height(8.dp).clip(RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp)).background(Secondary))
                                Box(modifier = Modifier.weight(assumptions.readingShare.coerceAtLeast(0.02f)).height(8.dp).background(PrimaryContainer))
                                Box(modifier = Modifier.weight(assumptions.vitalityShare.coerceAtLeast(0.02f)).height(8.dp).background(Tertiary))
                                Box(modifier = Modifier.weight(assumptions.craftShare.coerceAtLeast(0.02f)).height(8.dp).clip(RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)).background(SurfaceBright))
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                CategoryMiniDot(Secondary, "Deep Work (${(assumptions.deepWorkShare * 100).roundToInt()}%)")
                                CategoryMiniDot(Tertiary, "Vitality (${(assumptions.vitalityShare * 100).roundToInt()}%)")
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                CategoryMiniDot(PrimaryContainer, "Reading (${(assumptions.readingShare * 100).roundToInt()}%)")
                                CategoryMiniDot(SurfaceBright, "Creative (${(assumptions.craftShare * 100).roundToInt()}%)")
                            }
                        }
                    }
                }
            }

            // Tangible Equivalents Section
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("HYPOTHETICAL EQUIVALENTS", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button) { showAssumptionsDialog = true }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("opportunity_assumptions_btn")
                        ) {
                            Icon(Icons.Filled.Tune, contentDescription = null, tint = Secondary, modifier = Modifier.size(14.dp))
                            Text("Assumptions", style = ReelMeterTextStyles.LabelCaps, color = Secondary)
                        }
                        Text(
                            text = "Re-shuffle",
                            style = ReelMeterTextStyles.LabelCaps,
                            color = Primary,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button, onClick = onReshuffleEquivalents)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("opportunity_reshuffle_btn")
                        )
                    }
                }

                val equivalents = result?.equivalents.orEmpty()
                val neutralVariant = MaterialTheme.colorScheme.onSurfaceVariant
                val iconStyles = remember(neutralVariant) {
                    listOf(
                        Triple(Icons.Filled.Psychology, Secondary, Secondary),
                        Triple(Icons.AutoMirrored.Filled.MenuBook, Primary, Primary),
                        Triple(Icons.Filled.Favorite, Tertiary, Tertiary),
                        Triple(Icons.Filled.Palette, neutralVariant, SurfaceBright)
                    )
                }
                equivalents.forEachIndexed { idx, item ->
                    val (icon, accent, barColor) = iconStyles.getOrElse(idx) { iconStyles.last() }
                    EquivalentCard(
                        icon = icon,
                        accentColor = accent,
                        category = item.category,
                        alloc = item.allocLabel,
                        title = item.title,
                        description = item.description,
                        progress = item.progress,
                        barColor = barColor
                    )
                }
            }

            // Dynamic Compounding Matrix Callout (computed from actual estimatedReelSeconds + configurable pivot)
            val pivotMin = result?.effectiveDailyPivotMinutes ?: 0
            val weeklyHours = result?.weeklyYieldHours ?: 0f
            val annualHours = result?.annualReclaimHours ?: 0f
            val solarDays = result?.annualSolarDays ?: 0f

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(140.dp)
                            .background(Brush.radialGradient(listOf(Primary.copy(alpha = 0.12f), Color.Transparent)))
                    )
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, tint = Primary, modifier = Modifier.size(20.dp))
                                Text("COMPOUNDING PROJECTION", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Secondary.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (pivotMin > 0) "+${pivotMin}m/day est. pivot" else "0m/day active pivot",
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = if (pivotMin > 0) Secondary else Outline
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.weight(1f)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("HYPOTHETICAL WEEKLY", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = String.format(Locale.US, "%.2f hrs", weeklyHours),
                                        style = ReelMeterTextStyles.HeadlineMd,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                    Text(
                                        text = if (pivotMin > 0) "${pivotMin}m/day x 7 days" else "Awaiting estimated Reel data",
                                        style = ReelMeterTextStyles.BodySm,
                                        color = Secondary,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                            Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainer, modifier = Modifier.weight(1f)) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("HYPOTHETICAL ANNUAL", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = "${annualHours.roundToInt()} hrs",
                                        style = ReelMeterTextStyles.HeadlineMd,
                                        color = Primary,
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                    Text(
                                        text = String.format(Locale.US, "~%.1f 24h days/yr", solarDays),
                                        style = ReelMeterTextStyles.BodySm,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (pivotMin > 0) {
                                "Illustrative projection if ${pivotMin}m/day of your current estimated Reel pace were redirected consistently across 52 weeks."
                            } else {
                                "Once estimated Reel time is recorded, this projection estimates weekly and annual time unlocked up to your ${assumptions.dailyPivotMinutes}m/day pivot cap."
                            },
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Interactive Breathing Delay Slider
                        Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("GENTLE BREATHING DELAY", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(
                                        text = String.format(Locale.US, "%.1f seconds", uiState.preferences.breathingDelaySeconds),
                                        style = ReelMeterTextStyles.LabelMono,
                                        color = Primary
                                    )
                                }
                                Slider(
                                    value = uiState.preferences.breathingDelaySeconds,
                                    onValueChange = onBreathingDelayChange,
                                    valueRange = 1f..6f,
                                    steps = 9,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Primary,
                                        activeTrackColor = Primary,
                                        inactiveTrackColor = SurfaceContainerHigh
                                    ),
                                    modifier = Modifier.testTag("opportunity_delay_slider")
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Light nudge (1s)", style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 9.sp), color = Outline)
                                    Text("Deep breath (6s)", style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 9.sp), color = Outline)
                                }
                            }
                        }

                        val armed = uiState.preferences.softFrictionEnabled
                        val ctaBg by animateColorAsState(if (armed) Secondary else Primary, label = "opp_cta_bg")
                        val ctaFg by animateColorAsState(if (armed) OnSecondary else OnPrimary, label = "opp_cta_fg")

                        Button(
                            onClick = onArmGentleFriction,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ctaBg, contentColor = ctaFg),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("opportunity_arm_friction_btn")
                        ) {
                            Icon(
                                imageVector = if (armed) Icons.Filled.CheckCircle else Icons.Filled.Shield,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (armed) "Gentle Pause Armed (${uiState.preferences.breathingDelaySeconds.toInt()}s)" else "Set Gentle Friction Reminder",
                                style = ReelMeterTextStyles.HeadlineSm
                            )
                        }
                    }
                }
            }

            // Explicit Hypothetical Estimate Disclaimer
            Row(
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Filled.VerifiedUser, contentDescription = null, tint = Outline, modifier = Modifier.size(16.dp))
                Text(
                    text = result?.disclaimer ?: OpportunityCostCalculator.HYPOTHETICAL_DISCLAIMER,
                    style = ReelMeterTextStyles.BodySm,
                    color = Outline
                )
            }
        }
    }

    if (showAssumptionsDialog) {
        var blockMin by remember(assumptions) { mutableIntStateOf(assumptions.deepWorkBlockMinutes) }
        var minsPerPage by remember(assumptions) { mutableFloatStateOf(assumptions.readingMinutesPerPage) }
        var vitalityMin by remember(assumptions) { mutableIntStateOf(assumptions.vitalitySessionMinutes) }
        var pivotCap by remember(assumptions) { mutableIntStateOf(assumptions.dailyPivotMinutes) }

        AlertDialog(
            onDismissRequest = { showAssumptionsDialog = false },
            title = { Text("Configure Equivalency Rates", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Deep Work block: $blockMin min", style = ReelMeterTextStyles.LabelMono, color = Secondary)
                    Slider(
                        value = blockMin.toFloat(),
                        onValueChange = { blockMin = ((it / 5f).roundToInt() * 5).coerceIn(15, 90) },
                        valueRange = 15f..90f,
                        colors = SliderDefaults.colors(thumbColor = Secondary, activeTrackColor = Secondary)
                    )
                    Text(String.format(Locale.US, "Reading pace: %.1f min/page", minsPerPage), style = ReelMeterTextStyles.LabelMono, color = Primary)
                    Slider(
                        value = minsPerPage,
                        onValueChange = { minsPerPage = ((it * 2f).roundToInt() / 2f).coerceIn(0.5f, 3.0f) },
                        valueRange = 0.5f..3.0f,
                        colors = SliderDefaults.colors(thumbColor = Primary, activeTrackColor = Primary)
                    )
                    Text("Vitality workout: $vitalityMin min", style = ReelMeterTextStyles.LabelMono, color = Tertiary)
                    Slider(
                        value = vitalityMin.toFloat(),
                        onValueChange = { vitalityMin = ((it / 5f).roundToInt() * 5).coerceIn(15, 90) },
                        valueRange = 15f..90f,
                        colors = SliderDefaults.colors(thumbColor = Tertiary, activeTrackColor = Tertiary)
                    )
                    Text("Daily pivot projection cap: $pivotCap min/day", style = ReelMeterTextStyles.LabelMono, color = Primary)
                    Slider(
                        value = pivotCap.toFloat(),
                        onValueChange = { pivotCap = ((it / 5f).roundToInt() * 5).coerceIn(10, 120) },
                        valueRange = 10f..120f,
                        colors = SliderDefaults.colors(thumbColor = Primary, activeTrackColor = Primary)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateAssumptions(
                        assumptions.copy(
                            deepWorkBlockMinutes = blockMin,
                            readingMinutesPerPage = minsPerPage,
                            vitalitySessionMinutes = vitalityMin,
                            dailyPivotMinutes = pivotCap
                        )
                    )
                    showAssumptionsDialog = false
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showAssumptionsDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun HorizonToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = CircleShape,
        color = if (selected) SurfaceContainerHigh else Color.Transparent,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Tab, onClick = onClick)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            style = ReelMeterTextStyles.LabelCaps,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun CategoryMiniDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(label, style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EquivalentCard(
    icon: ImageVector,
    accentColor: Color,
    category: String,
    alloc: String,
    title: String,
    description: String,
    progress: Float,
    barColor: Color = accentColor
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = SurfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SurfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(24.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(category, style = ReelMeterTextStyles.LabelCaps, color = accentColor)
                        Text(alloc, style = ReelMeterTextStyles.LabelMono, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(title, style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 4.dp))
                    Text(description, style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(SurfaceContainerLowest)
            ) {
                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(barColor)
                    )
                }
            }
        }
    }
}
