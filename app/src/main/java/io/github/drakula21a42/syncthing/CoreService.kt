package io.github.drakula21a42.syncthing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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
    private val meter = TransferMeter()
    @Volatile private var shown = idleStatus(CoreState.Starting)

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
            scope.launch { Conditions.networkChanges(this@CoreService).collect { reconnect() } }
            scope.launch {
                combine(Core.state, screenOn()) { state, visible -> state to visible }
                    .distinctUntilChanged()
                    .collectLatest { (state, visible) -> report(state, visible) }
            }
        }
        return START_STICKY
    }

    /** Тримає сповіщення актуальним. З вимкненим екраном його не видно, тому ядро не опитуємо. */
    private suspend fun report(state: CoreState, visible: Boolean) {
        if (state !is CoreState.Running) {
            meter.reset()
            show(idleStatus(state))
            return
        }
        val api = Core.api(this)
        do {
            val status = runCatching {
                val data = api.snapshot(state.myId)
                val transfers = data.folders.mapNotNull { it.transfer }
                val pace = if (transfers.isNotEmpty()) {
                    meter.update(
                        transfers.sumOf { it.bytes }, api.traffic(), SystemClock.elapsedRealtime(),
                        transfers.maxOf { it.peers },
                    )
                } else {
                    meter.reset()
                    null
                }
                syncStatus(state, data, pace)
            }.onFailure { Log.w(Core.TAG, "не вдалося оновити сповіщення", it) }.getOrNull()
            currentCoroutineContext().ensureActive()
            if (status != null) show(status)
            delay(if (status?.busy == true) 2_000 else 10_000)
        } while (visible)
    }

    private fun show(status: SyncStatus) {
        if (stopping || status == shown) return
        shown = status
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification(status))
    }

    private fun screenOn(): Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(intent.action == Intent.ACTION_SCREEN_ON)
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        registerReceiver(receiver, filter)
        trySend(getSystemService(PowerManager::class.java).isInteractive)
        awaitClose { unregisterReceiver(receiver) }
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

    /** Саме ядро зміни мережі не помічає: без підказки воно повторює спроби лише раз на хвилину. */
    private fun reconnect() {
        // Ядро, яке ще запускається, і так шукатиме пристрої вже в новій мережі.
        if (Core.state.value !is CoreState.Running) return
        Log.i(Core.TAG, "мережа змінилася, шукаю пристрої знову")
        runCatching { Core.api(this).networkChanged() }
            .onFailure { Log.w(Core.TAG, "ядро не дізналося про зміну мережі", it) }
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
        val notification = notification(shown)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION, notification)
        }
    }.onFailure { Log.w(Core.TAG, "служба не може працювати у фоні", it) }.isSuccess

    private fun notification(status: SyncStatus): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentTitle(status.title)
            .setContentText(status.text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            // Без власної групи Android складає його разом зі сповіщенням про оновлення й ховає смугу прогресу.
            .setGroup(CHANNEL)
            .apply {
                if (status.busy) setProgress(100, status.percent ?: 0, status.percent == null)
                if (status.lines.isNotEmpty()) {
                    style = Notification.BigTextStyle()
                        .bigText((listOf(status.text) + status.lines).joinToString("\n"))
                }
            }
            .build()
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
