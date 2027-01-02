package io.github.drakula21a42.syncthing

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import org.json.JSONArray
import org.json.JSONObject

enum class FolderType(val api: String) {
    SEND_RECEIVE("sendreceive"), SEND_ONLY("sendonly"), RECEIVE_ONLY("receiveonly");

    companion object {
        fun of(api: String) = entries.firstOrNull { it.api == api } ?: SEND_RECEIVE
    }
}

data class Folder(
    val id: String,
    val label: String,
    val path: String,
    val type: FolderType,
    val paused: Boolean,
    val deviceIds: List<String>,
)

data class FolderStatus(
    val state: String,
    val globalFiles: Int,
    val globalBytes: Long,
    val localFiles: Int,
    val localBytes: Long,
    val needItems: Int,
    val needBytes: Long,
    val fileErrors: Int,
    val localChanges: Int,
    val error: String,
)

data class Completion(val percent: Double, val needItems: Int, val needBytes: Long, val remoteState: String)

data class Device(val id: String, val name: String, val addresses: List<String>, val paused: Boolean)

data class Connection(val connected: Boolean, val address: String, val viaRelay: Boolean)

data class PendingDevice(val id: String, val name: String, val address: String)

data class PendingFolder(val id: String, val label: String, val deviceId: String)

/**
 * Клієнт REST API ядра.
 *
 * Ядро слухає Unix-сокет у приватній папці застосунку, а не порт на localhost,
 * тому інші програми на телефоні не мають до нього доступу. HTTP/1.0 обрано
 * навмисно: сервер закриває з'єднання після відповіді й не дробить тіло.
 */
class CoreApi(private val socketFile: File, private val apiKey: String) {

    // Система

    fun myId(): String = get("/rest/system/status").getString("myID")

    fun version(): String = get("/rest/system/version").getString("version")

    fun shutdown() {
        request("POST", "/rest/system/shutdown")
    }

    /** Ядро кидає з'єднання через стару мережу й одразу шукає пристрої в новій. */
    fun networkChanged() {
        request("POST", "/rest/system/network-changed")
    }

    fun urAccepted(): Int = get("/rest/config/options").optInt("urAccepted")

    fun disableReporting() {
        val options = JSONObject().put("urAccepted", -1).put("crashReportingEnabled", false)
        request("PATCH", "/rest/config/options", options)
    }

    // Папки

    fun folders(): List<Folder> = getArray("/rest/config/folders").objects().map {
        val id = it.getString("id")
        Folder(
            id = id,
            label = it.optString("label").ifBlank { id },
            path = it.getString("path"),
            type = FolderType.of(it.optString("type")),
            paused = it.optBoolean("paused"),
            deviceIds = it.getJSONArray("devices").objects().map { device -> device.getString("deviceID") },
        )
    }

    fun folderStatus(id: String): FolderStatus {
        val json = get("/rest/db/status?folder=${enc(id)}")
        return FolderStatus(
            state = json.optString("state"),
            globalFiles = json.optInt("globalFiles"),
            globalBytes = json.optLong("globalBytes"),
            localFiles = json.optInt("localFiles"),
            localBytes = json.optLong("localBytes"),
            needItems = json.optInt("needTotalItems"),
            needBytes = json.optLong("needBytes"),
            fileErrors = json.optInt("errors"),
            localChanges = json.optInt("receiveOnlyTotalItems"),
            error = json.optString("error").ifBlank { json.optString("invalid") },
        )
    }

    fun completion(folderId: String, deviceId: String): Completion {
        val json = get("/rest/db/completion?folder=${enc(folderId)}&device=${enc(deviceId)}")
        return Completion(
            percent = json.optDouble("completion", 0.0),
            needItems = json.optInt("needItems") + json.optInt("needDeletes"),
            needBytes = json.optLong("needBytes"),
            remoteState = json.optString("remoteState"),
        )
    }

    /** Папка вмикається лише після запису винятків, щоб зайве не встигло потрапити в індекс. */
    fun addFolder(id: String, label: String, path: String, type: FolderType, deviceIds: Collection<String>, ignores: List<String>) {
        val folder = JSONObject()
            .put("id", id)
            .put("label", label)
            .put("path", path)
            .put("type", type.api)
            .put("ignorePerms", true)
            .put("paused", true)
            .put("devices", deviceArray(deviceIds))
        request("PUT", "/rest/config/folders/${enc(id)}", folder)
        if (ignores.isNotEmpty()) setIgnores(id, ignores)
        setFolderPaused(id, false)
    }

    fun setFolderPaused(id: String, paused: Boolean) = patchFolder(id, JSONObject().put("paused", paused))

    fun setFolderType(id: String, type: FolderType) = patchFolder(id, JSONObject().put("type", type.api))

    fun setFolderLabel(id: String, label: String) = patchFolder(id, JSONObject().put("label", label))

    fun shareFolder(id: String, deviceId: String, share: Boolean) {
        // Беремо поточний список з ядра, щоб не загубити параметри інших пристроїв.
        val current = get("/rest/config/folders/${enc(id)}").getJSONArray("devices").objects()
            .filter { it.getString("deviceID") != deviceId }
        val updated = JSONArray(current)
        if (share) updated.put(JSONObject().put("deviceID", deviceId))
        patchFolder(id, JSONObject().put("devices", updated))
    }

    fun removeFolder(id: String) {
        request("DELETE", "/rest/config/folders/${enc(id)}")
    }

    fun rescan(id: String) {
        request("POST", "/rest/db/scan?folder=${enc(id)}")
    }

    /** Для «лише надсилання»: повернути на інших пристроях стан, як на телефоні. */
    fun overrideRemote(id: String) {
        request("POST", "/rest/db/override?folder=${enc(id)}")
    }

    /** Для «лише отримання»: скасувати зміни, зроблені на телефоні. */
    fun revertLocal(id: String) {
        request("POST", "/rest/db/revert?folder=${enc(id)}")
    }

    fun ignores(id: String): List<String> = get("/rest/db/ignores?folder=${enc(id)}").strings("ignore")

    fun setIgnores(id: String, lines: List<String>) {
        request("POST", "/rest/db/ignores?folder=${enc(id)}", JSONObject().put("ignore", JSONArray(lines)))
    }

    fun folderErrors(id: String): List<String> =
        get("/rest/folder/errors?folder=${enc(id)}&perpage=50").optJSONArray("errors")?.objects().orEmpty()
            .map { "${it.optString("path")}: ${it.optString("error")}" }

    fun pendingFolders(): List<PendingFolder> {
        val json = get("/rest/cluster/pending/folders")
        return json.keys().asSequence().flatMap { id ->
            val offers = json.getJSONObject(id).getJSONObject("offeredBy")
            offers.keys().asSequence().map { device ->
                PendingFolder(id, offers.getJSONObject(device).optString("label").ifBlank { id }, device)
            }
        }.toList()
    }

    fun dismissPendingFolder(folder: PendingFolder) {
        request("DELETE", "/rest/cluster/pending/folders?folder=${enc(folder.id)}&device=${enc(folder.deviceId)}")
    }

    // Пристрої

    fun devices(): List<Device> = getArray("/rest/config/devices").objects().map {
        val id = it.getString("deviceID")
        Device(id, it.optString("name").ifBlank { id.take(7) }, it.strings("addresses"), it.optBoolean("paused"))
    }

    fun connections(): Map<String, Connection> {
        val json = get("/rest/system/connections").getJSONObject("connections")
        return json.keys().asSequence().associateWith { id ->
            val item = json.getJSONObject(id)
            Connection(item.optBoolean("connected"), item.optString("address"), item.optString("type").startsWith("relay"))
        }
    }

    /** Скільки байтів ядро передало в обидва боки від запуску. */
    fun traffic(): Long {
        val total = get("/rest/system/connections").getJSONObject("total")
        return total.optLong("inBytesTotal") + total.optLong("outBytesTotal")
    }

    fun lastSeen(): Map<String, Instant> {
        val json = get("/rest/stats/device")
        return json.keys().asSequence().associateWith { id ->
            runCatching { java.time.OffsetDateTime.parse(json.getJSONObject(id).getString("lastSeen")).toInstant() }
                .getOrDefault(Instant.EPOCH)
        }
    }

    /** Повертає ID у канонічному вигляді або null, якщо він хибний. */
    fun normalizeDeviceId(raw: String): String? =
        get("/rest/svc/deviceid?id=${enc(raw)}").optString("id").ifBlank { null }

    fun addDevice(id: String, name: String, addresses: List<String>) {
        val device = JSONObject().put("deviceID", id).put("name", name)
            .put("addresses", JSONArray(addresses.ifEmpty { listOf("dynamic") }))
        request("PUT", "/rest/config/devices/${enc(id)}", device)
    }

    fun editDevice(id: String, name: String, addresses: List<String>) = patchDevice(
        id,
        JSONObject().put("name", name).put("addresses", JSONArray(addresses.ifEmpty { listOf("dynamic") })),
    )

    fun setDeviceName(id: String, name: String) = patchDevice(id, JSONObject().put("name", name))

    fun setDevicePaused(id: String, paused: Boolean) = patchDevice(id, JSONObject().put("paused", paused))

    fun removeDevice(id: String) {
        request("DELETE", "/rest/config/devices/${enc(id)}")
    }

    fun pendingDevices(): List<PendingDevice> {
        val json = get("/rest/cluster/pending/devices")
        return json.keys().asSequence().map { id ->
            val item = json.getJSONObject(id)
            PendingDevice(id, item.optString("name").ifBlank { id.take(7) }, item.optString("address"))
        }.toList()
    }

    fun dismissPendingDevice(id: String) {
        request("DELETE", "/rest/cluster/pending/devices?device=${enc(id)}")
    }

    // Транспорт

    private fun patchFolder(id: String, change: JSONObject) {
        request("PATCH", "/rest/config/folders/${enc(id)}", change)
    }

    private fun patchDevice(id: String, change: JSONObject) {
        request("PATCH", "/rest/config/devices/${enc(id)}", change)
    }

    private fun deviceArray(ids: Collection<String>) = JSONArray(ids.map { JSONObject().put("deviceID", it) })

    private fun get(path: String) = JSONObject(request("GET", path))

    private fun getArray(path: String) = JSONArray(request("GET", path))

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun request(method: String, path: String, json: JSONObject? = null): String {
        val payload = json?.toString()?.toByteArray() ?: ByteArray(0)
        LocalSocket().use { socket ->
            socket.connect(LocalSocketAddress(socketFile.path, LocalSocketAddress.Namespace.FILESYSTEM))
            socket.soTimeout = 30_000
            val head = "$method $path HTTP/1.0\r\nHost: localhost\r\nX-API-Key: $apiKey\r\n" +
                "Content-Type: application/json\r\nContent-Length: ${payload.size}\r\n\r\n"
            socket.outputStream.write(head.toByteArray() + payload)
            socket.outputStream.flush()

            val response = socket.inputStream.readBytes().toString(Charsets.UTF_8)
            val code = response.substringBefore("\r\n").split(' ').getOrNull(1)?.toIntOrNull()
                ?: throw IOException("Некоректна відповідь ядра")
            val body = response.substringAfter("\r\n\r\n", "")
            if (code !in 200..299) throw IOException(body.trim().take(200).ifEmpty { "Помилка ядра $code" })
            return body
        }
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.strings(key: String): List<String> =
        optJSONArray(key)?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty()
}
