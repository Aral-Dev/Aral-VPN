package com.aral.vpn.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.AralCoreManager
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.formatBytes
import com.aral.vpn.core.formatPing
import com.aral.vpn.ui.components.ConnectButton
import com.aral.vpn.ui.components.PingDot
import com.aral.vpn.ui.components.StatusChip
import com.aral.vpn.ui.components.ThemeToggle
import com.aral.vpn.ui.theme.PingGreen
import com.aral.vpn.viewmodel.AralViewModel
import com.aral.vpn.viewmodel.ConnState

@Composable
fun HomeScreen(viewModel: AralViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val connState by viewModel.connState.collectAsState()
    val selectedProfile by viewModel.selectedProfileFlow.collectAsState()
    val profiles by viewModel.profiles.collectAsState()
    val pings by viewModel.pings.collectAsState()
    val seconds by viewModel.timerSeconds.collectAsState()
    val up by viewModel.upSpeed.collectAsState()
    val down by viewModel.downSpeed.collectAsState()
    val sitePings by viewModel.sitePings.collectAsState()
    val siteRunning by viewModel.sitePingRunning.collectAsState()
    val fastestRunning by viewModel.fastestRunning.collectAsState()

    // VPN permission flow
    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.connect()
        } else {
            viewModel.postMessage(context.getString(R.string.vpn_permission_denied))
        }
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* notification permission is optional */ }

    fun handleConnectClick() {
        val prefs = context.getSharedPreferences("aral_boot", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("perms_requested", false)) {
            prefs.edit().putBoolean("perms_requested", true).apply()
            if (Build.VERSION.SDK_INT >= 33) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val intent: Intent? = VpnService.prepare(context)
        if (intent != null) {
            vpnLauncher.launch(intent)
        } else {
            viewModel.connect()
        }
    }

    fun handleMainButtonClick() {
        when (connState) {
            ConnState.DISCONNECTED -> handleConnectClick()
            else -> viewModel.disconnect()
        }
    }

    val quickList: List<ProxyProfile> = profiles

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.aral_logo),
                    contentDescription = stringResource(R.string.app_logo),
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    // Always Latin, so the serif brand face applies in both languages.
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFamily = com.aral.vpn.ui.theme.BodoniModa
                    )
                )
                Spacer(Modifier.weight(1f))
                ThemeToggle(
                    darkTheme = settings.darkTheme,
                    onToggle = { viewModel.toggleTheme() }
                )
                StatusChip(connState)
            }
        }

        // Connection hero
        item {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                ConnectButton(state = connState, seconds = seconds) { handleMainButtonClick() }
            }
        }

        // Live traffic — always visible, even on small screens
        item {
            TrafficCard(
                download = formatBytes(down),
                upload = formatBytes(up),
                ping = formatPing(selectedProfile?.let { pings[it.id] })
            )
        }

        // Multi-site real-ping card (Google / Cloudflare / YouTube / Gemini / Apple / Samsung)
        item {
            SitePingCard(
                sitePings = sitePings,
                running = siteRunning,
                onStart = { viewModel.pingSites() },
                onCancel = { viewModel.cancelPing() }
            )
        }

        // One-tap fastest server (real delay through each node)
        item {
            FilledTonalButton(
                onClick = {
                    if (fastestRunning) viewModel.cancelPing() else viewModel.autoSelectFastest()
                },
                enabled = fastestRunning || profiles.isNotEmpty(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = if (fastestRunning) Icons.Filled.Close else Icons.Filled.Bolt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(
                        if (fastestRunning) R.string.cancel_ping else R.string.fastest_server
                    ),
                    maxLines = 1
                )
            }
        }

        // Selected server + quick switcher
        item {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = if (selectedProfile != null)
                        stringResource(R.string.selected_server, selectedProfile!!.name)
                    else stringResource(R.string.error_no_configs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (quickList.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(quickList, key = { it.id }) { profile ->
                            val ping = pings[profile.id]
                            val isSelected = selectedProfile?.id == profile.id
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.surfaceVariant
                                        else MaterialTheme.colorScheme.surface
                                    )
                                    .clickable { viewModel.selectProfile(profile.id) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                PingDot(ping)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = profile.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Big, readable download / upload / ping counters. */
@Composable
private fun TrafficCard(download: String, upload: String, ping: String) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Metric(
                Icons.Filled.ArrowDownward,
                stringResource(R.string.download),
                download,
                PingGreen,
                Modifier.weight(1f)
            )
            MetricDivider()
            Metric(
                Icons.Filled.ArrowUpward,
                stringResource(R.string.upload),
                upload,
                MaterialTheme.colorScheme.primary,
                Modifier.weight(1f)
            )
            MetricDivider()
            Metric(
                Icons.Filled.Speed,
                stringResource(R.string.ping),
                ping,
                MaterialTheme.colorScheme.onSurfaceVariant,
                Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun Metric(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = FontFamily.Monospace,
                textDirection = TextDirection.Ltr
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun MetricDivider() {
    Box(
        Modifier
            .height(34.dp)
            .width(1.dp)
            .background(MaterialTheme.colorScheme.outline)
    )
}

@Composable
private fun SitePingCard(
    sitePings: Map<String, Int>,
    running: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.site_ping_title),
                    style = MaterialTheme.typography.titleSmall
                )
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = if (running) onCancel else onStart,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (running) stringResource(R.string.stop_ping)
                        else stringResource(R.string.site_ping_start),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            AralCoreManager.PING_SITES.chunked(2).forEach { rowSites ->
                Row(Modifier.fillMaxWidth()) {
                    rowSites.forEach { (name, _) ->
                        SitePingCell(
                            name = name,
                            ms = sitePings[name],
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowSites.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SitePingCell(name: String, ms: Int?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(vertical = 5.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PingDot(ms)
        Spacer(Modifier.width(6.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = formatPing(ms),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                textDirection = TextDirection.Ltr
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}
