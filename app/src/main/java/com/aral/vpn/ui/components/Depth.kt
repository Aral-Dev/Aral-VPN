package com.aral.vpn.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Raised 3D surface: a soft drop shadow, a face that fades from a light top
 * edge to the theme surface, and a thin bright rim on top. Used by the cards
 * and tiles so the whole app shares one depth language.
 */
@Composable
fun DepthSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    elevation: Dp = 12.dp,
    accent: Color = MaterialTheme.colorScheme.primary,
    content: @Composable () -> Unit
) {
    val surface = MaterialTheme.colorScheme.surface
    val isDark = surface.red < 0.5f
    Box(
        modifier = modifier
            .shadow(elevation, shape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
            .background(surface, shape)
            .drawBehind {
                // face: light sheen at top, accent tint at the bottom
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (isDark) 0.07f else 0.55f),
                        0.55f to Color.Transparent,
                        1f to accent.copy(alpha = if (isDark) 0.06f else 0.04f)
                    )
                )
                // rim highlight along the top edge
                drawRoundRect(
                    color = Color.White.copy(alpha = if (isDark) 0.14f else 0.8f),
                    cornerRadius = CornerRadius(20.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
    ) {
        content()
    }
}
