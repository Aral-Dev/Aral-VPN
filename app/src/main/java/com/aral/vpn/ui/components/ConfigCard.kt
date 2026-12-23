package com.aral.vpn.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.AralCoreManager
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.formatPing
import com.aral.vpn.core.protocolBadge
import com.aral.vpn.ui.theme.PingGray
import com.aral.vpn.ui.theme.PingGreen
import com.aral.vpn.ui.theme.PingRed
import com.aral.vpn.ui.theme.PingYellow

/** Ping green/yellow/red with enough contrast for the current theme. */
@Composable
private fun pingPalette(): Triple<Color, Color, Color> {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) Triple(PingGreen, PingYellow, PingRed)
    else Triple(Color(0xFF1B7F3B), Color(0xFF8A5A00), Color(0xFFB3261E))
}

/** Localized ping text; unsupported protocols show a clear label, not a number. */
@Composable
fun pingText(ping: Int?): String =
    if (ping == AralCoreManager.PING_UNSUPPORTED) stringResource(R.string.ping_unsupported)
    else formatPing(ping)

/** Animated colored ping dot: green <150ms, yellow <400ms, red otherwise. */
@Composable
fun PingDot(ping: Int?, modifier: Modifier = Modifier) {
    val (green, yellow, red) = pingPalette()
    val color = when {
        ping == null || ping == AralCoreManager.PING_FAIL ||
            ping == AralCoreManager.PING_UNSUPPORTED -> PingGray
        ping == AralCoreManager.PING_TESTING -> yellow
        ping < 150 -> green
        ping < 400 -> yellow
        else -> red
    }
    if (ping == AralCoreManager.PING_TESTING) {
        val transition = rememberInfiniteTransition(label = "pingPulse")
        val alpha by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
            label = "pingAlpha"
        )
        Box(
            modifier
                .size(10.dp)
                .alpha(alpha)
                .clip(CircleShape)
                .background(color)
        )
    } else {
        Box(
            modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/**
 * Server config card.
 * Users see the address of their own subscription/manual configs (like v2rayNG).
 * Action buttons are 36dp so long server names keep as much room as possible.
 */
@Composable
fun ConfigCard(
    profile: ProxyProfile,
    ping: Int?,
    selected: Boolean,
    onSelect: () -> Unit,
    onPing: () -> Unit,
    onDelete: (() -> Unit)?,
    onShare: (() -> Unit)? = null,
    /** Country flag emoji of the server, once its IP has been resolved. */
    flag: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val selectedTint = if (isDark) Color(0xFF66B985) else Color(0xFF3E8E5C)
    val idleBorder = scheme.outline.copy(alpha = if (isDark) 0.48f else 0.62f)
    DepthSurface(
        shape = RoundedCornerShape(19.dp),
        elevation = if (selected) 11.dp else 7.dp,
        accent = if (selected) selectedTint else scheme.primary,
        borderColor = if (selected) selectedTint.copy(alpha = if (isDark) 0.52f else 0.48f)
        else idleBorder,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelect)
                .padding(start = 14.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PingDot(ping)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (selected) scheme.onSurface else scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        if (!flag.isNullOrBlank()) append("$flag  ")
                        append(protocolBadge(profile.protocol))
                        append(" • ${profile.address}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(6.dp))
            val (pingGreen, pingYellow, pingRed) = pingPalette()
            val pingTint = when {
                ping == null || ping == AralCoreManager.PING_UNSUPPORTED -> scheme.onSurfaceVariant
                ping == AralCoreManager.PING_FAIL -> pingRed
                ping == AralCoreManager.PING_TESTING -> pingYellow
                ping < 150 -> pingGreen
                ping < 400 -> pingYellow
                else -> pingRed
            }
            val pingBg = if (ping == null || ping == AralCoreManager.PING_UNSUPPORTED)
                scheme.surfaceVariant.copy(alpha = 0.6f)
            else pingTint.copy(alpha = if (isDark) 0.16f else 0.12f)
            Text(
                text = pingText(ping),
                style = MaterialTheme.typography.labelSmall,
                color = pingTint,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .wrapContentHeight(Alignment.CenterVertically)
                    .clip(RoundedCornerShape(10.dp))
                    .background(pingBg)
                    .clickable(onClick = onPing)
                    .padding(horizontal = 9.dp, vertical = 6.dp)
            )
            if (selected) {
                Spacer(Modifier.width(5.dp))
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = pingGreen,
                    modifier = Modifier.size(19.dp)
                )
            }
            if (onShare != null) {
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = stringResource(R.string.share),
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (onDelete != null) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = PingRed,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

/** Up/down speed readout used on the home screen. */
@Composable
fun SpeedText(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace
        )
    }
}
