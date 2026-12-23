package com.aral.vpn.core

/**
 * Unified read-only view over all stored profile sources.
 *
 * Order: subscription configs first, then manually added configs.
 */
object ProfileRepository {

    suspend fun loadAll(store: SettingsStore): List<ProxyProfile> {
        val subs = store.readProfiles(SettingsStore.KEY_SUB_PROFILES)
        val manual = store.readProfiles(SettingsStore.KEY_MANUAL_PROFILES)

        val seenIds = HashSet<String>()
        val result = ArrayList<ProxyProfile>(subs.size + manual.size)
        for (profile in subs + manual) {
            if (profile.source == "panel") continue
            if (profile.address.isEmpty() || profile.port !in 1..65535) continue
            if (!seenIds.add(profile.id)) continue
            result.add(profile)
        }
        return result
    }

    /**
     * One-time migration to stable connection-based profile IDs. Stored IDs
     * from older builds are random, so the same config got a new ID on every
     * sync. The selected profile is preserved: the old ID that matches the
     * stored selection is remapped to the new stable ID.
     */
    suspend fun migrateStableIds(store: SettingsStore) {
        // The ids never change after the first pass, so skip the parse and
        // hashing of every profile on each app start and connect.
        if (store.isStableIdsMigrated()) return
        val idMap = HashMap<String, String>()
        for (key in listOf(SettingsStore.KEY_SUB_PROFILES, SettingsStore.KEY_MANUAL_PROFILES)) {
            val stored = store.readProfiles(key)
            if (stored.isEmpty()) continue
            var changed = false
            val migrated = stored.map { profile ->
                val stable = ConfigParser.stableId(profile)
                if (stable != profile.id) {
                    idMap[profile.id] = stable
                    changed = true
                    profile.copy(id = stable)
                } else {
                    profile
                }
            }
            if (changed) store.saveProfiles(key, migrated)
        }
        store.readSelectedId()?.let { selected ->
            idMap[selected]?.let { store.saveSelectedId(it) }
        }
        store.setStableIdsMigrated()
    }
}
