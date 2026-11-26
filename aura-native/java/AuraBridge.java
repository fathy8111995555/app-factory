package com.builder.htmlapp;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import org.json.JSONArray;
import org.json.JSONObject;

public class AuraBridge {
    private final Activity act;

    public AuraBridge(Activity a) { act = a; }

    private boolean has(String perm) {
        if (Build.VERSION.SDK_INT < 23) { return true; }
        return act.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean notifEnabled() {
        try {
            String s = Settings.Secure.getString(act.getContentResolver(), "enabled_notification_listeners");
            return s != null && s.contains(act.getPackageName());
        } catch (Exception e) { return false; }
    }

    @JavascriptInterface
    public String status() {
        try {
            JSONObject o = new JSONObject();
            o.put("acc", AuraAccessibility.inst != null);
            o.put("notif", notifEnabled());
            o.put("sms", has("android.permission.READ_SMS"));
            o.put("contacts", has("android.permission.READ_CONTACTS"));
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    @JavascriptInterface
    public void openSetting(final String which) {
        act.runOnUiThread(new Runnable() { public void run() {
            try {
                if ("acc".equals(which)) {
                    Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(i);
                } else if ("notif".equals(which)) {
                    Intent i = new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS");
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(i);
                } else if ("sms".equals(which)) {
                    if (Build.VERSION.SDK_INT >= 23) { act.requestPermissions(new String[]{"android.permission.READ_SMS"}, 7701); }
                } else if ("contacts".equals(which)) {
                    if (Build.VERSION.SDK_INT >= 23) { act.requestPermissions(new String[]{"android.permission.READ_CONTACTS"}, 7702); }
                }
            } catch (Exception e) { }
        } });
    }

    @JavascriptInterface
    public String notifs(int n) { return AuraNotifListener.json(Math.max(1, Math.min(n, 30))); }

    @JavascriptInterface
    public String sms(int n) {
        JSONArray arr = new JSONArray();
        if (!has("android.permission.READ_SMS")) { return "ERR:no_permission"; }
        Cursor c = null;
        try {
            c = act.getContentResolver().query(Uri.parse("content://sms/inbox"), new String[]{"address", "body", "date"}, null, null, "date DESC");
            int k = 0;
            while (c != null && c.moveToNext() && k < Math.max(1, Math.min(n, 20))) {
                JSONObject o = new JSONObject();
                o.put("from", c.getString(0)); o.put("body", c.getString(1)); o.put("time", c.getLong(2));
                arr.put(o); k++;
            }
        } catch (Exception e) { return "ERR:" + e.getMessage(); }
        finally { if (c != null) { c.close(); } }
        return arr.toString();
    }

    @JavascriptInterface
    public String contacts(String query) {
        JSONArray arr = new JSONArray();
        if (!has("android.permission.READ_CONTACTS")) { return "ERR:no_permission"; }
        Cursor c = null;
        try {
            c = act.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?", new String[]{"%" + (query == null ? "" : query) + "%"},
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            int k = 0;
            while (c != null && c.moveToNext() && k < 15) {
                JSONObject o = new JSONObject();
                o.put("name", c.getString(0)); o.put("number", c.getString(1));
                arr.put(o); k++;
            }
        } catch (Exception e) { return "ERR:" + e.getMessage(); }
        finally { if (c != null) { c.close(); } }
        return arr.toString();
    }

    @JavascriptInterface
    public String screenText() { return AuraAccessibility.screenText(); }

    @JavascriptInterface
    public String clickText(String t) { return AuraAccessibility.click(t); }

    @JavascriptInterface
    public String typeText(String t) { return AuraAccessibility.type(t); }

    @JavascriptInterface
    public String globalAction(String name) { return AuraAccessibility.global(name); }
}
