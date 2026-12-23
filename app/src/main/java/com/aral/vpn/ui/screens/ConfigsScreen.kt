package com.aral.vpn.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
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
import com.aral.vpn.core.UserSubscription
import com.aral.vpn.ui.AppMethod
import com.aral.vpn.ui.components.AralTopBar
import com.aral.vpn.ui.components.ConfigCard
import com.aral.vpn.viewmodel.AralViewModel

private data class ServerGroup(
    val id: String,
    val name: String,
    val profiles: List<ProxyProfile>,
    val syncable: Boolean,
    val emptyText: String = "",
    /** Group key stored on the profiles; defaults to the shown name. */
    val groupKey: String = name,
    /** Subscription metadata (usage, expiry, link) when this group is a sub. */
    val subscription: UserSubscription? = null,
    /** The built-in public list: not editable, not deletable. */
    val isPublic: Boolean = false
)

/** Group id of the built-in public list (kept out of the user's own subs). */
private const val PUBLIC_GROUP_ID = "public"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfigsScreen(
    viewModel: AralViewModel,
    modifier: Modifier = Modifier,
    onSelectMethod: (AppMethod) -> Unit = {}
) {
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
    val countryCodes by viewModel.countryCodes.collectAsState()
    val sortedGroups by viewModel.sortedGroups.collectAsState()

    var showAddSheet by remember { mutableStateOf(false) }
    var showAddSubDialog by remember { mutableStateOf(false) }
    var showManualForm by remember { mutableStateOf(false) }
    var shareProfile by remember { mutableStateOf<ProxyProfile?>(null) }
    var editSub by remember { mutableStateOf<UserSubscription?>(null) }
    var qrSub by remember { mutableStateOf<UserSubscription?>(null) }
    var deleteSub by remember { mutableStateOf<UserSubscription?>(null) }
    var pendingDownload by remember { mutableStateOf<String?>(null) }
    // Open groups survive tab switches and rotation.
    var expandedGroups by rememberSaveable(
        stateSaver = listSaver(save = { it.toList() }, restore = { it.toSet() })
    ) { mutableStateOf(emptySet<String>()) }

    val downloadLauncher = rememberLauncherForActivityResult(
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
    val publicSub = UserSubscription(publicLabel, SubscriptionManager.PUBLIC_SUB_URL)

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
                groupKey = publicKey,
                subscription = publicSub,
                isPublic = true
            )
        )
        subs.forEach { sub ->
            add(
                ServerGroup(
                    id = "sub:${sub.name}",
                    name = sub.name,
                    profiles = subProfiles.filter { it.groupName == sub.name },
                    syncable = true,
                    groupKey = sub.name,
                    subscription = UserSubscription(
                        name = sub.name,
                        url = sub.url,
                        lastSync = sub.lastSync,
                        pinned = sub.pinned,
                        upload = sub.upload,
                        download = sub.download,
                        total = sub.total,
                        expire = sub.expire
                    )
                )
            )
        }
        if (manualProfiles.isNotEmpty()) {
            add(
                ServerGroup(
                    id = "manual",
                    name = manualLabel,
                    profiles = manualProfiles,
                    syncable = false,
                    groupKey = "manual"
                )
            )
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            AralTopBar(
                title = stringResource(R.string.app_name),
                subtitle = when {
                    pingingAll && pingProgress.second > 0 -> stringResource(
                        R.string.ping_progress,
                        pingProgress.first,
                        pingProgress.second
                    )
                    profiles.isNotEmpty() -> stringResource(R.string.tab_servers) + " · " +
                        stringResource(R.string.servers_count, profiles.size)
                    else -> stringResource(R.string.tab_servers)
                },
                darkTheme = settings.darkTheme,
                onToggleTheme = { viewModel.toggleTheme() },
                onSelectMethod = onSelectMethod
            )

            // Page actions live on their own row so the title keeps full width.
            val testing = pingingAll || pingingSubName != null
            val syncAllEnabled = !syncingSubs && syncingSubName == null && !syncingPublic
            val scheme = MaterialTheme.colorScheme
            val isDark = scheme.background.luminance() < 0.5f
            val actionShape = RoundedCornerShape(16.dp)
            val actionColors = ButtonDefaults.filledTonalButtonColors(
                containerColor = scheme.surfaceVariant,
                contentColor = scheme.onSurface
            )
            val actionBorder = BorderStroke(
                1.dp,
                scheme.outline.copy(alpha = if (isDark) 0.50f else 0.68f)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = {
                        if (testing) viewModel.cancelPing() else viewModel.pingAll()
                    },
                    enabled = testing || profiles.isNotEmpty(),
                    shape = actionShape,
                    colors = if (testing) ButtonDefaults.filledTonalButtonColors(
                        containerColor = scheme.errorContainer,
                        contentColor = scheme.onErrorContainer
                    ) else actionColors,
                    border = actionBorder,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = if (testing) Icons.Filled.Close else Icons.Filled.NetworkCheck,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(if (testing) R.string.cancel_ping else R.string.ping_all),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalButton(
                    onClick = { showAddSubDialog = true },
                    shape = actionShape,
                    colors = actionColors,
                    border = actionBorder,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudSync,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.add_sub_short),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FilledTonalIconButton(
                    onClick = { viewModel.syncSubscriptions() },
                    enabled = syncAllEnabled,
                    shape = actionShape,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = scheme.surfaceVariant,
                        contentColor = scheme.onSurface
                    ),
                    modifier = Modifier.size(44.dp)
                ) {
                    if (syncingSubs || syncingPublic || syncingSubName != null) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.sync),
                            modifier = Modifier.size(19.dp)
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
                        Box(
                            Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Filled.Dns,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.empty_configs),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(18.dp))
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
                // Flattened list: group headers and server cards are separate
                // LazyColumn items, so large subscriptions scroll smoothly.
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 104.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    groups.forEach { group ->
                        val expanded = group.id in expandedGroups
                        val sortByPing = group.groupKey in sortedGroups
                        val testingThisGroup = pingingAll || pingingSubName != null
                        // Sort only after the test finished, so rows never jump mid-test.
                        val shown = if (sortByPing && !testingThisGroup) {
                            group.profiles.sortedBy { profile ->
                                pings[profile.id]?.takeIf { it >= 0 } ?: Int.MAX_VALUE
                            }
                        } else {
                            group.profiles
                        }
                        item(key = "group:${group.id}") {
                            GroupHeader(
                                group = group,
                                expanded = expanded,
                                syncing = if (group.id == PUBLIC_GROUP_ID) syncingPublic
                                else syncingSubName == group.groupKey,
                                syncEnabled = syncingSubName == null && !syncingSubs && !syncingPublic,
                                pinging = pingingSubName == group.groupKey,
                                // Group ping is never locked: a tap replaces any
                                // running test instead of being ignored.
                                pingEnabled = true,
                                pingProgress = if (pingingSubName == group.groupKey) pingProgress else 0 to 0,
                                sortByPing = sortByPing,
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
                                onQrSub = { qrSub = it },
                                onShareSub = { shareSubscription(context, it) },
                                onDownloadSub = {
                                    // The stored group key, not the localised label.
                                    pendingDownload = group.groupKey
                                    downloadLauncher.launch(
                                        sanitizeFileName(group.name) + ".txt"
                                    )
                                },
                                onEditSub = { editSub = it },
                                onPinSub = { viewModel.togglePinSubscription(it) },
                                onDeleteSub = { deleteSub = it },
                                onToggleSort = { viewModel.toggleGroupSort(group.groupKey) }
                            )
                        }
                        if (expanded) {
                            if (shown.isEmpty()) {
                                item(key = "empty:${group.id}") {
                                    Text(
                                        text = group.emptyText.ifBlank {
                                            stringResource(R.string.group_empty)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                                    )
                                }
                            } else {
                                items(
                                    items = shown,
                                    key = { profile -> "cfg:${group.id}:${profile.id}" }
                                ) { profile ->
                                    ConfigCard(
                                        profile = profile,
                                        ping = pings[profile.id],
                                        selected = selectedId == profile.id,
                                        flag = countryCodes[profile.address]
                                            ?.let { com.aral.vpn.core.GeoIp.flagEmoji(it) },
                                        onSelect = { viewModel.selectProfile(profile.id) },
                                        onPing = { viewModel.pingProfile(profile.id) },
                                        onDelete = { viewModel.deleteProfile(profile.id) },
                                        onShare = { shareProfile = profile }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        val fabDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
        ExtendedFloatingActionButton(
            onClick = { showAddSheet = true },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(20.dp),
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = if (fabDark) 8.dp else 5.dp,
                pressedElevation = if (fabDark) 12.dp else 8.dp,
                focusedElevation = if (fabDark) 8.dp else 5.dp,
                hoveredElevation = if (fabDark) 9.dp else 6.dp
            ),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .height(58.dp)
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.add_options),
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1
            )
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
            existingNames = settings.customSubs.map { it.name }.toSet(),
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

    editSub?.let { sub ->
        EditSubscriptionDialog(
            subscription = sub,
            existingNames = settings.customSubs.map { it.name }.toSet(),
            onDismiss = { editSub = null },
            onConfirm = { name, url ->
                viewModel.updateSubscription(sub.name, name, url)
                editSub = null
            }
        )
    }

    qrSub?.let { sub ->
        SubscriptionQrDialog(subscription = sub, onDismiss = { qrSub = null })
    }

    deleteSub?.let { sub ->
        DeleteSubscriptionDialog(
            subscription = sub,
            onDismiss = { deleteSub = null },
            onConfirm = {
                viewModel.deleteSubscription(sub.name)
                deleteSub = null
            }
        )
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
private fun GroupHeader(
    group: ServerGroup,
    expanded: Boolean,
    syncing: Boolean,
    syncEnabled: Boolean,
    pinging: Boolean,
    pingEnabled: Boolean,
    pingProgress: Pair<Int, Int>,
    sortByPing: Boolean,
    onToggle: () -> Unit,
    onSync: () -> Unit,
    onPingGroup: () -> Unit,
    onCancelPing: () -> Unit,
    onQrSub: (UserSubscription) -> Unit,
    onShareSub: (UserSubscription) -> Unit,
    onDownloadSub: (UserSubscription) -> Unit,
    onEditSub: (UserSubscription) -> Unit,
    onPinSub: (String) -> Unit,
    onDeleteSub: (UserSubscription) -> Unit,
    onToggleSort: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val sub = group.subscription

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (sub?.pinned == true) {
                            Icon(
                                Icons.Filled.PushPin,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = stringResource(R.string.servers_count, group.profiles.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (pinging && pingProgress.second > 0) {
                        Text(
                            text = stringResource(
                                R.string.ping_progress,
                                pingProgress.first,
                                pingProgress.second
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    // Traffic limit / expiry published by the subscription panel.
                    sub?.let { SubscriptionUsage(it) }
                }
                if (group.syncable) {
                    IconButton(
                        onClick = onSync,
                        enabled = syncEnabled || syncing,
                        modifier = Modifier.size(38.dp)
                    ) {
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
                        enabled = pingEnabled || pinging,
                        modifier = Modifier.size(38.dp)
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
                if (sub != null) {
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.more_options),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sub_qr)) },
                                leadingIcon = { Icon(Icons.Filled.QrCode, null) },
                                onClick = {
                                    menuOpen = false
                                    onQrSub(sub)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.share_sub)) },
                                leadingIcon = { Icon(Icons.Filled.Share, null) },
                                onClick = {
                                    menuOpen = false
                                    onShareSub(sub)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.download_sub_file)) },
                                leadingIcon = { Icon(Icons.Filled.Download, null) },
                                onClick = {
                                    menuOpen = false
                                    onDownloadSub(sub)
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (sortByPing) stringResource(R.string.sorted_by_ping)
                                        else stringResource(R.string.sort_by_ping)
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Sort,
                                        null,
                                        tint = if (sortByPing) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onToggleSort()
                                }
                            )
                            if (!group.isPublic) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.edit_sub)) },
                                    leadingIcon = { Icon(Icons.Filled.Edit, null) },
                                    onClick = {
                                        menuOpen = false
                                        onEditSub(sub)
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(
                                                if (sub.pinned) R.string.unpin_sub
                                                else R.string.pin_sub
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
                                        menuOpen = false
                                        onPinSub(sub.name)
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(R.string.delete),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Delete,
                                            null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        menuOpen = false
                                        onDeleteSub(sub)
                                    }
                                )
                            }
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
}
