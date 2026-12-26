package com.aral.vpn.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aral.vpn.R
import com.aral.vpn.core.ConfigParser
import com.aral.vpn.core.AppSettings
import com.aral.vpn.core.ProfileRepository
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.SettingsStore
import com.aral.vpn.core.SubSyncResult
import com.aral.vpn.core.SubscriptionManager
import com.aral.vpn.core.AralConfigManager
import com.aral.vpn.core.AralCoreManager
import com.aral.vpn.core.DailyUsage
import com.aral.vpn.core.GeoIp
import com.aral.vpn.core.IpLocation
import com.aral.vpn.core.UserSubscription
import com.aral.vpn.fox.FoxManager
import com.aral.vpn.fox.FoxState
import com.aral.vpn.service.AralVpnService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

enum class ConnState { DISCONNECTED, CONNECTING, CONNECTED, STOPPING }

/** One tick of live traffic, used by the home-screen connection graph. */
data class SpeedSample(val down: Long, val up: Long)

/**
 * Single source of truth for the UI. StateFlow-based.
 *
 * Connection state machine:
 *   Disconnected --connect--> Connecting(timeout 15s) --service ok--> Connected
 *   Connected/Connecting --disconnect--> Stopping --service--> Disconnected
 */
class AralViewModel(app: Application) : AndroidViewModel(app) {

    private companion object {
        /**
         * Parallel delay tests. Every test spins its own Xray instance, so a
         * handful at a time keeps the phone responsive and the ports healthy;
         * a larger number made the tail of long lists fail.
         */
        /** Real pings running at once (PattNG / v2rayNG use 16; 12 stays light). */
        const val PING_CONCURRENCY = 12

        /** Breathing room between waves so the native core can tear down. */
        const val PING_WAVE_PAUSE_MS = 0L

        /** Points kept for the home-screen connection graph. */
        const val SPEED_SAMPLES = 48
    }

    /**
     * Unit test / native failures must never take down the app. Every launch
     * below reports the problem in the UI and keeps the app alive.
     */
    private val crashGuard = CoroutineExceptionHandler { _, t ->
        runCatching { AralCoreManager.appendLog("ui error: ${t.message}") }
        _message.value = t.message ?: "Unexpected error"
    }

    private val appContext: Application = getApplication()
    private val store = SettingsStore(appContext)

    // ------------------------------------------------------------- state

    private val _settings = MutableStateFlow(
        AppSettings(darkTheme = SettingsStore.readDarkTheme(appContext))
    )
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _profiles = MutableStateFlow<List<ProxyProfile>>(emptyList())
    val profiles: StateFlow<List<ProxyProfile>> = _profiles.asStateFlow()

    private val _selectedId = MutableStateFlow<String?>(null)
    val selectedId: StateFlow<String?> = _selectedId.asStateFlow()

    private val _selectedProfile = MutableStateFlow<ProxyProfile?>(null)
    val selectedProfileFlow: StateFlow<ProxyProfile?> = _selectedProfile.asStateFlow()

    /** Synthetic profile for connecting through the bundled Fox (Firefox VPN) core. */
    private val _foxProfile = MutableStateFlow<ProxyProfile?>(buildFoxProfile(FoxManager.state.value))

    private val _connState = MutableStateFlow(ConnState.DISCONNECTED)
    val connState: StateFlow<ConnState> = _connState.asStateFlow()

    private val _pings = MutableStateFlow<Map<String, Int>>(emptyMap())
    val pings: StateFlow<Map<String, Int>> = _pings.asStateFlow()

    private val _pingAllRunning = MutableStateFlow(false)
    val pingAllRunning: StateFlow<Boolean> = _pingAllRunning.asStateFlow()

    private val _pingingSubName = MutableStateFlow<String?>(null)
    val pingingSubName: StateFlow<String?> = _pingingSubName.asStateFlow()

    /** Multi-site real-ping results: site name → ms (AralCoreManager.PING_* sentinels). */
    private val _sitePings = MutableStateFlow<Map<String, Int>>(emptyMap())
    val sitePings: StateFlow<Map<String, Int>> = _sitePings.asStateFlow()

    private val _sitePingRunning = MutableStateFlow(false)
    val sitePingRunning: StateFlow<Boolean> = _sitePingRunning.asStateFlow()

    /** Rolling window of live traffic samples for the connection graph. */
    private val _speedHistory = MutableStateFlow<List<SpeedSample>>(emptyList())
    val speedHistory: StateFlow<List<SpeedSample>> = _speedHistory.asStateFlow()

    private val _syncingPublic = MutableStateFlow(false)
    val syncingPublic: StateFlow<Boolean> = _syncingPublic.asStateFlow()

    /** Traffic history shown by the usage tab (oldest first). */
    private val _usage = MutableStateFlow<List<DailyUsage>>(emptyList())
    val usage: StateFlow<List<DailyUsage>> = _usage.asStateFlow()

    /** Config server address → ISO country code, resolved in the background. */
    private val _countryCodes = MutableStateFlow<Map<String, String>>(emptyMap())
    val countryCodes: StateFlow<Map<String, String>> = _countryCodes.asStateFlow()

    /** Country/IP of this device's own real network (shown while the VPN is off). */
    private val _selfGeo = MutableStateFlow<IpLocation?>(null)
    val selfGeo: StateFlow<IpLocation?> = _selfGeo.asStateFlow()

    /** Groups whose configs are ordered by ping after a test. */
    private val _sortedGroups = MutableStateFlow<Set<String>>(emptySet())
    val sortedGroups: StateFlow<Set<String>> = _sortedGroups.asStateFlow()

    /** Tested / total configs of the running delay test (0/0 when idle). */
    private val _pingProgress = MutableStateFlow(0 to 0)
    val pingProgress: StateFlow<Pair<Int, Int>> = _pingProgress.asStateFlow()

    private val _syncingSubName = MutableStateFlow<String?>(null)
    val syncingSubName: StateFlow<String?> = _syncingSubName.asStateFlow()

    private val _syncingSubs = MutableStateFlow(false)
    val syncingSubs: StateFlow<Boolean> = _syncingSubs.asStateFlow()

    private val _timerSeconds = MutableStateFlow(0L)
    val timerSeconds: StateFlow<Long> = _timerSeconds.asStateFlow()

    private val _upSpeed = MutableStateFlow(0L)
    val upSpeed: StateFlow<Long> = _upSpeed.asStateFlow()

    private val _downSpeed = MutableStateFlow(0L)
    val downSpeed: StateFlow<Long> = _downSpeed.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Last deleted profile, offered as an Undo action in the snackbar. */
    private val _undoAvailable = MutableStateFlow(false)
    val undoAvailable: StateFlow<Boolean> = _undoAvailable.asStateFlow()
    private var deletedForUndo: ProxyProfile? = null
    private var deletedFromManual = false
    private var lastArlId: String? = null

    /** Settings that only take effect on a new connection changed while connected. */
    private val _needsReconnect = MutableStateFlow(false)
    val needsReconnect: StateFlow<Boolean> = _needsReconnect.asStateFlow()
    private var connectedWith: AppSettings? = null
    private var pendingReconnect = false

    private fun connectionKey(settings: AppSettings): String = listOf(
        settings.socksPort.toString(), settings.testUrl, settings.remoteDns,
        settings.bypassLan.toString(), settings.splitMode.toString(),
        settings.splitApps.sorted().joinToString(","),
        settings.iranBypass.toString(), settings.blockAds.toString(),
        settings.tlsFragment.toString()
    ).joinToString("|")

    private val _fastestRunning = MutableStateFlow(false)
    val fastestRunning: StateFlow<Boolean> = _fastestRunning.asStateFlow()

    /** Ping work is tracked so the UI can cancel a long test at any moment. */
    private var pingJob: Job? = null
    private var fastestJob: Job? = null
    private var sitePingJob: Job? = null
    private var geoJob: Job? = null
    private var selfGeoJob: Job? = null
    private val geoAttempted = mutableSetOf<String>()

    /** Individual manual ping jobs, one per config (a new tap replaces the old). */
    private val manualPingJobs = mutableMapOf<String, Job>()

    /**
     * Incremented whenever running pings are cancelled. A job whose generation
     * is stale never touches the shared flags again, so a cancelled test can
     * never unlock/lock or overwrite the state of a newer one.
     */
    private var pingGeneration = 0

    private fun safeLaunch(block: suspend CoroutineScope.() -> Unit): Job =
        viewModelScope.launch(crashGuard, block = block)

    // -------------------------------------------------------- service events

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AralVpnService.ACTION_STATE) return
            intent.getStringExtra(AralVpnService.EXTRA_ERROR)?.let { postMessage(it) }
            val stateStr = intent.getStringExtra(AralVpnService.EXTRA_STATE)
            val state = runCatching { ConnState.valueOf(stateStr ?: "") }.getOrNull()
            when (state) {
                ConnState.CONNECTED -> {
                    if (_connState.value != ConnState.CONNECTED) {
                        connectedWith = _settings.value
                        _needsReconnect.value = false
                    }
                    _connState.value = ConnState.CONNECTED
                    _timerSeconds.value = intent.getLongExtra(AralVpnService.EXTRA_SECONDS, 0)
                }
                ConnState.CONNECTING -> _connState.value = ConnState.CONNECTING
                ConnState.DISCONNECTED -> {
                    _connState.value = ConnState.DISCONNECTED
                    _timerSeconds.value = 0
                    _upSpeed.value = 0
                    _downSpeed.value = 0
                    _speedHistory.value = emptyList()
                    connectedWith = null
                    _needsReconnect.value = false
                    // The service flushes the last bytes on disconnect.
                    refreshUsage()
                    // The real network is visible again: re-detect our own country.
                    refreshSelfGeo()
                    if (pendingReconnect) {
                        pendingReconnect = false
                        connect()
                    }
                }
                null -> Unit
                ConnState.STOPPING -> _connState.value = ConnState.STOPPING
            }
            if (state == ConnState.CONNECTED) {
                val up = intent.getLongExtra(AralVpnService.EXTRA_UP, 0)
                val down = intent.getLongExtra(AralVpnService.EXTRA_DOWN, 0)
                _upSpeed.value = up
                _downSpeed.value = down
                // Keep a short rolling window for the animated graph.
                _speedHistory.value = (_speedHistory.value + SpeedSample(down, up))
                    .takeLast(SPEED_SAMPLES)
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            appContext,
            stateReceiver,
            IntentFilter(AralVpnService.ACTION_STATE),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ProfileRepository.migrateStableIds(store)
                store.migrateIranBypassDefault()
            }
            var firstEmission = true
            store.settings.collect { settings ->
                _settings.value = settings
                val base = connectedWith
                _needsReconnect.value = _connState.value == ConnState.CONNECTED &&
                    base != null && connectionKey(base) != connectionKey(settings)
                if (settings.countryFlags && _profiles.value.isNotEmpty()) {
                    resolveCountryFlags(_profiles.value)
                }
                if (firstEmission) {
                    firstEmission = false
                    // 2.1.0 introduced grouped subscriptions. Configs saved by
                    // older builds have no group; refresh once so they get one.
                    val hasLegacy = store.readProfiles(SettingsStore.KEY_SUB_PROFILES)
                        .any { it.source == "sub" && it.groupName.isBlank() }
                    if (hasLegacy && settings.customSubs.isNotEmpty()) {
                        syncSubscriptions()
                    } else {
                        maybeAutoSync(settings)
                    }
                }
            }
        }
        viewModelScope.launch {
            val (selected, profiles, lastArl) = withContext(Dispatchers.IO) {
                ProfileRepository.migrateStableIds(store)
                Triple(
                    store.readSelectedId(),
                    ProfileRepository.loadAll(store),
                    store.readLastArlId()
                )
            }
            _selectedId.value = selected
            _profiles.value = profiles
            // Restore the last measured delays and the ping ordering, so leaving
            // and reopening the app does not wipe the list and force a new
            // full ping pass (the old flow made the user wait all over again).
            val ids = profiles.map { it.id }.toSet()
            val cachedPings = withContext(Dispatchers.IO) {
                runCatching { store.readPingCache() }.getOrDefault(emptyMap())
            }
            if (cachedPings.isNotEmpty()) {
                _pings.value = cachedPings.filter { (id, ms) ->
                    id in ids && ms != AralCoreManager.PING_TESTING
                }
            }
            _sortedGroups.value = withContext(Dispatchers.IO) {
                runCatching { store.readSortedGroups() }.getOrDefault(emptySet())
            }
            lastArlId = lastArl ?: selected?.takeIf {
                it != FoxManager.FOX_ID
            }
            updateSelected()
            // The public list ships with the app: fetch it once when it is missing.
            val hasPublic = _profiles.value.any {
                SubscriptionManager.isPublicGroup(it.groupName)
            }
            if (!hasPublic) syncPublicSub(silent = true)
        }
        viewModelScope.launch {
            _countryCodes.value = store.readGeoCache()
            resolveCountryFlags(_profiles.value)
        }
        // Own country of the real network, shown while the VPN is off.
        refreshSelfGeo()
        viewModelScope.launch { _usage.value = store.readUsage() }
        // Keep the Fox connection profile in sync with the Fox core state.
        viewModelScope.launch {
            FoxManager.state.collect { st ->
                _foxProfile.value = buildFoxProfile(st)
                if (_selectedId.value == FoxManager.FOX_ID) updateSelected()
            }
        }
        // While connected the service writes traffic every 15 s; follow along.
        viewModelScope.launch {
            while (true) {
                delay(15_000)
                if (_connState.value == ConnState.CONNECTED) refreshUsage()
            }
        }
    }

    override fun onCleared() {
        runCatching { appContext.unregisterReceiver(stateReceiver) }
        super.onCleared()
    }

    // ---------------------------------------------------------------- ui api

    fun postMessage(text: String) {
        _message.value = text
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun refreshProfiles() {
        viewModelScope.launch {
            _profiles.value = ProfileRepository.loadAll(store)
            updateSelected()
            resolveCountryFlags(_profiles.value)
        }
    }

    // ------------------------------------------------------- usage / flags

    /** Reloads the per-day traffic log (called by the usage tab). */
    fun refreshUsage() {
        viewModelScope.launch { _usage.value = store.readUsage() }
    }

    /**
     * Resolves the country of every config server once and caches the result.
     * Runs a few lookups at a time so a 200-config subscription does not flood
     * the phone or the geolocation API; failures are simply retried later.
     */
    /** Local SOCKS port to use for our own requests, or 0 when not connected. */
    private fun tunnelSocksPort(): Int {
        if (_connState.value != ConnState.CONNECTED) return 0
        return if (AralConfigManager.vpnSocksAuth != null) _settings.value.socksPort else 0
    }

    /**
     * Detects the country this device exits from right now (own IP, city, ISP).
     * Runs directly through the real network; the app itself is excluded from
     * the VPN, so this also works while a tunnel is up. Failure keeps the old
     * value and is retried on the next disconnect.
     */
    private fun refreshSelfGeo(proxyPort: Int = 0) {
        if (selfGeoJob?.isActive == true) return
        selfGeoJob = safeLaunch {
            val loc = withContext(Dispatchers.IO) {
                runCatching { GeoIp.lookupSelf(proxyPort) }.getOrNull()
            }
            if (loc != null && loc.code.isNotBlank()) {
                _selfGeo.value = loc
            }
        }
    }

    private fun resolveCountryFlags(profiles: List<ProxyProfile>) {
        // With the flag list option off, still look up the selected config's
        // country: the home hero shows its flag. When the list option is on,
        // every config gets a country once (cached on disk).
        val requested = if (_settings.value.countryFlags) profiles
        else listOfNotNull(_selectedProfile.value)
        val cached = _countryCodes.value
        val missing = requested
            .map { it.address }
            .distinct()
            .filter { it.isNotBlank() && it !in cached && geoAttempted.add(it) }
        if (missing.isEmpty()) return
        if (geoJob?.isActive == true) {
            missing.forEach { geoAttempted.remove(it) }
            return
        }
        geoJob = safeLaunch {
            try {
                missing.chunked(4).forEach { batch ->
                    val found = coroutineScope {
                        batch.map { address ->
                            async(Dispatchers.IO) {
                                runCatching { GeoIp.lookup(address, tunnelSocksPort()) }.getOrNull()?.let { address to it }
                            }
                        }.awaitAll()
                    }.mapNotNull { pair -> pair?.let { (address, country) -> address to country.code } }
                    if (found.isNotEmpty()) {
                        _countryCodes.value = _countryCodes.value + found.toMap()
                        store.saveGeoCache(_countryCodes.value)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    /** Enables/disables ping ordering for one group (keyed by group name). */
    fun toggleGroupSort(groupKey: String) {
        _sortedGroups.value = if (groupKey in _sortedGroups.value) {
            _sortedGroups.value - groupKey
        } else {
            _sortedGroups.value + groupKey
        }
        val groups = _sortedGroups.value
        safeLaunch { runCatching { store.saveSortedGroups(groups) } }
    }

    /** Stores the measured delays (testing sentinels excluded) on disk. */
    private fun persistPingsNow(pings: Map<String, Int>) {
        val clean = pings.filterValues { it != AralCoreManager.PING_TESTING }
        safeLaunch {
            runCatching { store.savePingCache(clean) }
        }
    }

    fun selectProfile(id: String) {
        _selectedId.value = id
        updateSelected()
        viewModelScope.launch { store.saveSelectedId(id) }
        if (id != FoxManager.FOX_ID) {
            lastArlId = id
            viewModelScope.launch { store.saveLastArlId(id) }
        }
    }

    /** Back to ARAL: restore the ARAL config that was selected before FOX. */
    fun restoreArlSelection() {
        if (_selectedId.value != FoxManager.FOX_ID) return
        val id = lastArlId
        if (id != null && _profiles.value.any { it.id == id }) {
            selectProfile(id)
        } else {
            _selectedId.value = null
            updateSelected()
            viewModelScope.launch { store.saveSelectedId(null) }
        }
    }

    /** Re-adds the last deleted profile (snackbar Undo). */
    fun undoDelete() {
        val profile = deletedForUndo ?: return
        val key = if (deletedFromManual) SettingsStore.KEY_MANUAL_PROFILES
        else SettingsStore.KEY_SUB_PROFILES
        deletedForUndo = null
        _undoAvailable.value = false
        viewModelScope.launch {
            store.updateProfiles(key) { current ->
                current.filterNot { it.id == profile.id } + profile
            }
            refreshProfiles()
        }
    }

    // ------------------------------------------------------------ connection

    fun connect() {
        if (_connState.value != ConnState.DISCONNECTED) return
        if (_selectedProfile.value == null) {
            postMessage(appContext.getString(R.string.error_no_configs))
            return
        }
        // Stop bulk ping work before the core starts; a running delay test
        // and a starting tunnel must not overlap on the native core.
        stopAllPingWork()
        _connState.value = ConnState.CONNECTING
        val started = runCatching {
            AralVpnService.start(appContext, AralVpnService.ACTION_CONNECT)
        }.isSuccess
        if (!started) {
            _connState.value = ConnState.DISCONNECTED
            postMessage(appContext.getString(R.string.error_connect_timeout))
            return
        }
        // Connecting watchdog (15s; Fox may need longer to wake Mozilla).
        val connectTimeout = if (_selectedProfile.value?.protocol == "fox") 60_000L else 15_000L
        safeLaunch {
            delay(connectTimeout)
            if (_connState.value == ConnState.CONNECTING) {
                _connState.value = ConnState.DISCONNECTED
                postMessage(appContext.getString(R.string.error_connect_timeout))
                runCatching { AralVpnService.start(appContext, AralVpnService.ACTION_DISCONNECT) }
            }
        }
    }

    fun disconnect() {
        if (_connState.value == ConnState.DISCONNECTED) return
        _connState.value = ConnState.STOPPING
        AralVpnService.start(appContext, AralVpnService.ACTION_DISCONNECT)
    }

    // ------------------------------------------------------ subscriptions

    fun syncSubscriptions() {
        if (_syncingSubs.value || _syncingSubName.value != null) return
        viewModelScope.launch {
            _syncingSubs.value = true
            try {
                val subs = _settings.value.customSubs
                val fetchedGroups = HashMap<String, List<ProxyProfile>>()
                val updated = mutableListOf<UserSubscription>()
                var errors = 0
                var fetched = 0
                for (sub in subs) {
                    val result = fetchSub(sub.name, sub.url)
                    if (result.error == null && result.profiles.isNotEmpty()) {
                        fetchedGroups[sub.name] = result.profiles
                        fetched += result.profiles.size
                        updated += withUsage(sub, result)
                    } else {
                        errors++
                        updated += sub
                    }
                }
                val names = subs.map { it.name }.toSet()
                // One atomic read-modify-write: a concurrent public-list sync or
                // manual add can no longer be overwritten by this sync.
                store.updateProfiles(SettingsStore.KEY_SUB_PROFILES) { current ->
                    val next = current.toMutableList()
                    fetchedGroups.forEach { (name, profiles) ->
                        next.removeAll { it.groupName == name }
                        next += profiles
                    }
                    // Keep legacy ungrouped configs when at least one subscription
                    // failed, so a network error never silently deletes servers.
                    if (errors > 0) {
                        next += current.filter { it.groupName.isBlank() }
                    }
                    // Drop configs of subscriptions deleted while the sync ran,
                    // but never the built-in public list.
                    next.filter {
                        it.groupName in names || SubscriptionManager.isPublicGroup(it.groupName)
                    }
                }
                store.saveSubs(updated)
                refreshProfiles()
                postMessage(appContext.getString(R.string.subs_sync_done, fetched, errors))
            } catch (e: Exception) {
                postMessage(e.message ?: appContext.getString(R.string.sync_failed))
            } finally {
                _syncingSubs.value = false
            }
        }
    }

    /** Fetches one subscription; while connected the request uses the tunnel. */
    private suspend fun fetchSub(name: String, url: String): SubSyncResult {
        val auth = AralConfigManager.vpnSocksAuth
        return SubscriptionManager.fetch(
            name, url,
            proxyPort = tunnelSocksPort(),
            proxyUser = auth?.user.orEmpty(),
            proxyPass = auth?.pass.orEmpty()
        )
    }

    /** Refreshes one subscription in place, keeping every other group intact. */
    fun syncSubscription(name: String) {
        if (_syncingSubName.value != null || _syncingSubs.value) return
        val sub = _settings.value.customSubs.firstOrNull { it.name == name } ?: return
        viewModelScope.launch {
            _syncingSubName.value = name
            try {
                val result = fetchSub(sub.name, sub.url)
                if (result.error == null && result.profiles.isNotEmpty()) {
                    store.updateProfiles(SettingsStore.KEY_SUB_PROFILES) { current ->
                        current.filterNot { it.groupName == name } + result.profiles
                    }
                    store.updateSubs { current ->
                        current.map { if (it.name == name) withUsage(it, result) else it }
                    }
                    refreshProfiles()
                    postMessage(appContext.getString(R.string.sync_sub_done, result.profiles.size, name))
                } else {
                    postMessage(
                        result.error ?: appContext.getString(R.string.sync_sub_fail, name)
                    )
                }
            } catch (e: Exception) {
                postMessage(e.message ?: appContext.getString(R.string.sync_sub_fail, name))
            } finally {
                _syncingSubName.value = null
            }
        }
    }

    /**
     * Refreshes the built-in public config list kept in the ARAL GitHub repo.
     * Its configs live under a reserved group, so they behave exactly like a
     * normal subscription (expand, ping, select) without being user-managed.
     */
    fun syncPublicSub(silent: Boolean = false) {
        if (_syncingPublic.value) return
        _syncingPublic.value = true
        viewModelScope.launch {
            try {
                val result = fetchSub(
                    SubscriptionManager.PUBLIC_SUB_NAME,
                    SubscriptionManager.PUBLIC_SUB_URL
                )
                if (result.error == null && result.profiles.isNotEmpty()) {
                    store.updateProfiles(SettingsStore.KEY_SUB_PROFILES) { current ->
                        current.filterNot { SubscriptionManager.isPublicGroup(it.groupName) } +
                            result.profiles
                    }
                    refreshProfiles()
                    if (!silent) postMessage(
                        appContext.getString(
                            R.string.sync_sub_done,
                            result.profiles.size,
                            appContext.getString(R.string.public_sub)
                        )
                    )
                } else if (!silent) {
                    postMessage(
                        result.error ?: appContext.getString(R.string.public_sub_failed)
                    )
                }
            } catch (e: Exception) {
                if (!silent) {
                    postMessage(e.message ?: appContext.getString(R.string.public_sub_failed))
                }
            } finally {
                _syncingPublic.value = false
            }
        }
    }

    fun addSubscription(name: String, url: String) {
        val trimmedName = name.trim()
        val trimmedUrl = url.trim()
        if (trimmedName.isEmpty() || !trimmedUrl.startsWith("http")) {
            postMessage(appContext.getString(R.string.sub_invalid))
            return
        }
        viewModelScope.launch {
            store.updateSubs { current ->
                current.filterNot { it.name == trimmedName } +
                    UserSubscription(trimmedName, trimmedUrl)
            }
            postMessage(appContext.getString(R.string.saved))
        }
    }

    fun deleteSubscription(name: String) {
        viewModelScope.launch {
            store.updateSubs { current -> current.filterNot { it.name == name } }
            store.updateProfiles(SettingsStore.KEY_SUB_PROFILES) { current ->
                current.filterNot { it.groupName == name }
            }
            if (_selectedProfile.value?.groupName == name) {
                _selectedId.value = null
                store.saveSelectedId(null)
            }
            refreshProfiles()
        }
    }

    fun updateSubscription(oldName: String, newName: String, newUrl: String) {
        val trimmedName = newName.trim()
        val trimmedUrl = newUrl.trim()
        if (trimmedName.isEmpty() || !trimmedUrl.startsWith("http")) {
            postMessage(appContext.getString(R.string.sub_invalid))
            return
        }
        if (trimmedName != oldName &&
            _settings.value.customSubs.any { it.name == trimmedName }
        ) {
            postMessage(appContext.getString(R.string.sub_name_exists))
            return
        }
        viewModelScope.launch {
            store.updateSubs { current ->
                current.map {
                    if (it.name == oldName) it.copy(name = trimmedName, url = trimmedUrl) else it
                }
            }
            if (trimmedName != oldName) {
                store.updateProfiles(SettingsStore.KEY_SUB_PROFILES) { current ->
                    current.map {
                        if (it.groupName == oldName) it.copy(groupName = trimmedName) else it
                    }
                }
            }
            refreshProfiles()
            postMessage(appContext.getString(R.string.saved))
        }
    }

    /** Copies the subscription's traffic/expiry header into the stored entry. */
    private fun withUsage(sub: UserSubscription, result: SubSyncResult): UserSubscription {
        val info = result.usage
        return sub.copy(
            lastSync = System.currentTimeMillis(),
            upload = info?.upload ?: sub.upload,
            download = info?.download ?: sub.download,
            total = info?.total ?: sub.total,
            expire = info?.expire ?: sub.expire
        )
    }

    /** Once-a-day background refresh of subscriptions on app start. */
    private fun maybeAutoSync(settings: AppSettings) {
        if (!settings.autoSyncSubs || settings.customSubs.isEmpty()) return
        val dayMillis = 24L * 60L * 60L * 1000L
        val oldest = settings.customSubs.minOf { it.lastSync }
        if (oldest > 0 && System.currentTimeMillis() - oldest < dayMillis) return
        viewModelScope.launch {
            delay(1500)
            syncSubscriptions()
        }
    }

    fun togglePinSubscription(name: String) {
        viewModelScope.launch {
            store.updateSubs { current ->
                current.map { if (it.name == name) it.copy(pinned = !it.pinned) else it }
            }
        }
    }

    /** Adds a manually built config (the form in the Add sheet). */
    fun addManualProfile(profile: ProxyProfile) {
        viewModelScope.launch {
            val stable = profile.copy(id = ConfigParser.stableId(profile))
            store.updateProfiles(SettingsStore.KEY_MANUAL_PROFILES) { current ->
                current.filterNot {
                    it.id == stable.id ||
                        (stable.rawLink != null && it.rawLink == stable.rawLink)
                } + stable
            }
            refreshProfiles()
            postMessage(appContext.getString(R.string.saved))
        }
    }

    // --------------------------------------------------------- manual import

    fun addManualLinks(text: String) {
        viewModelScope.launch {
            val parsedLines = mutableListOf<ProxyProfile>()
            var failed = 0
            text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                val parsed = ConfigParser.parseShareLink(line, "manual")
                if (parsed == null) {
                    if (!line.startsWith("#")) failed++
                } else {
                    parsedLines += parsed.copy(rawLink = line)
                }
            }
            if (parsedLines.isNotEmpty()) {
                store.updateProfiles(SettingsStore.KEY_MANUAL_PROFILES) { current ->
                    val next = current.toMutableList()
                    parsedLines.forEach { parsed ->
                        next.removeAll { it.id == parsed.id || it.rawLink == parsed.rawLink }
                        next += parsed
                    }
                    next
                }
            }
            refreshProfiles()
            postMessage(appContext.getString(R.string.manual_import_done, parsedLines.size, failed))
        }
    }

    fun deleteProfile(id: String) {
        viewModelScope.launch {
            val profile = _profiles.value.firstOrNull { it.id == id } ?: return@launch
            val manual = profile.source == "manual"
            val key = if (manual) {
                SettingsStore.KEY_MANUAL_PROFILES
            } else {
                SettingsStore.KEY_SUB_PROFILES
            }
            store.updateProfiles(key) { current -> current.filterNot { it.id == id } }
            deletedForUndo = profile
            deletedFromManual = manual
            _undoAvailable.value = true
            if (_selectedId.value == id) {
                _selectedId.value = null
                store.saveSelectedId(null)
                updateSelected()
            }
            refreshProfiles()
            postMessage(appContext.getString(R.string.profile_deleted))
        }
    }

    // ------------------------------------------------------------------ ping

    /**
     * Real ping through the node itself (v2rayNG style): the core builds a
     * minimal config for the profile and times an HTTP request through it.
     */
    /**
     * Manual ping of one config. It always works, even while a bulk or fastest
     * test is running: tapping the same config again simply restarts its test.
     */
    fun pingProfile(id: String) {
        val profile = _profiles.value.firstOrNull { it.id == id } ?: return
        manualPingJobs[id]?.cancel()
        val job = safeLaunch {
            _pings.value = _pings.value + (id to AralCoreManager.PING_TESTING)
            var ms = AralCoreManager.PING_FAIL
            try {
                ms = withContext(Dispatchers.IO) {
                    AralCoreManager.measureDelay(profile, _settings.value, _settings.value.testUrl)
                }.toInt()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                ms = AralCoreManager.PING_FAIL
            } finally {
                _pings.value = _pings.value + (id to ms)
                manualPingJobs.remove(id)
                persistPingsNow(_pings.value)
            }
        }
        manualPingJobs[id] = job
    }

    /** Cancels every running peek at the core and resets flags (no message). */
    private fun stopAllPingWork() {
        pingGeneration++
        pingJob?.cancel()
        fastestJob?.cancel()
        sitePingJob?.cancel()
        pingJob = null
        fastestJob = null
        sitePingJob = null
        _pingAllRunning.value = false
        _pingingSubName.value = null
        _fastestRunning.value = false
        _sitePingRunning.value = false
        _pings.value = _pings.value.filterValues { it != AralCoreManager.PING_TESTING }
        _sitePings.value = _sitePings.value.filterValues { it != AralCoreManager.PING_TESTING }
        _pingProgress.value = 0 to 0
        persistPingsNow(_pings.value)
    }

    fun pingAll() {
        // Never lock the user out: starting a new bulk test replaces any old one.
        stopAllPingWork()
        val generation = pingGeneration
        pingJob = safeLaunch {
            _pingAllRunning.value = true
            try {
                testInWaves(_profiles.value)
                // Sort every group by its fresh results once the test is over.
                if (generation == pingGeneration) {
                    _sortedGroups.value = _sortedGroups.value + _profiles.value
                        .map { if (it.source == "manual") "manual" else it.groupName }
                        .filter { it.isNotBlank() }
                    val groups = _sortedGroups.value
                    runCatching { store.saveSortedGroups(groups) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // A failed wave never crashes; results collected so far remain.
            } finally {
                if (generation == pingGeneration) {
                    _pingAllRunning.value = false
                    _pingProgress.value = 0 to 0
                    pingJob = null
                }
            }
        }
    }

    private fun measureDelayMs(profile: ProxyProfile): Int =
        AralCoreManager.measureDelay(
            profile, _settings.value, _settings.value.testUrl
        ).toInt()

    /**
     * Real-delay test of [targets] with up to [PING_CONCURRENCY] tests in
     * flight, streaming results as they finish.
     *
     * Each test starts its own short-lived Xray instance; the native core
     * runs several of them at once safely (v2rayNG tests 16 at a time), and a
     * fixed-sized pool keeps the phone from starving. Unlike fixed waves, a
     * slow or dead node no longer holds back the next configs: a finished
     * slot starts the next one at once, and each row updates the moment its
     * figure arrives.
     */
    private suspend fun testInWaves(targets: List<ProxyProfile>): List<Pair<ProxyProfile, Int>> {
        if (targets.isEmpty()) return emptyList()
        val total = targets.size
        _pingProgress.value = 0 to total
        targets.forEach { p ->
            _pings.value = _pings.value + (p.id to AralCoreManager.PING_TESTING)
        }
        val results = java.util.Collections.synchronizedList(ArrayList<Pair<ProxyProfile, Int>>(total))
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val progressLock = Mutex()
        val gate = Semaphore(PING_CONCURRENCY)
        coroutineScope {
            targets.forEach { p ->
                launch(Dispatchers.IO) {
                    gate.withPermit {
                        currentCoroutineContext().ensureActive()
                        // Any failure inside a single test is that config's ping
                        // failure, not a crash of the whole batch.
                        val ms = runCatching { measureDelayMs(p) }
                            .getOrDefault(AralCoreManager.PING_FAIL)
                        results.add(p to ms)
                        progressLock.withLock {
                            _pings.value = _pings.value + (p.id to ms)
                            _pingProgress.value = done.incrementAndGet() to total
                            persistPingsNow(_pings.value)
                        }
                    }
                }
            }
        }
        return results.toList()
    }

    /**
     * Stops every running ping/fastest-server test and drops the pending dots.
     * Several native delay tests can take a while, so the user must be able to
     * abort them instead of waiting for the whole list.
     */
    fun cancelPing() {
        stopAllPingWork()
        postMessage(appContext.getString(R.string.ping_cancelled))
    }

    /** Pings only the configs that belong to one subscription group. */
    fun pingSubscription(name: String) {
        val targets = _profiles.value.filter { it.source == "sub" && it.groupName == name }
        if (targets.isEmpty()) return
        // A user request for one group replaces whatever test was running.
        stopAllPingWork()
        val generation = pingGeneration
        pingJob = safeLaunch {
            _pingingSubName.value = name
            try {
                testInWaves(targets)
                // The user asked for the list to tidy itself after a test.
                if (generation == pingGeneration) {
                    _sortedGroups.value = _sortedGroups.value + name
                    val groups = _sortedGroups.value
                    runCatching { store.saveSortedGroups(groups) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            } finally {
                if (generation == pingGeneration) {
                    _pingingSubName.value = null
                    _pingProgress.value = 0 to 0
                    pingJob = null
                }
            }
        }
    }

    /**
     * Multi-site real-ping (user request): pings Cloudflare, Google, Gemini,
     * YouTube, Apple, Samsung … through the selected node using the core's own
     * HTTP timing (measureOutboundDelay), one site at a time with live updates.
     */
    /**
     * Pings every config in small parallel batches and selects the fastest one.
     * This is the one-tap "best server" flow other clients ship.
     */
    fun autoSelectFastest() {
        val targets = _profiles.value
        if (targets.isEmpty()) {
            postMessage(appContext.getString(R.string.error_no_configs))
            return
        }
        stopAllPingWork()
        val generation = pingGeneration
        fastestJob = safeLaunch {
            _fastestRunning.value = true
            try {
                var best: ProxyProfile? = null
                var bestMs = Int.MAX_VALUE
                testInWaves(targets).forEach { (profile, ms) ->
                    if (ms >= 0 && ms < bestMs) {
                        bestMs = ms
                        best = profile
                    }
                }
                val winner = best
                if (generation == pingGeneration) {
                    if (winner != null) {
                        selectProfile(winner.id)
                        postMessage(
                            appContext.getString(R.string.fastest_selected, winner.name, bestMs)
                        )
                    } else {
                        postMessage(appContext.getString(R.string.fastest_failed))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                postMessage(appContext.getString(R.string.fastest_failed))
            } finally {
                if (generation == pingGeneration) {
                    _fastestRunning.value = false
                    _pingProgress.value = 0 to 0
                    fastestJob = null
                }
            }
        }
    }

    fun pingSites() {
        val profile = _selectedProfile.value
            ?: _profiles.value.firstOrNull()
            ?: run { postMessage(appContext.getString(R.string.error_no_configs)); return }
        stopAllPingWork()
        val generation = pingGeneration
        sitePingJob = safeLaunch {
            _sitePingRunning.value = true
            try {
                val results = mutableMapOf<String, Int>()
                AralCoreManager.PING_SITES.forEach { (name, url) ->
                    ensureActive()
                    _sitePings.value = results.toMap() + (name to AralCoreManager.PING_TESTING)
                    val ms = withContext(Dispatchers.IO) {
                        runCatching {
                            AralCoreManager.measureDelay(profile, _settings.value, url)
                        }.getOrDefault(AralCoreManager.PING_FAIL.toLong())
                    }
                    results[name] = ms.toInt()
                    _sitePings.value = results.toMap()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            } finally {
                if (generation == pingGeneration) {
                    _sitePingRunning.value = false
                    sitePingJob = null
                }
            }
        }
    }

    // -------------------------------------------------------------- settings

    fun saveConnectionSettings(socksPort: Int, testUrl: String, remoteDns: String) {
        viewModelScope.launch {
            if (socksPort !in 1024..65535) {
                postMessage(appContext.getString(R.string.invalid_port))
                return@launch
            }
            val dns = remoteDns.trim()
            if (!isValidIpLiteral(dns)) {
                postMessage(appContext.getString(R.string.invalid_dns))
                return@launch
            }
            val url = testUrl.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                postMessage(appContext.getString(R.string.invalid_test_url))
                return@launch
            }
            store.saveConnectionSettings(socksPort, url, dns)
            postMessage(appContext.getString(R.string.saved))
        }
    }

    /** True only for an IPv4/IPv6 literal; hostnames must not trigger a DNS query. */
    private fun isValidIpLiteral(value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty()) return false
        val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(v)
        if (ipv4 != null) return ipv4.groupValues.drop(1).all { it.toInt() in 0..255 }
        if (!v.contains(':')) return false
        if (!Regex("^[0-9a-fA-F:]+$").matches(v)) return false
        return runCatching { java.net.InetAddress.getByName(v) }.isSuccess
    }

    /** User asked to reconnect after changing settings while connected. */
    fun reconnect() {
        if (_connState.value != ConnState.CONNECTED && _connState.value != ConnState.CONNECTING) return
        pendingReconnect = true
        disconnect()
    }

    fun setAutoConnect(value: Boolean) {
        viewModelScope.launch { store.setAutoConnect(value) }
    }

    fun setBypassLan(value: Boolean) {
        viewModelScope.launch { store.setBypassLan(value) }
    }

    fun setSplitTunnel(mode: Int, apps: Set<String>) {
        viewModelScope.launch { store.setSplitTunnel(mode, apps) }
    }

    fun setAutoSyncSubs(value: Boolean) {
        viewModelScope.launch { store.setAutoSyncSubs(value) }
    }

    fun setIranBypass(value: Boolean) {
        viewModelScope.launch { store.setIranBypass(value) }
    }

    fun setBlockAds(value: Boolean) {
        viewModelScope.launch { store.setBlockAds(value) }
    }

    fun setTlsFragment(value: Boolean) {
        viewModelScope.launch { store.setTlsFragment(value) }
    }

    fun setCountryFlags(value: Boolean) {
        viewModelScope.launch { store.setCountryFlags(value) }
    }

    fun toggleTheme() {
        viewModelScope.launch { store.setDarkTheme(!_settings.value.darkTheme) }
    }

    // ----------------------------------------------------------------- misc

    private fun updateSelected() {
        _selectedProfile.value = when {
            _selectedId.value == FoxManager.FOX_ID -> _foxProfile.value
            else -> _profiles.value.firstOrNull { it.id == _selectedId.value }
                ?: _profiles.value.firstOrNull()
        }
        if (_profiles.value.isNotEmpty()) resolveCountryFlags(_profiles.value)
    }

    private fun buildFoxProfile(st: FoxState): ProxyProfile = ProxyProfile(
        id = FoxManager.FOX_ID,
        name = "Fox" + st.locationName.takeIf { it.isNotBlank() }?.let { " • $it" }.orEmpty(),
        protocol = "fox",
        address = st.socksHost,
        port = st.socksPort,
        uuid = st.socksUser,
        password = st.socksPass,
        source = "fox",
        groupName = "Fox"
    )
}
