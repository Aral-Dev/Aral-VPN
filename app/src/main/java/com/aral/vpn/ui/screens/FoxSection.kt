package com.aral.vpn.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.fox.FoxManager
import com.aral.vpn.fox.FoxState
import com.aral.vpn.viewmodel.AralViewModel
import kotlinx.coroutines.Dispatchers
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
 * The "Fox" group in the Configs tab: ARAL's Firefox VPN section. It shows the
 * signed-in Firefox Accounts, the full location list and the connection
 * profile, with the in-app email-and-password sign-in dialog behind a single
 * link.
 */
@Composable
fun FoxSection(viewModel: AralViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by FoxManager.state.collectAsState()
    val selectedId by viewModel.selectedId.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    var showLogin by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
    }

    val active = state.accounts.firstOrNull { it.active } ?: state.accounts.firstOrNull()
    val recommended = stringResource(R.string.fox_recommended)
    val subtitle = when {
        state.starting -> stringResource(R.string.fox_starting)
        state.error != null -> stringResource(R.string.fox_not_running)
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

                    // Firefox Accounts login: opens the in-app email/password dialog.
                    TextButton(
                        onClick = { showLogin = true },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            Icons.Filled.Link,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (state.accounts.isEmpty()) R.string.fox_sign_in
                                else R.string.fox_add_account
                            ),
                            textDecoration = TextDecoration.Underline
                        )
                    }

                    if (!state.running && !state.starting) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { FoxManager.ensureStarted(context) }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                        ) {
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
                                        append(
                                            if (acc.active) {
                                                stringResource(R.string.fox_account_active)
                                            } else {
                                                acc.status.ifBlank { "-" }
                                            }
                                        )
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

                    // All Fox locations from the server list.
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

    if (showLogin) {
        FoxSignInDialog(onDismiss = { showLogin = false })
    }
}
