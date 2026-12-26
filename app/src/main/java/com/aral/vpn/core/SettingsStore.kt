package com.aral.vpn.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class AppSettings(
    val customSubs: List<UserSubscription> = emptyList(),
    val socksPort: Int = 10808,
    val testUrl: String = "https://www.gstatic.com/generate_204",
    val autoConnect: Boolean = false,
    val remoteDns: String = "1.1.1.1",
    val bypassLan: Boolean = true,
    val darkTheme: Boolean = true,
    /** 0 = whole device, 1 = only listed apps, 2 = all apps except listed. */
    val splitMode: Int = 0,
    val splitApps: Set<String> = emptySet(),
    /** Refresh subscriptions once per day when the app opens. */
    val autoSyncSubs: Boolean = true,
    /** Send listed Iranian apps and domains outside the tunnel (off by default). */
    val iranBypass: Boolean = false,
    /** Block ad and tracker domains through the Xray geosite rule. */
    val blockAds: Boolean = false,
    /** Show the server country flag next to configs (country is looked up once). */
    val countryFlags: Boolean = true,
    /** Split the TLS ClientHello (fragment) to get past DPI filters. */
    val tlsFragment: Boolean = false
)

private val Context.aralDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "aral_settings"
)

/**
 * DataStore-backed settings + persisted profile lists.
 *
 * A plain SharedPreferences mirror ("aral_boot") keeps autoConnect so
 * BootReceiver can read it synchronously at boot time.
 */
class SettingsStore(private val context: Context) {

    companion object {
        const val BOOT_PREFS = "aral_boot"
        private const val PREF_DARK_THEME = "darkTheme"

        fun readDarkTheme(context: Context): Boolean = context
            .getSharedPreferences(BOOT_PREFS, Context.MODE_PRIVATE)
            .getBoolean(PREF_DARK_THEME, true)

        val KEY_SUBS = stringPreferencesKey("custom_subs")
        val KEY_SOCKS_PORT = intPreferencesKey("socks_port")
        val KEY_TEST_URL = stringPreferencesKey("test_url")
        val KEY_AUTO_CONNECT = booleanPreferencesKey("auto_connect")
        val KEY_REMOTE_DNS = stringPreferencesKey("remote_dns")
        val KEY_BYPASS_LAN = booleanPreferencesKey("bypass_lan")
        val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
        val KEY_SELECTED_ID = stringPreferencesKey("selected_profile_id")
        /** Last selected ARAL config, kept separate from the FOX selection. */
        val KEY_LAST_ARAL_ID = stringPreferencesKey("last_arl_profile_id")
        val KEY_SPLIT_MODE = intPreferencesKey("split_mode")
        val KEY_SPLIT_APPS = stringPreferencesKey("split_apps")
        val KEY_AUTO_SYNC_SUBS = booleanPreferencesKey("auto_sync_subs")
        val KEY_IRAN_BYPASS = booleanPreferencesKey("iran_bypass")
        val KEY_IRAN_BYPASS_MIGRATED = booleanPreferencesKey("iran_bypass_migrated")
        val KEY_BLOCK_ADS = booleanPreferencesKey("block_ads")
        val KEY_COUNTRY_FLAGS = booleanPreferencesKey("country_flags")
        val KEY_TLS_FRAGMENT = booleanPreferencesKey("tls_fragment")

        val KEY_SUB_PROFILES = stringPreferencesKey("sub_profiles")
        val KEY_MANUAL_PROFILES = stringPreferencesKey("manual_profiles")
        private val KEY_STABLE_IDS_MIGRATED = booleanPreferencesKey("stable_ids_migrated_v1")

        /** Per-day tunnel traffic: {"2026-12-05":{"up":1,"down":2}, …}. */
        val KEY_USAGE_DAYS = stringPreferencesKey("usage_days")

        /** Config server address → ISO country code, so flags load instantly. */
        val KEY_GEO_CACHE = stringPreferencesKey("geo_cache")

        /** Config id → last measured delay (ms), kept across app restarts. */
        val KEY_PING_CACHE = stringPreferencesKey("ping_cache")

        /** Groups the user ordered by ping after a test. */
        val KEY_SORTED_GROUPS = stringPreferencesKey("sorted_groups")
    }

    val settings: Flow<AppSettings> = context.aralDataStore.data.map { p ->
        AppSettings(
            customSubs = parseSubs(p[KEY_SUBS] ?: "[]"),
            socksPort = p[KEY_SOCKS_PORT] ?: 10808,
            testUrl = p[KEY_TEST_URL] ?: "https://www.gstatic.com/generate_204",
            autoConnect = p[KEY_AUTO_CONNECT] ?: false,
            remoteDns = p[KEY_REMOTE_DNS] ?: "1.1.1.1",
            bypassLan = p[KEY_BYPASS_LAN] ?: true,
            darkTheme = p[KEY_DARK_THEME] ?: true,
            splitMode = (p[KEY_SPLIT_MODE] ?: 0).coerceIn(0, 2),
            splitApps = (p[KEY_SPLIT_APPS] ?: "")
                .split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet(),
            autoSyncSubs = p[KEY_AUTO_SYNC_SUBS] ?: true,
            iranBypass = p[KEY_IRAN_BYPASS] ?: false,
            blockAds = p[KEY_BLOCK_ADS] ?: false,
            countryFlags = p[KEY_COUNTRY_FLAGS] ?: true,
            tlsFragment = p[KEY_TLS_FRAGMENT] ?: false
        )
    }

    // ------------------------------------------------------------ settings

    suspend fun saveConnectionSettings(socksPort: Int, testUrl: String, remoteDns: String) {
        context.aralDataStore.edit {
            it[KEY_SOCKS_PORT] = socksPort.coerceIn(1024, 65535)
            it[KEY_TEST_URL] = testUrl.trim()
            it[KEY_REMOTE_DNS] = remoteDns.trim()
        }
    }

    suspend fun setAutoConnect(value: Boolean) {
        context.aralDataStore.edit { it[KEY_AUTO_CONNECT] = value }
        context.getSharedPreferences(BOOT_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean("autoConnect", value).apply()
    }

    suspend fun setBypassLan(value: Boolean) {
        context.aralDataStore.edit { it[KEY_BYPASS_LAN] = value }
    }

    suspend fun setDarkTheme(value: Boolean) {
        context.aralDataStore.edit { it[KEY_DARK_THEME] = value }
        // Synchronous mirror so the first frame after launch already uses the
        // saved theme (no dark/light flash before DataStore answers).
        context.getSharedPreferences(BOOT_PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_DARK_THEME, value).apply()
    }

    suspend fun setSplitTunnel(mode: Int, apps: Set<String>) {
        context.aralDataStore.edit {
            it[KEY_SPLIT_MODE] = mode.coerceIn(0, 2)
            it[KEY_SPLIT_APPS] = apps.sorted().joinToString("\n")
        }
    }

    suspend fun setAutoSyncSubs(value: Boolean) {
        context.aralDataStore.edit { it[KEY_AUTO_SYNC_SUBS] = value }
    }

    suspend fun setIranBypass(value: Boolean) {
        context.aralDataStore.edit { it[KEY_IRAN_BYPASS] = value }
    }

    /**
     * One-time migration for the default-off Iran bypass.
     *
     * Existing users keep their previous choice: the old default was on, so a
     * user who never touched the toggle keeps `true`; an explicit `false` stays.
     * Fresh installs start with the bypass off.
     */
    suspend fun migrateIranBypassDefault() {
        context.aralDataStore.edit { p ->
            if (p[KEY_IRAN_BYPASS_MIGRATED] == true) return@edit
            val existingUser = p.asMap().isNotEmpty() || isUpgradedInstall()
            val current = p[KEY_IRAN_BYPASS]
            p[KEY_IRAN_BYPASS] = current ?: existingUser
            p[KEY_IRAN_BYPASS_MIGRATED] = true
        }
    }

    /** True when the app was installed before and updated (not a fresh install). */
    private fun isUpgradedInstall(): Boolean = runCatching {
        val info = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.lastUpdateTime > info.firstInstallTime + 60_000L
    }.getOrDefault(false)

    suspend fun setBlockAds(value: Boolean) {
        context.aralDataStore.edit { it[KEY_BLOCK_ADS] = value }
    }

    suspend fun setTlsFragment(value: Boolean) {
        context.aralDataStore.edit { it[KEY_TLS_FRAGMENT] = value }
    }

    suspend fun setCountryFlags(value: Boolean) {
        context.aralDataStore.edit { it[KEY_COUNTRY_FLAGS] = value }
    }

    // -------------------------------------------------------- subscriptions

    private fun subsToJson(subs: List<UserSubscription>): String = JSONArray().apply {
        subs.forEach { s ->
            put(
                JSONObject()
                    .put("name", s.name)
                    .put("url", s.url)
                    .put("lastSync", s.lastSync)
                    .put("pinned", s.pinned)
                    .put("upload", s.upload)
                    .put("download", s.download)
                    .put("total", s.total)
                    .put("expire", s.expire)
            )
        }
    }.toString()

    suspend fun saveSubs(subs: List<UserSubscription>) {
        context.aralDataStore.edit { it[KEY_SUBS] = subsToJson(subs) }
    }

    /** Read-modify-write of the subscription list in one atomic DataStore edit. */
    suspend fun updateSubs(transform: (List<UserSubscription>) -> List<UserSubscription>) {
        context.aralDataStore.edit { prefs ->
            prefs[KEY_SUBS] = subsToJson(transform(parseSubs(prefs[KEY_SUBS] ?: "[]")))
        }
    }

    // -------------------------------------------------------------- profiles

    private fun profilesToJson(profiles: List<ProxyProfile>): String = JSONArray().apply {
        profiles.forEach { profile -> put(profile.toStorageJson()) }
    }.toString()

    private fun parseProfiles(json: String): List<ProxyProfile> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { proxyProfileFromJson(it) }
        }
    } catch (_: Exception) {
        emptyList()
    }

    suspend fun saveProfiles(key: Preferences.Key<String>, profiles: List<ProxyProfile>) {
        context.aralDataStore.edit { it[key] = profilesToJson(profiles) }
    }

    /**
     * Read-modify-write of a profile list inside one DataStore edit. A sync and
     * a manual add running at the same time can no longer overwrite each other.
     */
    suspend fun updateProfiles(
        key: Preferences.Key<String>,
        transform: (List<ProxyProfile>) -> List<ProxyProfile>
    ) {
        context.aralDataStore.edit { prefs ->
            prefs[key] = profilesToJson(transform(parseProfiles(prefs[key] ?: "[]")))
        }
    }

    suspend fun isStableIdsMigrated(): Boolean =
        try {
            context.aralDataStore.data.first()[KEY_STABLE_IDS_MIGRATED] == true
        } catch (_: Exception) {
            false
        }

    suspend fun setStableIdsMigrated() {
        context.aralDataStore.edit { it[KEY_STABLE_IDS_MIGRATED] = true }
    }

    suspend fun readProfiles(key: Preferences.Key<String>): List<ProxyProfile> =
        try {
            parseProfiles(context.aralDataStore.data.first()[key] ?: "[]")
        } catch (_: Exception) {
            emptyList()
        }

    // ---------------------------------------------------------- selected id

    suspend fun saveSelectedId(id: String?) {
        context.aralDataStore.edit {
            if (id == null) it.remove(KEY_SELECTED_ID) else it[KEY_SELECTED_ID] = id
        }
    }

    suspend fun readSelectedId(): String? = context.aralDataStore.data.first()[KEY_SELECTED_ID]

    suspend fun saveLastArlId(id: String?) {
        context.aralDataStore.edit {
            if (id == null) it.remove(KEY_LAST_ARAL_ID) else it[KEY_LAST_ARAL_ID] = id
        }
    }

    suspend fun readLastArlId(): String? = context.aralDataStore.data.first()[KEY_LAST_ARAL_ID]

    // ------------------------------------------------------------ traffic log

    /**
     * Adds the bytes moved during one flush window to today's entry. Done in a
     * single [edit] so a flush can never overwrite a concurrent one, and old
     * days are trimmed to keep the prefs small.
     */
    suspend fun addTraffic(up: Long, down: Long) {
        if (up <= 0L && down <= 0L) return
        val today = UsageStats.dayKey(LocalDate.now())
        context.aralDataStore.edit { prefs ->
            val map = parseUsage(prefs[KEY_USAGE_DAYS] ?: "{}").toMutableMap()
            val current = map[today] ?: (0L to 0L)
            map[today] = (current.first + up) to (current.second + down)
            if (map.size > UsageStats.MAX_DAYS) {
                map.keys.sorted().drop(map.size - UsageStats.MAX_DAYS).forEach { map.remove(it) }
            }
            prefs[KEY_USAGE_DAYS] = usageToJson(map)
        }
    }

    /** Full traffic history, oldest first. */
    suspend fun readUsage(): List<DailyUsage> = try {
        val raw = context.aralDataStore.data.first()[KEY_USAGE_DAYS] ?: "{}"
        parseUsage(raw).mapNotNull { (key, value) ->
            UsageStats.parseKey(key)?.let { DailyUsage(it, value.first, value.second) }
        }.sortedBy { it.date }
    } catch (_: Exception) {
        emptyList()
    }

    private fun parseUsage(json: String): Map<String, Pair<Long, Long>> = try {
        val obj = JSONObject(json)
        obj.keys().asSequence().associateWith { key ->
            val entry = obj.optJSONObject(key)
            if (entry != null) {
                entry.optLong("up", 0L) to entry.optLong("down", 0L)
            } else {
                val arr = obj.optJSONArray(key)
                (arr?.optLong(0, 0L) ?: 0L) to (arr?.optLong(1, 0L) ?: 0L)
            }
        }
    } catch (_: Exception) {
        emptyMap()
    }

    private fun usageToJson(map: Map<String, Pair<Long, Long>>): String =
        JSONObject().apply {
            map.forEach { (key, value) ->
                put(key, JSONObject().put("up", value.first).put("down", value.second))
            }
        }.toString()

    // -------------------------------------------------------------- geo cache

    suspend fun readGeoCache(): Map<String, String> = try {
        val raw = context.aralDataStore.data.first()[KEY_GEO_CACHE] ?: "{}"
        val obj = JSONObject(raw)
        obj.keys().asSequence().associateWith { obj.optString(it) }
            .filterValues { it.length == 2 }
    } catch (_: Exception) {
        emptyMap()
    }

    suspend fun saveGeoCache(cache: Map<String, String>) {
        val json = JSONObject().apply {
            cache.forEach { (address, code) -> put(address, code) }
        }.toString()
        context.aralDataStore.edit { it[KEY_GEO_CACHE] = json }
    }

    // ------------------------------------------------------- ping cache

    /** Last measured delay per config id; empty on the first run. */
    suspend fun readPingCache(): Map<String, Int> = try {
        val raw = context.aralDataStore.data.first()[KEY_PING_CACHE] ?: "{}"
        val obj = JSONObject(raw)
        obj.keys().asSequence().associateWith { obj.optInt(it) }
    } catch (_: Exception) {
        emptyMap()
    }

    suspend fun savePingCache(pings: Map<String, Int>) {
        val json = JSONObject().apply {
            pings.forEach { (id, ms) -> put(id, ms) }
        }.toString()
        context.aralDataStore.edit { it[KEY_PING_CACHE] = json }
    }

    // ----------------------------------------------------- sorted groups

    suspend fun readSortedGroups(): Set<String> = try {
        val raw = context.aralDataStore.data.first()[KEY_SORTED_GROUPS] ?: "[]"
        val arr = JSONArray(raw)
        (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    suspend fun saveSortedGroups(groups: Set<String>) {
        val json = JSONArray().apply { groups.forEach { put(it) } }.toString()
        context.aralDataStore.edit { it[KEY_SORTED_GROUPS] = json }
    }

    // ---------------------------------------------------------------- utils

    private fun parseSubs(json: String): List<UserSubscription> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                UserSubscription(
                    it.optString("name", ""),
                    it.optString("url", ""),
                    it.optLong("lastSync", 0L),
                    it.optBoolean("pinned", false),
                    it.optLong("upload", 0L),
                    it.optLong("download", 0L),
                    it.optLong("total", 0L),
                    it.optLong("expire", 0L)
                )
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
