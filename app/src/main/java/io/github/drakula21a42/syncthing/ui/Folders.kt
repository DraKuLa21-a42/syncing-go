package io.github.drakula21a42.syncthing.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.Blocker
import io.github.drakula21a42.syncthing.Conditions
import io.github.drakula21a42.syncthing.Core
import io.github.drakula21a42.syncthing.CoreService
import io.github.drakula21a42.syncthing.CoreState
import io.github.drakula21a42.syncthing.FolderDraft
import io.github.drakula21a42.syncthing.FolderType
import io.github.drakula21a42.syncthing.Messengers
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Screen
import io.github.drakula21a42.syncthing.Snapshot
import io.github.drakula21a42.syncthing.Tone
import io.github.drakula21a42.syncthing.files
import io.github.drakula21a42.syncthing.formatBytes
import io.github.drakula21a42.syncthing.newFolderId
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val storage: File get() = Environment.getExternalStorageDirectory()

private fun shortPath(path: String) = path.removePrefix(storage.path).trimStart('/').ifEmpty { "Пам'ять телефона" }

@Composable
fun FoldersTab(model: AppViewModel) {
    val context = LocalContext.current
    val state by Core.state.collectAsStateWithLifecycle()
    val data = model.snapshot
    var hasAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAccess = Environment.isExternalStorageManager() }

    Overview(state, data)
    UpdateBanner(model)

    if (!hasAccess) {
        Group {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Потрібен доступ до файлів", style = MaterialTheme.typography.titleMedium)
                Text("Без нього застосунок не побачить ні твоїх папок, ні медіа месенджерів.")
                Button({
                    context.startActivity(
                        Intent(
                            SystemSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }) { Text("Надати доступ") }
            }
        }
    }
    if (data == null) return

    data.pendingFolders.forEach { offer ->
        val from = data.devices.firstOrNull { it.device.id == offer.deviceId }?.device?.name ?: offer.deviceId.take(7)
        Group {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$from пропонує папку «${offer.label}»", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({
                        model.open(
                            Screen.PickPath(FolderDraft(offer.id, offer.label, deviceIds = setOf(offer.deviceId))),
                        )
                    }) { Text("Прийняти") }
                    TextButton({ model.act { dismissPendingFolder(offer) } }) { Text("Не зараз") }
                }
            }
        }
    }

    if (data.folders.isNotEmpty()) {
        Group {
            data.folders.forEach { item ->
                Line(
                    title = item.folder.label,
                    subtitle = item.text,
                    subtitleColor = if (item.tone == Tone.OK) MaterialTheme.colorScheme.onSurfaceVariant else item.tone.color(),
                    progress = item.progress,
                    onClick = { model.open(Screen.FolderDetails(item.folder.id)) },
                    leading = { Dot(item.tone) },
                    trailing = {
                        item.status?.let {
                            Text(
                                formatBytes(it.localBytes),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    },
                )
            }
        }
    }

    if (hasAccess) {
        Group("Додати") {
            Line(
                "Медіа месенджерів",
                "WhatsApp, Telegram і Viber",
                onClick = { model.open(Screen.AddMessengers) },
                leading = { Icon(Icons.Filled.Add, null) },
            )
            Line(
                "Іншу папку",
                "Вибрати на телефоні",
                onClick = { model.open(Screen.PickPath(FolderDraft())) },
                leading = { Icon(painterResource(R.drawable.ic_folder), null) },
            )
        }
    }
}

/** Відповідь на головне питання: чи все на місці. */
@Composable
private fun Overview(state: CoreState, data: Snapshot?) {
    val context = LocalContext.current
    val folders = data?.folders.orEmpty()
    val failed = folders.count { it.tone == Tone.ERROR }
    val active = folders.count { it.tone == Tone.ACTIVE }
    val waiting = folders.count { it.tone == Tone.WAIT }

    val (title, detail) = when {
        state is CoreState.Stopped -> "Вимкнено" to "Файли не синхронізуються"
        state is CoreState.Failed -> "Щось пішло не так" to state.message
        state is CoreState.Waiting && state.blocker == Blocker.WIFI -> "Чекаю на Wi‑Fi" to "Мобільний інтернет не використовується"
        state is CoreState.Waiting -> "Чекаю на зарядку" to "Синхронізація почнеться, коли під'єднаєш зарядку"
        state is CoreState.Starting || data == null -> "Запускаю" to "Кілька секунд"
        data.devices.isEmpty() -> "Почнімо з пристрою" to "Додай сервер або комп'ютер на вкладці «Пристрої»"
        folders.isEmpty() -> "Папок ще немає" to "Вибери, що синхронізувати"
        failed > 0 -> "Потрібна увага" to "Папок із помилкою: $failed"
        active > 0 -> "Синхронізую" to "Папок у роботі: $active з ${folders.size}"
        waiting == folders.size -> "Чекаю" to "Причина вказана біля кожної папки"
        waiting > 0 -> "Частково синхронізовано" to "Папок чекає: $waiting з ${folders.size}"
        else -> "Усе синхронізовано" to files(folders.sumOf { it.status?.localFiles ?: 0 })
    }
    Column(
        Modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
        when (state) {
            CoreState.Stopped -> Button({ CoreService.enable(context) }, Modifier.padding(top = 8.dp)) { Text("Увімкнути") }
            is CoreState.Waiting ->
                OutlinedButton({ Conditions.override.value = true }, Modifier.padding(top = 8.dp)) { Text("Синхронізувати зараз") }
            else -> Unit
        }
    }
}

@Composable
fun FolderDetailsScreen(model: AppViewModel, id: String) {
    val context = LocalContext.current
    val data = model.snapshot
    val item = data?.folders?.firstOrNull { it.folder.id == id }
    var confirmRemove by remember { mutableStateOf(false) }
    var editIgnores by remember { mutableStateOf(false) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    val errorCount = item?.status?.fileErrors ?: 0
    LaunchedEffect(errorCount) {
        errors = if (errorCount > 0) model.read { folderErrors(id) }.orEmpty() else emptyList()
    }

    SubScreen(item?.folder?.label ?: "Папка", model::back) {
        if (item == null) {
            Hint(if (data == null) "Синхронізація зараз не працює." else "Цієї папки вже немає.")
            return@SubScreen
        }
        val folder = item.folder
        Group {
            Line(item.text, shortPath(folder.path), progress = item.progress, leading = { Dot(item.tone) })
            item.status?.let {
                Line("${files(it.localFiles)}, ${formatBytes(it.localBytes)}", "На телефоні")
                if (it.globalFiles != it.localFiles || it.globalBytes != it.localBytes) {
                    Line("${files(it.globalFiles)}, ${formatBytes(it.globalBytes)}", "Разом на всіх пристроях")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ model.act { rescan(id) } }, enabled = !folder.paused && !model.busy) { Text("Перевірити", maxLines = 1) }
            OutlinedButton({ model.act { setFolderPaused(id, !folder.paused) } }, enabled = !model.busy) {
                Text(if (folder.paused) "Продовжити" else "Призупинити", maxLines = 1)
            }
        }
        if (errors.isNotEmpty()) {
            Group("Файли з помилками") { errors.forEach { Line(it) } }
        }
        val status = item.status
        if (folder.type == FolderType.SEND_ONLY && status != null && status.needItems > 0) {
            Group {
                Line(
                    "Повернути, як на телефоні",
                    "На інших пристроях є зміни. Вони будуть скасовані.",
                    onClick = { model.act { overrideRemote(id) } },
                )
            }
        }
        if (folder.type == FolderType.RECEIVE_ONLY && status != null && status.localChanges > 0) {
            Group {
                Line(
                    "Скасувати зміни на телефоні",
                    "Папка стане такою, як на інших пристроях.",
                    onClick = { model.act { revertLocal(id) } },
                )
            }
        }

        if (data.devices.isNotEmpty()) {
            Group("З ким ділитися") {
                data.devices.forEach { view ->
                    val remote = item.remotes.firstOrNull { it.device.id == view.device.id }
                    val note = when {
                        remote == null -> null
                        !remote.connected -> "Не в мережі"
                        remote.completion?.remoteState != "valid" -> "Ще не прийняв папку"
                        remote.completion.needItems == 0 -> "Має все"
                        else -> "Має ${remote.completion.percent.toInt()} %"
                    }
                    SwitchLine(view.device.name, note, checked = remote != null, enabled = !model.busy) { on ->
                        model.act { shareFolder(id, view.device.id, on) }
                    }
                }
            }
        }
        FolderTypeChoice(folder.type) { type -> if (type != folder.type) model.act { setFolderType(id, type) } }
        Group("Інше") {
            Line("Винятки", "Файли й папки, які не синхронізуються", onClick = { editIgnores = true })
            Line("ID папки", id, onClick = { context.copyText(id); model.say("ID скопійовано") })
            Line(
                "Прибрати папку",
                "Файли на телефоні залишаться",
                onClick = { confirmRemove = true },
            )
        }
    }

    if (confirmRemove) {
        ConfirmDialog(
            "Прибрати папку?",
            "Вона перестане синхронізуватися. Файли на телефоні й інших пристроях залишаться.",
            "Прибрати",
            onDismiss = { confirmRemove = false },
        ) { model.act(onDone = model::back) { removeFolder(id) } }
    }
    if (editIgnores) IgnoresDialog(model, id) { editIgnores = false }
}

@Composable
private fun IgnoresDialog(model: AppViewModel, id: String, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) {
        text = model.read { ignores(id) }?.joinToString("\n")
        if (text == null) {
            model.say("Не вдалося прочитати винятки")
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Винятки") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Один шаблон у рядку. Наприклад, *.tmp або /Кеш")
                OutlinedTextField(
                    text.orEmpty(),
                    { text = it },
                    Modifier.fillMaxWidth(),
                    enabled = text != null,
                    minLines = 4,
                    maxLines = 10,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                )
            }
        },
        confirmButton = {
            TextButton(
                { model.act(onDone = onDismiss) { setIgnores(id, text.orEmpty().lines().filter(String::isNotBlank)) } },
                enabled = text != null && !model.busy,
            ) { Text("Зберегти") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Скасувати") } },
    )
}

@Composable
fun AddMessengersScreen(model: AppViewModel) {
    val data = model.snapshot
    var found by remember { mutableStateOf<List<Messengers.Candidate>?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val devices = data?.devices.orEmpty().map { it.device }
    var shareWith by remember { mutableStateOf(devices.singleOrNull()?.let { setOf(it.id) } ?: emptySet()) }
    val added = data?.folders.orEmpty().map { it.folder.path.trimEnd('/') }.toSet()

    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { Messengers.find() }
        chosen = result.filter { it.standard && it.files > 0 && it.path !in added }.map { it.path }.toSet()
        found = result
    }

    val selected = found.orEmpty().filter { it.path in chosen && it.path !in added }
    SubScreen(
        "Медіа месенджерів",
        model::back,
        bottom = {
            Button(
                {
                    model.act(onDone = { model.openTab(Screen.Folders) }) {
                        selected.forEach {
                            addFolder(newFolderId(), it.label, it.path, FolderType.SEND_ONLY, shareWith, Messengers.ignores)
                        }
                    }
                },
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                enabled = data != null && selected.isNotEmpty() && !model.busy,
            ) { Text(if (selected.isEmpty()) "Додати" else "Додати: ${selected.size}") }
        },
    ) {
        val candidates = found
        if (candidates == null) {
            CircularProgressIndicator()
            return@SubScreen
        }
        if (candidates.isEmpty()) {
            Hint("Папок месенджерів не знайдено. Увімкни збереження в галерею в Telegram і Viber та повернися сюди.")
            return@SubScreen
        }
        candidates.groupBy { it.messenger }.forEach { (messenger, items) ->
            Group(messenger) {
                items.sortedByDescending { it.files }.forEach { item ->
                    val already = item.path in added
                    val count = if (item.files == 0) "порожня" else files(item.files)
                    CheckLine(
                        item.label,
                        if (already) "Уже додано" else "$count, ${shortPath(item.path)}",
                        checked = already || item.path in chosen,
                        enabled = !already,
                    ) { on -> chosen = if (on) chosen + item.path else chosen - item.path }
                }
            }
        }
        DeviceChoice(devices, shareWith) { shareWith = it }
        Hint(
            "Телефон лише надсилатиме файли. Але якщо видалити фото на телефоні, воно зникне й на сервері. " +
                "Щоб сервер зберігав усе, увімкни для цих папок версіонування на ньому.",
        )
    }
}

@Composable
fun PickPathScreen(model: AppViewModel, draft: FolderDraft) {
    var dir by remember { mutableStateOf(storage) }
    var children by remember { mutableStateOf<List<File>>(emptyList()) }
    var reload by remember { mutableStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    val atRoot = dir == storage
    val goUp: () -> Unit = {
        if (atRoot) {
            model.back()
        } else {
            dir = dir.parentFile ?: storage
        }
    }

    LaunchedEffect(dir, reload) {
        children = withContext(Dispatchers.IO) {
            dir.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") }.sortedBy { it.name.lowercase() }
        }
    }
    androidx.activity.compose.BackHandler(enabled = !atRoot) { goUp() }

    SubScreen(
        if (atRoot) "Вибери папку" else dir.name,
        goUp,
        actions = { TextButton({ creating = true }) { Text("Нова папка") } },
        bottom = {
            Button(
                {
                    val label = draft.label.ifBlank { dir.name }
                    model.open(Screen.NewFolder(draft.copy(path = dir.path, label = label)))
                },
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                enabled = !atRoot,
            ) { Text(if (atRoot) "Відкрий потрібну папку" else "Вибрати «${dir.name}»") }
        },
    ) {
        if (children.isEmpty()) {
            Hint("Вкладених папок немає.")
        } else {
            Group {
                children.forEach { child ->
                    Line(child.name, onClick = { dir = child }, leading = { Icon(painterResource(R.drawable.ic_folder), null) })
                }
            }
        }
    }

    if (creating) {
        var name by remember { mutableStateOf(draft.label) }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("Нова папка") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Назва") }, singleLine = true) },
            confirmButton = {
                TextButton({
                    val target = File(dir, name.trim())
                    creating = false
                    if (target.isDirectory || target.mkdir()) {
                        reload++
                        dir = target
                    } else {
                        model.say("Не вдалося створити папку")
                    }
                }, enabled = name.isNotBlank() && '/' !in name) { Text("Створити") }
            },
            dismissButton = { TextButton({ creating = false }) { Text("Скасувати") } },
        )
    }
}

@Composable
fun NewFolderScreen(model: AppViewModel, draft: FolderDraft) {
    val devices = model.snapshot?.devices.orEmpty().map { it.device }
    var label by remember { mutableStateOf(draft.label) }
    var type by remember { mutableStateOf(draft.type) }
    var shareWith by remember {
        mutableStateOf(draft.deviceIds.ifEmpty { devices.singleOrNull()?.let { setOf(it.id) } ?: emptySet() })
    }
    SubScreen(
        "Нова папка",
        model::back,
        bottom = {
            Button(
                {
                    model.act(onDone = { model.openTab(Screen.Folders) }) {
                        addFolder(draft.id, label.trim(), draft.path, type, shareWith, emptyList())
                    }
                },
                Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                enabled = label.isNotBlank() && model.snapshot != null && !model.busy,
            ) { Text("Додати папку") }
        },
    ) {
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Назва") }, singleLine = true)
        Hint(shortPath(draft.path))
        DeviceChoice(devices, shareWith) { shareWith = it }
        FolderTypeChoice(type) { type = it }
    }
}
