package com.builder.htmlapp;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Enumeration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Resumable download + verification of a GitHub Actions artifact (a zip that holds one APK).
 * Plain Java (no Android classes) so it can be tested on a normal JVM.
 * Steps: resolve the redirect with the token, download with HTTP Range from the .part file,
 * check length and SHA-256 (when GitHub gives a digest), then unzip the APK (zip CRC is checked while reading).
 */
public final class NovaUpdateCore {
    public interface Listener {
        void onProgress(long done, long total);
        void onStage(String stage);
    }

    public static final class Failure extends Exception {
        public final boolean retryable;
        public Failure(String m, boolean retryable, Throwable cause) { super(m, cause); this.retryable = retryable; }
    }

    public static final class Result {
        public long zipBytes;
        public String zipSha256;
        public long apkBytes;
        public String apkSha256;
        public boolean digestChecked;
    }

    private static final Pattern API_URL = Pattern.compile("^https://api\\.github\\.com/repos/fathyoman/app-factory/actions/artifacts/[0-9]+/zip$");
    private static final Pattern RANGE_TOTAL = Pattern.compile("bytes\\s+(\\d+)-(\\d+)/(\\d+)");

    /** Only for the JVM test: lets the test talk to a local http server. Never set in the app. */
    static boolean testLoose = false;

    public static boolean isAllowedUrl(String u) { return u != null && (testLoose || API_URL.matcher(u).matches()); }

    private final String apiUrl;
    private final String token;
    private final String expectDigest;
    private final File part;
    private final File apkOut;
    private final Listener listener;
    private volatile boolean cancelled = false;
    public int maxAttempts = 10;
    public long backoffMs = 3000;
    public int readTimeoutMs = 30000;

    public NovaUpdateCore(String apiUrl, String token, String digest, File part, File apkOut, Listener l) {
        this.apiUrl = apiUrl;
        this.token = token;
        String d = digest == null ? "" : digest.trim().toLowerCase();
        if (d.startsWith("sha256:")) { d = d.substring(7); }
        this.expectDigest = d;
        this.part = part;
        this.apkOut = apkOut;
        this.listener = l;
    }

    public void cancel() { cancelled = true; }

    public Result run() throws Failure {
        if (!isAllowedUrl(apiUrl)) { throw new Failure("bad url", false, null); }
        long total = -1;
        int attempt = 0;
        while (true) {
            if (cancelled) { throw new Failure("cancelled", false, null); }
            try {
                total = downloadOnce(total);
                break;
            } catch (Failure f) {
                if (!f.retryable) { throw f; }
                attempt++;
                if (attempt >= maxAttempts) { throw new Failure("network failed after " + attempt + " tries: " + f.getMessage(), true, f); }
                stage("retry " + attempt);
                sleepCancelable(backoffMs * Math.min(attempt, 5));
            }
        }
        Result r = new Result();
        r.zipBytes = part.length();
        stage("verify");
        if (total > 0 && part.length() != total) { throw new Failure("size mismatch " + part.length() + " vs " + total, false, null); }
        r.zipSha256 = sha256(part);
        if (expectDigest.length() > 0) {
            if (!expectDigest.equals(r.zipSha256)) {
                part.delete();
                throw new Failure("sha256 mismatch (file deleted, try again)", false, null);
            }
            r.digestChecked = true;
        }
        stage("unzip");
        extract(r);
        return r;
    }

    private void stage(String s) { if (listener != null) { listener.onStage(s); } }

    private void sleepCancelable(long ms) throws Failure {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (cancelled) { throw new Failure("cancelled", false, null); }
            try { Thread.sleep(200); } catch (InterruptedException e) { throw new Failure("cancelled", false, e); }
        }
    }

    /** One download pass. Returns the total size of the file. Throws retryable Failure on network trouble. */
    private long downloadOnce(long knownTotal) throws Failure {
        HttpURLConnection c1 = null, c2 = null;
        try {
            stage("connect");
            c1 = (HttpURLConnection) new URL(apiUrl).openConnection();
            c1.setInstanceFollowRedirects(false);
            c1.setConnectTimeout(20000);
            c1.setReadTimeout(readTimeoutMs);
            c1.setRequestProperty("Authorization", "Bearer " + token);
            c1.setRequestProperty("Accept", "application/vnd.github+json");
            c1.setRequestProperty("User-Agent", "Nova-updater");
            int code = c1.getResponseCode();
            if (code == 401 || code == 403 || code == 404) { throw new Failure("GitHub replied " + code + " (token or artifact expired)", false, null); }
            String target;
            if (code >= 300 && code < 400) {
                target = c1.getHeaderField("Location");
                if (target == null || !(target.startsWith("https://") || (testLoose && target.startsWith("http://")))) { throw new Failure("bad redirect", false, null); }
            } else if (code == 200) {
                target = null;
            } else {
                throw new Failure("GitHub replied " + code, code >= 500 || code == 429, null);
            }
            long have = part.exists() ? part.length() : 0;
            InputStream in;
            long total;
            boolean append;
            if (target != null) {
                c1.disconnect();
                c2 = (HttpURLConnection) new URL(target).openConnection();
                c2.setConnectTimeout(20000);
                c2.setReadTimeout(readTimeoutMs);
                c2.setRequestProperty("User-Agent", "Nova-updater");
                if (have > 0) { c2.setRequestProperty("Range", "bytes=" + have + "-"); }
                int rc = c2.getResponseCode();
                if (rc == 416) {
                    // asked beyond the end: the file may already be complete
                    String cr = c2.getHeaderField("Content-Range");
                    long t = -1;
                    if (cr != null) { int i = cr.lastIndexOf('/'); if (i > 0) { try { t = Long.parseLong(cr.substring(i + 1).trim()); } catch (NumberFormatException ignored) {} } }
                    if (t > 0 && t == have) { return t; }
                    part.delete();
                    throw new Failure("range rejected, restarting", true, null);
                }
                if (rc == 206) {
                    String cr = c2.getHeaderField("Content-Range");
                    Matcher m = cr == null ? null : RANGE_TOTAL.matcher(cr);
                    if (m == null || !m.find() || Long.parseLong(m.group(1)) != have) { part.delete(); throw new Failure("bad Content-Range", true, null); }
                    total = Long.parseLong(m.group(3));
                    append = true;
                } else if (rc == 200) {
                    total = c2.getContentLengthLong();
                    append = false; // server ignored Range: start over
                    have = 0;
                } else {
                    throw new Failure("download server replied " + rc, rc >= 500 || rc == 429 || rc == 403, null);
                }
                in = c2.getInputStream();
            } else {
                have = 0;
                total = c1.getContentLengthLong();
                append = false;
                in = c1.getInputStream();
            }
            part.getParentFile().mkdirs();
            stage("download");
            OutputStream out = new FileOutputStream(part, append);
            try {
                byte[] buf = new byte[64 * 1024];
                long done = have;
                long lastReport = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelled) { throw new Failure("cancelled", false, null); }
                    out.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastReport > 400) { lastReport = now; if (listener != null) { listener.onProgress(done, total); } }
                }
                out.flush();
                if (listener != null) { listener.onProgress(done, total); }
                if (total > 0 && done < total) { throw new Failure("connection closed early at " + done + "/" + total, true, null); }
                return total > 0 ? total : done;
            } finally {
                try { out.close(); } catch (IOException ignored) {}
                try { in.close(); } catch (IOException ignored) {}
            }
        } catch (Failure f) {
            throw f;
        } catch (IOException e) {
            throw new Failure("network: " + e.getMessage(), true, e);
        } finally {
            if (c1 != null) { c1.disconnect(); }
            if (c2 != null) { c2.disconnect(); }
        }
    }

    private void extract(Result r) throws Failure {
        ZipFile z = null;
        try {
            z = new ZipFile(part);
            ZipEntry apk = null;
            Enumeration<? extends ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.isDirectory() && e.getName().toLowerCase().endsWith(".apk")) { apk = e; break; }
            }
            if (apk == null) { throw new Failure("no APK inside the downloaded file", false, null); }
            apkOut.getParentFile().mkdirs();
            File tmp = new File(apkOut.getPath() + ".tmp");
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long n = 0;
            InputStream in = z.getInputStream(apk);
            OutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[64 * 1024];
                int k;
                while ((k = in.read(buf)) > 0) { out.write(buf, 0, k); md.update(buf, 0, k); n += k; }
            } finally {
                try { out.close(); } catch (IOException ignored) {}
                try { in.close(); } catch (IOException ignored) {}
            }
            // reading to the end made ZipFile check the entry CRC; also check the declared size
            if (apk.getSize() >= 0 && apk.getSize() != n) { tmp.delete(); throw new Failure("apk size mismatch", false, null); }
            if (n < 1024 * 1024) { tmp.delete(); throw new Failure("apk too small (" + n + ")", false, null); }
            if (apkOut.exists()) { apkOut.delete(); }
            if (!tmp.renameTo(apkOut)) { throw new Failure("could not save apk", false, null); }
            r.apkBytes = n;
            r.apkSha256 = hex(md.digest());
        } catch (Failure f) {
            throw f;
        } catch (Exception e) {
            part.delete();
            throw new Failure("zip damaged (file deleted, try again): " + e.getMessage(), false, e);
        } finally {
            if (z != null) { try { z.close(); } catch (IOException ignored) {} }
        }
    }

    public static String sha256(File f) throws Failure {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            InputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[64 * 1024];
                int k;
                while ((k = in.read(buf)) > 0) { md.update(buf, 0, k); }
            } finally { in.close(); }
            return hex(md.digest());
        } catch (Exception e) {
            throw new Failure("hash failed: " + e.getMessage(), false, e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length; i++) { sb.append(String.format("%02x", b[i] & 0xff)); }
        return sb.toString();
    }
}
