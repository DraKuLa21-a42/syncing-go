package io.github.drakula21a42.testvpn;

import android.app.Activity;
import android.content.Intent;
import android.net.VpnService;
import android.os.Bundle;
import android.util.Log;

/** Вмикає або вимикає VPN командою adb: am start -n …/.SwitchActivity --ez on true. */
public class SwitchActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        boolean on = getIntent().getBooleanExtra("on", false);
        if (on && VpnService.prepare(this) != null) {
            Log.e("TestVpn", "немає дозволу ACTIVATE_VPN");
        } else {
            startService(new Intent(this, BlackHoleVpn.class).putExtra("on", on));
        }
        finish();
    }
}
