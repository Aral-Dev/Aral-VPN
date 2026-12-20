package com.aral.vpn.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Projects and draws the simplified coastlines on the visible half of the globe.
 *
 * [linePath], [fillPath] and [scratch] are reused between frames so a 60 fps
 * spin does not allocate hundreds of paths per second.
 */
internal fun DrawScope.drawContinents(
    center: Offset,
    radius: Float,
    yaw: Float,
    pitch: Float,
    palette: GlobePalette,
    scratch: FloatArray,
    linePath: Path,
    fillPath: Path
) {
    val cw = cos(yaw)
    val sw = sin(yaw)
    val cp = cos(pitch)
    val sp = sin(pitch)
    linePath.reset()
    fillPath.reset()

    for (ring in WORLD_COASTLINES) {
        val n = ring.size / 3
        if (n < 2) continue
        for (i in 0 until n) {
            val x0 = ring[i * 3]
            val y0 = ring[i * 3 + 1]
            val z0 = ring[i * 3 + 2]
            val x1 = x0 * cw + z0 * sw
            val z1 = -x0 * sw + z0 * cw
            val y2 = y0 * cp - z1 * sp
            val z2 = y0 * sp + z1 * cp
            scratch[i * 3] = center.x + x1 * radius
            scratch[i * 3 + 1] = center.y - y2 * radius
            scratch[i * 3 + 2] = z2
        }

        var hidden = -1
        for (i in 0 until n) {
            if (scratch[i * 3 + 2] <= 0f) {
                hidden = i
                break
            }
        }

        if (hidden < 0) {
            // Whole ring is on the visible side: fill it and trace its outline.
            fillPath.moveTo(scratch[0], scratch[1])
            for (k in 1 until n) fillPath.lineTo(scratch[k * 3], scratch[k * 3 + 1])
            fillPath.close()
            for (i in 0 until n) {
                val j = (i + 1) % n
                linePath.moveTo(scratch[i * 3], scratch[i * 3 + 1])
                linePath.lineTo(scratch[j * 3], scratch[j * 3 + 1])
            }
            continue
        }

        // Partly visible ring: draw only the visible runs. The fill is skipped
        // on purpose — closing it with a straight chord across the sphere cut
        // ugly flat edges through continents at the limb.
        var i = hidden
        repeat(n) {
            val j = (i + 1) % n
            val ax = scratch[i * 3]
            val ay = scratch[i * 3 + 1]
            val az = scratch[i * 3 + 2]
            val bx = scratch[j * 3]
            val by = scratch[j * 3 + 1]
            val bz = scratch[j * 3 + 2]
            val av = az > 0f
            val bv = bz > 0f

            if (!av && bv) {
                val t = az / (az - bz)
                val cx = ax + (bx - ax) * t
                val cy = ay + (by - ay) * t
                linePath.moveTo(cx, cy)
                linePath.lineTo(bx, by)
            } else if (av && bv) {
                linePath.moveTo(ax, ay)
                linePath.lineTo(bx, by)
            } else if (av) {
                val t = az / (az - bz)
                val cx = ax + (bx - ax) * t
                val cy = ay + (by - ay) * t
                linePath.moveTo(ax, ay)
                linePath.lineTo(cx, cy)
            }
            i = j
        }
    }

    if (!fillPath.isEmpty) {
        drawPath(fillPath, color = palette.landFill)
    }
    drawPath(
        path = linePath,
        color = palette.coast,
        style = Stroke(
            width = 1.2.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
    )
}
