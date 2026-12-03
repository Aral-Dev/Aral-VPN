package com.aral.vpn.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.formatBytes
import com.aral.vpn.ui.theme.PingGreen
import com.aral.vpn.viewmodel.SpeedSample
import kotlin.math.pow

/**
 * Live connection graph: a small, quiet area chart of the last seconds of
 * traffic, replacing the old multi-site ping card on the home screen.
 *
 * Download is the filled curve in the brand colour, upload a thin line on top.
 * Values are square-root compressed so small traffic stays readable next to a
 * burst, and the curve is drawn with rounded cubic segments so it glides
 * instead of stepping.
 */
@Composable
fun ConnectionGraphCard(
    samples: List<SpeedSample>,
    connected: Boolean,
    download: Long,
    upload: Long,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val accent = PingGreen
    val grid = MaterialTheme.colorScheme.outline
    val data = samples.takeLast(48)
    val pulse by rememberInfiniteTransition(label = "graphPulse").animateFloat(
        initialValue = 0.15f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "graphPulseAlpha"
    )

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.connection_graph),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "↓ " + formatBytes(download),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        textDirection = TextDirection.Ltr
                    ),
                    color = primary
                )
            }
            Spacer(Modifier.height(8.dp))

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                if (data.size < 2) {
                    IdleGraph(grid)
                } else {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height

                        // Two faint guide lines keep the card calm but readable.
                        listOf(0.35f, 0.7f).forEach { f ->
                            drawLine(
                                color = grid.copy(alpha = 0.35f),
                                start = Offset(0f, h * f),
                                end = Offset(w, h * f),
                                strokeWidth = 1f
                            )
                        }

                        val peak = maxOf(
                            data.maxOf { it.down }.toDouble(),
                            data.maxOf { it.up }.toDouble(),
                            8.0 * 1024.0
                        )

                        fun points(pick: (SpeedSample) -> Long): List<Offset> {
                            val step = w / (data.size - 1)
                            return data.mapIndexed { index, sample ->
                                val frac = (pick(sample).toDouble() / peak)
                                    .coerceIn(0.0, 1.0)
                                    .pow(0.6)
                                Offset(
                                    x = step * index,
                                    y = (h - frac * h * 0.94 - 2f).toFloat()
                                )
                            }
                        }

                        val downPoints = points { it.down }
                        val upPoints = points { it.up }

                        val downLine = smoothPath(downPoints)
                        val area = Path().apply {
                            addPath(downLine)
                            lineTo(w, h)
                            lineTo(0f, h)
                            close()
                        }
                        drawPath(
                            path = area,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    primary.copy(alpha = 0.30f),
                                    primary.copy(alpha = 0.02f)
                                ),
                                startY = 0f,
                                endY = h
                            )
                        )
                        drawPath(
                            path = downLine,
                            color = primary,
                            style = Stroke(width = 2.2.dp.toPx())
                        )
                        drawPath(
                            path = smoothPath(upPoints),
                            color = accent.copy(alpha = 0.85f),
                            style = Stroke(width = 1.4.dp.toPx())
                        )

                        // Breathing dot on the newest value.
                        val last = downPoints.last()
                        if (connected) {
                            drawCircle(
                                color = primary.copy(alpha = pulse),
                                radius = 7.dp.toPx(),
                                center = last
                            )
                        }
                        drawCircle(color = primary, radius = 2.6.dp.toPx(), center = last)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(primary, stringResource(R.string.download), formatBytes(download))
                LegendDot(accent, stringResource(R.string.upload), formatBytes(upload))
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = "$label $value",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

/** Calm placeholder before the first traffic arrives. */
@Composable
private fun IdleGraph(grid: Color) {
    val pulse by rememberInfiniteTransition(label = "idlePulse").animateFloat(
        initialValue = 0.25f,
        targetValue = 0.6f,
        animationSpec = infiniteRepeatable(tween(1500), RepeatMode.Reverse),
        label = "idlePulseAlpha"
    )
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val h = size.height
            drawLine(
                color = grid.copy(alpha = pulse),
                start = Offset(0f, h * 0.6f),
                end = Offset(size.width, h * 0.6f),
                strokeWidth = 1.5f
            )
        }
        Text(
            text = stringResource(R.string.graph_idle),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Rounded cubic curve through [points]; keeps the graph soft, never spiky. */
private fun smoothPath(points: List<Offset>): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points[0].x, points[0].y)
    for (i in 1 until points.size) {
        val previous = points[i - 1]
        val current = points[i]
        val midX = (previous.x + current.x) / 2f
        path.cubicTo(midX, previous.y, midX, current.y, current.x, current.y)
    }
    return path
}
