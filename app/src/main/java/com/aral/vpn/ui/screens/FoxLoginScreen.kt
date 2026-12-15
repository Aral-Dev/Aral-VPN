package com.aral.vpn.ui.screens

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.aral.vpn.R
import com.aral.vpn.fox.FoxManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/** The Firefox Accounts sign-in page, as Firefox desktop opens it for Sync. */
private const val LOGIN_URL =
    "https://accounts.firefox.com/?context=fx_desktop_v3&service=sync&action=email"

/** Firefox Accounts only sends its WebChannel messages to a Firefox user agent. */
private const val FIREFOX_UA =
    "Mozilla/5.0 (Android 14; Mobile; rv:145.0) Gecko/145.0 Firefox/145.0"

private const val BRIDGE_NAME = "AralFox"
private val TOKEN_PATTERN = Regex("^[0-9a-f]{64}$")

/**
 * Runs in every page of the login: forwards the page's WebChannel messages to
 * [BRIDGE_NAME] and gives back the replies. It installs itself only once.
 */
private val HOOK_JS = """
(function () {
  if (window.__aralFoxHooked) return;
  window.__aralFoxHooked = true;
  var send = function (o) { try { $BRIDGE_NAME.postMessage(JSON.stringify(o)); } catch (e) {} };
  var onChannel = function (e) {
    var d = e.detail;
    if (typeof d === 'string') { try { d = JSON.parse(d); } catch (e) { return; } }
    if (d && d.message) send({ kind: 'webchannel', detail: d });
  };
  window.addEventListener('WebChannelMessageToChrome', onChannel);
  document.addEventListener('WebChannelMessageToChrome', onChannel);
  window.__aralReply = function (id, messageId, command, data) {
    var detail = { id: id, message: { messageId: messageId, command: command, data: data } };
    window.dispatchEvent(new CustomEvent('WebChannelMessageToContent', { detail: detail }));
    document.dispatchEvent(new CustomEvent('WebChannelMessageToContent', { detail: detail }));
  };
})();
""".trimIndent()

private fun jsValue(value: Any?): String = when (value) {
    null, JSONObject.NULL -> "null"
    is JSONObject, is JSONArray -> value.toString()
    is Number, is Boolean -> value.toString()
    else -> JSONObject.quote(value.toString())
}

/**
 * ARAL's sign-in screen for Fox. It opens Mozilla's own Firefox Accounts login
 * page, answers its WebChannel questions and hands the signed-in session to
 * the Fox core. The core adds the account once Mozilla confirms the sign-in;
 * any code Firefox asks for is entered on the same page.
 */
@Composable
fun FoxLoginScreen(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val main = remember { Handler(Looper.getMainLooper()) }

    var ready by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var signingIn by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var signInId by remember { mutableStateOf<String?>(null) }
    var lastToken by remember { mutableStateOf("") }

    fun reply(id: String, messageId: Any?, command: String, data: Any?) {
        val js = "window.__aralReply(${jsValue(id)}, ${jsValue(messageId)}, " +
            "${jsValue(command)}, ${jsValue(data)})"
        webView?.evaluateJavascript(js, null)
    }

    fun fail() {
        signingIn = false
        signInId = null
        error = context.getString(R.string.fox_login_failed)
    }

    fun signInWithSession(email: String, token: String) {
        if (token == lastToken) return
        lastToken = token
        val previous = signInId
        signInId = null
        error = null
        if (email.isBlank()) {
            fail()
            return
        }
        signingIn = true
        scope.launch {
            if (previous != null) {
                withContext(Dispatchers.IO) { FoxManager.cancelSignIn(previous) }
            }
            val started = withContext(Dispatchers.IO) {
                runCatching { FoxManager.startBrowserSignIn(email, token) }
            }.getOrNull()
            if (started == null || started.id.isBlank()) {
                fail()
                return@launch
            }
            if (started.step == "done") {
                signingIn = false
                withContext(Dispatchers.IO) { FoxManager.refresh() }
                onDismiss()
                return@launch
            }
            if (started.finished) {
                fail()
                return@launch
            }
            val id = started.id
            signInId = id
            while (isActive && signInId == id) {
                delay(1000)
                val next = withContext(Dispatchers.IO) {
                    runCatching { FoxManager.signInState(id) }.getOrNull()
                } ?: continue
                when (next.step) {
                    "done" -> {
                        signInId = null
                        signingIn = false
                        withContext(Dispatchers.IO) { FoxManager.refresh() }
                        onDismiss()
                        return@launch
                    }
                    "failed", "cancelled" -> {
                        fail()
                        return@launch
                    }
                }
            }
        }
    }

    fun handle(raw: String) {
        main.post {
            val root = runCatching { JSONObject(raw) }.getOrNull() ?: return@post
            if (root.optString("kind") != "webchannel") return@post
            val detail = root.optJSONObject("detail") ?: return@post
            val id = detail.optString("id")
            val message = detail.optJSONObject("message") ?: return@post
            val command = message.optString("command")
            val messageId = message.opt("messageId")
            when (command) {
                "fxaccounts:fxa_status" -> reply(
                    id, messageId, command,
                    JSONObject()
                        .put("capabilities", JSONObject())
                        .put("signedInUser", JSONObject.NULL)
                )
                "fxaccounts:can_link_account" ->
                    reply(id, messageId, command, JSONObject().put("ok", true))
                "fxaccounts:login", "fxaccounts:oauth_login" -> {
                    val data = when (val d = message.opt("data")) {
                        is JSONObject -> d
                        is String -> runCatching { JSONObject(d) }.getOrNull()
                        else -> null
                    } ?: return@post
                    val token = data.optString("sessionToken")
                        .ifBlank { data.optString("token") }
                        .trim()
                        .lowercase()
                    if (!TOKEN_PATTERN.matches(token)) return@post
                    signInWithSession(data.optString("email").trim(), token)
                }
            }
        }
    }

    fun retry() {
        val old = signInId
        signInId = null
        lastToken = ""
        signingIn = false
        error = null
        if (old != null) {
            scope.launch(Dispatchers.IO) { FoxManager.cancelSignIn(old) }
        }
        webView?.loadUrl(LOGIN_URL)
    }

    LaunchedEffect(Unit) {
        val proxy = withContext(Dispatchers.IO) {
            if (FoxManager.ensureStarted(context)) FoxManager.openSignInProxy() else null
        }
        applyWebViewProxy(proxy)
        ready = true
    }

    DisposableEffect(Unit) {
        onDispose {
            val id = signInId
            runCatching { clearWebViewProxy() }
            Thread {
                runCatching { if (id != null) FoxManager.cancelSignIn(id) }
                runCatching { FoxManager.closeSignInProxy() }
            }.start()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.fox_close)
                        )
                    }
                    Icon(
                        Icons.Filled.Public,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.fox_login_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (signingIn) {
                            Text(
                                text = stringResource(R.string.fox_signin_working),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                if (!ready || loading || signingIn) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                error?.let { message ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { retry() }) {
                            Text(stringResource(R.string.fox_retry))
                        }
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    if (ready) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.userAgentString = FIREFOX_UA
                                    setBackgroundColor(Color.WHITE)
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: Bitmap?
                                        ) {
                                            loading = true
                                            view?.evaluateJavascript(HOOK_JS, null)
                                        }

                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            loading = false
                                            view?.evaluateJavascript(HOOK_JS, null)
                                        }

                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?
                                        ): Boolean {
                                            val scheme = request?.url?.scheme?.lowercase()
                                            return scheme != "https" && scheme != "http"
                                        }
                                    }
                                    addJavascriptInterface(object {
                                        @JavascriptInterface
                                        fun postMessage(raw: String) = handle(raw)
                                    }, BRIDGE_NAME)
                                    webView = this
                                    loadUrl(LOGIN_URL)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = stringResource(R.string.fox_login_loading),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Sends the login page through the core's local sign-in proxy, when possible. */
private suspend fun applyWebViewProxy(address: String?): Boolean {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return false
    val main = Handler(Looper.getMainLooper())
    val executor = Executor { main.post(it) }
    return suspendCancellableCoroutine { cont ->
        val done = Runnable { if (cont.isActive) cont.resume(true) }
        try {
            if (address.isNullOrBlank()) {
                ProxyController.getInstance().clearProxyOverride(executor, done)
            } else {
                ProxyController.getInstance().setProxyOverride(
                    ProxyConfig.Builder().addProxyRule(address).build(),
                    executor,
                    done
                )
            }
        } catch (t: Throwable) {
            if (cont.isActive) cont.resume(false)
        }
    }
}

private fun clearWebViewProxy() {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
    ProxyController.getInstance().clearProxyOverride(Executor { it.run() }, Runnable {})
}
