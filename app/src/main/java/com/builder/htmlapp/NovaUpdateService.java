package com.builder.htmlapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Downloads the newest Nova build in the background (foreground service with a progress notification),
 * so leaving the app or locking the screen does not stop it. The download resumes from the partial
 * file after a network drop or a restart. When done it checks the file (see NovaUpdateCore) and shows
 * a "tap to install" notification. The in-app page polls the static status fields.
 */
public class NovaUpdateService extends Service {
    public static final String ACT_START = "com.builder.htmlapp.UPD_START";
    public static final String ACT_CANCEL = "com.builder.htmlapp.UPD_CANCEL";
    private static final String CHANNEL = "nova_update";
    private static final int NOTE_PROGRESS = 7101;
    private static final int NOTE_DONE = 7102;

    // status read by MainActivity (same process)
    static volatile String state = "idle"; // idle | running | done | error | cancelled
    static volatile long doneBytes = 0;
    static volatile long totalBytes = 0;
    static volatile String stage = "";
    static volatile String msg = "";
    static volatile String label = "";
    static volatile String apkUri = "";
    static volatile String apkSha = "";
    static volatile boolean digestChecked = false;

    private Thread worker;
    private NovaUpdateCore core;
    private PowerManager.WakeLock wl;
    private long lastNote = 0;

    public IBinder onBind(Intent i) { return null; }

    public int onStartCommand(Intent i, int flags, int startId) {
        if (i == null) { stopSelf(); return START_NOT_STICKY; }
        if (ACT_CANCEL.equals(i.getAction())) {
            if (core != null) { core.cancel(); }
            return START_NOT_STICKY;
        }
        if (worker != null && worker.isAlive()) { return START_REDELIVER_INTENT; }
        final String url = i.getStringExtra("url");
        final String token = i.getStringExtra("token");
        final String digest = i.getStringExtra("digest");
        final String lbl = i.getStringExtra("label") == null ? "Nova" : i.getStringExtra("label");
        if (!NovaUpdateCore.isAllowedUrl(url) || token == null || token.length() < 10) {
            state = "error"; msg = "bad request"; stopSelf(); return START_NOT_STICKY;
        }
        label = lbl; state = "running"; stage = "connect"; msg = ""; doneBytes = 0; totalBytes = 0; apkUri = ""; apkSha = ""; digestChecked = false;
        ensureChannel();
        Notification n = progressNote(0, 0, true);
        try {
            if (Build.VERSION.SDK_INT >= 29) { startForeground(NOTE_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC); }
            else { startForeground(NOTE_PROGRESS, n); }
        } catch (Exception e) {
            state = "error"; msg = "cannot start background download: " + e.getMessage(); stopSelf(); return START_NOT_STICKY;
        }
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nova:update");
            wl.acquire(60L * 60L * 1000L);
        } catch (Exception ignored) {}
        File dir = new File(getFilesDir(), "update");
        dir.mkdirs();
        final File part = new File(dir, "nova.zip.part");
        final File apk = new File(dir, "Nova-update.apk");
        SharedPreferences sp = getSharedPreferences("nova_upd", 0);
        if (!url.equals(sp.getString("url", ""))) { part.delete(); }
        sp.edit().putString("url", url).apply();
        core = new NovaUpdateCore(url, token, digest, part, apk, new NovaUpdateCore.Listener() {
            public void onProgress(long d, long t) { doneBytes = d; totalBytes = t; noteProgress(); }
            public void onStage(String s) { stage = s; noteProgress(); }
        });
        final NovaUpdateCore c = core;
        worker = new Thread(new Runnable() { public void run() { work(c, part, apk, lbl); } });
        worker.start();
        return START_REDELIVER_INTENT;
    }

    private void work(NovaUpdateCore c, File part, File apk, String lbl) {
        try {
            NovaUpdateCore.Result r = c.run();
            stage = "verify";
            verifyApk(apk);
            stage = "save";
            Uri uri = publish(apk, lbl);
            apkSha = r.apkSha256; digestChecked = r.digestChecked;
            apkUri = uri.toString();
            doneBytes = r.zipBytes; totalBytes = r.zipBytes;
            part.delete(); apk.delete();
            getSharedPreferences("nova_upd", 0).edit().remove("url").apply();
            state = "done";
            msg = "ok";
            stopForeground(false);
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, "application/vnd.android.package-archive");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent pi = PendingIntent.getActivity(this, 1, view, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? 0x04000000 : 0));
            Notification.Builder b = builder();
            b.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Nova " + lbl + " \u062c\u0627\u0647\u0632 \u0644\u0644\u062a\u062b\u0628\u064a\u062a")
                .setContentText("\u0627\u0636\u063a\u0637 \u0647\u0646\u0627 \u0644\u0644\u062a\u062b\u0628\u064a\u062a").setContentIntent(pi).setAutoCancel(true).setOngoing(false);
            nm().notify(NOTE_DONE, b.build());
            nm().cancel(NOTE_PROGRESS);
        } catch (NovaUpdateCore.Failure f) {
            boolean cancelled = "cancelled".equals(f.getMessage());
            state = cancelled ? "cancelled" : "error";
            msg = f.getMessage();
            if (cancelled) { part.delete(); }
            stopForeground(false);
            Notification.Builder b = builder();
            b.setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle(cancelled ? "\u0627\u062a\u0644\u063a\u0649 \u062a\u062d\u0645\u064a\u0644 Nova" : "\u062a\u062d\u0645\u064a\u0644 Nova \u0648\u0642\u0641")
                .setContentText(cancelled ? "" : "\u0627\u0641\u062a\u062d Nova \u0648\u0627\u0636\u063a\u0637 \u062d\u0645\u0651\u0644 \u062a\u0627\u0646\u064a\u060c \u0647\u064a\u0643\u0645\u0644 \u0645\u0646 \u0645\u0643\u0627\u0646\u0647").setAutoCancel(true).setOngoing(false);
            nm().notify(NOTE_DONE, b.build());
            nm().cancel(NOTE_PROGRESS);
        } catch (Throwable t) {
            state = "error"; msg = String.valueOf(t.getMessage());
            stopForeground(false);
            nm().cancel(NOTE_PROGRESS);
        } finally {
            try { if (wl != null && wl.isHeld()) { wl.release(); } } catch (Exception ignored) {}
            stopSelf();
        }
    }

    /** Refuse an APK that is not this app: same package id and same signing certificate as the running install. */
    private void verifyApk(File apk) throws NovaUpdateCore.Failure {
        try {
            android.content.pm.PackageManager pm = getPackageManager();
            android.content.pm.PackageInfo ni = pm.getPackageArchiveInfo(apk.getAbsolutePath(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            if (ni == null) { throw new NovaUpdateCore.Failure("the file is not a valid APK", false, null); }
            if (!getPackageName().equals(ni.packageName)) { throw new NovaUpdateCore.Failure("wrong package, refused: " + ni.packageName, false, null); }
            android.content.pm.PackageInfo oi = pm.getPackageInfo(getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            java.util.HashSet<String> mine = certs(oi), theirs = certs(ni);
            if (mine.isEmpty() || theirs.isEmpty() || !mine.containsAll(theirs)) { throw new NovaUpdateCore.Failure("signing certificate differs, refused", false, null); }
        } catch (NovaUpdateCore.Failure f) {
            throw f;
        } catch (Exception e) {
            throw new NovaUpdateCore.Failure("could not check the APK: " + e.getMessage(), false, e);
        }
    }

    private static java.util.HashSet<String> certs(android.content.pm.PackageInfo pi) throws Exception {
        java.util.HashSet<String> out = new java.util.HashSet<String>();
        if (pi.signingInfo == null) { return out; }
        android.content.pm.Signature[] sg = pi.signingInfo.getApkContentsSigners();
        if (sg == null) { return out; }
        for (android.content.pm.Signature x : sg) {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(x.toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte q : d) { sb.append(String.format("%02x", q)); }
            out.add(sb.toString());
        }
        return out;
    }

    /** Copy the verified APK to the public Downloads folder so the installer can read it. */
    private Uri publish(File apk, String lbl) throws NovaUpdateCore.Failure {
        if (Build.VERSION.SDK_INT < 29) { throw new NovaUpdateCore.Failure("install needs Android 10+", false, null); }
        try {
            String name = "Nova-" + lbl.replaceAll("[^A-Za-z0-9._-]", "_") + ".apk";
            ContentValues v = new ContentValues();
            v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
            v.put(android.provider.MediaStore.Downloads.IS_PENDING, 1);
            Uri uri = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (uri == null) { throw new NovaUpdateCore.Failure("could not create the file in Downloads", false, null); }
            InputStream in = new FileInputStream(apk);
            OutputStream os = getContentResolver().openOutputStream(uri);
            try {
                byte[] buf = new byte[64 * 1024];
                int k;
                while ((k = in.read(buf)) > 0) { os.write(buf, 0, k); }
            } finally {
                try { os.close(); } catch (Exception ignored) {}
                try { in.close(); } catch (Exception ignored) {}
            }
            v.clear();
            v.put(android.provider.MediaStore.Downloads.IS_PENDING, 0);
            getContentResolver().update(uri, v, null, null);
            return uri;
        } catch (NovaUpdateCore.Failure f) {
            throw f;
        } catch (Exception e) {
            throw new NovaUpdateCore.Failure("save failed: " + e.getMessage(), false, e);
        }
    }

    private void noteProgress() {
        long now = System.currentTimeMillis();
        if (now - lastNote < 1000) { return; }
        lastNote = now;
        try { nm().notify(NOTE_PROGRESS, progressNote(doneBytes, totalBytes, totalBytes <= 0)); } catch (Exception ignored) {}
    }

    private Notification progressNote(long d, long t, boolean indeterminate) {
        Notification.Builder b = builder();
        int pct = t > 0 ? (int) Math.min(100, (d * 100) / t) : 0;
        String txt = t > 0 ? (d / 1048576) + " / " + (t / 1048576) + " MB" : "\u0628\u064a\u0628\u062f\u0623...";
        if ("verify".equals(stage) || "unzip".equals(stage) || "save".equals(stage)) { txt = "\u0628\u064a\u062a\u0623\u0643\u062f \u0645\u0646 \u0627\u0644\u0645\u0644\u0641..."; indeterminate = true; }
        b.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("\u0628\u0646\u0632\u0651\u0644 Nova " + label)
            .setContentText(txt).setOngoing(true).setOnlyAlertOnce(true).setProgress(100, pct, indeterminate);
        Intent cancel = new Intent(this, NovaUpdateService.class);
        cancel.setAction(ACT_CANCEL);
        PendingIntent cp = PendingIntent.getService(this, 2, cancel, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? 0x04000000 : 0));
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "\u0625\u0644\u063a\u0627\u0621", cp);
        return b.build();
    }

    private Notification.Builder builder() {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
    }

    private NotificationManager nm() { return (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE); }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Nova update", NotificationManager.IMPORTANCE_LOW);
            nm().createNotificationChannel(ch);
        }
    }

    public void onDestroy() {
        try { if (wl != null && wl.isHeld()) { wl.release(); } } catch (Exception ignored) {}
        super.onDestroy();
    }
}
