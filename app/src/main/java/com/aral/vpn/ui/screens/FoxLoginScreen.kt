package com.aral.vpn.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.aral.vpn.R
import com.aral.vpn.fox.FoxManager
import com.aral.vpn.fox.FoxSignIn
import com.aral.vpn.ui.theme.PingGreen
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

private const val SIGN_UP_URL = "https://accounts.firefox.com/"
private const val SET_PASSWORD_URL = "https://accounts.firefox.com/reset_password/"

/**
 * Firefox Accounts sign-in for FOX, ported from the reference app's sign-in
 * dialog: the core runs the sign-in, the dialog keeps the email/password form
 * until Mozilla accepts the password, then shows whatever Mozilla asks for
 * (an email code, an authenticator code, an unblock code, a CAPTCHA or a
 * confirmation link).
 *
 * [accountId] signs an existing account in again with its stored password.
 */
@Composable
fun FoxSignInDialog(
    accountId: String? = null,
    onDismiss: () -> Unit,
    onDone: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf("") }
    var state by remember { mutableStateOf<FoxSignIn?>(null) }
    var checking by remember { mutableStateOf<FoxSignIn?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var formProblem by remember { mutableStateOf("") }
    var formProblemText by remember { mutableStateOf("") }
    var showBrowser by remember { mutableStateOf(false) }

    fun follow(next: FoxSignIn) {
        val fromForm = checking != null
        checking = null
        // A mistyped email or password comes back to the form.
        if (accountId == null && next.step == "failed" &&
            (next.errorCode == "wrong_password" || next.errorCode == "no_account")
        ) {
            state = null
            formProblem = next.errorCode
            formProblemText = next.error
            return
        }
        if (fromForm) {
            if (next.passwordAccepted) {
                // The password works: continue with the next step.
            } else if (next.step == "working") {
                // Still checking the password: keep the form (button busy).
                checking = next
                return
            }
        }
        if (next.step != state?.step) answer = ""
        state = next
        error = null
        if (next.step == "done") {
            password = ""
            scope.launch(Dispatchers.IO) {
                FoxManager.refresh()
                // Read the new account's monthly quota from Firefox.
                FoxManager.refreshStaleQuotas()
            }
            onDone()
        }
    }

    // Follows the running sign-in once a second until it finishes.
    val activeId = (state ?: checking)?.id.orEmpty()
    LaunchedEffect(activeId) {
        if (activeId.isBlank()) return@LaunchedEffect
        while (isActive) {
            delay(1000)
            val next = withContext(Dispatchers.IO) {
                runCatching { FoxManager.signInState(activeId) }.getOrNull()
            } ?: continue
            follow(next)
            if (next.finished) break
        }
    }

    // "Sign in again": the core uses the account's stored password.
    LaunchedEffect(accountId) {
        val id = accountId ?: return@LaunchedEffect
        sending = true
        val result = withContext(Dispatchers.IO) {
            runCatching { FoxManager.startSignInAgain(id) }
        }
        sending = false
        result.onSuccess { follow(it) }
            .onFailure { error = FoxManager.branded(it.message ?: context.getString(R.string.fox_login_failed)) }
    }

    fun start() {
        val mail = email.trim()
        when {
            !mail.contains("@") -> {
                formProblem = "invalid_email"
                formProblemText = ""
                return
            }
            password.isEmpty() -> {
                formProblem = "empty_password"
                formProblemText = ""
                return
            }
        }
        formProblem = ""
        formProblemText = ""
        error = null
        sending = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { FoxManager.startSignIn(mail, password) }
            }
            sending = false
            result.onSuccess { started ->
                checking = started
                follow(started)
            }.onFailure {
                error = FoxManager.branded(it.message ?: context.getString(R.string.fox_login_failed))
            }
        }
    }

    fun submitAnswer() {
        val current = state ?: return
        val value = answer.trim()
        if (!current.needsAnswer || value.isEmpty()) return
        sending = true
        error = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { FoxManager.answerSignIn(current.id, value) }
            }
            sending = false
            result.onSuccess { follow(it) }.onFailure {
                error = FoxManager.branded(it.message ?: context.getString(R.string.fox_login_failed))
            }
        }
    }

    fun close() {
        val active = (state ?: checking)?.takeIf { !it.finished }
        if (active != null) {
            scope.launch(Dispatchers.IO) { FoxManager.cancelSignIn(active.id) }
        }
        onDismiss()
    }

    fun restart() {
        val active = (state ?: checking)?.takeIf { !it.finished }
        if (active != null) {
            scope.launch(Dispatchers.IO) { FoxManager.cancelSignIn(active.id) }
        }
        state = null
        checking = null
        answer = ""
        error = null
        formProblem = ""
        formProblemText = ""
        password = ""
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    val current = state

    Dialog(
        onDismissRequest = { close() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
            ),
            tonalElevation = 3.dp,
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (current == null) stringResource(R.string.fox_login_title)
                            else stringResource(R.string.fox_signin_working_title),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (current != null && current.email.isNotBlank()) current.email
                            else stringResource(R.string.fox_signin_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { close() }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.fox_close)
                        )
                    }
                }

                if (current == null) {
                    // Email and password form.
                    Text(
                        text = stringResource(R.string.fox_signin_intro),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = email,
                        onValueChange = {
                            email = it
                            if (formProblem == "invalid_email") formProblem = ""
                        },
                        label = { Text(stringResource(R.string.fox_email)) },
                        singleLine = true,
                        enabled = !sending && checking == null,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.fox_password)) },
                        singleLine = true,
                        enabled = !sending && checking == null,
                        visualTransformation =
                            if (showPassword) VisualTransformation.None
                            else PasswordVisualTransformation(),
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        keyboardActions = KeyboardActions(onDone = { start() }),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    if (showPassword) Icons.Filled.VisibilityOff
                                    else Icons.Filled.Visibility,
                                    contentDescription = stringResource(
                                        if (showPassword) R.string.fox_hide_password
                                        else R.string.fox_show_password
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    val boxMessage = when {
                        error != null -> error
                        formProblem.isNotEmpty() -> problemText(formProblem, formProblemText)
                        else -> null
                    }
                    boxMessage?.let { ErrorBox(it) }

                    if (formProblem == "no_account") {
                        Text(
                            text = stringResource(R.string.fox_sign_in_no_account_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { openUrl(SIGN_UP_URL) },
                            modifier = Modifier.align(Alignment.Start)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.fox_create_account))
                        }
                    }

                    Button(
                        onClick = { start() },
                        enabled = !sending && checking == null,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        if (sending || checking != null) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = stringResource(
                                if (sending || checking != null) R.string.fox_signin_working
                                else R.string.fox_login
                            ),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    OutlinedButton(
                        onClick = { showBrowser = true },
                        enabled = !sending && checking == null,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(
                            Icons.Filled.Public,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.fox_browser_signin),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = { close() },
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Text(stringResource(R.string.fox_cancel))
                    }
                } else {
                    val done = current.step == "done"
                    val failed = current.step == "failed" || current.step == "cancelled"
                    val numericCode =
                        current.step == "need_email_code" || current.step == "need_totp"

                    when {
                        done -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = PingGreen,
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = stringResource(R.string.fox_account_ready),
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = stringResource(R.string.fox_account_ready_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        current.step == "working" || current.step == "need_email_link" -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    text = stepInstruction(current),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = stepInstruction(current),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    if (current.step == "need_captcha" && current.captcha.isNotBlank()) {
                        CaptchaImage(current.captcha)
                    }

                    if (current.needsAnswer) {
                        OutlinedTextField(
                            value = answer,
                            onValueChange = { value ->
                                answer = if (numericCode) keepCodeDigits(value) else value
                            },
                            label = {
                                Text(
                                    stringResource(
                                        if (current.step == "need_captcha") R.string.fox_captcha_label
                                        else R.string.fox_code_label
                                    )
                                )
                            },
                            singleLine = true,
                            enabled = !sending,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = if (numericCode) KeyboardType.Number
                                else KeyboardType.Text
                            ),
                            keyboardActions = KeyboardActions(onDone = { submitAnswer() }),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (!done) {
                        val message = error ?: current.error.takeIf { it.isNotBlank() }?.let {
                            problemText(current.errorCode, it)
                        }
                        message?.let { ErrorBox(it) }
                    }

                    if (done) {
                        Button(
                            onClick = { close() },
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                        ) {
                            Text(stringResource(R.string.fox_done))
                        }
                    } else {
                        if (failed && current.errorCode == "no_password") {
                            Button(
                                onClick = { openUrl(SET_PASSWORD_URL) },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.fox_set_password))
                            }
                        } else if (failed) {
                            Button(
                                onClick = { restart() },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Text(stringResource(R.string.fox_retry))
                            }
                        } else if (current.needsAnswer) {
                            Button(
                                onClick = { submitAnswer() },
                                enabled = !sending && answer.isNotBlank(),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                if (sending) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(stringResource(R.string.fox_confirm))
                            }
                        }
                        if (failed && (current.errorCode == "blocked" || current.errorCode == "token_blocked")) {
                            OutlinedButton(
                                onClick = { showBrowser = true },
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Public,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.fox_browser_signin),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        TextButton(
                            onClick = { close() },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Text(
                                stringResource(
                                    if (failed) R.string.fox_close else R.string.fox_cancel
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBrowser) {
        FoxBrowserLoginScreen(
            onDismiss = {
                showBrowser = false
                onDismiss()
            }
        )
    }
}

/** Keeps only 0-9 digits (Persian and Arabic digits become 0-9). */
private fun keepCodeDigits(text: String): String = buildString {
    for (ch in text) {
        when (ch) {
            in '0'..'9' -> append(ch)
            in '\u06F0'..'\u06F9' -> append(('0' + (ch - '\u06F0')))
            in '\u0660'..'\u0669' -> append(('0' + (ch - '\u0660')))
        }
    }
}

@Composable
private fun problemText(code: String, fallback: String = ""): String = when (code) {
    "no_account" -> stringResource(R.string.fox_err_no_account)
    "wrong_password" -> stringResource(R.string.fox_err_wrong_password)
    "no_password" -> stringResource(R.string.fox_err_no_password)
    "too_many_attempts" -> stringResource(R.string.fox_err_too_many_attempts)
    "unblock_code_rejected" -> stringResource(R.string.fox_err_unblock_rejected)
    "wrong_code" -> stringResource(R.string.fox_err_wrong_code)
    "wrong_totp" -> stringResource(R.string.fox_err_wrong_totp)
    "too_many_codes" -> stringResource(R.string.fox_err_too_many_codes)
    "timed_out" -> stringResource(R.string.fox_err_timed_out)
    "network" -> stringResource(R.string.fox_err_network)
    "dns" -> stringResource(R.string.fox_err_dns)
    "blocked" -> stringResource(R.string.fox_err_blocked)
    "token_blocked" -> stringResource(R.string.fox_err_token_blocked)
    "invalid_email" -> stringResource(R.string.fox_email_invalid)
    "empty_password" -> stringResource(R.string.fox_password_empty)
    else -> fallback.ifBlank { stringResource(R.string.fox_login_failed) }
}

@Composable
private fun stepInstruction(s: FoxSignIn): String = when (s.step) {
    "working" -> stringResource(R.string.fox_signin_working)
    "need_email_code" -> stringResource(R.string.fox_step_email_code, s.email)
    "need_totp" -> stringResource(R.string.fox_step_totp)
    "need_unblock_code" -> stringResource(R.string.fox_step_unblock_code, s.email)
    "need_captcha" -> stringResource(R.string.fox_step_captcha)
    "need_email_link" -> stringResource(R.string.fox_step_email_link, s.email)
    "failed" -> s.error.ifBlank { stringResource(R.string.fox_login_failed) }
    "cancelled" -> stringResource(R.string.fox_signin_cancelled)
    else -> s.message
}

@Composable
private fun ErrorBox(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun CaptchaImage(dataUrl: String) {
    val bitmap = remember(dataUrl) {
        val b64 = dataUrl.substringAfter("base64,", "")
        if (b64.isEmpty()) null else runCatching {
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp)
        )
    } else {
        ErrorBox(stringResource(R.string.fox_captcha_broken))
    }
}

// ---------------------------------------------------------------------------
// Browser sign-in: Mozilla's own sign-in page, used when the direct sign-in is
// blocked. The page's WebChannel gives the session token to the core.
// ---------------------------------------------------------------------------

private const val LOGIN_URL =
    "https://accounts.firefox.com/?context=fx_desktop_v3&service=sync&action=email"

private const val FIREFOX_UA =
    "Mozilla/5.0 (Android 14; Mobile; rv:145.0) Gecko/145.0 Firefox/145.0"

private const val BRIDGE_NAME = "AralFox"
private val TOKEN_PATTERN = Regex("^[0-9a-f]{64}$")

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

@Composable
private fun FoxBrowserLoginScreen(onDismiss: () -> Unit) {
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
