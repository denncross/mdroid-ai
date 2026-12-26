package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Local Voice (v0.8): offline speech-to-text with a Whisper
 * Base model that runs inside Mdroid AI. No provider API,
 * no API key, no credit, audio never leaves the phone.
 *
 * The model (~57 MB, ggml-base-q5_1) is NOT bundled in the
 * APK. The user downloads it once in Settings,
 * Speech-to-Text (resumable, SHA-256 checked), and it is
 * stored in app storage. Transcription runs the bundled
 * whisper.cpp engine (libwhisper.so, arm64 Android NDK
 * bionic PIE build since v0.13; the earlier static glibc
 * binary never completed on-device and its failure was
 * swallowed as "No speech heard") on a
 * 16 kHz mono WAV recorded in-app, in supported languages,
 * language Auto by default.
 *
 * Provider API mode stays available in the same settings;
 * this class only owns the local route.
 */
final class LocalVoice {
    private LocalVoice() { }

    static final String MODEL_NAME = "Whisper Base";
    static final String MODEL_FILE = "ggml-base-q5_1.bin";
    static final String MODEL_URL =
            "https://huggingface.co/ggerganov/whisper.cpp"
            + "/resolve/main/ggml-base-q5_1.bin";
    // Verified from the host download of the same URL.
    static final long MODEL_BYTES = 59707625L;
    static final String MODEL_SHA256 =
            "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898";

    private static final AtomicBoolean DOWNLOADING =
            new AtomicBoolean(false);
    private static volatile boolean cancelDownload;

    interface Progress {
        void onProgress(long done, long total);
        void onDone(boolean ok, String message);
    }

    interface TranscriptCallback {
        void onTranscript(String text);
        void onError(String message);
        void onCancelled();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("ai_agent",
                Context.MODE_PRIVATE);
    }

    /** "phone", "local" or "provider". Unset: local when no
     *  provider transcription model was ever configured, so
     *  existing users are never switched silently. */
    static String mode(Context ctx) {
        String m = prefs(ctx).getString("stt_mode", "");
        String providerModel = prefs(ctx)
                .getString("stt_model", "").trim();
        return RequestShrink.normalizeSttMode(m,
                !providerModel.isEmpty());
    }

    static void setMode(Context ctx, String mode) {
        prefs(ctx).edit().putString("stt_mode", mode).apply();
    }

    static boolean isLocalMode(Context ctx) {
        return "local".equals(mode(ctx));
    }

    static boolean isPhoneMode(Context ctx) {
        return "phone".equals(mode(ctx));
    }

    /** Saved language code, or "auto". Any previously
     *  saved code keeps working after upgrades. */
    static String language(Context ctx) {
        String l = prefs(ctx).getString("stt_lang", "auto");
        if (l == null || l.trim().isEmpty()) return "auto";
        return l.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Supported transcription language codes. */
    static final String[][] LANGUAGES = {
            {"en", "English"}, {"ms", "Bahasa Melayu"},
            {"id", "Bahasa Indonesia"}, {"ar", "Arabic"},
            {"bn", "Bengali"}, {"zh", "Chinese"},
            {"nl", "Dutch"}, {"fr", "French"},
            {"de", "German"}, {"hi", "Hindi"},
            {"it", "Italian"}, {"ja", "Japanese"},
            {"ko", "Korean"}, {"fa", "Persian"},
            {"pl", "Polish"}, {"pt", "Portuguese"},
            {"ru", "Russian"}, {"es", "Spanish"},
            {"ta", "Tamil"}, {"th", "Thai"},
            {"tr", "Turkish"}, {"ur", "Urdu"},
            {"vi", "Vietnamese"}};

    static String languageLabel(String code) {
        for (String[] l : LANGUAGES) {
            if (l[0].equals(code)) return l[1];
        }
        return code;
    }

    static void setLanguage(Context ctx, String lang) {
        prefs(ctx).edit().putString("stt_lang", lang).apply();
    }

    static File modelDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "voice");
        dir.mkdirs();
        return dir;
    }

    static File modelFile(Context ctx) {
        return new File(modelDir(ctx), MODEL_FILE);
    }

    private static File partFile(Context ctx) {
        return new File(modelDir(ctx), MODEL_FILE + ".part");
    }

    static boolean isDownloaded(Context ctx) {
        File f = modelFile(ctx);
        if (!f.isFile()) return false;
        if (MODEL_BYTES > 0) return f.length() == MODEL_BYTES;
        return f.length() > 10_000_000L;
    }

    static long storedBytes(Context ctx) {
        long total = 0;
        File f = modelFile(ctx);
        if (f.isFile()) total += f.length();
        File p = partFile(ctx);
        if (p.isFile()) total += p.length();
        return total;
    }

    static String humanBytes(long bytes) {
        if (bytes <= 0) return "0 MB";
        double mb = bytes / 1048576.0;
        return mb >= 100
                ? Math.round(mb) + " MB"
                : String.format(java.util.Locale.US,
                        "%.1f MB", mb);
    }

    static boolean deleteModel(Context ctx) {
        boolean a = modelFile(ctx).delete();
        boolean b = partFile(ctx).delete();
        return a || b;
    }

    static boolean isDownloading() {
        return DOWNLOADING.get();
    }

    static void cancelDownload() {
        cancelDownload = true;
    }

    /**
     * Download the model once, resumable: a partial file is
     * continued with an HTTP Range request when the server
     * allows it, otherwise restarted cleanly. The finished
     * file is size/hash checked before it becomes the model.
     * Callbacks run on a background thread.
     */
    static void download(Context ctx, Progress progress) {
        if (!DOWNLOADING.compareAndSet(false, true)) {
            progress.onDone(false,
                    "Download already running.");
            return;
        }
        cancelDownload = false;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                File part = partFile(app);
                long have = part.isFile() ? part.length() : 0;
                if (MODEL_BYTES > 0 && have > MODEL_BYTES) {
                    part.delete();
                    have = 0;
                }
                conn = (HttpURLConnection) new URL(MODEL_URL)
                        .openConnection();
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(true);
                if (have > 0) {
                    conn.setRequestProperty("Range",
                            "bytes=" + have + "-");
                }
                int status = conn.getResponseCode();
                boolean resume = have > 0 && status == 206;
                if (status != 200 && status != 206) {
                    throw new Exception("Download failed "
                            + "(HTTP " + status + "). Check "
                            + "internet and try again.");
                }
                if (!resume) have = 0;
                long total = MODEL_BYTES;
                long length = conn.getContentLengthLong();
                if (length > 0) total = have + length;
                long done = have;
                try (InputStream in = conn.getInputStream();
                     OutputStream out = new FileOutputStream(
                             part, resume)) {
                    byte[] buf = new byte[65536];
                    int n;
                    long lastReport = 0;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelDownload) {
                            throw new Exception(
                                    "Download cancelled. "
                                    + "Tap Download to resume "
                                    + "where it stopped.");
                        }
                        out.write(buf, 0, n);
                        done += n;
                        long now = System.currentTimeMillis();
                        if (now - lastReport > 300) {
                            lastReport = now;
                            progress.onProgress(done, total);
                        }
                    }
                }
                progress.onProgress(done, total);
                if (MODEL_BYTES > 0
                        && part.length() != MODEL_BYTES) {
                    throw new Exception("Download incomplete ("
                            + humanBytes(part.length())
                            + " of "
                            + humanBytes(MODEL_BYTES)
                            + "). Tap Download to resume.");
                }
                if (!MODEL_SHA256.isEmpty()
                        && !MODEL_SHA256.equalsIgnoreCase(
                                sha256(part))) {
                    part.delete();
                    throw new Exception("Downloaded file did "
                            + "not pass its safety check, so "
                            + "it was deleted. Tap Download "
                            + "to try again.");
                }
                File dest = modelFile(app);
                if (dest.exists()) dest.delete();
                if (!part.renameTo(dest)) {
                    throw new Exception("Could not save the "
                            + "model inside the app.");
                }
                progress.onDone(true, MODEL_NAME
                        + " downloaded. Mic now works offline.");
            } catch (Exception e) {
                progress.onDone(false, e.getMessage() == null
                        ? "Download failed. Try again."
                        : e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
                DOWNLOADING.set(false);
            }
        }, "whisper-download").start();
    }

    private static String sha256(File file) throws Exception {
        MessageDigest digest =
                MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                digest.update(buf, 0, n);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) {
            sb.append(String.format(
                    java.util.Locale.US, "%02x", b));
        }
        return sb.toString();
    }

    // ------------------------------------------------ last test
    // recording (v0.9 diagnosis): every local recording is
    // kept as last-test.wav so it can be played back or
    // shared from Settings when transcription fails.

    static File lastRecordingFile(Context ctx) {
        return new File(modelDir(ctx), "last-test.wav");
    }

    static boolean hasLastRecording(Context ctx) {
        File f = lastRecordingFile(ctx);
        return f.isFile() && f.length() > 16000;
    }

    private static void keepLastRecording(Context ctx,
            File wav) {
        try {
            File dest = lastRecordingFile(ctx);
            try (InputStream in = new FileInputStream(wav);
                 OutputStream out = new FileOutputStream(
                         dest)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------ WAV prep
    // v0.9 "No speech heard" fix: phone recordings can be
    // quiet, so before Whisper sees the audio we remove DC
    // offset, normalize gain to a healthy peak, and pad
    // silence at both ends. Pure math, host-tested.

    static final class WavInfo {
        double seconds;
        double peakPercent;
        double rmsPercent;
    }

    /** Read 16 kHz mono PCM16 samples (skips WAV header). */
    private static short[] readSamples(File wav)
            throws Exception {
        byte[] raw = new byte[(int) wav.length()];
        try (InputStream in = new FileInputStream(wav)) {
            int off = 0;
            while (off < raw.length) {
                int n = in.read(raw, off, raw.length - off);
                if (n <= 0) break;
                off += n;
            }
        }
        // Find the "data" chunk instead of assuming 44.
        int dataOff = 44;
        for (int i = 12; i + 8 <= raw.length; i++) {
            if (raw[i] == 'd' && raw[i + 1] == 'a'
                    && raw[i + 2] == 't' && raw[i + 3] == 'a') {
                dataOff = i + 8;
                break;
            }
        }
        int count = Math.max(0, (raw.length - dataOff) / 2);
        short[] samples = new short[count];
        for (int i = 0; i < count; i++) {
            samples[i] = (short) ((raw[dataOff + i * 2]
                    & 0xff) | (raw[dataOff + i * 2 + 1] << 8));
        }
        return samples;
    }

    static WavInfo analyze(short[] samples) {
        WavInfo info = new WavInfo();
        info.seconds = samples.length / 16000.0;
        int peak = 0;
        double sum = 0;
        for (short v : samples) {
            int a = Math.abs((int) v);
            if (a > peak) peak = a;
            sum += (double) v * v;
        }
        info.peakPercent = peak * 100.0 / 32768.0;
        info.rmsPercent = samples.length == 0 ? 0
                : Math.sqrt(sum / samples.length)
                        * 100.0 / 32768.0;
        return info;
    }

    /**
     * DC-remove, gain-normalize to 89% peak (gain capped
     * at 120x so pure noise is not exploded), pad 0.5 s of
     * silence at both ends. Returns new samples.
     */
    static short[] normalize(short[] in) {
        if (in.length == 0) return in;
        double mean = 0;
        for (short v : in) mean += v;
        mean /= in.length;
        int peak = 0;
        for (short v : in) {
            int a = (int) Math.abs(v - mean);
            if (a > peak) peak = a;
        }
        double gain = peak <= 0 ? 1.0
                : Math.min(0.89 * 32768.0 / peak, 120.0);
        int pad = 8000;
        short[] out = new short[in.length + pad * 2];
        for (int i = 0; i < in.length; i++) {
            double v = (in[i] - mean) * gain;
            if (v > 32767) v = 32767;
            if (v < -32768) v = -32768;
            out[pad + i] = (short) Math.round(v);
        }
        return out;
    }

    private static void writeWav(File dest, short[] samples)
            throws Exception {
        try (OutputStream out = new FileOutputStream(dest)) {
            out.write(WavRecorder.wavHeader(
                    samples.length * 2L));
            byte[] buf = new byte[65536];
            int pos = 0;
            for (short v : samples) {
                buf[pos++] = (byte) v;
                buf[pos++] = (byte) (v >> 8);
                if (pos >= buf.length - 2) {
                    out.write(buf, 0, pos);
                    pos = 0;
                }
            }
            if (pos > 0) out.write(buf, 0, pos);
        }
    }

    /** Drop Whisper non-speech markers like [BLANK_AUDIO]. */
    static String cleanTranscript(String text) {
        if (text == null) return "";
        String t = text.replaceAll("\\[[^\\]]*\\]", " ")
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\s+", " ").trim();
        String low = t.toLowerCase(java.util.Locale.ROOT);
        if (low.equals("blank audio")
                || low.equals("no speech")
                || low.equals("silence")
                || low.equals("music")) {
            return "";
        }
        return t;
    }

    /**
     * Transcribe a 16 kHz mono WAV with the local model.
     * Runs on the caller's thread; call from background.
     *
     * v0.9: normalize first, then up to three passes
     * before giving up — chosen language with a local
     * prompt and a less strict no-speech threshold, then
     * a beam-search retry, then forced English.
     * (Whisper discards a segment when its no-speech
     * probability is ABOVE --no-speech-thold, so raising
     * the threshold makes it less strict, not more.)
     */
    static String transcribe(Context ctx, File wav)
            throws Exception {
        if (!isDownloaded(ctx)) {
            throw new Exception("Local voice model is not "
                    + "downloaded yet. Open Settings, "
                    + "Speech-to-Text and tap Download.");
        }
        File engine = new File(ctx.getApplicationInfo()
                .nativeLibraryDir, "libwhisper.so");
        if (!engine.isFile()) {
            throw new Exception("Local voice engine is "
                    + "missing in this build.");
        }
        verifyModelHash(ctx);
        keepLastRecording(ctx, wav);
        short[] samples = readSamples(wav);
        WavInfo info = analyze(samples);
        File prepared = new File(ctx.getCacheDir(),
                "whisper-in-" + System.currentTimeMillis()
                + ".wav");
        writeWav(prepared, normalize(samples));
        String chosen = language(ctx);
        String localPrompt = "Transkripsi percakapan ini "
                + "dengan tepat. Hai Mdroid, tolong buka "
                + "Chrome dan cari harga telefon.";
        // {language, prompt, noSpeechThold, logprobThold}
        String[][] passes;
        if ("en".equals(chosen)) {
            passes = new String[][]{
                    {"en", "", "0.85", "-2.0"},
                    {"en", "", "0.95", "-3.0"},
                    {"ms", localPrompt, "0.95", "-3.0"}};
        } else if (!"auto".equals(chosen)) {
            passes = new String[][]{
                    {chosen, localPrompt, "0.85", "-2.0"},
                    {chosen, localPrompt, "0.95", "-3.0"},
                    {"en", "", "0.95", "-3.0"}};
        } else {
            passes = new String[][]{
                    {"auto", localPrompt, "0.85", "-2.0"},
                    {"ms", localPrompt, "0.95", "-3.0"},
                    {"en", "", "0.95", "-3.0"}};
        }
        try {
            for (int pass = 0; pass < passes.length;
                    pass++) {
                String[] p = passes[pass];
                java.util.List<String> cmd =
                        new java.util.ArrayList<>();
                cmd.add(engine.getAbsolutePath());
                cmd.add("-m");
                cmd.add(modelFile(ctx).getAbsolutePath());
                cmd.add("-f");
                cmd.add(prepared.getAbsolutePath());
                cmd.add("-l");
                cmd.add(p[0]);
                cmd.add("-t");
                // v0.13: 2 threads, less memory pressure
                // on 4 GB phones than 4.
                cmd.add("2");
                cmd.add("-nt");
                cmd.add("-np");
                cmd.add("-sns");
                cmd.add("-nth");
                cmd.add(p[2]);
                cmd.add("-lpt");
                cmd.add(p[3]);
                if (pass > 0) {
                    cmd.add("-bs");
                    cmd.add("5");
                    cmd.add("-bo");
                    cmd.add("5");
                    cmd.add("-tp");
                    cmd.add("0.2");
                    cmd.add("-tpi");
                    cmd.add("0.2");
                }
                if (!p[1].isEmpty()) {
                    cmd.add("--prompt");
                    cmd.add(p[1]);
                }
                String prefix = new File(ctx.getCacheDir(),
                        "whisper-out-"
                        + System.currentTimeMillis()
                        + "-" + pass).getAbsolutePath();
                cmd.add("-otxt");
                cmd.add("-of");
                cmd.add(prefix);
                String text = runWhisper(cmd, prefix);
                String clean = cleanTranscript(text);
                if (!clean.isEmpty()) return clean;
            }
        } finally {
            prepared.delete();
        }
        throw new Exception("No speech heard in "
                + String.format(java.util.Locale.US,
                        "%.1f", info.seconds)
                + "s recording (peak level "
                + Math.round(info.peakPercent)
                + "%). Speak a full sentence close to "
                + "the phone, or play the last recording "
                + "in Settings, Speech-to-Text to check "
                + "what the mic captured."
                + (info.peakPercent < 2
                        ? " The level is very low, so the "
                                + "mic may be blocked."
                        : ""));
    }

    /**
     * Verify the downloaded model file against its known
     * SHA-256 before transcription (v0.13). Cached by
     * size+modified time so the 57 MB file is not hashed
     * on every recording. A mismatch means the file is
     * corrupted: say so and point at re-download instead
     * of letting the engine fail silently.
     */
    static void verifyModelHash(Context ctx)
            throws Exception {
        File model = modelFile(ctx);
        String stamp = model.length() + ":"
                + model.lastModified();
        SharedPreferences p = prefs(ctx);
        if (stamp.equals(p.getString("model_sha_ok", ""))) {
            return;
        }
        if (!MODEL_SHA256.equalsIgnoreCase(sha256(model))) {
            p.edit().remove("model_sha_ok").apply();
            throw new Exception("Local voice model file is "
                    + "damaged (safety check failed). Open "
                    + "Settings, Speech-to-Text, delete the "
                    + "model and download it again.");
        }
        p.edit().putString("model_sha_ok", stamp).apply();
    }

    /** Last {@code max} chars of engine output, trimmed. */
    static String tail(String output, int max) {
        if (output == null) return "";
        String t = output.trim();
        return t.length() <= max ? t
                : t.substring(t.length() - max).trim();
    }

    /**
     * Plain engine-failure message (v0.13). An engine
     * crash/failure must never be reported as
     * "No speech heard".
     */
    static String engineError(int exitCode, String output,
            boolean outputFileMissing) {
        String detail = tail(output, 500);
        return "Local voice engine failed (exit "
                + exitCode
                + (outputFileMissing
                        ? ", no result file" : "")
                + "). Your recording was fine; the engine "
                + "did not finish. Open Settings, "
                + "Speech-to-Text and tap Test engine."
                + (detail.isEmpty() ? ""
                        : "\nEngine said: " + detail);
    }

    private static final class EngineResult {
        int exitCode;
        String output = "";
        boolean timedOut;
    }

    private static EngineResult runEngine(
            java.util.List<String> cmd, int timeoutSec)
            throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        StringBuilder output = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(
                            process.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    synchronized (output) {
                        output.append(line).append("\n");
                        if (output.length() > 8000) {
                            output.delete(0,
                                    output.length() - 8000);
                        }
                    }
                }
            } catch (Exception ignored) { }
        }, "whisper-read");
        reader.start();
        EngineResult result = new EngineResult();
        boolean finished = process.waitFor(timeoutSec,
                TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            result.timedOut = true;
            result.exitCode = -1;
        } else {
            result.exitCode = process.exitValue();
        }
        reader.join(2000);
        synchronized (output) {
            result.output = output.toString();
        }
        return result;
    }

    private static String runWhisper(
            java.util.List<String> cmd, String prefix)
            throws Exception {
        EngineResult result = runEngine(cmd, 240);
        if (result.timedOut) {
            throw new Exception("Local transcription took "
                    + "too long and was stopped. Try a "
                    + "shorter recording.");
        }
        File txt = new File(prefix + ".txt");
        if (result.exitCode != 0 || !txt.isFile()) {
            boolean missing = !txt.isFile();
            if (txt.isFile()) txt.delete();
            throw new Exception(engineError(
                    result.exitCode, result.output, missing));
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(
                        new FileInputStream(txt),
                        StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(line.trim());
            }
        }
        txt.delete();
        return sb.toString().replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Engine self-test for Settings (v0.13): run the
     * bundled engine with --version, verify the model
     * hash, then transcribe a generated 1-second test
     * tone. Returns a plain pass/fail report with the
     * engine's own words on failure. Call from a
     * background thread.
     */
    static String selfTest(Context ctx) {
        StringBuilder report = new StringBuilder();
        File engine = new File(ctx.getApplicationInfo()
                .nativeLibraryDir, "libwhisper.so");
        if (!engine.isFile()) {
            return "FAIL: local voice engine is missing "
                    + "in this build.";
        }
        try {
            java.util.List<String> versionCmd =
                    new java.util.ArrayList<>();
            versionCmd.add(engine.getAbsolutePath());
            versionCmd.add("--version");
            EngineResult v = runEngine(versionCmd, 30);
            if (v.timedOut || v.exitCode != 0) {
                return "FAIL: engine did not start (exit "
                        + v.exitCode + ").\n"
                        + tail(v.output, 500);
            }
            report.append("Engine starts: OK (")
                    .append(tail(v.output, 120))
                    .append(")\n");
        } catch (Exception e) {
            return "FAIL: engine could not run: "
                    + e.getMessage();
        }
        if (!isDownloaded(ctx)) {
            report.append("Model: not downloaded yet. "
                    + "Download it, then test again.");
            return report.toString();
        }
        try {
            verifyModelHash(ctx);
            report.append("Model safety check: OK\n");
        } catch (Exception e) {
            report.append("Model safety check: FAIL\n")
                    .append(e.getMessage());
            return report.toString();
        }
        File wav = new File(ctx.getCacheDir(),
                "whisper-selftest.wav");
        try {
            short[] tone = new short[16000];
            for (int i = 0; i < tone.length; i++) {
                tone[i] = (short) (6000 * Math.sin(
                        2 * Math.PI * 440 * i / 16000.0));
            }
            writeWav(wav, tone);
            String prefix = new File(ctx.getCacheDir(),
                    "whisper-selftest-out")
                    .getAbsolutePath();
            java.util.List<String> cmd =
                    new java.util.ArrayList<>();
            cmd.add(engine.getAbsolutePath());
            cmd.add("-m");
            cmd.add(modelFile(ctx).getAbsolutePath());
            cmd.add("-f");
            cmd.add(wav.getAbsolutePath());
            cmd.add("-l");
            cmd.add("en");
            cmd.add("-t");
            cmd.add("2");
            cmd.add("-nt");
            cmd.add("-np");
            cmd.add("-otxt");
            cmd.add("-of");
            cmd.add(prefix);
            EngineResult r = runEngine(cmd, 180);
            File txt = new File(prefix + ".txt");
            boolean hasTxt = txt.isFile();
            if (hasTxt) txt.delete();
            if (r.timedOut) {
                report.append("Test transcription: FAIL "
                        + "(timed out)");
            } else if (r.exitCode != 0 || !hasTxt) {
                report.append("Test transcription: FAIL\n")
                        .append(engineError(r.exitCode,
                                r.output, !hasTxt));
            } else {
                report.append("Test transcription: OK\n"
                        + "Local voice engine works on "
                        + "this phone.");
            }
        } catch (Exception e) {
            report.append("Test transcription: FAIL\n")
                    .append(e.getMessage());
        } finally {
            wav.delete();
        }
        return report.toString();
    }

    // ------------------------------------------------ recorder

    /** 16 kHz mono PCM recorder writing a WAV file. */
    static final class WavRecorder {
        private AudioRecord recorder;
        private Thread thread;
        private volatile boolean recording;
        private volatile double level;
        private File file;
        private long startedMs;

        boolean start(File out) {
            try {
                int rate = 16000;
                int min = AudioRecord.getMinBufferSize(rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) return false;
                recorder = new AudioRecord(
                        MediaRecorder.AudioSource.MIC, rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(min, rate));
                if (recorder.getState()
                        != AudioRecord.STATE_INITIALIZED) {
                    recorder.release();
                    recorder = null;
                    return false;
                }
                file = out;
                recording = true;
                startedMs = System.currentTimeMillis();
                recorder.startRecording();
                thread = new Thread(this::pump,
                        "wav-record");
                thread.start();
                return true;
            } catch (Exception e) {
                return false;
            }
        }

        private void pump() {
            try (RandomAccessFile raf =
                    new RandomAccessFile(file, "rw")) {
                raf.setLength(0);
                raf.write(new byte[44]); // WAV header, patched
                byte[] buf = new byte[3200];
                long dataBytes = 0;
                while (recording) {
                    int n = recorder.read(buf, 0, buf.length);
                    if (n > 0) {
                        raf.write(buf, 0, n);
                        dataBytes += n;
                        double sum = 0;
                        for (int i = 0; i + 1 < n; i += 2) {
                            int sample = (buf[i] & 0xff)
                                    | (buf[i + 1] << 8);
                            sum += (double) sample * sample;
                        }
                        double rms = Math.sqrt(
                                sum / (n / 2.0));
                        level = Math.min(1.0, rms / 9000.0);
                    }
                }
                raf.seek(0);
                raf.write(wavHeader(dataBytes));
            } catch (Exception ignored) { }
        }

        static byte[] wavHeader(long dataBytes) {
            byte[] h = new byte[44];
            putAscii(h, 0, "RIFF");
            putInt(h, 4, 36 + dataBytes);
            putAscii(h, 8, "WAVE");
            putAscii(h, 12, "fmt ");
            putInt(h, 16, 16);
            putShort(h, 20, 1);      // PCM
            putShort(h, 22, 1);      // mono
            putInt(h, 24, 16000);    // sample rate
            putInt(h, 28, 32000);    // byte rate
            putShort(h, 32, 2);      // block align
            putShort(h, 34, 16);     // bits
            putAscii(h, 36, "data");
            putInt(h, 40, dataBytes);
            return h;
        }

        private static void putAscii(byte[] h, int off,
                String s) {
            for (int i = 0; i < s.length(); i++) {
                h[off + i] = (byte) s.charAt(i);
            }
        }

        private static void putInt(byte[] h, int off,
                long v) {
            h[off] = (byte) v;
            h[off + 1] = (byte) (v >> 8);
            h[off + 2] = (byte) (v >> 16);
            h[off + 3] = (byte) (v >> 24);
        }

        private static void putShort(byte[] h, int off,
                int v) {
            h[off] = (byte) v;
            h[off + 1] = (byte) (v >> 8);
        }

        double level() {
            return level;
        }

        long elapsedMs() {
            return System.currentTimeMillis() - startedMs;
        }

        /** Stop and return the WAV file (null if too short). */
        File stop() {
            recording = false;
            try {
                if (recorder != null) {
                    recorder.stop();
                    recorder.release();
                }
            } catch (Exception ignored) { }
            recorder = null;
            try {
                if (thread != null) thread.join(1500);
            } catch (Exception ignored) { }
            if (file == null || !file.isFile()
                    || file.length() < 16000) {
                return null;
            }
            return file;
        }

        void cancel() {
            File f = stop();
            if (f != null) f.delete();
            else if (file != null) file.delete();
        }
    }

    // ------------------------------------------------ dialogs

    private static int dp(Activity a, int v) {
        return Math.round(v * a.getResources()
                .getDisplayMetrics().density);
    }

    private static GradientDrawable card(Activity a, int fill,
            int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(a, radiusDp));
        if (stroke != 0) d.setStroke(dp(a, 1), stroke);
        return d;
    }

    /**
     * Record with the local model and transcribe offline.
     * Caller must already hold RECORD_AUDIO permission and
     * the model must be downloaded.
     */
    static void recordAndTranscribe(Activity activity,
            Theme theme, TranscriptCallback callback) {
        final Handler ui = new Handler(
                Looper.getMainLooper());
        File wav = new File(activity.getCacheDir(),
                "voice-" + System.currentTimeMillis()
                + ".wav");
        WavRecorder recorder = new WavRecorder();
        if (!recorder.start(wav)) {
            callback.onError("Could not start the "
                    + "microphone. Check microphone "
                    + "permission for Mdroid AI.");
            return;
        }
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 22), dp(activity, 16),
                dp(activity, 22), dp(activity, 8));
        TextView timer = new TextView(activity);
        timer.setText("Recording  0s");
        timer.setTextSize(16);
        timer.setTextColor(theme.text);
        timer.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(timer);
        LinearLayout wave = new LinearLayout(activity);
        wave.setOrientation(LinearLayout.HORIZONTAL);
        wave.setGravity(Gravity.CENTER_VERTICAL);
        wave.setPadding(0, dp(activity, 18), 0,
                dp(activity, 10));
        for (int i = 0; i < 18; i++) {
            View bar = new View(activity);
            bar.setBackground(card(activity, theme.accent,
                    6, 0));
            LinearLayout.LayoutParams blp =
                    new LinearLayout.LayoutParams(
                            dp(activity, 8), dp(activity, 20));
            blp.rightMargin = dp(activity, 6);
            wave.addView(bar, blp);
        }
        box.addView(wave, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(activity, 90)));
        TextView note = new TextView(activity);
        note.setText("Speak in your language. Local model "
                + "transcribes offline in this phone, no "
                + "provider API. You check the text before "
                + "sending.");
        note.setTextSize(13);
        note.setTextColor(theme.muted);
        box.addView(note);
        final boolean[] finished = {false};
        AlertDialog dialog = new AlertDialog.Builder(activity,
                activity.getResources().getIdentifier(
                        "MdroidDialog", "style",
                        activity.getPackageName()))
                .setTitle("Voice input (local)")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("Stop and transcribe",
                        (d, w) -> {
                            if (finished[0]) return;
                            finished[0] = true;
                            File recorded = recorder.stop();
                            if (recorded == null) {
                                callback.onError(
                                        "Recording too "
                                        + "short.");
                                return;
                            }
                            Toast.makeText(activity,
                                    "Transcribing offline...",
                                    Toast.LENGTH_SHORT)
                                    .show();
                            new Thread(() -> {
                                try {
                                    String text = transcribe(
                                            activity,
                                            recorded);
                                    recorded.delete();
                                    ui.post(() -> callback
                                            .onTranscript(
                                                    text));
                                } catch (Exception e) {
                                    recorded.delete();
                                    ui.post(() -> callback
                                            .onError(
                                                    e.getMessage()));
                                }
                            }, "whisper-run").start();
                        })
                .setNegativeButton("Cancel", (d, w) -> {
                    if (finished[0]) return;
                    finished[0] = true;
                    recorder.cancel();
                    callback.onCancelled();
                })
                .create();
        dialog.show();
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (finished[0]) return;
                long secs = recorder.elapsedMs() / 1000;
                timer.setText("Recording  " + secs + "s");
                double level = recorder.level();
                for (int i = 0; i < wave.getChildCount();
                        i++) {
                    View bar = wave.getChildAt(i);
                    double waveShape = 0.35 + 0.65
                            * Math.abs(Math.sin(
                                    i * 0.7 + secs * 2.0));
                    int h = dp(activity, 10 + (int) (64
                            * level * waveShape));
                    ViewGroup.LayoutParams p =
                            bar.getLayoutParams();
                    p.height = h;
                    bar.setLayoutParams(p);
                }
                if (secs >= 120) {
                    dialog.dismiss();
                    // Same path as Stop and transcribe.
                    if (!finished[0]) {
                        finished[0] = true;
                        File recorded = recorder.stop();
                        if (recorded == null) {
                            callback.onError(
                                    "Recording too short.");
                        } else {
                            new Thread(() -> {
                                try {
                                    String text = transcribe(
                                            activity,
                                            recorded);
                                    recorded.delete();
                                    ui.post(() -> callback
                                            .onTranscript(
                                                    text));
                                } catch (Exception e) {
                                    recorded.delete();
                                    ui.post(() -> callback
                                            .onError(
                                                    e.getMessage()));
                                }
                            }, "whisper-run").start();
                        }
                    }
                    return;
                }
                ui.postDelayed(this, 240);
            }
        }, 240);
    }

    /**
     * Local mode selected but model missing: say so plainly
     * and offer the next steps instead of failing silently.
     */
    static void showNotDownloaded(Activity activity,
            Runnable fallback) {
        new AlertDialog.Builder(activity,
                activity.getResources().getIdentifier(
                        "MdroidDialog", "style",
                        activity.getPackageName()))
                .setTitle("Local voice model not downloaded")
                .setMessage("Speech-to-Text is set to Local "
                        + "model, but " + MODEL_NAME
                        + " is not in the phone yet. Download "
                        + "it once in Settings, "
                        + "Speech-to-Text, then the mic "
                        + "works offline with no provider "
                        + "API.")
                .setPositiveButton("Open Settings",
                        (d, w) -> {
                            Intent i = new Intent(activity,
                                    SettingsActivity.class);
                            i.putExtra("open_section",
                                    "Speech-to-Text");
                            activity.startActivity(i);
                        })
                .setNeutralButton("Use fallback instead",
                        (d, w) -> {
                            if (fallback != null) {
                                fallback.run();
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    static boolean hasMicPermission(Activity activity) {
        return activity.checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager
                        .PERMISSION_GRANTED;
    }

    static void requestMicPermission(Activity activity,
            int requestCode) {
        activity.requestPermissions(new String[]{
                android.Manifest.permission.RECORD_AUDIO},
                requestCode);
    }
}
