package com.aral.vpn.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Raised 3D surface: a soft drop shadow, a face that fades from a light top
 * edge to the theme surface, and a thin bright rim that follows the exact
 * [shape] outline (so rounded cards of any radius line up cleanly).
 */
@Composable
fun DepthSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    elevation: Dp = 12.dp,
    accent: Color = MaterialTheme.colorScheme.primary,
    borderColor: Color? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val surface = scheme.surface
    val isDark = scheme.background.luminance() < 0.5f
    val shadowTint = if (isDark) Color.Black else Color(0xFF5A3D27)
    Box(
        modifier = modifier
            .shadow(
                elevation = if (isDark) elevation else elevation * 0.72f,
                shape = shape,
                clip = false,
                ambientColor = shadowTint,
                spotColor = shadowTint
            )
            .clip(shape)
            .background(surface)
            .drawBehind {
                // face: soft light sheen at top, faint accent tint at the bottom
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (isDark) 0.065f else 0.42f),
                        0.55f to Color.Transparent,
                        1f to accent.copy(alpha = if (isDark) 0.055f else 0.025f)
                    )
                )
                val outline = shape.createOutline(size, layoutDirection, this)
                // fine rim highlight along the edge, following the real corner radius
                drawOutline(
                    outline = outline,
                    color = Color.White.copy(alpha = if (isDark) 0.10f else 0.55f),
                    style = Stroke(width = 1.dp.toPx())
                )
                if (borderColor != null) {
                    drawOutline(
                        outline = outline,
                        color = borderColor,
                        style = Stroke(width = 1.25.dp.toPx())
                    )
                }
            }
    ) {
        content()
    }
}
