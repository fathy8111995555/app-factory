
package com.builder.htmlapp;

import android.app.Activity;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import com.k2fsa.sherpa.onnx.GeneratedAudio;
import com.k2fsa.sherpa.onnx.OfflineTts;
import com.k2fsa.sherpa.onnx.OfflineTtsConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig;
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/* Native Nabra-82M TTS (sherpa-onnx, JNI). Runs on its own threads, never on the UI thread.
   JS bridge name: NativeTts. All methods return quickly. */
public class NativeTts {
    private static final String BASE = "https://huggingface.co/marwanelamami/nabra-82m-sherpa-onnx/resolve/7fe12ea85baeb7a38c58d7c5370c87c95b16adb9/";
    private static final String MODEL = "model.int8.onnx";
    private static final long MODEL_SIZE = 83192213L;
    private static final long TOKENS_SIZE = 697L;
    private static final long VOICES_SIZE = 522240L;

    private final Activity act;
    private final WebView web;
    private final File dir;
    private volatile boolean downloading = false;
    private volatile long dlDone = 0;
    private volatile long dlTotal = MODEL_SIZE;
    private volatile String msg = "";
    private volatile String err = "";
    private volatile boolean loading = false;
    private volatile boolean ready = false;
    private volatile boolean speaking = false;
    private volatile boolean stopFlag = false;
    private volatile long initMs = -1;
    private volatile long lastSynthMs = -1;
    private volatile long lastAudioMs = -1;
    private volatile String lastChunk = "";
    private volatile String bench = "";
    private volatile int threads = 4;
    private volatile boolean debug = false;
    private volatile long warmMs = -1;
    private volatile int lastRate = 0;
    private volatile long lastSamples = 0;
    private volatile int lastWriteRet = 1;
    private volatile long lastFrames = 0;
    private volatile long drainMs = -1;
    private OfflineTts tts = null;
    private AudioTrack track = null;
    private final Object lock = new Object();
    private Thread worker = null;

    public NativeTts(Activity a, WebView w) {
        this.act = a;
        this.web = w;
        this.dir = new File(a.getFilesDir(), "nabra82");
        if (!dir.exists()) { dir.mkdirs(); }
    }

    private static String esc(String s) {
        if (s == null) { return ""; }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') { b.append('\\').append(c); }
            else if (c < 32) { b.append(' '); }
            else if (c > 126) { b.append(String.format("\\u%04x", (int) c)); }
            else { b.append(c); }
        }
        return b.toString();
    }

    private boolean filesOk() {
        File m = new File(dir, MODEL);
        File tk = new File(dir, "tokens.txt");
        File vb = new File(dir, "voices.bin");
        return m.exists() && m.length() == MODEL_SIZE
            && tk.exists() && tk.length() == TOKENS_SIZE
            && vb.exists() && vb.length() == VOICES_SIZE
            && new File(dir, "espeak-ng-data/phontab").exists()
            && new File(dir, "espeak-ng-data/ar_dict").exists();
    }

    private String espInfo() {
        String[] keys = {"ar_dict", "phondata", "phonindex", "phontab", "intonations"};
        StringBuilder b = new StringBuilder();
        for (String k : keys) {
            if (b.length() > 0) { b.append(','); }
            b.append(k).append(new File(dir, "espeak-ng-data/" + k).exists() ? ":y" : ":NO");
        }
        return b.toString();
    }

    @JavascriptInterface public void setDebug(boolean d) { debug = d; }

    @JavascriptInterface public String status() {
        String abi = "";
        try { abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : ""; } catch (Throwable t) { abi = ""; }
        return "{\"native\":true,\"have\":" + filesOk()
            + ",\"downloading\":" + downloading
            + ",\"dlDone\":" + dlDone + ",\"dlTotal\":" + dlTotal
            + ",\"loading\":" + loading + ",\"ready\":" + ready
            + ",\"speaking\":" + speaking
            + ",\"initMs\":" + initMs + ",\"synthMs\":" + lastSynthMs + ",\"audioMs\":" + lastAudioMs
            + ",\"threads\":" + threads + ",\"cores\":" + Runtime.getRuntime().availableProcessors()
            + ",\"abi\":\"" + esc(abi) + "\""
            + ",\"msg\":\"" + esc(msg) + "\",\"err\":\"" + esc(err) + "\""
            + ",\"esp\":\"" + esc(espInfo()) + "\""
            + ",\"warmMs\":" + warmMs
            + ",\"rate\":" + lastRate + ",\"samples\":" + lastSamples
            + ",\"writeRet\":" + lastWriteRet + ",\"frames\":" + lastFrames + ",\"drainMs\":" + drainMs
            + ",\"chunk\":\"" + esc(lastChunk) + "\",\"bench\":\"" + esc(bench) + "\"}";
    }

    /* Download the model files (about 84 MB) in the background. */
    @JavascriptInterface public void download() {
        synchronized (lock) {
            if (downloading) { return; }
            downloading = true;
        }
        err = "";
        new Thread(new Runnable() { public void run() { doDownload(); } }, "nabra-dl").start();
    }

    private void doDownload() {
        try {
            msg = "unpacking speech data";
            unpackEspeak();
            fetch("tokens.txt", TOKENS_SIZE);
            fetch("voices.bin", VOICES_SIZE);
            dlDone = 0;
            msg = "downloading model";
            fetch(MODEL, MODEL_SIZE);
            msg = filesOk() ? "files ready" : "files incomplete";
        } catch (Throwable t) {
            err = "download: " + t;
            msg = "download failed";
        } finally {
            downloading = false;
        }
    }

    private void unpackEspeak() throws Exception {
        File marker = new File(dir, "espeak-ng-data/phontab");
        if (marker.exists()) { return; }
        InputStream in = act.getAssets().open("nabra-esp.zip");
        ZipInputStream zin = new ZipInputStream(in);
        ZipEntry e;
        byte[] buf = new byte[65536];
        String root = dir.getCanonicalPath() + File.separator;
        while ((e = zin.getNextEntry()) != null) {
            File f = new File(dir, e.getName());
            if (!f.getCanonicalPath().startsWith(root)) { continue; }
            if (e.isDirectory()) { f.mkdirs(); continue; }
            f.getParentFile().mkdirs();
            OutputStream o = new FileOutputStream(f);
            int n;
            while ((n = zin.read(buf)) > 0) { o.write(buf, 0, n); }
            o.close();
        }
        zin.close();
    }

    private void fetch(String name, long expect) throws Exception {
        File out = new File(dir, name);
        if (out.exists() && (expect == 0 ? out.length() > 0 : out.length() == expect)) {
            if (expect > 0) { dlDone = expect; }
            return;
        }
        File part = new File(dir, name + ".part");
        HttpURLConnection c = (HttpURLConnection) new URL(BASE + name).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        int code = c.getResponseCode();
        if (code != 200) { throw new Exception("http " + code + " for " + name); }
        InputStream in = c.getInputStream();
        OutputStream o = new FileOutputStream(part);
        byte[] buf = new byte[65536];
        int n;
        long done = 0;
        while ((n = in.read(buf)) > 0) {
            o.write(buf, 0, n);
            done += n;
            if (expect > 0) { dlDone = done; }
        }
        o.close();
        in.close();
        if (expect > 0 && part.length() != expect) { throw new Exception("size mismatch for " + name + ": " + part.length()); }
        if (out.exists()) { out.delete(); }
        if (!part.renameTo(out)) { throw new Exception("rename failed for " + name); }
    }

    /* Load the model in the background. Safe to call many times. */
    @JavascriptInterface public void init() {
        synchronized (lock) {
            if (loading || ready) { return; }
            loading = true;
        }
        err = "";
        new Thread(new Runnable() { public void run() { doInit(); } }, "nabra-init").start();
    }

    private void doInit() {
        try {
            if (!filesOk()) { throw new Exception("model files missing"); }
            msg = "loading model";
            long t0 = System.currentTimeMillis();
            int n = Runtime.getRuntime().availableProcessors();
            threads = n >= 6 ? 4 : (n >= 3 ? 3 : 2);
            OfflineTtsKokoroModelConfig k = OfflineTtsKokoroModelConfig.builder()
                .setModel(new File(dir, MODEL).getAbsolutePath())
                .setVoices(new File(dir, "voices.bin").getAbsolutePath())
                .setTokens(new File(dir, "tokens.txt").getAbsolutePath())
                .setDataDir(new File(dir, "espeak-ng-data").getAbsolutePath())
                .build();
            OfflineTtsModelConfig m = OfflineTtsModelConfig.builder()
                .setKokoro(k).setNumThreads(threads).setDebug(debug).setProvider("cpu").build();
            OfflineTtsConfig cfg = OfflineTtsConfig.builder().setModel(m).build();
            tts = new OfflineTts(cfg);
            initMs = System.currentTimeMillis() - t0;
            ready = true;
            // One throwaway synth so the first real speak() skips the ONNX cold start.
            msg = "warming up";
            long w0 = System.currentTimeMillis();
            try { GeneratedAudio w = tts.generate("\u0645", 0, 1.0f); if (w != null) { w.getSamples(); } } catch (Throwable t) { }
            warmMs = System.currentTimeMillis() - w0;
            msg = "ready";
        } catch (Throwable t) {
            err = "init: " + t;
            msg = "init failed";
            ready = false;
        } finally {
            loading = false;
        }
    }

    @JavascriptInterface public void speak(final String text, final float speed) {
        if (!ready || tts == null) { err = "speak: not ready"; return; }
        stop();
        stopFlag = false;
        final String t = text == null ? "" : text;
        final float sp = (speed < 0.5f || speed > 2.0f) ? 1.0f : speed;
        worker = new Thread(new Runnable() { public void run() { doSpeak(t, sp, false); } }, "nabra-speak");
        worker.start();
    }

    /* Measure real speed: synth one fixed sentence without playing it. */
    @JavascriptInterface public void runBench() {
        if (!ready || tts == null) { bench = "not ready"; return; }
        bench = "running";
        new Thread(new Runnable() {
            public void run() {
                try {
                    String s = "\u0627\u0644\u0633\u0644\u0627\u0645 \u0639\u0644\u064a\u0643\u0645 \u0648\u0631\u062d\u0645\u0629 \u0627\u0644\u0644\u0647\u060c \u0623\u0647\u0644\u0627 \u0628\u064a\u0643 \u0641\u064a \u062a\u0637\u0628\u064a\u0642\u064a \u0627\u0644\u062c\u062f\u064a\u062f.";
                    String r = "";
                    for (int i = 0; i < 2; i++) {
                        long t0 = System.currentTimeMillis();
                        GeneratedAudio a = tts.generate(s, 0, 1.0f);
                        long ms = System.currentTimeMillis() - t0;
                        long au = (long) (a.getSamples().length * 1000.0 / a.getSampleRate());
                        r += "run" + (i + 1) + ": synth " + ms + "ms for " + au + "ms audio (x" + String.format("%.2f", au / (double) Math.max(1, ms)) + " realtime); ";
                    }
                    bench = r;
                } catch (Throwable e) { bench = "bench failed: " + e; }
            }
        }, "nabra-bench").start();
    }

    private List<String> split(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            cur.append(c);
            boolean end = c == '.' || c == '!' || c == '?' || c == '\n' || c == '\u061f' || c == '\u061b';
            boolean soft = c == ',' || c == '\u060c' || c == ':';
            if (end || (soft && cur.length() > 90) || cur.length() > 160) {
                String s = cur.toString().trim();
                if (s.length() > 0) { out.add(s); }
                cur.setLength(0);
            }
        }
        String s = cur.toString().trim();
        if (s.length() > 0) { out.add(s); }
        return out;
    }

    private void jsCb(final String name) {
        if (web == null) { return; }
        web.post(new Runnable() { public void run() { web.evaluateJavascript("window." + name + " && window." + name + "()", null); }});
    }

    private void doSpeak(String text, float speed, boolean quiet) {
        speaking = true;
        AudioTrack at = null;
        long totalFrames = 0;
        try {
            List<String> parts = split(text);
            for (int i = 0; i < parts.size() && !stopFlag; i++) {
                String p = parts.get(i);
                if (p.replaceAll("[\\s\\p{Punct}]", "").length() == 0) { continue; }
                lastChunk = "chunk " + (i + 1) + "/" + parts.size();
                long t0 = System.currentTimeMillis();
                GeneratedAudio a = tts.generate(p, 0, speed);
                lastSynthMs = System.currentTimeMillis() - t0;
                float[] s = a.getSamples();
                if (s == null || s.length == 0 || a.getSampleRate() <= 0) {
                    err = "speak: engine returned empty audio for: " + (p.length() > 40 ? p.substring(0, 40) : p);
                    break;
                }
                lastAudioMs = (long) (s.length * 1000.0 / a.getSampleRate());
                if (stopFlag) { break; }
                if (at == null) {
                    int rate = a.getSampleRate();
                    if (rate < 4000 || rate > 48000) {
                        throw new IllegalStateException("bad sample rate from engine: " + rate);
                    }
                    // PCM_16BIT: guaranteed on every device (PCM_FLOAT is not, and
                    // getMinBufferSize is only documented for PCM 8/16-bit). Float samples
                    // are clamped to [-1,1] on conversion so loud parts cannot clip/crackle.
                    int minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    if (minBuf <= 0) {
                        throw new IllegalStateException("getMinBufferSize=" + minBuf + " at " + rate + "Hz/16bit");
                    }
                    int size = Math.max(minBuf, rate * 2 * 10);
                    // Builder + explicit attributes: the legacy STREAM_MUSIC constructor misroutes on some devices.
                    at = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                        .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                        .setBufferSizeInBytes(size)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build();
                    lastRate = rate;
                    synchronized (lock) { track = at; }
                    at.play();
                    jsCb("__onSpeakStart");
                }
                short[] pcm = new short[s.length];
                for (int k = 0; k < s.length; k++) {
                    float v = s[k];
                    if (v > 1.0f) { v = 1.0f; } else if (v < -1.0f) { v = -1.0f; }
                    pcm[k] = (short) (v * 32767);
                }
                lastSamples = s.length;
                int off = 0;
                while (off < pcm.length && !stopFlag) {
                    int w = at.write(pcm, off, pcm.length - off, AudioTrack.WRITE_BLOCKING);
                    lastWriteRet = w;
                    if (w < 0) {
                        err = "speak: AudioTrack write=" + w + " state=" + at.getState() + " play=" + at.getPlayState();
                        break;
                    }
                    if (w == 0) { break; }
                    off += w;
                    totalFrames += w;
                    lastFrames = at.getPlaybackHeadPosition() & 0xffffffffL;
                }
            }
            if (at != null && !stopFlag) {
                // drain until the head has played every written frame; a stall is not "done"
                long d0 = System.currentTimeMillis();
                long end = d0 + 60000;
                while (!stopFlag && System.currentTimeMillis() < end) {
                    int pos = at.getPlaybackHeadPosition();
                    if (pos >= totalFrames) { break; }
                    Thread.sleep(200);
                }
                drainMs = System.currentTimeMillis() - d0;
            }
        } catch (Throwable t) {
            err = "speak: " + t;
        } finally {
            try { if (at != null) { at.stop(); at.release(); } } catch (Throwable t) { }
            synchronized (lock) { if (track == at) { track = null; } }
            speaking = false;
            jsCb("__onSpeakDone");
        }
    }

    @JavascriptInterface public void stop() {
        stopFlag = true;
        synchronized (lock) {
            try { if (track != null) { track.pause(); track.flush(); } } catch (Throwable t) { }
        }
        Thread w = worker;
        if (w != null && w != Thread.currentThread()) {
            try { w.join(1500); } catch (Throwable t) { }
        }
    }

    @JavascriptInterface public void deleteFiles() {
        stop();
        ready = false;
        try { if (tts != null) { tts.release(); } } catch (Throwable t) { }
        tts = null;
        delTree(dir);
        dir.mkdirs();
        msg = "deleted";
        dlDone = 0;
    }

    private static void delTree(File f) {
        File[] k = f.listFiles();
        if (k != null) { for (File x : k) { delTree(x); } }
        f.delete();
    }
}
