package com.aral.vpn.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.UsageBucket
import com.aral.vpn.core.formatSize
import com.aral.vpn.ui.theme.AralTan

/**
 * Minimal stacked traffic chart: download at the bottom, upload on top of each
 * bar, soft grid lines and rounded caps. Bars grow in once when the data (or
 * the selected range) changes.
 */
@Composable
fun UsageChart(
    buckets: List<UsageBucket>,
    modifier: Modifier = Modifier,
    chartHeight: Dp = 170.dp
) {
    val downloadColor = MaterialTheme.colorScheme.primary
    val uploadColor = AralTan
    val gridColor = MaterialTheme.colorScheme.outline
    val progress = remember { Animatable(0f) }
    // Tapped bar index, shown as a value line under the chart.
    var selectedIndex by remember(buckets) { mutableStateOf<Int?>(null) }

    LaunchedEffect(buckets) {
        progress.snapTo(0f)
        progress.animateTo(1f, animationSpec = tween(durationMillis = 650))
    }

    val total = buckets.sumOf { it.total }

    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(chartHeight)
                    .pointerInput(buckets) {
                        detectTapGestures { pos ->
                            if (buckets.isNotEmpty()) {
                                val idx = ((pos.x / (size.width / buckets.size)).toInt())
                                    .coerceIn(0, buckets.lastIndex)
                                selectedIndex = if (selectedIndex == idx) null else idx
                            }
                        }
                    }
            ) {
                // Dashed gridlines at 25 / 50 / 75 %.
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 10f), 0f)
                listOf(0.25f, 0.5f, 0.75f).forEach { fraction ->
                    val y = size.height * (1f - fraction)
                    drawLine(
                        color = gridColor.copy(alpha = 0.25f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                        pathEffect = dash
                    )
                }
                // Baseline.
                drawLine(
                    color = gridColor.copy(alpha = 0.55f),
                    start = Offset(0f, size.height - 1f),
                    end = Offset(size.width, size.height - 1f),
                    strokeWidth = 1.5f
                )

                if (buckets.isEmpty()) return@Canvas
                val max = buckets.maxOf { it.total }.coerceAtLeast(1L).toFloat()
                val slot = size.width / buckets.size
                val barWidth = (slot * 0.52f).coerceAtMost(34.dp.toPx())
                val usable = size.height - 6.dp.toPx()

                buckets.forEachIndexed { index, bucket ->
                    val height = usable * (bucket.total / max) * progress.value
                    if (height <= 0.5f) return@forEachIndexed
                    val left = index * slot + (slot - barWidth) / 2f
                    val top = size.height - height
                    val downShare = if (bucket.total > 0) {
                        bucket.down.toFloat() / bucket.total.toFloat()
                    } else {
                        0f
                    }
                    val downHeight = height * downShare
                    val upHeight = height - downHeight
                    val radius = CornerRadius(barWidth / 2.6f, barWidth / 2.6f)

                    if (downHeight > 0.5f) {
                        drawRoundRect(
                            color = downloadColor,
                            topLeft = Offset(left, top + upHeight),
                            size = Size(barWidth, downHeight),
                            cornerRadius = radius
                        )
                    }
                    if (upHeight > 0.5f) {
                        drawRoundRect(
                            color = uploadColor,
                            topLeft = Offset(left, top),
                            size = Size(barWidth, upHeight),
                            cornerRadius = radius
                        )
                    }
                }
            }

            if (total == 0L) {
                Text(
                    text = stringResource(R.string.usage_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        // Bars are drawn left-to-right, so labels use the same direction in RTL
        // too; otherwise every label sits under the wrong bar.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth()) {
                buckets.forEach { bucket ->
                    Text(
                        text = bucket.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        selectedIndex?.let { index ->
            buckets.getOrNull(index)?.let { bucket ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        R.string.usage_bar_value,
                        bucket.label,
                        formatSize(bucket.down),
                        formatSize(bucket.up)
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/** Small coloured dot + label used as the chart legend. */
@Composable
fun UsageLegend(color: Color, label: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
