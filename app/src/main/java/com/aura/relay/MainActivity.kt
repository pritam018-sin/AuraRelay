package com.aura.relay

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aura.relay.data.DeviceRole
import com.aura.relay.ui.MainViewModel
import com.aura.relay.ui.components.AuraRelayLogoMark
import com.aura.relay.ui.components.AuraResponsiveContainer
import com.aura.relay.ui.components.AuraTopHeader
import com.aura.relay.ui.screens.KeyPairingScreen
import com.aura.relay.ui.screens.MainInboxScreen
import com.aura.relay.ui.screens.SettingsScreen
import com.aura.relay.ui.screens.SpareCockpitScreen
import com.aura.relay.ui.theme.AuraRelayTheme
import com.aura.relay.ui.theme.AuraRelayTokens

private enum class SubRoute {
    HOME,
    KEY_PAIRING,
    SETTINGS
}

class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            AuraRelayTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                var subRoute by remember {
                    mutableStateOf(if (uiState.hasSecretKey) SubRoute.HOME else SubRoute.KEY_PAIRING)
                }
                var unlockedThisSession by remember {
                    mutableStateOf(!uiState.biometricLockEnabled)
                }

                LaunchedEffect(uiState.hasSecretKey) {
                    if (!uiState.hasSecretKey) {
                        subRoute = SubRoute.KEY_PAIRING
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(AuraRelayTokens.BgObsidian)
                        .systemBarsPadding()
                        .imePadding()
                ) {
                    AuraResponsiveContainer {
                        if (uiState.biometricLockEnabled && !unlockedThisSession &&
                            uiState.deviceRole == DeviceRole.MAIN_RECEIVER
                        ) {
                            BiometricLockGate(
                                onUnlockClick = {
                                    promptBiometric { unlockedThisSession = true }
                                }
                            )
                        } else if (subRoute == SubRoute.KEY_PAIRING) {
                            val receiverMatched = uiState.hasSecretKey &&
                                uiState.spareHealth != null &&
                                uiState.spareHealth!!.keyFingerprint == uiState.keyFingerprint
                            KeyPairingScreen(
                                uiState = uiState,
                                onGenerateNewKey = viewModel::generateAndSaveNewKey,
                                onVerifyAndPair = viewModel::verifyAndPairWithSender,
                                onForceReconnect = viewModel::forceReconnect,
                                onDone = { subRoute = SubRoute.HOME },
                                canGoBack = uiState.hasSecretKey && (
                                    uiState.deviceRole == DeviceRole.SPARE_TRANSMITTER ||
                                        receiverMatched
                                    )
                            )
                        } else if (subRoute == SubRoute.SETTINGS) {
                            SettingsScreen(
                                uiState = uiState,
                                onOpenKeyPairing = { subRoute = SubRoute.KEY_PAIRING },
                                onUpdateFilter = viewModel::updateFilterSettings,
                                onUpdateSecurity = viewModel::updateSecuritySettings,
                                onUpdateRelayServers = viewModel::updateRelayServers,
                                onResetPairing = {
                                    viewModel.unpairDevice()
                                    subRoute = SubRoute.KEY_PAIRING
                                },
                                onBack = { subRoute = SubRoute.HOME }
                            )
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                AuraTopHeader(
                                    role = uiState.deviceRole,
                                    keyFingerprint = uiState.keyFingerprint,
                                    isReady = uiState.readiness.isReady,
                                    onOpenKeyPairing = { subRoute = SubRoute.KEY_PAIRING },
                                    onOpenSettings = { subRoute = SubRoute.SETTINGS }
                                )
                                when (uiState.deviceRole) {
                                    DeviceRole.SPARE_TRANSMITTER -> SpareCockpitScreen(
                                        uiState = uiState,
                                        onToggleRelay = viewModel::setRelayEnabled,
                                        onSelectSim = viewModel::selectTargetSim,
                                        onRefreshPermissions = { viewModel.refreshAllState(forceHeartbeat = true) },
                                        onForceReconnect = viewModel::forceReconnect,
                                        onOpenKeyPairing = { subRoute = SubRoute.KEY_PAIRING },
                                        onOpenAppSettings = { viewModel.openAppDetailsSettings(this@MainActivity) },
                                        onOpenAutostartSettings = { viewModel.openAutostartSettings(this@MainActivity) },
                                        onRequestBatteryUnrestricted = { viewModel.requestBatteryUnrestricted(this@MainActivity) },
                                        onToggleFilter = viewModel::updateFilterSettings,
                                        onTestFilter = viewModel::testSmsFilter,
                                        onClearDiagnostics = viewModel::clearDiagnostics
                                    )

                                    DeviceRole.MAIN_RECEIVER, DeviceRole.UNSET -> MainInboxScreen(
                                        uiState = uiState,
                                        onCopyOtp = viewModel::copyOtp,
                                        onBurnOtp = viewModel::deleteOtp,
                                        onPurgeAll = viewModel::purgeAllOtps,
                                        onPingSpare = viewModel::pingSparePhone,
                                        onForceReconnect = viewModel::forceReconnect,
                                        onOpenKeyPairing = { subRoute = SubRoute.KEY_PAIRING },
                                        onRefreshPermissions = { viewModel.refreshAllState(forceHeartbeat = true) },
                                        onRequestBatteryUnrestricted = { viewModel.requestBatteryUnrestricted(this@MainActivity) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshAllState(forceHeartbeat = false)
    }

    private fun promptBiometric(onSuccess: () -> Unit) {
        val manager = BiometricManager.from(this)
        val canAuth = manager.canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        )
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            onSuccess()
            return
        }
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock AuraRelay Vault")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun BiometricLockGate(onUnlockClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AuraRelayTokens.BgObsidian)
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AuraRelayLogoMark(size = 82.dp)
        Spacer(modifier = Modifier.height(16.dp))
        Text("Vault Locked", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onUnlockClick,
            colors = ButtonDefaults.buttonColors(
                containerColor = AuraRelayTokens.AccentCyan,
                contentColor = AuraRelayTokens.BgObsidian
            ),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text("Unlock", fontWeight = FontWeight.Bold)
        }
    }
}
