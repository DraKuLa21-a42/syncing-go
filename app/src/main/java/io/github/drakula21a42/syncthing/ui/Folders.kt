package io.github.drakula21a42.syncthing.ui

import android.os.Environment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import io.github.drakula21a42.syncthing.Core
import io.github.drakula21a42.syncthing.FolderDraft
import io.github.drakula21a42.syncthing.FolderType
import io.github.drakula21a42.syncthing.Messengers
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Screen
import io.github.drakula21a42.syncthing.Tone
import io.github.drakula21a42.syncthing.files
import io.github.drakula21a42.syncthing.formatBytes
import io.github.drakula21a42.syncthing.newFolderId
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val storage: File get() = Environment.getExternalStorageDirectory()

private fun shortPath(path: String) = path.removePrefix(storage.path).trimStart('/').ifEmpty { "Пам'ять телефона" }

/** Іконка за вмістом: видно з першого погляду, де фото, а де документи. */
private fun folderIcon(path: String): Int {
    val relative = shortPath(path)
    return when {
        relative.startsWith("DCIM") -> R.drawable.ic_photo_camera
        relative.startsWith("Pictures") -> R.drawable.ic_photo_library
        relative.startsWith("Movies") -> R.drawable.ic_movie
        relative.startsWith("Music") -> R.drawable.ic_music_note
        relative.startsWith("Documents") -> R.drawable.ic_description
        relative.startsWith("Download") -> R.drawable.ic_download
        relative.startsWith("Android/media") -> R.drawable.ic_chat
        else -> R.drawable.ic_folder
    }
}

@Composable
fun FoldersTab(model: AppViewModel, onAdd: () -> Unit) {
    val context = LocalContext.current
    val state by Core.state.collectAsStateWithLifecycle()
    val data = model.snapshot
    var hasAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAccess = Environment.isExternalStorageManager() }

    Overview(state, data, onAddDevice = { model.open(Screen.NewDevice()) }, onAddFolder = onAdd)
    UpdateBanner(model)

    if (!hasAccess) {
        Notice("Немає доступу до файлів", "Без цього дозволу папки не синхронізуються.", R.drawable.ic_folder) {
            Button({ context.requestFileAccess() }) { Text("Надати доступ") }
        }
    }
    if (data == null) return

    data.pendingFolders.forEach { offer ->
        val from = data.devices.firstOrNull { it.device.id == offer.deviceId }?.device?.name ?: offer.deviceId.take(7)
        Notice("Нова папка «${offer.label}»", "Пропонує $from", R.drawable.ic_folder) {
            Button({
                model.open(Screen.PickPath(FolderDraft(offer.id, offer.label, deviceIds = setOf(offer.deviceId))))
            }) { Text("Прийняти") }
            TextButton({ model.act { dismissPendingFolder(offer) } }) { Text("Відхилити") }
        }
    }

    if (data.folders.isNotEmpty()) {
        Group("Папки") {
            data.folders.forEach { item ->
                val size = item.status?.let { formatBytes(it.localBytes) }
                Line(
                    title = item.folder.label,
                    subtitle = if (item.tone == Tone.OK) size else item.text,
                    subtitleColor = if (item.tone == Tone.OK) MaterialTheme.colorScheme.onSurfaceVariant else item.tone.color(),
                    progress = item.progress,
                    icon = folderIcon(item.folder.path),
                    onClick = { model.open(Screen.FolderDetails(item.folder.id)) },
                    trailing = { ToneIcon(item.tone) },
                )
            }
        }
    }
}

/** Вибір, що саме додати: готові набори або довільна папка. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFolderSheet(model: AppViewModel, onDismiss: () -> Unit) {
    fun go(screen: Screen) {
        onDismiss()
        model.open(screen)
    }
    ModalBottomSheet(onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Що синхронізувати", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.headlineSmall)
            Group {
                Line("Папка на телефоні", "Будь-яка папка зі сховища", icon = R.drawable.ic_folder_open, onClick = {
                    go(Screen.PickPath(FolderDraft()))
                })
                Line("Камера", "Зняті фото й відео", icon = R.drawable.ic_photo_camera, onClick = {
                    go(
                        Screen.NewFolder(
                            FolderDraft(
                                label = "Камера",
                                path = File(storage, "DCIM").path,
                                type = FolderType.SEND_ONLY,
                                ignores = listOf(".*"),
                            ),
                        ),
                    )
                })
                Line("Месенджери", "Збережені медіа з чатів", icon = R.drawable.ic_chat, onClick = { go(Screen.AddMessengers) })
            }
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
            Hint(if (data == null) "Синхронізацію зараз зупинено." else "Цієї папки вже немає.")
            return@SubScreen
        }
        val folder = item.folder
        Group {
            Line(item.text, shortPath(folder.path), progress = item.progress, icon = folderIcon(folder.path), trailing = { ToneIcon(item.tone) })
            item.status?.let {
                Line("${files(it.localFiles)}, ${formatBytes(it.localBytes)}", "На цьому пристрої")
                if (it.globalFiles != it.localFiles || it.globalBytes != it.localBytes) {
                    Line("${files(it.globalFiles)}, ${formatBytes(it.globalBytes)}", "Разом на всіх пристроях")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ model.act { rescan(id) } }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !folder.paused && !model.busy) {
                Text("Перевірити", maxLines = 1)
            }
            FilledTonalButton({ model.act { setFolderPaused(id, !folder.paused) } }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !model.busy) {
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
                    "Скасувати зміни на інших пристроях",
                    "Там папка стане такою самою, як тут",
                    icon = R.drawable.ic_undo,
                    onClick = { model.act { overrideRemote(id) } },
                )
            }
        }
        if (folder.type == FolderType.RECEIVE_ONLY && status != null && status.localChanges > 0) {
            Group {
                Line(
                    "Скасувати локальні зміни",
                    "Папка стане такою самою, як на інших пристроях",
                    icon = R.drawable.ic_undo,
                    onClick = { model.act { revertLocal(id) } },
                )
            }
        }

        if (data.devices.isNotEmpty()) {
            Group("Синхронізується з") {
                data.devices.forEach { view ->
                    val remote = item.remotes.firstOrNull { it.device.id == view.device.id }
                    val note = when {
                        remote == null -> null
                        !remote.connected -> "Не в мережі"
                        remote.completion?.remoteState != "valid" -> "Очікує підтвердження"
                        remote.completion.needItems == 0 -> "Усі файли на місці"
                        else -> "Передано ${remote.completion.percent.toInt()} %"
                    }
                    SwitchLine(view.device.name, note, remote != null, !model.busy, R.drawable.ic_dns) { on ->
                        model.act { shareFolder(id, view.device.id, on) }
                    }
                }
            }
        }
        FolderTypeChoice(folder.type) { type -> if (type != folder.type) model.act { setFolderType(id, type) } }
        Group("Додатково") {
            Line("Винятки", "Файли, які не синхронізуються", icon = R.drawable.ic_visibility_off, onClick = { editIgnores = true })
            Line("ID папки", id, icon = R.drawable.ic_tag, onClick = { context.copyText(id); model.say("ID скопійовано") })
            Line(
                "Вилучити папку",
                "Файли залишаться на всіх пристроях",
                danger = true,
                icon = R.drawable.ic_delete,
                onClick = { confirmRemove = true },
            )
        }
    }

    if (confirmRemove) {
        ConfirmDialog(
            "Вилучити папку?",
            "Синхронізація припиниться. Файли залишаться на всіх пристроях.",
            "Вилучити",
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
        "Месенджери",
        model::back,
        bottom = {
            BottomAction(if (selected.isEmpty()) "Додати" else "Додати: ${selected.size}", enabled = data != null && selected.isNotEmpty() && !model.busy) {
                model.act(onDone = { model.openTab(Screen.Folders) }) {
                    selected.forEach {
                        addFolder(newFolderId(), it.label, it.path, FolderType.SEND_ONLY, shareWith, Messengers.ignores)
                    }
                }
            }
        },
    ) {
        val candidates = found
        if (candidates == null) {
            CircularProgressIndicator()
            return@SubScreen
        }
        if (candidates.isEmpty()) {
            Hint("Папок месенджерів не знайдено. Увімкніть у месенджері збереження в галерею та поверніться сюди.")
            return@SubScreen
        }
        candidates.groupBy { it.messenger }.forEach { (messenger, items) ->
            Group(messenger) {
                items.sortedByDescending { it.files }.forEach { item ->
                    val already = item.path in added
                    val count = if (item.files == 0) "порожня" else files(item.files)
                    CheckLine(
                        item.label,
                        if (already) "Уже додано" else count,
                        icon = folderIcon(item.path),
                        checked = already || item.path in chosen,
                        enabled = !already,
                    ) { on -> chosen = if (on) chosen + item.path else chosen - item.path }
                }
            }
        }
        DeviceChoice(devices, shareWith) { shareWith = it }
        Hint(
            "Видалені на телефоні файли зникнуть і на інших пристроях. " +
                "Щоб зберігати їх, увімкніть там версіонування для цих папок.",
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
        if (atRoot) "Вибір папки" else dir.name,
        goUp,
        actions = {
            IconButton({ creating = true }) { Icon(painterResource(R.drawable.ic_create_new_folder), "Створити папку") }
        },
        bottom = {
            BottomAction(if (atRoot) "Відкрийте потрібну папку" else "Вибрати «${dir.name}»", enabled = !atRoot) {
                val label = draft.label.ifBlank { dir.name }
                model.open(Screen.NewFolder(draft.copy(path = dir.path, label = label)))
            }
        },
    ) {
        if (children.isEmpty()) {
            Hint("Вкладених папок немає.")
        } else {
            Group {
                children.forEach { child ->
                    Line(child.name, icon = folderIcon(child.path), onClick = { dir = child }, trailing = { Chevron() })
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
            BottomAction("Додати папку", enabled = label.isNotBlank() && model.snapshot != null && !model.busy) {
                model.act(onDone = { model.openTab(Screen.Folders) }) {
                    if (folders().any { it.path.trimEnd('/') == draft.path }) throw IOException("Цю папку вже додано")
                    addFolder(draft.id, label.trim(), draft.path, type, shareWith, draft.ignores)
                }
            }
        },
    ) {
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Назва") }, singleLine = true)
        Group { Line(shortPath(draft.path), "Розташування", icon = folderIcon(draft.path)) }
        DeviceChoice(devices, shareWith) { shareWith = it }
        FolderTypeChoice(type) { type = it }
    }
}
