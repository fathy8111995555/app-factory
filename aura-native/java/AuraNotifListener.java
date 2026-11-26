package com.builder.htmlapp;

import android.app.Notification;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.LinkedList;

public class AuraNotifListener extends NotificationListenerService {
    static final LinkedList<String[]> BUF = new LinkedList<String[]>();

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (sbn == null || getPackageName().equals(sbn.getPackageName())) { return; }
            Notification n = sbn.getNotification();
            CharSequence t = n.extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence x = n.extras.getCharSequence(Notification.EXTRA_TEXT);
            synchronized (BUF) {
                BUF.addFirst(new String[]{sbn.getPackageName(), t == null ? "" : t.toString(), x == null ? "" : x.toString(), String.valueOf(sbn.getPostTime())});
                while (BUF.size() > 60) { BUF.removeLast(); }
            }
        } catch (Exception e) { }
    }

    static String json(int max) {
        JSONArray arr = new JSONArray();
        try {
            synchronized (BUF) {
                int i = 0;
                for (String[] r : BUF) {
                    if (i++ >= max) { break; }
                    JSONObject o = new JSONObject();
                    o.put("app", r[0]); o.put("title", r[1]); o.put("text", r[2]); o.put("time", r[3]);
                    arr.put(o);
                }
            }
        } catch (Exception e) { }
        return arr.toString();
    }
}
