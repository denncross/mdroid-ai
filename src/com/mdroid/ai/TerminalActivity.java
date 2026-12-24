package com.mdroid.ai;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Full-screen terminal like Termux, inside this app.
 *
 * Modes:
 *  - "ubuntu": built-in Ubuntu 24.04 rootfs run with bundled proot
 *              (rootfs bundled in the APK, extracted on first use).
 *  - "shell":  Android /system/bin/sh.
 *
 * The session runs under a real PTY via the bundled libpty.so helper.
 */
public class TerminalActivity extends Activity {

    /** One terminal tab: own view, PTY process and mode. */
    private class Session implements TerminalView.InputListener {
        final String mode;
        final TerminalView view;
        Process process;
        OutputStream processIn;
        volatile boolean running = false;
        volatile int generation = 0;
        java.util.concurrent.BlockingQueue<byte[]> writeQueue;
        Session(String mode) {
            this.mode = mode;
            this.view = new TerminalView(TerminalActivity.this);
            this.view.setInputListener(this);
            this.view.setFontSizeSp(fontSp);
        }
        @Override public void onInput(byte[] data) {
            updateModifierButtons();
            if (!running || writeQueue == null) return;
            writeQueue.offer(data);
        }
        @Override public void onSizeChanged(int cols, int rows) {
            if (!running || writeQueue == null) return;
            writeQueue.offer(("\u001b]777;" + cols + ";"
                    + rows + "\u0007")
                    .getBytes(StandardCharsets.UTF_8));
        }
    }

    private final List<Session> sessions = new ArrayList<>();
    private int activeIndex = 0;
    private LinearLayout tabRow;
    private LinearLayout viewHolder;
    private TextView titleView;
    private Button ctrlButton;
    private Button altButton;
    private String initialMode = "ubuntu";
    private float fontSp = 13f;

    private Session active() {
        return sessions.isEmpty() ? null
                : sessions.get(Math.min(activeIndex,
                        sessions.size() - 1));
    }
    private TerminalView terminalView() {
        Session s = active();
        return s == null ? null : s.view;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (getIntent() != null && getIntent().getStringExtra("mode") != null) {
            initialMode = getIntent().getStringExtra("mode");
        }
        SharedPreferences prefs = getSharedPreferences("terminal", MODE_PRIVATE);
        fontSp = prefs.getFloat("fontSp", 13f);
        buildUi();
        addTab(initialMode);
    }

    @Override
    protected void onDestroy() {
        for (Session s : sessions) stopSession(s);
        super.onDestroy();
    }

    // ---------- UI ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundedCard(int color, int radiusDp,
            int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private GradientDrawable gradientPill(int start, int end,
            int radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] { start, end });
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private Button smallButton(String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        b.setTextColor(Color.WHITE);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(roundedCard(
                Color.parseColor("#0C3224"), 999,
                Color.parseColor("#14664A")));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private Button iconPillButton(String iconEmoji,
            String description, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText("");
        b.setAllCaps(false);
        b.setContentDescription(description);
        b.setBackground(Icons.layered(this,
                roundedCard(Color.parseColor("#0C3224"), 999,
                        Color.parseColor("#14664A")),
                iconEmoji, dp(20), dp(10)));
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(dp(42), dp(42));
        lp.leftMargin = dp(6);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#03130C"));

        // Top bar
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor("#041A12"));
        bar.setPadding(dp(14), dp(10), dp(10), dp(10));

        titleView = new TextView(this);
        titleView.setText("Mdroid AI");
        titleView.setTextColor(Color.WHITE);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextSize(16);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(titleView, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(iconPillButton("⧉", "Paste", v -> paste()));
        bar.addView(smallButton("A-", v -> changeFont(-1)));
        bar.addView(smallButton("A+", v -> changeFont(1)));
        bar.addView(iconPillButton("↻", "Restart session", v -> {
            Session s = active();
            if (s != null) restart(s);
        }));
        bar.addView(smallButton("✕", v -> finish()));
        root.addView(bar);

        // Tab bar: switch / add Ubuntu or Shell tab / close tab.
        HorizontalScrollView tabScroll =
                new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabScroll.setBackgroundColor(
                Color.parseColor("#03130C"));
        tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(10), dp(8), dp(10), dp(8));
        tabScroll.addView(tabRow);
        root.addView(tabScroll);

        viewHolder = new LinearLayout(this);
        viewHolder.setOrientation(LinearLayout.VERTICAL);
        root.addView(viewHolder, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(extraKeysRow(new String[][]{
                {"ESC", "\u001b"}, {"TAB", "\t"}, {"CTRL", null}, {"ALT", null},
                {"-", "-"}, {"/", "/"}, {"|", "|"}, {"~", "~"},
                {"^C", "\u0003"}, {"^D", "\u0004"}, {"^Z", "\u001a"}, {"^L", "\u000c"},
        }));
        root.addView(extraKeysRow(new String[][]{
                {"HOME", "\u001b[H"}, {"↑", "\u001b[A"}, {"↓", "\u001b[B"},
                {"←", "\u001b[D"}, {"→", "\u001b[C"}, {"END", "\u001b[F"},
                {"PGUP", "\u001b[5~"}, {"PGDN", "\u001b[6~"},
                {"DEL", "\u001b[3~"}, {":", ":"}, {"_", "_"}, {"$", "$"},
        }));

        setContentView(root);
    }


    private TerminalView activeView() {
        TerminalView v = terminalView();
        return v;
    }

    private void addTab(String tabMode) {
        Session s = new Session(tabMode);
        sessions.add(s);
        activeIndex = sessions.size() - 1;
        showActiveTab();
        s.view.post(() -> {
            if (sessions.contains(s)) startSession(s);
        });
    }

    private void closeTab(int index) {
        if (sessions.size() <= 1) {
            Toast.makeText(this, "Last tab — use ✕ to close",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Session s = sessions.remove(index);
        stopSession(s);
        if (index < activeIndex) {
            activeIndex--;
        }
        if (activeIndex >= sessions.size()) {
            activeIndex = sessions.size() - 1;
        }
        showActiveTab();
    }

    private void showActiveTab() {
        Session s = active();
        if (s == null || viewHolder == null) return;
        viewHolder.removeAllViews();
        viewHolder.addView(s.view,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.MATCH_PARENT));
        titleView.setText("ubuntu".equals(s.mode)
                ? "Ubuntu terminal" : "Android shell");
        rebuildTabRow();
        updateModifierButtons();
        s.view.requestFocus();
    }

    private void rebuildTabRow() {
        if (tabRow == null) return;
        tabRow.removeAllViews();
        for (int i = 0; i < sessions.size(); i++) {
            final int index = i;
            Session s = sessions.get(i);
            boolean activeTab = i == activeIndex;
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setBackground(activeTab
                    ? gradientPill(Color.parseColor("#00C98A"),
                            Color.parseColor("#5CFFC4"), 999)
                    : roundedCard(Color.parseColor("#0C3224"),
                            999, Color.parseColor("#14664A")));
            chip.setPadding(dp(6), dp(4), dp(6), dp(4));
            LinearLayout.LayoutParams chipLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            chipLp.rightMargin = dp(8);
            chip.setLayoutParams(chipLp);
            Button tab = new Button(this);
            tab.setText(("ubuntu".equals(s.mode) ? "Ubuntu "
                    : "Shell ") + (i + 1)
                    + (activeTab ? " ●" : ""));
            tab.setTextSize(13);
            tab.setTextColor(activeTab ? Color.WHITE
                    : Color.parseColor("#D4D4D8"));
            tab.setAllCaps(false);
            tab.setTypeface(activeTab
                    ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tab.setBackgroundColor(Color.TRANSPARENT);
            tab.setPadding(dp(10), dp(6), dp(4), dp(6));
            tab.setMinWidth(0);
            tab.setMinimumWidth(0);
            tab.setMinHeight(dp(36));
            tab.setMinimumHeight(dp(36));
            tab.setOnClickListener(v -> {
                activeIndex = index;
                showActiveTab();
            });
            tab.setOnLongClickListener(v -> {
                closeTab(index);
                return true;
            });
            tab.setContentDescription(
                    "Terminal tab " + (i + 1)
                            + ". Long-press to close.");
            chip.addView(tab);
            if (sessions.size() > 1) {
                TextView close = new TextView(this);
                close.setText("✕");
                close.setTextSize(13);
                close.setTextColor(activeTab ? Color.WHITE
                        : Color.parseColor("#9AD8BE"));
                close.setGravity(Gravity.CENTER);
                close.setPadding(dp(6), dp(6), dp(8), dp(6));
                close.setContentDescription(
                        "Close terminal tab " + (i + 1));
                close.setClickable(true);
                close.setOnClickListener(v -> closeTab(index));
                chip.addView(close);
            }
            tabRow.addView(chip);
        }
        tabRow.addView(smallButton("+ Ubuntu",
                v -> addTab("ubuntu")));
        tabRow.addView(smallButton("+ Shell",
                v -> addTab("shell")));
    }

    private View extraKeysRow(String[][] keys) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackgroundColor(Color.parseColor("#03130C"));
        row.setPadding(dp(8), dp(5), dp(8), dp(5));
        for (String[] key : keys) {
            String label = key[0];
            String seq = key[1];
            Button b = smallButton(label, v -> {
                if ("CTRL".equals(label)) {
                    activeView().ctrlArmed = !activeView().ctrlArmed;
                    updateModifierButtons();
                } else if ("ALT".equals(label)) {
                    activeView().altArmed = !activeView().altArmed;
                    updateModifierButtons();
                } else if (seq != null) {
                    activeView().sendSequence(seq);
                }
                activeView().requestFocus();
            });
            b.setBackground(roundedCard(
                    Color.parseColor("#08241A"), 12,
                    Color.parseColor("#14664A")));
            b.setMinHeight(dp(44));
            b.setMinimumHeight(dp(44));
            LinearLayout.LayoutParams klp =
                    (LinearLayout.LayoutParams)
                            b.getLayoutParams();
            if (klp != null) {
                klp.leftMargin = dp(3);
                klp.rightMargin = dp(3);
            }
            if ("CTRL".equals(label)) ctrlButton = b;
            if ("ALT".equals(label)) altButton = b;
            row.addView(b);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        return scroll;
    }

    private void updateModifierButtons() {
        if (ctrlButton != null) {
            ctrlButton.setBackground(activeView().ctrlArmed
                    ? gradientPill(Color.parseColor("#00C98A"),
                            Color.parseColor("#5CFFC4"), 12)
                    : roundedCard(Color.parseColor("#08241A"),
                            12, Color.parseColor("#14664A")));
        }
        if (altButton != null) {
            altButton.setBackground(activeView().altArmed
                    ? gradientPill(Color.parseColor("#00C98A"),
                            Color.parseColor("#5CFFC4"), 12)
                    : roundedCard(Color.parseColor("#08241A"),
                            12, Color.parseColor("#14664A")));
        }
    }

    private void changeFont(float delta) {
        fontSp = Math.max(8f, Math.min(28f, fontSp + delta));
        getSharedPreferences("terminal", MODE_PRIVATE).edit()
                .putFloat("fontSp", fontSp).apply();
        for (Session s : sessions) s.view.setFontSizeSp(fontSp);
    }

    private void paste() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) return;
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        if (text == null) return;
        String s = text.toString();
        if (activeView().getEmulator().bracketedPaste) {
            s = "\u001b[200~" + s + "\u001b[201~";
        }
        activeView().sendSequence(s);
    }

    // ---------- session ----------

    private void print(Session sess, String s) {
        sess.view.getEmulator().feed(s.replace("\n", "\r\n"));
        runOnUiThread(() -> {
            sess.view.scrollToBottom();
            sess.view.invalidate();
        });
    }

    private void restart(Session sess) {
        stopSession(sess);
        sess.view.setEmulator(new VtEmulator(sess.view.getCols(), sess.view.getRows()));
        startSession(sess);
    }

    private void startSession(Session sess) {
        if ("ubuntu".equals(sess.mode)) {
            String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "";
            if (!abi.startsWith("arm64")) {
                print(sess, "Built-in Ubuntu needs a 64-bit ARM (arm64) phone.\n"
                        + "Your device reports: " + abi + "\n"
                        + "The Android Shell Terminal still works on this device.\n");
                return;
            }
            if (!RootfsInstaller.isInstalled(this)) {
                print(sess, "First run: extracting Ubuntu 24.04 from inside the APK...\n");
                final int gen = sess.generation;
                new Thread(() -> {
                    try {
                        RootfsInstaller.install(this, new RootfsInstaller.Progress() {
                            @Override public void onStatus(String message) {
                                print(sess, message + "\n");
                            }
                            @Override public void onCopyProgress(long done, long total) {
                                int pct = total > 0 ? (int) (done * 100 / total) : 0;
                                print(sess, "\rCopying... " + pct + "% ("
                                        + (done / 1048576) + " / " + (total / 1048576) + " MB)");
                            }
                        });
                        if (gen != sess.generation) return;
                        print(sess, "\nStarting Ubuntu...\n");
                        runOnUiThread(() -> { if (gen == sess.generation) launchUbuntu(sess); });
                    } catch (Exception e) {
                        print(sess, "\nSetup failed: " + e.getMessage() + "\n"
                                + "Tap Restart to try again.\n");
                    }
                }, "rootfs-install").start();
                return;
            }
            launchUbuntu(sess);
        } else {
            launchShell(sess);
        }
    }

    private String nativeLib(String name) {
        return new File(getApplicationInfo().nativeLibraryDir, name).getAbsolutePath();
    }

    private void launchUbuntu(Session sess) {
        File rootfs = RootfsInstaller.rootfsDir(this);
        ensureGuestFixes(rootfs);
        RootfsInstaller.prepareForLaunch(rootfs);
        File tmp = new File(getFilesDir(), "tmp");
        tmp.mkdirs();
        File shm = new File(getFilesDir(), "shm");
        shm.mkdirs();

        List<String> cmd = new ArrayList<>();
        cmd.add(nativeLib("libproot.so"));
        cmd.add("--kill-on-exit");
        cmd.add("--link2symlink");
        cmd.add("--sysvipc");
        cmd.add("-0");
        cmd.add("-r"); cmd.add(rootfs.getAbsolutePath());
        cmd.add("-b"); cmd.add("/dev");
        cmd.add("-b"); cmd.add("/proc");
        cmd.add("-b"); cmd.add("/sys");
        cmd.add("-b"); cmd.add(shm.getAbsolutePath() + ":/dev/shm");
        cmd.add("-w"); cmd.add("/root");
        cmd.add("/bin/bash");
        cmd.add("-l");

        Map<String, String> env = baseEnv();
        env.put("HOME", "/root");
        env.put("USER", "root");
        env.put("LOGNAME", "root");
        env.put("PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        env.put("PROOT_NO_SECCOMP", "1");
        env.put("PROOT_TMP_DIR", tmp.getAbsolutePath());
        env.put("TMPDIR", "/tmp");
        env.put("PROOT_LOADER", nativeLib("libproot-loader.so"));
        env.put("DEBIAN_FRONTEND", "noninteractive");
        launch(sess, cmd, env);
    }

    /**
     * policy-rc.d so package postinst scripts do not try to start services
     * (there is no init system in proot; that makes dpkg fail).
     * Group-name and prompt fixes live in RootfsInstaller.prepareForLaunch.
     */
    private void ensureGuestFixes(File rootfs) {
        try {
            new File(rootfs, "tmp").mkdirs();
            File policy = new File(rootfs, "usr/sbin/policy-rc.d");
            if (!policy.isFile()) {
                if (policy.getParentFile() != null) policy.getParentFile().mkdirs();
                java.nio.file.Files.write(policy.toPath(),
                        "#!/bin/sh\nexit 101\n".getBytes(StandardCharsets.UTF_8));
                policy.setExecutable(true, false);
            }
        } catch (Exception ignored) {
            // Best-effort; never block the terminal launch.
        }
    }

    private void launchShell(Session sess) {
        File home = new File(getFilesDir(), "home");
        home.mkdirs();
        List<String> cmd = new ArrayList<>();
        cmd.add("/system/bin/sh");
        Map<String, String> env = baseEnv();
        env.put("HOME", home.getAbsolutePath());
        env.put("PATH", System.getenv("PATH") != null
                ? System.getenv("PATH") : "/system/bin:/system/xbin");
        env.put("TMPDIR", getCacheDir().getAbsolutePath());
        launch(sess, cmd, env);
    }

    private Map<String, String> baseEnv() {
        Map<String, String> env = new java.util.HashMap<>();
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.put("LANG", "C.UTF-8");
        env.put("LC_ALL", "C.UTF-8");
        return env;
    }

    private void launch(Session sess, List<String> command, Map<String, String> env) {
        List<String> full = new ArrayList<>();
        full.add(nativeLib("libpty.so"));
        full.add(String.valueOf(sess.view.getCols()));
        full.add(String.valueOf(sess.view.getRows()));
        full.add("--");
        full.addAll(command);

        try {
            ProcessBuilder pb = new ProcessBuilder(full);
            pb.environment().clear();
            pb.environment().putAll(env);
            pb.directory(getFilesDir());
            pb.redirectErrorStream(true);
            sess.process = pb.start();
        } catch (IOException e) {
            print(sess, "Failed to start terminal: " + e.getMessage() + "\n");
            return;
        }
        sess.processIn = sess.process.getOutputStream();
        sess.running = true;
        final int gen = sess.generation;
        final Process proc = sess.process;
        final OutputStream stdin = sess.processIn;
        sess.writeQueue = new java.util.concurrent.LinkedBlockingQueue<>();
        final java.util.concurrent.BlockingQueue<byte[]> queue = sess.writeQueue;
        new Thread(() -> {
            try {
                while (true) {
                    byte[] data = queue.take();
                    if (data.length == 0) break;
                    stdin.write(data);
                    stdin.flush();
                }
            } catch (Exception ignored) { }
        }, "terminal-writer").start();
        final InputStream out = sess.process.getInputStream();
        new Thread(() -> readLoop(sess, out, gen, proc), "terminal-reader").start();
    }

    private void readLoop(Session sess, InputStream in, int gen,
                          Process proc) {
        final VtEmulator emu = sess.view.getEmulator();
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        byte[] buf = new byte[8192];
        ByteBuffer leftover = ByteBuffer.allocate(0);
        try {
            int n;
            while ((n = in.read(buf)) >= 0) {
                ByteBuffer bytes = ByteBuffer.allocate(leftover.remaining() + n);
                bytes.put(leftover);
                bytes.put(buf, 0, n);
                bytes.flip();
                CharBuffer chars = CharBuffer.allocate(bytes.remaining() + 16);
                decoder.decode(bytes, chars, false);
                leftover = bytes.slice();
                chars.flip();
                if (chars.hasRemaining()) {
                    emu.feed(chars.toString());
                    runOnUiThread(() -> {
                        sess.view.scrollToBottom();
                        sess.view.invalidate();
                    });
                }
            }
        } catch (IOException ignored) {
        }
        int exitCode = -1;
        try {
            if (proc != null) exitCode = proc.waitFor();
        } catch (InterruptedException ignored) { }
        if (gen == sess.generation) {
            sess.running = false;
            print(sess, "\n[process exited"
                    + (exitCode >= 0 ? " with code " + exitCode : "")
                    + " — tap Restart to run again]\n");
            if (exitCode == 159) {
                print(sess, "Code 159 = SIGSYS (Android seccomp blocked a syscall).\n"
                        + "Please screenshot this and also try Android Shell Terminal.\n");
            }
        }
    }

    private void stopSession(Session sess) {
        sess.generation++;
        sess.running = false;
        if (sess.writeQueue != null) {
            sess.writeQueue.offer(new byte[0]);
        }
        if (sess.process != null) {
            try {
                if (sess.processIn != null) {
                    sess.processIn.close();
                }
            } catch (IOException ignored) { }
            sess.process.destroy();
            sess.process = null;
            sess.processIn = null;
        }
    }
}
