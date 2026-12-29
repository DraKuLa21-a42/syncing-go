package io.github.drakula21a42.syncthing.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.Core
import io.github.drakula21a42.syncthing.CoreService
import io.github.drakula21a42.syncthing.CoreState
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Screen
import io.github.drakula21a42.syncthing.Settings
import io.github.drakula21a42.syncthing.ThemeMode
import io.github.drakula21a42.syncthing.Tone

private const val SOURCE_URL = "https://github.com/DraKuLa21-a42/syncthing-android-client"

private fun ThemeMode.title() = when (this) {
    ThemeMode.SYSTEM -> "Як у системі"
    ThemeMode.LIGHT -> "Світла"
    ThemeMode.DARK -> "Темна"
}

@Composable
fun PreferencesTab(model: AppViewModel) {
    val context = LocalContext.current
    val settings = remember { Settings.of(context) }
    val enabled by settings.enabled.flow.collectAsStateWithLifecycle()
    val wifiOnly by settings.wifiOnly.flow.collectAsStateWithLifecycle()
    val chargingOnly by settings.chargingOnly.flow.collectAsStateWithLifecycle()
    val autostart by settings.autostart.flow.collectAsStateWithLifecycle()
    val theme by settings.theme.collectAsStateWithLifecycle()
    val systemColors by settings.systemColors.flow.collectAsStateWithLifecycle()
    val state by Core.state.collectAsStateWithLifecycle()
    var background by remember { mutableStateOf(permissions(context).background) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { background = permissions(context).background }
    var choosingTheme by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }

    Group("Синхронізація") {
        SwitchLine("Синхронізація", if (enabled) "Увімкнено" else "Вимкнено", enabled, icon = R.drawable.ic_sync) { on ->
            if (on) CoreService.enable(context) else CoreService.disable(context)
        }
        SwitchLine(
            "Лише через Wi-Fi", "Без мобільного інтернету", wifiOnly,
            icon = R.drawable.ic_wifi, onChange = settings.wifiOnly::set,
        )
        SwitchLine(
            "Лише під час заряджання", null, chargingOnly,
            icon = R.drawable.ic_battery_charging_full, onChange = settings.chargingOnly::set,
        )
        SwitchLine(
            "Автозапуск", "Після перезавантаження телефона", autostart,
            icon = R.drawable.ic_power_settings_new, onChange = settings.autostart::set,
        )
        if (!background) {
            Line(
                "Дозволити роботу у фоні",
                "Зараз система може зупиняти синхронізацію",
                icon = R.drawable.ic_battery,
                onClick = { context.requestBackground() },
                trailing = { ToneIcon(Tone.WAIT) },
            )
        }
    }
    UpdateSettings(model)
    Group("Вигляд") {
        Line("Тема", theme.title(), icon = R.drawable.ic_contrast, onClick = { choosingTheme = true })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchLine(
                "Кольори системи", "Палітра з шпалер телефона", systemColors,
                icon = R.drawable.ic_palette, onChange = settings.systemColors::set,
            )
        }
    }
    val me = model.snapshot?.me
    Group("Про застосунок") {
        if (me != null) Line("Назва пристрою", me.name, icon = R.drawable.ic_edit, onClick = { renaming = true })
        Line("Журнал", "Подробиці роботи синхронізації", icon = R.drawable.ic_article, onClick = { model.open(Screen.Journal) })
        Line("Вихідний код", "GitHub", icon = R.drawable.ic_code, onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
        })
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        val core = (state as? CoreState.Running)?.version
        Line("Syncing Go $version", if (core != null) "На основі Syncthing $core" else "На основі Syncthing", icon = R.drawable.ic_info)
    }

    if (choosingTheme) {
        AlertDialog(
            onDismissRequest = { choosingTheme = false },
            title = { Text("Тема") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                .selectable(mode == theme, role = Role.RadioButton) {
                                    settings.setTheme(mode)
                                    choosingTheme = false
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(mode == theme, onClick = null)
                            Text(mode.title(), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton({ choosingTheme = false }) { Text("Закрити") } },
        )
    }
    if (renaming && me != null) {
        var name by remember { mutableStateOf(me.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Назва пристрою") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(
                    { model.act(onDone = { renaming = false }) { setDeviceName(me.id, name.trim()) } },
                    enabled = name.isNotBlank() && !model.busy,
                ) { Text("Зберегти") }
            },
            dismissButton = { TextButton({ renaming = false }) { Text("Скасувати") } },
        )
    }
}

@Composable
fun JournalScreen(model: AppViewModel) {
    val context = LocalContext.current
    val log by Core.log.collectAsStateWithLifecycle()
    SubScreen(
        "Журнал",
        model::back,
        actions = {
            IconButton({ context.copyText(log.joinToString("\n")); model.say("Журнал скопійовано") }) {
                Icon(painterResource(R.drawable.ic_content_copy), "Скопіювати журнал")
            }
        },
    ) {
        if (log.isEmpty()) Hint("Записів ще немає.")
        SelectionContainer {
            Text(log.joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}
