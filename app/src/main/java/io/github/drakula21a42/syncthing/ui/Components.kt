package io.github.drakula21a42.syncthing.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.drakula21a42.syncthing.Device
import io.github.drakula21a42.syncthing.FolderType
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Tone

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
                    IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_back), "Назад") }
                },
                actions = actions,
            )
        },
        bottomBar = bottom,
    ) { padding -> ScrollColumn(padding, content = content) }
}

@Composable
fun ScrollColumn(padding: PaddingValues, bottomSpace: Int = 32, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp).padding(top = 4.dp, bottom = bottomSpace.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}

/** Головна дія екрана, закріплена внизу. */
@Composable
fun BottomAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick,
        Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(16.dp).heightIn(min = 52.dp),
        enabled = enabled,
    ) { Text(text) }
}

/** Список пов'язаних рядків: зовні велике заокруглення, між рядками вузький проміжок. */
@Composable
fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(
                title,
                Modifier.padding(start = 12.dp, top = 4.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
fun Tile(@DrawableRes icon: Int, container: Color = MaterialTheme.colorScheme.secondaryContainer, content: Color = MaterialTheme.colorScheme.onSecondaryContainer) {
    Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(container), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = content)
    }
}

@Composable
fun Line(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    progress: Float? = null,
    danger: Boolean = false,
    @DrawableRes icon: Int? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (icon != null) {
                if (danger) {
                    Tile(icon, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                } else {
                    Tile(icon)
                }
            }
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle != null) Text(subtitle, color = subtitleColor, style = MaterialTheme.typography.bodyMedium)
            }
            trailing?.invoke()
        }
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
fun SwitchLine(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
    onChange: (Boolean) -> Unit,
) {
    Box(Modifier.toggleable(checked, enabled, Role.Switch, onChange)) {
        Line(title, subtitle, icon = icon, trailing = { Switch(checked, onCheckedChange = null, enabled = enabled) })
    }
}

@Composable
fun CheckLine(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
    onChange: (Boolean) -> Unit,
) {
    Box(Modifier.toggleable(checked, enabled, Role.Checkbox, onChange)) {
        Line(title, subtitle, icon = icon, trailing = { Checkbox(checked, onCheckedChange = null, enabled = enabled) })
    }
}

@Composable
fun ToneIcon(tone: Tone) {
    Icon(painterResource(tone.icon()), null, Modifier.size(24.dp), tint = tone.color())
}

@Composable
fun Chevron() {
    Icon(painterResource(R.drawable.ic_chevron_right), null, tint = MaterialTheme.colorScheme.outline)
}

@Composable
fun Hint(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 12.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** Повідомлення, яке чекає на рішення. */
@Composable
fun Notice(title: String, text: String?, @DrawableRes icon: Int, actions: @Composable RowScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Tile(icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (text != null) {
                    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

@Composable
fun EmptyState(@DrawableRes icon: Int, title: String, text: String, action: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(onClick, Modifier.padding(top = 10.dp)) { Text(action) }
    }
}

@Composable
fun FolderTypeChoice(selected: FolderType, onSelect: (FolderType) -> Unit) {
    Group("Напрямок синхронізації") {
        FolderType.entries.forEach { type ->
            Box(Modifier.selectable(type == selected, role = Role.RadioButton, onClick = { onSelect(type) })) {
                Line(
                    type.title(),
                    type.explanation(),
                    icon = type.icon(),
                    trailing = { RadioButton(type == selected, onClick = null) },
                )
            }
        }
    }
}

fun FolderType.title() = when (this) {
    FolderType.SEND_RECEIVE -> "Двостороння"
    FolderType.SEND_ONLY -> "Лише надсилання"
    FolderType.RECEIVE_ONLY -> "Лише отримання"
}

fun FolderType.icon() = when (this) {
    FolderType.SEND_RECEIVE -> R.drawable.ic_swap_horiz
    FolderType.SEND_ONLY -> R.drawable.ic_upload
    FolderType.RECEIVE_ONLY -> R.drawable.ic_download
}

private fun FolderType.explanation() = when (this) {
    FolderType.SEND_RECEIVE -> "Зміни на всіх пристроях об'єднуються"
    FolderType.SEND_ONLY -> "Зміни з інших пристроїв не застосовуються тут"
    FolderType.RECEIVE_ONLY -> "Локальні зміни не надсилаються"
}

@Composable
fun DeviceChoice(devices: List<Device>, selected: Set<String>, onChange: (Set<String>) -> Unit) {
    if (devices.isEmpty()) {
        Hint("Пристроїв ще немає. Папку можна додати зараз, а під'єднати до пристрою пізніше.")
        return
    }
    Group("Синхронізувати з") {
        devices.forEach { device ->
            CheckLine(device.name, checked = device.id in selected, icon = R.drawable.ic_dns) { on ->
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
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Syncing Go", text))
}

fun Context.shareText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, null))
}

fun Context.requestFileAccess() {
    startActivity(
        Intent(SystemSettings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")),
    )
}
