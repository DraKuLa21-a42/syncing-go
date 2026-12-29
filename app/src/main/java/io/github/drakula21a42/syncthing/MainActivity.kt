package io.github.drakula21a42.syncthing

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) CoreService.start(this)
        setContent { AppTheme { Surface(Modifier.fillMaxSize()) { MainScreen() } } }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun MainScreen() {
    val context = LocalContext.current
    val state by Core.state.collectAsStateWithLifecycle()
    var hasAccess by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    // Дозвіл надається в системних налаштуваннях, тож перевіряємо його після повернення.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAccess = Environment.isExternalStorageManager() }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Перевірка на цьому телефоні", style = MaterialTheme.typography.headlineSmall)
        CoreSection(context, state)
        AccessSection(context, hasAccess)
        if (hasAccess) MessengersSection(context, state)
        LogSection(context)
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun CoreSection(context: Context, state: CoreState) = Section("Ядро Syncthing") {
    when (state) {
        CoreState.Stopped -> Text("Зупинено")
        CoreState.Starting -> Text("Запускається…")
        is CoreState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
        is CoreState.Running -> {
            Text("Працює, версія ${state.status.version}")
            Text("ID цього пристрою", style = MaterialTheme.typography.labelMedium)
            SelectionContainer {
                Text(state.status.deviceId, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (state == CoreState.Stopped) {
        Button({ CoreService.start(context) }) { Text("Запустити") }
    } else {
        OutlinedButton({ CoreService.stop(context) }) { Text("Зупинити") }
    }
}

@Composable
private fun AccessSection(context: Context, granted: Boolean) = Section("Доступ до файлів") {
    if (granted) {
        Text("Дозвіл на всі файли надано")
    } else {
        Text("Щоб бачити медіа месенджерів, потрібен дозвіл на керування всіма файлами.")
        Button({
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            context.startActivity(intent)
        }) { Text("Надати дозвіл") }
    }
}

@Composable
private fun MessengersSection(context: Context, state: CoreState) = Section("Папки месенджерів") {
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<MessengerProbe.Result>?>(null) }
    val coreReady = state is CoreState.Running

    fun probe() {
        if (running) return
        running = true
        scope.launch {
            results = withContext(Dispatchers.IO) {
                MessengerProbe.run(if (coreReady) Core.api(context) else null)
                    .also { Log.i(Core.TAG, "probe:\n" + MessengerProbe.report(it)) }
            }
            running = false
        }
    }
    LaunchedEffect(coreReady) { if (coreReady) probe() }

    results?.forEach { result ->
        Text(result.messenger, style = MaterialTheme.typography.titleSmall)
        if (result.folders.isEmpty()) Text("Папок не знайдено", style = MaterialTheme.typography.bodyMedium)
        result.folders.forEach {
            val core = when (it.coreSees) { true -> "ядро бачить"; false -> "ядро не бачить"; null -> "ядро не перевірено" }
            Text(
                "${it.path}\nФайлів: ${it.files}${if (it.truncated) "+" else ""}, $core",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    Button({ probe() }, enabled = !running) { Text(if (running) "Перевіряю…" else "Перевірити ще раз") }
    results?.let { found ->
        OutlinedButton({
            val header = "Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n"
            copy(context, header + MessengerProbe.report(found))
        }) { Text("Скопіювати звіт") }
        Text("У звіті лише шляхи папок і кількість файлів.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LogSection(context: Context) = Section("Журнал ядра") {
    val log by Core.log.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    TextButton({ open = !open }) { Text(if (open) "Сховати" else "Показати") }
    if (open) {
        OutlinedButton({ copy(context, log.joinToString("\n")) }) { Text("Скопіювати журнал") }
        Text(
            log.takeLast(60).joinToString("\n"),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Syncthing", text))
}
