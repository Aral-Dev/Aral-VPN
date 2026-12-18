package com.aral.vpn.ui.screens

import android.app.Activity
import android.content.Context
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aral.vpn.BuildConfig
import com.aral.vpn.R
import com.aral.vpn.core.formatBytes
import com.aral.vpn.fox.FoxAccount
import com.aral.vpn.fox.FoxLocation
import com.aral.vpn.fox.FoxLogEntry
import com.aral.vpn.fox.FoxManager
import com.aral.vpn.fox.FoxState
import com.aral.vpn.ui.components.ConnectButton
import com.aral.vpn.ui.theme.AralSerif
import com.aral.vpn.ui.theme.PingGreen
import com.aral.vpn.viewmodel.AralViewModel
import com.aral.vpn.viewmodel.ConnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Flag emoji for a two-letter country code. */
private fun flagEmoji(code: String): String {
    val c = code.trim()
    if (c.length != 2 || c.any { it !in 'A'..'Z' && it !in 'a'..'z' }) return "🌐"
    val sb = StringBuilder()
    for (ch in c.uppercase()) sb.appendCodePoint(0x1F1E6 + (ch - 'A'))
    return sb.toString()
}

private fun durationText(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return String.format("%02d:%02d:%02d", h, m, s)
}

/**
 * FOX: the Firefox VPN as a second app inside ARAL. It has its own bottom
 * tabs (Home, Servers, Accounts, Settings) in ARAL's look, runs the bundled
 * Firefox VPN core, and signs in with a Firefox Account using the reference
 * app's own sign-in flow.
 */
@Composable
fun FoxAppScreen(viewModel: AralViewModel, onExit: () -> Unit) {
    val context = LocalContext.current
    val fox by FoxManager.state.collectAsState()
    val connState by viewModel.connState.collectAsState()
    val seconds by viewModel.timerSeconds.collectAsState()
    val message by viewModel.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showLogin by remember { mutableStateOf(false) }
    var loginAccountId by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onExit)

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    fun openLogin(accountId: String? = null) {
        loginAccountId = accountId
        showLogin = true
    }

    // VPN permission flow, the same as ARAL's Home tab.
    val vpnLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.connect()
        } else {
            viewModel.postMessage(context.getString(R.string.vpn_permission_denied))
        }
    }

    fun toggleConnection() {
        when (connState) {
            ConnState.DISCONNECTED -> {
                if (fox.accounts.isEmpty()) {
                    openLogin()
                    return
                }
                viewModel.selectProfile(FoxManager.FOX_ID)
                val intent = VpnService.prepare(context)
                if (intent != null) vpnLauncher.launch(intent) else viewModel.connect()
            }
            else -> viewModel.disconnect()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { FoxBottomBar(tab) { tab = it } }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            FoxHeader(onExit)
            Box(Modifier.weight(1f).fillMaxSize()) {
                when (tab) {
                    0 -> FoxHomeTab(
                        viewModel = viewModel,
                        fox = fox,
                        connState = connState,
                        seconds = seconds,
                        onToggle = { toggleConnection() },
                        onLogin = { openLogin() },
                        onOpenServers = { tab = 1 },
                        onOpenAccounts = { tab = 2 }
                    )
                    1 -> FoxServersTab(fox, viewModel)
                    2 -> FoxAccountsTab(fox, viewModel, onAdd = { openLogin() }, onSignInAgain = { openLogin(it) })
                    else -> FoxSettingsTab(fox)
                }
            }
        }
    }

    if (showLogin) {
        FoxSignInDialog(
            accountId = loginAccountId,
            onDismiss = { showLogin = false }
        )
    }
}

@Composable
private fun FoxHeader(onExit: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)
    ) {
        Image(
            painter = painterResource(id = R.drawable.aral_logo),
            contentDescription = stringResource(R.string.app_logo),
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "FOX",
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = AralSerif)
            )
            Text(
                text = stringResource(R.string.fox_subtitle),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onExit) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.fox_back_aral))
        }
    }
}

@Composable
private fun FoxBottomBar(selected: Int, onSelect: (Int) -> Unit) {
    data class TabItem(val label: String, val icon: ImageVector)

    val tabs = listOf(
        TabItem(stringResource(R.string.fox_tab_home), Icons.Filled.Home),
        TabItem(stringResource(R.string.fox_tab_servers), Icons.Filled.Dns),
        TabItem(stringResource(R.string.fox_tab_accounts), Icons.Filled.Person),
        TabItem(stringResource(R.string.fox_tab_settings), Icons.Filled.Settings)
    )
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        tabs.forEachIndexed { index, item ->
            NavigationBarItem(
                selected = selected == index,
                onClick = { onSelect(index) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                icon = {
                    Icon(item.icon, contentDescription = item.label, modifier = Modifier.size(22.dp))
                },
                label = {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}

// ------------------------------------------------------------------- Home

@Composable
private fun FoxHomeTab(
    viewModel: AralViewModel,
    fox: FoxState,
    connState: ConnState,
    seconds: Long,
    onToggle: () -> Unit,
    onLogin: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenAccounts: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val up by viewModel.upSpeed.collectAsState()
    val down by viewModel.downSpeed.collectAsState()
    val active = fox.accounts.firstOrNull { it.active } ?: fox.accounts.firstOrNull()
    val recommended = stringResource(R.string.fox_recommended)

    fun retry() {
        scope.launch {
            withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (fox.starting || fox.error != null || !fox.running) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        if (fox.starting) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Text(
                                text = stringResource(R.string.fox_start_failed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (!fox.starting) {
                            TextButton(onClick = { retry() }) {
                                Text(stringResource(R.string.fox_retry))
                            }
                        }
                    }
                }
            }
        }

        // Firefox Account card.
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (active == null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.fox_signed_out),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onLogin) {
                            Text(stringResource(R.string.fox_sign_in))
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenAccounts() }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = active.email,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (active.active) {
                                Text(
                                    text = stringResource(R.string.fox_account_active),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PingGreen
                                )
                            }
                        }
                        if (active.usedPercent > 0.0) {
                            LinearProgressIndicator(
                                progress = { (active.usedPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = stringResource(
                                    R.string.fox_usage_percent,
                                    String.format("%.0f", active.usedPercent)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Connect hero.
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                ConnectButton(state = connState, seconds = seconds) { onToggle() }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (connState == ConnState.CONNECTED) R.string.fox_connected_to
                        else R.string.fox_disconnected
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (connState == ConnState.CONNECTED) PingGreen
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Current location.
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenServers() }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.fox_current_location),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (fox.selectedCountry.isBlank()) recommended
                            else fox.locationName.ifBlank { fox.selectedCountry },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(R.string.fox_change),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Live traffic.
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp, horizontal = 8.dp)
                ) {
                    FoxMetric(
                        Icons.Filled.ArrowDownward,
                        stringResource(R.string.download),
                        formatBytes(down),
                        PingGreen,
                        Modifier.weight(1f)
                    )
                    FoxMetric(
                        Icons.Filled.ArrowUpward,
                        stringResource(R.string.upload),
                        formatBytes(up),
                        MaterialTheme.colorScheme.primary,
                        Modifier.weight(1f)
                    )
                    FoxMetric(
                        Icons.Filled.Speed,
                        stringResource(R.string.fox_time),
                        durationText(seconds),
                        MaterialTheme.colorScheme.onSurfaceVariant,
                        Modifier.weight(1f)
                    )
                }
            }
        }

        // Active Fox server line.
        item {
            Text(
                text = if (fox.locations.isNotEmpty()) {
                    stringResource(R.string.fox_servers_title, fox.locations.size)
                } else stringResource(R.string.fox_servers_empty),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun FoxMetric(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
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
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
    }
}

// ----------------------------------------------------------------- Servers

@Composable
private fun FoxServersTab(fox: FoxState, viewModel: AralViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val recommended = stringResource(R.string.fox_recommended)

    val filtered = remember(fox.locations, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) fox.locations
        else fox.locations.filter {
            it.name.lowercase().contains(q) || it.code.lowercase().contains(q) ||
                it.city.lowercase().contains(q)
        }
    }

    fun selectLocation(loc: FoxLocation) {
        val target = if (loc.recommended) "" else loc.code
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { FoxManager.setLocation(target) }
            }
            result.onFailure {
                viewModel.postMessage(FoxManager.branded(it.message ?: context.getString(R.string.fox_failed)))
            }
        }
    }

    fun testAll() {
        if (testing) return
        testing = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { FoxManager.testLocations() }
            }
            testing = false
            result.onFailure {
                viewModel.postMessage(FoxManager.branded(it.message ?: context.getString(R.string.fox_failed)))
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.fox_server_search)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(onClick = { testAll() }, enabled = !testing) {
                if (testing) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(
                        if (testing) R.string.fox_ping_running else R.string.fox_ping_all
                    ),
                    maxLines = 1
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(
                        if (fox.locations.isEmpty()) R.string.fox_servers_empty
                        else R.string.fox_no_results
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 20.dp)
            ) {
                items(filtered, key = { it.code + "|" + it.recommended + "|" + it.server }) { loc ->
                    val selected = if (loc.recommended) fox.selectedCountry.isBlank()
                    else fox.selectedCountry.equals(loc.code, true)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectLocation(loc) }
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (loc.recommended) "⭐" else flagEmoji(loc.code),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.width(34.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (loc.recommended) recommended else loc.name,
                                style = MaterialTheme.typography.bodyLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = buildString {
                                if (loc.city.isNotBlank() && loc.city != loc.name) append(loc.city)
                                if (loc.server.isNotBlank()) {
                                    if (isNotEmpty()) append(" • ")
                                    append(loc.code)
                                    append(" ")
                                    append(loc.server.substringBefore(":443"))
                                }
                            }
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (loc.pingMs > 0) {
                            Text(
                                text = "${loc.pingMs} ms",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = when {
                                    loc.pingMs < 150 -> PingGreen
                                    loc.pingMs < 400 -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.error
                                }
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        if (selected) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Accounts

@Composable
private fun FoxAccountsTab(
    fox: FoxState,
    viewModel: AralViewModel,
    onAdd: () -> Unit,
    onSignInAgain: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmRemove by remember { mutableStateOf<FoxAccount?>(null) }

    fun run(action: suspend () -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { action() } }
            result.onFailure {
                viewModel.postMessage(FoxManager.branded(it.message ?: context.getString(R.string.fox_failed)))
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.fox_tab_accounts),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.fox_add_account_short))
            }
        }

        if (fox.accounts.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.fox_accounts_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onAdd) {
                        Text(stringResource(R.string.fox_add_account))
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(fox.accounts, key = { it.id }) { acc ->
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = acc.email,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val activeLabel = stringResource(R.string.fox_account_active)
                                    val info = if (acc.active) activeLabel else acc.status
                                    Text(
                                        text = info.ifBlank { "-" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (acc.active) PingGreen
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = acc.enabled,
                                    onCheckedChange = { value ->
                                        run { FoxManager.setAccountEnabled(acc.id, value) }
                                    }
                                )
                                IconButton(onClick = { confirmRemove = acc }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.fox_delete_account),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }

                            if (acc.usedPercent > 0.0) {
                                LinearProgressIndicator(
                                    progress = { (acc.usedPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = stringResource(
                                        R.string.fox_usage_percent,
                                        String.format("%.0f", acc.usedPercent)
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (!acc.active) {
                                    TextButton(onClick = {
                                        run { FoxManager.activateAccount(acc.id) }
                                    }) {
                                        Text(stringResource(R.string.fox_activate))
                                    }
                                }
                                TextButton(onClick = {
                                    run { FoxManager.refreshAccount(acc.id) }
                                }) {
                                    Text(stringResource(R.string.fox_refresh_account))
                                }
                                if (acc.hasPassword) {
                                    TextButton(onClick = { onSignInAgain(acc.id) }) {
                                        Text(stringResource(R.string.fox_signin_again))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmRemove?.let { acc ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text(stringResource(R.string.fox_delete_account)) },
            text = { Text(stringResource(R.string.fox_delete_account_confirm, acc.email)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = null
                    run { FoxManager.removeAccount(acc.id) }
                }) {
                    Text(stringResource(R.string.fox_delete_account))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) {
                    Text(stringResource(R.string.fox_cancel))
                }
            }
        )
    }
}

// ---------------------------------------------------------------- Settings

@Composable
private fun FoxSettingsTab(fox: FoxState) {
    val scope = rememberCoroutineScope()
    var transport by remember { mutableStateOf("h2") }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            val cfg = withContext(Dispatchers.IO) {
                runCatching { FoxManager.coreConfig() }.getOrNull()
            }
            if (cfg != null) {
                transport = cfg.optJSONObject("proxy")?.optString("transport")
                    ?.takeIf { it.isNotBlank() } ?: "h2"
            }
            loaded = true
        }
    }

    LaunchedEffect(Unit) { load() }

    fun saveTransport(value: String) {
        if (saving || value == transport) return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cfg = FoxManager.coreConfig()
                    cfg.optJSONObject("proxy")?.put("transport", value)
                    FoxManager.saveCoreConfig(cfg)
                }
            }
            saving = false
            result.onSuccess {
                transport = value
            }
        }
    }

    fun resetSettings() {
        if (saving) return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { FoxManager.resetCoreSettings() }
            }
            saving = false
            result.onSuccess {
                load()
            }
        }
    }

    val transports = listOf(
        "h2" to R.string.fox_transport_h2,
        "h3" to R.string.fox_transport_h3,
        "h1" to R.string.fox_transport_h1
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = stringResource(R.string.fox_settings_connection),
                style = MaterialTheme.typography.titleMedium
            )
        }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Text(
                        text = stringResource(R.string.fox_transport),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                    transports.forEach { (value, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !saving) { saveTransport(value) }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            RadioButton(
                                selected = transport == value,
                                onClick = { saveTransport(value) },
                                enabled = !saving
                            )
                            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        item {
            OutlinedButton(
                onClick = { resetSettings() },
                enabled = !saving && loaded,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (saving) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.fox_settings_reset))
            }
        }

        item {
            Text(
                text = stringResource(R.string.fox_tab_settings),
                style = MaterialTheme.typography.titleMedium
            )
        }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showLogs = true }
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.fox_logs),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(Icons.Filled.ChevronRight, contentDescription = null)
                    }
                }
            }
        }

        item {
            Text(
                text = stringResource(R.string.fox_about),
                style = MaterialTheme.typography.titleMedium
            )
        }
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.fox_version, BuildConfig.VERSION_NAME),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(R.string.fox_about_core),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (fox.running) {
                        Text(
                            text = stringResource(R.string.fox_recommended) + ": " + fox.locationName.ifBlank { "-" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showLogs) {
        FoxLogsDialog(onDismiss = { showLogs = false })
    }
}

@Composable
private fun FoxLogsDialog(onDismiss: () -> Unit) {
    var entries by remember { mutableStateOf<List<FoxLogEntry>?>(null) }

    LaunchedEffect(Unit) {
        entries = withContext(Dispatchers.IO) {
            runCatching { FoxManager.logs() }.getOrDefault(emptyList())
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.fox_logs_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.fox_close))
                    }
                }
                val list = entries
                if (list == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    }
                } else if (list.isEmpty()) {
                    Text(
                        text = stringResource(R.string.fox_logs_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(list.takeLast(120)) { entry ->
                            Text(
                                text = "[${entry.level}] ${entry.message}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = if (entry.level.equals("error", true)) {
                                    MaterialTheme.colorScheme.error
                                } else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

