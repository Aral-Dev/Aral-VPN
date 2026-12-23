package com.aral.vpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class GeoCountry(val code: String, val name: String)

/**
 * Resolves the country of a config's server so the list can show a flag.
 *
 * The address is resolved locally (a config may use a domain) and the IP is
 * looked up in a free, key-less HTTPS geolocation API. Results are memoised in
 * memory; the view model also persists them so a config is looked up once.
 */
object GeoIp {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val memo = ConcurrentHashMap<String, GeoCountry>()

    /** One proxy client per local SOCKS port; used when the VPN is connected. */
    private val tunnelClients = ConcurrentHashMap<Int, OkHttpClient>()

    private fun clientFor(proxyPort: Int): OkHttpClient =
        if (proxyPort <= 0) client
        else tunnelClients.getOrPut(proxyPort) {
            client.newBuilder()
                .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", proxyPort)))
                .build()
        }

    /** ISO 3166-1 alpha-2 → 🇩🇪 style emoji (regional indicators). */
    fun flagEmoji(code: String): String {
        val upper = code.trim().uppercase()
        if (upper.length != 2 || upper.any { it !in 'A'..'Z' }) return ""
        val base = 0x1F1E6
        return buildString(4) {
            upper.forEach { appendCodePoint(base + (it - 'A')) }
        }
    }

    /**
     * Country of [address] (IP literal or domain), or null when unknown.
     * With a local [proxyPort] (VPN connected) the lookup goes through the
     * tunnel instead of a direct request.
     */
    suspend fun lookup(address: String, proxyPort: Int = 0): GeoCountry? = withContext(Dispatchers.IO) {
        val host = address.trim()
        if (host.isEmpty()) return@withContext null
        memo[host]?.let { return@withContext it }
        // Through the tunnel the proxy resolves the domain, so no direct DNS.
        val target = if (proxyPort > 0) host else resolveIp(host) ?: return@withContext null
        val country = queryIpWhoIs(target, proxyPort) ?: queryCountryIs(target, proxyPort)
            ?: return@withContext null
        memo[host] = country
        country
    }

    private fun resolveIp(host: String): String? {
        if (host.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) return host
        return runCatching {
            val all = InetAddress.getAllByName(host)
            (all.firstOrNull { it is Inet4Address } ?: all.firstOrNull())?.hostAddress
        }.getOrNull()
    }

    private fun queryIpWhoIs(ip: String, proxyPort: Int): GeoCountry? = runCatching {
        val request = Request.Builder()
            .url("https://ipwho.is/$ip?fields=success,country,country_code")
            .header("User-Agent", "ARAL-VPN")
            .build()
        clientFor(proxyPort).newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val json = JSONObject(body)
            if (!json.optBoolean("success", false)) return null
            val code = json.optString("country_code")
            if (code.length != 2) return null
            GeoCountry(code.uppercase(), json.optString("country"))
        }
    }.getOrNull()

    private fun queryCountryIs(ip: String, proxyPort: Int): GeoCountry? = runCatching {
        val request = Request.Builder()
            .url("https://api.country.is/$ip")
            .header("User-Agent", "ARAL-VPN")
            .build()
        clientFor(proxyPort).newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val body = response.body?.string() ?: return null
            val code = JSONObject(body).optString("country")
            if (code.length != 2) return null
            GeoCountry(code.uppercase(), code.uppercase())
        }
    }.getOrNull()
}
