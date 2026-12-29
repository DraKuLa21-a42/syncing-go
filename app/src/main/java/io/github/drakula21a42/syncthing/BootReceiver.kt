package io.github.drakula21a42.syncthing

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Повертає синхронізацію після перезавантаження телефона та оновлення застосунку. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val settings = Settings.of(context)
        val wanted = when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> settings.autostart.flow.value
            Intent.ACTION_MY_PACKAGE_REPLACED -> true
            else -> false
        }
        if (wanted && settings.enabled.flow.value) CoreService.launch(context)
    }
}
