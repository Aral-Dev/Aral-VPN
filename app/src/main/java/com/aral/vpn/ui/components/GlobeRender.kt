package com.aral.vpn.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal data class GlobePalette(
    val backdropCenter: Color,
    val backdropEdge: Color,
    val halo: Color,
    val sphereHighlight: Color,
    val sphereMid: Color,
    val sphereEdge: Color,
    val sheen: Color,
    val innerShade: Color,
    val landFill: Color,
    val coast: Color,
    val edgeFade: Color,
    val edgeFadeStrong: Color,
    val rim: Color,
    val rimLight: Color
)

internal fun globePalette(dark: Boolean): GlobePalette = if (dark) {
    GlobePalette(
        backdropCenter = Color(0xFF1B130D),
        backdropEdge = Color(0xFF000000),
        halo = Color(0xFFD7B99A).copy(alpha = 0.07f),
        sphereHighlight = Color(0xFF3A2D22),
        sphereMid = Color(0xFF211913),
        sphereEdge = Color(0xFF0D0A08),
        sheen = Color(0xFFFFF1DD).copy(alpha = 0.07f),
        innerShade = Color(0xFF000000).copy(alpha = 0.30f),
        landFill = Color(0xFFD9BC96).copy(alpha = 0.055f),
        coast = Color(0xFFD9BC96).copy(alpha = 0.68f),
        edgeFade = Color(0xFF0D0A08).copy(alpha = 0.25f),
        edgeFadeStrong = Color(0xFF0D0A08).copy(alpha = 0.62f),
        rim = Color(0xFFE3C8A5).copy(alpha = 0.20f),
        rimLight = Color(0xFFF1DCC0).copy(alpha = 0.32f)
    )
} else {
    GlobePalette(
        backdropCenter = Color(0xFFFCF9F5),
        backdropEdge = Color(0xFFF2E7D8),
        halo = Color(0xFF5A3D27).copy(alpha = 0.12f),
        sphereHighlight = Color(0xFFFFFDF9),
        sphereMid = Color(0xFFF8F1E7),
        sphereEdge = Color(0xFFE4D3BF),
        sheen = Color.White.copy(alpha = 0.55f),
        innerShade = Color(0xFF8A5F3D).copy(alpha = 0.08f),
        landFill = Color(0xFFA36F45).copy(alpha = 0.075f),
        coast = Color(0xFF855A38).copy(alpha = 0.78f),
        edgeFade = Color(0xFFEADCCB).copy(alpha = 0.35f),
        edgeFadeStrong = Color(0xFFEADCCB).copy(alpha = 0.78f),
        rim = Color(0xFFA57B57).copy(alpha = 0.30f),
        rimLight = Color.White.copy(alpha = 0.65f)
    )
}

internal fun DrawScope.drawGlobeBackground(
    center: Offset,
    radius: Float,
    palette: GlobePalette
) {
    drawRect(
        brush = Brush.radialGradient(
            0f to palette.backdropCenter,
            0.55f to palette.backdropCenter,
            1f to palette.backdropEdge,
            center = center,
            radius = size.maxDimension * 0.95f
        )
    )
    val haloCenter = center + Offset(0f, radius * 0.07f)
    val haloRadius = radius * 1.20f
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.Transparent,
            0.68f to Color.Transparent,
            0.82f to palette.halo,
            0.92f to palette.halo.copy(alpha = palette.halo.alpha * 0.45f),
            1f to Color.Transparent,
            center = haloCenter,
            radius = haloRadius
        ),
        radius = haloRadius,
        center = haloCenter
    )
}

internal fun DrawScope.drawGlobeSphere(
    center: Offset,
    radius: Float,
    palette: GlobePalette
) {
    val light = center + Offset(-radius * 0.32f, -radius * 0.38f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to palette.sphereHighlight,
            0.48f to palette.sphereMid,
            1f to palette.sphereEdge,
            center = light,
            radius = radius * 1.48f
        ),
        radius = radius,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to palette.sheen,
            1f to Color.Transparent,
            center = light,
            radius = radius * 1.05f
        ),
        radius = radius,
        center = center
    )
}

internal fun DrawScope.drawGlobeFinish(
    center: Offset,
    radius: Float,
    palette: GlobePalette
) {
    val light = center + Offset(-radius * 0.32f, -radius * 0.38f)
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.Transparent,
            0.60f to Color.Transparent,
            1f to palette.innerShade,
            center = light,
            radius = radius * 1.50f
        ),
        radius = radius,
        center = center
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.Transparent,
            0.68f to Color.Transparent,
            0.88f to palette.edgeFade,
            1f to palette.edgeFadeStrong,
            center = center,
            radius = radius
        ),
        radius = radius,
        center = center
    )
    val inset = 0.5f
    val arcSize = Size((radius - inset) * 2f, (radius - inset) * 2f)
    drawArc(
        color = palette.rimLight,
        startAngle = 198f,
        sweepAngle = 94f,
        useCenter = false,
        topLeft = Offset(center.x - radius + inset, center.y - radius + inset),
        size = arcSize,
        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
    )
    drawCircle(
        color = palette.rim,
        radius = radius - inset,
        center = center,
        style = Stroke(width = 1.dp.toPx())
    )
}
