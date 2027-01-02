package io.github.drakula21a42.testvpn;

import android.content.Intent;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.IOException;

/** Забирає весь трафік і нікуди його не передає: сервер у локальній мережі стає недосяжним. */
public class BlackHoleVpn extends VpnService {
    private ParcelFileDescriptor tunnel;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        close();
        if (intent != null && intent.getBooleanExtra("on", false)) {
            tunnel = new Builder()
                    .setSession("Test VPN")
                    .addAddress("10.99.0.2", 24)
                    .addRoute("0.0.0.0", 0)
                    .addAddress("fd99::2", 64)
                    .addRoute("::", 0)
                    .establish();
            Log.i("TestVpn", tunnel == null ? "не вдалося ввімкнути" : "увімкнено");
        } else {
            Log.i("TestVpn", "вимкнено");
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        close();
        super.onDestroy();
    }

    private void close() {
        if (tunnel == null) return;
        try {
            tunnel.close();
        } catch (IOException e) {
            Log.w("TestVpn", e);
        }
        tunnel = null;
    }
}
