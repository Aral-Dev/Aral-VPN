package com.aral.vpn.ui.screens

import android.app.Activity
import android.content.Context
import android.net.VpnService
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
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
import com.aral.vpn.fox.FoxUsage
import com.aral.vpn.ui.AppMethod
import com.aral.vpn.ui.components.AralTopBar
import com.aral.vpn.ui.components.ConnectButton
import com.aral.vpn.ui.components.DepthSurface
import com.aral.vpn.ui.components.GlassNavBar
import com.aral.vpn.ui.components.GlassNavItem
import com.aral.vpn.ui.components.CountryFlagCard
import com.aral.vpn.ui.components.countryName
import com.aral.vpn.ui.components.ThemeToggle
import com.aral.vpn.ui.theme.AralSerif
import com.aral.vpn.ui.theme.PingGreen
import com.aral.vpn.ui.theme.PingYellow
import com.aral.vpn.viewmodel.AralViewModel
import com.aral.vpn.viewmodel.ConnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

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

/** Volume in bytes for people, e.g. "12.4 GB" (not a speed). */
private fun foxBytes(bytes: Long): String {
    if (bytes <= 0L) return "0"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return if (index == 0) "$bytes B"
    else String.format(Locale.US, "%.1f %s", value, units[index])
}

/** "2026-01-31T…Z" → "2026/01/31"; an unknown format is shown as the date part. */
private fun resetDateText(iso: String): String {
    if (iso.isBlank()) return ""
    val date = runCatching {
        java.time.OffsetDateTime.parse(iso).toLocalDate()
    }.getOrNull() ?: runCatching {
        java.time.LocalDateTime.parse(iso).toLocalDate()
    }.getOrNull()
    return if (date != null) {
        String.format(Locale.US, "%04d/%02d/%02d", date.year, date.monthValue, date.dayOfMonth)
    } else iso.take(10)
}

/**
 * FOX: the Firefox VPN as a second app inside ARAL. It has its own bottom
 * tabs (Home, Servers, Accounts, Settings) in ARAL's look, runs the bundled
 * Firefox VPN core, and signs in with a Firefox Account using the reference
 * app's own sign-in flow.
 */
@Composable
fun FoxAppScreen(viewModel: AralViewModel, onSelectMethod: (AppMethod) -> Unit = {}) {
    val onExit = { onSelectMethod(AppMethod.ARAL) }
    val context = LocalContext.current
    val fox by FoxManager.state.collectAsState()
    val connState by viewModel.connState.collectAsState()
    val seconds by viewModel.timerSeconds.collectAsState()
    val message by viewModel.message.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showLogin by remember { mutableStateOf(false) }
    var loginAccountId by remember { mutableStateOf<String?>(null) }

    // Back closes the FOX login first; only a second back leaves FOX.
    BackHandler {
        if (showLogin) {
            showLogin = false
            loginAccountId = null
        } else {
            onExit()
        }
    }

    // Starts the bundled core once, then keeps its state fresh: accounts and
    // locations that the core detects later show up without a button, and a
    // core that stopped is started again.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
        while (isActive) {
            delay(5000)
            withContext(Dispatchers.IO) {
                val cur = FoxManager.state.value
                if (cur.running && FoxManager.isAlive()) {
                    FoxManager.ensureWarp(context)
                    FoxManager.refresh()
                } else if (!cur.starting) {
                    FoxManager.ensureStarted(context)
                    FoxManager.ensureWarp(context)
                }
            }
        }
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
            FoxHeader(viewModel, onSelectMethod)
            Crossfade(
                targetState = tab,
                animationSpec = tween(durationMillis = 200),
                label = "foxTabs",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { current ->
                Box(Modifier.fillMaxSize()) {
                    when (current) {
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
                        else -> FoxSettingsTab(fox, viewModel)
                    }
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
private fun FoxHeader(viewModel: AralViewModel, onSelectMethod: (AppMethod) -> Unit) {
    val settings by viewModel.settings.collectAsState()
    AralTopBar(
        title = stringResource(R.string.app_name),
        subtitle = stringResource(R.string.fox_title) + " · " + stringResource(R.string.fox_subtitle),
        method = AppMethod.FOX,
        darkTheme = settings.darkTheme,
        onToggleTheme = { viewModel.toggleTheme() },
        onSelectMethod = onSelectMethod,
        leading = {
            Image(
                painter = painterResource(id = R.drawable.aral_logo),
                contentDescription = stringResource(R.string.app_logo),
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
            )
        }
    )
}

@Composable
private fun FoxBottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf(
        GlassNavItem(stringResource(R.string.fox_tab_home), Icons.Filled.Home),
        GlassNavItem(stringResource(R.string.fox_tab_servers), Icons.Filled.Dns),
        GlassNavItem(stringResource(R.string.fox_tab_accounts), Icons.Filled.Person),
        GlassNavItem(stringResource(R.string.fox_tab_settings), Icons.Filled.Settings)
    )
    GlassNavBar(items = tabs, selected = selected, onSelect = onSelect)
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
    val selfGeo by viewModel.selfGeo.collectAsState()

    fun retry() {
        scope.launch {
            withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
        }
    }

    // The Fox exit country's flag as a dot matrix (like the ARAL Home tab).
    val selectedLoc = fox.locations.firstOrNull {
        if (fox.selectedCountry.isBlank()) it.recommended else it.code.equals(fox.selectedCountry, true)
    }
    val flagCode = selectedLoc?.code?.ifBlank { null } ?: fox.selectedCountry.ifBlank { null }
    val flagName = if (fox.selectedCountry.isBlank()) recommended
        else fox.locationName.ifBlank { fox.selectedCountry }
    val flagSub = selectedLoc?.let { loc ->
        listOfNotNull(
            loc.city.takeIf { it.isNotBlank() && it != loc.name },
            loc.server.takeIf { it.isNotBlank() }?.let { "${loc.code} ${it.substringBefore(":443")}" }
        ).joinToString(" • ").ifBlank { null }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Country hero: the FOX exit country while connected; while the VPN
        // is off the user's own detected country (flag, city, IP, ISP).
        item {
            val connected = connState == ConnState.CONNECTED
            val connecting = connState == ConnState.CONNECTING
            val tunnelActive = connected || connecting
            val self = selfGeo
            val heroCode = if (tunnelActive) flagCode ?: self?.code else self?.code ?: flagCode
            val foxCountry = countryName(flagCode)
            val selfCountry = countryName(self?.code)
            val heroTitle = if (tunnelActive) {
                foxCountry.ifBlank { flagName }
            } else {
                selfCountry.ifBlank { stringResource(R.string.app_name) }
            }
            val heroSub = when {
                tunnelActive -> listOfNotNull(
                    flagName.takeIf { foxCountry.isNotBlank() },
                    flagSub
                ).joinToString(" • ").ifBlank { flagName }
                self == null -> stringResource(R.string.hero_detecting)
                else -> listOfNotNull(
                    self.city.takeIf { it.isNotBlank() },
                    self.ip.takeIf { it.isNotBlank() }
                ).joinToString(" • ").ifBlank { stringResource(R.string.hero_own_network) }
            }
            val heroDetail = if (tunnelActive) null else self?.let { loc ->
                listOfNotNull(
                    loc.isp.takeIf { it.isNotBlank() },
                    stringResource(R.string.hero_tap_connect_hint)
                ).joinToString(" • ")
            }
            CountryFlagCard(
                countryCode = heroCode,
                eyebrow = stringResource(
                    if (tunnelActive) R.string.hero_exit_location
                    else R.string.hero_your_location
                ),
                title = heroTitle,
                subtitle = heroSub,
                detail = heroDetail,
                statusText = stringResource(
                    when (connState) {
                        ConnState.CONNECTED -> R.string.status_connected
                        ConnState.CONNECTING -> R.string.status_connecting
                        ConnState.STOPPING -> R.string.status_stopping
                        ConnState.DISCONNECTED -> R.string.status_disconnected
                    }
                ),
                active = connected,
                connecting = connecting,
                pingText = if (tunnelActive) selectedLoc?.pingMs?.takeIf { it > 0 }?.let { "$it ms" } else null
            )
        }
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

        // Connect hero.
        item {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    ConnectButton(state = connState, seconds = seconds) { onToggle() }
                }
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
            DepthSurface(
                shape = RoundedCornerShape(18.dp),
                elevation = 8.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenServers() }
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
            DepthSurface(shape = RoundedCornerShape(20.dp), elevation = 8.dp) {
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

        // Firefox Account card (under the download/upload counters).
        item {
            FoxAccountCard(active = active, onOpenAccounts = onOpenAccounts, onLogin = onLogin)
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

/** 0 = lowest ping, 1 = name, 2 = recommended first. */
private const val SORT_PING = 0
private const val SORT_NAME = 1
private const val SORT_RECOMMENDED = 2

/** Core ping errors that have a clear action for the user. */
private fun foxPingError(context: Context, message: String?): String {
    val raw = message.orEmpty()
    val low = raw.lowercase()
    return when {
        low.contains("no enabled account") || low.contains("no accounts") ->
            context.getString(R.string.fox_ping_no_account)
        low.contains("credential was rejected") || low.contains("sign the account in again") ->
            context.getString(R.string.fox_ping_reauth)
        else -> FoxManager.branded(raw).ifBlank { context.getString(R.string.fox_failed) }
    }
}

@Composable
private fun FoxServersTab(fox: FoxState, viewModel: AralViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pinging by FoxManager.pinging.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var sortMode by rememberSaveable { mutableIntStateOf(SORT_PING) }
    var updating by remember { mutableStateOf(false) }
    val recommended = stringResource(R.string.fox_recommended)

    // Automatic latency test: once when the list has no figures, and again
    // only after the figures get old (see FoxManager.needsPing). It is not
    // a fresh pass: the core keeps slow locations' last figure and skips
    // them for a while, so opening the tab stays quick. Results stream in
    // one by one through FoxManager.state.
    fun warnIfNobodyAnswered() {
        if (FoxManager.pinging.value) return
        val locs = FoxManager.state.value.locations
        if (locs.isNotEmpty() && locs.none { it.pingMs > 0L }) {
            viewModel.postMessage(context.getString(R.string.fox_ping_none))
        }
    }

    LaunchedEffect(fox.running, fox.locations.size, fox.accounts.size) {
        if (!fox.running || fox.locations.isEmpty() || fox.accounts.isEmpty()) return@LaunchedEffect
        if (FoxManager.needsPing(fox.locations)) {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    FoxManager.awaitWarp(context, 25_000L)
                    FoxManager.testLocations(fresh = false)
                }
            }
            result.onSuccess { warnIfNobodyAnswered() }
            result.onFailure {
                viewModel.postMessage(foxPingError(context, it.message))
            }
        }
    }

    // While the tab stays open, stale pings are measured again by themselves
    // (never a fresh pass: the core skips slow locations).
    LaunchedEffect(fox.running, fox.accounts.size) {
        while (isActive) {
            delay(30_000)
            val cur = FoxManager.state.value
            if (!cur.running || cur.accounts.isEmpty() || cur.locations.isEmpty()) continue
            if (FoxManager.needsPing(cur.locations) && !FoxManager.pinging.value) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        FoxManager.awaitWarp(context, 25_000L)
                        FoxManager.testLocations(fresh = false)
                    }
                }
            }
        }
    }

    val filtered = remember(fox.locations, query, sortMode, pinging) {
        val q = query.trim().lowercase()
        val base = if (q.isEmpty()) fox.locations else fox.locations.filter {
            it.name.lowercase().contains(q) || it.code.lowercase().contains(q) ||
                it.city.lowercase().contains(q)
        }
        when {
            // While a test runs, rows keep their place and update in place,
            // so the list does not jump under the finger for every result.
            pinging -> base
            sortMode == SORT_NAME -> base.sortedWith(
                compareBy<FoxLocation> { if (it.recommended) 0 else 1 }
                    .thenBy { it.name.lowercase() }
            )
            sortMode == SORT_RECOMMENDED -> base.sortedWith(
                compareBy<FoxLocation> { if (it.recommended) 0 else 1 }
                    .thenBy { it.name.lowercase() }
            )
            else -> base.sortedWith(
                compareBy<FoxLocation> { loc ->
                    when {
                        loc.pingMs > 0 -> 0
                        loc.pingError.isNotBlank() -> 2
                        else -> 1
                    }
                }
                    .thenBy { if (it.pingMs > 0) it.pingMs else Long.MAX_VALUE }
                    .thenBy { if (it.recommended) 0 else 1 }
                    .thenBy { it.name.lowercase() }
            )
        }
    }

    fun selectLocation(loc: FoxLocation) {
        val target = if (loc.recommended) "" else loc.code
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { FoxManager.setLocation(target) }
            }
            result.onFailure {
                viewModel.postMessage(
                    FoxManager.branded(it.message ?: context.getString(R.string.fox_failed))
                )
            }
        }
    }

    fun testAll() {
        // Manual ping always works: a tap while a test is running stops it
        // and starts one fresh pass at once (no waiting for slow locations).
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // Pick up an account or a new core state before testing,
                    // through the WARP tunnel when Mozilla is blocked.
                    FoxManager.awaitWarp(context, 25_000L)
                    FoxManager.refresh()
                    FoxManager.testLocations(fresh = true)
                }
            }
            result.onSuccess { warnIfNobodyAnswered() }
            result.onFailure {
                viewModel.postMessage(foxPingError(context, it.message))
            }
        }
    }

    fun updateAll() {
        // Update: reload accounts, locations and settings now, check every
        // account again with Firefox in the background, then run a fresh
        // ping pass at once (a running pass is replaced, not waited for).
        if (updating) return
        updating = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!FoxManager.ensureStarted(context)) {
                        error(FoxManager.state.value.error ?: context.getString(R.string.fox_failed))
                    }
                    FoxManager.awaitWarp(context, 25_000L)
                    FoxManager.refresh()
                }
            }
            result.onFailure {
                updating = false
                viewModel.postMessage(foxPingError(context, it.message))
            }
            if (result.isFailure) return@launch
            scope.launch(Dispatchers.IO) {
                runCatching { FoxManager.recheckAccounts() }
            }
            updating = false
            testAll()
        }
    }

    Column(Modifier.fillMaxSize()) {
        // Compact toolbar: search field, sort, update, ping (40dp controls
        // leave room for the search field on narrow screens).
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
        ) {
            FoxSearchField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f)
            )
            FoxSortButton(sortMode) { sortMode = it }
            FilledTonalIconButton(
                onClick = { updateAll() },
                enabled = !updating,
                shape = RoundedCornerShape(13.dp),
                modifier = Modifier.size(40.dp)
            ) {
                if (updating) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.fox_update),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            FilledTonalIconButton(
                onClick = { testAll() },
                enabled = fox.running,
                shape = RoundedCornerShape(13.dp),
                modifier = Modifier.size(40.dp)
            ) {
                if (pinging) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(
                        Icons.Filled.Speed,
                        contentDescription = stringResource(R.string.fox_ping_all),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 2.dp)
        ) {
            val noAccount = !pinging && fox.running && fox.accounts.isEmpty()
            Text(
                text = when {
                    pinging -> if (fox.pingTotal > 0) {
                        stringResource(R.string.fox_ping_progress, fox.pingDone, fox.pingTotal)
                    } else {
                        stringResource(R.string.fox_ping_running)
                    }
                    noAccount -> stringResource(R.string.fox_ping_no_account)
                    else -> stringResource(R.string.fox_servers_count, filtered.size)
                },
                style = MaterialTheme.typography.labelSmall,
                color = when {
                    pinging -> MaterialTheme.colorScheme.primary
                    noAccount -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.code + "|" + it.recommended + "|" + it.server }) { loc ->
                    val selected = if (loc.recommended) fox.selectedCountry.isBlank()
                    else fox.selectedCountry.equals(loc.code, true)
                    val scheme = MaterialTheme.colorScheme
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) scheme.primary.copy(alpha = 0.14f)
                        else scheme.surfaceVariant.copy(alpha = 0.55f),
                        border = if (selected) BorderStroke(1.dp, scheme.primary.copy(alpha = 0.5f))
                        else BorderStroke(1.dp, scheme.outline.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { selectLocation(loc) }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(scheme.surface.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (loc.recommended) "⭐" else flagEmoji(loc.code),
                                    fontSize = 18.sp
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = if (loc.recommended) recommended else loc.name,
                                    style = MaterialTheme.typography.titleSmall,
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
                                        color = scheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            val waiting = loc.code.uppercase() in fox.pendingPings
                            if (waiting) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            } else if (loc.pingMs > 0) {
                                val pingColor = when {
                                    loc.pingMs < 150 -> PingGreen
                                    loc.pingMs < 400 -> scheme.primary
                                    else -> scheme.error
                                }
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = pingColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = "${loc.pingMs} ms",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace
                                        ),
                                        color = pingColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        maxLines = 1
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                            } else if (loc.pingError.isNotBlank()) {
                                Text(
                                    text = "—",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            if (selected) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = scheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FoxSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Search
        ),
        keyboardActions = KeyboardActions(onSearch = {}),
        modifier = modifier,
        decorationBox = { inner ->
            Surface(
                shape = RoundedCornerShape(13.dp),
                color = scheme.surfaceVariant.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.3f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .padding(start = 10.dp, end = 2.dp)
                ) {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (value.isEmpty()) {
                            Text(
                                text = stringResource(R.string.fox_server_search),
                                style = MaterialTheme.typography.bodyMedium,
                                color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        inner()
                    }
                    if (value.isNotEmpty()) {
                        IconButton(
                            onClick = { onValueChange("") },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.fox_clear_search),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun FoxSortButton(selected: Int, onSelect: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Box {
        Surface(
            shape = RoundedCornerShape(13.dp),
            color = scheme.surfaceVariant.copy(alpha = 0.6f),
            border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.3f)),
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(13.dp))
                .clickable { open = true }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.SwapVert,
                    contentDescription = stringResource(R.string.fox_sort),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                SORT_PING to R.string.fox_sort_ping,
                SORT_NAME to R.string.fox_sort_name,
                SORT_RECOMMENDED to R.string.fox_sort_recommended
            ).forEach { (mode, label) ->
                DropdownMenuItem(
                    text = { Text(stringResource(label), style = MaterialTheme.typography.bodyMedium) },
                    trailingIcon = {
                        if (selected == mode) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onSelect(mode)
                    }
                )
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

    // A quota figure a day old or more is read again from Firefox when the
    // accounts list opens (the same rule as the reference app).
    LaunchedEffect(fox.running, fox.accounts.size) {
        if (!fox.running || fox.accounts.isEmpty()) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching { FoxManager.refreshStaleQuotas() }
        }
    }

    fun run(action: suspend () -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { action() } }
            result.onFailure {
                viewModel.postMessage(
                    FoxManager.branded(it.message ?: context.getString(R.string.fox_failed))
                )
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
                item {
                    FoxAccountsSummary(fox.accounts)
                }
                items(fox.accounts, key = { it.id }) { acc ->
                    DepthSurface(shape = RoundedCornerShape(22.dp), elevation = 10.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FoxAvatar(email = acc.email, size = 36)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = acc.email,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val activeLabel = stringResource(R.string.fox_account_active)
                                    val info = if (acc.active) activeLabel
                                    else acc.reason.ifBlank { acc.status }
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

                            FoxUsageBlock(acc.usage, acc.usedPercent)

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(0.dp)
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

/** Quota card for one Firefox Account: big used figure, percent, bar and totals. */
@Composable
private fun FoxUsageBlock(
    usage: FoxUsage?,
    fallbackPercent: Double,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when {
            usage == null -> Text(
                text = stringResource(R.string.fox_usage_unknown),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
            usage.unlimited -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.AllInclusive,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.fox_usage_unlimited),
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.primary,
                        modifier = Modifier.weight(1f)
                    )
                }
                LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50)),
                    color = scheme.primary,
                    trackColor = scheme.surface.copy(alpha = 0.6f)
                )
            }
            usage.limitBytes > 0L -> {
                val pct = usage.usedPercent
                val bar = when {
                    pct >= 90.0 -> scheme.error
                    pct >= 70.0 -> PingYellow
                    else -> PingGreen
                }
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.fox_usage_used),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                        Text(
                            text = foxBytes(usage.usedBytes),
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurface,
                            maxLines = 1
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = String.format(Locale.US, "%d%%", pct.roundToInt()),
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
                            color = bar
                        )
                        Text(
                            text = stringResource(R.string.fox_usage_rate),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { (pct / 100.0).toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50)),
                    color = bar,
                    trackColor = scheme.surface.copy(alpha = 0.6f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FoxStatChip(
                        label = stringResource(R.string.fox_usage_remaining),
                        value = foxBytes(usage.remainingBytes),
                        tint = bar,
                        modifier = Modifier.weight(1f)
                    )
                    FoxStatChip(
                        label = stringResource(R.string.fox_usage_total),
                        value = foxBytes(usage.limitBytes),
                        tint = scheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (usage.resetAt.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Event,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = stringResource(
                                R.string.fox_usage_reset,
                                resetDateText(usage.resetAt)
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
            else -> Text(
                text = stringResource(R.string.fox_usage_unknown),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

/** Small rounded figure box used inside the usage cards. */
@Composable
private fun FoxStatChip(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surface.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
            color = tint,
            maxLines = 1
        )
    }
}

/** Round avatar showing the first letter of the account email. */
@Composable
private fun FoxAvatar(email: String, size: Int = 34) {
    val scheme = MaterialTheme.colorScheme
    val initial = email.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(scheme.primary.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleSmall,
            color = scheme.primary
        )
    }
}

/** Compact Firefox Account card on the Fox home tab. */
@Composable
private fun FoxAccountCard(
    active: FoxAccount?,
    onOpenAccounts: () -> Unit,
    onLogin: () -> Unit
) {
    DepthSurface(shape = RoundedCornerShape(20.dp), elevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
        if (active == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FoxAvatar(email = active.email, size = 34)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = active.email,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (active.active) {
                            Text(
                                text = stringResource(R.string.fox_account_active),
                                style = MaterialTheme.typography.labelSmall,
                                color = PingGreen
                            )
                        }
                    }
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                FoxUsageBlock(active.usage, active.usedPercent)
            }
        }
    }
}

/** Combined usage of every enabled account, shown above the account cards. */
@Composable
private fun FoxAccountsSummary(accounts: List<FoxAccount>) {
    val scheme = MaterialTheme.colorScheme
    val enabled = accounts.filter { it.enabled }
    val unlimited = enabled.any { it.usage?.unlimited == true }
    val totalLimit = enabled.sumOf { it.usage?.limitBytes ?: 0L }
    val totalLeft = enabled.sumOf { it.usage?.remainingBytes ?: 0L }
    DepthSurface(shape = RoundedCornerShape(22.dp), elevation = 10.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Groups,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.fox_accounts_summary_title, accounts.size),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.fox_accounts_enabled, enabled.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = PingGreen
                )
            }
            if (unlimited) {
                Text(
                    text = stringResource(R.string.fox_usage_unlimited),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.primary
                )
            } else if (totalLimit > 0L) {
                val pct = ((totalLimit - totalLeft).toDouble() * 100.0 / totalLimit)
                    .coerceIn(0.0, 100.0)
                val bar = when {
                    pct >= 90.0 -> scheme.error
                    pct >= 70.0 -> PingYellow
                    else -> PingGreen
                }
                LinearProgressIndicator(
                    progress = { (pct / 100.0).toFloat() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(50)),
                    color = bar,
                    trackColor = scheme.surface.copy(alpha = 0.6f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FoxStatChip(
                        label = stringResource(R.string.fox_usage_remaining),
                        value = foxBytes(totalLeft),
                        tint = bar,
                        modifier = Modifier.weight(1f)
                    )
                    FoxStatChip(
                        label = stringResource(R.string.fox_usage_total),
                        value = foxBytes(totalLimit),
                        tint = scheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.fox_usage_unknown),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Settings

private const val ADS_RULE = "geosite:category-ads-all"

private val FOX_DNS_PRESETS: List<Pair<String, List<String>>> = listOf(
    "system" to emptyList(),
    "auto" to listOf(
        "https://1.1.1.1/dns-query",
        "https://8.8.8.8/dns-query",
        "https://9.9.9.9/dns-query"
    ),
    "cloudflare" to listOf("https://1.1.1.1/dns-query", "https://1.0.0.1/dns-query"),
    "google" to listOf("https://8.8.8.8/dns-query", "https://8.8.4.4/dns-query"),
    "quad9" to listOf("https://9.9.9.9/dns-query", "https://149.112.112.112/dns-query"),
    "cloudflare_dot" to listOf("tls://1.1.1.1", "tls://1.0.0.1")
)

private fun getJsonPath(cfg: JSONObject?, path: List<String>): Any? {
    var cur: JSONObject = cfg ?: return null
    for (i in 0 until path.size - 1) {
        cur = cur.optJSONObject(path[i]) ?: return null
    }
    val value = cur.opt(path.last()) ?: return null
    return if (value == JSONObject.NULL) null else value
}

private fun strAt(cfg: JSONObject?, path: List<String>, def: String = ""): String =
    (getJsonPath(cfg, path) as? String)?.takeIf { it.isNotBlank() } ?: def

private fun boolAt(cfg: JSONObject?, path: List<String>, def: Boolean = false): Boolean =
    getJsonPath(cfg, path) as? Boolean ?: def

private fun listAt(cfg: JSONObject?, path: List<String>): List<String> {
    val arr = getJsonPath(cfg, path) as? JSONArray ?: return emptyList()
    return (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
}

private fun setJsonPath(root: JSONObject, path: List<String>, value: Any?) {
    var cur = root
    for (i in 0 until path.size - 1) {
        cur = cur.optJSONObject(path[i]) ?: JSONObject().also { cur.put(path[i], it) }
    }
    val key = path.last()
    if (value == null) cur.remove(key) else cur.put(key, value)
}

@Composable
private fun FoxSettingsTab(fox: FoxState, viewModel: AralViewModel) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<JSONObject?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var customDns by remember { mutableStateOf(false) }
    var mtuText by remember(config) {
        mutableStateOf(
            ((getJsonPath(config, listOf("tun", "mtu")) as? Number)?.toInt() ?: 0)
                .takeIf { it > 0 }?.toString().orEmpty()
        )
    }
    var dnsText by remember(config) {
        mutableStateOf(listAt(config, listOf("dns", "servers")).joinToString("\n"))
    }

    fun load() {
        scope.launch {
            val cfg = withContext(Dispatchers.IO) {
                runCatching { FoxManager.coreConfig() }.getOrNull()
            }
            config = cfg
            loaded = true
        }
    }

    LaunchedEffect(fox.running) { load() }

    fun save(
        updates: List<Pair<List<String>, Any?>>,
        done: ((JSONObject) -> Unit)? = null
    ) {
        if (saving) return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cfg = FoxManager.coreConfig()
                    for ((path, value) in updates) setJsonPath(cfg, path, value)
                    FoxManager.saveCoreConfig(cfg)
                    cfg
                }
            }
            saving = false
            result.onSuccess { cfg ->
                config = cfg
                done?.invoke(cfg)
            }.onFailure {
                viewModel.postMessage(
                    FoxManager.branded(it.message ?: context.getString(R.string.fox_failed))
                )
            }
        }
    }

    fun resetAll() {
        if (saving) return
        saving = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    FoxManager.resetCoreSettings()
                    FoxManager.coreConfig()
                }
            }
            saving = false
            result.onSuccess { cfg ->
                config = cfg
                customDns = false
                viewModel.postMessage(context.getString(R.string.fox_settings_reset_all_done))
            }.onFailure {
                viewModel.postMessage(
                    FoxManager.branded(it.message ?: context.getString(R.string.fox_failed))
                )
            }
        }
    }

    val cfg = config
    val editable = !saving && cfg != null
    val transport = strAt(cfg, listOf("proxy", "transport"), "h2")
        .takeIf { it == "h1" || it == "h2" || it == "h3" } ?: "h2"
    val ipVersion = strAt(cfg, listOf("proxy", "ip_version"), "auto").let { v ->
        if (v in listOf("auto", "dual", "ipv6_first", "ipv4", "ipv6")) v else "auto"
    }
    val dnsPreset = if (customDns) "custom" else currentDnsPreset(cfg)
    val blockAds = listAt(cfg, listOf("routing", "block")).any { it.trim().equals(ADS_RULE, true) }
    val routingOn = boolAt(cfg, listOf("routing", "enabled"), true)
    val resolveDomains = boolAt(cfg, listOf("routing", "resolve_domains"), false)
    val dnsFallback = boolAt(cfg, listOf("dns", "fallback_to_system"), false)

    val transportOptions = listOf(
        "h1" to stringResource(R.string.fox_transport_h1),
        "h2" to stringResource(R.string.fox_transport_h2),
        "h3" to stringResource(R.string.fox_transport_h3)
    )
    val transportLabel = transportOptions.firstOrNull { it.first == transport }?.second.orEmpty()
    val ipOptions = listOf(
        "auto" to stringResource(R.string.fox_ip_auto),
        "dual" to stringResource(R.string.fox_ip_dual),
        "ipv6_first" to stringResource(R.string.fox_ip_v6_first),
        "ipv4" to stringResource(R.string.fox_ip_v4),
        "ipv6" to stringResource(R.string.fox_ip_v6)
    )
    val ipLabel = ipOptions.firstOrNull { it.first == ipVersion }?.second.orEmpty()
    val dnsOptions = listOf(
        "system" to stringResource(R.string.fox_dns_system),
        "auto" to stringResource(R.string.fox_dns_auto),
        "cloudflare" to "Cloudflare",
        "google" to "Google",
        "quad9" to "Quad9",
        "cloudflare_dot" to "Cloudflare (DoT)",
        "custom" to stringResource(R.string.fox_dns_custom)
    )
    val dnsLabel = dnsOptions.firstOrNull { it.first == dnsPreset }?.second.orEmpty()
    val saveDone: (JSONObject) -> Unit = {
        viewModel.postMessage(context.getString(R.string.fox_save_done))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!loaded) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                }
            }
        } else if (cfg == null) {
            item {
                FoxCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.fox_settings_unavailable),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { load() }) {
                            Text(stringResource(R.string.fox_retry))
                        }
                    }
                }
            }
        } else {
            // -------------------------------------------------- Connection
            item { FoxSectionTitle(stringResource(R.string.fox_settings_connection)) }
            item {
                FoxCard {
                    FoxChoiceRow(
                        label = stringResource(R.string.fox_transport),
                        selected = transport,
                        valueText = transportLabel,
                        options = transportOptions,
                        enabled = editable,
                        onSelect = { value ->
                            save(listOf(listOf("proxy", "transport") to value), saveDone)
                        }
                    )
                    FoxRowDivider()
                    FoxChoiceRow(
                        label = stringResource(R.string.fox_ip_version),
                        selected = ipVersion,
                        valueText = ipLabel,
                        options = ipOptions,
                        enabled = editable,
                        onSelect = { value ->
                            save(listOf(listOf("proxy", "ip_version") to value), saveDone)
                        }
                    )
                    FoxRowDivider()
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = mtuText,
                                onValueChange = { input ->
                                    mtuText = input.filter { it.isDigit() }.take(4)
                                },
                                label = { Text(stringResource(R.string.fox_mtu)) },
                                singleLine = true,
                                enabled = editable,
                                shape = RoundedCornerShape(14.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val text = mtuText.trim()
                                    val value = text.toIntOrNull()
                                    if (text.isNotEmpty() && (value == null || value !in 1280..9000)) {
                                        viewModel.postMessage(
                                            context.getString(R.string.fox_mtu_invalid)
                                        )
                                        return@Button
                                    }
                                    save(listOf(listOf("tun", "mtu") to (value ?: 0)), saveDone)
                                },
                                enabled = editable
                            ) {
                                Text(stringResource(R.string.save))
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.fox_mtu_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // --------------------------------------------------------- DNS
            item { FoxSectionTitle(stringResource(R.string.fox_dns)) }
            item {
                FoxCard {
                    FoxChoiceRow(
                        label = stringResource(R.string.fox_dns_preset),
                        selected = dnsPreset,
                        valueText = dnsLabel,
                        options = dnsOptions,
                        enabled = editable,
                        onSelect = { value ->
                            if (value == "custom") {
                                customDns = true
                            } else {
                                customDns = false
                                val servers = FOX_DNS_PRESETS
                                    .firstOrNull { it.first == value }?.second.orEmpty()
                                save(
                                    listOf(listOf("dns", "servers") to JSONArray(servers)),
                                    saveDone
                                )
                            }
                        }
                    )
                    if (dnsPreset == "custom") {
                        FoxRowDivider()
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = dnsText,
                                onValueChange = { dnsText = it },
                                label = { Text(stringResource(R.string.fox_dns_custom)) },
                                supportingText = {
                                    Text(
                                        text = stringResource(R.string.fox_dns_custom_hint),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                enabled = editable,
                                minLines = 3,
                                maxLines = 6,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    val servers = dnsText
                                        .split('\n', ',')
                                        .map { it.trim() }
                                        .filter { it.isNotEmpty() }
                                    save(
                                        listOf(listOf("dns", "servers") to JSONArray(servers)),
                                        saveDone
                                    )
                                },
                                enabled = editable,
                                modifier = Modifier.align(Alignment.End)
                            ) {
                                Text(stringResource(R.string.save))
                            }
                        }
                    }
                    FoxRowDivider()
                    FoxSwitchRow(
                        label = stringResource(R.string.fox_dns_fallback),
                        checked = dnsFallback,
                        enabled = editable,
                        onChange = { value ->
                            save(listOf(listOf("dns", "fallback_to_system") to value), saveDone)
                        }
                    )
                }
            }

            // ----------------------------------------------------- Routing
            item { FoxSectionTitle(stringResource(R.string.fox_routing)) }
            item {
                FoxCard {
                    FoxSwitchRow(
                        label = stringResource(R.string.fox_routing_direct),
                        checked = routingOn,
                        enabled = editable,
                        onChange = { value ->
                            save(listOf(listOf("routing", "enabled") to value), saveDone)
                        }
                    )
                    FoxRowDivider()
                    FoxSwitchRow(
                        label = stringResource(R.string.fox_block_ads),
                        checked = blockAds,
                        enabled = editable,
                        onChange = { value ->
                            val rules = listAt(cfg, listOf("routing", "block"))
                                .filter { !it.trim().equals(ADS_RULE, true) }
                                .toMutableList()
                            if (value) rules += ADS_RULE
                            save(
                                listOf(listOf("routing", "block") to JSONArray(rules)),
                                saveDone
                            )
                        }
                    )
                    FoxRowDivider()
                    FoxSwitchRow(
                        label = stringResource(R.string.fox_resolve_domains),
                        checked = resolveDomains,
                        enabled = editable,
                        onChange = { value ->
                            save(
                                listOf(listOf("routing", "resolve_domains") to value),
                                saveDone
                            )
                        }
                    )
                }
            }

            // -------------------------------------------------- Appearance
            item { FoxSectionTitle(stringResource(R.string.fox_appearance)) }
            item {
                FoxCard {
                    FoxSwitchRow(
                        label = stringResource(R.string.fox_dark_theme),
                        checked = settings.darkTheme,
                        onChange = { if (it != settings.darkTheme) viewModel.toggleTheme() }
                    )
                }
            }
        }

        // ------------------------------------------------------- Logs + reset
        item { FoxSectionTitle(stringResource(R.string.fox_more)) }
        item {
            FoxCard {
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
        item {
            OutlinedButton(
                onClick = { resetAll() },
                enabled = editable,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (saving) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.fox_settings_reset_all))
            }
        }

        // ----------------------------------------------------------- About
        item { FoxSectionTitle(stringResource(R.string.fox_about)) }
        item {
            FoxCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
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
                            text = stringResource(R.string.fox_recommended) + ": " +
                                fox.locationName.ifBlank { "-" },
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

private fun currentDnsPreset(cfg: JSONObject?): String {
    val list = listAt(cfg, listOf("dns", "servers"))
    return FOX_DNS_PRESETS.firstOrNull { it.second == list }?.first ?: "custom"
}

@Composable
private fun FoxSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 6.dp, top = 6.dp)
    )
}

@Composable
private fun FoxCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    DepthSurface(
        shape = RoundedCornerShape(20.dp),
        elevation = 6.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

@Composable
private fun FoxRowDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    )
}

@Composable
private fun FoxSwitchRow(
    label: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun FoxChoiceRow(
    label: String,
    selected: String,
    valueText: String,
    options: List<Pair<String, String>>,
    enabled: Boolean = true,
    onSelect: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled) { open = true }
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) scheme.primary else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(20.dp)
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = {
                        Text(text, style = MaterialTheme.typography.bodyMedium)
                    },
                    trailingIcon = {
                        if (value == selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    },
                    onClick = {
                        open = false
                        onSelect(value)
                    }
                )
            }
        }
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
