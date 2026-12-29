package io.github.drakula21a42.syncthing.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Screen

@Composable
fun App(model: AppViewModel) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { model.messages.collect { snackbar.showSnackbar(it) } }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val screen = model.stack.last()
    BackHandler(enabled = screen != Screen.Folders) { model.back() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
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
            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp),
            )
        }
    }
}

@Composable
private fun Tabs(model: AppViewModel, current: Screen) {
    val data = model.snapshot
    Scaffold(
        bottomBar = {
            NavigationBar {
                val folderOffers = data?.pendingFolders?.size ?: 0
                val deviceOffers = data?.pendingDevices?.size ?: 0
                Tab(current == Screen.Folders, "Папки", folderOffers, { model.openTab(Screen.Folders) }) {
                    Icon(painterResource(R.drawable.ic_folder), null)
                }
                Tab(current == Screen.Devices, "Пристрої", deviceOffers, { model.openTab(Screen.Devices) }) {
                    Icon(painterResource(R.drawable.ic_devices), null)
                }
                Tab(current == Screen.Preferences, "Налаштування", 0, { model.openTab(Screen.Preferences) }) {
                    Icon(Icons.Filled.Settings, null)
                }
            }
        },
    ) { padding ->
        ScrollColumn(padding) {
            when (current) {
                Screen.Devices -> DevicesTab(model)
                Screen.Preferences -> PreferencesTab(model)
                else -> FoldersTab(model)
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Tab(
    selected: Boolean,
    label: String,
    badge: Int,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        icon = {
            BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) { icon() }
        },
    )
}
