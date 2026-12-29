package io.github.drakula21a42.syncthing

import android.content.Context
import android.os.Build
import android.os.Process
import android.provider.Settings.Global
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow

sealed interface CoreState {
    data object Stopped : CoreState
    data object Starting : CoreState
    data class Waiting(val blocker: Blocker) : CoreState
    data class Running(val myId: String, val version: String) : CoreState
    data class Failed(val message: String) : CoreState
}

/** Шляхи, середовище запуску та спільний стан ядра. */
object Core {
    const val TAG = "STClient"
    private const val BINARY = "libsyncthing.so"
    private const val MAX_LOG_LINES = 200

    val state = MutableStateFlow<CoreState>(CoreState.Stopped)
    val log = MutableStateFlow<List<String>>(emptyList())

    fun appendLog(line: String) {
        log.value = (log.value + line).takeLast(MAX_LOG_LINES)
    }

    fun api(context: Context) = CoreApi(socket(context), apiKey(context))

    fun processBuilder(context: Context): ProcessBuilder {
        val binary = File(context.applicationInfo.nativeLibraryDir, BINARY)
        return ProcessBuilder(binary.path, "serve").redirectErrorStream(true).apply {
            environment().putAll(
                mapOf(
                    "HOME" to context.filesDir.path,
                    "TMPDIR" to context.cacheDir.path,
                    "STHOMEDIR" to File(context.filesDir, "syncthing").path,
                    "STGUIADDRESS" to "unix://${socket(context).path}",
                    "STGUIAPIKEY" to apiKey(context),
                    // Перезапусками керує CoreService, тому власний монітор ядра не потрібен.
                    "STMONITORED" to "1",
                    "STNORESTART" to "1",
                    "STNOBROWSER" to "1",
                    "STNOUPGRADE" to "1",
                ),
            )
        }
    }

    /** Одноразові налаштування нового ядра: зрозуміле ім'я та жодної телеметрії. */
    fun configureFirstRun(context: Context, api: CoreApi, myId: String) {
        val name = api.devices().firstOrNull { it.id == myId }?.name
        if (name == null || name == "localhost" || myId.startsWith(name)) {
            val phoneName = Global.getString(context.contentResolver, Global.DEVICE_NAME)
            api.setDeviceName(myId, phoneName?.ifBlank { null } ?: "${Build.MANUFACTURER} ${Build.MODEL}")
        }
        if (api.urAccepted() == 0) api.disableReporting()
    }

    /** Якщо система вбила застосунок, ядро могло лишитися жити й тримати базу. */
    fun killOrphans() {
        val pids = File("/proc").listFiles().orEmpty().mapNotNull { it.name.toIntOrNull() }
        for (pid in pids) {
            val cmdline = runCatching { File("/proc/$pid/cmdline").readText() }.getOrNull() ?: continue
            if (pid != Process.myPid() && cmdline.substringBefore('\u0000').endsWith("/$BINARY")) {
                Process.killProcess(pid)
            }
        }
    }

    private fun socket(context: Context) = File(context.filesDir, "api.sock")

    @Synchronized
    private fun apiKey(context: Context): String {
        val prefs = context.getSharedPreferences("core", Context.MODE_PRIVATE)
        return prefs.getString("api_key", null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString("api_key", it).commit() }
    }
}
