package com.aral.vpn.fox

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.Call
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
    val socksPass: String = "",
    /** Locations still waiting for a result in the running delay test. */
    val pendingPings: Set<String> = emptySet(),
    val pingDone: Int = 0,
    val pingTotal: Int = 0,
    /** When the core last measured the locations (0 = never). */
    val pingedAt: Long = 0L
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

    /** HTTP call of the running streamed delay test, so it can be cancelled. */
    @Volatile private var pingCall: Call? = null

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

    /** True while the bundled core process is alive. */
    fun isAlive(): Boolean = process?.isAlive == true

    /** Stops the Fox core process (used when a Fox VPN connection ends). */
    @Synchronized
    fun stop() {
        // A running delay test belongs to the core that is about to stop.
        pingCancelled = true
        runCatching { pingCall?.cancel() }
        stopWarp()
        val p = process
        process = null
        token = null
        if (p != null) {
            runCatching { p.destroy() }
            if (!runCatching { p.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(false)) {
                runCatching { p.destroyForcibly() }
            }
        }
        _state.update {
            it.copy(
                running = false,
                starting = false,
                phase = "",
                message = "",
                code = "",
                pendingPings = emptySet(),
                pingDone = 0,
                pingTotal = 0
            )
        }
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

    // --------------------------------------------------------------- WARP

    // The WARP engine (Aether, the same engine the reference app ships as
    // libaether.so) is how Mozilla is reached from networks that block
    // Mozilla's servers (Iran): it opens a MASQUE tunnel to Cloudflare and
    // serves it as a local SOCKS5 proxy. The core sends every connection to
    // Mozilla and to the control plane (sign-in, Guardian token, server list,
    // latency tests) through `network.upstream_proxy`, so Mozilla answers
    // when direct, alternate, SNI-split and first-byte routes all time out.
    //
    // The engine runs as a child process beside the core, exactly as the
    // reference app's core runs it (internal/warp in the core source), and
    // its supervision copies that code: it picks a server name that gets
    // through before starting, tries the ways lightest first (sni, plain,
    // fragment, fragment-fine), switches way when no gateway answers or when
    // tunnels are cut soon after they come up, waits longer after each full
    // round, and remembers what worked. It is kept alive by the VPN service
    // while a Fox connection is up, not only while the Fox screen is open.

    private const val WARP_PORT = 10830
    private const val WARP_PROBE_HOST = "162.159.198.2"
    private const val WARP_PROBE_PORT = 443
    private const val WARP_SNI_PROBE_WAIT_MS = 4_000L
    private const val WARP_SNI_PREFER_WAIT_MS = 1_500L
    private const val WARP_SHORT_TUNNEL_MS = 60_000L
    private const val WARP_CUT_SHORT_LIMIT = 3
    private val WARP_RESTART_STEPS = longArrayOf(2_000L, 5_000L, 15_000L, 30_000L, 60_000L)
    private val WARP_SNI_NAMES = listOf(
        "android.chat.openai.com", "openai.com", "chatgpt.com",
        "grok.com", "nodejs.org", "hubspot.com"
    )

    /** One way of reaching a WARP gateway (evasion.Tunnels in the core). */
    private enum class WarpWay(
        val label: String,
        val args: List<String>,
        val env: List<String>,
        val picksSni: Boolean
    ) {
        SNI("sni", emptyList(), emptyList(), true),
        PLAIN("plain", emptyList(), emptyList(), false),
        FRAGMENT(
            "fragment",
            listOf("--fragment", "--fragment-size", "100-200", "--fragment-delay", "1-3"),
            listOf("AETHER_MASQUE_H2_FRAGMENT_SNI=1"),
            false
        ),
        FRAGMENT_FINE(
            "fragment-fine",
            listOf("--fragment"),
            listOf("AETHER_MASQUE_H2_FRAGMENT_SNI=1"),
            false
        )
    }

    private val warpWays = WarpWay.values().toList()

    // Guards only the engine process state; core API calls stay outside it so
    // they never wait on this lock while holding another one.
    private val warpLock = Any()
    // One supervisor at a time: the UI poll, awaitWarp and the VPN service all
    // call ensureWarp().
    private val warpSupervise = Any()

    @Volatile private var warpProcess: Process? = null
    @Volatile private var warpPort: Int = 0
    @Volatile private var warpReady: Boolean = false
    @Volatile private var warpNoGateway: Boolean = false
    @Volatile private var warpStartedAt: Long = 0L
    @Volatile private var warpUpAt: Long = 0L
    @Volatile private var warpShortTunnels: Int = 0
    @Volatile private var warpAttempt: Int = 0
    @Volatile private var warpWayIndex: Int = 0
    @Volatile private var warpTriedWays: Int = 0
    @Volatile private var warpFailRounds: Int = 0
    @Volatile private var warpNextStartAt: Long = 0L
    @Volatile private var warpGeneration: Int = 0
    @Volatile private var warpStopping: Boolean = false
    @Volatile private var warpCurrentWay: WarpWay = WarpWay.SNI
    @Volatile private var warpCurrentSni: String = ""
    @Volatile private var warpLogFile: File? = null
    @Volatile private var warpLogOffset: Long = 0L
    @Volatile private var warpStateFile: File? = null
    @Volatile private var warpEverStarted: Boolean = false

    /** True while the WARP tunnel is up and the core goes through it. */
    fun isWarpReady(): Boolean = warpReady && warpProcess?.isAlive == true && warpPort > 0

    private fun freeWarpPort(): Int {
        for (port in WARP_PORT until WARP_PORT + 10) {
            val ok = runCatching {
                java.net.ServerSocket().use { s ->
                    s.reuseAddress = true
                    s.bind(InetSocketAddress(HOST, port))
                    true
                }
            }.getOrDefault(false)
            if (ok) return port
        }
        return runCatching {
            java.net.ServerSocket(0, 0, java.net.InetAddress.getByName(HOST)).use { it.localPort }
        }.getOrDefault(0)
    }

    // ------------------------------------------------------ remember what worked

    /** Last way and server name that carried a tunnel (state.txt in the warp folder). */
    private fun rememberedWayIndex(): Int {
        val text = runCatching { warpStateFile?.takeIf { it.exists() }?.readText().orEmpty() }
            .getOrDefault("")
        val way = text.lineSequence()
            .firstOrNull { it.startsWith("way=") }
            ?.substringAfter("way=")?.trim().orEmpty()
        val index = warpWays.indexOfFirst { it.label == way }
        return if (index >= 0) index else 0
    }

    private fun rememberedSni(): String {
        val text = runCatching { warpStateFile?.takeIf { it.exists() }?.readText().orEmpty() }
            .getOrDefault("")
        return text.lineSequence()
            .firstOrNull { it.startsWith("sni=") }
            ?.substringAfter("sni=")?.trim().orEmpty()
    }

    private fun rememberWarp(way: WarpWay, sni: String) {
        val file = warpStateFile ?: return
        runCatching {
            val old = if (file.exists()) file.readText() else ""
            val oldSni = old.lineSequence().firstOrNull { it.startsWith("sni=") }
                ?.substringAfter("sni=")?.trim().orEmpty()
            val oldPing = old.lineSequence().firstOrNull { it.startsWith("ping=") }
                ?.trim().orEmpty()
            val keepSni = if (way.picksSni) sni else oldSni
            file.writeText("way=${way.label}\nsni=$keepSni\n$oldPing\n")
        }
    }

    /** Time of the last saved location ping (ms), kept across app restarts. */
    private fun rememberedPingAt(): Long {
        val text = runCatching { warpStateFile?.takeIf { it.exists() }?.readText().orEmpty() }
            .getOrDefault("")
        return text.lineSequence()
            .firstOrNull { it.startsWith("ping=") }
            ?.substringAfter("ping=")?.trim()?.toLongOrNull() ?: 0L
    }

    /**
     * Saves the ping timestamp beside the WARP way, so reopening the app in
     * under ten minutes does not trigger another full location ping pass.
     */
    private fun rememberPing(at: Long) {
        val file = warpStateFile ?: return
        runCatching {
            val old = if (file.exists()) file.readLines() else emptyList()
            val kept = old.filter { it.isNotBlank() && !it.startsWith("ping=") }
            file.writeText((kept + "ping=$at").joinToString("\n") + "\n")
        }
    }

    // ----------------------------------------------------------- server name

    /** One TLS handshake to a WARP gateway with [name]; true when it got through. */
    private fun probeSni(name: String, timeoutMs: Int): Boolean = runCatching {
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(WARP_PROBE_HOST, WARP_PROBE_PORT), timeoutMs)
            raw.soTimeout = timeoutMs
            val trustAll = object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(
                    chain: Array<out java.security.cert.X509Certificate>?, authType: String?
                ) = Unit
                override fun checkServerTrusted(
                    chain: Array<out java.security.cert.X509Certificate>?, authType: String?
                ) = Unit
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> =
                    emptyArray()
            }
            val context = javax.net.ssl.SSLContext.getInstance("TLS")
            context.init(null, arrayOf<javax.net.ssl.TrustManager>(trustAll), null)
            val ssl = context.socketFactory.createSocket(raw, name, WARP_PROBE_PORT, true)
                as javax.net.ssl.SSLSocket
            val params = ssl.sslParameters
            params.serverNames = listOf(javax.net.ssl.SNIHostName(name))
            params.applicationProtocols = arrayOf("h2")
            ssl.sslParameters = params
            ssl.startHandshake()
            runCatching { ssl.close() }
            true
        } finally {
            runCatching { raw.close() }
        }
    }.getOrDefault(false)

    /**
     * Tries every candidate name at once and returns the first, in order,
     * whose handshake succeeded (the reference core does the same before it
     * starts the engine, so a blocked name costs seconds, not a whole scan).
     */
    private fun pickWarpSni(names: List<String>): String {
        if (names.isEmpty()) return ""
        val count = names.size
        val ok = BooleanArray(count)
        val done = BooleanArray(count)
        val signal = Object()
        names.forEachIndexed { i, name ->
            Thread {
                val passed = probeSni(name, WARP_SNI_PROBE_WAIT_MS.toInt() - 500)
                synchronized(signal) {
                    ok[i] = passed
                    done[i] = true
                    signal.notifyAll()
                }
            }.also { it.isDaemon = true; it.start() }
        }
        val start = System.currentTimeMillis()
        var firstSuccessAt = 0L
        synchronized(signal) {
            while (true) {
                var earlierDone = true
                for (i in 0 until count) {
                    if (ok[i] && earlierDone) return names[i]
                    if (!done[i]) earlierDone = false
                }
                val now = System.currentTimeMillis()
                if (firstSuccessAt == 0L && ok.any { it }) firstSuccessAt = now
                if (firstSuccessAt > 0L && now - firstSuccessAt >= WARP_SNI_PREFER_WAIT_MS) {
                    for (i in 0 until count) if (ok[i]) return names[i]
                    return ""
                }
                if (now - start >= WARP_SNI_PROBE_WAIT_MS) return ""
                if (done.all { it }) break
                runCatching { signal.wait(50L) }
            }
            for (i in 0 until count) if (ok[i]) return names[i]
        }
        return ""
    }

    /** Remembered name first, then the reference list, each once. */
    private fun sniCandidates(): List<String> {
        val out = ArrayList<String>(WARP_SNI_NAMES.size + 1)
        val seen = HashSet<String>()
        val remembered = rememberedSni().lowercase()
        if (remembered.isNotEmpty()) {
            out += remembered
            seen += remembered
        }
        for (name in WARP_SNI_NAMES) {
            val n = name.lowercase()
            if (seen.add(n)) out += n
        }
        return out
    }

    // ------------------------------------------------------------- process

    /**
     * Kills engine processes of this app that were left behind by a previous
     * app process (after a crash, force-stop race or update). Only processes
     * whose command line is this app's own libaether.so are touched.
     */
    private fun reapOrphanWarpEngines(ctx: Context) {
        if (warpProcess != null) return
        val myPid = android.os.Process.myPid()
        val pkg = ctx.packageName
        val dirs = runCatching { File("/proc").listFiles() }.getOrNull() ?: return
        for (d in dirs) {
            val pid = d.name.toIntOrNull() ?: continue
            if (pid == myPid || pid <= 1) continue
            val cmd = runCatching { File(d, "cmdline").readBytes() }.getOrNull() ?: continue
            if (cmd.isEmpty()) continue
            val text = String(cmd, Charsets.UTF_8)
            if (!text.contains("libaether.so") || !text.contains(pkg)) continue
            runCatching {
                android.os.Process.sendSignal(pid, 9)
                Log.i(TAG, "reaped orphan WARP engine pid=$pid")
            }
        }
    }

    /** Starts the engine on a free loopback port; false when it cannot start. */
    private fun startWarpEngineLocked(ctx: Context, bin: File, way: WarpWay, sni: String): Boolean {
        // An engine left behind by a killed app process still holds its
        // loopback port (Rust ignores SIGPIPE and has no parent-death check).
        // Kill such orphans of this app before picking a port (ArasClient does
        // the same), so the port stays stable and no battery is wasted.
        reapOrphanWarpEngines(ctx)
        val port = freeWarpPort()
        if (port <= 0) return false
        val dir = File(ctx.filesDir, "fox/warp").apply { mkdirs() }
        val log = File(dir, "aether.log")
        return try {
            log.appendText("\n--- ARAL: engine start way=${way.label} port=$port sni=${sni.ifBlank { "-" }} ---\n")
            warpLogFile = log
            warpLogOffset = log.length()
            val args = ArrayList<String>(8)
            args += listOf("--masque", "--h2", "--bind", "$HOST:$port")
            args += way.args
            val pb = ProcessBuilder(listOf(bin.absolutePath) + args)
            pb.directory(dir)
            pb.redirectErrorStream(true)
            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(log))
            val env = pb.environment()
            // Same tuning as the reference core: a turbo scan stops at the
            // first gateway that answers, and the inner MTU fits a mobile
            // path. Its own keepalive timing is left alone on purpose.
            env["NO_COLOR"] = "1"
            env["AETHER_QUICK_RECONNECT"] = "1"
            env["AETHER_SCAN"] = "turbo"
            env["AETHER_MASQUE_MTU"] = "1280"
            env["LD_LIBRARY_PATH"] = ctx.applicationInfo.nativeLibraryDir
            way.env.forEach { kv ->
                val key = kv.substringBefore("=", "")
                if (key.isNotEmpty()) env[key] = kv.substringAfter("=", "")
            }
            if (way.picksSni && sni.isNotBlank()) env["AETHER_MASQUE_SNI"] = sni
            val p = pb.start()
            warpProcess = p
            warpPort = port
            warpReady = false
            warpNoGateway = false
            warpStartedAt = System.currentTimeMillis()
            warpUpAt = 0L
            warpShortTunnels = 0
            warpCurrentWay = way
            warpCurrentSni = sni
            warpAttempt++
            warpEverStarted = true
            Log.i(TAG, "WARP engine started way=${way.label} port=$port sni=${sni.ifBlank { "-" }}")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "WARP engine did not start: ${t.message}")
            warpProcess = null
            warpPort = 0
            warpReady = false
            false
        }
    }

    /** Reads what the engine wrote since the last check (call under warpLock). */
    private fun checkWarpLog() {
        val log = warpLogFile ?: return
        val len = if (log.exists()) log.length() else 0L
        if (len <= warpLogOffset) return
        val text = runCatching {
            java.io.RandomAccessFile(log, "r").use { raf ->
                val end = minOf(len, warpLogOffset + (1L shl 20))
                val buf = ByteArray((end - warpLogOffset).toInt())
                raf.seek(warpLogOffset)
                raf.readFully(buf)
                warpLogOffset = end
                String(buf, Charsets.UTF_8)
            }
        }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.contains("socks5 server listening") -> {
                    val firstUp = !warpReady
                    warpReady = true
                    warpUpAt = now
                    warpShortTunnels = 0
                    warpNoGateway = false
                    if (firstUp) {
                        warpTriedWays = 0
                        warpFailRounds = 0
                        rememberWarp(warpCurrentWay, warpCurrentSni)
                        Log.i(TAG, "WARP tunnel ready way=${warpCurrentWay.label} sni=${warpCurrentSni.ifBlank { "-" }}")
                    }
                }
                line.contains("no usable MASQUE gateway found") -> {
                    warpNoGateway = true
                    warpReady = false
                }
                line.contains("tunnel ended") -> {
                    // A cut tunnel: three short ones in a row end this way.
                    warpReady = false
                    if (warpUpAt == 0L || now - warpUpAt < WARP_SHORT_TUNNEL_MS) {
                        warpShortTunnels++
                    } else {
                        warpShortTunnels = 0
                    }
                    warpUpAt = 0L
                }
                line.contains("reconnecting") -> {
                    warpReady = false
                    warpUpAt = 0L
                }
            }
        }
    }

    /** Stops the engine process; the state is cleared (call under warpLock). */
    private fun stopWarpEngineLocked() {
        val p = warpProcess
        warpProcess = null
        warpPort = 0
        warpReady = false
        warpNoGateway = false
        warpStartedAt = 0L
        warpUpAt = 0L
        if (p != null) {
            runCatching { p.destroy() }
            if (!runCatching { p.waitFor(1, TimeUnit.SECONDS) }.getOrDefault(false)) {
                runCatching { p.destroyForcibly() }
            }
        }
    }

    /**
     * Moves to the next way right away; after a full round with no tunnel it
     * waits (2, 5, 15, 30, 60 s) and starts again from the remembered way.
     */
    private fun rotateWayLocked() {
        warpTriedWays++
        if (warpTriedWays >= warpWays.size) {
            warpTriedWays = 0
            warpFailRounds++
            warpWayIndex = rememberedWayIndex()
            val wait = WARP_RESTART_STEPS[minOf(warpFailRounds - 1, WARP_RESTART_STEPS.lastIndex)]
            warpNextStartAt = System.currentTimeMillis() + wait
        } else {
            warpWayIndex = (warpWayIndex + 1) % warpWays.size
            warpNextStartAt = 0L
        }
    }

    /** Points the core's control plane and Mozilla connections at our engine. */
    private fun applyWarpProxy() {
        val port = warpPort
        if (port <= 0) return
        val addr = "$HOST:$port"
        runCatching {
            val cfg = coreConfig()
            val net = cfg.optJSONObject("network") ?: JSONObject().also { cfg.put("network", it) }
            if (net.optBoolean("upstream_proxy_enabled") &&
                net.optString("upstream_proxy") == addr &&
                net.optString("upstream_proxy_type") == "socks5"
            ) return
            net.put("upstream_proxy", addr)
            net.put("upstream_proxy_type", "socks5")
            net.put("upstream_proxy_enabled", true)
            net.put("upstream_proxy_username", "")
            net.put("upstream_proxy_password", "")
            saveCoreConfig(cfg)
            Log.i(TAG, "FOX reaches Mozilla through the WARP engine at $addr")
        }.onFailure { Log.w(TAG, "could not use the WARP engine: ${it.message}") }
    }

    /** Clears an upstream proxy left over from an earlier session. */
    private fun clearStaleWarpProxy() {
        if (token == null) return
        runCatching {
            val cfg = coreConfig()
            val net = cfg.optJSONObject("network") ?: return
            if (!net.optBoolean("upstream_proxy_enabled")) return
            val addr = net.optString("upstream_proxy")
            val port = addr.substringAfterLast(":", "").toIntOrNull() ?: return
            if (!addr.startsWith("$HOST:") || port !in WARP_PORT until WARP_PORT + 10) return
            net.put("upstream_proxy_enabled", false)
            request("PUT", "/api/settings", JSONObject().put("config", cfg))
            refresh()
        }
    }

    /**
     * Keeps the WARP engine running: starts it, notices when its tunnel is up
     * or cut, switches way when needed and points the core at it. Blocking:
     * call it from a background thread. Returns true when the tunnel is up
     * and the core uses it.
     */
    fun ensureWarp(context: Context): Boolean {
        val ctx = context.applicationContext
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libaether.so")
        if (!bin.exists()) {
            synchronized(warpLock) { if (warpProcess != null) stopWarpEngineLocked() }
            clearStaleWarpProxy()
            return false
        }
        if (warpStateFile == null) warpStateFile = File(ctx.filesDir, "fox/warp/state.txt")
        val ready = synchronized(warpSupervise) supervise@{
            if (warpStopping) return false
            var started = false
            var up = false
            var startWay: WarpWay? = null
            var startSni = ""
            var gen = 0
            synchronized(warpLock) {
                val p = warpProcess
                if (p != null && p.isAlive) {
                    checkWarpLog()
                    if (warpNoGateway || warpShortTunnels >= WARP_CUT_SHORT_LIMIT) {
                        // No gateway on this way, or tunnels cut soon after they
                        // came up: end the run and try the next way at once.
                        warpNoGateway = false
                        warpShortTunnels = 0
                        stopWarpEngineLocked()
                        rotateWayLocked()
                    } else {
                        up = warpReady
                    }
                } else if (p != null) {
                    // It ran and exited on its own (no gateway, or a crash).
                    checkWarpLog()
                    val rotate = warpNoGateway || warpReady || warpShortTunnels > 0
                    warpNoGateway = false
                    stopWarpEngineLocked()
                    if (rotate) {
                        rotateWayLocked()
                    } else {
                        warpNextStartAt = System.currentTimeMillis() + 2_000L
                    }
                }
                if (!up && warpProcess == null) {
                    val now = System.currentTimeMillis()
                    if (warpNextStartAt > now) return@synchronized
                    if (warpNextStartAt == 0L && !warpEverStarted) {
                        warpWayIndex = rememberedWayIndex()
                    }
                    warpNextStartAt = 0L
                    startWay = warpWays[warpWayIndex % warpWays.size]
                    startSni = if (startWay!!.picksSni) rememberedSni() else ""
                    gen = warpGeneration
                    started = true
                }
            }
            if (up) {
                if (token != null) applyWarpProxy()
                return@supervise true
            }
            if (!started || startWay == null) return@supervise false

            var sni = startSni
            if (startWay!!.picksSni) {
                // Names are probed outside warpLock so stop() never waits on it.
                val candidates = sniCandidates()
                val ordered = if (startSni.isNotBlank()) {
                    listOf(startSni) + candidates.filter { !it.equals(startSni, true) }
                } else {
                    candidates
                }
                val chosen = pickWarpSni(ordered)
                if (chosen.isBlank()) {
                    // No name got through at all: this way cannot start now.
                    synchronized(warpLock) {
                        if (gen == warpGeneration) {
                            Log.w(TAG, "WARP: none of ${candidates.size} server names got through")
                            rotateWayLocked()
                        }
                    }
                    return@supervise false
                }
                sni = chosen
            }
            synchronized(warpLock) {
                if (gen != warpGeneration) return@synchronized false
                val cur = warpProcess
                if (cur != null && cur.isAlive) return@synchronized false
                val ok = startWarpEngineLocked(ctx, bin, startWay!!, sni)
                if (!ok) {
                    rotateWayLocked()
                    warpNextStartAt = System.currentTimeMillis() + 2_000L
                }
                false
            }
        }
        return ready
    }

    /**
     * Waits until the WARP tunnel is up (up to [timeoutMs]) before a test or
     * a connection that needs Mozilla. Blocking: call it from IO.
     */
    fun awaitWarp(context: Context, timeoutMs: Long = 25_000L): Boolean {
        val ctx = context.applicationContext
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libaether.so")
        if (!bin.exists()) return false
        // After a full failed round (WARP blocked on this network) do not
        // make a connect or a ping test wait the whole budget: give the
        // engine a few seconds, then let the core try the direct path while
        // the supervisor keeps rotating ways in the background.
        if (!isWarpReady() && warpFailRounds > 0) {
            val short = minOf(timeoutMs, 6_000L)
            val shortDeadline = System.currentTimeMillis() + short
            while (true) {
                if (ensureWarp(ctx)) return true
                if (System.currentTimeMillis() >= shortDeadline) return false
                Thread.sleep(250)
            }
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (ensureWarp(ctx)) return true
            if (System.currentTimeMillis() >= deadline) return false
            Thread.sleep(250)
        }
    }

    /**
     * The phone moved to another network (Wi-Fi <-> mobile): the old tunnel
     * belonged to the network that is gone. Start again from the remembered
     * way with fresh names, as the reference core does on a change.
     */
    fun onNetworkChanged() {
        synchronized(warpLock) {
            warpGeneration++
            warpNextStartAt = 0L
            warpTriedWays = 0
            warpFailRounds = 0
            warpShortTunnels = 0
            warpNoGateway = false
            warpWayIndex = rememberedWayIndex()
            if (warpProcess != null) stopWarpEngineLocked()
        }
    }

    /** Tells the Fox core that a network is back so it opens a new session. */
    fun notifyNetworkAvailable() {
        if (token == null) return
        runCatching { request("POST", "/api/proxy/restart", JSONObject()) }
            .onFailure { Log.w(TAG, "proxy restart after network change failed: ${it.message}") }
    }

    /**
     * Called by the VPN service while a Fox connection is up: starts the core
     * again if it stopped, then keeps the WARP engine supervised.
     */
    fun keepAlive(context: Context) {
        val ctx = context.applicationContext
        val proc = process
        if (proc == null || !proc.isAlive || token == null) {
            val restarted = ensureStarted(ctx)
            if (restarted) {
                runCatching { awaitWarp(ctx, 10_000L) }
                runCatching { request("POST", "/api/power", JSONObject().put("on", true)) }
                refresh()
            }
        }
        ensureWarp(ctx)
    }

    /** Stops the engine and clears the upstream proxy the core used for it. */
    private fun stopWarp() {
        synchronized(warpLock) {
            warpGeneration++
            warpStopping = true
            warpTriedWays = 0
            warpFailRounds = 0
            warpNextStartAt = 0L
            warpEverStarted = false
            stopWarpEngineLocked()
            warpStopping = false
        }
        if (token == null) return
        runCatching {
            val cfg = coreConfig()
            val net = cfg.optJSONObject("network") ?: return
            if (!net.optBoolean("upstream_proxy_enabled")) return
            val port = net.optString("upstream_proxy").substringAfterLast(":", "").toIntOrNull() ?: return
            if (port !in WARP_PORT until WARP_PORT + 10) return
            net.put("upstream_proxy_enabled", false)
            request("PUT", "/api/settings", JSONObject().put("config", cfg))
        }.onFailure { Log.w(TAG, "could not clear the WARP proxy: ${it.message}") }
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

    /** Fast status + local proxy poll used while the Fox tunnel starts. */
    private fun refreshLight() {
        runCatching {
            val status = statusJson()
            val st = status.optJSONObject("state")
            val proxy = request("GET", "/api/settings")
                .optJSONObject("config")?.optJSONObject("proxy")
            val listen = proxy?.optString("listen").orEmpty()
            val port = listen.substringAfterLast(":", "").toIntOrNull()
                ?: _state.value.socksPort
            val host = listen.substringBeforeLast(":", HOST).ifBlank { HOST }
            _state.update { cur ->
                cur.copy(
                    phase = st?.optString("phase").orEmpty(),
                    message = st?.optString("message").orEmpty(),
                    code = st?.optString("code").orEmpty(),
                    socksHost = host,
                    socksPort = port,
                    socksUser = proxy?.optString("username").orEmpty(),
                    socksPass = proxy?.optString("password").orEmpty()
                )
            }
        }
    }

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
            val locResp = request("GET", "/api/locations")
            val locArr = locResp.optJSONArray("locations") ?: JSONArray()
            for (i in 0 until locArr.length()) {
                val l = locArr.optJSONObject(i) ?: continue
                locations += parseLocation(l)
            }
            val pingedAt = parseTimeMs(locResp.optString("pinged_at"))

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

            _state.update { cur ->
                cur.copy(
                    running = true,
                    error = null,
                    phase = st?.optString("phase").orEmpty(),
                    message = st?.optString("message").orEmpty(),
                    code = st?.optString("code").orEmpty(),
                    accounts = accounts,
                    locations = mergeLivePings(cur.locations, locations),
                    selectedCountry = country,
                    locationName = locationName,
                    socksHost = host,
                    socksPort = port,
                    socksUser = proxy?.optString("username").orEmpty(),
                    socksPass = proxy?.optString("password").orEmpty(),
                    pingedAt = maxOf(cur.pingedAt, pingedAt)
                )
            }
        }.onFailure { Log.w(TAG, "refresh failed: ${it.message}") }
    }

    /** One location object from `/api/locations` or the ping stream. */
    private fun parseLocation(l: JSONObject): FoxLocation = FoxLocation(
        code = l.optString("code"),
        name = l.optString("name"),
        city = l.optString("city"),
        server = l.optString("server"),
        recommended = l.optBoolean("recommended"),
        pingMs = l.optLong("ping_ms", 0L),
        pingError = l.optString("ping_error").ifBlank { l.optString("error") }
    )

    /** RFC 3339 timestamp from the core → epoch ms (0 when unset/invalid). */
    private fun parseTimeMs(text: String): Long {
        if (text.isBlank()) return 0L
        return runCatching {
            java.time.OffsetDateTime.parse(text).toInstant().toEpochMilli()
        }.getOrNull()?.takeIf { it > 1_000_000_000_000L } ?: 0L
    }

    /**
     * Keeps live results that the running stream already delivered when a
     * refresh brings the core's last complete list.
     */
    private fun mergeLivePings(old: List<FoxLocation>, fresh: List<FoxLocation>): List<FoxLocation> {
        if (old.isEmpty() || !_pinging.value) return fresh
        val oldByCode = old.associateBy { it.code.uppercase() }
        return fresh.map { loc ->
            val prev = oldByCode[loc.code.uppercase()]
            if (prev != null && loc.pingMs <= 0L && loc.pingError.isBlank() &&
                (prev.pingMs > 0L || prev.pingError.isNotBlank())
            ) {
                loc.copy(pingMs = prev.pingMs, pingError = prev.pingError)
            } else {
                loc
            }
        }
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

    /**
     * Asks the core to check every enabled account again with Firefox
     * (fresh token and quota). The ping test needs a usable account, so this
     * is the "kick" the Update button gives when pings do not start.
     * Blocking: call it from a background thread.
     */
    fun recheckAccounts(joinMs: Long = 30_000L): Boolean {
        if (token == null) return false
        val enabled = _state.value.accounts.filter { it.enabled }
        if (enabled.isEmpty()) return false
        val threads = enabled.map { acc ->
            Thread {
                runCatching {
                    request("POST", "/api/accounts/${acc.id}/refresh", JSONObject())
                }
            }.also { it.isDaemon = true; it.start() }
        }
        threads.forEach { runCatching { it.join(joinMs) } }
        refresh()
        return true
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
    fun needsPing(locations: List<FoxLocation>, maxAgeMs: Long = 10L * 60L * 1000L): Boolean {
        if (locations.isEmpty()) return false
        val hasFigures = locations.any { it.pingMs > 0 || it.pingError.isNotBlank() }
        if (!hasFigures) return true
        // The core keeps its last complete measurement, so figures from an
        // earlier app session are still fresh while their age allows. Our own
        // saved timestamp covers cores that do not report pinged_at.
        val last = maxOf(lastPingAt, _state.value.pingedAt, rememberedPingAt())
        return last == 0L || System.currentTimeMillis() - last > maxAgeMs
    }

    /** A manual tap queued while a test runs: start again with this mode. */
    @Volatile
    private var pingAgain = false
    @Volatile
    private var pingAgainFresh = false
    @Volatile
    private var pingCancelled = false

    /**
     * Measures the latency of every location through the core's streamed
     * endpoint (POST /api/locations/ping with stream=true). Each result is
     * applied to [state] as soon as it arrives, so rows fill in live instead
     * of waiting for the slowest location. Blocking: call it from IO.
     *
     * [fresh] true measures every location (a user tap). False lets the core
     * skip locations that were slow or failed in the last 10 minutes, so an
     * automatic test stays quick. Returns true when the pass ran.
     *
     * NOT @Synchronized: the slow probe must never block
     * prepareForConnect()/stop() on the object monitor.
     */
    fun testLocations(fresh: Boolean = true): Boolean {
        if (!_pinging.compareAndSet(false, true)) {
            // A newer request replaces the running pass right away instead of
            // waiting for the slow locations to finish first.
            pingAgain = true
            pingAgainFresh = pingAgainFresh || fresh
            runCatching { pingCall?.cancel() }
            return true
        }
        pingCancelled = false
        pingAgain = false
        pingAgainFresh = false
        var failure: Throwable? = null
        try {
            var runFresh = fresh
            do {
                pingAgain = false
                try {
                    runPingStream(runFresh)
                    lastPingAt = System.currentTimeMillis()
                    rememberPing(lastPingAt)
                } catch (t: Throwable) {
                    if (!pingAgain && !pingCancelled) {
                        failure = t
                        break
                    }
                }
                if (pingAgain) {
                    runFresh = pingAgainFresh
                    pingAgainFresh = false
                    pingCancelled = false
                }
            } while (pingAgain)
        } finally {
            pingAgain = false
            pingAgainFresh = false
            pingCall = null
            _pinging.value = false
            _state.update {
                it.copy(
                    pendingPings = emptySet(),
                    pingDone = 0,
                    pingTotal = 0
                )
            }
        }
        failure?.let { throw it }
        return true
    }

    /** Stops the running delay test; results that already arrived stay. */
    fun cancelPing() {
        pingCancelled = true
        pingAgain = false
        runCatching { pingCall?.cancel() }
    }

    /** One streamed measurement pass; applies NDJSON events as they come. */
    private fun runPingStream(fresh: Boolean) {
        val tk = token ?: error("Fox core is not running")
        val body = JSONObject()
            .put("codes", JSONArray())
            .put("fresh", fresh)
            .put("stream", true)
            .toString()
            .toRequestBody(JSON)
        val request = Request.Builder()
            .url(BASE + "/api/locations/ping")
            .header("X-Local-Token", tk)
            .post(body)
            .build()
        val call = slowHttp.newCall(request)
        pingCall = call
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val text = resp.body?.string().orEmpty()
                    val obj = runCatching { JSONObject(text) }.getOrNull()
                    val msg = obj?.optString("error").orEmpty().ifBlank { "HTTP ${resp.code}" }
                    throw IllegalStateException(msg)
                }
                val source = resp.body?.source() ?: error("empty response")
                while (true) {
                    if (pingCancelled || pingAgain) break
                    val line = source.readUtf8Line() ?: break
                    if (line.isBlank()) continue
                    val event = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    when (event.optString("type")) {
                        "start" -> {
                            val arr = event.optJSONArray("codes") ?: JSONArray()
                            val codes = HashSet<String>(arr.length())
                            for (i in 0 until arr.length()) {
                                val c = arr.optString(i)
                                if (c.isNotBlank()) codes += c.uppercase()
                            }
                            _state.update {
                                it.copy(
                                    pendingPings = codes,
                                    pingDone = 0,
                                    pingTotal = codes.size
                                )
                            }
                        }
                        "location" -> event.optJSONObject("location")?.let { applyLocationPing(it) }
                        "result" -> event.optJSONObject("result")?.let { applyPingResult(it) }
                        "error" -> throw IllegalStateException(
                            branded(event.optString("error")).ifBlank { "Fox delay test failed" }
                        )
                    }
                }
            }
        } finally {
            if (pingCall === call) pingCall = null
        }
    }

    /** One location's result from the stream, applied in place. */
    private fun applyLocationPing(json: JSONObject) {
        val loc = parseLocation(json)
        if (loc.code.isBlank()) return
        val code = loc.code.uppercase()
        _state.update { cur ->
            val updated = cur.locations.map { old ->
                if (!old.code.equals(code, true)) return@map old
                old.copy(
                    name = loc.name.ifBlank { old.name },
                    city = loc.city.ifBlank { old.city },
                    server = loc.server.ifBlank { old.server },
                    recommended = loc.recommended || old.recommended,
                    pingMs = loc.pingMs,
                    pingError = loc.pingError
                )
            }
            cur.copy(
                locations = updated,
                pendingPings = cur.pendingPings - code,
                pingDone = cur.pingDone + 1
            )
        }
    }

    /** Final result of the stream: the full sorted list and its timestamp. */
    private fun applyPingResult(result: JSONObject) {
        val arr = result.optJSONArray("locations") ?: JSONArray()
        val locations = ArrayList<FoxLocation>(arr.length())
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { locations += parseLocation(it) }
        }
        val at = parseTimeMs(result.optString("pinged_at"))
            .takeIf { it > 0L } ?: System.currentTimeMillis()
        _state.update { cur ->
            cur.copy(
                locations = if (locations.isEmpty()) cur.locations else locations,
                pendingPings = emptySet(),
                pingDone = cur.pingTotal,
                pingedAt = maxOf(cur.pingedAt, at)
            )
        }
        lastPingAt = at
        rememberPing(at)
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
        // The last WARP engine lines, so the FOX log viewer shows the tunnel
        // state too (which way runs, gateway, a cut tunnel, a reconnect).
        val dir = appContext?.filesDir
        val engineLog = dir?.let { File(it, "fox/warp/aether.log") }
        if (engineLog != null && engineLog.exists()) {
            val ansi = Regex("\u001B\\[[0-9;]*[A-Za-z]")
            val lines = runCatching { engineLog.readLines() }.getOrDefault(emptyList())
                .asReversed()
                .map { ansi.replace(it, "").trim() }
                .filter { it.isNotEmpty() }
                .take(20)
                .reversed()
            lines.forEachIndexed { i, line ->
                out += FoxLogEntry(id = 2_000_000L + i, level = "warp", message = line.take(300))
            }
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
        // When Mozilla's servers are blocked, the WARP tunnel carries them;
        // give it a moment before turning the proxy on.
        runCatching { awaitWarp(context, 20_000L) }
        refresh()
        if (_state.value.accounts.isEmpty()) {
            throw IllegalStateException("NO_ACCOUNT")
        }
        request("POST", "/api/power", JSONObject().put("on", true))

        val deadline = System.currentTimeMillis() + 45_000
        var lastMessage = ""
        while (System.currentTimeMillis() < deadline) {
            // Only status and the local proxy are needed while waiting; skip
            // the account and location lists (refresh() reads them once).
            refreshLight()
            val cur = _state.value
            val phase = cur.phase
            val msg = cur.message
            when {
                phase == "running" && socksOpen(cur.socksPort) -> {
                    runCatching { refresh() }
                    val ready = _state.value
                    return FoxEndpoint(
                        host = ready.socksHost,
                        port = ready.socksPort,
                        user = ready.socksUser,
                        pass = ready.socksPass,
                        locationName = ready.locationName
                    )
                }
                phase == "error" -> throw IllegalStateException(
                    branded(msg).ifBlank { "Fox proxy error" }
                )
                phase == "waiting" && (cur.code == "no_accounts" || cur.code == "no_usable_account") ->
                    throw IllegalStateException(branded(msg).ifBlank { "No usable Fox account" })
            }
            lastMessage = msg
            Thread.sleep(250)
        }
        throw IllegalStateException(branded(lastMessage).ifBlank { "Fox proxy did not start in time" })
    }
}
