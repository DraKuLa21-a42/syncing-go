package io.github.drakula21a42.syncthing.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.Core
import io.github.drakula21a42.syncthing.CoreService
import io.github.drakula21a42.syncthing.CoreState
import io.github.drakula21a42.syncthing.Screen
import io.github.drakula21a42.syncthing.Settings

@Composable
fun PreferencesTab(model: AppViewModel) {
    val context = LocalContext.current
    val settings = remember { Settings.of(context) }
    val enabled by settings.enabled.flow.collectAsStateWithLifecycle()
    val wifiOnly by settings.wifiOnly.flow.collectAsStateWithLifecycle()
    val chargingOnly by settings.chargingOnly.flow.collectAsStateWithLifecycle()
    val autostart by settings.autostart.flow.collectAsStateWithLifecycle()
    val state by Core.state.collectAsStateWithLifecycle()
    var unrestricted by remember { mutableStateOf(ignoresBattery(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { unrestricted = ignoresBattery(context) }

    Text("Налаштування", Modifier.padding(start = 4.dp, top = 20.dp), style = MaterialTheme.typography.headlineMedium)
    Group {
        SwitchLine("Синхронізація", if (enabled) "Увімкнено" else "Вимкнено", enabled) { on ->
            if (on) CoreService.enable(context) else CoreService.disable(context)
        }
    }
    Group("Коли синхронізувати") {
        SwitchLine("Лише через Wi‑Fi", "Не витрачати мобільний інтернет", wifiOnly, onChange = settings.wifiOnly::set)
        SwitchLine("Лише під час заряджання", null, chargingOnly, onChange = settings.chargingOnly::set)
        SwitchLine("Після перезавантаження", "Запускатися автоматично", autostart, onChange = settings.autostart::set)
    }
    Group("Робота у фоні") {
        if (unrestricted) {
            Line("Обмеження батареї вимкнено", "Android не зупинятиме синхронізацію")
        } else {
            Line(
                "Дозволити роботу у фоні",
                "Без цього Android може зупиняти синхронізацію",
                onClick = { requestUnrestricted(context) },
            )
        }
    }
    UpdateSettings(model)
    Group("Про застосунок") {
        Line("Журнал ядра", "Знадобиться, якщо щось не працює", onClick = { model.open(Screen.Journal) })
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
        Line("Версія $version", (state as? CoreState.Running)?.let { "Ядро Syncthing ${it.version}" })
    }
}

private fun ignoresBattery(context: Context) =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

@SuppressLint("BatteryLife")
private fun requestUnrestricted(context: Context) {
    context.startActivity(
        Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
    )
}

@Composable
fun JournalScreen(model: AppViewModel) {
    val context = LocalContext.current
    val log by Core.log.collectAsStateWithLifecycle()
    SubScreen(
        "Журнал ядра",
        model::back,
        actions = {
            TextButton({ context.copyText(log.joinToString("\n")); model.say("Журнал скопійовано") }) { Text("Скопіювати") }
        },
    ) {
        if (log.isEmpty()) Hint("Записів ще немає.")
        SelectionContainer {
            Text(log.joinToString("\n"), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
}
