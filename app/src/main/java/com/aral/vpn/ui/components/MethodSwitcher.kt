package com.aral.vpn.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.aral.vpn.R
import com.aral.vpn.ui.AppMethod

/** The icon of one method: the ARAL logo, or a tinted glyph for the others. */
@Composable
private fun MethodLogo(method: AppMethod, size: Int) {
    when (method) {
        AppMethod.ARAL -> Image(
            painter = painterResource(id = R.drawable.aral_logo),
            contentDescription = stringResource(method.titleRes),
            modifier = Modifier
                .size(size.dp)
                .clip(RoundedCornerShape((size / 4).dp))
        )
        AppMethod.FOX -> Icon(
            imageVector = Icons.Filled.Public,
            contentDescription = stringResource(method.titleRes),
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(size.dp)
        )
    }
}

/**
 * Soft glass dropdown that replaces the old two-option switch. Shows the
 * active method and opens a rounded, animated card to jump to any method.
 */
@Composable
fun MethodSwitcher(
    current: AppMethod,
    onSelect: (AppMethod) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var open by remember { mutableStateOf(false) }
    val yOffset = with(LocalDensity.current) { 40.dp.roundToPx() }

    Box(modifier = modifier) {
        Surface(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                open = true
            },
            shape = RoundedCornerShape(50),
            color = scheme.surfaceVariant.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, scheme.outline.copy(alpha = 0.5f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier.height(40.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 8.dp, end = 6.dp)
            ) {
                MethodLogo(current, 20)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(current.titleRes),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.onSurface,
                    maxLines = 1
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Filled.ExpandMore,
                    contentDescription = stringResource(R.string.method_switch),
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(if (open) 180f else 0f)
                )
            }
        }

        if (open) {
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, yOffset),
                properties = PopupProperties(focusable = true),
                onDismissRequest = { open = false }
            ) {
                MethodMenu(
                    current = current,
                    onDismiss = { open = false },
                    onPick = { picked ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSelect(picked)
                    }
                )
            }
        }
    }
}

@Composable
private fun MethodMenu(
    current: AppMethod,
    onDismiss: () -> Unit,
    onPick: (AppMethod) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    // Close the popup only after the exit animation has finished.
    LaunchedEffect(visible.currentState, visible.targetState) {
        if (!visible.currentState && !visible.targetState) onDismiss()
    }

    AnimatedVisibility(
        visibleState = visible,
        enter = fadeIn(tween(160)) + scaleIn(
            animationSpec = tween(190),
            initialScale = 0.88f,
            transformOrigin = TransformOrigin(1f, 0f)
        ),
        exit = fadeOut(tween(120)) + scaleOut(
            animationSpec = tween(140),
            targetScale = 0.93f,
            transformOrigin = TransformOrigin(1f, 0f)
        )
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outline),
            shadowElevation = 10.dp,
            tonalElevation = 2.dp,
            modifier = Modifier.width(248.dp)
        ) {
            Column(
                modifier = Modifier.padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.method_switch),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 4.dp)
                )
                AppMethod.values().forEach { method ->
                    val selected = method == current
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable {
                                if (!selected) onPick(method)
                                visible.targetState = false
                            }
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(scheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            MethodLogo(method, 22)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = stringResource(method.titleRes),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) scheme.primary else scheme.onSurface,
                                maxLines = 1
                            )
                            Text(
                                text = stringResource(method.subtitleRes),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
