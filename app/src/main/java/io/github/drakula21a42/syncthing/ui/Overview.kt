package io.github.drakula21a42.syncthing.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.drakula21a42.syncthing.Blocker
import io.github.drakula21a42.syncthing.Conditions
import io.github.drakula21a42.syncthing.CoreService
import io.github.drakula21a42.syncthing.CoreState
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Snapshot
import io.github.drakula21a42.syncthing.Tone
import io.github.drakula21a42.syncthing.files
import io.github.drakula21a42.syncthing.plural

private enum class Link { SOLID, MOVING, BROKEN }

/**
 * Головна картка: телефон, пристрої та зв'язок між ними. Лінія суцільна, коли
 * все на місці, рухається під час передавання й розірвана, коли зв'язку немає.
 */
@Composable
fun Overview(state: CoreState, data: Snapshot?, onAddDevice: () -> Unit, onAddFolder: () -> Unit) {
    val context = LocalContext.current
    val folders = data?.folders.orEmpty()
    val devices = data?.devices.orEmpty()
    val failed = folders.count { it.tone == Tone.ERROR }
    val active = folders.count { it.tone == Tone.ACTIVE }
    val waiting = folders.count { it.tone == Tone.WAIT }
    val online = devices.count { it.connection?.connected == true }

    val (title, detail) = when {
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
    val link = when {
        state !is CoreState.Running || online == 0 -> Link.BROKEN
        active > 0 -> Link.MOVING
        else -> Link.SOLID
    }
    val bad = state is CoreState.Failed || failed > 0
    val colors = MaterialTheme.colorScheme
    val container = if (bad) colors.errorContainer else colors.primaryContainer
    val onContainer = if (bad) colors.onErrorContainer else colors.onPrimaryContainer

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(container).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        val peer = when {
            devices.size == 1 -> devices.first().device.name
            devices.isEmpty() -> null
            else -> "$online з ${devices.size} у мережі"
        }
        LinkGraphic(link, peer, onContainer, container)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = onContainer, style = MaterialTheme.typography.headlineMedium)
            Text(detail, color = onContainer.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyLarge)
        }
        val action: Pair<String, () -> Unit>? = when {
            state is CoreState.Stopped -> "Увімкнути" to { CoreService.enable(context) }
            state is CoreState.Waiting -> "Синхронізувати зараз" to { Conditions.override.value = true }
            state !is CoreState.Running || data == null -> null
            devices.isEmpty() -> "Додати пристрій" to onAddDevice
            folders.isEmpty() -> "Додати папку" to onAddFolder
            else -> null
        }
        if (action != null) {
            Button(
                action.second,
                colors = ButtonDefaults.buttonColors(containerColor = onContainer, contentColor = container),
            ) { Text(action.first) }
        }
    }
}

@Composable
private fun LinkGraphic(link: Link, peer: String?, ink: Color, paper: Color) {
    val phase = if (link == Link.MOVING) {
        val shift by rememberInfiniteTransition(label = "link").animateFloat(
            0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "shift",
        )
        shift
    } else {
        0f
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Node(R.drawable.ic_phone, ink, paper, solid = true)
        Canvas(Modifier.weight(1f).height(4.dp).padding(horizontal = 6.dp)) {
            val y = size.height / 2
            val stroke = 4.dp.toPx()
            val dash = 10.dp.toPx()
            val effect = when (link) {
                Link.SOLID -> null
                Link.MOVING -> PathEffect.dashPathEffect(floatArrayOf(dash, dash), -phase * dash * 2)
                Link.BROKEN -> PathEffect.dashPathEffect(floatArrayOf(1f, dash), 0f)
            }
            drawLine(
                ink.copy(alpha = if (link == Link.BROKEN) 0.45f else 1f),
                Offset(stroke / 2, y), Offset(size.width - stroke / 2, y),
                strokeWidth = stroke, cap = StrokeCap.Round, pathEffect = effect,
            )
        }
        Node(R.drawable.ic_dns, ink, paper, solid = link != Link.BROKEN)
        if (peer != null) {
            Text(
                peer,
                Modifier.padding(start = 12.dp).weight(1f, fill = false),
                color = ink,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Node(icon: Int, ink: Color, paper: Color, solid: Boolean) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(if (solid) ink else ink.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(24.dp), tint = if (solid) paper else ink) }
}
