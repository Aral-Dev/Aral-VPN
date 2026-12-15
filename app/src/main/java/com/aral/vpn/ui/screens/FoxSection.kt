package com.aral.vpn.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.Image
import com.aral.vpn.R
import com.aral.vpn.fox.FoxManager
import com.aral.vpn.fox.FoxSignIn
import com.aral.vpn.fox.FoxState
import com.aral.vpn.viewmodel.AralViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Flag emoji for a two-letter country code. */
private fun flagEmoji(code: String): String {
    val c = code.trim()
    if (c.length != 2 || c.any { it !in 'A'..'Z' && it !in 'a'..'z' }) return "🌐"
    val sb = StringBuilder()
    for (ch in c.uppercase()) sb.appendCodePoint(0x1F1E6 + (ch - 'A'))
    return sb.toString()
}

private fun locationLabel(state: FoxState, recommended: String): String =
    state.locationName.ifBlank {
        if (state.selectedCountry.isBlank()) recommended else state.selectedCountry
    }

/**
 * The "Fox" group in the Configs tab: the Arman VPN (Firefox VPN) core bundled
 * inside ARAL. It gives access to its Firefox Accounts, its full Mozilla
 * location list and to its local proxy as a connection profile.
 */
@Composable
fun FoxSection(viewModel: AralViewModel, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val state by FoxManager.state.collectAsState()
    val selectedId by viewModel.selectedId.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var showSignIn by remember { mutableStateOf(false) }
    var showPanel by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
    }

    val active = state.accounts.firstOrNull { it.active } ?: state.accounts.firstOrNull()
    val recommended = stringResource(R.string.fox_recommended)
    val subtitle = when {
        state.starting -> stringResource(R.string.fox_starting)
        state.error != null -> state.error ?: ""
        !state.running -> stringResource(R.string.fox_not_running)
        active != null -> "${active.email} • ${locationLabel(state, recommended)}"
        else -> stringResource(R.string.fox_signed_out)
    }
    val foxSelected = selectedId == FoxManager.FOX_ID

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = if (foxSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Icon(
                    Icons.Filled.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.fox_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.error != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (state.starting) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.collapse_group else R.string.expand_group
                    )
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.error != null) {
                        Text(
                            text = state.error!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    // Use Fox as the active connection profile.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.fox_use_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(
                                    if (foxSelected) R.string.fox_selected else R.string.fox_use_hint
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (foxSelected) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = stringResource(R.string.fox_selected),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            FilledTonalButton(onClick = { viewModel.selectProfile(FoxManager.FOX_ID) }) {
                                Text(stringResource(R.string.fox_select))
                            }
                        }
                    }

                    // Account + full panel buttons.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(onClick = { showSignIn = true }) {
                            Text(
                                stringResource(
                                    if (state.accounts.isEmpty()) R.string.fox_sign_in
                                    else R.string.fox_add_account
                                )
                            )
                        }
                        OutlinedButton(onClick = { showPanel = true }) {
                            Text(stringResource(R.string.fox_panel))
                        }
                    }
                    if (!state.running && !state.starting) {
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
                            }
                        }) {
                            Text(stringResource(R.string.fox_retry))
                        }
                    }

                    // Signed-in Firefox Accounts.
                    if (state.accounts.isNotEmpty()) {
                        state.accounts.forEach { acc ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = acc.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val info = buildString {
                                        append(if (acc.active) {
                                            stringResource(R.string.fox_account_active)
                                        } else {
                                            acc.status.ifBlank { "-" }
                                        })
                                        if (acc.usedPercent > 0.0) {
                                            append(" • ")
                                            append(String.format("%.0f%%", acc.usedPercent))
                                        }
                                    }
                                    Text(
                                        text = info,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (acc.active) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            runCatching { FoxManager.removeAccount(acc.id) }
                                        }
                                    }
                                }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = stringResource(R.string.fox_delete_account),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    // All Mozilla/Fastly locations from the Fox server list.
                    if (state.locations.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.fox_servers_title, state.locations.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        state.locations.forEach { loc ->
                            val selected = if (loc.recommended) {
                                state.selectedCountry.isBlank()
                            } else {
                                state.selectedCountry.equals(loc.code, true)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                runCatching {
                                                    FoxManager.setLocation(if (loc.recommended) "" else loc.code)
                                                }
                                            }
                                        }
                                    }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (loc.recommended) "⭐" else flagEmoji(loc.code),
                                    modifier = Modifier.width(30.dp)
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = if (loc.recommended) recommended else loc.name,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (loc.server.isNotBlank()) {
                                        Text(
                                            text = loc.server,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (selected) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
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

    if (showSignIn) {
        FoxSignInDialog(onDismiss = { showSignIn = false })
    }
    if (showPanel) {
        FoxPanelDialog(onDismiss = { showPanel = false })
    }
}

// ---------------------------------------------------------------- sign-in

@Composable
private fun FoxSignInDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var signIn by remember { mutableStateOf<FoxSignIn?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var answer by remember { mutableStateOf("") }

    // Poll a running sign-in until it asks for something or finishes.
    LaunchedEffect(signIn?.id, signIn?.step) {
        val current = signIn ?: return@LaunchedEffect
        if (current.finished || current.step != "working") return@LaunchedEffect
        var failures = 0
        while (failures < 5) {
            delay(1000)
            val next = withContext(Dispatchers.IO) {
                runCatching { FoxManager.signInState(current.id) }.getOrNull()
            }
            if (next == null) {
                failures++
                continue
            }
            failures = 0
            signIn = next
            if (next.step == "done") {
                withContext(Dispatchers.IO) { FoxManager.refresh() }
            }
            if (next.finished || next.step != "working") break
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.fox_sign_in),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.fox_close))
                    }
                }

                val current = signIn
                if (current == null) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text(stringResource(R.string.fox_email)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(stringResource(R.string.fox_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                    FilledTonalButton(
                        enabled = !busy && email.isNotBlank() && password.isNotBlank(),
                        onClick = {
                            busy = true
                            error = null
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { FoxManager.startSignIn(email.trim(), password) }
                                }
                                busy = false
                                result.onSuccess { signIn = it }
                                    .onFailure { error = it.message ?: "Sign-in failed" }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (busy) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.fox_login))
                    }
                } else {
                    Text(
                        text = current.message.ifBlank {
                            when (current.step) {
                                "done" -> stringResource(R.string.fox_signin_done)
                                "working" -> stringResource(R.string.fox_signin_working)
                                else -> current.step
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (current.error.isNotBlank()) {
                        Text(
                            text = current.error,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }

                    when {
                        current.step == "done" -> {
                            Text(
                                text = stringResource(R.string.fox_signin_done),
                                color = MaterialTheme.colorScheme.primary
                            )
                            FilledTonalButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.fox_close))
                            }
                        }
                        current.step == "failed" || current.step == "cancelled" -> {
                            FilledTonalButton(
                                onClick = {
                                    signIn = null
                                    error = null
                                    answer = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.fox_retry))
                            }
                        }
                        current.needsAnswer -> {
                            if (current.step == "need_captcha") {
                                decodeCaptcha(current.captcha)?.let { bmp ->
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(80.dp)
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = answer,
                                onValueChange = { answer = it },
                                label = { Text(stringResource(R.string.fox_signin_answer)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    enabled = answer.isNotBlank(),
                                    onClick = {
                                        val value = answer.trim()
                                        answer = ""
                                        error = null
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching { FoxManager.answerSignIn(current.id, value) }
                                            }
                                            result.onSuccess { signIn = it }
                                                .onFailure { error = it.message ?: "Failed" }
                                        }
                                    }
                                ) {
                                    Text(stringResource(R.string.fox_confirm))
                                }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) { FoxManager.cancelSignIn(current.id) }
                                        signIn = null
                                    }
                                }) {
                                    Text(stringResource(R.string.fox_cancel))
                                }
                            }
                        }
                        else -> {
                            // working / need_email_link: wait for Mozilla.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.fox_signin_working),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            OutlinedButton(onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { FoxManager.cancelSignIn(current.id) }
                                    signIn = null
                                }
                            }) {
                                Text(stringResource(R.string.fox_cancel))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun decodeCaptcha(dataUrl: String): Bitmap? {
    val b64 = dataUrl.substringAfter("base64,", "")
    if (b64.isEmpty()) return null
    return runCatching {
        val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

// ---------------------------------------------------------------- panel

@Composable
private fun FoxPanelDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var url by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                if (!FoxManager.ensureStarted(context)) error("Fox core did not start")
                FoxManager.dashboardLoginUrl()
            }
        }
        result.onSuccess { url = it }.onFailure { error = it.message ?: "Failed" }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(560.dp)
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.fox_panel_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.fox_close))
                    }
                }
                val page = url
                when {
                    page != null -> AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                webViewClient = WebViewClient()
                                loadUrl(page)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    error != null -> Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp)
                    )
                    else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}
