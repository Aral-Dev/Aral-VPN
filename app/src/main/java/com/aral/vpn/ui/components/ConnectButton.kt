package com.aral.vpn.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.formatDuration
import com.aral.vpn.ui.theme.PingGreen
import com.aral.vpn.ui.theme.PingYellow
import com.aral.vpn.viewmodel.ConnState

/**
 * ============================================================================
 *  BIG ROUND CONNECT BUTTON — radar / sonar edition
 * ============================================================================
 *  - DISCONNECTED: calm accent ring with a soft breathing glow
 *  - CONNECTING:   rotating radar sweep + breathing scale (like a scanner)
 *  - CONNECTED:    sonar ripples expanding outward + solid green ring
 *  - STOPPING:     fast fading pulse
 *
 *  The whole control is kept inside ~200dp so it fits small phones without
 *  pushing the traffic counters off screen.
 */
@Composable
fun ConnectButton(state: ConnState, seconds: Long, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "connectFx")
    val haptic = LocalHapticFeedback.current

    // breathing pulse (connecting)
    val breath by transition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breath"
    )
    // radar sweep rotation (connecting)
    val sweep by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "sweep"
    )
    // sonar ripple expansion (connected)
    val ripple by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing)),
        label = "ripple"
    )
    val rippleAlpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing)),
        label = "rippleAlpha"
    )
    // glow (idle)
    val glowAlpha by transition.animateFloat(
        initialValue = 0.10f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Reverse),
        label = "glow"
    )
    val stoppingPulse by transition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(tween(400), RepeatMode.Reverse),
        label = "stopPulse"
    )

    val ringColor = when (state) {
        ConnState.CONNECTED -> PingGreen
        ConnState.CONNECTING, ConnState.STOPPING -> PingYellow
        ConnState.DISCONNECTED -> MaterialTheme.colorScheme.primary
    }
    val label = when (state) {
        ConnState.CONNECTED -> stringResource(R.string.action_disconnect)
        ConnState.CONNECTING -> stringResource(R.string.status_connecting)
        ConnState.STOPPING -> stringResource(R.string.status_stopping)
        ConnState.DISCONNECTED -> stringResource(R.string.action_connect)
    }
    val darkSurface = MaterialTheme.colorScheme.surface.red < 0.5f

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(200.dp)
    ) {
        // sonar ripples while connected (two staggered rings)
        if (state == ConnState.CONNECTED) {
            listOf(0f, 0.5f).forEach { phase ->
                val t = ((ripple + phase) % 1f)
                Box(
                    Modifier
                        .size(156.dp)
                        .scale(1f + t * 0.30f)
                        .drawBehind {
                            drawCircle(
                                color = PingGreen.copy(alpha = rippleAlpha * (1f - t)),
                                radius = size.minDimension / 2f,
                                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                )
            }
        }

        // outer glow ring (radar sweep while connecting)
        Box(
            Modifier
                .size(180.dp)
                .rotate(if (state == ConnState.CONNECTING) sweep else 0f)
                .scale(
                    when (state) {
                        ConnState.CONNECTING -> breath
                        ConnState.STOPPING -> stoppingPulse
                        else -> 1f
                    }
                )
                .drawBehind {
                    if (state == ConnState.CONNECTING) {
                        // rotating radar sweep (conic wedge)
                        drawArc(
                            brush = Brush.sweepGradient(
                                0f to ringColor.copy(alpha = 0f),
                                0.12f to ringColor.copy(alpha = 0.55f),
                                0.2f to ringColor.copy(alpha = 0f),
                                1f to ringColor.copy(alpha = 0f),
                                center = center
                            ),
                            startAngle = 0f, sweepAngle = 360f, useCenter = false,
                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                        )
                        // leading edge dot
                        drawCircle(
                            color = ringColor,
                            radius = 4.dp.toPx(),
                            center = Offset(
                                center.x + size.minDimension / 2f * 0.96f,
                                center.y
                            )
                        )
                    } else {
                        drawCircle(
                            color = ringColor.copy(
                                alpha = if (state == ConnState.DISCONNECTED) glowAlpha else glowAlpha + 0.12f
                            ),
                            radius = size.minDimension / 2f,
                            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
        )

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.5.dp, ringColor.copy(alpha = 0.85f)),
            shadowElevation = 22.dp,
            modifier = Modifier
                .size(156.dp)
                .clip(CircleShape)
                .clickable {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClick()
                }
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                // Soft glass gloss over the top-left of the face.
                Box(
                    Modifier
                        .fillMaxSize()
                        .drawBehind {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = if (darkSurface) 0.10f else 0.45f),
                                        Color.Transparent
                                    ),
                                    center = Offset(size.width * 0.30f, size.height * 0.22f),
                                    radius = size.minDimension * 0.85f
                                ),
                                radius = size.minDimension * 0.85f,
                                center = Offset(size.width * 0.30f, size.height * 0.22f)
                            )
                        }
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (state == ConnState.CONNECTED) Icons.Filled.PowerSettingsNew
                        else Icons.Filled.Shield,
                        contentDescription = label,
                        tint = ringColor,
                        modifier = Modifier
                            .size(38.dp)
                            .rotate(if (state == ConnState.CONNECTING) sweep else 0f)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                    if (state == ConnState.CONNECTED) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = formatDuration(seconds),
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                textDirection = TextDirection.Ltr
                            ),
                            color = PingGreen
                        )
                    }
                }
            }
        }
    }
}

/** Small pill showing connection state with an animated colored dot. */
@Composable
fun StatusChip(state: ConnState) {
    val text = when (state) {
        ConnState.CONNECTED -> stringResource(R.string.status_connected)
        ConnState.CONNECTING -> stringResource(R.string.status_connecting)
        ConnState.STOPPING -> stringResource(R.string.status_stopping)
        ConnState.DISCONNECTED -> stringResource(R.string.status_disconnected)
    }
    val target = when (state) {
        ConnState.CONNECTED -> PingGreen
        ConnState.CONNECTING, ConnState.STOPPING -> PingYellow
        ConnState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val color by animateColorAsState(target, tween(300), label = "chipColor")
    val pulse = rememberInfiniteTransition(label = "chipPulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "chipDotAlpha"
    )
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.10f))
            .border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .alpha(if (state == ConnState.DISCONNECTED) 1f else dotAlpha)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(7.dp))
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}
