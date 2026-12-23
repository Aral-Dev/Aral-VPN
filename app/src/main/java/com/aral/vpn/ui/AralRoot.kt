package com.aral.vpn.ui

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aral.vpn.R
import com.aral.vpn.ui.components.GlassNavBar
import com.aral.vpn.ui.components.GlassNavItem
import com.aral.vpn.ui.screens.ConfigsScreen
import com.aral.vpn.ui.screens.FoxAppScreen
import com.aral.vpn.ui.screens.HomeScreen
import com.aral.vpn.ui.screens.SettingsScreen
import com.aral.vpn.ui.screens.UsageScreen
import com.aral.vpn.ui.theme.AralTheme
import com.aral.vpn.viewmodel.AralViewModel

/** Root scaffold: theme switch, 4 tabs and animated tab transitions. */
@Composable
fun AralRoot(viewModel: AralViewModel = viewModel()) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val activity = context as? ComponentActivity

    LaunchedEffect(settings.darkTheme) {
        activity?.enableEdgeToEdge(
            statusBarStyle = if (settings.darkTheme) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
            navigationBarStyle = if (settings.darkTheme) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
        )
    }

    AralTheme(darkTheme = settings.darkTheme) {
        var selectedTab by rememberSaveable { mutableIntStateOf(0) }
        var methodName by rememberSaveable { mutableStateOf(AppMethod.ARAL.name) }
        val method = remember(methodName) {
            AppMethod.values().firstOrNull { it.name == methodName } ?: AppMethod.ARAL
        }
        val showFox = method == AppMethod.FOX
        val snackbarHostState = remember { SnackbarHostState() }
        val message by viewModel.message.collectAsState()

        LaunchedEffect(message, showFox) {
            if (showFox) return@LaunchedEffect
            message?.let {
                val undo = viewModel.undoAvailable.value
                val result = snackbarHostState.showSnackbar(
                    message = it,
                    actionLabel = if (undo) context.getString(R.string.undo) else null,
                    duration = SnackbarDuration.Short
                )
                if (undo && result == SnackbarResult.ActionPerformed) {
                    viewModel.undoDelete()
                }
                viewModel.consumeMessage()
            }
        }

        Crossfade(
            targetState = showFox,
            animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
            label = "apps"
        ) { fox ->
            if (fox) {
                // FOX: the Firefox VPN as a second app inside ARAL.
                FoxAppScreen(
                    viewModel = viewModel,
                    onSelectMethod = { next ->
                        methodName = next.name
                        // ARAL and FOX keep their own selected server.
                        if (next == AppMethod.ARAL) viewModel.restoreArlSelection()
                    }
                )
            } else {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = { AralBottomBar(selectedTab) { selectedTab = it } }
                ) { padding ->
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            val forward = targetState > initialState
                            val enter = tween<Float>(durationMillis = 300, easing = FastOutSlowInEasing)
                            val exit = tween<Float>(durationMillis = 210, easing = FastOutSlowInEasing)
                            val slideIn = tween<IntOffset>(durationMillis = 320, easing = FastOutSlowInEasing)
                            val slideOut = tween<IntOffset>(durationMillis = 250, easing = FastOutSlowInEasing)
                            (fadeIn(enter) + slideInHorizontally(slideIn) { width ->
                                if (forward) width / 14 else -width / 14
                            }) togetherWith
                                (fadeOut(exit) + slideOutHorizontally(slideOut) { width ->
                                    if (forward) -width / 16 else width / 16
                                })
                        },
                        label = "tabs"
                    ) { tab ->
                        val modifier = Modifier.padding(padding)
                        val selectMethod = { next: AppMethod -> methodName = next.name }
                        when (tab) {
                            0 -> HomeScreen(viewModel, modifier, onSelectMethod = selectMethod)
                            1 -> ConfigsScreen(viewModel, modifier, onSelectMethod = selectMethod)
                            2 -> UsageScreen(viewModel, modifier, onSelectMethod = selectMethod)
                            else -> SettingsScreen(viewModel, modifier, onSelectMethod = selectMethod)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AralBottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf(
        GlassNavItem(stringResource(R.string.tab_home), Icons.Filled.Home),
        GlassNavItem(stringResource(R.string.tab_servers), Icons.Filled.Dns),
        GlassNavItem(stringResource(R.string.tab_usage), Icons.Filled.Insights),
        GlassNavItem(stringResource(R.string.tab_settings), Icons.Filled.Settings)
    )
    GlassNavBar(items = tabs, selected = selected, onSelect = onSelect)
}
