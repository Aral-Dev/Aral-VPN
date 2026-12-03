package com.aral.vpn.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.ConfigParser
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.UserSubscription
import com.aral.vpn.core.formatSize
import com.aral.vpn.ui.components.ThemeToggle
import com.aral.vpn.viewmodel.AralViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SubscriptionsScreen(viewModel: AralViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsState()
    val profiles by viewModel.profiles.collectAsState()
    val syncingSubs by viewModel.syncingSubs.collectAsState()
    val syncingSubName by viewModel.syncingSubName.collectAsState()

    var showAddSubDialog by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var menuSub by remember { mutableStateOf<String?>(null) }
    var editSub by remember { mutableStateOf<UserSubscription?>(null) }
    var pendingDownload by remember { mutableStateOf<String?>(null) }

    val createDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val name = pendingDownload
        if (uri != null && name != null) {
            writeSubConfigs(context, uri, name, profiles)
        }
        pendingDownload = null
    }

    val qrLauncher = rememberLauncherForActivityResult(
        com.journeyapps.barcodescanner.ScanContract()
    ) { result ->
        result.contents?.let { viewModel.addManualLinks(it) }
    }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            val text = runCatching {
                context.contentResolver.openInputStream(it)
                    ?.bufferedReader()?.use { reader -> reader.readText() }
            }.getOrNull() ?: ""
            if (text.isNotBlank()) viewModel.addManualLinks(text)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ------------------------------------------------------ subscriptions
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                stringResource(R.string.subscriptions),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            ThemeToggle(
                darkTheme = settings.darkTheme,
                onToggle = { viewModel.toggleTheme() }
            )
            FilledTonalButton(
                onClick = { viewModel.syncSubscriptions() },
                enabled = !syncingSubs && syncingSubName == null,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
            ) {
                if (syncingSubs) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp, modifier = Modifier.size(16.dp)
                    )
                } else {
                    Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.sync),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (settings.customSubs.isEmpty()) {
            Text(
                text = stringResource(R.string.no_subscriptions),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }

        val orderedSubs = settings.customSubs.sortedByDescending { it.pinned }
        orderedSubs.forEach { sub ->
            val count = profiles.count { it.source == "sub" && it.groupName == sub.name }
            val refreshText = if (sub.lastSync > 0) {
                SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()).format(Date(sub.lastSync))
            } else {
                stringResource(R.string.never_synced)
            }
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (sub.pinned) {
                                Icon(
                                    Icons.Filled.PushPin,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                sub.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = stringResource(R.string.servers_count, count) + " • " + refreshText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        SubscriptionUsage(sub)
                    }

                    Box {
                        IconButton(onClick = { menuSub = sub.name }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.more_options),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = menuSub == sub.name,
                            onDismissRequest = { menuSub = null }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.share_sub)) },
                                leadingIcon = { Icon(Icons.Filled.Share, null) },
                                onClick = {
                                    menuSub = null
                                    shareSubscription(context, sub)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.download_sub_file)) },
                                leadingIcon = { Icon(Icons.Filled.Download, null) },
                                onClick = {
                                    menuSub = null
                                    pendingDownload = sub.name
                                    createDocLauncher.launch(sanitizeFileName(sub.name) + ".txt")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.edit_sub)) },
                                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                onClick = {
                                    menuSub = null
                                    editSub = sub
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            if (sub.pinned) R.string.unpin_sub else R.string.pin_sub
                                        )
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Filled.PushPin,
                                        null,
                                        tint = if (sub.pinned) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    menuSub = null
                                    viewModel.togglePinSubscription(sub.name)
                                }
                            )
                        }
                    }

                    IconButton(onClick = { viewModel.deleteSubscription(sub.name) }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { showAddSubDialog = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.add_sub))
        }

        // ------------------------------------------------------- manual import
        Text(
            stringResource(R.string.manual_section),
            style = MaterialTheme.typography.titleMedium
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilledTonalButton(
                onClick = { showManualDialog = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Edit, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.paste_link))
            }
            FilledTonalButton(
                onClick = {
                    qrLauncher.launch(
                        com.journeyapps.barcodescanner.ScanOptions()
                            .setDesiredBarcodeFormats(com.journeyapps.barcodescanner.ScanOptions.QR_CODE)
                            .setPrompt(context.getString(R.string.qr_prompt))
                            .setBeepEnabled(false)
                    )
                },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.QrCodeScanner, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.qr_scan))
            }
        }
        OutlinedButton(
            onClick = { filePicker.launch(arrayOf("text/plain", "text/*", "*/*")) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Filled.Description, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.from_file))
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showAddSubDialog) {
        AddSubscriptionDialog(
            onDismiss = { showAddSubDialog = false },
            onConfirm = { name, url ->
                viewModel.addSubscription(name, url)
                showAddSubDialog = false
            }
        )
    }

    if (showManualDialog) {
        ManualImportDialog(
            onDismiss = { showManualDialog = false },
            onConfirm = { text ->
                viewModel.addManualLinks(text)
                showManualDialog = false
            }
        )
    }

    editSub?.let { sub ->
        EditSubscriptionDialog(
            subscription = sub,
            onDismiss = { editSub = null },
            onConfirm = { name, url ->
                viewModel.updateSubscription(sub.name, name, url)
                editSub = null
            }
        )
    }
}

/** Traffic bar + remaining days published by the panel, when available. */
@Composable
private fun SubscriptionUsage(sub: UserSubscription) {
    val daysLeft = if (sub.expire > 0) {
        ((sub.expire * 1000L - System.currentTimeMillis()) / 86_400_000L).toInt()
    } else {
        0
    }
    val expiryText = when {
        sub.expire <= 0L -> ""
        daysLeft < 0 -> " • " + stringResource(R.string.sub_expired)
        else -> " • " + stringResource(R.string.sub_expire_days, daysLeft)
    }
    if (sub.total <= 0L && expiryText.isEmpty()) return
    if (sub.total > 0L) {
        val fraction = (sub.used.toDouble() / sub.total.toDouble()).coerceIn(0.0, 1.0).toFloat()
        LinearProgressIndicator(
            progress = fraction,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp, end = 8.dp),
            color = if (fraction > 0.9f) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.primary
        )
        Text(
            text = stringResource(R.string.sub_usage, formatSize(sub.used), formatSize(sub.total)) +
                expiryText,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp)
        )
    } else {
        Text(
            text = expiryText.removePrefix(" • "),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 3.dp)
        )
    }
}

private fun shareSubscription(context: Context, sub: UserSubscription) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "${sub.name}\n${sub.url}")
    }
    context.startActivity(
        Intent.createChooser(send, context.getString(R.string.share_sub))
    )
}

private fun writeSubConfigs(
    context: Context,
    uri: Uri,
    name: String,
    profiles: List<ProxyProfile>
) {
    val lines = profiles
        .filter { it.source == "sub" && it.groupName == name }
        .mapNotNull { ConfigParser.toShareLink(it) }
    runCatching {
        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
            writer.write(lines.joinToString("\n"))
        }
    }
}

private fun sanitizeFileName(name: String): String {
    val cleaned = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
    return cleaned.ifEmpty { "subscription" }
}

@Composable
fun AddSubscriptionDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_sub)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.sub_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text(stringResource(R.string.sub_url)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name, url) }) {
                Text(stringResource(R.string.add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun EditSubscriptionDialog(
    subscription: UserSubscription,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember(subscription.name) { mutableStateOf(subscription.name) }
    var url by remember(subscription.url) { mutableStateOf(subscription.url) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_sub)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(stringResource(R.string.sub_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text(stringResource(R.string.sub_url)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name, url) }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
fun ManualImportDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_import)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.paste_link_hint)) },
                minLines = 4,
                maxLines = 10,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text(stringResource(R.string.add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
