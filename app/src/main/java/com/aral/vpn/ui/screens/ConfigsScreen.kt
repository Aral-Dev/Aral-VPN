package com.aral.vpn.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.SubscriptionManager
import com.aral.vpn.ui.components.ConfigCard
import com.aral.vpn.ui.components.ThemeToggle
import com.aral.vpn.viewmodel.AralViewModel

private data class ServerGroup(
    val id: String,
    val name: String,
    val profiles: List<ProxyProfile>,
    val syncable: Boolean,
    val emptyText: String = "",
    /** Group key stored on the profiles; defaults to the shown name. */
    val groupKey: String = name
)

/** Group id of the built-in public list (kept out of the user's own subs). */
private const val PUBLIC_GROUP_ID = "public"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigsScreen(viewModel: AralViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val profiles by viewModel.profiles.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val pings by viewModel.pings.collectAsState()
    val selectedId by viewModel.selectedId.collectAsState()
    val syncingSubName by viewModel.syncingSubName.collectAsState()
    val syncingSubs by viewModel.syncingSubs.collectAsState()
    val pingingSubName by viewModel.pingingSubName.collectAsState()
    val pingingAll by viewModel.pingAllRunning.collectAsState()
    val syncingPublic by viewModel.syncingPublic.collectAsState()
    val pingProgress by viewModel.pingProgress.collectAsState()

    var showAddSheet by remember { mutableStateOf(false) }
    var showAddSubDialog by remember { mutableStateOf(false) }
    var showManualForm by remember { mutableStateOf(false) }
    var shareProfile by remember { mutableStateOf<ProxyProfile?>(null) }
    // Every visit starts fully collapsed; the user opens the group they want.
    var expandedGroups by remember { mutableStateOf(emptySet<String>()) }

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

    val subs = settings.customSubs.sortedByDescending { it.pinned }
    val subProfiles = profiles.filter { it.source == "sub" }
    val manualProfiles = profiles.filter { it.source == "manual" }
    val bestPingProfiles = profiles
        .mapNotNull { profile ->
            pings[profile.id]?.takeIf { it >= 0 }?.let { profile to it }
        }
        .sortedBy { it.second }
        .map { it.first }
    val bestLabel = stringResource(R.string.best_ping)
    val bestEmpty = stringResource(R.string.best_ping_empty)
    val manualLabel = stringResource(R.string.group_manual)

    val publicLabel = stringResource(R.string.public_sub)
    val publicEmpty = stringResource(R.string.public_sub_empty)
    val publicLoading = stringResource(R.string.public_sub_loading)
    val publicKey = SubscriptionManager.PUBLIC_SUB_NAME
    val publicProfiles = subProfiles.filter { SubscriptionManager.isPublicGroup(it.groupName) }

    val groups = buildList {
        add(
            ServerGroup(
                id = "best",
                name = bestLabel,
                profiles = bestPingProfiles,
                syncable = false,
                emptyText = bestEmpty
            )
        )
        // Built-in public list from the ARAL GitHub repo: always present, never
        // part of the user's own subscriptions.
        add(
            ServerGroup(
                id = PUBLIC_GROUP_ID,
                name = publicLabel,
                profiles = publicProfiles,
                syncable = true,
                emptyText = if (syncingPublic) publicLoading else publicEmpty,
                groupKey = publicKey
            )
        )
        subs.forEach { sub ->
            add(
                ServerGroup(
                    id = "sub:${sub.name}",
                    name = sub.name,
                    profiles = subProfiles.filter { it.groupName == sub.name },
                    syncable = true
                )
            )
        }
        if (manualProfiles.isNotEmpty()) {
            add(
                ServerGroup(
                    id = "manual",
                    name = manualLabel,
                    profiles = manualProfiles,
                    syncable = false
                )
            )
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.tab_servers),
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (pingingAll && pingProgress.second > 0) {
                        Text(
                            text = stringResource(
                                R.string.ping_progress,
                                pingProgress.first,
                                pingProgress.second
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else if (profiles.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.servers_count, profiles.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                ThemeToggle(
                    darkTheme = settings.darkTheme,
                    onToggle = { viewModel.toggleTheme() }
                )
                if (pingingAll || pingingSubName != null) {
                    // Cancel is always reachable while a test is running.
                    FilledTonalButton(
                        onClick = { viewModel.cancelPing() },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.cancel_ping),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    FilledTonalButton(
                        onClick = { viewModel.pingAll() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Filled.NetworkCheck,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.ping_all),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (profiles.isEmpty() && subs.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.empty_configs),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        // There is always the built-in public list to fall back on.
                        FilledTonalButton(
                            onClick = { viewModel.syncPublicSub() },
                            enabled = !syncingPublic
                        ) {
                            if (syncingPublic) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.public_sub))
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(groups, key = { it.id }) { group ->
                        val expanded = group.id in expandedGroups
                        GroupSection(
                            group = group,
                            expanded = expanded,
                            syncing = if (group.id == PUBLIC_GROUP_ID) syncingPublic
                            else syncingSubName == group.groupKey,
                            syncEnabled = syncingSubName == null && !syncingSubs && !syncingPublic,
                            pinging = pingingSubName == group.groupKey,
                            pingEnabled = pingingSubName == null && !pingingAll,
                            selectedId = selectedId,
                            pings = pings,
                            onToggle = {
                                expandedGroups = if (expanded) {
                                    expandedGroups - group.id
                                } else {
                                    expandedGroups + group.id
                                }
                            },
                            onSync = {
                                if (group.id == PUBLIC_GROUP_ID) viewModel.syncPublicSub()
                                else viewModel.syncSubscription(group.groupKey)
                            },
                            onPingGroup = { viewModel.pingSubscription(group.groupKey) },
                            onCancelPing = { viewModel.cancelPing() },
                            onSelect = { viewModel.selectProfile(it) },
                            onPing = { viewModel.pingProfile(it) },
                            onDelete = { viewModel.deleteProfile(it) },
                            onShare = { shareProfile = it }
                        )
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showAddSheet = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
        ) {
            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.add_options))
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(onDismissRequest = { showAddSheet = false }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = stringResource(R.string.add_options),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                SheetOption(Icons.Filled.CloudSync, stringResource(R.string.add_sub)) {
                    showAddSheet = false
                    showAddSubDialog = true
                }
                SheetOption(Icons.Filled.ContentPaste, stringResource(R.string.add_from_clipboard)) {
                    showAddSheet = false
                    val text = clipboard.getText()?.text.orEmpty()
                    if (text.isBlank()) {
                        viewModel.postMessage(context.getString(R.string.clipboard_empty))
                    } else {
                        viewModel.addManualLinks(text)
                    }
                }
                SheetOption(Icons.Filled.QrCodeScanner, stringResource(R.string.add_from_qr)) {
                    showAddSheet = false
                    qrLauncher.launch(
                        com.journeyapps.barcodescanner.ScanOptions()
                            .setDesiredBarcodeFormats(
                                com.journeyapps.barcodescanner.ScanOptions.QR_CODE
                            )
                            .setPrompt(context.getString(R.string.qr_prompt))
                            .setBeepEnabled(false)
                    )
                }
                SheetOption(Icons.Filled.Description, stringResource(R.string.add_from_file)) {
                    showAddSheet = false
                    filePicker.launch(arrayOf("text/plain", "text/*", "*/*"))
                }
                SheetOption(Icons.Filled.Edit, stringResource(R.string.add_manual)) {
                    showAddSheet = false
                    showManualForm = true
                }
            }
        }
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

    if (showManualForm) {
        ManualConfigDialog(
            onDismiss = { showManualForm = false },
            onConfirm = { profile ->
                viewModel.addManualProfile(profile)
                showManualForm = false
            }
        )
    }

    shareProfile?.let { profile ->
        ShareProfileDialog(profile = profile, onDismiss = { shareProfile = null })
    }
}

@Composable
private fun SheetOption(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun GroupSection(
    group: ServerGroup,
    expanded: Boolean,
    syncing: Boolean,
    syncEnabled: Boolean,
    pinging: Boolean,
    pingEnabled: Boolean,
    selectedId: String?,
    pings: Map<String, Int>,
    onToggle: () -> Unit,
    onSync: () -> Unit,
    onPingGroup: () -> Unit,
    onCancelPing: () -> Unit,
    onSelect: (String) -> Unit,
    onPing: (String) -> Unit,
    onDelete: (String) -> Unit,
    onShare: (ProxyProfile) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.servers_count, group.profiles.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (group.syncable) {
                    IconButton(onClick = onSync, enabled = syncEnabled || syncing) {
                        if (syncing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = stringResource(R.string.update_group),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = if (pinging) onCancelPing else onPingGroup,
                        enabled = pingEnabled || pinging
                    ) {
                        if (pinging) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cancel_ping),
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.NetworkCheck,
                                contentDescription = stringResource(R.string.ping_group),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.collapse_group else R.string.expand_group
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(Modifier.fillMaxWidth()) {
                if (group.profiles.isEmpty()) {
                    Text(
                        text = group.emptyText.ifBlank { stringResource(R.string.group_empty) },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                } else {
                    group.profiles.forEach { profile ->
                        ConfigCard(
                            profile = profile,
                            ping = pings[profile.id],
                            selected = selectedId == profile.id,
                            onSelect = { onSelect(profile.id) },
                            onPing = { onPing(profile.id) },
                            onDelete = { onDelete(profile.id) },
                            onShare = { onShare(profile) }
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}
