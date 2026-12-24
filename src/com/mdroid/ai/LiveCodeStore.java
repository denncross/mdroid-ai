package com.mdroid.ai;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live Coding session state (v0.8): real Full Agent tool
 * events (read/write/edit/run) recorded as they happen so
 * LiveCodingActivity can show the agent coding live.
 *
 * The agent writes files in chunks, not letter by letter.
 * What is shown is the real change: the file content before
 * and after each write/edit, diffed line by line, revealed
 * with a cursor by the UI. Terminal output is the real
 * command output. Nothing here is a demo or fake code.
 *
 * The last session is saved to app storage so opening Live
 * Coding while the agent is idle shows the last work, or a
 * plain empty state when there is none.
 */
final class LiveCodeStore {
    private LiveCodeStore() { }

    static final class DiffLine {
        static final int SAME = 0;
        static final int ADDED = 1;
        static final int REMOVED = 2;
        static final int CHANGED = 3;
        final int type;
        final String text;

        DiffLine(int type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    static final class FileChange {
        String path;
        String before = "";
        String after = "";
        List<DiffLine> diff = new ArrayList<>();
        int added;
        int removed;
        long updatedMs;
    }

    static final class Step {
        String label;
        String status; // Running / Done / Waiting / Failed

        Step(String label, String status) {
            this.label = label;
            this.status = status;
        }
    }

    private static final Object LOCK = new Object();
    private static boolean running;
    private static boolean localLang;
    private static String task = "";
    private static String narration = "";
    private static String activePath = "";
    private static final List<Step> steps = new ArrayList<>();
    private static final Map<String, FileChange> files =
            new LinkedHashMap<>();
    private static final StringBuilder terminal =
            new StringBuilder();
    private static long version;
    private static Runnable listener;
    private static Runnable stopCallback;
    private static Context appCtx;
    private static boolean loaded;

    static void init(Context ctx) {
        synchronized (LOCK) {
            appCtx = ctx.getApplicationContext();
            if (!loaded) {
                loaded = true;
                loadLocked();
            }
        }
    }

    static void setListener(Runnable r) {
        synchronized (LOCK) {
            listener = r;
        }
    }

    static void setStopCallback(Runnable r) {
        synchronized (LOCK) {
            stopCallback = r;
        }
    }

    static void requestStop() {
        Runnable r;
        synchronized (LOCK) {
            r = stopCallback;
        }
        if (r != null) r.run();
    }

    private static void changedLocked() {
        version++;
        Runnable r = listener;
        if (r != null) {
            try { r.run(); } catch (Exception ignored) { }
        }
    }

    static long version() {
        synchronized (LOCK) { return version; }
    }

    static boolean isRunning() {
        synchronized (LOCK) { return running; }
    }

    static boolean isLocalLang() {
        synchronized (LOCK) { return localLang; }
    }

    static String task() {
        synchronized (LOCK) { return task; }
    }

    static String narration() {
        synchronized (LOCK) { return narration; }
    }

    static String activePath() {
        synchronized (LOCK) { return activePath; }
    }

    static List<Step> steps() {
        synchronized (LOCK) {
            List<Step> copy = new ArrayList<>();
            for (Step s : steps) {
                copy.add(new Step(s.label, s.status));
            }
            return copy;
        }
    }

    static List<FileChange> files() {
        synchronized (LOCK) {
            return new ArrayList<>(files.values());
        }
    }

    static FileChange file(String path) {
        synchronized (LOCK) { return files.get(path); }
    }

    static String terminalText() {
        synchronized (LOCK) { return terminal.toString(); }
    }

    static int totalAdded() {
        synchronized (LOCK) {
            int n = 0;
            for (FileChange f : files.values()) n += f.added;
            return n;
        }
    }

    static int totalRemoved() {
        synchronized (LOCK) {
            int n = 0;
            for (FileChange f : files.values()) n += f.removed;
            return n;
        }
    }

    static boolean hasSession() {
        synchronized (LOCK) {
            return !steps.isEmpty() || !files.isEmpty()
                    || terminal.length() > 0
                    || !narration.isEmpty();
        }
    }

    /**
     * Clear the saved Live Coding display session only
     * (file tabs, diff, steps, terminal view, narration).
     * Real files in Ubuntu are never touched. Refused
     * while the agent is working so a running task can
     * never be disturbed. The persisted copy is deleted,
     * so the empty state survives reopening the screen
     * or the app; the next task starts a fresh session.
     *
     * @return true when the session was cleared
     */
    static boolean clearSession() {
        synchronized (LOCK) {
            if (running) return false;
            task = "";
            narration = "";
            activePath = "";
            localLang = false;
            steps.clear();
            files.clear();
            terminal.setLength(0);
            File file = storeFile();
            if (file != null && file.isFile()) {
                // If the delete ever failed, overwrite with
                // an empty session so nothing resurrects.
                if (!file.delete()) saveLocked();
            }
            changedLocked();
            return true;
        }
    }

    // ------------------------------------------------ events

    static void beginTask(String taskText, boolean isLocalLang) {
        synchronized (LOCK) {
            running = true;
            localLang = isLocalLang;
            task = taskText == null ? "" : taskText;
            narration = "";
            activePath = "";
            steps.clear();
            files.clear();
            terminal.setLength(0);
            steps.add(new Step(isLocalLang
                    ? "Mula kerja" : "Starting task",
                    "Running"));
            changedLocked();
        }
    }

    static void step(String label, String status) {
        if (label == null || label.isEmpty()) return;
        synchronized (LOCK) {
            for (Step s : steps) {
                if ("Running".equals(s.status)
                        && !s.label.equals(label)) {
                    s.status = "Done";
                }
            }
            Step found = null;
            for (Step s : steps) {
                if (s.label.equals(label)) found = s;
            }
            if (found == null) {
                steps.add(new Step(label, status));
            } else {
                found.status = status;
            }
            while (steps.size() > 40) steps.remove(0);
            changedLocked();
        }
    }

    static void narration(String text) {
        if (text == null || text.isEmpty()) return;
        synchronized (LOCK) {
            narration = text;
            changedLocked();
        }
    }

    static void fileRead(String path, String content) {
        if (path == null || path.isEmpty()) return;
        synchronized (LOCK) {
            FileChange f = files.get(path);
            if (f == null) {
                f = new FileChange();
                f.path = path;
                files.put(path, f);
            }
            if (f.after.isEmpty() && content != null) {
                f.before = content;
                f.after = content;
                f.diff = computeDiff(content, content);
            }
            f.updatedMs = System.currentTimeMillis();
            activePath = path;
            changedLocked();
        }
    }

    static void fileChanged(String path, String before,
            String after) {
        if (path == null || path.isEmpty()) return;
        synchronized (LOCK) {
            FileChange f = files.get(path);
            if (f == null) {
                f = new FileChange();
                f.path = path;
                f.before = before == null ? "" : before;
                files.put(path, f);
            }
            // Keep the session-original "before" so the diff
            // shows everything this task changed.
            f.after = after == null ? "" : after;
            f.diff = computeDiff(f.before, f.after);
            f.added = 0;
            f.removed = 0;
            for (DiffLine d : f.diff) {
                if (d.type == DiffLine.ADDED
                        || d.type == DiffLine.CHANGED) {
                    f.added++;
                }
                if (d.type == DiffLine.REMOVED
                        || d.type == DiffLine.CHANGED) {
                    f.removed++;
                }
            }
            f.updatedMs = System.currentTimeMillis();
            activePath = path;
            changedLocked();
            saveLocked();
        }
    }

    static void terminal(String command, String output) {
        synchronized (LOCK) {
            if (command != null && !command.isEmpty()) {
                terminal.append("$ ").append(command)
                        .append("\n");
            }
            if (output != null && !output.isEmpty()) {
                terminal.append(output);
                if (!output.endsWith("\n")) {
                    terminal.append("\n");
                }
            }
            if (terminal.length() > 30000) {
                terminal.delete(0,
                        terminal.length() - 30000);
            }
            changedLocked();
        }
    }

    static void finish(boolean ok, boolean stopped) {
        synchronized (LOCK) {
            running = false;
            for (Step s : steps) {
                if ("Running".equals(s.status)) {
                    s.status = stopped ? "Failed"
                            : ok ? "Done" : "Failed";
                }
            }
            steps.add(new Step(localLang
                    ? (stopped ? "Berhenti"
                            : ok ? "Siap" : "Ada masalah")
                    : (stopped ? "Stopped"
                            : ok ? "Done" : "Failed"),
                    stopped || !ok ? "Failed" : "Done"));
            changedLocked();
            saveLocked();
        }
    }

    // ------------------------------------------------ diff

    /**
     * Line diff. Adjacent remove+add pairs become CHANGED
     * (amber in the UI). Very large files fall back to a
     * common prefix/suffix trim so the phone never stalls.
     */
    static List<DiffLine> computeDiff(String before,
            String after) {
        String[] a = splitLines(before);
        String[] b = splitLines(after);
        List<DiffLine> raw = new ArrayList<>();
        if (a.length > 900 || b.length > 900) {
            int start = 0;
            while (start < a.length && start < b.length
                    && a[start].equals(b[start])) start++;
            int endA = a.length - 1;
            int endB = b.length - 1;
            while (endA >= start && endB >= start
                    && a[endA].equals(b[endB])) {
                endA--;
                endB--;
            }
            for (int i = 0; i < start; i++) {
                raw.add(new DiffLine(DiffLine.SAME, a[i]));
            }
            for (int i = start; i <= endA; i++) {
                raw.add(new DiffLine(DiffLine.REMOVED, a[i]));
            }
            for (int i = start; i <= endB; i++) {
                raw.add(new DiffLine(DiffLine.ADDED, b[i]));
            }
            for (int i = endA + 1; i < a.length; i++) {
                raw.add(new DiffLine(DiffLine.SAME, a[i]));
            }
            return mergeChanged(raw);
        }
        int n = a.length;
        int m = b.length;
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a[i].equals(b[j])
                        ? lcs[i + 1][j + 1] + 1
                        : Math.max(lcs[i + 1][j],
                                lcs[i][j + 1]);
            }
        }
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (a[i].equals(b[j])) {
                raw.add(new DiffLine(DiffLine.SAME, a[i]));
                i++;
                j++;
            } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
                raw.add(new DiffLine(DiffLine.REMOVED, a[i]));
                i++;
            } else {
                raw.add(new DiffLine(DiffLine.ADDED, b[j]));
                j++;
            }
        }
        while (i < n) {
            raw.add(new DiffLine(DiffLine.REMOVED, a[i++]));
        }
        while (j < m) {
            raw.add(new DiffLine(DiffLine.ADDED, b[j++]));
        }
        return mergeChanged(raw);
    }

    private static List<DiffLine> mergeChanged(
            List<DiffLine> raw) {
        List<DiffLine> out = new ArrayList<>();
        int i = 0;
        while (i < raw.size()) {
            if (i + 1 < raw.size()
                    && raw.get(i).type == DiffLine.REMOVED
                    && raw.get(i + 1).type
                            == DiffLine.ADDED) {
                out.add(new DiffLine(DiffLine.CHANGED,
                        raw.get(i + 1).text));
                i += 2;
            } else {
                out.add(raw.get(i));
                i++;
            }
        }
        return out;
    }

    private static String[] splitLines(String s) {
        if (s == null || s.isEmpty()) return new String[0];
        String norm = s.replace("\r\n", "\n");
        if (norm.endsWith("\n")) {
            norm = norm.substring(0, norm.length() - 1);
        }
        if (norm.isEmpty()) return new String[0];
        return norm.split("\n", -1);
    }

    // ------------------------------------------------ persist

    private static File storeFile() {
        return appCtx == null ? null
                : new File(appCtx.getFilesDir(),
                        "live-coding.json");
    }

    private static String cap(String s, int max) {
        if (s == null) return "";
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static void saveLocked() {
        File file = storeFile();
        if (file == null) return;
        try {
            JSONObject root = new JSONObject();
            root.put("task", cap(task, 500));
            root.put("localLang", localLang);
            root.put("narration", cap(narration, 300));
            root.put("activePath", activePath);
            root.put("terminal",
                    cap(terminal.toString(), 20000));
            JSONArray stepArr = new JSONArray();
            for (Step s : steps) {
                stepArr.put(new JSONObject()
                        .put("label", s.label)
                        .put("status", s.status));
            }
            root.put("steps", stepArr);
            JSONArray fileArr = new JSONArray();
            for (FileChange f : files.values()) {
                fileArr.put(new JSONObject()
                        .put("path", f.path)
                        .put("before", cap(f.before, 60000))
                        .put("after", cap(f.after, 60000)));
            }
            root.put("files", fileArr);
            try (FileOutputStream out =
                    new FileOutputStream(file)) {
                out.write(root.toString()
                        .getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
    }

    private static void loadLocked() {
        File file = storeFile();
        if (file == null || !file.isFile()) return;
        try {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(
                            new FileInputStream(file),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
            }
            JSONObject root = new JSONObject(sb.toString());
            task = root.optString("task", "");
            localLang = root.optBoolean("localLang", false);
            narration = root.optString("narration", "");
            activePath = root.optString("activePath", "");
            terminal.setLength(0);
            terminal.append(root.optString("terminal", ""));
            JSONArray stepArr = root.optJSONArray("steps");
            if (stepArr != null) {
                for (int i = 0; i < stepArr.length(); i++) {
                    JSONObject s = stepArr.optJSONObject(i);
                    if (s != null) {
                        steps.add(new Step(
                                s.optString("label", ""),
                                s.optString("status",
                                        "Done")));
                    }
                }
            }
            JSONArray fileArr = root.optJSONArray("files");
            if (fileArr != null) {
                for (int i = 0; i < fileArr.length(); i++) {
                    JSONObject fo = fileArr.optJSONObject(i);
                    if (fo == null) continue;
                    FileChange f = new FileChange();
                    f.path = fo.optString("path", "");
                    f.before = fo.optString("before", "");
                    f.after = fo.optString("after", "");
                    f.diff = computeDiff(f.before, f.after);
                    for (DiffLine d : f.diff) {
                        if (d.type == DiffLine.ADDED
                                || d.type
                                        == DiffLine.CHANGED) {
                            f.added++;
                        }
                        if (d.type == DiffLine.REMOVED
                                || d.type
                                        == DiffLine.CHANGED) {
                            f.removed++;
                        }
                    }
                    if (!f.path.isEmpty()) {
                        files.put(f.path, f);
                    }
                }
            }
            running = false;
        } catch (Exception ignored) { }
    }
}
