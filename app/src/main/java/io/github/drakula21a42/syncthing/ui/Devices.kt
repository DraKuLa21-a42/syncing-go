package io.github.drakula21a42.syncthing.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.DeviceView
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Screen
import io.github.drakula21a42.syncthing.Tone
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun DevicesTab(model: AppViewModel) {
    val data = model.snapshot
    if (data == null) {
        Hint("Список з'явиться після запуску синхронізації.")
        return
    }
    data.pendingDevices.forEach { offer ->
        Notice("«${offer.name}» хоче під'єднатися", "Звірте ID: ${offer.id.take(15)}…", R.drawable.ic_dns) {
            Button({ model.open(Screen.NewDevice(offer.id, offer.name)) }) { Text("Додати") }
            TextButton({ model.act { dismissPendingDevice(offer.id) } }) { Text("Відхилити") }
        }
    }
    Group("Цей пристрій") {
        Line(
            data.me.name,
            "Показати QR-код",
            icon = R.drawable.ic_phone,
            onClick = { model.open(Screen.MyCode) },
            trailing = { Icon(painterResource(R.drawable.ic_qr_code_2), null, tint = MaterialTheme.colorScheme.primary) },
        )
    }
    if (data.devices.isEmpty()) {
        EmptyState(
            R.drawable.ic_devices,
            "Немає під'єднаних пристроїв",
            "Додайте сервер, комп'ютер або інший телефон, на якому працює Syncthing.",
            "Додати пристрій",
        ) { model.open(Screen.NewDevice()) }
    } else {
        Group("Під'єднані") {
            data.devices.forEach { view ->
                Line(
                    view.device.name,
                    describe(view),
                    icon = R.drawable.ic_dns,
                    onClick = { model.open(Screen.DeviceDetails(view.device.id)) },
                    trailing = { DeviceState(view) },
                )
            }
        }
    }
}

@Composable
private fun DeviceState(view: DeviceView) {
    if (view.connection?.connected == true) {
        ToneIcon(Tone.OK)
    } else {
        Icon(painterResource(R.drawable.ic_cloud_off), null, tint = MaterialTheme.colorScheme.outline)
    }
}

private fun describe(view: DeviceView): String {
    val connection = view.connection
    if (view.device.paused) return "Призупинено"
    if (connection?.connected == true) return if (connection.viaRelay) "У мережі, через ретранслятор" else "У мережі"
    val seen = view.lastSeen ?: Instant.EPOCH
    if (seen.epochSecond <= 0) return "Ще не з'єднувалися"
    val format = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm").withZone(ZoneId.systemDefault())
    return "Не в мережі з ${format.format(seen)}"
}

@Composable
fun DeviceDetailsScreen(model: AppViewModel, id: String) {
    val context = LocalContext.current
    val data = model.snapshot
    val view = data?.devices?.firstOrNull { it.device.id == id }
    var confirmRemove by remember { mutableStateOf(false) }

    SubScreen(view?.device?.name ?: "Пристрій", model::back) {
        if (view == null) {
            Hint(if (data == null) "Синхронізацію зараз зупинено." else "Цього пристрою вже немає.")
            return@SubScreen
        }
        val device = view.device
        val connected = view.connection?.connected == true
        Group {
            Line(
                describe(view),
                view.connection?.address?.takeIf { connected && it.isNotBlank() },
                icon = R.drawable.ic_dns,
                trailing = { DeviceState(view) },
            )
        }
        FilledTonalButton({ model.act { setDevicePaused(id, !device.paused) } }, enabled = !model.busy) {
            Text(if (device.paused) "Продовжити" else "Призупинити")
        }
        if (data.folders.isNotEmpty()) {
            Group("Спільні папки") {
                data.folders.forEach { item ->
                    SwitchLine(item.folder.label, null, id in item.folder.deviceIds, !model.busy, R.drawable.ic_folder) { on ->
                        model.act { shareFolder(item.folder.id, id, on) }
                    }
                }
            }
        }

        var name by remember { mutableStateOf(device.name) }
        var addresses by remember { mutableStateOf(device.addresses.joinToString("\n")) }
        DeviceFields(name, { name = it }, addresses, { addresses = it })
        Button(
            {
                model.act(onDone = { model.say("Збережено") }) { editDevice(id, name.trim(), parseAddresses(addresses)) }
            },
            enabled = name.isNotBlank() && !model.busy &&
                (name != device.name || parseAddresses(addresses) != device.addresses),
        ) { Text("Зберегти") }

        Group("Додатково") {
            Line("ID пристрою", id, icon = R.drawable.ic_tag, onClick = { context.copyText(id); model.say("ID скопійовано") })
            Line("Вилучити пристрій", "Файли на ньому залишаться", danger = true, icon = R.drawable.ic_delete, onClick = { confirmRemove = true })
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            "Вилучити пристрій?",
            "Синхронізація з ним припиниться. Файли залишаться на обох пристроях.",
            "Вилучити",
            onDismiss = { confirmRemove = false },
        ) { model.act(onDone = model::back) { removeDevice(id) } }
    }
}

private fun parseAddresses(text: String) = text.split('\n', ',').map(String::trim).filter(String::isNotEmpty)

@Composable
private fun DeviceFields(name: String, onName: (String) -> Unit, addresses: String, onAddresses: (String) -> Unit) {
    OutlinedTextField(name, onName, Modifier.fillMaxWidth(), label = { Text("Назва") }, singleLine = true)
    OutlinedTextField(
        addresses,
        onAddresses,
        Modifier.fillMaxWidth(),
        label = { Text("Адреси") },
        supportingText = { Text("dynamic означає автоматичний пошук. Власну адресу вкажіть з нового рядка: tcp://адреса:22000") },
    )
}

@Composable
fun NewDeviceScreen(model: AppViewModel, initial: Screen.NewDevice) {
    var id by remember { mutableStateOf(initial.id) }
    var name by remember { mutableStateOf(initial.name) }
    var addresses by remember { mutableStateOf("dynamic") }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let { id = it.trim() } }

    SubScreen(
        "Новий пристрій",
        model::back,
        bottom = {
            BottomAction("Додати пристрій", enabled = id.isNotBlank() && model.snapshot != null && !model.busy) {
                model.act(onDone = { model.openTab(Screen.Devices) }) {
                    val normalized = normalizeDeviceId(id.trim()) ?: throw IOException("Це не схоже на ID пристрою Syncthing")
                    if (devices().any { it.id == normalized }) throw IOException("Цей пристрій уже додано")
                    addDevice(normalized, name.trim().ifEmpty { normalized.take(7) }, parseAddresses(addresses))
                }
            }
        },
    ) {
        Group {
            Line(
                "Сканувати QR-код",
                "На іншому пристрої: Дії, потім «Показати ID»",
                icon = R.drawable.ic_qr_code_scanner,
                onClick = {
                    scanner.launch(
                        ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false),
                    )
                },
                trailing = { Chevron() },
            )
        }
        OutlinedTextField(
            id,
            { id = it },
            Modifier.fillMaxWidth(),
            label = { Text("ID пристрою") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        )
        DeviceFields(name, { name = it }, addresses, { addresses = it })
        Hint("З'єднання встановиться, коли інший пристрій підтвердить цей телефон.")
    }
}

@Composable
fun MyCodeScreen(model: AppViewModel) {
    val context = LocalContext.current
    val me = model.snapshot?.me
    SubScreen("Код пристрою", model::back) {
        if (me == null) {
            Hint("Код з'явиться після запуску синхронізації.")
            return@SubScreen
        }
        val code = remember(me.id) { qrCode(me.id).asImageBitmap() }
        // Сканери краще читають темний код на світлому тлі, тому тло біле і в темній темі.
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = Color.White) {
            Image(code, "QR-код з ID телефона", Modifier.fillMaxWidth().aspectRatio(1f), filterQuality = FilterQuality.None)
        }
        Text(me.id, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ context.shareText(me.id) }) { Text("Надіслати") }
            FilledTonalButton({ context.copyText(me.id); model.say("ID скопійовано") }) { Text("Скопіювати") }
        }
        Hint("ID можна показувати: з'єднання можливе, лише коли обидва пристрої додали один одного.")
    }
}

private fun qrCode(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val pixels = IntArray(matrix.width * matrix.height) {
        if (matrix.get(it % matrix.width, it / matrix.width)) 0xFF0E1113.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}
