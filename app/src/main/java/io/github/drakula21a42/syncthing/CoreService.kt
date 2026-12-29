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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Тримає ядро Syncthing запущеним і перезапускає його після збоїв. */
class CoreService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var supervisor: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile private var process: Process? = null
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        // Без цього Android відкидає пакети локального виявлення пристроїв.
        multicastLock = getSystemService(WifiManager::class.java)
            .createMulticastLock("syncthing-discovery")
            .apply { setReferenceCounted(false); acquire() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCore()
            return START_NOT_STICKY
        }
        startInForeground()
        if (supervisor == null) supervisor = scope.launch { supervise() }
        return START_STICKY
    }

    private suspend fun supervise() {
        var failures = 0
        while (!stopping) {
            Core.state.value = CoreState.Starting
            Core.killOrphans()
            val startedAt = System.nanoTime()
            val exit = runCatching { runOnce() }
            if (stopping) break

            val livedSeconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt)
            failures = if (livedSeconds > 60) 0 else failures + 1
            val reason = exit.fold({ "Ядро завершилося з кодом $it" }, { "Не вдалося запустити ядро: ${it.message}" })
            Log.w(Core.TAG, reason)
            Core.appendLog(reason)
            Core.state.value = CoreState.Failed(reason)
            delay((2_000L shl failures.coerceAtMost(5)).coerceAtMost(60_000L))
        }
    }

    private fun runOnce(): Int {
        val started = Core.processBuilder(this).start()
        process = started
        val poller = scope.launch { pollStatus() }
        try {
            started.inputStream.bufferedReader().forEachLine {
                Log.i(Core.TAG, "core: $it")
                Core.appendLog(it)
            }
            return started.waitFor()
        } finally {
            poller.cancel()
            process = null
        }
    }

    private suspend fun pollStatus() {
        val api = Core.api(this)
        var announced = false
        while (scope.isActive) {
            runCatching { api.status() }.onSuccess {
                if (!stopping) Core.state.value = CoreState.Running(it)
                if (!announced) Log.i(Core.TAG, "API готовий, ядро ${it.version}")
                announced = true
            }
            delay(if (announced) 5_000 else 500)
        }
    }

    private fun stopCore() {
        if (stopping) return
        stopping = true
        scope.launch {
            val running = process
            if (running != null) {
                runCatching { Core.api(this@CoreService).shutdown() }
                if (!running.waitFor(15, TimeUnit.SECONDS)) running.destroyForcibly()
            }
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

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Робота у фоні", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_sync)
            .setContentTitle("Syncthing працює")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    companion object {
        private const val CHANNEL = "core"
        private const val ACTION_STOP = "stop"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CoreService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, CoreService::class.java).setAction(ACTION_STOP))
        }
    }
}
