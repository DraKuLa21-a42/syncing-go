package io.github.drakula21a42.syncthing

import java.time.Instant

data class DeviceView(val device: Device, val connection: Connection?, val lastSeen: Instant?)

data class Snapshot(
    val me: Device,
    val folders: List<FolderSummary>,
    val devices: List<DeviceView>,
    val pendingDevices: List<PendingDevice>,
    val pendingFolders: List<PendingFolder>,
)

/** Повний стан папок і пристроїв: спільний для екрана та сповіщення. */
fun CoreApi.snapshot(myId: String): Snapshot {
    val (mine, others) = devices().partition { it.id == myId }
    val connections = connections()
    val seen = lastSeen()
    val folders = folders().map { folder ->
        val status = if (folder.paused) null else runCatching { folderStatus(folder.id) }.getOrNull()
        val remotes = others.filter { it.id in folder.deviceIds }.map { device ->
            val connected = connections[device.id]?.connected == true
            val completion = if (folder.paused || !connected) {
                null
            } else {
                runCatching { completion(folder.id, device.id) }.getOrNull()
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
        pendingDevices = pendingDevices(),
        pendingFolders = pendingFolders(),
    )
}
