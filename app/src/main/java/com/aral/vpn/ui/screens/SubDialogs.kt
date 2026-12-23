package com.aral.vpn.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aral.vpn.R
import com.aral.vpn.core.ConfigParser
import com.aral.vpn.core.ProxyProfile
import com.aral.vpn.core.UserSubscription
import com.aral.vpn.core.formatSize
import com.aral.vpn.ui.components.rememberQrBitmap

@Composable
fun AddSubscriptionDialog(
    existingNames: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val invalid = stringResource(R.string.sub_invalid)
    val exists = stringResource(R.string.sub_name_exists)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_sub)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it; error = null },
                    label = { Text(stringResource(R.string.sub_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it; error = null },
                    label = { Text(stringResource(R.string.sub_url)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmedName = name.trim()
                val trimmedUrl = url.trim()
                when {
                    trimmedName.isEmpty() || !trimmedUrl.startsWith("http") -> error = invalid
                    trimmedName in existingNames -> error = exists
                    else -> onConfirm(trimmedName, trimmedUrl)
                }
            }) {
                Text(stringResource(R.string.add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
fun EditSubscriptionDialog(
    subscription: UserSubscription,
    existingNames: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember(subscription.name) { mutableStateOf(subscription.name) }
    var url by remember(subscription.url) { mutableStateOf(subscription.url) }
    var error by remember { mutableStateOf<String?>(null) }
    val invalid = stringResource(R.string.sub_invalid)
    val exists = stringResource(R.string.sub_name_exists)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_sub)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it; error = null },
                    label = { Text(stringResource(R.string.sub_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it; error = null },
                    label = { Text(stringResource(R.string.sub_url)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmedName = name.trim()
                val trimmedUrl = url.trim()
                when {
                    trimmedName.isEmpty() || !trimmedUrl.startsWith("http") -> error = invalid
                    trimmedName != subscription.name && trimmedName in existingNames -> error = exists
                    else -> onConfirm(trimmedName, trimmedUrl)
                }
            }) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/**
 * The subscription link as a QR code, so it can be moved to another device by
 * scanning it instead of retyping the URL.
 */
@Composable
fun SubscriptionQrDialog(subscription: UserSubscription, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val qr = rememberQrBitmap(subscription.url)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(subscription.name) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (qr != null) {
                    Image(
                        bitmap = qr.asImageBitmap(),
                        contentDescription = stringResource(R.string.sub_qr),
                        modifier = Modifier.size(220.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    text = subscription.url,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(subscription.url))
                onDismiss()
            }) {
                Text(stringResource(R.string.copy_link))
            }
        },
        dismissButton = {
            TextButton(onClick = {
                shareSubscription(context, subscription)
                onDismiss()
            }) {
                Text(stringResource(R.string.share))
            }
        }
    )
}

/** Confirmation before deleting a subscription and all of its configs. */
@Composable
fun DeleteSubscriptionDialog(
    subscription: UserSubscription,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_sub_title)) },
        text = { Text(stringResource(R.string.delete_sub_body, subscription.name)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.delete),
                    color = MaterialTheme.colorScheme.error
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** Traffic bar + remaining days published by the panel, when available. */
@Composable
fun SubscriptionUsage(sub: UserSubscription) {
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

fun shareSubscription(context: Context, sub: UserSubscription) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "${sub.name}\n${sub.url}")
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(send, context.getString(R.string.share_sub))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

/** Writes every config of a subscription into the picked text file. */
fun writeSubConfigs(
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

fun sanitizeFileName(name: String): String {
    val cleaned = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
    return cleaned.ifEmpty { "subscription" }
}
