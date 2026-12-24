package com.aral.vpn.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** One cell of a flag drawn as a dot matrix. */
private data class FlagDot(val col: Int, val row: Int, val color: Color, val lit: Boolean)

private const val FLAG_COLS = 18
private const val FLAG_ROWS = 11

/** Regional-indicator flag emoji for a two-letter country code ("" when invalid). */
private fun flagEmoji(code: String): String {
    val c = code.trim().uppercase(Locale.US)
    if (c.length != 2 || c.any { it !in 'A'..'Z' }) return ""
    val base = 0x1F1E6
    return buildString(4) {
        c.forEach { appendCodePoint(base + (it - 'A')) }
    }
}

/**
 * Turns the country's flag emoji into a dot grid: the emoji is drawn once on a
 * small offscreen bitmap and each cell's colour is sampled at its centre.
 * This gives every country's flag without shipping image assets, and a
 * missing or unreadable emoji simply leaves all dots unlit so the caller can
 * show a neutral pattern.
 */
private fun sampleFlagDots(code: String): List<FlagDot> {
    val upper = code.trim().uppercase(Locale.US)
    val empty = emptyList<FlagDot>()
    if (upper.length != 2 || upper.any { it !in 'A'..'Z' }) return empty
    return runCatching {
        val cell = 10
        val w = FLAG_COLS * cell
        val h = FLAG_ROWS * cell
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 100f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT
        }
        val text = flagEmoji(upper)
        val fm = paint.fontMetrics
        val textHeight = (fm.descent - fm.ascent).coerceAtLeast(1f)
        val textWidth = paint.measureText(text).coerceAtLeast(1f)
        val scale = minOf(w * 0.98f / textWidth, h * 0.98f / textHeight)
        paint.textSize = (100f * scale).coerceAtLeast(8f)
        val fm2 = paint.fontMetrics
        val baseline = h / 2f - (fm2.ascent + fm2.descent) / 2f
        canvas.drawText(text, w / 2f, baseline, paint)
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()
        val dots = ArrayList<FlagDot>(FLAG_COLS * FLAG_ROWS)
        for (row in 0 until FLAG_ROWS) {
            for (col in 0 until FLAG_COLS) {
                val px = (col * cell + cell / 2).coerceIn(0, w - 1)
                val py = (row * cell + cell / 2).coerceIn(0, h - 1)
                val p = pixels[py * w + px]
                val alpha = android.graphics.Color.alpha(p)
                if (alpha > 80) {
                    dots += FlagDot(col, row, Color(p).copy(alpha = 1f), true)
                }
            }
        }
        dots
    }.getOrDefault(empty)
}

/** Localised country name for a two-letter code, or "" when unknown. */
fun countryName(code: String?): String {
    val c = code?.trim()?.uppercase(Locale.US).orEmpty()
    if (c.length != 2 || c.any { it !in 'A'..'Z' }) return ""
    return runCatching {
        val locale = Locale.Builder().setRegion(c).build()
        locale.getDisplayCountry(Locale.getDefault())
    }.getOrNull().orEmpty()
}

/**
 * The hero card of the Home screens: the selected country's flag drawn as an
 * animated dot matrix (like the reference VPN clients), its name, and the
 * current latency. When no country is known it shows a calm dot wave in the
 * theme's accent colour instead.
 */
@Composable
fun CountryFlagCard(
    countryCode: String?,
    title: String,
    subtitle: String? = null,
    active: Boolean = false,
    pingText: String? = null,
    modifier: Modifier = Modifier
) {
    val code = countryCode?.trim()?.uppercase(Locale.US).orEmpty()
    val dots = remember(code) { sampleFlagDots(code) }
    val hasFlag = dots.isNotEmpty()
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val accent = scheme.primary
    val name = countryName(code)
    val heading = name.ifBlank { title }
    val phase by rememberInfiniteTransition(label = "flag").animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "flagPhase"
    )
    val cardShape = RoundedCornerShape(28.dp)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.62f)
                .clip(cardShape)
                .background(if (dark) Color(0xFF0B0C0E) else Color(0xFFF8F5F0))
                .border(
                    width = 1.dp,
                    color = scheme.outline.copy(alpha = if (dark) 0.35f else 0.5f),
                    shape = cardShape
                )
                .padding(horizontal = 18.dp, vertical = 18.dp)
        ) {
            if (!pingText.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = if (dark) 0.10f else 0.75f))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = if (dark) 0.16f else 0.9f),
                            RoundedCornerShape(50)
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (active) Color(0xFF37D67A) else scheme.outline)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = pingText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        ),
                        color = if (dark) Color.White else scheme.onSurface,
                        maxLines = 1
                    )
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val gapX = size.width / FLAG_COLS
                val gapY = size.height / FLAG_ROWS
                val maxR = minOf(gapX, gapY) * 0.36f
                if (hasFlag) {
                    // Unlit cells: faint dark dots, like the reference card.
                    for (row in 0 until FLAG_ROWS) {
                        for (col in 0 until FLAG_COLS) {
                            drawCircle(
                                color = Color.White.copy(alpha = if (dark) 0.045f else 0.06f),
                                radius = maxR * 0.62f,
                                center = Offset((col + 0.5f) * gapX, (row + 0.5f) * gapY)
                            )
                        }
                    }
                    for (d in dots) {
                        if (!d.lit) continue
                        val wave = 0.80f + 0.20f * sin(phase + d.col * 0.36f + d.row * 0.52f)
                        drawCircle(
                            color = d.color,
                            radius = maxR * wave,
                            center = Offset((d.col + 0.5f) * gapX, (d.row + 0.5f) * gapY)
                        )
                    }
                } else {
                    // Unknown country: a soft accent wave instead of a flag.
                    for (row in 0 until FLAG_ROWS) {
                        for (col in 0 until FLAG_COLS) {
                            val edge = 1f - abs(row - (FLAG_ROWS - 1) / 2f) / (FLAG_ROWS * 0.62f)
                            val wave = 0.5f + 0.5f * sin(phase * 1.15f - col * 0.42f + row * 0.28f)
                            val alpha = ((0.16f + 0.62f * wave) * edge.coerceIn(0.12f, 1f))
                                .coerceIn(0f, 1f)
                            drawCircle(
                                color = accent.copy(alpha = alpha),
                                radius = maxR * (0.55f + 0.32f * wave),
                                center = Offset((col + 0.5f) * gapX, (row + 0.5f) * gapY)
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = heading.ifBlank { "ARAL VPN" },
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                fontFamily = FontFamily.Monospace
            ),
            color = scheme.onBackground,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        val sub = listOfNotNull(
            title.takeIf { it.isNotBlank() && !it.equals(heading, true) },
            subtitle?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp)
            )
        }
    }
}
