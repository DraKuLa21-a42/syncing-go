package io.github.drakula21a42.syncthing.ui

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Screen
import io.github.drakula21a42.syncthing.Settings

@Composable
fun App(model: AppViewModel) {
    val settings = Settings.of(LocalContext.current)
    val onboarded by settings.onboarded.flow.collectAsStateWithLifecycle()
    // Хто вже надав доступ у попередній версії, тому знайомство не потрібне.
    LaunchedEffect(Unit) {
        if (!settings.onboarded.flow.value && Environment.isExternalStorageManager()) settings.onboarded.set(true)
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (onboarded) Main(model) else WelcomeScreen()
    }
}

@Composable
private fun Main(model: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { model.messages.collect { snackbar.showSnackbar(it) } }
    val screen = model.stack.last()
    BackHandler(enabled = screen != Screen.Folders) { model.back() }

    Box {
        key(screen) {
            when (screen) {
                Screen.Folders, Screen.Devices, Screen.Preferences -> Tabs(model, screen)
                is Screen.FolderDetails -> FolderDetailsScreen(model, screen.id)
                Screen.AddMessengers -> AddMessengersScreen(model)
                is Screen.PickPath -> PickPathScreen(model, screen.draft)
                is Screen.NewFolder -> NewFolderScreen(model, screen.draft)
                is Screen.DeviceDetails -> DeviceDetailsScreen(model, screen.id)
                is Screen.NewDevice -> NewDeviceScreen(model, screen)
                Screen.MyCode -> MyCodeScreen(model)
                Screen.Journal -> JournalScreen(model)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Tabs(model: AppViewModel, current: Screen) {
    val data = model.snapshot
    var adding by remember { mutableStateOf(false) }
    val title = when (current) {
        Screen.Devices -> "Пристрої"
        Screen.Preferences -> "Налаштування"
        else -> "Syncing Go"
    }
    // Поки список порожній, цю саму дію пропонує сам екран.
    val action: Pair<String, () -> Unit>? = when {
        current == Screen.Folders && data != null && data.folders.isNotEmpty() -> "Додати папку" to { adding = true }
        current == Screen.Devices && data != null && data.devices.isNotEmpty() ->
            "Додати пристрій" to { model.open(Screen.NewDevice()) }
        else -> null
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(title) }) },
        floatingActionButton = {
            if (action != null) {
                ExtendedFloatingActionButton(
                    text = { Text(action.first) },
                    icon = { Icon(painterResource(R.drawable.ic_add), null) },
                    onClick = action.second,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Tab(current == Screen.Folders, "Папки", R.drawable.ic_folder, data?.pendingFolders?.size ?: 0) {
                    model.openTab(Screen.Folders)
                }
                Tab(current == Screen.Devices, "Пристрої", R.drawable.ic_devices, data?.pendingDevices?.size ?: 0) {
                    model.openTab(Screen.Devices)
                }
                Tab(current == Screen.Preferences, "Налаштування", R.drawable.ic_settings, 0) {
                    model.openTab(Screen.Preferences)
                }
            }
        },
    ) { padding ->
        ScrollColumn(padding, bottomSpace = if (action != null) 96 else 32) {
            when (current) {
                Screen.Devices -> DevicesTab(model)
                Screen.Preferences -> PreferencesTab(model)
                else -> FoldersTab(model, onAdd = { adding = true })
            }
        }
    }
    if (adding) AddFolderSheet(model) { adding = false }
}

@Composable
private fun RowScope.Tab(selected: Boolean, label: String, @DrawableRes icon: Int, badge: Int, onClick: () -> Unit) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        icon = {
            BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) { Icon(painterResource(icon), null) }
        },
    )
}
