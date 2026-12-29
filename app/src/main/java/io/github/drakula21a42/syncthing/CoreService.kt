package io.github.drakula21a42.syncthing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Тримає ядро запущеним, доки дозволяють умови, і перезапускає його після збоїв. */
class CoreService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var supervisor: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile private var process: Process? = null
    @Volatile private var stopping = false
    @Volatile private var expectedExit = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Робота у фоні", NotificationManager.IMPORTANCE_LOW),
        )
        // Без цього Android відкидає пакети локального виявлення пристроїв.
        multicastLock = getSystemService(WifiManager::class.java)
            .createMulticastLock("syncthing-discovery")
            .apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            stopCore()
            return START_NOT_STICKY
        }
        if (supervisor == null) {
            supervisor = scope.launch { supervise() }
            scope.launch { Updater.watch(this@CoreService) }
            scope.launch {
                Core.state.map(::describe).distinctUntilChanged().collect {
                    if (!stopping) {
                        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(it))
                    }
                }
            }
        }
        return START_STICKY
    }

    private suspend fun supervise() {
        val blocker = Conditions.blocker(this).stateIn(scope)
        var failures = 0
        while (!stopping) {
            blocker.value?.let {
                Core.state.value = CoreState.Waiting(it)
                Log.i(Core.TAG, "чекаю: $it")
            }
            if (blocker.value != null) {
                // Причина може змінитися, доки чекаємо: показуємо актуальну.
                blocker.first { current ->
                    if (current != null) Core.state.value = CoreState.Waiting(current)
                    current == null
                }
            }

            Core.state.value = CoreState.Starting
            Core.killOrphans()
            expectedExit = false
            val watcher = scope.launch {
                blocker.collectLatest {
                    if (it != null) {
                        // Коротка втрата Wi-Fi не варта перезапуску.
                        delay(10_000)
                        requestExit()
                    }
                }
            }
            val startedAt = System.nanoTime()
            val exit = runCatching { runOnce() }
            watcher.cancel()
            if (stopping) break
            if (expectedExit || exit.getOrNull() == EXIT_RESTART) {
                failures = 0
                delay(500)
                continue
            }

            val livedSeconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt)
            failures = if (livedSeconds > 60) 0 else failures + 1
            val reason = exit.fold({ "Служба синхронізації завершилася з кодом $it" }, { "Не вдалося запустити синхронізацію: ${it.message}" })
            Log.w(Core.TAG, reason)
            Core.appendLog(reason)
            Core.state.value = CoreState.Failed(reason)
            delay((2_000L shl failures.coerceAtMost(5)).coerceAtMost(60_000L))
        }
    }

    private fun runOnce(): Int {
        val started = Core.processBuilder(this).start()
        process = started
        val watcher = scope.launch { awaitApi() }
        try {
            started.inputStream.bufferedReader().forEachLine {
                Log.i(Core.TAG, "core: $it")
                Core.appendLog(it)
            }
            return started.waitFor()
        } finally {
            watcher.cancel()
            process = null
        }
    }

    private suspend fun awaitApi() {
        val api = Core.api(this)
        while (true) {
            val ready = runCatching {
                val id = api.myId()
                Core.configureFirstRun(this, api, id)
                CoreState.Running(id, api.version())
            }.getOrNull()
            if (ready != null) {
                if (!stopping) Core.state.value = ready
                Log.i(Core.TAG, "API готовий, ядро ${ready.version}")
                return
            }
            delay(500)
        }
    }

    private fun requestExit() {
        val running = process ?: return
        expectedExit = true
        runCatching { Core.api(this).shutdown() }
        if (!running.waitFor(15, TimeUnit.SECONDS)) running.destroyForcibly()
    }

    private fun stopCore() {
        if (stopping) return
        stopping = true
        scope.launch {
            requestExit()
            stopSelf()
        }
    }

    override fun onDestroy() {
        stopping = true
        process?.destroy()
        scope.cancel()
        multicastLock?.release()
        Core.state.value = CoreState.Stopped
        super.onDestroy()
    }

    /** Android 12+ може заборонити перехід на передній план, якщо службу підняла сама система. */
    private fun enterForeground(): Boolean = runCatching {
        val notification = notification(describe(Core.state.value))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION, notification)
        }
    }.onFailure { Log.w(Core.TAG, "служба не може працювати у фоні", it) }.isSuccess

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentTitle(text)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    private fun describe(state: CoreState) = when (state) {
        is CoreState.Waiting -> if (state.blocker == Blocker.WIFI) "Очікування Wi-Fi" else "Очікування заряджання"
        is CoreState.Failed -> "Синхронізація перезапускається"
        is CoreState.Running -> "Синхронізацію ввімкнено"
        CoreState.Starting, CoreState.Stopped -> "Запуск синхронізації"
    }

    companion object {
        private const val CHANNEL = "core"
        private const val NOTIFICATION = 1
        private const val ACTION_STOP = "stop"
        private const val EXIT_RESTART = 3

        /** Користувач увімкнув синхронізацію. */
        fun enable(context: Context) {
            Settings.of(context).enabled.set(true)
            launch(context)
        }

        /** Користувач вимкнув синхронізацію: сама вона не повернеться. */
        fun disable(context: Context) {
            Conditions.override.value = false
            Settings.of(context).enabled.set(false)
            context.startService(Intent(context, CoreService::class.java).setAction(ACTION_STOP))
        }

        fun launch(context: Context) {
            context.startForegroundService(Intent(context, CoreService::class.java))
        }
    }
}
