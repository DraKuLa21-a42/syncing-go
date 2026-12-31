package io.github.drakula21a42.syncthing

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class Release(val version: String, val code: Int, val url: String, val size: Long, val sha256: String?)

sealed interface UpdateState {
    data object Current : UpdateState
    data object Checking : UpdateState
    data class Available(val release: Release, val problem: String? = null) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data class Installing(val release: Release) : UpdateState
    data class CheckFailed(val message: String) : UpdateState
}

/**
 * Оновлення з GitHub Releases.
 *
 * Android приймає оновлення, лише якщо воно підписане тим самим ключем, тому
 * підмінений файл не встановиться, навіть якщо його вдасться підсунути.
 */
object Updater {
    private const val CHANNEL = "updates"
    private const val NOTIFICATION = 2
    private const val CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L
    private const val STALE_MS = 60 * 60 * 1000L

    val state = MutableStateFlow<UpdateState>(UpdateState.Current)

    @Volatile var uiVisible = false
    @Volatile private var checkedAt = 0L
    @Volatile private var attemptedAt = 0L
    private val lock = Mutex()

    /**
     * Цикл у фоновій службі. Перевіряє GitHub двічі на добу, а умови для
     * встановлення щохвилини, щоб зміна мережі чи налаштувань діяла одразу.
     */
    suspend fun watch(context: Context) {
        val settings = Settings.of(context)
        delay(30_000)
        while (true) {
            val now = System.currentTimeMillis()
            if (now - checkedAt > CHECK_INTERVAL_MS && now - attemptedAt > STALE_MS) check(context)
            val found = state.value as? UpdateState.Available
            // Після невдачі нова спроба лише з наступною перевіркою, щоб не витрачати трафік.
            if (found != null && found.problem == null) {
                if (settings.autoUpdate.flow.value && canInstall(context)) {
                    val network = settings.updateAnyNetwork.flow.value || unmetered(context)
                    // Встановлення закриває застосунок, тому не робимо цього під руками в користувача.
                    if (network && !uiVisible) install(context, found.release)
                } else {
                    notifyAvailable(context, found.release)
                }
            }
            delay(BuildConfig.UPDATE_TICK_MS)
        }
    }

    suspend fun checkIfStale(context: Context) {
        if (System.currentTimeMillis() - checkedAt > STALE_MS) check(context)
    }

    suspend fun check(context: Context) {
        if (!lock.tryLock()) return
        try {
            state.value = UpdateState.Checking
            attemptedAt = System.currentTimeMillis()
            val latest = withContext(Dispatchers.IO) { runCatching { fetchLatest() } }
            latest.onSuccess { release ->
                checkedAt = System.currentTimeMillis()
                val fresh = release != null && release.code > installedCode(context)
                state.value = if (fresh) UpdateState.Available(release!!) else UpdateState.Current
            }.onFailure {
                Log.w(Core.TAG, "не вдалося перевірити оновлення", it)
                state.value = UpdateState.CheckFailed("Не вдалося перевірити оновлення")
            }
        } finally {
            lock.unlock()
        }
    }

    suspend fun install(context: Context, release: Release) {
        if (!lock.tryLock()) return
        try {
            state.value = UpdateState.Downloading(release, 0f)
            withContext(Dispatchers.IO) {
                val apk = download(context, release)
                state.value = UpdateState.Installing(release)
                commit(context, apk)
                apk.delete()
            }
        } catch (e: IOException) {
            Log.w(Core.TAG, "оновлення не вдалося", e)
            state.value = UpdateState.Available(release, e.message ?: "Не вдалося завантажити оновлення")
        } finally {
            lock.unlock()
        }
    }

    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(context: Context) {
        context.startActivity(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
    }

    private fun installedCode(context: Context) =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    private fun open(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "syncing-go")
        return connection
    }

    /** Номер збірки, останнє число версії, збігається з versionCode. */
    private fun fetchLatest(): Release? {
        val connection = open(BuildConfig.UPDATE_URL)
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            val json = JSONObject(connection.inputStream.bufferedReader().readText())
            val version = json.getString("tag_name").removePrefix("v")
            val code = version.substringAfterLast('.').toIntOrNull() ?: return null
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
            return Release(
                version = version,
                code = code,
                url = apk.getString("browser_download_url"),
                size = apk.getLong("size"),
                sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun download(context: Context, release: Release): File {
        val target = File(context.cacheDir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = open(release.url)
        try {
            if (connection.responseCode != 200) throw IOException("Сервер відповів помилкою ${connection.responseCode}")
            var received = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        received += count
                        state.value = UpdateState.Downloading(release, (received.toFloat() / release.size).coerceIn(0f, 1f))
                    }
                }
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (received != release.size || (release.sha256 != null && sha256 != release.sha256)) {
                target.delete()
                throw IOException("Файл оновлення пошкоджений, спробуйте ще раз")
            }
            return target
        } finally {
            connection.disconnect()
        }
    }

    private fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        // Залишки попередніх спроб займають місце й можуть вичерпати ліміт сесій.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getBroadcast(context, id, Intent(context, UpdateReceiver::class.java), flags)
            session.commit(result.intentSender)
        }
    }

    private fun unmetered(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.getNetworkCapabilities(manager.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    private fun notifyAvailable(context: Context, release: Release) {
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        if (prefs.getInt("notified", 0) >= release.code) return
        notify(context, "Доступна версія ${release.version}", Intent(context, MainActivity::class.java))
        prefs.edit().putInt("notified", release.code).apply()
    }

    fun notify(context: Context, title: String, open: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Оновлення", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val intent = PendingIntent.getActivity(
            context, NOTIFICATION, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            NOTIFICATION,
            Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_update)
                .setContentTitle(title)
                .setContentText("Торкніться, щоб оновити")
                .setContentIntent(intent)
                .setAutoCancel(true)
                .setGroup(CHANNEL)
                .build(),
        )
    }
}

/** Відповідь системного встановлювача. Після успіху процес уже замінено, тож сюди доходять лише інші випадки. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_SUCCESS) return
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            if (Updater.uiVisible) {
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } else {
                Updater.notify(context, "Оновлення готове до встановлення", confirm)
            }
            return
        }
        Log.w(Core.TAG, "встановлення: $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        val release = (Updater.state.value as? UpdateState.Installing)?.release ?: return
        val problem = when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> null
            PackageInstaller.STATUS_FAILURE_STORAGE -> "Бракує місця для оновлення"
            PackageInstaller.STATUS_FAILURE_CONFLICT -> "Оновлення підписане іншим ключем"
            else -> "Android не встановив оновлення"
        }
        Updater.state.value = UpdateState.Available(release, problem)
    }
}
