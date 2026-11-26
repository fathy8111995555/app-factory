package com.builder.htmlapp;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !"android.intent.action.BOOT_COMPLETED".equals(i.getAction())) { return; }
        try {
            android.content.SharedPreferences p = c.getSharedPreferences("nova", 0);
            if (!p.getBoolean("adhkar", false)) { return; }
            int m = p.getInt("adhkar_m", 360);
            int e = p.getInt("adhkar_e", 1020);
            MainActivity.scheduleAdhkarAlarms(c, m, e);
        } catch (Exception ignored) {}
    }
}
