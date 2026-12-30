package io.github.drakula21a42.syncthing

/** Вміст постійного сповіщення. percent == null під час роботи означає, що частку ще не визначено. */
data class SyncStatus(
    val title: String,
    val text: String,
    val lines: List<String> = emptyList(),
    val busy: Boolean = false,
    val percent: Int? = null,
)

data class Pace(val percent: Int?, val left: Long, val bytesPerSecond: Long?)

/**
 * Рахує частку, залишок і швидкість поточного передавання.
 *
 * Відсоток береться від обсягу цього передавання, а не всієї папки: інакше одне
 * нове відео у великій папці завжди показувало б 99%. Інший пристрій часто
 * підтверджує файл лише цілком, тому між підтвердженнями рахуємо байти,
 * які вже пройшли мережею.
 */
class TransferMeter {
    private var done = 0L
    private var unconfirmed = 0L
    private var left: Long? = null
    private var traffic = 0L
    private var at = 0L
    private var speed: Long? = null

    fun reset() {
        done = 0
        unconfirmed = 0
        left = null
        speed = null
    }

    /** peers: на скільки пристроїв ділиться трафік. */
    fun update(nowLeft: Long, nowTraffic: Long, nowMs: Long, peers: Int = 1): Pace {
        left?.let { before ->
            val confirmed = (before - nowLeft).coerceAtLeast(0)
            val passed = (nowTraffic - traffic).coerceAtLeast(0)
            done += confirmed
            unconfirmed = (unconfirmed + passed / peers.coerceAtLeast(1) - confirmed).coerceAtLeast(0)
            val elapsed = nowMs - at
            // Після паузи з вимкненим екраном середня швидкість нічого не каже про поточну.
            if (elapsed > MAX_GAP_MS) {
                speed = null
            } else if (elapsed > 0) {
                val current = passed * 1000 / elapsed
                speed = speed?.let { (it + current) / 2 } ?: current
            }
        }
        left = nowLeft
        traffic = nowTraffic
        at = nowMs
        if (nowLeft <= 0) return Pace(null, 0, speed)
        // Доки все не підтверджено, 100% не показуємо.
        val estimated = nowLeft - unconfirmed.coerceAtMost(nowLeft * 99 / 100)
        val total = done + nowLeft
        return Pace(((total - estimated) * 100.0 / total).toInt().coerceIn(0, 99), estimated, speed)
    }
}

private const val MAX_LINES = 5
private const val MIN_SPEED = 1024L
private const val MAX_GAP_MS = 15_000L

/** Стан, коли ядро ще не працює або чекає на умови. */
fun idleStatus(state: CoreState): SyncStatus = when (state) {
    is CoreState.Waiting -> if (state.blocker == Blocker.WIFI) {
        SyncStatus("Очікування Wi-Fi", "Мобільний інтернет не використовується")
    } else {
        SyncStatus("Очікування заряджання", "Синхронізація почнеться після під'єднання до живлення")
    }
    is CoreState.Failed -> SyncStatus("Синхронізація перезапускається", state.message)
    else -> SyncStatus("Запуск синхронізації", "Це займе кілька секунд")
}

fun syncStatus(state: CoreState, data: Snapshot, pace: Pace?): SyncStatus {
    val folders = data.folders
    val transfers = folders.mapNotNull { it.transfer }
    val checking = folders.filter { it.tone == Tone.ACTIVE && it.transfer == null }
    val failed = folders.filter { it.tone == Tone.ERROR }

    if (transfers.isNotEmpty()) {
        val name = when {
            transfers.all { it.sending } -> "Надсилання"
            transfers.none { it.sending } -> "Отримання"
            else -> "Синхронізація"
        }
        val bytes = pace?.left ?: transfers.sumOf { it.bytes }
        val left = if (bytes > 0) formatBytes(bytes) else files(transfers.sumOf { it.items })
        val speed = pace?.bytesPerSecond?.takeIf { it >= MIN_SPEED }?.let { " · ${formatBytes(it)}/с" }.orEmpty()
        return SyncStatus(
            title = pace?.percent?.let { "$name · $it%" } ?: name,
            text = "Залишилося $left$speed",
            // Без обсягів: вони підтверджені, а загальний залишок оцінено, тому числа розходилися б.
            lines = lines(folders.filter { it.transfer != null } + failed) {
                it.transfer?.let { part -> if (part.sending) "Надсилання" else "Отримання" } ?: it.text
            },
            busy = true,
            percent = pace?.percent,
        )
    }
    if (checking.isNotEmpty()) {
        val text = checking.singleOrNull()?.folder?.label ?: "Папок у роботі: ${checking.size} з ${folders.size}"
        return SyncStatus("Перевірка файлів", text, lines(failed), busy = true)
    }

    val (title, detail) = headline(state, data)
    if (failed.isNotEmpty()) return SyncStatus(title, detail, lines(failed))
    val waiting = folders.filter { it.tone == Tone.WAIT }
    // Одну причину на всіх показуємо відразу, різні розписуємо за папками.
    val reason = waiting.map { it.text }.distinct().singleOrNull()
    return when {
        waiting.isEmpty() || data.devices.isEmpty() -> SyncStatus(title, detail)
        waiting.size == folders.size && reason != null -> SyncStatus(title, reason)
        else -> SyncStatus(title, "Папок в очікуванні: ${waiting.size} з ${folders.size}", lines(waiting))
    }
}

private fun lines(folders: List<FolderSummary>, describe: (FolderSummary) -> String = { it.text }): List<String> {
    val shown = folders.take(MAX_LINES).map { "${it.folder.label} · ${describe(it)}" }
    return if (folders.size > MAX_LINES) shown + "Ще папок: ${folders.size - MAX_LINES}" else shown
}

/** Загальний стан одним рядком і поясненням: для головної картки й сповіщення. */
fun headline(state: CoreState, data: Snapshot?): Pair<String, String> {
    val folders = data?.folders.orEmpty()
    val devices = data?.devices.orEmpty()
    val failed = folders.count { it.tone == Tone.ERROR }
    val active = folders.count { it.tone == Tone.ACTIVE }
    val waiting = folders.count { it.tone == Tone.WAIT }
    val online = devices.count { it.connection?.connected == true }

    return when {
        state is CoreState.Stopped -> "Синхронізацію вимкнено" to "Файли не оновлюються"
        state is CoreState.Failed -> "Помилка запуску" to state.message
        state is CoreState.Waiting && state.blocker == Blocker.WIFI -> "Очікування Wi-Fi" to "Мобільний інтернет не використовується"
        state is CoreState.Waiting -> "Очікування заряджання" to "Синхронізація почнеться після під'єднання до живлення"
        state is CoreState.Starting || data == null -> "Запуск" to "Це займе кілька секунд"
        devices.isEmpty() -> "Під'єднайте перший пристрій" to "Сервер, комп'ютер або інший телефон із Syncthing"
        folders.isEmpty() -> "Додайте першу папку" to "Її вміст з'явиться на під'єднаних пристроях"
        failed > 0 -> "Потрібна увага" to "Папок із помилкою: $failed"
        active > 0 -> "Синхронізація" to "Папок у роботі: $active з ${folders.size}"
        waiting == folders.size -> "Очікування" to if (online == 0) "Пристрої не в мережі" else "Причину вказано біля кожної папки"
        waiting > 0 -> "Частково синхронізовано" to "Папок в очікуванні: $waiting з ${folders.size}"
        else -> "Усе синхронізовано" to
            "${files(folders.sumOf { it.status?.localFiles ?: 0 })} у ${folders.size} ${plural(folders.size, "папці", "папках", "папках")}"
    }
}
