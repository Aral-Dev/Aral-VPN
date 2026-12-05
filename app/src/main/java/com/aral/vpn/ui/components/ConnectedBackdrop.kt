package com.aral.vpn.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.aral.vpn.ui.theme.PingGreen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val SPHERE_POINTS = 90
private const val FLOOR_ROWS = 14
private const val FLOOR_SPACING = 120f
private const val FLOOR_CAM_HEIGHT = 260f

/** Fibonacci-sphere points on a unit sphere, computed once. */
private val spherePoints: List<FloatArray> = (0 until SPHERE_POINTS).map { i ->
    val y = 1f - (i / (SPHERE_POINTS - 1f)) * 2f
    val r = sqrt(1f - y * y)
    val theta = PI.toFloat() * (3f - sqrt(5f)) * i
    floatArrayOf(cos(theta) * r, y, sin(theta) * r)
}

/** Pairs of nearby sphere points, joined by thin wireframe edges. */
private val sphereEdges: List<Pair<Int, Int>> = buildList {
    for (i in spherePoints.indices) {
        for (j in i + 1 until spherePoints.size) {
            val a = spherePoints[i]
            val b = spherePoints[j]
            val dx = a[0] - b[0]
            val dy = a[1] - b[1]
            val dz = a[2] - b[2]
            if (dx * dx + dy * dy + dz * dz < 0.2f) add(i to j)
        }
    }
}

/**
 * Background shown on the home screen only while connected: a glowing
 * perspective grid floor that scrolls toward the viewer, and a slowly
 * rotating wireframe globe with a tilted orbit ring. It fades in on connect
 * and out on disconnect, and is drawn faintly so the controls stay readable.
 */
@Composable
fun ConnectedBackdrop(visible: Boolean, modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.fillMaxSize(),
        enter = fadeIn(tween(900)),
        exit = fadeOut(tween(600))
    ) {
        val phase by rememberInfiniteTransition(label = "scene3d").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            // One full loop every 20 s. All motion is periodic in phase, so the loop is seamless.
            animationSpec = infiniteRepeatable(tween(20_000, easing = LinearEasing)),
            label = "scene3dPhase"
        )
        val primary = MaterialTheme.colorScheme.primary
        val accent = PingGreen

        Canvas(Modifier.fillMaxSize()) {
            val t = phase
            val w = size.width
            val h = size.height
            val horizon = h * 0.6f
            val focal = w * 0.9f

            // ---- Perspective floor grid ----
            val scroll = (t * 5f * FLOOR_SPACING) % FLOOR_SPACING
            val stroke = Stroke(width = 1.dp.toPx())
            for (k in 0 until FLOOR_ROWS) {
                val z = FLOOR_SPACING + k * FLOOR_SPACING - scroll
                if (z < 8f) continue
                val y = horizon + focal * FLOOR_CAM_HEIGHT / z
                if (y > h) continue
                val fade = (1f - z / (FLOOR_SPACING * (FLOOR_ROWS + 1))).coerceIn(0f, 1f)
                drawLine(
                    color = primary.copy(alpha = 0.05f + 0.30f * fade),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = stroke.width
                )
            }
            for (i in -8..8) {
                val x3 = i * 150f
                val near = FLOOR_SPACING
                val far = FLOOR_SPACING * (FLOOR_ROWS + 1)
                drawLine(
                    color = primary.copy(alpha = 0.16f),
                    start = Offset(w / 2f + focal * x3 / near, horizon + focal * FLOOR_CAM_HEIGHT / near),
                    end = Offset(w / 2f + focal * x3 / far, horizon + focal * FLOOR_CAM_HEIGHT / far),
                    strokeWidth = stroke.width
                )
            }

            // ---- Rotating wireframe globe ----
            val cx = w / 2f
            val cy = h * 0.27f
            val radius = minOf(w, h) * 0.2f
            val ay = t * 2f * PI.toFloat()
            val ax = 0.35f * sin(t * 2f * PI.toFloat())

            val rotated = spherePoints.map { rotate(it, ay, ax) }

            for ((a, b) in sphereEdges) {
                val pa = rotated[a]
                val pb = rotated[b]
                val depth = ((pa[2] + pb[2]) / 2f + 1f) / 2f
                drawLine(
                    color = accent.copy(alpha = 0.08f + 0.25f * depth),
                    start = Offset(cx + pa[0] * radius, cy + pa[1] * radius),
                    end = Offset(cx + pb[0] * radius, cy + pb[1] * radius),
                    strokeWidth = 1.dp.toPx()
                )
            }
            for (p in rotated) {
                val depth = (p[2] + 1f) / 2f
                drawCircle(
                    color = accent.copy(alpha = 0.25f + 0.65f * depth),
                    radius = (1.2f + 2f * depth).dp.toPx(),
                    center = Offset(cx + p[0] * radius, cy + p[1] * radius)
                )
            }

            // Tilted orbit ring around the globe
            val ring = Path()
            for (i in 0..72) {
                val angle = i / 72f * 2f * PI.toFloat()
                val p = rotate(
                    floatArrayOf(cos(angle) * 1.35f, 0f, sin(angle) * 1.35f),
                    ay * 0.5f,
                    ax + 0.5f
                )
                val point = Offset(cx + p[0] * radius, cy + p[1] * radius)
                if (i == 0) ring.moveTo(point.x, point.y) else ring.lineTo(point.x, point.y)
            }
            drawPath(path = ring, color = primary.copy(alpha = 0.3f), style = stroke)
        }
    }
}

/** Rotates a point around the Y axis by [ay], then around the X axis by [ax]. */
private fun rotate(p: FloatArray, ay: Float, ax: Float): FloatArray {
    val cyAng = cos(ay)
    val syAng = sin(ay)
    val x1 = p[0] * cyAng + p[2] * syAng
    val z1 = -p[0] * syAng + p[2] * cyAng
    val cxAng = cos(ax)
    val sxAng = sin(ax)
    val y2 = p[1] * cxAng - z1 * sxAng
    val z2 = p[1] * sxAng + z1 * cxAng
    return floatArrayOf(x1, y2, z2)
}
