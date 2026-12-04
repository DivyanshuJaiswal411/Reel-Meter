package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.example.BuildConfig
import com.example.data.telemetry.TrackingStatus
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.components.ReelMeterMediaUrls
import com.example.ui.theme.ErrorContainer
import com.example.ui.theme.OnErrorContainer
import com.example.ui.theme.OnPrimary
import com.example.ui.theme.OnSecondary
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.SecondaryFixed
import com.example.ui.theme.SurfaceContainer
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.SurfaceContainerLowest
import com.example.ui.theme.SurfaceVariant
import com.example.ui.theme.Tertiary
import com.example.ui.viewmodel.ReelMeterUiState
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    uiState: ReelMeterUiState,
    onRefreshPermissions: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onRequestAccessibility: () -> Unit,
    onContinueToDashboard: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onRefreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }

    if (showAccessibilityDisclosure) {
        AlertDialog(
            onDismissRequest = { showAccessibilityDisclosure = false },
            containerColor = SurfaceContainer,
            title = {
                Text(
                    text = "Optional Accessibility Signal Disclosure",
                    style = ReelMeterTextStyles.HeadlineSm,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "ReelMeter can track Instagram sessions using Usage Access alone. This Accessibility hook is completely optional.",
                        style = ReelMeterTextStyles.BodyMd,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "• Zero content access: canRetrieveWindowContent is disabled. ReelMeter never reads screen text, messages, comments, usernames, or media.",
                        style = ReelMeterTextStyles.BodySm,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "• Scroll timing only: listens only for debounced scroll cadence inside com.instagram.android to assist Reel estimation (not exact Reel verification).",
                        style = ReelMeterTextStyles.BodySm,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAccessibilityDisclosure = false
                        onRequestAccessibility()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Primary,
                        contentColor = OnPrimary
                    ),
                    modifier = Modifier.testTag("accessibility_disclosure_confirm_btn")
                ) {
                    Text("Open Settings")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showAccessibilityDisclosure = false },
                    modifier = Modifier.testTag("accessibility_disclosure_cancel_btn")
                ) {
                    Text("Not Now", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Brand Intro
            Box(contentAlignment = Alignment.TopEnd) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = SurfaceContainer,
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(60.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(10.dp)) {
                        AsyncImage(
                            model = ReelMeterMediaUrls.BRAND_MARK,
                            contentDescription = "ReelMeter Brand Mark",
                            contentScale = ContentScale.Fit,
                            error = painterResource(id = R.drawable.reelmeter_icon_1796115496773),
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(Secondary)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "ReelMeter",
                    style = ReelMeterTextStyles.HeadlineLgMobile,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(SurfaceContainerHigh)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "V${BuildConfig.VERSION_NAME}",
                        style = ReelMeterTextStyles.LabelCaps,
                        color = Primary
                    )
                }
            }

            Text(
                text = "Know your scroll. Own your time.",
                style = ReelMeterTextStyles.BodyMd,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp, bottom = 20.dp)
            )

            // 3-Slide Interactive Onboarding Carousel
            HorizontalPager(
                state = pagerState,
                contentPadding = PaddingValues(horizontal = 2.dp),
                pageSpacing = 12.dp,
                modifier = Modifier.fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> OnboardingSlideAwareness()
                    1 -> OnboardingSlideReelIsland()
                    else -> OnboardingSlideAgency()
                }
            }

            // Carousel Indicator Dots
            Row(
                modifier = Modifier.padding(top = 6.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(3) { idx ->
                    val isSelected = pagerState.currentPage == idx
                    val dotWidth by animateDpAsState(if (isSelected) 24.dp else 8.dp, label = "dot_w")
                    val dotColor by animateColorAsState(
                        if (isSelected) Primary else SurfaceVariant,
                        label = "dot_c"
                    )
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(CircleShape)
                            .clickable(role = Role.Tab) {
                                scope.launch { pagerState.animateScrollToPage(idx) }
                            }
                            .semantics {
                                contentDescription = "Onboarding slide ${idx + 1} of 3"
                                selected = isSelected
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(dotWidth)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }
            }

            // Permissions Setup Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "DEVICE TELEMETRY PERMISSIONS",
                    style = ReelMeterTextStyles.LabelCaps,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(Secondary)
                    )
                    Text(
                        text = "100% On-Device",
                        style = ReelMeterTextStyles.LabelCaps,
                        color = Secondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (!uiState.trackingState.isInstagramInstalled) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .testTag("onboarding_instagram_missing_banner")
                ) {
                    Text(
                        text = "Status: ${TrackingStatus.INSTAGRAM_NOT_INSTALLED.label} — Install Instagram (com.instagram.android) to record live sessions.",
                        style = ReelMeterTextStyles.BodySm,
                        color = Tertiary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            // Permission 1: Usage Access
            PermissionSetupCard(
                icon = Icons.Filled.QueryStats,
                iconTint = Primary,
                title = "Usage Access",
                badgeText = "REQUIRED",
                badgeColor = Primary,
                description = "Measures Instagram foreground usage time with zero data collection or tracking.",
                isGranted = uiState.permissions.usageAccessGranted,
                pendingLabel = "Pending",
                pendingContainer = Tertiary.copy(alpha = 0.16f),
                pendingContentColor = Tertiary,
                buttonLabel = if (uiState.permissions.usageAccessGranted) "Usage Access Active" else "Grant Access",
                buttonIcon = Icons.AutoMirrored.Filled.ArrowForward,
                isPrimaryButton = true,
                onClick = onRequestUsageAccess,
                testTag = "permission_usage_access_btn"
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Permission 2: Display Over Apps
            PermissionSetupCard(
                icon = Icons.Filled.PictureInPictureAlt,
                iconTint = Secondary,
                title = "Display Over Apps",
                badgeText = "REQUIRED",
                badgeColor = Secondary,
                description = "Enables the floating Reel Island counter over Instagram Reels interface.",
                isGranted = uiState.permissions.overlayGranted,
                pendingLabel = "Action Required",
                pendingContainer = ErrorContainer,
                pendingContentColor = OnErrorContainer,
                buttonLabel = if (uiState.permissions.overlayGranted) "Overlay Permission Active" else "Enable Overlay",
                buttonIcon = Icons.AutoMirrored.Filled.OpenInNew,
                isPrimaryButton = false,
                onClick = onRequestOverlayPermission,
                testTag = "permission_overlay_btn"
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Permission 3: Accessibility Hook (Optional Beta)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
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
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Gesture,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Accessibility Hook",
                                    style = ReelMeterTextStyles.HeadlineSm,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(SurfaceVariant)
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "OPTIONAL (BETA)",
                                        style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 8.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = "Optional scroll-timing signal inside Instagram without reading screen content. Assists estimation only.",
                                style = ReelMeterTextStyles.BodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 3.dp)
                            )
                        }
                    }

                    Switch(
                        checked = uiState.permissions.accessibilityEnabled,
                        onCheckedChange = {
                            if (uiState.permissions.accessibilityEnabled) {
                                onRequestAccessibility()
                            } else {
                                showAccessibilityDisclosure = true
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnSecondary,
                            checkedTrackColor = Secondary,
                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            uncheckedTrackColor = SurfaceContainerHighest
                        ),
                        modifier = Modifier.testTag("permission_accessibility_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Primary CTA
            Button(
                onClick = onContinueToDashboard,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface,
                    contentColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("onboarding_continue_btn")
            ) {
                Text(
                    text = "Continue to ReelMeter",
                    style = ReelMeterTextStyles.HeadlineSm.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }

            TextButton(
                onClick = onContinueToDashboard,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .testTag("onboarding_skip_btn")
            ) {
                Text(
                    text = "Skip permissions for now & explore",
                    style = ReelMeterTextStyles.BodyMd,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun OnboardingSlideAwareness() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SurfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Secondary))
                    Text("AWARENESS", style = ReelMeterTextStyles.LabelCaps, color = Secondary)
                }
                Text("01 / 03", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Every scroll adds up.",
                style = ReelMeterTextStyles.HeadlineMd,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Micro-breaks quietly compound. A 15-second swipe every hour totals over 2.4 hours daily lost to short-form loops.",
                style = ReelMeterTextStyles.BodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SurfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "TODAY'S COMPOUNDED COST",
                            style = ReelMeterTextStyles.LabelCaps,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "2h 14m",
                                style = ReelMeterTextStyles.HeadlineLgMobile,
                                color = Tertiary
                            )
                            Text(
                                text = "/ 142 Reels",
                                style = ReelMeterTextStyles.BodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timelapse,
                            contentDescription = null,
                            tint = Tertiary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingSlideReelIsland() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SurfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Primary))
                    Text("KINETIC HUD", style = ReelMeterTextStyles.LabelCaps, color = Primary)
                }
                Text("02 / 03", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Meet Reel Island.",
                style = ReelMeterTextStyles.HeadlineMd,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "A real-time telemetry pill that gently floats atop Instagram. Realize when you're in the rabbit hole.",
                style = ReelMeterTextStyles.BodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = SurfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Primary.copy(alpha = 0.14f),
                                        SurfaceContainerLowest,
                                        Secondary.copy(alpha = 0.14f)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = SurfaceContainerHighest,
                            shadowElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("😐", fontSize = 14.sp)
                                Text(
                                    text = "127 Reels",
                                    style = ReelMeterTextStyles.LabelMono.copy(fontWeight = FontWeight.SemiBold),
                                    color = Primary
                                )
                                Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(Tertiary))
                            }
                        }
                    }
                    Text(
                        text = "SIMULATED INSTAGRAM OVERLAY",
                        style = ReelMeterTextStyles.LabelCaps,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun OnboardingSlideAgency() {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SurfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(SecondaryFixed))
                    Text("AGENCY", style = ReelMeterTextStyles.LabelCaps, color = SecondaryFixed)
                }
                Text("03 / 03", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Take back your time.",
                style = ReelMeterTextStyles.HeadlineMd,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Replace passive doomscrolling with micro-actions. Convert spared hours into reading, movement, or sleep.",
                style = ReelMeterTextStyles.BodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Secondary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, tint = Secondary, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text("RECLAIMED", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("14 Books/yr", style = ReelMeterTextStyles.LabelMono.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceContainerLow,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Primary.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.Bedtime, contentDescription = null, tint = Primary, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text("SLEEP GAIN", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("+45 min/nt", style = ReelMeterTextStyles.LabelMono.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionSetupCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    badgeText: String,
    badgeColor: Color,
    description: String,
    isGranted: Boolean,
    pendingLabel: String,
    pendingContainer: Color,
    pendingContentColor: Color,
    buttonLabel: String,
    buttonIcon: ImageVector,
    isPrimaryButton: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = SurfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(SurfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(title, style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(SurfaceContainerHighest)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(badgeText, style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 8.sp), color = badgeColor)
                            }
                        }
                        Text(
                            text = description,
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 3.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isGranted) Secondary.copy(alpha = 0.16f) else pendingContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isGranted) "Active" else pendingLabel,
                        style = ReelMeterTextStyles.LabelCaps,
                        color = if (isGranted) Secondary else pendingContentColor
                    )
                }
            }

            Button(
                onClick = onClick,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = when {
                        isGranted -> Secondary.copy(alpha = 0.18f)
                        isPrimaryButton -> Primary
                        else -> SurfaceContainerHigh
                    },
                    contentColor = when {
                        isGranted -> Secondary
                        isPrimaryButton -> OnPrimary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag(testTag)
            ) {
                Text(
                    text = buttonLabel,
                    style = ReelMeterTextStyles.HeadlineSm.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = if (isGranted) Icons.Filled.CheckCircle else buttonIcon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
