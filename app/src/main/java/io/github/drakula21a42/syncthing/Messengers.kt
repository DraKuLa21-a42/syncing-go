package io.github.drakula21a42.syncthing

import android.os.Environment
import java.io.File

/** Папки месенджерів, які Android дозволяє читати з дозволом на всі файли. */
object Messengers {

    data class Candidate(
        val messenger: String,
        val label: String,
        val path: String,
        val files: Int,
        /** Папка, яку створив сам месенджер, а не схожа за назвою папка користувача. */
        val standard: Boolean,
    )

    /** Прихований вміст (чужі статуси, мініатюри, кошик) на сервері не потрібен. */
    val ignores = listOf("/.*", ".nomedia")

    private val names = mapOf("WhatsApp" to "whatsapp", "Telegram" to "telegram", "Viber" to "viber")

    private val parents = mapOf(
        "Android/media" to "медіа",
        "Pictures" to "фото",
        "Movies" to "відео",
        "Download" to "завантаження",
        "Documents" to "документи",
        "Music" to "аудіо",
        "DCIM" to "камера",
        "" to null,
    )

    fun find(): List<Candidate> {
        val root = Environment.getExternalStorageDirectory()
        return names.flatMap { (messenger, key) ->
            parents.flatMap { (parent, kind) ->
                File(root, parent).listFiles().orEmpty()
                    .filter { it.isDirectory && it.name.contains(key, ignoreCase = true) }
                    .map { dir ->
                        val media = mediaRoot(dir)
                        val name = if (dir.name == "com.whatsapp.w4b") "WhatsApp Business" else messenger
                        Candidate(
                            messenger = messenger,
                            label = if (kind == null) dir.name else "$name $kind",
                            path = media.path,
                            files = countVisible(media),
                            standard = kind != null,
                        )
                    }
            }
        }
    }

    /** У WhatsApp поруч із медіа лежать резервні копії чатів, тому беремо саме Media. */
    private fun mediaRoot(dir: File): File =
        dir.listFiles().orEmpty().map { File(it, "Media") }.firstOrNull { it.isDirectory } ?: dir

    private fun countVisible(dir: File): Int = dir.walkTopDown()
        .onEnter { it == dir || it.parentFile != dir || !it.name.startsWith(".") }
        .count { it.isFile && it.name != ".nomedia" && !(it.parentFile == dir && it.name.startsWith(".")) }
}
