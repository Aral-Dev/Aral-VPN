package com.aral.vpn.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.AralCoreManager
import com.aral.vpn.core.formatPing
import com.aral.vpn.core.protocolBadge
import com.aral.vpn.ui.theme.PingGray
import com.aral.vpn.ui.theme.PingGreen
import com.aral.vpn.ui.theme.PingRed
import com.aral.vpn.ui.theme.PingYellow

/** Animated colored ping dot: green <150ms, yellow <400ms, red otherwise. */
@Composable
fun PingDot(ping: Int?, modifier: Modifier = Modifier) {
    val color = when {
        ping == null || ping == AralCoreManager.PING_FAIL -> PingGray
        ping == AralCoreManager.PING_TESTING -> PingYellow
        ping < 150 -> PingGreen
        ping < 400 -> PingYellow
        else -> PingRed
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
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.surfaceVariant
            else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp,
            if (selected) PingGreen.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.outline
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onSelect)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PingDot(ping)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = formatPing(ping),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onPing)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = PingGreen,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (onShare != null) {
                IconButton(onClick = onShare) {
                    Icon(
                        Icons.Filled.Share,
                        contentDescription = stringResource(R.string.share),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = PingRed,
                        modifier = Modifier.size(20.dp)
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
