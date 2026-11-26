package dev.glo.companion.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.glo.companion.R
import dev.glo.companion.data.RouterSettings
import dev.glo.companion.data.ThemeChoice
import dev.glo.companion.ui.theme.ZltTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val viewModel: RouterViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            ZltTheme(choice = settings?.theme ?: ThemeChoice.SYSTEM) {
                AppRoot(viewModel, settings)
            }
        }
    }
}

/** The four sections, matching the web dashboard's tabs. */
enum class Tab(val label: Int, val icon: ImageVector) {
    SIGNAL(R.string.tab_signal, Icons.Outlined.SignalCellularAlt),
    MESSAGES(R.string.tab_messages, Icons.AutoMirrored.Outlined.Message),
    USSD(R.string.tab_ussd, Icons.Outlined.Dialpad),
    SPEED(R.string.tab_speed, Icons.Outlined.NetworkCheck),
}

@Composable
private fun AppRoot(viewModel: RouterViewModel, settings: RouterSettings?) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var settingsOpen by rememberSaveable { mutableStateOf(false) }

    val current = settings
    if (current == null) {
        // At most one frame, while DataStore reads from disk.
        Surface(Modifier.fillMaxSize()) {}
        return
    }

    if (settingsOpen || !current.isConfigured) {
        BackHandler(enabled = settingsOpen && current.isConfigured) { settingsOpen = false }
        SettingsScreen(
            settings = current,
            showPreferences = current.isConfigured,
            onSave = { host, username, password ->
                viewModel.saveSettings(host, username, password)
                settingsOpen = false
            },
            onPollSecondsChange = viewModel::setPollSeconds,
            onThemeChange = viewModel::setTheme,
            onBack = if (current.isConfigured) ({ settingsOpen = false }) else null,
            // Only during first setup: once there is a real router configured,
            // offering a fake one is just confusing.
            onTryDemo = if (!current.isConfigured) ({ viewModel.setDemoMode(true) }) else null,
        )
        return
    }

    // Polling is tied to the RESUMED state, so it stops the moment the app is
    // backgrounded and resumes on return. Nothing polls the router in the
    // background: this app has no service and no wakelock.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, current.pollSeconds, current.credentials(), current.demoMode) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                viewModel.refresh()
                delay(current.pollSeconds * 1_000L)
            }
        }
    }

    val messagesVm: MessagesViewModel = viewModel()
    val ussdVm: UssdViewModel = viewModel()
    val speedVm: SpeedViewModel = viewModel()
    val messages by messagesVm.state.collectAsStateWithLifecycle()

    // One inbox read once a session exists, only to put a number on the tab,
    // as the web dashboard does. Not repeated on a timer: the device is slow
    // enough that polling both makes them fight over it.
    val authed = state.status?.authed == true
    LaunchedEffect(authed) { if (authed) messagesVm.ensureLoaded() }

    var tab by rememberSaveable { mutableStateOf(Tab.SIGNAL) }
    BackHandler(enabled = tab != Tab.SIGNAL) { tab = Tab.SIGNAL }
    val snackbar = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            AppTopBar(
                state = state,
                host = current.host,
                demoMode = current.demoMode,
                onRefresh = {
                    viewModel.refresh()
                    if (tab == Tab.MESSAGES) messagesVm.refresh()
                },
                onOpenSettings = { settingsOpen = true },
            )
        },
        bottomBar = {
            AppBottomBar(selected = tab, unread = messages.unread) { item ->
                tab = item
                if (item == Tab.MESSAGES) messagesVm.ensureLoaded()
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
            // Persistent, not dismissable: sample readings must never be
            // mistaken for what the router is actually doing.
            if (current.demoMode) {
                DemoBanner(onExit = { viewModel.setDemoMode(false) })
            }
            state.error?.let { ErrorBanner(it, onDismiss = viewModel::dismissError) }

            // The reading this app exists to show stays on screen whichever
            // tool is open, as the web dashboard pins its meter above its tabs.
            AnimatedVisibility(visible = tab != Tab.SIGNAL) {
                SignalStrip(status = state.status, everLoaded = state.everLoaded)
            }

            when (tab) {
                Tab.SIGNAL -> SignalTab(
                    state = state,
                    onSelectMode = viewModel::setMode,
                    onSetData = viewModel::setDataEnabled,
                    onRefresh = viewModel::refresh,
                )
                Tab.MESSAGES -> MessagesTab(messagesVm, snackbar)
                Tab.USSD -> UssdTab(ussdVm)
                Tab.SPEED -> SpeedTab(speedVm, demoMode = current.demoMode)
            }
        }
    }
}

@Composable
fun AppBottomBar(selected: Tab, unread: Int, onSelect: (Tab) -> Unit) {
    NavigationBar {
        Tab.entries.forEach { item ->
            NavigationBarItem(
                selected = selected == item,
                onClick = { onSelect(item) },
                icon = {
                    BadgedBox(badge = {
                        if (item == Tab.MESSAGES && unread > 0) Badge { Text(unread.toString()) }
                    }) {
                        Icon(item.icon, contentDescription = null)
                    }
                },
                label = { Text(stringResource(item.label)) },
            )
        }
    }
}
