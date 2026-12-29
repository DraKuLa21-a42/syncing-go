package io.github.drakula21a42.syncthing.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Settings
import io.github.drakula21a42.syncthing.UpdateState
import io.github.drakula21a42.syncthing.Updater
import io.github.drakula21a42.syncthing.formatBytes
import kotlinx.coroutines.launch

private const val ICON = R.drawable.ic_update

/** Рядок оновлення. На головному екрані видно лише тоді, коли є що робити. */
@Composable
fun UpdateLine(model: AppViewModel, always: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsStateWithLifecycle()
    val check: () -> Unit = { scope.launch { Updater.check(context) } }
    when (val current = state) {
        is UpdateState.Available -> Line(
            "Оновити до ${current.release.version}",
            current.problem ?: "Нова версія, ${formatBytes(current.release.size)}",
            subtitleColor = if (current.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            icon = ICON,
            onClick = {
                if (Updater.canInstall(context)) {
                    model.update(current.release)
                } else {
                    model.say("Дозвольте встановлення з цього джерела й натисніть ще раз")
                    Updater.requestInstallPermission(context)
                }
            },
            trailing = { Chevron() },
        )
        is UpdateState.Downloading -> Line("Завантаження ${current.release.version}", progress = current.progress, icon = ICON)
        is UpdateState.Installing ->
            Line("Встановлення ${current.release.version}", "Застосунок закриється на кілька секунд", icon = ICON)
        UpdateState.Checking -> if (always) Line("Перевірка оновлень", icon = ICON)
        UpdateState.Current -> if (always) Line("Перевірити оновлення", "Встановлено останню версію", icon = ICON, onClick = check)
        is UpdateState.CheckFailed -> if (always) Line("Перевірити оновлення", current.message, icon = ICON, onClick = check)
    }
}

@Composable
fun UpdateBanner(model: AppViewModel) {
    val state by Updater.state.collectAsStateWithLifecycle()
    if (state is UpdateState.Available || state is UpdateState.Downloading || state is UpdateState.Installing) {
        Group { UpdateLine(model, always = false) }
    }
}

@Composable
fun UpdateSettings(model: AppViewModel) {
    val context = LocalContext.current
    val settings = Settings.of(context)
    val auto by settings.autoUpdate.flow.collectAsStateWithLifecycle()
    val anyNetwork by settings.updateAnyNetwork.flow.collectAsStateWithLifecycle()
    Group("Оновлення") {
        UpdateLine(model, always = true)
        SwitchLine("Автоматичне оновлення", "Коли застосунок закритий", auto, icon = R.drawable.ic_restart_alt) { on ->
            settings.autoUpdate.set(on)
            if (on && !Updater.canInstall(context)) Updater.requestInstallPermission(context)
        }
        if (auto) {
            SwitchLine(
                "Оновлення через усі мережі",
                if (anyNetwork) "Wi-Fi та мобільний інтернет" else "Зараз лише Wi-Fi",
                anyNetwork,
                icon = R.drawable.ic_wifi,
                onChange = settings.updateAnyNetwork::set,
            )
        }
    }
}
