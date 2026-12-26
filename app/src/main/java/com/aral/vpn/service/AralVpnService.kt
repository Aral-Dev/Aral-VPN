package com.aral.vpn.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.aral.vpn.MainActivity
import com.aral.vpn.R
import com.aral.vpn.AralApp
import com.aral.vpn.core.AralConfigManager
import com.aral.vpn.core.AralCoreManager
import com.aral.vpn.core.AppSettings
import com.aral.vpn.core.IranBypass
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.ProfileRepository
import com.aral.vpn.core.SettingsStore
import com.aral.vpn.core.formatBytes
import com.aral.vpn.core.formatDuration
import com.aral.vpn.fox.FoxManager
import com.aral.vpn.viewmodel.ConnState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * ============================================================================
 *  ARAL VPN SERVICE — ported from v2rayNG CoreVpnService
 * ============================================================================
 *  1. establishes the TUN interface (same defaults as v2rayNG: /30 private
 *     VLAN, full route or the minimum bypass-LAN routed list, own UID
 *     disallowed so the core's sockets never loop into the tunnel),
 *  2. hands the fd to libv2ray: the Xray core runs IN-PROCESS and its `tun`
 *     inbound (gVisor netstack) reads the VPN interface directly,
 *  3. keeps the live foreground notification updated from the core's own
 *     traffic counters (queryAllOutboundTrafficStats),
 *  4. broadcasts state changes to the UI via [ACTION_STATE].
 */
class AralVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var tun: ParcelFileDescriptor? = null
    private var ticker: Job? = null

    /**
     * Serializes connect and disconnect so two commands can never touch the
     * native core, the TUN fd or the notification at the same time.
     */
    private val serviceMutex = Mutex()
    /** The in-flight connect work; cancelled by a disconnect while connecting. */
    private var connectJob: Job? = null

    private var startedAt = 0L
    private var totalUp = 0L
    private var totalDown = 0L
    private var profileName = ""
    private var notificationShown = false
    /** The current connection uses the Fox core (stop it on disconnect). */
    private var usingFox = false

    /** Keeps the Fox WARP engine supervised while the Fox VPN is up. */
    private var foxWatch: Job? = null

    /** The real (non-VPN) network the VPN runs on; the phone's network callback sets it. */
    private var underlyingNetwork: Network? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile private var lastNetworkChangeAt = 0L

    // Daily traffic log: the core reports cumulative counters, so the service
    // keeps the last value and records only the difference every 15 seconds.
    private val store: SettingsStore by lazy { SettingsStore(applicationContext) }
    private var pendingUp = 0L
    private var pendingDown = 0L
    private var lastUsageFlush = 0L

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                // A disconnect during connect cancels the connect work; the stop
                // itself waits for the mutex until the cancelled connect cleans up.
                connectJob?.cancel()
                scope.launch {
                    serviceMutex.withLock { runCatching { stopAllService() } }
                }
            }
            // ACTION_CONNECT or system relaunch (null). Any unexpected failure
            // becomes a clean error + DISCONNECTED state, never a crash.
            else -> {
                if (connectJob?.isActive == true) return START_STICKY
                connectJob = scope.launch {
                    serviceMutex.withLock {
                        try {
                            connect()
                        } catch (e: CancellationException) {
                            // Cancelled by a disconnect: undo whatever was set up.
                            runCatching { stopAllService() }
                            throw e
                        } catch (t: Throwable) {
                            runCatching {
                                val msg = getString(R.string.engine_failed) +
                                        (t.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
                                fail(msg)
                            }
                        }
                    }
                }
            }
        }
        return START_STICKY
    }

    // ------------------------------------------------------------- connect

    private suspend fun connect() {
        if (tun != null) {
            broadcastState(ConnState.CONNECTED)
            return
        }

        // Reading and parsing the profile lists runs off the main thread so
        // the UI stays responsive while the connection starts.
        val (settings, selectedId, profiles) = withContext(Dispatchers.IO) {
            store.migrateIranBypassDefault()
            ProfileRepository.migrateStableIds(store)
            Triple(
                store.settings.first(),
                store.readSelectedId(),
                ProfileRepository.loadAll(store)
            )
        }

        // VPN permission may have been revoked since the last grant.
        if (prepare(this) != null) {
            fail(getString(R.string.vpn_permission_denied))
            return
        }

        broadcastState(ConnState.CONNECTING)
        // The FGS must show its notification quickly; Fox may take a while to
        // wake Mozilla before the Xray core starts.
        startForeground(NOTIFICATION_ID, buildNotification(0, 0, 0))
        notificationShown = true

        val profile: ProxyProfile?
        if (selectedId == FoxManager.FOX_ID) {
            val endpoint = runCatching {
                withContext(Dispatchers.IO) {
                    FoxManager.prepareForConnect(applicationContext)
                }
            }.getOrElse { e ->
                val msg = e.message
                fail(
                    if (msg == "NO_ACCOUNT") getString(R.string.fox_no_account)
                    else getString(R.string.fox_failed) + (msg?.let { ": $it" } ?: "")
                )
                return
            }
            usingFox = true
            profile = ProxyProfile(
                id = FoxManager.FOX_ID,
                name = "Fox" + endpoint.locationName.takeIf { it.isNotBlank() }
                    ?.let { " • $it" }.orEmpty(),
                protocol = "fox",
                address = endpoint.host,
                port = endpoint.port,
                uuid = endpoint.user,
                password = endpoint.pass,
                source = "fox",
                groupName = "Fox"
            )
        } else {
            profile = profiles.firstOrNull { it.id == selectedId } ?: profiles.firstOrNull()
        }

        if (profile == null) {
            fail(getString(R.string.error_no_configs))
            return
        }
        if (!AralConfigManager.isProtocolSupported(profile)) {
            fail(getString(R.string.unsupported_protocol, profile.protocol))
            return
        }
        // "Only selected apps" (splitMode 1): at least one other app must be
        // chosen, otherwise the VPN would let nothing except system traffic in.
        if (settings.splitMode == 1 && settings.splitApps.none { it != packageName }) {
            fail(getString(R.string.split_no_apps))
            return
        }

        withContext(Dispatchers.IO) { AralCoreManager.initEnv(applicationContext) }

        // Blocking TUN setup on the IO pool. If connect is cancelled while the
        // fd is being created, close it right away so it cannot leak.
        val vpn = withContext(Dispatchers.IO) {
            val built = establishTun(settings)
            if (!isActive) {
                runCatching { built?.close() }
                throw CancellationException("connect cancelled")
            }
            built
        }
        if (vpn == null) {
            fail(getString(R.string.tun_failed))
            return
        }
        tun = vpn

        // Hand the TUN fd to the in-process core (v2rayNG startCoreLoop).
        val coreStarted = withContext(Dispatchers.IO) {
            AralCoreManager.startCoreLoop(profile, settings, vpn.fd)
        }
        if (!coreStarted) {
            val msg = getString(R.string.engine_failed) +
                    (AralCoreManager.lastError?.let { ": $it" } ?: "")
            try { vpn.close() } catch (_: Exception) { }
            tun = null
            fail(msg)
            return
        }

        startedAt = System.currentTimeMillis()
        totalUp = 0
        totalDown = 0
        profileName = profile.name
        pendingUp = 0
        pendingDown = 0
        lastUsageFlush = System.currentTimeMillis()

        startForeground(NOTIFICATION_ID, buildNotification(0, 0, 0))
        notificationShown = true
        setTileConnected(true)
        startNetworkWatch()
        applyUnderlyingNetwork()
        if (usingFox) startFoxWatch()
        broadcastState(ConnState.CONNECTED)

        ticker = scope.launch {
            while (isActive) {
                delay(1000)
                // The core can stop on its own (native crash or kill). Without
                // this check the UI would keep showing CONNECTED forever.
                if (tun != null && !AralCoreManager.isRunning) {
                    ticker = null
                    scope.launch {
                        serviceMutex.withLock {
                            runCatching {
                                broadcastError(getString(R.string.core_stopped))
                                stopAllService()
                            }
                        }
                    }
                    break
                }
                runCatching { tick() }
            }
        }
    }

    /** v2rayNG notification speed update comes from the core's own counters. */
    private fun tick() {
        val (up, down) = AralCoreManager.queryTraffic()
        // The core's stats call returns AND resets the counters, so `up`/`down`
        // are already the bytes moved since the previous tick (not cumulative).
        val deltaUp = up
        val deltaDown = down
        totalUp += deltaUp
        totalDown += deltaDown
        pendingUp += deltaUp
        pendingDown += deltaDown
        flushUsageIfDue()
        val seconds = (System.currentTimeMillis() - startedAt) / 1000
        // Updating an existing notification never needs another
        // startForeground(), so the FGS binding is not re-created every second.
        if (notificationShown) {
            getSystemService(android.app.NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(seconds, deltaUp, deltaDown))
        } else {
            startForeground(NOTIFICATION_ID, buildNotification(seconds, deltaUp, deltaDown))
            notificationShown = true
        }
        broadcastState(ConnState.CONNECTED, seconds, deltaUp, deltaDown)
    }

    /**
     * Persists the accumulated daily usage. Called from the 1s ticker, so it
     * only writes every 15 seconds instead of hammering DataStore.
     */
    private fun flushUsageIfDue(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUsageFlush < 15_000L) return
        if (pendingUp <= 0L && pendingDown <= 0L) {
            lastUsageFlush = now
            return
        }
        val up = pendingUp
        val down = pendingDown
        pendingUp = 0
        pendingDown = 0
        lastUsageFlush = now
        scope.launch { runCatching { store.addTraffic(up, down) } }
    }

    /**
     * Watches the phone's real (non-VPN) network, like the reference app:
     * the VPN follows it as its underlying network, and a Fox connection
     * (WARP tunnel + Mozilla session) starts again when the network changes.
     */
    private fun startNetworkWatch() {
        if (networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val caps = runCatching { cm.getNetworkCapabilities(network) }.getOrNull()
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                val changed = underlyingNetwork != null && underlyingNetwork != network
                underlyingNetwork = network
                applyUnderlyingNetwork()
                if (changed) onNetworkChanged()
            }

            override fun onLost(network: Network) {
                if (underlyingNetwork == network) {
                    underlyingNetwork = null
                    applyUnderlyingNetwork()
                }
            }
        }
        networkCallback = callback
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
            .onFailure { networkCallback = null }
    }

    private fun stopNetworkWatch() {
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
    }

    /** Tells the system which real network sits under this VPN. */
    private fun applyUnderlyingNetwork() {
        runCatching {
            val net = underlyingNetwork
            setUnderlyingNetworks(if (net != null) arrayOf(net) else null)
        }
    }

    /**
     * The network changed: the WARP tunnel and Mozilla session belonged to
     * the old one. Restart the WARP engine from the remembered way and ask
     * the Fox core to open a new session. Debounced so a burst of callbacks
     * (Wi-Fi coming up, mobile handover) restarts once.
     */
    private fun onNetworkChanged() {
        if (!usingFox) return
        val now = System.currentTimeMillis()
        if (now - lastNetworkChangeAt < 1500L) return
        lastNetworkChangeAt = now
        scope.launch(Dispatchers.IO) {
            runCatching {
                FoxManager.onNetworkChanged()
                FoxManager.awaitWarp(applicationContext, 20_000L)
                FoxManager.notifyNetworkAvailable()
            }
        }
    }

    /**
     * Keeps the Fox core and its WARP engine alive while the Fox VPN is
     * connected, whether the app's screen is open or not. Without this the
     * engine was only watched from the Fox UI, so a cut tunnel stayed cut
     * and a stopped engine was never started again once the app went to the
     * background.
     */
    private fun startFoxWatch() {
        if (foxWatch?.isActive == true) return
        foxWatch = scope.launch(Dispatchers.IO) {
            var lastRecover = 0L
            while (isActive) {
                delay(2000)
                if (!usingFox || tun == null) break
                val alive = runCatching { FoxManager.isAlive() }.getOrDefault(false)
                if (!alive) {
                    // The core died on its own: start it again and turn the
                    // proxy on; Xray still points at the same local endpoint.
                    val now = System.currentTimeMillis()
                    if (now - lastRecover >= 8000L) {
                        lastRecover = now
                        runCatching {
                            AralCoreManager.appendLog("fox core stopped; restarting")
                            FoxManager.keepAlive(applicationContext)
                        }
                    }
                } else {
                    runCatching { FoxManager.ensureWarp(applicationContext) }
                }
            }
        }
    }

    // --------------------------------------------------------------- TUN

    private fun establishTun(settings: AppSettings): ParcelFileDescriptor? = try {
        val builder = Builder()
            .setMtu(AralConfigManager.TUN_MTU)
            .setSession("ARAL VPN")
            // Same point-to-point VLAN as v2rayNG's default address config.
            .addAddress("10.10.14.1", 30)
        // IPv6 must enter the tunnel too. The old builder only added IPv4
        // routes, so every IPv6 packet of every app left directly on the real
        // network — a full IPv6 leak even while "connected". v2rayNG/PattNG
        // add the same fc00::1/126 address and a global IPv6 route.
        runCatching { builder.addAddress("fc00::1", 126) }
            .onFailure { AralCoreManager.appendLog("TUN IPv6 address refused: ${it.message}") }
        if (settings.bypassLan) {
            // Minimum routed list that excludes LAN — identical to v2rayNG.
            AralConfigManager.ROUTED_IP_LIST.forEach { cidr ->
                val parts = cidr.split('/')
                builder.addRoute(parts[0], parts[1].toInt())
            }
            runCatching { builder.addRoute("2000::", 3) }
                .onFailure { AralCoreManager.appendLog("TUN IPv6 route refused: ${it.message}") }
        } else {
            builder.addRoute("0.0.0.0", 0)
            runCatching { builder.addRoute("::", 0) }
                .onFailure { AralCoreManager.appendLog("TUN IPv6 route refused: ${it.message}") }
        }
        builder.addDnsServer(settings.remoteDns)
        if (settings.splitMode == 1) {
            // addDisallowedApplication() and addAllowedApplication() cannot be
            // combined on the same Builder: in "only selected apps" mode the
            // own package is simply left out of the allowed list instead.
            var allowed = 0
            settings.splitApps.forEach { pkg ->
                if (pkg != packageName && runCatching {
                        builder.addAllowedApplication(pkg)
                    }.isSuccess
                ) allowed++
            }
            AralCoreManager.appendLog("split tunnel: $allowed app(s) only")
        } else {
            // Own UID must reach the proxy server through the real network —
            // the same single anti-loop mechanism v2rayNG relies on.
            builder.addDisallowedApplication(packageName)
            // Per-app split tunnelling (v2rayNG / Hiddify style).
            if (settings.splitMode == 2) {
                settings.splitApps.forEach { pkg ->
                    if (pkg != packageName) runCatching {
                        builder.addDisallowedApplication(pkg)
                    }
                }
                AralCoreManager.appendLog("split tunnel: ${settings.splitApps.size} excluded")
            }
            // Iranian apps skip the tunnel so banks, shops and local messengers
            // keep working with their own networks even when the VPN is on.
            if (settings.iranBypass) {
                val bypassed = runCatching { IranBypass.disallowedPackages(applicationContext) }
                    .getOrDefault(emptyList())
                var added = 0
                bypassed.forEach { pkg ->
                    if (pkg != packageName && runCatching {
                            builder.addDisallowedApplication(pkg)
                        }.isSuccess
                    ) added++
                }
                AralCoreManager.appendLog("iran bypass: $added app(s) excluded")
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            builder.setMetered(false)
        }
        builder.establish()
    } catch (t: Throwable) {
        AralCoreManager.appendLog("TUN establish failed: ${t.message}")
        null
    }

    // ----------------------------------------------------------- disconnect

    private suspend fun stopAllService() = withContext(NonCancellable) {
        ticker?.cancel()
        ticker = null
        foxWatch?.cancel()
        foxWatch = null
        stopNetworkWatch()
        runCatching { setUnderlyingNetworks(null) }
        flushUsageIfDue(force = true)
        withContext(Dispatchers.IO) { AralCoreManager.stopCoreLoop() }
        if (usingFox) {
            usingFox = false
            withContext(Dispatchers.IO) { FoxManager.stop() }
        }
        try { tun?.close() } catch (_: Exception) { }
        tun = null
        notificationShown = false
        setTileConnected(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        broadcastState(ConnState.DISCONNECTED)
        stopSelf()
    }

    private fun fail(message: String) {
        AralCoreManager.appendLog("connect failed: $message")
        // startForegroundService() requires startForeground() before teardown.
        runCatching { startForeground(NOTIFICATION_ID, buildNotification(0, 0, 0)) }
        notificationShown = false
        setTileConnected(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        broadcastError(message)
        broadcastState(ConnState.DISCONNECTED)
        stopSelf()
    }

    // --------------------------------------------------------- notification

    private fun buildNotification(seconds: Long, up: Long, down: Long): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disconnectIntent = PendingIntent.getService(
            this, 1,
            Intent(this, AralVpnService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (profileName.isBlank()) "ARAL VPN" else "ARAL VPN • $profileName"
        return NotificationCompat.Builder(this, AralApp.CHANNEL_VPN)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(title)
            .setContentText(
                "${formatDuration(seconds)}  •  ↓ ${formatBytes(down)}  ↑ ${formatBytes(up)}"
            )
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.action_disconnect), disconnectIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    // ------------------------------------------------------------- broadcast

    private fun broadcastState(
        state: ConnState,
        seconds: Long = 0,
        up: Long = 0,
        down: Long = 0
    ) {
        val intent = Intent(ACTION_STATE)
            .setPackage(packageName)
            .putExtra(EXTRA_STATE, state.name)
            .putExtra(EXTRA_SECONDS, seconds)
            .putExtra(EXTRA_UP, up)
            .putExtra(EXTRA_DOWN, down)
        sendBroadcast(intent)
    }

    /** Keeps the Quick Settings tile in sync with the real service state. */
    private fun setTileConnected(connected: Boolean) {
        runCatching {
            getSharedPreferences(BOOT_PREFS, MODE_PRIVATE).edit()
                .putBoolean(PREF_TILE_CONNECTED, connected).apply()
            AralTileService.refreshState(this)
        }
    }

    private fun broadcastError(message: String) {
        val intent = Intent(ACTION_STATE)
            .setPackage(packageName)
            .putExtra(EXTRA_ERROR, message)
        sendBroadcast(intent)
    }

    // ----------------------------------------------------------------- misc

    override fun onRevoke() {
        // Permission revoked from system settings — tear everything down.
        connectJob?.cancel()
        scope.launch {
            serviceMutex.withLock { runCatching { stopAllService() } }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_CONNECT = "com.aral.vpn.action.CONNECT"
        const val ACTION_DISCONNECT = "com.aral.vpn.action.DISCONNECT"
        const val ACTION_STATE = "com.aral.vpn.action.STATE"

        const val EXTRA_STATE = "state"
        const val EXTRA_SECONDS = "seconds"
        const val EXTRA_UP = "up"
        const val EXTRA_DOWN = "down"
        const val EXTRA_ERROR = "error"

        private const val NOTIFICATION_ID = 1001

        /** SharedPreferences mirror readable synchronously (boot receiver / tile). */
        const val BOOT_PREFS = "aral_boot"
        const val PREF_TILE_CONNECTED = "tile_connected"

        fun start(context: android.content.Context, action: String) {
            val intent = Intent(context, AralVpnService::class.java).setAction(action)
            context.startForegroundService(intent)
        }
    }
}
