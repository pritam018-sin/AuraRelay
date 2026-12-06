package com.aura.relay.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.relay.R
import com.aura.relay.data.DeviceRole
import com.aura.relay.data.PairReadiness
import com.aura.relay.ui.theme.AuraRelayTokens
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AuraResponsiveContainer(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(isCompactWidth: Boolean) -> Unit
) {
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val compact = maxWidth < 360.dp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp),
            content = { content(compact) }
        )
    }
}

@Composable
fun AuraRelayLogoMark(size: Dp = 36.dp) {
    Image(
        painter = painterResource(id = R.drawable.ic_aurarelay_mark),
        contentDescription = "AuraRelay",
        modifier = Modifier.size(size)
    )
}

@Composable
fun SectionIconTitle(
    icon: ImageVector,
    title: String,
    tint: Color = AuraRelayTokens.AccentCyan,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = if (trailing != null) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = AuraRelayTokens.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun AuraTopHeader(
    role: DeviceRole,
    keyFingerprint: String,
    isReady: Boolean,
    onOpenKeyPairing: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AuraRelayLogoMark(size = 34.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "AuraRelay",
                style = MaterialTheme.typography.headlineSmall,
                color = AuraRelayTokens.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(8.dp))
            val roleColor = when (role) {
                DeviceRole.SPARE_TRANSMITTER -> AuraRelayTokens.AccentEmerald
                DeviceRole.MAIN_RECEIVER -> AuraRelayTokens.AccentViolet
                DeviceRole.UNSET -> AuraRelayTokens.AccentCyan
            }
            val roleLabel = when (role) {
                DeviceRole.SPARE_TRANSMITTER -> "SENDER"
                DeviceRole.MAIN_RECEIVER -> "RECEIVER"
                DeviceRole.UNSET -> "RELAY"
            }
            StatusPill(text = roleLabel, color = roleColor)
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isReady) AuraRelayTokens.AccentEmerald else AuraRelayTokens.AccentAmber)
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onOpenKeyPairing,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(AuraRelayTokens.SurfaceCard)
                    .border(1.dp, AuraRelayTokens.BorderSubtle, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = keyFingerprint.ifBlank { "Key" },
                    tint = if (keyFingerprint.isNotBlank()) AuraRelayTokens.AccentCyan else AuraRelayTokens.AccentAmber,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(AuraRelayTokens.SurfaceCard)
                    .border(1.dp, AuraRelayTokens.BorderSubtle, CircleShape)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Settings,
                    contentDescription = "Settings",
                    tint = AuraRelayTokens.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun SetupReadinessGateCard(
    readiness: PairReadiness,
    onRefreshSync: () -> Unit,
    onCheckClick: (String) -> Unit
) {
    val accent = when (readiness.bannerTitle) {
        "KEY MISMATCH" -> AuraRelayTokens.AccentRose
        else -> AuraRelayTokens.AccentAmber
    }

    AuraGlassCard(
        borderColor = accent.copy(alpha = 0.55f),
        backgroundColor = accent.copy(alpha = 0.06f)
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
                Icon(
                    imageVector = Icons.Rounded.Sync,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = readiness.bannerTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRefreshSync, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Sync",
                    tint = AuraRelayTokens.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            readiness.checks.forEach { item ->
                val icon = when (item.id) {
                    "key" -> Icons.Rounded.Key
                    "sim" -> Icons.Rounded.SimCard
                    "perms" -> Icons.Rounded.Shield
                    "notif" -> Icons.Rounded.Notifications
                    "match" -> Icons.Rounded.VerifiedUser
                    else -> Icons.Rounded.PhoneAndroid
                }
                val color = if (item.passed) AuraRelayTokens.AccentEmerald else accent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(AuraRelayTokens.SurfaceCard.copy(alpha = 0.7f))
                        .clickable { onCheckClick(item.id) }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = item.label,
                            color = AuraRelayTokens.TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.statusText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = color,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = if (item.passed) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CloudErrorBanner(
    errorText: String,
    onRetry: () -> Unit
) {
    AuraGlassCard(
        borderColor = AuraRelayTokens.AccentRose.copy(alpha = 0.6f),
        backgroundColor = AuraRelayTokens.AccentRose.copy(alpha = 0.09f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = AuraRelayTokens.AccentRose,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = errorText,
                    color = AuraRelayTokens.AccentRose,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onRetry, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Retry",
                    tint = AuraRelayTokens.AccentRose,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun AuraGlassCard(
    modifier: Modifier = Modifier,
    borderColor: Color = AuraRelayTokens.BorderSubtle,
    backgroundColor: Color = AuraRelayTokens.SurfaceCard,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun QrCodeCard(
    data: String,
    displaySize: Dp = 180.dp,
    sizePx: Int = 520,
    modifier: Modifier = Modifier
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, data, sizePx) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val matrix = QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, sizePx, sizePx)
                val pixels = IntArray(sizePx * sizePx)
                val dark = android.graphics.Color.parseColor("#07090E")
                val light = android.graphics.Color.parseColor("#F8FAFC")
                for (y in 0 until sizePx) {
                    val rowOffset = y * sizePx
                    for (x in 0 until sizePx) {
                        pixels[rowOffset + x] = if (matrix[x, y]) dark else light
                    }
                }
                Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                    setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
                }
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFFF8FAFC))
            .border(
                width = 2.dp,
                brush = Brush.linearGradient(listOf(AuraRelayTokens.AccentCyan, AuraRelayTokens.AccentViolet)),
                shape = RoundedCornerShape(18.dp)
            )
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "Key QR",
                modifier = Modifier.size(displaySize)
            )
        } else {
            Box(
                modifier = Modifier.size(displaySize),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 2.5.dp,
                    color = AuraRelayTokens.AccentCyan
                )
            }
        }
    }
}
