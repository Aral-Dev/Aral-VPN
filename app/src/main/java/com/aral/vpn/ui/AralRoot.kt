package com.aral.vpn.ui

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aral.vpn.R
import com.aral.vpn.ui.screens.ConfigsScreen
import com.aral.vpn.ui.screens.FoxAppScreen
import com.aral.vpn.ui.screens.HomeScreen
import com.aral.vpn.ui.screens.SettingsScreen
import com.aral.vpn.ui.screens.UsageScreen
import com.aral.vpn.ui.theme.AralTheme
import com.aral.vpn.viewmodel.AralViewModel

/** Root scaffold: theme switch, 4 tabs and crossfade transitions. */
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
        var showFox by rememberSaveable { mutableStateOf(false) }
        val snackbarHostState = remember { SnackbarHostState() }
        val message by viewModel.message.collectAsState()

        LaunchedEffect(message, showFox) {
            if (showFox) return@LaunchedEffect
            message?.let {
                snackbarHostState.showSnackbar(it)
                viewModel.consumeMessage()
            }
        }

        Crossfade(
            targetState = showFox,
            animationSpec = tween(durationMillis = 240),
            label = "apps"
        ) { fox ->
            if (fox) {
                // FOX: the Firefox VPN as a second app inside ARAL.
                FoxAppScreen(viewModel, onExit = { showFox = false })
            } else {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = { AralBottomBar(selectedTab) { selectedTab = it } }
                ) { padding ->
                    Crossfade(targetState = selectedTab, label = "tabs") { tab ->
                        val modifier = Modifier.padding(padding)
                        val openFox = { showFox = true }
                        when (tab) {
                            0 -> HomeScreen(viewModel, modifier, onOpenFox = openFox)
                            1 -> ConfigsScreen(viewModel, modifier, onOpenFox = openFox)
                            2 -> UsageScreen(viewModel, modifier, onOpenFox = openFox)
                            else -> SettingsScreen(viewModel, modifier, onOpenFox = openFox)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AralBottomBar(selected: Int, onSelect: (Int) -> Unit) {
    data class TabItem(val label: String, val icon: ImageVector)

    val tabs = listOf(
        TabItem(stringResource(R.string.tab_home), Icons.Filled.Home),
        TabItem(stringResource(R.string.tab_servers), Icons.Filled.Dns),
        TabItem(stringResource(R.string.tab_usage), Icons.Filled.Insights),
        TabItem(stringResource(R.string.tab_settings), Icons.Filled.Settings)
    )
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        tabs.forEachIndexed { index, item ->
            NavigationBarItem(
                selected = selected == index,
                onClick = { onSelect(index) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                icon = {
                    Icon(
                        item.icon,
                        contentDescription = item.label,
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
        }
    }
}
