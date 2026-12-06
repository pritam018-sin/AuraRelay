package com.aura.relay.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.relay.BuildConfig
import com.aura.relay.crypto.AesGcmCrypto
import com.aura.relay.ui.MainUiState
import com.aura.relay.ui.components.AuraGlassCard
import com.aura.relay.ui.components.SectionIconTitle
import com.aura.relay.ui.components.StatusPill
import com.aura.relay.ui.theme.AuraRelayTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: MainUiState,
    onOpenKeyPairing: () -> Unit,
    onUpdateFilter: (Boolean, String) -> Unit,
    onUpdateSecurity: (Int, Boolean, Boolean) -> Unit,
    onUpdateRelayServers: (String, String) -> Unit,
    onResetPairing: () -> Unit,
    onBack: () -> Unit
) {
    var keywordsText by remember(uiState.customKeywordsCsv) { mutableStateOf(uiState.customKeywordsCsv) }
    var serverText by remember(uiState.ntfyServerUrl) { mutableStateOf(uiState.ntfyServerUrl) }
    var backupServerText by remember(uiState.backupNtfyServerUrl) { mutableStateOf(uiState.backupNtfyServerUrl) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < 360.dp
        val hPad = if (compact) 14.dp else 20.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AuraRelayTokens.BgObsidian)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = hPad, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = AuraRelayTokens.TextPrimary)
                }
                Icon(Icons.Rounded.Settings, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Settings", style = MaterialTheme.typography.headlineSmall, maxLines = 1)
            }

            // Device Role
            AuraGlassCard {
                SectionIconTitle(
                    icon = if (BuildConfig.IS_SPARE_VARIANT) Icons.Rounded.CellTower else Icons.Rounded.NotificationsActive,
                    title = "Role",
                    trailing = {
                        StatusPill(
                            text = if (BuildConfig.IS_SPARE_VARIANT) "SENDER" else "RECEIVER",
                            color = if (BuildConfig.IS_SPARE_VARIANT) AuraRelayTokens.AccentEmerald else AuraRelayTokens.AccentViolet
                        )
                    }
                )
            }

            // Auto-Delete TTL & Security Toggles
            AuraGlassCard {
                SectionIconTitle(icon = Icons.Rounded.Timer, title = "Auto-Delete")
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(5, 10, 15).forEach { mins ->
                        FilterChip(
                            selected = uiState.ttlMinutes == mins,
                            onClick = { onUpdateSecurity(mins, uiState.burnAfterCopy, uiState.biometricLockEnabled) },
                            label = { Text("${mins}m", maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AuraRelayTokens.AccentCyan,
                                selectedLabelColor = AuraRelayTokens.BgObsidian
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                SettingToggleRow(
                    icon = Icons.Rounded.LocalFireDepartment,
                    title = "Burn After Copy",
                    checked = uiState.burnAfterCopy,
                    onCheckedChange = { onUpdateSecurity(uiState.ttlMinutes, it, uiState.biometricLockEnabled) }
                )
                Spacer(modifier = Modifier.height(8.dp))
                SettingToggleRow(
                    icon = Icons.Rounded.Fingerprint,
                    title = "Biometric Lock",
                    checked = uiState.biometricLockEnabled,
                    onCheckedChange = { onUpdateSecurity(uiState.ttlMinutes, uiState.burnAfterCopy, it) }
                )
            }

            // Keywords
            AuraGlassCard {
                SectionIconTitle(icon = Icons.Rounded.Tune, title = "Keywords")
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = keywordsText,
                    onValueChange = { keywordsText = it },
                    label = { Text("Keywords", maxLines = 1) },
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
                OutlinedButton(
                    onClick = { onUpdateFilter(uiState.keywordFilterEnabled, keywordsText) },
                    border = BorderStroke(1.dp, AuraRelayTokens.AccentCyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save", color = AuraRelayTokens.AccentCyan, maxLines = 1)
                }
            }

            // ntfy Relay Server & Pairing Vault
            AuraGlassCard {
                SectionIconTitle(
                    icon = Icons.Rounded.Hub,
                    title = "Relay & Vault",
                    trailing = {
                        Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = AuraRelayTokens.AccentEmerald, modifier = Modifier.size(18.dp))
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = serverText,
                    onValueChange = { serverText = it },
                    label = { Text("Relay Server (Default: ntfy.sh)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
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
                OutlinedTextField(
                    value = backupServerText,
                    onValueChange = { backupServerText = it },
                    label = { Text("Backup Relay Server (Optional failover)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AuraRelayTokens.AccentCyan,
                        unfocusedBorderColor = AuraRelayTokens.BorderSubtle,
                        focusedTextColor = AuraRelayTokens.TextPrimary,
                        unfocusedTextColor = AuraRelayTokens.TextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "If primary hits quota/carrier blocks, Spare & Main automatically fall back to backup.",
                    color = AuraRelayTokens.TextMuted,
                    fontSize = 11.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onUpdateRelayServers(serverText, backupServerText) },
                        border = BorderStroke(1.dp, AuraRelayTokens.AccentCyan.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Hosts", color = AuraRelayTokens.AccentCyan, maxLines = 1)
                    }
                    if (serverText.trim().trimEnd('/') != AesGcmCrypto.DEFAULT_NTFY_SERVER || backupServerText.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                serverText = AesGcmCrypto.DEFAULT_NTFY_SERVER
                                backupServerText = ""
                                onUpdateRelayServers(AesGcmCrypto.DEFAULT_NTFY_SERVER, "")
                            },
                            border = BorderStroke(1.dp, AuraRelayTokens.BorderSubtle),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Default", color = AuraRelayTokens.TextSecondary, maxLines = 1)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onOpenKeyPairing,
                    border = BorderStroke(1.dp, AuraRelayTokens.BorderSubtle),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        "Key Vault (${uiState.keyFingerprint.ifBlank { "Empty" }})",
                        color = AuraRelayTokens.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onResetPairing,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuraRelayTokens.AccentRose.copy(alpha = 0.2f),
                        contentColor = AuraRelayTokens.AccentRose
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Reset Pairing", fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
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
            Icon(icon, contentDescription = null, tint = AuraRelayTokens.TextSecondary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                title,
                color = AuraRelayTokens.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AuraRelayTokens.BgObsidian,
                checkedTrackColor = AuraRelayTokens.AccentCyan
            )
        )
    }
}
