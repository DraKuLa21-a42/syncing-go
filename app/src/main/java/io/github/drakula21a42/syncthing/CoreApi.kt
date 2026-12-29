package io.github.drakula21a42.syncthing

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Клієнт REST API ядра.
 *
 * Ядро слухає Unix-сокет у приватній папці застосунку, а не порт на localhost,
 * тому інші програми на телефоні не мають до нього доступу. HTTP/1.0 обрано
 * навмисно: сервер закриває з'єднання після відповіді й не дробить тіло.
 */
class CoreApi(private val socketFile: File, private val apiKey: String) {

    data class Status(val deviceId: String, val uptimeSeconds: Long, val version: String)

    fun status(): Status {
        val status = JSONObject(request("GET", "/rest/system/status"))
        val version = JSONObject(request("GET", "/rest/system/version"))
        return Status(status.getString("myID"), status.optLong("uptime"), version.getString("version"))
    }

    /** Підпапки [dir] так, як їх бачить саме ядро. */
    fun subfolders(dir: File): Int {
        val query = URLEncoder.encode(dir.path + "/", "UTF-8")
        return JSONArray(request("GET", "/rest/system/browse?current=$query")).length()
    }

    fun shutdown() {
        request("POST", "/rest/system/shutdown")
    }

    private fun request(method: String, path: String): String {
        LocalSocket().use { socket ->
            socket.connect(LocalSocketAddress(socketFile.path, LocalSocketAddress.Namespace.FILESYSTEM))
            socket.soTimeout = 10_000
            val head = "$method $path HTTP/1.0\r\nHost: localhost\r\nX-API-Key: $apiKey\r\nContent-Length: 0\r\n\r\n"
            socket.outputStream.write(head.toByteArray())
            socket.outputStream.flush()

            val response = socket.inputStream.readBytes().toString(Charsets.UTF_8)
            val code = response.substringBefore("\r\n").split(' ').getOrNull(1)?.toIntOrNull()
                ?: throw IOException("Некоректна відповідь ядра")
            val body = response.substringAfter("\r\n\r\n", "")
            if (code !in 200..299) throw IOException("HTTP $code: ${body.trim().take(200)}")
            return body
        }
    }
}
