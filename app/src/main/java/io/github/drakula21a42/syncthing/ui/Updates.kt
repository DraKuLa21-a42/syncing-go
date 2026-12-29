package io.github.drakula21a42.syncthing.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.MaterialTheme
import io.github.drakula21a42.syncthing.AppViewModel
import io.github.drakula21a42.syncthing.Settings
import io.github.drakula21a42.syncthing.UpdateState
import io.github.drakula21a42.syncthing.Updater
import io.github.drakula21a42.syncthing.formatBytes
import kotlinx.coroutines.launch

/** Рядок оновлення. На головному екрані видно лише тоді, коли є що робити. */
@Composable
fun UpdateLine(model: AppViewModel, always: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Updater.state.collectAsStateWithLifecycle()
    when (val current = state) {
        is UpdateState.Available -> Line(
            "Оновити до ${current.release.version}",
            current.problem ?: formatBytes(current.release.size),
            subtitleColor = if (current.problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = {
                if (Updater.canInstall(context)) {
                    model.update(current.release)
                } else {
                    model.say("Дозволь встановлення з цього джерела й натисни ще раз")
                    Updater.requestInstallPermission(context)
                }
            },
        )
        is UpdateState.Downloading -> Line("Завантажую ${current.release.version}", progress = current.progress)
        is UpdateState.Installing -> Line("Встановлюю ${current.release.version}", "Застосунок закриється на кілька секунд")
        UpdateState.Checking -> if (always) Line("Перевіряю оновлення")
        UpdateState.Current -> if (always) {
            Line("Перевірити оновлення", "Новіших версій не знайдено", onClick = { scope.launch { Updater.check(context) } })
        }
        is UpdateState.CheckFailed -> if (always) {
            Line("Перевірити оновлення", current.message, onClick = { scope.launch { Updater.check(context) } })
        }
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
    Group("Оновлення") {
        UpdateLine(model, always = true)
        SwitchLine("Оновлюватися автоматично", "Через Wi‑Fi, коли застосунок закритий", auto) { on ->
            settings.autoUpdate.set(on)
            if (on && !Updater.canInstall(context)) Updater.requestInstallPermission(context)
        }
    }
}
