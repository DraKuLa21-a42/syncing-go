package io.github.drakula21a42.syncthing.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.drakula21a42.syncthing.R
import io.github.drakula21a42.syncthing.Settings
import io.github.drakula21a42.syncthing.Tone

data class Permissions(val files: Boolean, val background: Boolean, val notifications: Boolean)

fun permissions(context: Context) = Permissions(
    files = Environment.isExternalStorageManager(),
    background = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName),
    notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
)

@SuppressLint("BatteryLife")
fun Context.requestBackground() {
    startActivity(Intent(SystemSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
}

/** Перший запуск: пояснює кожен дозвіл до того, як його попросить система. */
@Composable
fun WelcomeScreen() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(permissions(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = permissions(context) }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = permissions(context)
    }

    Scaffold(
        bottomBar = { BottomAction("Продовжити", enabled = true) { Settings.of(context).onboarded.set(true) } },
    ) { padding ->
        ScrollColumn(padding) {
            Column(Modifier.padding(start = 12.dp, top = 40.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppMark()
                Text("Syncing Go", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Однакові файли на телефоні, комп'ютері та сервері. Напряму між пристроями, без хмари.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            Group("Дозволи") {
                Permission("Доступ до файлів", "Потрібен, щоб читати й записувати папки", R.drawable.ic_folder, granted.files) {
                    context.requestFileAccess()
                }
                Permission("Робота у фоні", "Синхронізація без відкритого застосунку", R.drawable.ic_battery, granted.background) {
                    context.requestBackground()
                }
                Permission("Сповіщення", "Стан синхронізації та нові версії", R.drawable.ic_notifications, granted.notifications) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }
        }
    }
}

@Composable
private fun Permission(title: String, text: String, icon: Int, granted: Boolean, request: () -> Unit) {
    Line(
        title,
        text,
        icon = icon,
        onClick = if (granted) null else request,
        trailing = { if (granted) ToneIcon(Tone.OK) else Chevron() },
    )
}

@Composable
fun AppMark() {
    Box(
        Modifier.size(72.dp).clip(RoundedCornerShape(22.dp)).background(Color(0xFF2446D8)),
        contentAlignment = Alignment.Center,
    ) { Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(108.dp)) }
}
