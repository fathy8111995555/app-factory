package com.builder.htmlapp;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
public class NotificationReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String title = i.getStringExtra("title");
        String body = i.getStringExtra("body");
        int id = i.getIntExtra("id", 1);
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("app", "App notifications", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, "app") : new Notification.Builder(c);
        b.setContentTitle(title).setContentText(body).setSmallIcon(android.R.drawable.ic_dialog_info).setAutoCancel(true);
        nm.notify(id, b.build());
    }
}
