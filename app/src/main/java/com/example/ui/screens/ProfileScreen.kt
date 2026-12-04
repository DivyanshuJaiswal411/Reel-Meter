package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CallToAction
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.BuildConfig
import com.example.data.auth.AuthSessionState
import com.example.ui.components.ReelMeterMediaUrls
import com.example.ui.theme.Error
import com.example.ui.theme.ErrorContainer
import com.example.ui.theme.OnPrimary
import com.example.ui.theme.OnPrimaryContainer
import com.example.ui.theme.Outline
import com.example.ui.theme.Primary
import com.example.ui.theme.PrimaryContainer
import com.example.ui.theme.ReelMeterTextStyles
import com.example.ui.theme.Secondary
import com.example.ui.theme.SurfaceContainer
import com.example.ui.theme.SurfaceContainerHigh
import com.example.ui.theme.SurfaceContainerHighest
import com.example.ui.theme.SurfaceContainerLow
import com.example.ui.theme.SurfaceVariant
import com.example.ui.theme.Tertiary
import com.example.ui.viewmodel.AuthCloudUiState
import com.example.ui.viewmodel.ReelMeterUiState
import com.example.ui.viewmodel.formatHour24
import com.example.ui.viewmodel.formatMinutesToHoursMins
import kotlin.math.roundToInt

@Composable
fun ProfileScreen(
    uiState: ReelMeterUiState,
    authState: AuthCloudUiState = AuthCloudUiState(),
    onSignInWithGoogle: (Context) -> Unit = {},
    onSignOut: () -> Unit = {},
    onBackupSettingsToCloud: () -> Unit = {},
    onSyncTelemetryToCloud: () -> Unit = {},
    onOpenReelIslandConfig: () -> Unit,
    onOpenPermissionsSetup: () -> Unit,
    onToggleSoftFriction: (Boolean) -> Unit,
    onUpdateProfile: (String, String, String) -> Unit,
    onUpdateQuota: (Int, Int) -> Unit,
    onSetNotificationsEnabled: (Boolean) -> Unit = {},
    onSetQuotaAlerts: (Boolean) -> Unit,
    onSetMindfulReminders: (Boolean) -> Unit = {},
    onSetQuietHours: (Boolean, Int, Int) -> Unit = { _, _, _ -> },
    onSetReminderCooldownMinutes: (Int) -> Unit = {},
    onNotificationPermissionResult: (Boolean, Boolean) -> Unit = { _, _ -> },
    onOpenNotificationSettings: () -> Unit = {},
    onOpenNotificationChannelSettings: () -> Unit = {},
    onToggleSleepGuard: (Boolean, Int, Int) -> Unit,
    onSetThemeMode: (String) -> Unit,
    onExportData: (String) -> Unit,
    onClearLocalData: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onNotificationPermissionResult(granted, !granted)
    }
    val prefs = uiState.preferences
    val signedInUser = authState.signedInUser
    val cloudProfile = authState.cloudProfile
    val displayName = cloudProfile?.displayName?.takeIf { it.isNotBlank() }
        ?: signedInUser?.displayName?.takeIf { it.isNotBlank() }
        ?: prefs.userName
    val displayHandle = cloudProfile?.handle?.takeIf { it.isNotBlank() } ?: prefs.userHandle
    val displayEmail = cloudProfile?.email?.takeIf { it.isNotBlank() }
        ?: signedInUser?.email?.takeIf { it.isNotBlank() }
        ?: prefs.userEmail
    val avatarModel: Any = cloudProfile?.photoUrl?.takeIf { it.isNotBlank() }
        ?: signedInUser?.photoUrl?.takeIf { it.isNotBlank() }
        ?: ReelMeterMediaUrls.AVATAR_PROFILE_HERO
    var showEditProfileDialog by remember { mutableStateOf(false) }
    var showQuotaDialog by remember { mutableStateOf(false) }
    var showAlertsDialog by remember { mutableStateOf(false) }
    var showBedtimeDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }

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
            // Dynamic Telemetry Shield Pill
            Surface(
                shape = CircleShape,
                color = SurfaceContainerHigh.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Secondary))
                        Text("Telemetry Shield: Active", style = ReelMeterTextStyles.LabelMono, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(SurfaceContainerHighest)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (signedInUser != null) "CLOUD LINKED" else "ON-DEVICE",
                            style = ReelMeterTextStyles.LabelCaps,
                            color = if (signedInUser != null) Secondary else Primary
                        )
                    }
                }
            }

            // User Profile Hero Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainer,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(160.dp)
                            .background(Brush.radialGradient(listOf(Primary.copy(alpha = 0.12f), Color.Transparent)))
                    )
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(contentAlignment = Alignment.BottomCenter) {
                                Box(
                                    modifier = Modifier
                                        .padding(bottom = 8.dp)
                                        .size(82.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(listOf(Secondary, Primary, PrimaryContainer)))
                                        .padding(2.5.dp)
                                ) {
                                    AsyncImage(
                                        model = avatarModel,
                                        contentDescription = displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(CircleShape)
                                            .background(SurfaceContainerHigh)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(PrimaryContainer)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = if (signedInUser != null) "GOOGLE SYNC" else "LOCAL MODE",
                                        style = ReelMeterTextStyles.LabelCaps.copy(fontSize = 9.sp),
                                        color = OnPrimaryContainer
                                    )
                                }
                            }

                            Surface(
                                shape = CircleShape,
                                color = SurfaceContainerHigh,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable(role = Role.Button) { showEditProfileDialog = true }
                                    .testTag("profile_edit_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = null, tint = Primary, modifier = Modifier.size(16.dp))
                                    Text("Edit Profile", style = ReelMeterTextStyles.BodySm.copy(fontWeight = FontWeight.Medium), color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }

                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = displayName,
                                    style = ReelMeterTextStyles.HeadlineLgMobile,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(
                                    Icons.Filled.Verified,
                                    contentDescription = if (signedInUser != null) "Verified cloud account" else "Local profile",
                                    tint = if (signedInUser != null) Secondary else Outline,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            if (displayEmail.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = displayHandle,
                                        style = ReelMeterTextStyles.LabelMono,
                                        color = Primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Box(modifier = Modifier.size(4.dp).clip(CircleShape).background(SurfaceVariant))
                                    Text(
                                        text = displayEmail,
                                        style = ReelMeterTextStyles.BodySm,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                }
                            } else {
                                Text(
                                    text = displayHandle,
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = Primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 8.dp)
                            ) {
                                Icon(Icons.Filled.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                Text(
                                    text = when {
                                        signedInUser != null && cloudProfile != null ->
                                            "Cloud profile verified • Local telemetry always available"
                                        signedInUser != null ->
                                            "Signed in (${signedInUser.uid.take(8)}…) • Syncing profile"
                                        else ->
                                            "Offline-first local profile • Optional Google cloud backup"
                                    },
                                    style = ReelMeterTextStyles.BodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Cloud Account & Google Sign-In Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainer,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_cloud_account_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = if (signedInUser != null) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                                contentDescription = null,
                                tint = if (signedInUser != null) Secondary else Primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text("CLOUD ACCOUNT & BACKUP", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (authState.isCloudProfileLoading || authState.isCloudMutating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Primary
                            )
                        }
                    }

                    if (signedInUser == null) {
                        Text(
                            text = "Sign in with Google to initialize your Firestore cloud profile and settings backup. Offline mode keeps all local Room telemetry working without an account.",
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (authState.sessionState is AuthSessionState.Cancelled || authState.sessionState is AuthSessionState.Error) {
                            val notice = when (val s = authState.sessionState) {
                                is AuthSessionState.Cancelled -> s.message
                                is AuthSessionState.Error -> s.message
                                else -> ""
                            }
                            if (notice.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = SurfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = notice,
                                        style = ReelMeterTextStyles.BodySm,
                                        color = if (authState.sessionState is AuthSessionState.Error) Error else Tertiary,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { onSignInWithGoogle(context) },
                            enabled = !authState.isAuthLoading,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = PrimaryContainer,
                                contentColor = OnPrimaryContainer
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("profile_google_signin_btn")
                        ) {
                            if (authState.isAuthLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                    color = OnPrimaryContainer
                                )
                            } else {
                                Text("Sign in with Google", style = ReelMeterTextStyles.HeadlineSm)
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = signedInUser.email.ifBlank { signedInUser.displayName },
                                    style = ReelMeterTextStyles.HeadlineSm,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (cloudProfile != null) {
                                        "Firestore doc users/${signedInUser.uid.take(8)}… active"
                                    } else {
                                        "UID ${signedInUser.uid.take(8)}… • Local cache ready"
                                    },
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = Secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Telemetry backup: ${if (uiState.isSyncing) "Syncing…" else uiState.lastSyncLabel}",
                                    style = ReelMeterTextStyles.BodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        authState.cloudErrorMessage?.let { err ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = err,
                                    style = ReelMeterTextStyles.BodySm,
                                    color = Tertiary,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    onBackupSettingsToCloud()
                                    onSyncTelemetryToCloud()
                                },
                                enabled = !authState.isCloudMutating && !uiState.isSyncing,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SurfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_backup_settings_btn")
                            ) {
                                Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (uiState.isSyncing) "Syncing..." else "Sync Cloud",
                                    style = ReelMeterTextStyles.BodySm.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = onSignOut,
                                enabled = !authState.isAuthLoading,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ErrorContainer.copy(alpha = 0.35f),
                                    contentColor = Error
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_sign_out_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Sign Out",
                                    style = ReelMeterTextStyles.BodySm.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Daily Target & Streak Bento Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainer,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Flag, contentDescription = null, tint = Tertiary, modifier = Modifier.size(18.dp))
                            Text("DAILY TARGET & STREAK", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { showQuotaDialog = true }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("profile_modify_quota_btn")
                        ) {
                            Text("Modify Quota", style = ReelMeterTextStyles.LabelMono, color = Primary)
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Primary, modifier = Modifier.size(16.dp))
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainerLow, modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("DAILY REEL TARGET", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Column {
                                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(prefs.dailyReelQuota.toString(), style = ReelMeterTextStyles.HeadlineMd, color = MaterialTheme.colorScheme.onSurface)
                                        Text("reels", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("${formatMinutesToHoursMins(prefs.dailyMinuteQuota)} cap", style = ReelMeterTextStyles.BodySm, color = Secondary)
                                }
                                Box(modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(SurfaceContainerHighest)) {
                                    Box(modifier = Modifier.fillMaxWidth(uiState.quotaProgress.coerceIn(0.1f, 1f)).height(4.dp).clip(CircleShape).background(Secondary))
                                }
                            }
                        }

                        val streakDays = uiState.safeBoundaryStreakDays
                        Surface(shape = RoundedCornerShape(12.dp), color = SurfaceContainerLow, modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("WEEKLY STREAK", style = ReelMeterTextStyles.LabelCaps, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text("🔥", fontSize = 18.sp)
                                        Text("$streakDays ${if (streakDays == 1) "Day" else "Days"}", style = ReelMeterTextStyles.HeadlineMd, color = Tertiary)
                                    }
                                    Text(
                                        text = if (streakDays > 0) "Within safe boundary" else "Start tracking to build streak",
                                        style = ReelMeterTextStyles.BodySm,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    repeat(7) { idx ->
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(if (idx < streakDays) Tertiary else SurfaceContainerHighest)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Group 1: Floating Overlay & Telemetry
            SettingsGroupHeader("FLOATING OVERLAY & TELEMETRY")
            Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column {
                    SettingsNavRow(
                        icon = Icons.Filled.CallToAction,
                        iconTint = Primary,
                        title = "Reel Island Configuration",
                        subtitle = "${prefs.islandAlignment.label} • ${(prefs.islandOpacity * 100).roundToInt()}% opacity",
                        onClick = onOpenReelIslandConfig,
                        testTag = "profile_island_config_row"
                    )
                    SettingsHairlineDivider()
                    SettingsNavRow(
                        icon = Icons.Filled.VerifiedUser,
                        iconTint = Secondary,
                        title = "Usage Access & Permissions",
                        subtitle = "${uiState.permissions.activeRequiredCount} of 2 required permissions active",
                        subtitleColor = if (uiState.permissions.activeRequiredCount == 2) Secondary else Tertiary,
                        leadingSubtitleIcon = Icons.Filled.CheckCircle,
                        onClick = onOpenPermissionsSetup,
                        testTag = "profile_permissions_row"
                    )
                    SettingsHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceContainerHigh),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.HourglassTop, contentDescription = null, tint = Tertiary, modifier = Modifier.size(20.dp))
                            }
                            Column {
                                Text("Soft Friction & Mindful Pause", style = ReelMeterTextStyles.HeadlineSm, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    text = if (prefs.softFrictionEnabled) "Enabled (${prefs.breathingDelaySeconds.toInt()}s delay)" else "Paused (Tap to enable)",
                                    style = ReelMeterTextStyles.BodySm,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = prefs.softFrictionEnabled,
                            onCheckedChange = onToggleSoftFriction,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = OnPrimary,
                                checkedTrackColor = PrimaryContainer,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
                                uncheckedTrackColor = SurfaceContainerHighest
                            ),
                            modifier = Modifier.testTag("profile_friction_switch")
                        )
                    }
                }
            }

            // Group 2: Preferences & Wellbeing
            SettingsGroupHeader("PREFERENCES & WELLBEING")
            Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column {
                    val notificationGranted = uiState.permissions.notificationPermissionGranted
                    val alertSubtitle = when {
                        !prefs.notificationsEnabled -> "All notifications muted • Tracking stays active"
                        !notificationGranted && prefs.notificationPermissionDenied -> "Permission denied — tap to open system settings"
                        !notificationGranted -> "Notification permission required"
                        prefs.quietHoursEnabled -> "Active • Quiet ${formatHour24(prefs.quietHoursStartHour)}–${formatHour24(prefs.quietHoursEndHour)}"
                        prefs.quotaAlertsEnabled && prefs.mindfulRemindersEnabled -> "Quota alerts & mindful reminders active"
                        prefs.quotaAlertsEnabled -> "Quota alerts active (${prefs.dailyReelQuota} reels)"
                        prefs.mindfulRemindersEnabled -> "Mindful reminders every ${prefs.reminderCooldownMinutes}m"
                        else -> "Alerts muted"
                    }
                    SettingsNavRow(
                        icon = Icons.Filled.NotificationsActive,
                        iconTint = if (notificationGranted && prefs.notificationsEnabled) Secondary else Tertiary,
                        title = "Notification Alerts",
                        subtitle = alertSubtitle,
                        subtitleColor = if (!notificationGranted && prefs.notificationsEnabled) Tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = { showAlertsDialog = true },
                        testTag = "profile_alerts_row"
                    )
                    SettingsHairlineDivider()
                    SettingsNavRow(
                        icon = Icons.Filled.Bedtime,
                        iconTint = Primary,
                        title = "Bedtime Wind-Down Shield",
                        subtitle = if (prefs.sleepGuardEnabled) "Active (${formatHour24(prefs.sleepGuardStartHour)} - ${formatHour24(prefs.sleepGuardEndHour)})" else "Inactive • Tap to configure",
                        onClick = { showBedtimeDialog = true },
                        testTag = "profile_bedtime_row"
                    )
                    SettingsHairlineDivider()
                    SettingsNavRow(
                        icon = Icons.Filled.Palette,
                        iconTint = Secondary,
                        title = "Appearance & Theme",
                        subtitle = prefs.themeMode,
                        onClick = { showThemeDialog = true },
                        testTag = "profile_theme_row"
                    )
                }
            }

            // Group 3: Data, Privacy & Local Controls
            SettingsGroupHeader("DATA, PRIVACY & LOCAL STORAGE")
            Surface(shape = RoundedCornerShape(16.dp), color = SurfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Column {
                    SettingsNavRow(
                        icon = Icons.Filled.Download,
                        iconTint = MaterialTheme.colorScheme.onSurface,
                        title = "Data Export (JSON / CSV)",
                        subtitle = "Export your telemetry locally",
                        trailingIcon = Icons.Filled.FileDownload,
                        trailingTint = Primary,
                        onClick = { showExportDialog = true },
                        testTag = "profile_export_row"
                    )
                    SettingsHairlineDivider()
                    SettingsNavRow(
                        icon = Icons.Filled.Lock,
                        iconTint = Secondary,
                        title = "Privacy & On-Device Security",
                        subtitle = "100% On-device processing",
                        subtitleColor = Secondary,
                        onClick = { showPrivacyDialog = true },
                        testTag = "profile_privacy_row"
                    )
                    SettingsHairlineDivider()
                    SettingsNavRow(
                        icon = Icons.Filled.RestartAlt,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        title = "Replay Onboarding Walkthrough",
                        subtitle = "Review telemetry slides & permissions",
                        trailingIcon = Icons.AutoMirrored.Filled.ArrowForward,
                        onClick = onOpenPermissionsSetup,
                        testTag = "profile_replay_onboarding_row"
                    )
                    SettingsHairlineDivider()
                    SettingsNavRow(
                        icon = Icons.Filled.DeleteForever,
                        iconTint = Error,
                        iconBg = ErrorContainer.copy(alpha = 0.22f),
                        title = "Reset Local Telemetry Data",
                        titleColor = Error,
                        subtitle = "Clear stored preferences & refresh baseline",
                        trailingIcon = Icons.Filled.Warning,
                        trailingTint = Error,
                        onClick = { showResetConfirmDialog = true },
                        testTag = "profile_reset_data_row"
                    )
                }
            }

            // Mindful Daily Reflection Graphic
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SurfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = ReelMeterMediaUrls.ZEN_GARDEN_GRAPHIC,
                        contentDescription = "Mindful zen reflection artwork",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceContainerHigh)
                    )
                    Column {
                        Text("MINDFUL INSIGHT", style = ReelMeterTextStyles.LabelCaps, color = Secondary)
                        Text(
                            text = "\"Self-discipline is an act of self-care, calibrated through silent clarity.\"",
                            style = ReelMeterTextStyles.BodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }

            // Footer Telemetry Build Details
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Smartphone, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                    Text(
                        text = "ReelMeter for Android v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        style = ReelMeterTextStyles.BodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("CRAFTED FOR DIGITAL INTENTIONALITY", style = ReelMeterTextStyles.LabelCaps, color = Outline)
            }
        }
    }

    // Dialogs for full interactivity
    if (showEditProfileDialog) {
        var name by remember { mutableStateOf(displayName) }
        var handle by remember { mutableStateOf(displayHandle) }
        var email by remember { mutableStateOf(displayEmail) }
        AlertDialog(
            onDismissRequest = { showEditProfileDialog = false },
            title = { Text("Edit Profile", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true)
                    OutlinedTextField(value = handle, onValueChange = { handle = it }, label = { Text("Handle") }, singleLine = true)
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateProfile(name, handle, email)
                    showEditProfileDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditProfileDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showQuotaDialog) {
        var reelsTarget by remember { mutableIntStateOf(prefs.dailyReelQuota) }
        var minutesTarget by remember { mutableIntStateOf(prefs.dailyMinuteQuota) }
        AlertDialog(
            onDismissRequest = { showQuotaDialog = false },
            title = { Text("Modify Daily Quota", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Daily Reel Cap: $reelsTarget reels", style = ReelMeterTextStyles.LabelMono, color = Primary)
                    Slider(
                        value = reelsTarget.toFloat(),
                        onValueChange = { reelsTarget = (it / 10f).roundToInt() * 10 },
                        valueRange = 30f..300f,
                        colors = SliderDefaults.colors(thumbColor = Primary, activeTrackColor = Primary)
                    )
                    Text("Daily Time Cap: ${formatMinutesToHoursMins(minutesTarget)}", style = ReelMeterTextStyles.LabelMono, color = Secondary)
                    Slider(
                        value = minutesTarget.toFloat(),
                        onValueChange = { minutesTarget = (it / 15f).roundToInt() * 15 },
                        valueRange = 30f..240f,
                        colors = SliderDefaults.colors(thumbColor = Secondary, activeTrackColor = Secondary)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdateQuota(reelsTarget, minutesTarget)
                    showQuotaDialog = false
                }) { Text("Update Target") }
            },
            dismissButton = {
                TextButton(onClick = { showQuotaDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showAlertsDialog) {
        val notificationGranted = uiState.permissions.notificationPermissionGranted
        var quietEnabled by remember(prefs.quietHoursEnabled) { mutableStateOf(prefs.quietHoursEnabled) }
        var quietStart by remember(prefs.quietHoursStartHour) { mutableIntStateOf(prefs.quietHoursStartHour) }
        var quietEnd by remember(prefs.quietHoursEndHour) { mutableIntStateOf(prefs.quietHoursEndHour) }

        AlertDialog(
            onDismissRequest = { showAlertsDialog = false },
            title = { Text("Notification Alerts", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Permission Status Banner (handles Granted / Required / Denied gracefully)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = when {
                                    notificationGranted -> "Notification Permission: Active"
                                    prefs.notificationPermissionDenied -> "Notification Permission: Denied"
                                    else -> "Notification Permission: Required"
                                },
                                style = ReelMeterTextStyles.LabelMono,
                                color = if (notificationGranted) Secondary else Tertiary
                            )
                            Text(
                                text = when {
                                    notificationGranted ->
                                        "Local tracking works independently; notifications alert you once per threshold."
                                    prefs.notificationPermissionDenied ->
                                        "Permission was declined. Local Room tracking continues normally. Enable in Android Settings if desired."
                                    else ->
                                        "Allow notifications on Android 13+ for quota alerts and mindful reminders."
                                },
                                style = ReelMeterTextStyles.BodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (!notificationGranted) {
                                if (!prefs.notificationPermissionDenied && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    Button(
                                        onClick = {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = PrimaryContainer,
                                            contentColor = OnPrimaryContainer
                                        ),
                                        modifier = Modifier.fillMaxWidth().testTag("alerts_request_permission_btn")
                                    ) {
                                        Text("Allow Notifications")
                                    }
                                } else {
                                    Button(
                                        onClick = onOpenNotificationSettings,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = SurfaceContainerHigh,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        ),
                                        modifier = Modifier.fillMaxWidth().testTag("alerts_open_settings_btn")
                                    ) {
                                        Text("Open System Notification Settings")
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Notifications", style = ReelMeterTextStyles.BodyMd)
                            Text("Master toggle for alerts & reminders", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = prefs.notificationsEnabled,
                            onCheckedChange = { enabled ->
                                onSetNotificationsEnabled(enabled)
                                if (enabled && !notificationGranted && !prefs.notificationPermissionDenied &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.testTag("alerts_master_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Daily Quota Alerts", style = ReelMeterTextStyles.BodyMd)
                            Text("80% & 100% (${prefs.dailyReelQuota} reels / ${prefs.dailyMinuteQuota}m)", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = prefs.quotaAlertsEnabled,
                            onCheckedChange = { onSetQuotaAlerts(it) },
                            modifier = Modifier.testTag("alerts_quota_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Mindful Reminders", style = ReelMeterTextStyles.BodyMd)
                            Text("Extended session & Sleep-Guard check-ins", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = prefs.mindfulRemindersEnabled,
                            onCheckedChange = { onSetMindfulReminders(it) },
                            modifier = Modifier.testTag("alerts_reminders_switch")
                        )
                    }

                    Text(
                        text = "Reminder Cooldown: ${prefs.reminderCooldownMinutes}m",
                        style = ReelMeterTextStyles.LabelMono,
                        color = Primary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(30, 60, 120).forEach { mins ->
                            val selected = prefs.reminderCooldownMinutes == mins
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) PrimaryContainer else SurfaceContainerHigh,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .clickable(role = Role.Tab) { onSetReminderCooldownMinutes(mins) }
                                    .testTag("alerts_cooldown_${mins}m")
                            ) {
                                Text(
                                    text = "${mins}m",
                                    style = ReelMeterTextStyles.LabelMono,
                                    color = if (selected) OnPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = SurfaceContainerLow)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Quiet Hours", style = ReelMeterTextStyles.BodyMd)
                            Text("Mute alerts (${formatHour24(quietStart)} – ${formatHour24(quietEnd)})", style = ReelMeterTextStyles.BodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = quietEnabled,
                            onCheckedChange = {
                                quietEnabled = it
                                onSetQuietHours(it, quietStart, quietEnd)
                            },
                            modifier = Modifier.testTag("alerts_quiet_hours_switch")
                        )
                    }

                    if (quietEnabled) {
                        Text("Quiet Start: ${formatHour24(quietStart)}", style = ReelMeterTextStyles.BodySm, color = Primary)
                        Slider(
                            value = quietStart.toFloat(),
                            onValueChange = { quietStart = it.roundToInt() },
                            onValueChangeFinished = { onSetQuietHours(quietEnabled, quietStart, quietEnd) },
                            valueRange = 18f..23f
                        )
                        Text("Quiet End: ${formatHour24(quietEnd)}", style = ReelMeterTextStyles.BodySm, color = Secondary)
                        Slider(
                            value = quietEnd.toFloat(),
                            onValueChange = { quietEnd = it.roundToInt() },
                            onValueChangeFinished = { onSetQuietHours(quietEnabled, quietStart, quietEnd) },
                            valueRange = 5f..10f
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = onOpenNotificationChannelSettings,
                            modifier = Modifier.weight(1f).testTag("alerts_channels_btn")
                        ) {
                            Text("Channel Settings")
                        }
                        TextButton(
                            onClick = {
                                showAlertsDialog = false
                                showQuotaDialog = true
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Edit Daily Quota")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAlertsDialog = false }) { Text("Done") }
            }
        )
    }

    if (showBedtimeDialog) {
        var enabled by remember { mutableStateOf(prefs.sleepGuardEnabled) }
        var startHour by remember { mutableIntStateOf(prefs.sleepGuardStartHour) }
        AlertDialog(
            onDismissRequest = { showBedtimeDialog = false },
            title = { Text("Bedtime Wind-Down Shield", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Enable Sleep-Guard", style = ReelMeterTextStyles.BodyMd)
                        Switch(checked = enabled, onCheckedChange = { enabled = it })
                    }
                    Text("Start time: ${formatHour24(startHour)}", style = ReelMeterTextStyles.LabelMono, color = Primary)
                    Slider(
                        value = startHour.toFloat(),
                        onValueChange = { startHour = it.roundToInt() },
                        valueRange = 19f..23f
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onToggleSleepGuard(enabled, startHour, 7)
                    showBedtimeDialog = false
                }) { Text("Save Schedule") }
            },
            dismissButton = {
                TextButton(onClick = { showBedtimeDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showThemeDialog) {
        val options = listOf("Obsidian Dark (System Default)", "Pure AMOLED Black", "Deep Indigo Contrast")
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Appearance & Theme", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    options.forEach { option ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (prefs.themeMode == option) SurfaceContainerHigh else SurfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clickable(role = Role.RadioButton) {
                                    onSetThemeMode(option)
                                    showThemeDialog = false
                                }
                        ) {
                            Text(option, style = ReelMeterTextStyles.BodyMd, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("Close") }
            }
        )
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text("Export Local Telemetry", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Text(
                    "Choose a format to export your 7-day telemetry and circadian breakdown using the Android Share sheet.",
                    style = ReelMeterTextStyles.BodyMd
                )
            },
            confirmButton = {
                Button(onClick = {
                    showExportDialog = false
                    onExportData("JSON")
                }) { Text("Export JSON") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExportDialog = false
                    onExportData("CSV")
                }) { Text("Export CSV") }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("100% On-Device Privacy", style = ReelMeterTextStyles.HeadlineMd) },
            text = {
                Text(
                    "ReelMeter reads foreground usage intervals locally via Android UsageStatsManager and stores all metrics exclusively in your device's encrypted app sandbox. No video frames, account credentials, or personal telemetry ever leave your device.",
                    style = ReelMeterTextStyles.BodyMd
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Got it") }
            }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            title = { Text("Reset Local Telemetry?", style = ReelMeterTextStyles.HeadlineMd, color = Error) },
            text = {
                Text(
                    "This clears your customized quotas, profile changes, and session logs from local Room & DataStore storage.",
                    style = ReelMeterTextStyles.BodyMd
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Error, contentColor = MaterialTheme.colorScheme.onError),
                    onClick = {
                        onClearLocalData()
                        showResetConfirmDialog = false
                    }
                ) { Text("Reset Data") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsGroupHeader(title: String) {
    Text(
        text = title,
        style = ReelMeterTextStyles.LabelCaps,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun SettingsHairlineDivider() {
    HorizontalDivider(
        color = SurfaceContainerLow,
        thickness = 1.dp,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color = SurfaceContainerHigh,
    title: String,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    subtitle: String,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leadingSubtitleIcon: ImageVector? = null,
    trailingIcon: ImageVector = Icons.Filled.ChevronRight,
    trailingTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(16.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(title, style = ReelMeterTextStyles.HeadlineSm, color = titleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (leadingSubtitleIcon != null) {
                        Icon(leadingSubtitleIcon, contentDescription = null, tint = subtitleColor, modifier = Modifier.size(14.dp))
                    }
                    Text(subtitle, style = ReelMeterTextStyles.BodySm, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Icon(trailingIcon, contentDescription = null, tint = trailingTint, modifier = Modifier.size(20.dp))
    }
}
