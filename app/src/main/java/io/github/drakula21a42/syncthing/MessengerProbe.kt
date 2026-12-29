package io.github.drakula21a42.syncthing

import android.os.Environment
import java.io.File

/**
 * Перевіряє, які папки месенджерів справді видно на цьому телефоні.
 * Нічого не змінює і не збирає назв файлів: лише шляхи папок та кількість.
 */
object MessengerProbe {

    data class Folder(val path: String, val files: Int, val truncated: Boolean, val coreSees: Boolean?)
    data class Result(val messenger: String, val folders: List<Folder>)

    private const val MAX_FILES = 20_000

    private val messengers = mapOf("WhatsApp" to "whatsapp", "Telegram" to "telegram", "Viber" to "viber")

    // Місця, де месенджери створюють папки: корінь, галерея, завантаження та Android/media.
    private val parents = listOf(
        "", "Android/media", "Pictures", "Movies", "DCIM", "Download", "Documents", "Music",
    )

    fun run(api: CoreApi?): List<Result> {
        val root = Environment.getExternalStorageDirectory()
        val candidates = parents
            .flatMap { File(root, it).listFiles().orEmpty().toList() }
            .filter { it.isDirectory }
            .distinctBy { it.path }
        return messengers.map { (name, key) ->
            val folders = candidates
                .filter { it.name.contains(key, ignoreCase = true) }
                .map { inspect(it, root, api) }
                .sortedByDescending { it.files }
            Result(name, folders)
        }
    }

    private fun inspect(dir: File, root: File, api: CoreApi?): Folder {
        val files = dir.walkTopDown().filter { it.isFile && it.name != ".nomedia" }.take(MAX_FILES + 1).count()
        val ownCount = dir.listFiles().orEmpty().count { it.isDirectory && !it.name.startsWith(".") }
        val coreSees = api?.let { runCatching { it.subfolders(dir) >= ownCount }.getOrDefault(false) }
        return Folder(
            path = dir.relativeTo(root).path,
            files = files.coerceAtMost(MAX_FILES),
            truncated = files > MAX_FILES,
            coreSees = coreSees,
        )
    }

    fun report(results: List<Result>): String = results.joinToString("\n") { result ->
        val body = result.folders.joinToString("\n") {
            val core = when (it.coreSees) { true -> "так"; false -> "ні"; null -> "не перевірено" }
            "  ${it.path}: файлів ${it.files}${if (it.truncated) "+" else ""}, ядро бачить: $core"
        }
        "${result.messenger}:\n" + body.ifEmpty { "  папок не знайдено" }
    }
}
