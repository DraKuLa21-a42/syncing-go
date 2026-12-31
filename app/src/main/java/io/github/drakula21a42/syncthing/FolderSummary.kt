package io.github.drakula21a42.syncthing

import java.util.Locale

enum class Tone { OK, ACTIVE, WAIT, ERROR }

data class Remote(val device: Device, val connected: Boolean, val completion: Completion?)

/** Що саме зараз передається і скільки ще лишилося. */
data class Transfer(val sending: Boolean, val bytes: Long, val items: Int, val peers: Int = 1)

/** Стан папки людською мовою: і на телефоні, і на пристроях, з якими вона спільна. */
data class FolderSummary(
    val folder: Folder,
    val status: FolderStatus?,
    val remotes: List<Remote>,
    val text: String,
    val tone: Tone,
    val progress: Float? = null,
    val transfer: Transfer? = null,
)

fun summarize(folder: Folder, status: FolderStatus?, remotes: List<Remote>): FolderSummary {
    fun result(text: String, tone: Tone, progress: Float? = null, transfer: Transfer? = null) =
        FolderSummary(folder, status, remotes, text, tone, progress, transfer)

    if (folder.paused) return result("Призупинено", Tone.WAIT)
    if (status == null) return result("Отримання стану", Tone.WAIT)
    if (status.error.isNotBlank()) return result(explainFolderError(status.error), Tone.ERROR)
    when (status.state) {
        "scanning", "scan-waiting", "starting" -> return result("Перевірка файлів", Tone.ACTIVE)
        "syncing", "sync-preparing", "sync-waiting" -> {
            val done = if (status.globalBytes > 0) 1f - status.needBytes.toFloat() / status.globalBytes else null
            return result(
                "Отримання, залишилося ${formatBytes(status.needBytes)}", Tone.ACTIVE, done?.coerceIn(0f, 1f),
                Transfer(sending = false, status.needBytes, status.needItems),
            )
        }
    }
    if (status.fileErrors > 0) {
        return result("Не вдалося синхронізувати ${files(status.fileErrors)}", Tone.ERROR)
    }
    if (remotes.isEmpty()) return result("Не під'єднано до жодного пристрою", Tone.WAIT)
    if (folder.type == FolderType.RECEIVE_ONLY && status.localChanges > 0) {
        return result("Є локальні зміни", Tone.WAIT)
    }

    val online = remotes.filter { it.connected }
    val single = remotes.singleOrNull()?.device?.name
    if (online.isEmpty()) return result(single?.let { "$it не в мережі" } ?: "Пристрої не в мережі", Tone.WAIT)

    val accepted = online.filter { it.completion?.remoteState == "valid" }
    if (accepted.isEmpty()) {
        return result("Очікує підтвердження: ${online.joinToString { it.device.name }}", Tone.WAIT)
    }
    val receivers = accepted.mapNotNull { it.completion }.filter { it.needItems > 0 }
    val behind = receivers.minByOrNull { it.percent }
    if (behind != null) {
        val left = if (behind.needBytes > 0) formatBytes(behind.needBytes) else files(behind.needItems)
        return result(
            "Надсилання, залишилося $left", Tone.ACTIVE, (behind.percent / 100).toFloat().coerceIn(0f, 1f),
            Transfer(sending = true, behind.needBytes, behind.needItems, receivers.size),
        )
    }
    if (folder.type != FolderType.SEND_ONLY && status.needItems > 0) {
        return result("Очікує ${files(status.needItems)} з інших пристроїв", Tone.WAIT)
    }
    return result("Синхронізовано", Tone.OK)
}

private fun explainFolderError(error: String) = when {
    "marker missing" in error -> "Зникла службова папка .stfolder, тому синхронізацію зупинено"
    "path missing" in error -> "Папки немає на телефоні"
    "permission denied" in error -> "Немає доступу до папки"
    "insufficient space" in error -> "Бракує місця на телефоні"
    else -> error
}

fun number(value: Int): String = String.format(Locale.forLanguageTag("uk"), "%,d", value)

fun files(count: Int) = "${number(count)} ${plural(count, "файл", "файли", "файлів")}"

fun plural(count: Int, one: String, few: String, many: String): String = when {
    count % 100 in 11..14 -> many
    count % 10 == 1 -> one
    count % 10 in 2..4 -> few
    else -> many
}

fun formatBytes(bytes: Long): String {
    val units = listOf("Б", "КБ", "МБ", "ГБ", "ТБ")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1000 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val digits = if (unit == 0 || value >= 100) 0 else 1
    return String.format(Locale.forLanguageTag("uk"), "%.${digits}f %s", value, units[unit])
}
