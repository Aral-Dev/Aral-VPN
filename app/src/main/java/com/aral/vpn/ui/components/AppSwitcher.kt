package com.aral.vpn.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aral.vpn.R

/**
 * Small glass switch between the two apps inside ARAL: ARAL and FOX.
 * A translucent pill with a soft border and an animated highlight on the
 * active app. Tapping the other side switches at once.
 */
@Composable
fun AppSwitcher(
    foxActive: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(50)
    val scheme = MaterialTheme.colorScheme

    Surface(
        modifier = modifier,
        shape = shape,
        color = scheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.55f)),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(3.dp)
        ) {
            SwitchSide(
                selected = !foxActive,
                onClick = {
                    if (foxActive) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(false)
                    }
                }
            ) {
                Image(
                    painter = painterResource(id = R.drawable.aral_logo),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier
                        .size(18.dp)
                        .clip(RoundedCornerShape(5.dp))
                )
            }
            SwitchSide(
                selected = foxActive,
                onClick = {
                    if (!foxActive) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(true)
                    }
                }
            ) { tint ->
                Icon(
                    imageVector = Icons.Filled.Public,
                    contentDescription = stringResource(R.string.fox_title),
                    tint = tint,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun SwitchSide(
    selected: Boolean,
    onClick: () -> Unit,
    content: @Composable (Color) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        targetValue = if (selected) scheme.primary else Color.Transparent,
        animationSpec = tween(durationMillis = 220),
        label = "switcherBg"
    )
    val tint by animateColorAsState(
        targetValue = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 220),
        label = "switcherTint"
    )
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content(tint)
    }
}
