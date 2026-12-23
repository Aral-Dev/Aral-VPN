package com.aral.vpn.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

private const val TWO_PI = (2.0 * PI).toFloat()
/** One very slow, calm turn every 78 seconds. */
private const val AUTO_SPIN = TWO_PI / 78f
private const val MIN_PITCH = -0.30f
private const val MAX_PITCH = 0.62f

/** Rotation and drag state of the Home globe. */
@Stable
class GlobeState internal constructor() {
    internal var yaw by mutableFloatStateOf(0.32f)
    internal var pitch by mutableFloatStateOf(0.18f)
    internal var velocity by mutableFloatStateOf(0f)
    internal var dragging by mutableStateOf(false)
    /** Last drag or fling time; the slow spin stops after a while without use. */
    internal var lastTouchNanos by mutableLongStateOf(0L)

    internal fun beginDrag() {
        dragging = true
        velocity = 0f
        lastTouchNanos = System.nanoTime()
    }

    internal fun dragBy(dxPx: Float, dyPx: Float, radiusPx: Float) {
        if (radiusPx <= 0f) return
        yaw = wrapAngle(yaw + dxPx / radiusPx)
        pitch = (pitch + dyPx / radiusPx * 0.62f).coerceIn(MIN_PITCH, MAX_PITCH)
        lastTouchNanos = System.nanoTime()
    }

    internal fun endDrag(velocityXPxPerSec: Float, radiusPx: Float) {
        dragging = false
        lastTouchNanos = System.nanoTime()
        velocity = if (radiusPx > 0f) {
            (velocityXPxPerSec / radiusPx * 0.70f).coerceIn(-2.2f, 2.2f)
        } else 0f
    }
}

@Composable
fun rememberGlobeState(): GlobeState = remember { GlobeState() }

private fun wrapAngle(angle: Float): Float {
    var a = angle % TWO_PI
    if (a > PI) a -= TWO_PI
    if (a < -PI) a += TWO_PI
    return a
}

/**
 * Clean, slow globe behind the Home UI. Visible in both themes: a dark warm
 * sphere with soft gold coastlines at night, a light ivory sphere with warm
 * brown coastlines in day mode. Drag the globe to turn it; inertia settles
 * back into the slow automatic spin.
 */
@Composable
fun HomeGlobe(
    center: Offset?,
    radiusPx: Float,
    state: GlobeState,
    modifier: Modifier = Modifier,
    drawBackground: Boolean = true
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val palette = remember(dark) { globePalette(dark) }
    val scratch = remember { FloatArray(WORLD_COASTLINES.maxOf { it.size }) }
    val linePath = remember { Path() }
    val fillPath = remember { Path() }

    LaunchedEffect(state) {
        if (state.lastTouchNanos == 0L) state.lastTouchNanos = System.nanoTime()
        var last = 0L
        // Stop the ambient spin after 20 s without a drag; a new drag wakes it.
        val idleLimitNanos = 20_000_000_000L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    // Clamp long pauses (screen off, app in background) so the
                    // globe never jumps after the UI resumes.
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val active = state.dragging || state.velocity != 0f ||
                        now - state.lastTouchNanos < idleLimitNanos
                    if (!state.dragging && active) {
                        state.yaw = wrapAngle(state.yaw + (AUTO_SPIN + state.velocity) * dt)
                        state.velocity *= exp(-1.7f * dt)
                        if (abs(state.velocity) < 0.0015f) state.velocity = 0f
                    }
                }
                last = now
            }
        }
    }

    val fallback = Offset(0f, 0f)
    if (drawBackground) {
        // Static layer: it never reads the rotation state, so the full-screen
        // gradient is drawn once instead of every frame.
        Canvas(modifier.fillMaxSize()) {
            val c = center ?: Offset(size.width / 2f, size.height * 0.28f)
            val r = if (radiusPx > 0f) radiusPx else size.width * 0.39f
            drawGlobeBackground(c, r, palette)
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val c = center ?: (if (fallback == Offset.Zero) Offset(size.width / 2f, size.height * 0.28f) else fallback)
        val r = if (radiusPx > 0f) radiusPx else size.width * 0.39f
        drawGlobeSphere(c, r, palette)
        drawContinents(c, r, state.yaw, state.pitch, palette, scratch, linePath, fillPath)
        drawGlobeFinish(c, r, palette)
    }
}

/** Lets the user turn the globe by dragging inside its circle without blocking scroll or taps. */
@Composable
fun Modifier.globeDrag(state: GlobeState, center: Offset?, radiusPx: Float): Modifier {
    val slop = with(LocalDensity.current) { 10.dp.toPx() }
    return pointerInput(state, center, radiusPx, slop) {
        if (center == null || radiusPx <= 0f) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Ignore touches that did not start on the globe itself.
            if ((down.position - center).getDistance() > radiusPx * 1.02f) {
                return@awaitEachGesture
            }
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var axis = 0
            var totalX = 0f
            var totalY = 0f
            var dragging = false
            var pressed = true
            try {
                while (pressed) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        pressed = false
                        if (dragging) {
                            state.endDrag(tracker.calculateVelocity().x, radiusPx)
                            dragging = false
                        }
                    } else {
                        val dx = change.positionChange().x
                        val dy = change.positionChange().y
                        tracker.addPosition(change.uptimeMillis, change.position)
                        totalX += dx
                        totalY += dy
                        if (axis == 0 && hypot(totalX, totalY) > slop) {
                            // Horizontal wins only when the drag is clearly sideways;
                            // vertical drags stay with the list underneath.
                            axis = if (abs(totalX) > abs(totalY) * 1.25f) 1 else 2
                            if (axis == 1) {
                                state.beginDrag()
                                dragging = true
                            }
                        }
                        if (axis == 1) state.dragBy(dx, dy, radiusPx)
                    }
                }
            } finally {
                if (dragging) state.endDrag(0f, radiusPx)
            }
        }
    }
}
