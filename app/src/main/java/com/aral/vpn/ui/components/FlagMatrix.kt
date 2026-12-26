package com.aral.vpn.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/** Localised country name for a two-letter code, or "" when unknown. */
fun countryName(code: String?): String {
    val c = code?.trim()?.uppercase(Locale.US).orEmpty()
    if (c.length != 2 || c.any { it !in 'A'..'Z' }) return ""
    return runCatching {
        Locale.Builder().setRegion(c).build().getDisplayCountry(Locale.getDefault())
    }.getOrNull().orEmpty()
}

/**
 * The bundled flag pictures (assets/flags/<code>.png). They are decoded once
 * per country and kept in a small LRU cache; a missing file simply returns
 * null so the card can show a neutral globe instead.
 */
private object FlagAssets {
    private val cache = object : LinkedHashMap<String, ImageBitmap?>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap?>?): Boolean =
            size > 48
    }

    fun load(context: Context, code: String): ImageBitmap? {
        val c = code.trim().lowercase(Locale.US)
        if (c.length != 2 || c.any { it !in 'a'..'z' }) return null
        synchronized(cache) { if (cache.containsKey(c)) return cache[c] }
        val bitmap = runCatching {
            context.assets.open("flags/$c.png").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
        }.getOrNull()
        synchronized(cache) { cache[c] = bitmap }
        return bitmap
    }
}

/**
 * Hero card for the ARAL and FOX home screens.
 *
 * It replaces the old globe: the real flag picture of the exit country (or of
 * the user's own country while the VPN is off) sits in a rounded "flag tile"
 * with a live status dot and a soft halo that breathes while connected. Next
 * to it: an eyebrow (exit / your location), the big country name, the server
 * or city line and the ping chip. A detail line below can carry the IP / ISP.
 */
@Composable
fun CountryFlagCard(
    countryCode: String?,
    title: String,
    subtitle: String? = null,
    eyebrow: String? = null,
    detail: String? = null,
    statusText: String? = null,
    active: Boolean = false,
    connecting: Boolean = false,
    pingText: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val code = countryCode?.trim()?.uppercase(Locale.US).orEmpty()
    val flag = remember(code) { FlagAssets.load(context, code) }
    val name = remember(code) { countryName(code) }
    val heading = name.ifBlank { title }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val accent = scheme.primary
    val cardShape = RoundedCornerShape(28.dp)
    val tileShape = RoundedCornerShape(16.dp)

    val pulse by rememberInfiniteTransition(label = "flagPulse").animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "flagGlow"
    )
    val dotColor = when {
        active -> Color(0xFF37D67A)
        connecting -> Color(0xFFF5A623)
        else -> scheme.outline
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = if (dark) 0.34f else 0.20f),
                        scheme.surface.copy(alpha = if (dark) 0.92f else 0.96f)
                    )
                )
            )
            .border(
                width = 1.dp,
                color = accent.copy(alpha = if (dark) 0.32f else 0.22f),
                shape = cardShape
            )
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (statusText != null || pingText != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (statusText != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(scheme.surface.copy(alpha = if (dark) 0.55f else 0.80f))
                                .border(
                                    1.dp,
                                    scheme.outline.copy(alpha = 0.35f),
                                    RoundedCornerShape(50)
                                )
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = scheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (!pingText.isNullOrBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(scheme.surface.copy(alpha = if (dark) 0.55f else 0.80f))
                                .border(
                                    1.dp,
                                    scheme.outline.copy(alpha = 0.35f),
                                    RoundedCornerShape(50)
                                )
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = pingText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = scheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                // Flag tile with halo + live status dot.
                Box(
                    modifier = Modifier.size(width = 98.dp, height = 70.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (active) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .alpha(pulse)
                                .clip(RoundedCornerShape(22.dp))
                                .background(accent.copy(alpha = 0.30f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(tileShape)
                            .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.55f else 0.9f))
                    ) {
                        if (flag != null) {
                            Image(
                                bitmap = flag,
                                contentDescription = name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Public,
                                    contentDescription = null,
                                    tint = accent.copy(alpha = 0.85f),
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .border(
                                width = 1.5.dp,
                                color = Color.White.copy(alpha = if (dark) 0.28f else 0.75f),
                                shape = tileShape
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .size(13.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(2.dp, scheme.surface, CircleShape)
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    if (!eyebrow.isNullOrBlank()) {
                        Text(
                            text = eyebrow,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            ),
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                    Text(
                        text = heading.ifBlank { "ARAL VPN" },
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (!detail.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace
                    ),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surface.copy(alpha = if (dark) 0.45f else 0.65f))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}
