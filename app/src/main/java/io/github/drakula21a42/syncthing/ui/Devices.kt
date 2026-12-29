package io.github.drakula21a42.syncthing.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
    Text("Пристрої", Modifier.padding(start = 4.dp, top = 20.dp), style = MaterialTheme.typography.headlineMedium)
    if (data == null) {
        Hint("Список з'явиться, коли синхронізація запрацює.")
        return
    }
    data.pendingDevices.forEach { offer ->
        Group {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("«${offer.name}» хоче під'єднатися", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Перевір, чи це твій пристрій. ID: ${offer.id.take(15)}…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ model.open(Screen.NewDevice(offer.id, offer.name)) }) { Text("Додати") }
                    TextButton({ model.act { dismissPendingDevice(offer.id) } }) { Text("Не зараз") }
                }
            }
        }
    }
    if (data.devices.isEmpty()) {
        Hint("Додай сервер або комп'ютер, з яким синхронізуватимеш файли.")
    } else {
        Group {
            data.devices.forEach { view ->
                Line(
                    view.device.name,
                    describe(view),
                    onClick = { model.open(Screen.DeviceDetails(view.device.id)) },
                    leading = { Dot(if (view.connection?.connected == true) Tone.OK else Tone.WAIT) },
                )
            }
        }
    }
    Group {
        Line(
            "Додати пристрій",
            "За QR-кодом або ID",
            onClick = { model.open(Screen.NewDevice()) },
            leading = { Icon(Icons.Filled.Add, null) },
        )
        Line("Код цього телефона", data.me.name, onClick = { model.open(Screen.MyCode) }, leading = { Icon(painterResource(R.drawable.ic_devices), null) })
    }
}

private fun describe(view: DeviceView): String {
    val connection = view.connection
    if (view.device.paused) return "Призупинено"
    if (connection?.connected == true) return if (connection.viaRelay) "У мережі, через ретранслятор" else "У мережі"
    val seen = view.lastSeen ?: Instant.EPOCH
    if (seen.epochSecond <= 0) return "Ще не з'єднувалися"
    val format = DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm").withZone(ZoneId.systemDefault())
    return "Не в мережі. Останній зв'язок: ${format.format(seen)}"
}

@Composable
fun DeviceDetailsScreen(model: AppViewModel, id: String) {
    val context = LocalContext.current
    val data = model.snapshot
    val view = data?.devices?.firstOrNull { it.device.id == id }
    var confirmRemove by remember { mutableStateOf(false) }

    SubScreen(view?.device?.name ?: "Пристрій", model::back) {
        if (view == null) {
            Hint(if (data == null) "Синхронізація зараз не працює." else "Цього пристрою вже немає.")
            return@SubScreen
        }
        val device = view.device
        val connected = view.connection?.connected == true
        Group {
            Line(
                describe(view),
                view.connection?.address?.takeIf { connected && it.isNotBlank() },
                leading = { Dot(if (connected) Tone.OK else Tone.WAIT) },
            )
        }
        OutlinedButton({ model.act { setDevicePaused(id, !device.paused) } }, enabled = !model.busy) {
            Text(if (device.paused) "Продовжити" else "Призупинити")
        }
        if (data.folders.isNotEmpty()) {
            Group("Спільні папки") {
                data.folders.forEach { item ->
                    SwitchLine(item.folder.label, checked = id in item.folder.deviceIds, enabled = !model.busy) { on ->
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

        Group("Інше") {
            Line("ID пристрою", id, onClick = { context.copyText(id); model.say("ID скопійовано") })
            Line("Прибрати пристрій", "Файли на ньому залишаться", onClick = { confirmRemove = true })
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            "Прибрати пристрій?",
            "Телефон більше не синхронізуватиметься з ним. Файли з обох боків залишаться.",
            "Прибрати",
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
        supportingText = { Text("dynamic шукає пристрій автоматично. Свою адресу додай окремим рядком: tcp://адреса:22000") },
    )
}

@Composable
fun NewDeviceScreen(model: AppViewModel, initial: Screen.NewDevice) {
    var id by remember { mutableStateOf(initial.id) }
    var name by remember { mutableStateOf(initial.name) }
    var addresses by remember { mutableStateOf("dynamic") }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> result.contents?.let { id = it.trim() } }

    SubScreen("Новий пристрій", model::back) {
        Button({
            scanner.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(false),
            )
        }) { Text("Сканувати QR-код") }
        Hint("На сервері код відкривається у вебінтерфейсі: Дії → Показати ID.")
        OutlinedTextField(
            id,
            { id = it },
            Modifier.fillMaxWidth(),
            label = { Text("ID пристрою") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        )
        DeviceFields(name, { name = it }, addresses, { addresses = it })
        Button(
            {
                model.act(onDone = { model.openTab(Screen.Devices) }) {
                    val normalized = normalizeDeviceId(id.trim()) ?: throw IOException("Це не схоже на ID пристрою Syncthing")
                    if (devices().any { it.id == normalized }) throw IOException("Цей пристрій уже додано")
                    addDevice(normalized, name.trim().ifEmpty { normalized.take(7) }, parseAddresses(addresses))
                }
            },
            Modifier.fillMaxWidth(),
            enabled = id.isNotBlank() && model.snapshot != null && !model.busy,
        ) { Text("Додати пристрій") }
        Hint("Після цього підтверди телефон і на тому пристрої.")
    }
}

@Composable
fun MyCodeScreen(model: AppViewModel) {
    val context = LocalContext.current
    val me = model.snapshot?.me
    SubScreen("Код цього телефона", model::back) {
        if (me == null) {
            Hint("Код з'явиться, коли синхронізація запрацює.")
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
            OutlinedButton({ context.copyText(me.id); model.say("ID скопійовано") }) { Text("Скопіювати") }
        }
        Hint("ID не є секретом: щоб з'єднатися, обидва пристрої мають додати один одного.")
    }
}

private fun qrCode(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
    val pixels = IntArray(matrix.width * matrix.height) {
        if (matrix.get(it % matrix.width, it / matrix.width)) 0xFF0E1113.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
}
