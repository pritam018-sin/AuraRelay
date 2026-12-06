package com.aura.relay.ui.screens

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.aura.relay.BuildConfig
import com.aura.relay.crypto.AesGcmCrypto
import com.aura.relay.ui.MainUiState
import com.aura.relay.ui.components.AuraGlassCard
import com.aura.relay.ui.components.CloudErrorBanner
import com.aura.relay.ui.components.QrCodeCard
import com.aura.relay.ui.components.SectionIconTitle
import com.aura.relay.ui.components.StatusPill
import com.aura.relay.ui.theme.AuraRelayTokens
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeyPairingScreen(
    uiState: MainUiState,
    onGenerateNewKey: suspend () -> String,
    onVerifyAndPair: suspend (String) -> Result<Unit>,
    onForceReconnect: () -> Unit,
    onDone: () -> Unit,
    canGoBack: Boolean
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var manualInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val verifyInput: (String) -> Unit = { raw ->
        scope.launch {
            busy = true
            statusMessage = null
            val res = onVerifyAndPair(raw)
            busy = false
            res.fold(
                onSuccess = {
                    manualInput = ""
                    statusMessage = "Connected & Verified"
                    isError = false
                },
                onFailure = { err ->
                    statusMessage = err.message ?: "Verification failed"
                    isError = true
                }
            )
        }
    }

    val generateAsync: () -> Unit = {
        scope.launch {
            busy = true
            val next = onGenerateNewKey()
            busy = false
            statusMessage = "New code: $next"
            isError = false
        }
    }

    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents ?: return@rememberLauncherForActivityResult
        verifyInput(contents)
    }

    val launchQr = {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Scan Sender QR")
            setBeepEnabled(false)
            setOrientationLocked(true)
        }
        qrScanner.launch(options)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchQr()
        } else {
            statusMessage = "Camera permission required"
            isError = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = maxWidth < 360.dp
        val shortHeight = maxHeight < 640.dp
        val hPad = if (compact) 14.dp else 20.dp
        val qrSize = if (compact || shortHeight) 146.dp else 180.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AuraRelayTokens.BgObsidian)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = hPad, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canGoBack) {
                        IconButton(onClick = onDone) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = AuraRelayTokens.TextPrimary
                            )
                        }
                    }
                    Icon(Icons.Rounded.Key, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (BuildConfig.IS_SPARE_VARIANT) "Sender Pairing" else "Pair Receiver",
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onForceReconnect, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = AuraRelayTokens.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }

            FlowRow(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.Hub, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(14.dp))
                StatusPill(
                    text = uiState.ntfyServerUrl.removePrefix("https://").removePrefix("http://"),
                    color = AuraRelayTokens.AccentCyan
                )
                if (uiState.backupNtfyServerUrl.isNotBlank()) {
                    StatusPill(
                        text = "+ BACKUP",
                        color = AuraRelayTokens.AccentViolet
                    )
                }
                StatusPill(
                    text = if (uiState.socketConnected) "WS LIVE" else "RELAY",
                    color = if (uiState.socketConnected) AuraRelayTokens.AccentEmerald else AuraRelayTokens.TextSecondary
                )
            }

            if (!uiState.cloudError.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                CloudErrorBanner(errorText = uiState.cloudError, onRetry = onForceReconnect)
            }

            if (!statusMessage.isNullOrBlank() && isError) {
                Spacer(modifier = Modifier.height(12.dp))
                AuraGlassCard(
                    borderColor = AuraRelayTokens.AccentRose.copy(alpha = 0.6f),
                    backgroundColor = AuraRelayTokens.AccentRose.copy(alpha = 0.1f)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = AuraRelayTokens.AccentRose, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(statusMessage!!, color = AuraRelayTokens.AccentRose, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (BuildConfig.IS_SPARE_VARIANT) {
                val displayCode = uiState.formattedPairingCode.ifBlank { uiState.pairingCode.ifBlank { uiState.keyFingerprint } }
                val qrData = AesGcmCrypto.toQrUri(
                    pairingCodeOrKey = uiState.pairingCode.ifBlank { uiState.activeSecretKeyPreview },
                    serverUrl = uiState.ntfyServerUrl,
                    backupServerUrl = uiState.backupNtfyServerUrl.ifBlank { null }
                )

                AuraGlassCard(
                    borderColor = if (uiState.hasSecretKey) AuraRelayTokens.AccentEmerald.copy(alpha = 0.5f)
                    else AuraRelayTokens.AccentAmber.copy(alpha = 0.5f)
                ) {
                    SectionIconTitle(
                        icon = Icons.Rounded.VerifiedUser,
                        title = "Pairing Code",
                        tint = AuraRelayTokens.AccentEmerald,
                        trailing = {
                            StatusPill(
                                text = when {
                                    uiState.readiness.keysMatch -> "RECEIVER LINKED"
                                    uiState.selfBeaconSynced && uiState.socketConnected -> "RELAY READY"
                                    uiState.selfBeaconSynced -> "SYNCED"
                                    else -> "CONNECTING"
                                },
                                color = when {
                                    uiState.readiness.keysMatch -> AuraRelayTokens.AccentEmerald
                                    uiState.selfBeaconSynced -> AuraRelayTokens.AccentCyan
                                    else -> AuraRelayTokens.AccentAmber
                                }
                            )
                        }
                    )

                    if (uiState.hasSecretKey && displayCode.isNotBlank()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            QrCodeCard(data = qrData, displaySize = qrSize)
                        }
                        Spacer(modifier = Modifier.height(14.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(AuraRelayTokens.BgObsidian)
                                .padding(vertical = 11.dp, horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = displayCode,
                                fontSize = if (compact) 21.sp else 26.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = AuraRelayTokens.AccentCyan,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(displayCode))
                                    statusMessage = "Copied $displayCode"
                                    isError = false
                                },
                                border = BorderStroke(1.dp, AuraRelayTokens.BorderSubtle),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp), tint = AuraRelayTokens.TextPrimary)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy", color = AuraRelayTokens.TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                            OutlinedButton(
                                onClick = generateAsync,
                                enabled = !busy,
                                border = BorderStroke(1.dp, AuraRelayTokens.AccentCyan.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp), tint = AuraRelayTokens.AccentCyan)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("New Code", color = AuraRelayTokens.AccentCyan, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(
                            onClick = generateAsync,
                            enabled = !busy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuraRelayTokens.AccentCyan,
                                contentColor = AuraRelayTokens.BgObsidian
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Generate Code & QR", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (uiState.hasSecretKey) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = onDone,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuraRelayTokens.AccentEmerald,
                            contentColor = AuraRelayTokens.BgObsidian
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Done", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            } else {
                val spare = uiState.spareHealth
                val matchedWithSpare = uiState.hasSecretKey &&
                    spare != null &&
                    spare.keyFingerprint.isNotBlank() &&
                    uiState.keyFingerprint == spare.keyFingerprint

                AuraGlassCard(
                    borderColor = when {
                        matchedWithSpare -> AuraRelayTokens.AccentEmerald.copy(alpha = 0.55f)
                        spare == null -> AuraRelayTokens.AccentViolet.copy(alpha = 0.45f)
                        else -> AuraRelayTokens.AccentCyan.copy(alpha = 0.45f)
                    }
                ) {
                    SectionIconTitle(
                        icon = Icons.Rounded.QrCodeScanner,
                        title = if (spare != null) spare.deviceName else "Sender",
                        tint = if (matchedWithSpare) AuraRelayTokens.AccentEmerald else AuraRelayTokens.AccentViolet,
                        trailing = {
                            StatusPill(
                                text = when {
                                    matchedWithSpare -> "MATCHED"
                                    busy -> "CHECKING"
                                    else -> "UNPAIRED"
                                },
                                color = when {
                                    matchedWithSpare -> AuraRelayTokens.AccentEmerald
                                    busy -> AuraRelayTokens.AccentCyan
                                    else -> AuraRelayTokens.AccentAmber
                                }
                            )
                        }
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = {
                            val camGranted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (camGranted) launchQr() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AuraRelayTokens.AccentViolet,
                            contentColor = AuraRelayTokens.TextPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Scan QR", fontWeight = FontWeight.Bold, maxLines = 1)
                    }

                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it },
                        label = { Text("Enter Sender Code", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Password, contentDescription = null, tint = AuraRelayTokens.TextSecondary)
                        },
                        trailingIcon = {
                            IconButton(onClick = {
                                val pasted = clipboard.getText()?.text.orEmpty()
                                if (pasted.isNotBlank()) manualInput = pasted
                            }) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(18.dp))
                            }
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AuraRelayTokens.AccentViolet,
                            unfocusedBorderColor = AuraRelayTokens.BorderSubtle,
                            focusedTextColor = AuraRelayTokens.TextPrimary,
                            unfocusedTextColor = AuraRelayTokens.TextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { verifyInput(manualInput) },
                        enabled = !busy && manualInput.isNotBlank(),
                        border = BorderStroke(1.dp, AuraRelayTokens.AccentCyan.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = AuraRelayTokens.AccentCyan)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Verifying", color = AuraRelayTokens.AccentCyan, maxLines = 1)
                        } else {
                            Icon(Icons.Rounded.Check, contentDescription = null, tint = AuraRelayTokens.AccentCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Verify & Connect", color = AuraRelayTokens.AccentCyan, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                if (!statusMessage.isNullOrBlank() && !isError) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = statusMessage!!,
                        fontFamily = FontFamily.Monospace,
                        color = AuraRelayTokens.AccentEmerald,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onDone,
                    enabled = matchedWithSpare,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AuraRelayTokens.AccentEmerald,
                        contentColor = AuraRelayTokens.BgObsidian,
                        disabledContainerColor = AuraRelayTokens.SurfaceCard,
                        disabledContentColor = AuraRelayTokens.TextMuted
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (matchedWithSpare) "Done" else "Match Sender Code First",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
