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
    val surface = MaterialTheme.colorScheme.surface
    val isDark = surface.red < 0.5f
    Box(
        modifier = modifier
            .shadow(elevation, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
            .clip(shape)
            .background(surface)
            .drawBehind {
                // face: light sheen at top, accent tint at the bottom
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (isDark) 0.07f else 0.55f),
                        0.55f to Color.Transparent,
                        1f to accent.copy(alpha = if (isDark) 0.07f else 0.04f)
                    )
                )
                val outline = shape.createOutline(size, layoutDirection, this)
                // rim highlight along the edge, following the real corner radius
                drawOutline(
                    outline = outline,
                    color = Color.White.copy(alpha = if (isDark) 0.14f else 0.8f),
                    style = Stroke(width = 1.dp.toPx())
                )
                if (borderColor != null) {
                    drawOutline(
                        outline = outline,
                        color = borderColor,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }
    ) {
        content()
    }
}
