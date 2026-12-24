package com.mdroid.ai;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Persistent error log recorder. Starts when the app opens
 * (init from every activity + scheduled receiver), records
 * errors with category + error code to app-private storage,
 * survives restarts, capped with rotation. Secrets redacted.
 * Shown in Settings -> Error Log.
 */
final class LogBuffer {
    private static final int MAX_ENTRIES = 500;
    private static final long MAX_BYTES = 256 * 1024;
    private static final int MAX_MSG = 1200;
    private static File logFile;
    private static boolean sessionStarted = false;
    private static String sessionInfo = "";

    static final class Entry {
        final long time;
        final String category;
        final String code;
        final String message;
        Entry(long t, String c, String code, String m) {
            time = t; category = c; this.code = code;
            message = m;
        }
        String timeText() {
            return new SimpleDateFormat("dd MMM HH:mm:ss",
                    Locale.US).format(new Date(time));
        }
        String fullText() {
            return timeText() + " [" + category + "]"
                    + (code.isEmpty() ? "" : " [" + code + "]")
                    + " " + message;
        }
    }

    private LogBuffer() { }

    /** Call from every entry point; session marker once
     *  per process. */
    static synchronized void init(Context ctx) {
        if (ctx == null) return;
        if (logFile == null) {
            logFile = new File(ctx.getApplicationContext()
                    .getFilesDir(), "error-log.txt");
        }
        if (!sessionStarted) {
            sessionStarted = true;
            String version = "?";
            try {
                android.content.pm.PackageInfo info = ctx
                        .getPackageManager().getPackageInfo(
                                ctx.getPackageName(), 0);
                version = "v" + info.versionName
                        + " (build " + info.versionCode + ")";
            } catch (Exception ignored) { }
            sessionInfo = "Session started "
                    + new SimpleDateFormat("dd MMM HH:mm:ss",
                            Locale.US).format(new Date())
                    + " · Mdroid AI " + version;
            append(new Entry(System.currentTimeMillis(),
                    "System", "SESSION",
                    "App opened — Mdroid AI " + version));
            installCrashHandler();
        }
    }

    private static void installCrashHandler() {
        try {
            final Thread.UncaughtExceptionHandler prev =
                    Thread.getDefaultUncaughtExceptionHandler();
            Thread.setDefaultUncaughtExceptionHandler(
                    (thread, error) -> {
                        log("System", "CRASH",
                                error.getClass().getSimpleName()
                                + ": " + error.getMessage());
                        if (prev != null) {
                            prev.uncaughtException(thread,
                                    error);
                        }
                    });
        } catch (Exception ignored) { }
    }

    static String sessionInfo() {
        return sessionInfo;
    }

    /** Legacy hook: tag + message, category/code derived. */
    static synchronized void log(String tag, String message) {
        String msg = message == null ? "" : message;
        log(categoryFor(tag, msg), codeFor(msg), msg);
    }

    static synchronized void log(String category, String code,
                                 String message) {
        String msg = redact(message == null ? "" : message)
                .trim();
        if (msg.isEmpty()) msg = "(no message)";
        if (msg.length() > MAX_MSG) {
            msg = msg.substring(0, MAX_MSG) + "…";
        }
        append(new Entry(System.currentTimeMillis(),
                category == null ? "System" : category,
                code == null ? "" : code, msg));
    }

    private static String categoryFor(String tag, String msg) {
        String t = tag == null ? "" : tag.toLowerCase(
                Locale.US);
        if (t.contains("api") || t.contains("http")
                || msg.contains("HTTP ")) return "API";
        if (t.contains("mcp") || msg.contains("MCP")) {
            return "MCP";
        }
        if (t.contains("agent") || t.contains("command")
                || t.contains("team")) return "Agent";
        return "System";
    }

    private static String codeFor(String msg) {
        Matcher m = Pattern.compile(
                "HTTP\\s+(\\d{3})").matcher(msg);
        if (m.find()) return "HTTP " + m.group(1);
        m = Pattern.compile(
                "exit code\\s+(-?\\d+)").matcher(msg);
        if (m.find()) return "exit " + m.group(1);
        m = Pattern.compile(
                "\"code\"\\s*:\\s*(-?\\d+)").matcher(msg);
        if (m.find()) return "RPC " + m.group(1);
        return "";
    }

    static String redact(String s) {
        if (s == null) return "";
        s = s.replaceAll("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+",
                "Bearer ***");
        s = s.replaceAll("sk-[A-Za-z0-9_-]{8,}", "sk-***");
        s = s.replaceAll("(?i)(api[_-]?key|access[_-]?token"
                + "|auth[_-]?token|password|secret)"
                + "(\\s*[:=]\\s*)\\S+", "$1$2***");
        s = s.replaceAll("gh[pousr]_[A-Za-z0-9]{8,}",
                "gh*_***");
        return s;
    }

    private static void append(Entry e) {
        if (logFile == null) return; // init not called yet
        try {
            String line = e.time + "\t" + e.category + "\t"
                    + e.code + "\t" + escape(e.message)
                    + "\n";
            try (FileOutputStream out = new FileOutputStream(
                    logFile, true)) {
                out.write(line.getBytes(
                        StandardCharsets.UTF_8));
            }
            rotateIfNeeded();
        } catch (Exception ignored) { }
    }

    private static void rotateIfNeeded() {
        try {
            if (logFile == null
                    || logFile.length() <= MAX_BYTES) return;
            List<Entry> all = readAll();
            int keep = Math.min(all.size(), MAX_ENTRIES);
            List<Entry> tail = all.subList(
                    all.size() - keep, all.size());
            StringBuilder sb = new StringBuilder();
            for (Entry e : tail) {
                sb.append(e.time).append('\t')
                        .append(e.category).append('\t')
                        .append(e.code).append('\t')
                        .append(escape(e.message))
                        .append('\n');
            }
            // If still too big, drop oldest half.
            while (sb.length() > MAX_BYTES
                    && tail.size() > 10) {
                tail = tail.subList(tail.size() / 2,
                        tail.size());
                sb.setLength(0);
                for (Entry e : tail) {
                    sb.append(e.time).append('\t')
                            .append(e.category).append('\t')
                            .append(e.code).append('\t')
                            .append(escape(e.message))
                            .append('\n');
                }
            }
            try (FileOutputStream out = new FileOutputStream(
                    logFile, false)) {
                out.write(sb.toString().getBytes(
                        StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\")
                .replace("\t", " ")
                .replace("\r", " ")
                .replace("\n", "\\n");
    }

    private static String unescape(String s) {
        return s.replace("\\n", "\n")
                .replace("\\\\", "\\");
    }

    private static List<Entry> readAll() {
        List<Entry> out = new ArrayList<>();
        if (logFile == null || !logFile.isFile()) return out;
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(
                        new FileInputStream(logFile),
                        StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] parts = line.split("\t", 4);
                if (parts.length < 4) continue;
                try {
                    out.add(new Entry(
                            Long.parseLong(parts[0]),
                            parts[1], parts[2],
                            unescape(parts[3])));
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        if (out.size() > MAX_ENTRIES) {
            return new ArrayList<>(out.subList(
                    out.size() - MAX_ENTRIES, out.size()));
        }
        return out;
    }

    /** Newest first. */
    static synchronized List<Entry> entries() {
        List<Entry> all = readAll();
        List<Entry> rev = new ArrayList<>();
        for (int i = all.size() - 1; i >= 0; i--) {
            rev.add(all.get(i));
        }
        return rev;
    }

    static synchronized String dump() {
        List<Entry> all = readAll();
        if (all.isEmpty()) {
            return "No errors recorded yet.";
        }
        StringBuilder sb = new StringBuilder();
        for (Entry e : all) {
            sb.append(e.fullText()).append('\n');
        }
        return sb.toString();
    }

    static synchronized void clear() {
        try {
            if (logFile != null) logFile.delete();
        } catch (Exception ignored) { }
    }
}
