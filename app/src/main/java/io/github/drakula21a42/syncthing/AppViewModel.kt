package io.github.drakula21a42.syncthing

import android.app.Application
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DeviceView(val device: Device, val connection: Connection?, val lastSeen: Instant?)

data class Snapshot(
    val me: Device,
    val folders: List<FolderSummary>,
    val devices: List<DeviceView>,
    val pendingDevices: List<PendingDevice>,
    val pendingFolders: List<PendingFolder>,
)

/** Чернетка папки, поки користувач її додає. */
data class FolderDraft(
    val id: String = newFolderId(),
    val label: String = "",
    val path: String = "",
    val type: FolderType = FolderType.SEND_RECEIVE,
    val deviceIds: Set<String> = emptySet(),
    val ignores: List<String> = emptyList(),
)

sealed interface Screen {
    data object Folders : Screen
    data object Devices : Screen
    data object Preferences : Screen
    data class FolderDetails(val id: String) : Screen
    data object AddMessengers : Screen
    data class PickPath(val draft: FolderDraft) : Screen
    data class NewFolder(val draft: FolderDraft) : Screen
    data class DeviceDetails(val id: String) : Screen
    data class NewDevice(val id: String = "", val name: String = "") : Screen
    data object MyCode : Screen
    data object Journal : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val api = Core.api(app)

    var snapshot by mutableStateOf<Snapshot?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    val stack = mutableStateListOf<Screen>(Screen.Folders)
    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    fun open(screen: Screen) {
        stack.add(screen)
    }

    fun openTab(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex) else openTab(Screen.Folders)
    }

    /** Працює, лише доки екран видно. */
    suspend fun poll() {
        while (true) {
            refresh()
            delay(2_000)
        }
    }

    private suspend fun refresh() {
        val state = Core.state.value
        if (state !is CoreState.Running) {
            snapshot = null
            return
        }
        withContext(Dispatchers.IO) { runCatching { load(state.myId) } }
            .onSuccess { snapshot = it }
            .onFailure { Log.w(Core.TAG, "не вдалося прочитати стан", it) }
    }

    private fun load(myId: String): Snapshot {
        val (mine, others) = api.devices().partition { it.id == myId }
        val connections = api.connections()
        val seen = api.lastSeen()
        val folders = api.folders().map { folder ->
            val status = if (folder.paused) null else runCatching { api.folderStatus(folder.id) }.getOrNull()
            val remotes = others.filter { it.id in folder.deviceIds }.map { device ->
                val connected = connections[device.id]?.connected == true
                val completion = if (folder.paused || !connected) {
                    null
                } else {
                    runCatching { api.completion(folder.id, device.id) }.getOrNull()
                }
                Remote(device, connected, completion)
            }
            summarize(folder, status, remotes)
        }
        return Snapshot(
            me = mine.first(),
            folders = folders.sortedBy { it.folder.label.lowercase() },
            devices = others.map { DeviceView(it, connections[it.id], seen[it.id]) }
                .sortedBy { it.device.name.lowercase() },
            pendingDevices = api.pendingDevices(),
            pendingFolders = api.pendingFolders(),
        )
    }

    /** Виконує дію в ядрі, показує помилку, якщо вона сталася, і одразу оновлює екран. */
    fun act(onDone: () -> Unit = {}, block: suspend CoreApi.() -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { api.block() } }
            result.onSuccess {
                refresh()
                onDone()
            }.onFailure {
                Log.w(Core.TAG, "дія не вдалася", it)
                messageChannel.send(it.message ?: "Не вдалося виконати дію")
            }
            busy = false
        }
    }

    /** Живе довше за екран, тому перехід на іншу вкладку не обриває завантаження. */
    fun update(release: Release) {
        viewModelScope.launch { Updater.install(getApplication(), release) }
    }

    suspend fun <T> read(block: CoreApi.() -> T): T? =
        withContext(Dispatchers.IO) { runCatching { api.block() }.getOrNull() }

    fun say(text: String) {
        messageChannel.trySend(text)
    }
}

fun newFolderId(): String {
    val alphabet = "abcdefghijkmnopqrstuvwxyz23456789"
    fun part() = (1..5).map { alphabet[Random.nextInt(alphabet.length)] }.joinToString("")
    return "${part()}-${part()}"
}
