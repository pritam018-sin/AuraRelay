package com.aura.relay.ui.screens

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FilterAlt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.aura.relay.data.PeerLinkState
import com.aura.relay.data.ReadinessEvaluator
import com.aura.relay.sms.OtpFilterEngine
import com.aura.relay.sms.SimSlotInfo
import com.aura.relay.ui.MainUiState
import com.aura.relay.ui.components.AuraGlassCard
import com.aura.relay.ui.components.CloudErrorBanner
import com.aura.relay.ui.components.SectionIconTitle
import com.aura.relay.ui.components.SetupReadinessGateCard
import com.aura.relay.ui.components.StatusPill
import com.aura.relay.ui.theme.AuraRelayTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpareCockpitScreen(
    uiState: MainUiState,
    onToggleRelay: (Boolean) -> Unit,
    onSelectSim: (SimSlotInfo) -> Unit,
    onRefreshPermissions: () -> Unit,
    onForceReconnect: () -> Unit,
    onOpenKeyPairing: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenAutostartSettings: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onToggleFilter: (Boolean, String) -> Unit,
    onTestFilter: (String) -> OtpFilterEngine.FilterEvaluation,
    onClearDiagnostics: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    var showRestrictedDialog by remember { mutableStateOf(false) }
    var smsPromptStartedAt by remember { mutableLongStateOf(0L) }

    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val smsGranted = results[Manifest.permission.RECEIVE_SMS] == true &&
            results[Manifest.permission.READ_SMS] == true
        onRefreshPermissions()
        if (!smsGranted) {
            val elapsed = System.currentTimeMillis() - smsPromptStartedAt
            val canAskAgain = activity?.let {
                ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.RECEIVE_SMS)
            } ?: false
            if (elapsed < 450L || !canAskAgain) {
                showRestrictedDialog = true
            }
        }
    }

    val nonSmsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
        if (!uiState.permissions.hasReceiveSms || !uiState.permissions.hasReadSms) {
            smsPromptStartedAt = System.currentTimeMillis()
            smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
        }
    }

    val requestMissingPermissions = {
        val nonSmsMissing = mutableListOf<String>()
        if (!uiState.permissions.hasPhoneState) {
            nonSmsMissing.add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nonSmsMissing.add(Manifest.permission.READ_PHONE_NUMBERS)
            }
        }
        if (!uiState.permissions.hasNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            nonSmsMissing.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (nonSmsMissing.isNotEmpty()) {
            nonSmsLauncher.launch(nonSmsMissing.toTypedArray())
        } else if (!uiState.permissions.hasReceiveSms || !uiState.permissions.hasReadSms) {
            smsPromptStartedAt = System.currentTimeMillis()
            smsLauncher.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
        } else {
            onRefreshPermissions()
        }
    }

    if (showRestrictedDialog) {
        AlertDialog(
            onDismissRequest = { showRestrictedDialog = false },
            containerColor = AuraRelayTokens.SurfaceElevated,
            titleContentColor = AuraRelayTokens.TextPrimary,
            textContentColor = AuraRelayTokens.TextSecondary,
            icon = {
                Icon(Icons.Rounded.SettingsApplications, contentDescription = null, tint = AuraRelayTokens.AccentAmber, modifier = Modifier.size(30.dp))
            },
            title = { Text("Restricted Settings") },
            text = {
                Text(
                    "1. Open App Info\n2. Top-right (⋮) → Allow restricted settings\n3. Permissions → SMS → Allow",
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRestrictedDialog = false
                        onOpenAppSettings()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuraRelayTokens.AccentAmber,
                        contentColor = AuraRelayTokens.BgObsidian
                    )
                ) {
                    Text("Open App Info", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestrictedDialog = false }) {
                    Text("Close", color = AuraRelayTokens.TextSecondary)
                }
            }
        )
    }

    var sampleSms by remember { mutableStateOf("Your OTP is 482910") }
    var filterPreview by remember { mutableStateOf<OtpFilterEngine.FilterEvaluation?>(null) }

    val pulseTransition = rememberInfiniteTransition(label = "armedPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scale"
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < 360.dp
        val hPad = if (compact) 14.dp else 20.dp

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(AuraRelayTokens.BgObsidian)
                .padding(horizontal = hPad),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!uiState.cloudError.isNullOrBlank()) {
                item {
                    CloudErrorBanner(
                        errorText = uiState.cloudError,
                        onRetry = onForceReconnect
                    )
                }
            }

            if (!uiState.readiness.isReady) {
                item {
                    SetupReadinessGateCard(
                        readiness = uiState.readiness,
                        onRefreshSync = onForceReconnect,
                        onCheckClick = { checkId ->
                            when (checkId) {
                                "key", "match" -> onOpenKeyPairing()
                                "perms" -> requestMissingPermissions()
                                else -> onForceReconnect()
                            }
                        }
                    )
                }
            } else {
                item {
                    val main = uiState.mainHealth
                    AuraGlassCard(borderColor = AuraRelayTokens.AccentEmerald.copy(alpha = 0.5f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(38.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .scale(pulseScale)
                                            .clip(CircleShape)
                                            .background(AuraRelayTokens.AccentEmerald.copy(alpha = 0.22f))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(AuraRelayTokens.AccentEmerald)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text("CONNECTED", style = MaterialTheme.typography.headlineSmall, color = AuraRelayTokens.AccentEmerald, maxLines = 1)
                                        StatusPill(text = if (uiState.socketConnected) "WS LIVE" else "KEY OK", color = AuraRelayTokens.AccentCyan)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = AuraRelayTokens.AccentViolet, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(main?.deviceName ?: "Receiver", color = AuraRelayTokens.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = AuraRelayTokens.AccentEmerald, modifier = Modifier.size(14.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(uiState.networkStatus, color = AuraRelayTokens.TextSecondary, fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }

                            Switch(
                                checked = uiState.relayEnabled,
                                onCheckedChange = onToggleRelay,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = AuraRelayTokens.BgObsidian,
                                    checkedTrackColor = AuraRelayTokens.AccentEmerald
                                )
                            )
                        }
                    }
                }
            }

            if (!uiState.readiness.isReady) {
                item {
                    val main = uiState.mainHealth
                    val linkColor = when (uiState.readiness.mainState) {
                        PeerLinkState.CONNECTED -> AuraRelayTokens.AccentEmerald
                        PeerLinkState.STALE -> AuraRelayTokens.AccentAmber
                        PeerLinkState.OFFLINE -> AuraRelayTokens.AccentRose
                    }
                    AuraGlassCard(borderColor = linkColor.copy(alpha = 0.45f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = linkColor, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        main?.deviceName ?: "Receiver",
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (main != null) {
                                        Text(
                                            ReadinessEvaluator.formatAge(main.lastHeartbeatMs, uiState.nowMs),
                                            color = AuraRelayTokens.TextSecondary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            Switch(
                                checked = uiState.relayEnabled,
                                onCheckedChange = onToggleRelay,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = AuraRelayTokens.BgObsidian,
                                    checkedTrackColor = AuraRelayTokens.AccentEmerald
                                )
                            )
                        }
                    }
                }
            }

            // Target SIM Selector
            item {
                AuraGlassCard {
                    SectionIconTitle(
                        icon = Icons.Rounded.SimCard,
                        title = "Target SIM",
                        trailing = { StatusPill(text = "SUB-ID", color = AuraRelayTokens.AccentCyan) }
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    if (uiState.sims.isEmpty()) {
                        StatusPill(text = "GRANT PHONE PERMISSION", color = AuraRelayTokens.AccentAmber)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            uiState.sims.forEach { sim ->
                                val selected = sim.subscriptionId == uiState.targetSubscriptionId
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onSelectSim(sim) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) AuraRelayTokens.AccentCyan.copy(alpha = 0.1f)
                                    else AuraRelayTokens.SurfaceElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) AuraRelayTokens.AccentCyan else AuraRelayTokens.BorderSubtle
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(end = 8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.SimCard,
                                                contentDescription = null,
                                                tint = if (selected) AuraRelayTokens.AccentCyan else AuraRelayTokens.TextMuted
                                            )
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column {
                                                Text(
                                                    sim.label,
                                                    color = AuraRelayTokens.TextPrimary,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 14.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    "${sim.phoneNumberMasked} • #${sim.subscriptionId}",
                                                    color = AuraRelayTokens.TextSecondary,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (selected) {
                                            StatusPill(text = "ACTIVE", color = AuraRelayTokens.AccentEmerald)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Permissions Checklist
            item {
                AuraGlassCard {
                    SectionIconTitle(
                        icon = Icons.Rounded.Shield,
                        title = "Permissions",
                        tint = AuraRelayTokens.AccentEmerald
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    ChecklistRow(Icons.Rounded.Sms, "SMS", uiState.permissions.hasReceiveSms && uiState.permissions.hasReadSms)
                    ChecklistRow(Icons.Rounded.PhoneAndroid, "Phone State", uiState.permissions.hasPhoneState)
                    ChecklistRow(Icons.Rounded.Notifications, "Notifications", uiState.permissions.hasNotifications)
                    ChecklistRow(Icons.Rounded.BatteryChargingFull, "Battery Unrestricted", uiState.permissions.isBatteryUnrestricted)

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = requestMissingPermissions,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuraRelayTokens.AccentCyan,
                                contentColor = AuraRelayTokens.BgObsidian
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Grant", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = onRequestBatteryUnrestricted,
                            border = BorderStroke(1.dp, AuraRelayTokens.BorderSubtle),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp), tint = AuraRelayTokens.TextPrimary)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Battery", color = AuraRelayTokens.TextPrimary, fontSize = 12.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenAutostartSettings,
                            border = BorderStroke(1.dp, AuraRelayTokens.AccentEmerald.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(16.dp), tint = AuraRelayTokens.AccentEmerald)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Autostart", color = AuraRelayTokens.AccentEmerald, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onOpenAppSettings,
                            border = BorderStroke(1.dp, AuraRelayTokens.AccentAmber.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.SettingsApplications, contentDescription = null, modifier = Modifier.size(16.dp), tint = AuraRelayTokens.AccentAmber)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("App Info", color = AuraRelayTokens.AccentAmber, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Unattended 24x7 setup: enable Autostart + Battery No restrictions so Spare keeps relaying far away.",
                        color = AuraRelayTokens.TextMuted,
                        fontSize = 11.sp
                    )
                }
            }

            // OTP Filter
            item {
                AuraGlassCard {
                    SectionIconTitle(
                        icon = Icons.Rounded.FilterAlt,
                        title = "OTP Filter",
                        trailing = {
                            Switch(
                                checked = uiState.keywordFilterEnabled,
                                onCheckedChange = { onToggleFilter(it, uiState.customKeywordsCsv) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = AuraRelayTokens.BgObsidian,
                                    checkedTrackColor = AuraRelayTokens.AccentCyan
                                )
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = sampleSms,
                        onValueChange = { sampleSms = it },
                        label = { Text("Sample SMS", maxLines = 1) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AuraRelayTokens.AccentCyan,
                            unfocusedBorderColor = AuraRelayTokens.BorderSubtle,
                            focusedTextColor = AuraRelayTokens.TextPrimary,
                            unfocusedTextColor = AuraRelayTokens.TextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { filterPreview = onTestFilter(sampleSms) },
                            border = BorderStroke(1.dp, AuraRelayTokens.BorderSubtle),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp), tint = AuraRelayTokens.AccentCyan)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Test", color = AuraRelayTokens.AccentCyan, fontSize = 12.sp, maxLines = 1)
                        }
                        filterPreview?.let { res ->
                            StatusPill(
                                text = if (res.shouldForward) "PASS: ${res.extractedOtp ?: "YES"}" else "BLOCKED",
                                color = if (res.shouldForward) AuraRelayTokens.AccentEmerald else AuraRelayTokens.AccentRose
                            )
                        }
                    }
                }
            }

            // Activity Logs
            item {
                SectionIconTitle(
                    icon = Icons.Rounded.History,
                    title = "Activity",
                    tint = AuraRelayTokens.TextSecondary,
                    trailing = {
                        if (uiState.diagnostics.isNotEmpty()) {
                            IconButton(onClick = onClearDiagnostics) {
                                Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear", tint = AuraRelayTokens.TextMuted)
                            }
                        }
                    }
                )
            }

            if (uiState.diagnostics.isEmpty()) {
                item {
                    AuraGlassCard {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Inbox, contentDescription = null, tint = AuraRelayTokens.TextMuted, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Empty", style = MaterialTheme.typography.bodyMedium, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                items(uiState.diagnostics.take(10)) { log ->
                    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
                    AuraGlassCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            ) {
                                Text(
                                    log.event,
                                    color = if (log.success) AuraRelayTokens.TextPrimary else AuraRelayTokens.AccentRose,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    log.detail,
                                    color = AuraRelayTokens.TextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                fmt.format(Date(log.timestampMs)),
                                fontFamily = FontFamily.Monospace,
                                color = AuraRelayTokens.TextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ChecklistRow(icon: ImageVector, label: String, ok: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = AuraRelayTokens.TextSecondary, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = label,
                color = if (ok) AuraRelayTokens.TextPrimary else AuraRelayTokens.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
            contentDescription = null,
            tint = if (ok) AuraRelayTokens.AccentEmerald else AuraRelayTokens.AccentAmber,
            modifier = Modifier.size(18.dp)
        )
    }
}
