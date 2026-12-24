package com.aral.vpn.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.BuildConfig
import com.aral.vpn.R
import com.aral.vpn.core.AralCoreManager
import com.aral.vpn.ui.AppMethod
import com.aral.vpn.ui.components.AralTopBar
import com.aral.vpn.ui.components.PingDot
import com.aral.vpn.ui.components.pingText
import com.aral.vpn.viewmodel.AralViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val RELEASE_URL = "https://github.com/Aral-Dev/Aral-VPN/tree/main"
private const val GITHUB_URL = "https://github.com/Aral-Dev"
private const val WEBSITE_URL = "https://aral.kdns.fr"
private const val TELEGRAM_URL = "https://t.me/AralDev"

/** Fast public resolvers offered as one-tap chips (IP addresses only). */
private val DNS_PRESETS = listOf(
    "1.1.1.1" to "Cloudflare",
    "8.8.8.8" to "Google",
    "9.9.9.9" to "Quad9",
    "94.140.14.14" to "AdGuard",
    "178.22.122.100" to "Shecan"
)

@Composable
fun SettingsScreen(
    viewModel: AralViewModel,
    modifier: Modifier = Modifier,
    onSelectMethod: (AppMethod) -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val settings by viewModel.settings.collectAsState()
    val sitePings by viewModel.sitePings.collectAsState()
    val sitePingRunning by viewModel.sitePingRunning.collectAsState()
    var showLogDialog by remember { mutableStateOf(false) }
    var showSplitDialog by remember { mutableStateOf(false) }

    var socksPort by remember(settings.socksPort) {
        mutableStateOf(settings.socksPort.toString())
    }
    var testUrl by remember(settings.testUrl) { mutableStateOf(settings.testUrl) }
    var remoteDns by remember(settings.remoteDns) { mutableStateOf(settings.remoteDns) }

    Column(modifier = modifier.fillMaxSize()) {
        AralTopBar(
            title = stringResource(R.string.app_name),
            subtitle = stringResource(R.string.tab_settings),
            darkTheme = settings.darkTheme,
            onToggleTheme = { viewModel.toggleTheme() },
            onSelectMethod = onSelectMethod
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

        // ---------------------------------------------------- connection card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.connection_section),
                    style = MaterialTheme.typography.titleMedium
                )
                OutlinedTextField(
                    value = socksPort,
                    onValueChange = { socksPort = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text(stringResource(R.string.socks_port)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = testUrl,
                    onValueChange = { testUrl = it },
                    label = { Text(stringResource(R.string.test_url)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = remoteDns,
                    onValueChange = { remoteDns = it },
                    label = { Text(stringResource(R.string.remote_dns)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = stringResource(R.string.dns_presets),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DNS_PRESETS.forEach { (address, name) ->
                        FilterChip(
                            selected = remoteDns.trim() == address,
                            onClick = { remoteDns = address },
                            label = { Text(name) }
                        )
                    }
                }
                Button(
                    onClick = {
                        viewModel.saveConnectionSettings(
                            socksPort.toIntOrNull() ?: 10808, testUrl, remoteDns
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }

        // -------------------------------------------------------- toggles card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ToggleRow(
                    label = stringResource(R.string.auto_connect),
                    checked = settings.autoConnect,
                    onChange = { viewModel.setAutoConnect(it) }
                )
                ToggleRow(
                    label = stringResource(R.string.bypass_lan),
                    checked = settings.bypassLan,
                    onChange = { viewModel.setBypassLan(it) }
                )
                ToggleRow(
                    label = stringResource(R.string.iran_bypass),
                    checked = settings.iranBypass,
                    onChange = { viewModel.setIranBypass(it) }
                )
                ToggleRow(
                    label = stringResource(R.string.block_ads),
                    checked = settings.blockAds,
                    onChange = { viewModel.setBlockAds(it) }
                )
                Text(
                    text = stringResource(R.string.iran_bypass_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ToggleRow(
                    label = stringResource(R.string.tls_fragment),
                    checked = settings.tlsFragment,
                    onChange = { viewModel.setTlsFragment(it) }
                )
                Text(
                    text = stringResource(R.string.tls_fragment_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ToggleRow(
                    label = stringResource(R.string.country_flags),
                    checked = settings.countryFlags,
                    onChange = { viewModel.setCountryFlags(it) }
                )
                ToggleRow(
                    label = stringResource(R.string.auto_sync_subs),
                    checked = settings.autoSyncSubs,
                    onChange = { viewModel.setAutoSyncSubs(it) }
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSplitDialog = true }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.split_tunnel),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = splitSummary(
                                settings.splitMode,
                                settings.splitApps.size
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        Icons.Filled.Tune,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                TextButton(onClick = { showLogDialog = true }) {
                    Icon(Icons.Filled.Terminal, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.log_viewer))
                }
            }
        }

        // --------------------------------------------------- site ping card
        SitePingCard(
            sitePings = sitePings,
            running = sitePingRunning,
            onStart = { viewModel.pingSites() },
            onCancel = { viewModel.cancelPing() }
        )

        // ---------------------------------------------------------- about card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = R.drawable.aral_logo),
                    contentDescription = stringResource(R.string.app_logo),
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(18.dp))
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.version_label, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.about_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { openUrl(context, RELEASE_URL) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.download_latest))
                }
            }
        }

        // -------------------------------------------------------- contact card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(
                    text = stringResource(R.string.contact_us),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
                )
                ContactRow(
                    icon = Icons.Filled.Code,
                    title = stringResource(R.string.github_label),
                    subtitle = "github.com/Aral-Dev",
                    onClick = { openUrl(context, GITHUB_URL) }
                )
                ContactDivider()
                ContactRow(
                    icon = Icons.Filled.Public,
                    title = stringResource(R.string.website_label),
                    subtitle = "aral.kdns.fr",
                    onClick = { openUrl(context, WEBSITE_URL) }
                )
                ContactDivider()
                ContactRow(
                    icon = Icons.AutoMirrored.Filled.Send,
                    title = stringResource(R.string.telegram_label),
                    subtitle = "@AralDev",
                    onClick = { openUrl(context, TELEGRAM_URL) }
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.team_line),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showSplitDialog) {
        SplitTunnelDialog(
            mode = settings.splitMode,
            selected = settings.splitApps,
            onDismiss = { showSplitDialog = false },
            onSave = { mode, apps ->
                viewModel.setSplitTunnel(mode, apps)
                showSplitDialog = false
            }
        )
    }

    if (showLogDialog) {
        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            title = { Text(stringResource(R.string.log_viewer)) },
            text = {
                val logs = AralCoreManager.logSnapshot()
                Text(
                    text = if (logs.isEmpty()) stringResource(R.string.log_empty)
                    else logs.takeLast(60).joinToString("\n"),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        textDirection = TextDirection.Ltr
                    ),
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                )
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        val logs = AralCoreManager.logSnapshot().takeLast(60).joinToString("\n")
                        clipboard.setText(AnnotatedString(logs))
                    }) {
                        Text(stringResource(R.string.copy))
                    }
                    TextButton(onClick = { showLogDialog = false }) {
                        Text(stringResource(R.string.close))
                    }
                }
            }
        )
    }
}

/**
 * Multi-site real-ping (Google, Cloudflare, YouTube, Gemini, Apple, Samsung)
 * through the selected node. Moved here from the home screen, which now shows
 * a live connection graph instead.
 */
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
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.site_ping_title),
                    style = MaterialTheme.typography.titleMedium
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
            Spacer(Modifier.height(4.dp))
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
            text = pingText(ms),
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                textDirection = TextDirection.Ltr
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun ContactRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun ContactDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outline)
    )
}

@Composable
private fun splitSummary(mode: Int, count: Int): String {
    val modeText = stringResource(
        when (mode) {
            1 -> R.string.split_mode_only
            2 -> R.string.split_mode_except
            else -> R.string.split_mode_off
        }
    )
    return if (mode == 0) modeText
    else "$modeText • " + stringResource(R.string.split_apps_count, count)
}

/** Per-app split tunnelling picker (only some apps / all except some apps). */
@Composable
private fun SplitTunnelDialog(
    mode: Int,
    selected: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Int, Set<String>) -> Unit
) {
    val context = LocalContext.current
    var newMode by remember { mutableStateOf(mode) }
    var apps by remember { mutableStateOf(selected) }
    var installed by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        installed = withContext(Dispatchers.IO) { loadInstalledApps(context) }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.split_tunnel)) },
        text = {
            Column {
                // Stacked radio rows: the Persian labels are long and used to
                // overflow when the three chips sat side by side.
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    listOf(
                        0 to R.string.split_mode_off,
                        1 to R.string.split_mode_only,
                        2 to R.string.split_mode_except
                    ).forEach { (value, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { newMode = value }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = newMode == value,
                                onClick = { newMode = value }
                            )
                            Text(
                                stringResource(label),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (newMode != 0) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    val filtered = installed.filter { (pkg, label) ->
                        query.isBlank() ||
                            pkg.contains(query.trim(), ignoreCase = true) ||
                            label.contains(query.trim(), ignoreCase = true)
                    }
                    if (loading) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.dp)
                        }
                    } else if (filtered.isEmpty()) {
                        Text(
                            stringResource(R.string.no_apps),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            items(filtered, key = { it.first }) { (pkg, label) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            apps = if (pkg in apps) apps - pkg else apps + pkg
                                        }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = pkg in apps,
                                        onCheckedChange = { checked ->
                                            apps = if (checked) apps + pkg else apps - pkg
                                        }
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(newMode, apps) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private fun loadInstalledApps(context: Context): List<Pair<String, String>> = runCatching {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    @Suppress("DEPRECATION")
    pm.queryIntentActivities(intent, 0)
        .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        .distinctBy { it.first }
        .sortedBy { it.second.lowercase() }
}.getOrDefault(emptyList())

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
