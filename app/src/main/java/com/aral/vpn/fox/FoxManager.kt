package com.aral.vpn.fox

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/** Monthly quota state of a Firefox Account (GET /api/accounts, usage object). */
data class FoxUsage(
    val unlimited: Boolean = false,
    val limitBytes: Long = 0L,
    val remainingBytes: Long = 0L,
    val resetAt: String = "",
    val checkedAt: String = ""
) {
    val usedBytes: Long
        get() = if (unlimited || limitBytes <= 0L) 0L
        else (limitBytes - remainingBytes).coerceAtLeast(0L)

    val usedPercent: Double
        get() = if (unlimited || limitBytes <= 0L) 0.0
        else (usedBytes * 100.0 / limitBytes).coerceIn(0.0, 100.0)
}

/** One Firefox Account stored by the bundled Firefox VPN ("Fox") core. */
data class FoxAccount(
    val id: String,
    val email: String,
    val status: String,
    val active: Boolean,
    val usedPercent: Double,
    val hasPassword: Boolean,
    val enabled: Boolean = true,
    val usage: FoxUsage? = null,
    val reason: String = ""
)

/** One Mozilla/Fastly exit location from GET /api/locations. */
data class FoxLocation(
    val code: String,
    val name: String,
    val city: String,
    val server: String,
    val recommended: Boolean,
    val pingMs: Long = 0,
    val pingError: String = ""
)

/** One line from the core's log (GET /api/logs). */
data class FoxLogEntry(
    val id: Long,
    val level: String,
    val message: String
)

/** A running Firefox Accounts sign-in (POST/GET /api/signin). */
data class FoxSignIn(
    val id: String,
    val email: String,
    val step: String,
    val message: String,
    val error: String,
    val errorCode: String,
    val passwordAccepted: Boolean,
    val captcha: String,
    val accountId: String
) {
    val finished: Boolean
        get() = step == "done" || step == "failed" || step == "cancelled"

    val needsAnswer: Boolean
        get() = step == "need_email_code" || step == "need_totp" ||
            step == "need_unblock_code" || step == "need_captcha"
}

/** Result of starting the Fox tunnel for a VPN connection. */
data class FoxEndpoint(
    val host: String,
    val port: Int,
    val user: String,
    val pass: String,
    val locationName: String
)

data class FoxState(
    val starting: Boolean = false,
    val running: Boolean = false,
    val error: String? = null,
    val phase: String = "",
    val message: String = "",
    val code: String = "",
    val accounts: List<FoxAccount> = emptyList(),
    val locations: List<FoxLocation> = emptyList(),
    val selectedCountry: String = "",
    val locationName: String = "",
    val socksHost: String = "127.0.0.1",
    val socksPort: Int = 10810,
    val socksUser: String = "",
    val socksPass: String = ""
)

/**
 * Runs the bundled "Fox" core inside ARAL VPN.
 *
 * The core is a static Go binary bundled as libfoxcore.so in jniLibs and
 * started as a child process with its own data folder. It signs in to Firefox
 * Accounts, gets a Guardian ProxyPass and serves a local SOCKS5 proxy on
 * 127.0.0.1 that tunnels through Mozilla's Fastly servers. ARAL's Xray core
 * uses that proxy as its outbound, so Fox locations behave like any other
 * ARAL config.
 */
object FoxManager {

    const val FOX_ID = "fox"
    private const val TAG = "FoxManager"
    private const val HOST = "127.0.0.1"
    private const val DASH_PORT = 10820
    private const val BASE = "http://$HOST:$DASH_PORT"
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private val http = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    // Latency tests talk to every Mozilla location; they can take a while.
    private val slowHttp = http.newBuilder()
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(FoxState())
    val state: StateFlow<FoxState> = _state.asStateFlow()

    private val _pinging = MutableStateFlow(false)
    val pinging: StateFlow<Boolean> = _pinging.asStateFlow()

    /** When the last full latency test finished (0 = never in this session). */
    @Volatile var lastPingAt: Long = 0L
        private set

    @Volatile private var process: Process? = null
    @Volatile private var token: String? = null
    @Volatile private var appContext: Context? = null

    // ------------------------------------------------------------ lifecycle

    /**
     * Starts the Fox core when it is not running and loads its state.
     * Blocking: call it from a background thread.
     */
    @Synchronized
    fun ensureStarted(context: Context): Boolean {
        val ctx = context.applicationContext
        appContext = ctx
        val dir = File(ctx.filesDir, "fox").apply { mkdirs() }
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libfoxcore.so")
        if (!bin.exists()) {
            _state.value = _state.value.copy(
                starting = false,
                running = false,
                error = "Fox core binary is missing for this CPU type"
            )
            return false
        }
        val existing = process
        if (existing != null && existing.isAlive && token != null) return true

        _state.value = _state.value.copy(starting = true, error = null)
        try {
            prepareConfig(dir)
            token = null
            val log = File(dir, "fox.log")
            val pb = ProcessBuilder(bin.absolutePath, "-data-dir", dir.absolutePath, "-plain")
            pb.redirectErrorStream(true)
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            applyAndroidRoots(ctx, dir, pb.environment())
            val p = pb.start()
            process = p

            val deadline = System.currentTimeMillis() + 15_000
            while (System.currentTimeMillis() < deadline) {
                val tk = File(dir, "local-api.token")
                    .takeIf { it.exists() }?.readText()?.trim().orEmpty()
                if (tk.isNotEmpty()) {
                    token = tk
                    if (runCatching { statusJson() }.isSuccess) {
                        refresh()
                        _state.value = _state.value.copy(starting = false, running = true, error = null)
                        return true
                    }
                }
                if (!p.isAlive) break
                Thread.sleep(200)
            }
            val tail = runCatching { log.readLines().takeLast(6).joinToString(" | ") }.getOrDefault("")
            val exited = !p.isAlive
            if (exited) runCatching { p.destroyForcibly() }
            process = null
            token = null
            Log.w(TAG, "Fox core did not start (exited=$exited): $tail")
            val err = if (exited) {
                "Fox core stopped while starting"
            } else {
                "Fox core did not start in time"
            }
            _state.value = _state.value.copy(starting = false, running = false, error = err)
            return false
        } catch (t: Throwable) {
            process = null
            token = null
            _state.value = _state.value.copy(
                starting = false,
                running = false,
                error = t.message ?: t.javaClass.simpleName
            )
            return false
        }
    }

    /** Stops the Fox core process (used when a Fox VPN connection ends). */
    @Synchronized
    fun stop() {
        val p = process
        process = null
        token = null
        if (p != null) {
            runCatching { p.destroy() }
            if (!runCatching { p.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(false)) {
                runCatching { p.destroyForcibly() }
            }
        }
        _state.value = _state.value.copy(
            running = false,
            starting = false,
            phase = "",
            message = "",
            code = ""
        )
    }

    /** Keeps the core's own wording out of the ARAL UI. */
    internal fun branded(text: String): String = text
        .replace("Arman VPN app", "ARAL VPN")
        .replace("Arman VPN", "ARAL VPN")
        .replace("arman-vpn", "ARAL")

    /**
     * Creates or updates the core's config.json: the local SOCKS5 proxy listens
     * on loopback with a random login, the dashboard only on 127.0.0.1.
     */
    private fun prepareConfig(dir: File) {
        val file = File(dir, "config.json")
        val root = if (file.exists()) {
            runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }
        } else {
            JSONObject()
        }
        var changed = !file.exists()
        val proxy = root.optJSONObject("proxy") ?: JSONObject().also { root.put("proxy", it); changed = true }
        if (proxy.optString("listen") != "$HOST:10810") {
            proxy.put("listen", "$HOST:10810")
            changed = true
        }
        if (proxy.optString("username").isBlank() || proxy.optString("password").isBlank()) {
            proxy.put("username", "proxy" + (1000..9999).random())
            proxy.put("password", randomPassword(16))
            changed = true
        }
        val dash = root.optJSONObject("dashboard") ?: JSONObject().also { root.put("dashboard", it); changed = true }
        if (!dash.optBoolean("enabled", true)) {
            dash.put("enabled", true)
            changed = true
        }
        if (dash.optString("listen") != "$HOST:$DASH_PORT") {
            dash.put("listen", "$HOST:$DASH_PORT")
            changed = true
        }
        if (changed) {
            file.writeText(root.toString())
        }
    }

    /**
     * Same certificate trust as the reference app's mobile core
     * (core/mobile/roots.go): the core is a separate Go process, so it gets
     * Android's system roots and user-added roots through SSL_CERT_DIR, plus
     * the extra GlobalSign roots in SSL_CERT_FILE. Without this, Go's TLS
     * check fails with "certificate signed by unknown authority" and sign-in
     * never reaches Mozilla.
     */
    private fun applyAndroidRoots(ctx: Context, dir: File, env: MutableMap<String, String>) {
        val apex = File("/apex/com.android.conscrypt/cacerts").isDirectory
        val store = if (apex) "/apex/com.android.conscrypt/cacerts" else "/system/etc/security/cacerts"
        env["SSL_CERT_DIR"] = store + ":/data/misc/keychain/certs-added"
        runCatching {
            val file = File(dir, "extra-roots.pem")
            if (!file.exists() || file.length() == 0L) {
                ctx.assets.open("fox-extra-roots.pem").use { ins ->
                    file.outputStream().use { out -> ins.copyTo(out) }
                }
            }
            env["SSL_CERT_FILE"] = file.absolutePath
        }
    }

    private fun randomPassword(length: Int): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        return buildString { repeat(length) { append(alphabet.random()) } }
    }

    // ------------------------------------------------------------------ API

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        client: OkHttpClient = http
    ): JSONObject {
        val tk = token ?: error("Fox core is not running")
        val builder = Request.Builder().url(BASE + path).header("X-Local-Token", tk)
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> builder.delete()
            else -> builder.method(method, (body?.toString() ?: "{}").toRequestBody(JSON))
        }
        client.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val obj = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (!resp.isSuccessful) {
                val msg = obj.optString("error").ifBlank { "HTTP ${resp.code}" }
                throw IllegalStateException(msg)
            }
            return obj
        }
    }

    private fun statusJson(): JSONObject = request("GET", "/api/status")

    /** Reloads status, accounts, locations and proxy details into [state]. */
    @Synchronized
    fun refresh() {
        if (token == null) return
        runCatching {
            val status = statusJson()
            val st = status.optJSONObject("state")

            val accounts = ArrayList<FoxAccount>()
            val accArr = request("GET", "/api/accounts").optJSONArray("accounts") ?: JSONArray()
            for (i in 0 until accArr.length()) {
                val a = accArr.optJSONObject(i) ?: continue
                accounts += FoxAccount(
                    id = a.optString("id"),
                    email = a.optString("email").ifBlank { a.optString("name") },
                    status = a.optString("status"),
                    active = a.optBoolean("active"),
                    usedPercent = a.optDouble("used_percent", 0.0).takeIf { it.isFinite() } ?: 0.0,
                    hasPassword = a.optBoolean("has_password"),
                    enabled = a.optBoolean("enabled", true),
                    usage = a.optJSONObject("usage")?.let { u ->
                        FoxUsage(
                            unlimited = u.optBoolean("unlimited"),
                            limitBytes = u.optLong("limit_bytes"),
                            remainingBytes = u.optLong("remaining_bytes"),
                            resetAt = u.optString("reset_at"),
                            checkedAt = u.optString("checked_at")
                        )
                    },
                    reason = a.optString("reason")
                )
            }

            val locations = ArrayList<FoxLocation>()
            val locArr = request("GET", "/api/locations").optJSONArray("locations") ?: JSONArray()
            for (i in 0 until locArr.length()) {
                val l = locArr.optJSONObject(i) ?: continue
                locations += FoxLocation(
                    code = l.optString("code"),
                    name = l.optString("name"),
                    city = l.optString("city"),
                    server = l.optString("server"),
                    recommended = l.optBoolean("recommended"),
                    pingMs = l.optLong("ping_ms", 0L),
                    pingError = l.optString("ping_error")
                )
            }

            val proxy = request("GET", "/api/settings")
                .optJSONObject("config")?.optJSONObject("proxy")
            val listen = proxy?.optString("listen").orEmpty()
            val port = listen.substringAfterLast(":", "").toIntOrNull() ?: 10810
            val host = listen.substringBeforeLast(":", HOST).ifBlank { HOST }
            val country = proxy?.optString("country").orEmpty()
            val locationName = when {
                country.isBlank() ->
                    locations.firstOrNull { it.recommended }?.name ?: "Recommended"
                else -> locations.firstOrNull { it.code.equals(country, true) }?.name ?: country
            }

            _state.value = _state.value.copy(
                running = true,
                error = null,
                phase = st?.optString("phase").orEmpty(),
                message = st?.optString("message").orEmpty(),
                code = st?.optString("code").orEmpty(),
                accounts = accounts,
                locations = locations,
                selectedCountry = country,
                locationName = locationName,
                socksHost = host,
                socksPort = port,
                socksUser = proxy?.optString("username").orEmpty(),
                socksPass = proxy?.optString("password").orEmpty()
            )
        }.onFailure { Log.w(TAG, "refresh failed: ${it.message}") }
    }

    // -------------------------------------------------------------- sign-in

    private fun parseSignIn(j: JSONObject): FoxSignIn = FoxSignIn(
        id = j.optString("id"),
        email = j.optString("email"),
        step = j.optString("step"),
        message = branded(j.optString("message")),
        error = branded(j.optString("error")),
        errorCode = j.optString("error_code"),
        passwordAccepted = j.optBoolean("password_accepted"),
        captcha = j.optString("captcha"),
        accountId = j.optString("account_id")
    )

    /** Signs an existing account in again with its stored password. */
    fun startSignInAgain(accountId: String): FoxSignIn =
        parseSignIn(
            request("POST", "/api/signin", JSONObject().put("account_id", accountId))
        )

    /** Starts a Firefox Accounts sign-in with the email and password typed in ARAL. */
    fun startSignIn(email: String, password: String): FoxSignIn =
        parseSignIn(
            request(
                "POST", "/api/signin",
                JSONObject().put("email", email).put("password", password)
            )
        )

    /** Answers the current step: a code, an unblock code or a CAPTCHA. */
    fun answerSignIn(id: String, value: String): FoxSignIn =
        parseSignIn(request("POST", "/api/signin/$id", JSONObject().put("value", value)))

    /** Adds the account from the session token that the browser login page gave. */
    fun startBrowserSignIn(email: String, sessionToken: String): FoxSignIn =
        parseSignIn(
            request(
                "POST", "/api/signin/browser",
                JSONObject().put("email", email).put("session_token", sessionToken)
            )
        )

    fun signInState(id: String): FoxSignIn = parseSignIn(request("GET", "/api/signin/$id"))

    fun cancelSignIn(id: String) {
        runCatching { request("DELETE", "/api/signin/$id") }
    }

    /** Opens the local sign-in proxy for the browser login page; its address or null. */
    fun openSignInProxy(): String? = runCatching {
        request("POST", "/api/signin/browser/proxy", JSONObject().put("port", 0))
            .optString("address")
            .ifBlank { null }
    }.getOrNull()

    /** Closes the sign-in proxy when the login page closes. */
    fun closeSignInProxy() {
        runCatching { request("DELETE", "/api/signin/browser/proxy") }
    }

    // ------------------------------------------------------------ accounts / servers

    fun activateAccount(id: String) {
        request("POST", "/api/accounts/$id/activate", JSONObject())
        refresh()
    }

    fun setAccountEnabled(id: String, enabled: Boolean) {
        request("POST", "/api/accounts/$id/enabled", JSONObject().put("enabled", enabled))
        refresh()
    }

    fun removeAccount(id: String) {
        request("DELETE", "/api/accounts/$id")
        refresh()
    }

    fun refreshAccount(id: String) {
        request("POST", "/api/accounts/$id/refresh", JSONObject())
        refresh()
    }

    /**
     * Reads the quota again from Firefox for every account whose figure is
     * unknown or older than [maxAgeMs] (a day by default, the same as the
     * reference app). Blocking: call it from a background thread.
     */
    fun refreshStaleQuotas(maxAgeMs: Long = 24L * 60L * 60L * 1000L) {
        if (token == null) return
        val now = System.currentTimeMillis()
        val stale = _state.value.accounts.filter { acc ->
            val checked = acc.usage?.checkedAt.orEmpty()
            if (checked.isBlank()) return@filter true
            val at = runCatching {
                java.time.OffsetDateTime.parse(checked).toInstant().toEpochMilli()
            }.getOrNull() ?: return@filter true
            now - at > maxAgeMs
        }
        if (stale.isEmpty()) return
        var changed = false
        for (acc in stale) {
            val ok = runCatching {
                request("POST", "/api/accounts/${acc.id}/refresh", JSONObject())
                true
            }.getOrDefault(false)
            changed = changed || ok
        }
        if (changed) refresh()
    }

    /** Selects a Mozilla location; "" is the recommended location. */
    fun setLocation(country: String) {
        request("POST", "/api/location", JSONObject().put("country", country))
        refresh()
    }

    /**
     * True when the server list has no latency figures yet or the last test
     * is older than [maxAgeMs]. Keeps the automatic test from running every
     * time the Servers tab opens.
     */
    fun needsPing(locations: List<FoxLocation>, maxAgeMs: Long = 15L * 60L * 1000L): Boolean {
        if (locations.isEmpty()) return false
        val hasFigures = locations.any { it.pingMs > 0 || it.pingError.isNotBlank() }
        if (!hasFigures) return true
        val last = lastPingAt
        return last == 0L || System.currentTimeMillis() - last > maxAgeMs
    }

    /**
     * Measures the latency of every location. Blocking; can take a minute.
     * The results land in [state] through [refresh]. Returns false when a
     * test is already running.
     */
    @Volatile
    private var pingAgain = false

    fun testLocations(): Boolean {
        // NOT @Synchronized: the slow latency probe must never block
        // prepareForConnect()/stop() on the object monitor. Only the ping flag
        // is atomic; refresh() keeps its own short lock.
        // A manual tap while the automatic test is running is never ignored:
        // it schedules one fresh pass right after the current one.
        if (!_pinging.compareAndSet(false, true)) {
            pingAgain = true
            return true
        }
        var failure: Throwable? = null
        try {
            do {
                pingAgain = false
                try {
                    request(
                        "POST", "/api/locations/ping",
                        JSONObject().put("fresh", true),
                        slowHttp
                    )
                    lastPingAt = System.currentTimeMillis()
                } catch (t: Throwable) {
                    failure = t
                    break
                }
                runCatching { refresh() }
            } while (pingAgain)
        } finally {
            pingAgain = false
            _pinging.value = false
            runCatching { refresh() }
        }
        failure?.let { throw it }
        return true
    }

    // ---------------------------------------------------------------- settings

    /** Reads the core's config (GET /api/settings). */
    fun coreConfig(): JSONObject =
        request("GET", "/api/settings").optJSONObject("config") ?: JSONObject()

    /** Saves a modified copy of [coreConfig] back to the core. */
    fun saveCoreConfig(config: JSONObject) {
        request("PUT", "/api/settings", JSONObject().put("config", config))
        refresh()
    }

    fun resetCoreSettings() {
        request("POST", "/api/settings/reset", JSONObject())
        refresh()
    }

    /** The core's recent log lines. */
    fun logs(): List<FoxLogEntry> {
        val arr = request("GET", "/api/logs?after=0").optJSONArray("entries") ?: JSONArray()
        val out = ArrayList<FoxLogEntry>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            out += FoxLogEntry(
                id = e.optLong("id"),
                level = e.optString("level"),
                message = branded(e.optString("message"))
            )
        }
        return out
    }

    // -------------------------------------------------------------- connect

    private fun socksOpen(port: Int): Boolean = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(HOST, port), 400)
            true
        }
    }.getOrDefault(false)

    /**
     * Starts the Fox core, turns its proxy on and waits until the local SOCKS5
     * listener is ready. Blocking: call it from a background thread.
     * Throws IllegalStateException("NO_ACCOUNT") when no Firefox Account is
     * signed in, or another message when connecting failed.
     */
    @Synchronized
    fun prepareForConnect(context: Context): FoxEndpoint {
        if (!ensureStarted(context)) {
            throw IllegalStateException(_state.value.error ?: "Fox core did not start")
        }
        refresh()
        if (_state.value.accounts.isEmpty()) {
            throw IllegalStateException("NO_ACCOUNT")
        }
        request("POST", "/api/power", JSONObject().put("on", true))

        val deadline = System.currentTimeMillis() + 45_000
        var lastMessage = ""
        while (System.currentTimeMillis() < deadline) {
            refresh()
            val cur = _state.value
            val phase = cur.phase
            val msg = cur.message
            when {
                phase == "running" && socksOpen(cur.socksPort) -> {
                    return FoxEndpoint(
                        host = cur.socksHost,
                        port = cur.socksPort,
                        user = cur.socksUser,
                        pass = cur.socksPass,
                        locationName = cur.locationName
                    )
                }
                phase == "error" -> throw IllegalStateException(
                    branded(msg).ifBlank { "Fox proxy error" }
                )
                phase == "waiting" && (cur.code == "no_accounts" || cur.code == "no_usable_account") ->
                    throw IllegalStateException(branded(msg).ifBlank { "No usable Fox account" })
            }
            lastMessage = msg
            Thread.sleep(500)
        }
        throw IllegalStateException(branded(lastMessage).ifBlank { "Fox proxy did not start in time" })
    }
}
