package com.aral.vpn.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.UsageRange
import com.aral.vpn.core.UsageStats
import com.aral.vpn.core.formatSize
import com.aral.vpn.ui.AppMethod
import com.aral.vpn.ui.components.AralTopBar
import com.aral.vpn.ui.components.DepthSurface
import com.aral.vpn.ui.components.UsageChart
import com.aral.vpn.ui.components.UsageLegend
import com.aral.vpn.ui.theme.AralTan
import com.aral.vpn.viewmodel.AralViewModel
import java.time.LocalDate

/**
 * Replaces the old subscriptions tab: the traffic this device moved through
 * the ARAL tunnel, per day / week / month, with a clean stacked chart.
 */
@Composable
fun UsageScreen(
    viewModel: AralViewModel,
    modifier: Modifier = Modifier,
    onSelectMethod: (AppMethod) -> Unit = {}
) {
    val settings by viewModel.settings.collectAsState()
    val usage by viewModel.usage.collectAsState()
    var rangeIndex by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(Unit) { viewModel.refreshUsage() }

    val today = remember { LocalDate.now() }
    val range = UsageRange.values().getOrElse(rangeIndex) { UsageRange.DAY }
    val buckets = remember(usage, range, today) {
        UsageStats.buckets(usage, range, today)
    }
    val periodTotal = buckets.sumOf { it.total }
    val periodDown = buckets.sumOf { it.down }
    val periodUp = buckets.sumOf { it.up }

    val weekStart = remember(today) { UsageStats.weekStart(today) }
    val monthStart = remember(today) { UsageStats.monthStart(today) }
    val todayTotal = usage.firstOrNull { it.date == today }?.total ?: 0L
    val weekTotal = UsageStats.totalIn(usage, weekStart, today)
    val monthTotal = UsageStats.totalIn(usage, monthStart, today)
    val allTotal = usage.sumOf { it.total }

    Column(modifier = modifier.fillMaxSize()) {
        AralTopBar(
            title = stringResource(R.string.app_name),
            subtitle = stringResource(R.string.usage_title),
            darkTheme = settings.darkTheme,
            onToggleTheme = { viewModel.toggleTheme() },
            onSelectMethod = onSelectMethod
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            DepthSurface(
                shape = RoundedCornerShape(22.dp),
                elevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        text = stringResource(R.string.usage_period),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    AnimatedContent(
                        targetState = formatSize(periodTotal),
                        transitionSpec = {
                            (fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 3 }) togetherWith
                                (fadeOut(tween(120)) + slideOutVertically(tween(160)) { -it / 3 })
                        },
                        label = "periodTotal"
                    ) { value ->
                        Text(
                            text = value,
                            style = MaterialTheme.typography.displaySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        UsageLegend(
                            color = MaterialTheme.colorScheme.primary,
                            label = stringResource(
                                R.string.usage_legend_down,
                                formatSize(periodDown)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        UsageLegend(
                            color = AralTan,
                            label = stringResource(
                                R.string.usage_legend_up,
                                formatSize(periodUp)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    UsageChart(buckets = buckets)
                    Spacer(Modifier.height(16.dp))
                    RangeSelector(selected = rangeIndex, onSelect = { rangeIndex = it })
                }
            }

            DepthSurface(
                shape = RoundedCornerShape(22.dp),
                elevation = 10.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                    StatRow(stringResource(R.string.usage_today), todayTotal)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    StatRow(stringResource(R.string.usage_this_week), weekTotal)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    StatRow(stringResource(R.string.usage_this_month), monthTotal)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    StatRow(stringResource(R.string.usage_total), allTotal)
                }
            }

            Text(
                text = stringResource(R.string.usage_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Start,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RangeSelector(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf(
        stringResource(R.string.usage_range_day),
        stringResource(R.string.usage_range_week),
        stringResource(R.string.usage_range_month)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            val bg by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.primary else Color.Transparent,
                animationSpec = tween(220),
                label = "rangeBg"
            )
            val fg by animateColorAsState(
                targetValue = if (active) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                animationSpec = tween(220),
                label = "rangeFg"
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable { onSelect(index) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StatRow(label: String, value: Long) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = formatSize(value),
            style = MaterialTheme.typography.titleSmall,
            fontFamily = FontFamily.Monospace
        )
    }
}
