package com.aral.vpn.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.UsageRange
import com.aral.vpn.core.UsageStats
import com.aral.vpn.core.formatSize
import com.aral.vpn.ui.components.AppSwitcher
import com.aral.vpn.ui.components.ThemeToggle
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
    onOpenFox: () -> Unit = {}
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.usage_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            AppSwitcher(foxActive = false, onSelect = { if (it) onOpenFox() })
            Spacer(Modifier.width(2.dp))
            ThemeToggle(
                darkTheme = settings.darkTheme,
                onToggle = { viewModel.toggleTheme() }
            )
        }

        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    text = stringResource(R.string.usage_period),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = formatSize(periodTotal),
                    style = MaterialTheme.typography.displaySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    UsageLegend(
                        color = MaterialTheme.colorScheme.primary,
                        label = stringResource(
                            R.string.usage_legend_down,
                            formatSize(periodDown)
                        )
                    )
                    UsageLegend(
                        color = AralTan,
                        label = stringResource(
                            R.string.usage_legend_up,
                            formatSize(periodUp)
                        )
                    )
                }
                Spacer(Modifier.height(18.dp))
                UsageChart(buckets = buckets)
                Spacer(Modifier.height(16.dp))
                RangeSelector(selected = rangeIndex, onSelect = { rangeIndex = it })
            }
        }

        Card(
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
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
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else androidx.compose.ui.graphics.Color.Transparent
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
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
