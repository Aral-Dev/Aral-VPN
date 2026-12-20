package com.aral.vpn.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One tab in [GlassNavBar]. */
data class GlassNavItem(val label: String, val icon: ImageVector)

/**
 * Floating bottom bar shared by ARAL and FOX: a softly rounded frosted pill
 * that sits a few dp above the system navigation bar. A blurred translucent
 * halo replaces the old dark shadow rim, and a warm tinted capsule sits behind
 * the active tab.
 */
@Composable
fun GlassNavBar(
    items: List<GlassNavItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val haptic = LocalHapticFeedback.current
    val barShape = RoundedCornerShape(30.dp)

    val glassTop = if (isDark) scheme.surface.copy(alpha = 0.82f)
    else Color.White.copy(alpha = 0.78f)
    val glassBottom = if (isDark) scheme.surface.copy(alpha = 0.72f)
    else scheme.surface.copy(alpha = 0.70f)
    val rimColor = if (isDark) Color.White.copy(alpha = 0.14f)
    else Color.White.copy(alpha = 0.80f)
    val haloColor = if (isDark) scheme.surface.copy(alpha = 0.55f)
    else Color.White.copy(alpha = 0.55f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 8.dp)
    ) {
        // Blurred frosted halo behind the bar: soft and wide instead of a
        // hard black frame or a heavy shadow.
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .blur(26.dp, BlurredEdgeTreatment.Unbounded)
                .clip(barShape)
                .background(
                    Brush.verticalGradient(
                        listOf(haloColor, haloColor.copy(alpha = haloColor.alpha * 0.55f))
                    )
                )
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(barShape),
            shape = barShape,
            color = Color.Transparent,
            border = BorderStroke(1.dp, rimColor),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(glassTop, glassBottom)
                        )
                    )
                    .padding(6.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEachIndexed { index, item ->
                        val active = index == selected
                        val pillColor = if (isDark) scheme.primary else Color(0xFF916947)
                        val bg by animateColorAsState(
                            targetValue = if (active) pillColor.copy(alpha = if (isDark) 0.20f else 0.16f) else Color.Transparent,
                            animationSpec = tween(durationMillis = 240),
                            label = "navBg"
                        )
                        val fg by animateColorAsState(
                            targetValue = if (active) scheme.primary else scheme.onSurfaceVariant,
                            animationSpec = tween(durationMillis = 240),
                            label = "navFg"
                        )
                        val iconSize by animateDpAsState(
                            targetValue = if (active) 24.dp else 22.dp,
                            animationSpec = tween(durationMillis = 240),
                            label = "navIcon"
                        )
                        val interaction = remember { MutableInteractionSource() }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(54.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(bg)
                                .clickable(
                                    interactionSource = interaction,
                                    indication = LocalIndication.current,
                                    role = Role.Tab,
                                    onClick = {
                                        if (!active) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSelect(index)
                                        }
                                    }
                                )
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = fg,
                                modifier = Modifier.size(iconSize)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
