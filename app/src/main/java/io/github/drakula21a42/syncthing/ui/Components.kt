package io.github.drakula21a42.syncthing.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.drakula21a42.syncthing.Device
import io.github.drakula21a42.syncthing.FolderType
import io.github.drakula21a42.syncthing.Tone

private val Block = RoundedCornerShape(18.dp)

/** Екран другого рівня: заголовок, повернення назад і вміст, що прокручується. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubScreen(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    bottom: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                },
                actions = actions,
            )
        },
        bottomBar = bottom,
    ) { padding -> ScrollColumn(padding, content) }
}

@Composable
fun ScrollColumn(padding: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** Група рядків на спільному тлі. */
@Composable
fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(
                title,
                Modifier.padding(start = 4.dp, top = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Surface(Modifier.fillMaxWidth(), shape = Block, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(content = content)
        }
    }
}

@Composable
fun Line(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    progress: Float? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column((if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            leading?.invoke()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, color = subtitleColor, style = MaterialTheme.typography.bodyMedium)
            }
            trailing?.invoke()
        }
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
fun SwitchLine(title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Box(Modifier.toggleable(checked, enabled, Role.Switch, onChange)) {
        Line(title, subtitle, trailing = { Switch(checked, onCheckedChange = null, enabled = enabled) })
    }
}

@Composable
fun CheckLine(title: String, subtitle: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Box(Modifier.toggleable(checked, enabled, Role.Checkbox, onChange)) {
        Line(title, subtitle, leading = { Checkbox(checked, onCheckedChange = null, enabled = enabled) })
    }
}

@Composable
fun Dot(tone: Tone) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(tone.color()))
}

@Composable
fun Hint(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
fun FolderTypeChoice(selected: FolderType, onSelect: (FolderType) -> Unit) {
    Group("Напрямок") {
        FolderType.entries.forEach { type ->
            Box(Modifier.selectable(type == selected, role = Role.RadioButton, onClick = { onSelect(type) })) {
                Line(type.title(), type.explanation(), leading = { RadioButton(type == selected, onClick = null) })
            }
        }
    }
}

fun FolderType.title() = when (this) {
    FolderType.SEND_RECEIVE -> "В обидва боки"
    FolderType.SEND_ONLY -> "Лише надсилати"
    FolderType.RECEIVE_ONLY -> "Лише отримувати"
}

private fun FolderType.explanation() = when (this) {
    FolderType.SEND_RECEIVE -> "Зміни з телефона й інших пристроїв об'єднуються"
    FolderType.SEND_ONLY -> "Чужі зміни не потрапляють на телефон"
    FolderType.RECEIVE_ONLY -> "Зміни на телефоні нікуди не надсилаються"
}

@Composable
fun DeviceChoice(devices: List<Device>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    if (devices.isEmpty()) {
        Hint("Пристроїв ще немає. Папку можна додати зараз, а поділитися нею пізніше.")
        return
    }
    Group("З ким ділитися") {
        devices.forEach { device ->
            CheckLine(device.name, checked = device.id in selected) { on ->
                onChange(if (on) selected + device.id else selected - device.id)
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton({ onDismiss(); onConfirm() }) { Text(confirm, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Скасувати") } },
    )
}

fun Context.copyText(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Syncthing", text))
}

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}
