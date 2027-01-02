package io.github.drakula21a42.syncthing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull

class Toggle(private val prefs: SharedPreferences, private val key: String, default: Boolean) {
    private val state = MutableStateFlow(prefs.getBoolean(key, default))
    val flow: StateFlow<Boolean> = state

    fun set(value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        state.value = value
    }
}

class Settings private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Чи користувач узагалі хоче, щоб синхронізація працювала. */
    val enabled = Toggle(prefs, "enabled", true)
    val wifiOnly = Toggle(prefs, "wifi_only", true)
    val chargingOnly = Toggle(prefs, "charging_only", false)
    val autostart = Toggle(prefs, "autostart", true)
    val autoUpdate = Toggle(prefs, "auto_update", false)
    /** Автоматичне завантаження оновлень і через мобільний інтернет. */
    val updateAnyNetwork = Toggle(prefs, "update_any_network", false)
    val onboarded = Toggle(prefs, "onboarded", false)
    val systemColors = Toggle(prefs, "system_colors", false)

    private val themeState = MutableStateFlow(
        ThemeMode.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: ThemeMode.SYSTEM,
    )
    val theme: StateFlow<ThemeMode> = themeState

    fun setTheme(mode: ThemeMode) {
        prefs.edit().putString("theme", mode.name).apply()
        themeState.value = mode
    }

    companion object {
        @Volatile private var instance: Settings? = null

        fun of(context: Context): Settings = instance ?: synchronized(this) {
            instance ?: Settings(context.applicationContext).also { instance = it }
        }
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class Blocker { WIFI, CHARGER }

/** Стежить за умовами роботи: null означає, що синхронізувати можна. */
object Conditions {
    /** «Синхронізувати зараз» попри умови. Діє, доки умови не виконаються самі. */
    val override = MutableStateFlow(false)

    fun blocker(context: Context): Flow<Blocker?> {
        val settings = Settings.of(context)
        return combine(
            onWifi(context), charging(context), settings.wifiOnly.flow, settings.chargingOnly.flow, override,
        ) { wifi, charging, wifiOnly, chargingOnly, forced ->
            val blocker = when {
                wifiOnly && !wifi -> Blocker.WIFI
                chargingOnly && !charging -> Blocker.CHARGER
                else -> null
            }
            if (blocker == null && forced) override.value = false
            blocker.takeUnless { forced }
        }.distinctUntilChanged()
    }

    /** Нова основна мережа застосунку: інший Wi-Fi, мобільний інтернет, увімкнений чи вимкнений VPN. */
    fun networkChanges(context: Context): Flow<Network> = callbackFlow<Network?> {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(network)
            }

            override fun onLost(network: Network) {
                trySend(null)
            }
        }
        // Мережа, яка вже є, не зміна: нижче її пропускає drop(1).
        trySend(manager.activeNetwork)
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged().drop(1).filterNotNull()

    private fun onWifi(context: Context): Flow<Boolean> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        fun isLocal(caps: NetworkCapabilities?) = caps != null &&
            (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(isLocal(caps))
            }

            override fun onLost(network: Network) {
                trySend(false)
            }
        }
        trySend(isLocal(manager.getNetworkCapabilities(manager.activeNetwork)))
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()

    private fun charging(context: Context): Flow<Boolean> = callbackFlow {
        fun plugged(intent: Intent?) = (intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(plugged(intent))
            }
        }
        trySend(plugged(context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))))
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()
}
