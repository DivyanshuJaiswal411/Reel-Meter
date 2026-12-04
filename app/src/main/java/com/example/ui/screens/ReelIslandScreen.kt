package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.preferences.IslandAlignment
import com.example.data.preferences.IslandScale
import com.example.ui.components.ReelMeterMediaUrls
import com.example.ui.theme.Error
import com.example.ui.theme.OnPrimary
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.SurfaceContainer
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.SurfaceContainerLowest
import com.example.ui.theme.SurfaceDim
import com.example.ui.theme.SurfaceVariant
import com.example.ui.theme.Tertiary
import com.example.ui.viewmodel.ReelMeterUiState
import com.example.ui.viewmodel.ThresholdPreviewTier
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
fun ReelIslandScreen(
    uiState: ReelMeterUiState,
    onSelectTier: (ThresholdPreviewTier) -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onSelectAlignment: (IslandAlignment) -> Unit,
    onOpacityChange: (Float) -> Unit,
    onSelectScale: (IslandScale) -> Unit,
    onUpdateThresholds: (Int, Int, Int) -> Unit,
    onOpenOverlayPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var pulseActive by remember { mutableStateOf(false) }
    var showThresholdsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(pulseActive) {
        if (pulseActive) {
            delay(450)
            pulseActive = false
        }
    }

    val pillScale by animateFloatAsState(
        targetValue = if (pulseActive) 1.18f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pill_pulse"
    )

    val prefs = uiState.preferences
    val tier = uiState.selectedPreviewTier
    val auraColor = when (tier) {
        ThresholdPreviewTier.LOW -> Secondary
        ThresholdPreviewTier.MODERATE -> Tertiary
        ThresholdPreviewTier.HIGH -> Error
        ThresholdPreviewTier.URGENT -> Error
    }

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
            // Header Area
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("HUD CONFIGURATION", style = ReelMeterTextStyles.LabelCaps, color = Primary)
                    Text("Reel Island", style = ReelMeterTextStyles.HeadlineLgMobile, color = MaterialTheme.colorScheme.onSurface)
                    Text("Floating on-device telemetry overlay", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(
                    shape = CircleShape,
                    color = if (uiState.permissions.overlayGranted) Secondary.copy(alpha = 0.14f) else Tertiary.copy(alpha = 0.14f),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Button, onClick = onOpenOverlayPermission)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = null,
                            tint = if (uiState.permissions.overlayGranted) Secondary else Tertiary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (uiState.permissions.overlayGranted) "OVERLAY GRANTED" else "GRANT OVERLAY",
                            style = ReelMeterTextStyles.LabelCaps,
                            color = if (uiState.permissions.overlayGranted) Secondary else Tertiary
                        )
                    }
                }
            }

            // Interactive Live Mockup Container
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = SurfaceContainerLowest,
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(350.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(SurfaceDim)
                    ) {
                        // Simulated Tokyo Night Video Frame
                        AsyncImage(
                            model = ReelMeterMediaUrls.REEL_PREVIEW_TOKYO_NIGHT,
                            contentDescription = "Simulated Instagram Reels Feed",
                            contentScale = ContentScale.Crop,
                            alpha = 0.50f,
                            modifier = Modifier.fillMaxSize()
                        )
                        // Video gradient overlay + ambient aura
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            SurfaceDim.copy(alpha = 0.85f),
                                            auraColor.copy(alpha = 0.10f),
                                            SurfaceDim.copy(alpha = 0.94f)
                                        )
                                    )
                                )
                        )

                        // Floating Reel Island Pill (Emoji + Count ONLY)
                        val pillAlignment = when (prefs.islandAlignment) {
                            IslandAlignment.LEFT -> Alignment.TopStart
                            IslandAlignment.RIGHT -> Alignment.TopEnd
                            else -> Alignment.TopCenter
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp, start = 18.dp, end = 18.dp),
                            contentAlignment = pillAlignment
                        ) {
                            this@Column.AnimatedVisibility(
                                visible = prefs.reelIslandEnabled,
                                enter = fadeIn(),
                                exit = fadeOut()
                            ) {
                                val (hPad, vPad, textSp) = when (prefs.islandScale) {
                                    IslandScale.COMPACT -> Triple(12.dp, 5.dp, 13.sp)
                                    IslandScale.STANDARD -> Triple(16.dp, 7.dp, 15.sp)
                                    IslandScale.LARGE -> Triple(20.dp, 9.dp, 17.sp)
                                }
                                val samplePillCount = tier.sampleCountFor(prefs.emojiThresholds)
                                Surface(
                                    shape = CircleShape,
                                    color = SurfaceContainerLowest.copy(alpha = prefs.islandOpacity),
                                    shadowElevation = 8.dp,
                                    modifier = Modifier
                                        .scale(pillScale)
                                        .border(1.dp, Primary.copy(alpha = 0.25f), CircleShape)
                                        .semantics(mergeDescendants = true) {
                                            contentDescription = "Reel Island preview pill showing $samplePillCount estimated reels in ${tier.name.lowercase()} tier. Tap to test pulse."
                                        }
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            pulseActive = true
                                        }
                                        .testTag("reel_island_preview_pill")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = hPad, vertical = vPad),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(text = tier.emoji, fontSize = textSp)
                                        Text(
                                            text = tier.sampleCountFor(prefs.emojiThresholds).toString(),
                                            style = ReelMeterTextStyles.LabelMono.copy(
                                                fontSize = textSp,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        // Right Floating Action Bar Mockup
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 12.dp, bottom = 52.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            MockReelAction(Icons.Filled.Favorite, "42.8k")
                            MockReelAction(Icons.Filled.ChatBubbleOutline, "892")
                            MockReelAction(Icons.AutoMirrored.Filled.Send, "Share")
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceVariant.copy(alpha = 0.45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.MoreHoriz, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
                            }
                        }

                        // Bottom Audio / Creator Mockup
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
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
                                        .background(Primary.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("RM", style = ReelMeterTextStyles.LabelCaps, color = Primary)
                                }
                                Column {
                                    Text("@neon_drifter • Reels", style = ReelMeterTextStyles.BodySm.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("ORIGINAL AUDIO • 128 BPM", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SurfaceVariant.copy(alpha = 0.6f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(13.dp))
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp, start = 4.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Secondary))
                            Text("SIMULATED INSTAGRAM FEED", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("Real-Time Sync", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                    }
                }
            }

            // Dynamic Threshold Spectrum (2x2 Grid)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("DYNAMIC THRESHOLD SPECTRUM", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "Configure Limits",
                        style = ReelMeterTextStyles.LabelCaps,
                        color = Primary,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) { showThresholdsDialog = true }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("island_configure_thresholds_btn")
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThresholdCard(
                        tier = ThresholdPreviewTier.LOW,
                        sampleCount = ThresholdPreviewTier.LOW.sampleCountFor(prefs.emojiThresholds),
                        rangeLabel = prefs.emojiThresholds.rangeLabelForTier(0),
                        accentColor = Secondary,
                        selected = tier == ThresholdPreviewTier.LOW,
                        onClick = { onSelectTier(ThresholdPreviewTier.LOW) },
                        modifier = Modifier.weight(1f)
                    )
                    ThresholdCard(
                        tier = ThresholdPreviewTier.MODERATE,
                        sampleCount = ThresholdPreviewTier.MODERATE.sampleCountFor(prefs.emojiThresholds),
                        rangeLabel = prefs.emojiThresholds.rangeLabelForTier(1),
                        accentColor = Tertiary,
                        selected = tier == ThresholdPreviewTier.MODERATE,
                        onClick = { onSelectTier(ThresholdPreviewTier.MODERATE) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ThresholdCard(
                        tier = ThresholdPreviewTier.HIGH,
                        sampleCount = ThresholdPreviewTier.HIGH.sampleCountFor(prefs.emojiThresholds),
                        rangeLabel = prefs.emojiThresholds.rangeLabelForTier(2),
                        accentColor = Error,
                        selected = tier == ThresholdPreviewTier.HIGH,
                        onClick = { onSelectTier(ThresholdPreviewTier.HIGH) },
                        modifier = Modifier.weight(1f)
                    )
                    ThresholdCard(
                        tier = ThresholdPreviewTier.URGENT,
                        sampleCount = ThresholdPreviewTier.URGENT.sampleCountFor(prefs.emojiThresholds),
                        rangeLabel = prefs.emojiThresholds.rangeLabelForTier(3),
                        accentColor = Error,
                        selected = tier == ThresholdPreviewTier.URGENT,
                        onClick = { onSelectTier(ThresholdPreviewTier.URGENT) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // HUD Behavior & Layout
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("HUD BEHAVIOR & LAYOUT", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)

                // Master Switch Card
                Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = null, tint = Primary, modifier = Modifier.size(20.dp))
                            }
                            Column {
                                Text("Enable Reel Island Overlay", style = ReelMeterTextStyles.BodyMd.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                                Text("Haptic alert triggered on new milestone", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Switch(
                            checked = prefs.reelIslandEnabled,
                            onCheckedChange = onToggleOverlay,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OnPrimary,
                                checkedTrackColor = PrimaryContainer,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
                                uncheckedTrackColor = SurfaceContainerHighest
                            ),
                            modifier = Modifier.testTag("reel_island_master_switch")
                        )
                    }
                }

                // Screen Alignment Selector
                Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Screen Alignment", style = ReelMeterTextStyles.BodyMd.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                            Text(prefs.islandAlignment.label, style = ReelMeterTextStyles.LabelCaps, color = Primary)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceContainerLowest)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IslandAlignment.entries.forEach { align ->
                                val selected = prefs.islandAlignment == align
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) SurfaceContainerHigh else Color.Transparent)
                                        .semantics { this.selected = selected }
                                        .clickable(role = Role.Tab) { onSelectAlignment(align) }
                                        .padding(vertical = 10.dp)
                                        .testTag("island_align_${align.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        if (align == IslandAlignment.FREE) {
                                            Icon(Icons.Filled.DragIndicator, contentDescription = null, tint = if (selected) Primary else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                                        }
                                        Text(
                                            text = align.name.lowercase().replaceFirstChar { it.uppercase() },
                                            style = ReelMeterTextStyles.LabelCaps,
                                            color = if (selected) Primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Smoked Glass Opacity Slider
                Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Smoked Glass Opacity", style = ReelMeterTextStyles.BodyMd.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                            Text("${(prefs.islandOpacity * 100).roundToInt()}%", style = ReelMeterTextStyles.LabelMono, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Slider(
                            value = prefs.islandOpacity,
                            onValueChange = onOpacityChange,
                            valueRange = 0.4f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = Primary,
                                activeTrackColor = Primary,
                                inactiveTrackColor = SurfaceContainerHighest
                            ),
                            modifier = Modifier.testTag("island_opacity_slider")
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("40% DISCREET", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                            Text("85% BALANCED", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                            Text("100% SOLID", style = ReelMeterTextStyles.LabelCaps, color = Outline)
                        }
                    }
                }

                // Island Scale Size
                Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Island Scale Size", style = ReelMeterTextStyles.BodyMd.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                            Text(prefs.islandScale.label, style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IslandScale.entries.forEach { scale ->
                                val selected = prefs.islandScale == scale
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) SurfaceContainerHigh else SurfaceContainerLowest,
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .semantics { this.selected = selected }
                                        .clickable(role = Role.Tab) { onSelectScale(scale) }
                                        .testTag("island_scale_${scale.name.lowercase()}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = scale.label,
                                            style = ReelMeterTextStyles.BodySm.copy(fontWeight = FontWeight.Medium),
                                            color = if (selected) Primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(scale.heightLabel, style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 9.sp), color = Outline)
                                    }
                                }
                            }
                        }
                    }
                }

                // Test Pulse Animation Button
                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        pulseActive = true
                    },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SurfaceContainerHigh,
                        contentColor = Primary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("island_test_pulse_btn")
                ) {
                    Icon(Icons.Filled.Vibration, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Test Pulse & Haptic Ripple", style = ReelMeterTextStyles.HeadlineSm)
                }

                // System Permission Diagnostic Card
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceContainerLowest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenOverlayPermission)
                        .testTag("island_permission_diagnostic_card")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            Icon(
                                Icons.Filled.Security,
                                contentDescription = null,
                                tint = if (uiState.permissions.overlayGranted && uiState.permissions.usageAccessGranted) Secondary else Tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text("Reel Island Permissions & Privacy", style = ReelMeterTextStyles.BodySm.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    text = "Overlay: ${if (uiState.permissions.overlayGranted) "Granted" else "Required"} • Usage Access: ${if (uiState.permissions.usageAccessGranted) "Active" else "Required"} • Accessibility: ${if (uiState.permissions.accessibilityEnabled) "Optional On" else "Optional Off"}",
                                    style = ReelMeterTextStyles.LabelCaps,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = if (uiState.permissions.overlayGranted) Secondary else Tertiary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (uiState.permissions.overlayGranted) "ACTIVE" else "GRANT",
                                style = ReelMeterTextStyles.LabelCaps,
                                color = if (uiState.permissions.overlayGranted) Secondary else Tertiary
                            )
                        }
                    }
                }
            }
        }
    }

    if (showThresholdsDialog) {
        var lowMax by remember { mutableIntStateOf(prefs.emojiThresholds.lowMax) }
        var moderateMax by remember { mutableIntStateOf(prefs.emojiThresholds.moderateMax) }
        var highMax by remember { mutableIntStateOf(prefs.emojiThresholds.highMax) }
        AlertDialog(
            onDismissRequest = { showThresholdsDialog = false },
            title = { Text("Emoji Thresholds", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("😊 Low max (0 - $lowMax)", style = ReelMeterTextStyles.LabelMono, color = Secondary)
                    Slider(
                        value = lowMax.toFloat(),
                        onValueChange = {
                            val nextLow = (it / 5f).roundToInt() * 5
                            lowMax = nextLow.coerceIn(10, 200)
                            if (moderateMax <= lowMax + 5) moderateMax = lowMax + 15
                            if (highMax <= moderateMax + 5) highMax = moderateMax + 25
                        },
                        valueRange = 10f..150f,
                        colors = SliderDefaults.colors(thumbColor = Secondary, activeTrackColor = Secondary)
                    )
                    Text("😐 Moderate max (${lowMax + 1} - $moderateMax)", style = ReelMeterTextStyles.LabelMono, color = Tertiary)
                    Slider(
                        value = moderateMax.toFloat(),
                        onValueChange = {
                            val nextMod = (it / 5f).roundToInt() * 5
                            moderateMax = nextMod.coerceIn(lowMax + 10, 300)
                            if (highMax <= moderateMax + 5) highMax = moderateMax + 25
                        },
                        valueRange = (lowMax + 10).toFloat()..300f,
                        colors = SliderDefaults.colors(thumbColor = Tertiary, activeTrackColor = Tertiary)
                    )
                    Text("😵 High max (${moderateMax + 1} - $highMax • 🥵 ${highMax + 1}+)", style = ReelMeterTextStyles.LabelMono, color = Error)
                    Slider(
                        value = highMax.toFloat(),
                        onValueChange = {
                            val nextHigh = (it / 10f).roundToInt() * 10
                            highMax = nextHigh.coerceIn(moderateMax + 10, 500)
                        },
                        valueRange = (moderateMax + 10).toFloat()..500f,
                        colors = SliderDefaults.colors(thumbColor = Error, activeTrackColor = Error)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateThresholds(lowMax, moderateMax, highMax)
                    showThresholdsDialog = false
                }) { Text("Save Limits") }
            },
            dismissButton = {
                TextButton(onClick = { showThresholdsDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun MockReelAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(SurfaceVariant.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
        }
        Text(label, style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ThresholdCard(
    tier: ThresholdPreviewTier,
    sampleCount: Int,
    rangeLabel: String,
    accentColor: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (selected) SurfaceContainerHigh else SurfaceContainer,
        modifier = modifier
            .clickable(onClick = onClick)
            .testTag("island_tier_${tier.key}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(tier.emoji, fontSize = 18.sp)
                if (selected) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.2f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("ACTIVE", style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 8.sp), color = accentColor)
                    }
                } else {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(accentColor))
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(sampleCount.toString(), style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                Text("REELS", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(rangeLabel, style = ReelMeterTextStyles.LabelCaps, color = accentColor, modifier = Modifier.padding(top = 4.dp))
            Text(tier.subtitle, style = ReelMeterTextStyles.BodySm.copy(fontSize = 11.sp), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
