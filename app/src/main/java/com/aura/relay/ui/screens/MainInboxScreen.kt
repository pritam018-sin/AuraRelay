package com.aura.relay.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.relay.data.DecryptedOtpItem
import com.aura.relay.data.PeerLinkState
import com.aura.relay.data.ReadinessEvaluator
import com.aura.relay.ui.MainUiState
import com.aura.relay.ui.components.AuraGlassCard
import com.aura.relay.ui.components.CloudErrorBanner
import com.aura.relay.ui.components.SectionIconTitle
import com.aura.relay.ui.components.SetupReadinessGateCard
import com.aura.relay.ui.components.StatusPill
import com.aura.relay.ui.theme.AuraRelayTokens
import kotlinx.coroutines.delay

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainInboxScreen(
    uiState: MainUiState,
    onCopyOtp: (String, String?) -> Unit,
    onBurnOtp: (String) -> Unit,
    onPurgeAll: () -> Unit,
    onPingSpare: () -> Unit,
    onForceReconnect: () -> Unit,
    onOpenKeyPairing: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit
) {
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { onRefreshPermissions() }

    val activeOtps = remember(uiState.activeOtps, uiState.nowMs) {
        uiState.activeOtps
            .filter { it.expireAtMs > uiState.nowMs }
            .sortedByDescending { it.receivedAtMs }
    }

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

            if (!uiState.permissions.hasNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                item {
                    AuraGlassCard(borderColor = AuraRelayTokens.AccentAmber.copy(alpha = 0.5f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = AuraRelayTokens.AccentAmber, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Alerts", color = AuraRelayTokens.AccentAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Button(
                                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                colors = ButtonDefaults.buttonColors(containerColor = AuraRelayTokens.AccentAmber, contentColor = AuraRelayTokens.BgObsidian),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Enable", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            if (!uiState.permissions.isBatteryUnrestricted) {
                item {
                    AuraGlassCard(borderColor = AuraRelayTokens.AccentCyan.copy(alpha = 0.45f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Unrestricted", color = AuraRelayTokens.AccentCyan, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = onRequestBatteryUnrestricted,
                                border = BorderStroke(1.dp, AuraRelayTokens.AccentCyan.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text("Allow", color = AuraRelayTokens.AccentCyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            val spare = uiState.spareHealth
            if (spare != null) {
                item {
                    val linkColor = when (uiState.readiness.spareState) {
                        PeerLinkState.CONNECTED -> AuraRelayTokens.AccentEmerald
                        PeerLinkState.STALE -> AuraRelayTokens.AccentAmber
                        PeerLinkState.OFFLINE -> AuraRelayTokens.AccentRose
                    }
                    val linkLabel = when (uiState.readiness.spareState) {
                        PeerLinkState.CONNECTED -> "CONNECTED"
                        PeerLinkState.STALE -> "STANDBY"
                        PeerLinkState.OFFLINE -> "OFFLINE"
                    }
                    val ageText = ReadinessEvaluator.formatAge(spare.lastHeartbeatMs, uiState.nowMs)

                    AuraGlassCard(borderColor = linkColor.copy(alpha = 0.55f)) {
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
                                Icon(
                                    imageVector = if (uiState.readiness.spareState == PeerLinkState.CONNECTED) Icons.Rounded.CheckCircle else Icons.Rounded.Sync,
                                    contentDescription = null,
                                    tint = linkColor,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(linkLabel, style = MaterialTheme.typography.titleMedium, color = linkColor, maxLines = 1)
                                        StatusPill(text = ageText, color = AuraRelayTokens.AccentCyan)
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.CellTower, contentDescription = null, tint = AuraRelayTokens.TextSecondary, modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(3.dp))
                                            Text(spare.deviceName, color = AuraRelayTokens.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (spare.simLabel.isNotBlank()) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.SimCard, contentDescription = null, tint = AuraRelayTokens.AccentViolet, modifier = Modifier.size(13.dp))
                                                Spacer(modifier = Modifier.width(3.dp))
                                                Text(spare.simLabel, color = AuraRelayTokens.TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }

                            if (spare.batteryPct >= 0) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.BatteryStd,
                                        contentDescription = null,
                                        tint = if (spare.batteryPct > 20) AuraRelayTokens.AccentEmerald else AuraRelayTokens.AccentAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "${spare.batteryPct}%",
                                        fontFamily = FontFamily.Monospace,
                                        color = AuraRelayTokens.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FlowRow(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Wifi, contentDescription = null, tint = linkColor, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(spare.networkType, color = AuraRelayTokens.TextSecondary, fontSize = 12.sp, maxLines = 1)
                                }
                                StatusPill(
                                    text = if (uiState.socketConnected) "WS LIVE" else "STREAM",
                                    color = if (uiState.socketConnected) AuraRelayTokens.AccentEmerald else AuraRelayTokens.AccentAmber
                                )
                            }

                            OutlinedButton(
                                onClick = onPingSpare,
                                enabled = !uiState.pingState.isPending,
                                border = BorderStroke(1.dp, AuraRelayTokens.AccentCyan.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                if (uiState.pingState.isPending) {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AuraRelayTokens.AccentCyan)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Pinging", color = AuraRelayTokens.AccentCyan, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                } else {
                                    Icon(Icons.Rounded.Sensors, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(5.dp))
                                    val label = when {
                                        uiState.pingState.latencyMs != null -> "${uiState.pingState.latencyMs}ms"
                                        uiState.pingState.timedOut -> "Timeout"
                                        else -> "Ping"
                                    }
                                    Text(label, color = AuraRelayTokens.AccentCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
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
                                "notif" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                else -> onForceReconnect()
                            }
                        }
                    )
                }
            }

            if (uiState.readiness.isReady || activeOtps.isNotEmpty()) {
                item {
                    SectionIconTitle(
                        icon = Icons.Rounded.MarkEmailRead,
                        title = "Inbox",
                        trailing = {
                            if (activeOtps.isNotEmpty()) {
                                IconButton(onClick = onPurgeAll) {
                                    Icon(Icons.Rounded.DeleteForever, contentDescription = "Purge", tint = AuraRelayTokens.AccentRose, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    )
                }

                if (activeOtps.isEmpty()) {
                    item {
                        AuraGlassCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = AuraRelayTokens.AccentCyan,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text("Ready • Awaiting OTP", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    items(activeOtps, key = { it.docId }) { item ->
                        OtpCardItem(
                            item = item,
                            compactWidth = compact,
                            ttlTotalMs = uiState.ttlMinutes * 60_000L,
                            onCopy = { code -> onCopyOtp(code, item.docId) },
                            onBurn = { onBurnOtp(item.docId) }
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun OtpCardItem(
    item: DecryptedOtpItem,
    compactWidth: Boolean,
    ttlTotalMs: Long,
    onCopy: (String) -> Unit,
    onBurn: () -> Unit
) {
    // Per-card local ticker keeps per-second countdown smooth without recomposing the entire screen
    var remainingMs by remember(item.docId, item.expireAtMs) {
        mutableLongStateOf((item.expireAtMs - System.currentTimeMillis()).coerceAtLeast(0L))
    }
    LaunchedEffect(item.docId, item.expireAtMs) {
        while (remainingMs > 0L) {
            delay(1_000L)
            remainingMs = (item.expireAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        }
    }

    val mins = (remainingMs / 1000L) / 60L
    val secs = (remainingMs / 1000L) % 60L
    val countdownText = String.format("%02d:%02d", mins, secs)
    val progress = (remainingMs.toFloat() / ttlTotalMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    val timerColor = when {
        item.decryptionError != null -> AuraRelayTokens.AccentRose
        remainingMs < 120_000L -> AuraRelayTokens.AccentAmber
        else -> AuraRelayTokens.AccentEmerald
    }

    AuraGlassCard(
        borderColor = if (item.decryptionError != null) AuraRelayTokens.AccentRose.copy(alpha = 0.5f)
        else AuraRelayTokens.AccentCyan.copy(alpha = 0.35f),
        backgroundColor = AuraRelayTokens.SurfaceElevated
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.sender,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(text = item.simLabel, color = AuraRelayTokens.AccentViolet)
            }
            Text(
                text = countdownText,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = timerColor,
                fontSize = 13.sp,
                maxLines = 1,
                softWrap = false
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (!item.extractedOtp.isNullOrBlank()) {
            val otpFontSize = when {
                item.extractedOtp.length >= 8 -> 22.sp
                compactWidth -> 26.sp
                else -> 32.sp
            }
            val otpSpacing = if (item.extractedOtp.length >= 8 || compactWidth) 2.sp else 3.5.sp

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AuraRelayTokens.BgObsidian)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.extractedOtp,
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontSize = otpFontSize,
                            letterSpacing = otpSpacing
                        ),
                        color = AuraRelayTokens.AccentCyan,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp)
                    )
                    Button(
                        onClick = { onCopy(item.extractedOtp) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuraRelayTokens.AccentCyan,
                            contentColor = AuraRelayTokens.BgObsidian
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Copy", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        Text(
            text = item.body,
            style = MaterialTheme.typography.bodyMedium,
            color = AuraRelayTokens.TextSecondary,
            fontSize = 13.sp
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinearProgressIndicator(
                progress = { progress },
                color = timerColor,
                trackColor = AuraRelayTokens.BorderSubtle,
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Spacer(modifier = Modifier.width(10.dp))
            IconButton(onClick = onBurn, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.LocalFireDepartment, contentDescription = "Burn", tint = AuraRelayTokens.AccentRose, modifier = Modifier.size(18.dp))
            }
        }
    }
}
