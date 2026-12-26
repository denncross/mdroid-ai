package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/**
 * Home screen. Everything is inside this APK: terminal emulator, PTY
 * helper, proot binary, Ubuntu rootfs, AI agents and Local Web.
 * No Termux, no root, no download needed for setup.
 */
public class MainActivity extends Activity {

    private int SURFACE = Color.parseColor("#08241A");
    private int SURFACE2 = Color.parseColor("#0C3224");
    private int BORDER = Color.parseColor("#14664A");
    private int TEXT = Color.parseColor("#FFFFFF");
    private int MUTED = Color.parseColor("#9AD8BE");
    private int FAINT = Color.parseColor("#9AD8BE");
    private int BG = Color.parseColor("#03130C");

    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        // Re-arm scheduled tasks: after a force-stop Android
        // cancels alarms and the boot receiver does not run
        // until the app is opened manually.
        ScheduledTasks.scheduleAll(this);
        Theme theme = Theme.current(this);
        BG = theme.bg; SURFACE = theme.surface;
        SURFACE2 = theme.surface2; BORDER = theme.border;
        TEXT = theme.text; MUTED = theme.muted;
        FAINT = theme.faint;
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable card(int color, int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private GradientDrawable gradient(int start, int end, int radiusDp,
                                      boolean horizontal) {
        GradientDrawable d = new GradientDrawable(
                horizontal ? GradientDrawable.Orientation.LEFT_RIGHT
                        : GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { start, end });
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.3f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** One professional menu row: icon circle, title, subtitle, chevron. */
    private View menuRow(String icon, int iconStart, int iconEnd,
                         String title, String subtitle, boolean first,
                         View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(15), dp(14), dp(15));
        row.setClickable(true);
        row.setFocusable(true);
        if (!first) {
            View divider = new View(this);
            divider.setBackgroundColor(BORDER);
            LinearLayout.LayoutParams dlp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
            dlp.leftMargin = dp(72);
            // Divider is added by caller through wrapper below.
            row.setTag(divider);
        }
        ImageView iconView = new ImageView(this);
        iconView.setImageBitmap(Icons.bitmap(
                Icons.nameFor(icon), dp(26), Color.WHITE));
        iconView.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE);
        iconView.setPadding(dp(11), dp(11), dp(11), dp(11));
        iconView.setBackground(gradient(iconStart, iconEnd, 999, true));
        row.addView(iconView, new LinearLayout.LayoutParams(
                dp(48), dp(48)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, dp(8), 0);
        titles.addView(text(title, 16.5f, TEXT, true));
        titles.addView(text(subtitle, 13, FAINT, false));
        row.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(text("·", 24, FAINT, false));
        row.setOnClickListener(onClick);
        return row;
    }

    private void addMenu(LinearLayout parent, View row) {
        Object divider = row.getTag();
        if (divider instanceof View) {
            View d = (View) divider;
            LinearLayout.LayoutParams dlp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
            dlp.leftMargin = dp(78);
            parent.addView(d, dlp);
            row.setTag(null);
        }
        parent.addView(row);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(gradient(BG, BG, 0, false));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(30), dp(20), dp(30));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView logo = text(">_ ", 22, Color.WHITE, true);
        logo.setGravity(Gravity.CENTER);
        logo.setTypeface(Typeface.MONOSPACE);
        logo.setBackground(gradient(Color.parseColor("#00C98A"),
                Color.parseColor("#00C98A"), 18, true));
        header.addView(logo, new LinearLayout.LayoutParams(
                dp(58), dp(58)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(16), 0, 0, 0);
        titles.addView(text("Ubuntu Home", 27, TEXT, true));
        titles.addView(text("Ubuntu 24.04 · Terminal · Local Web\n"
                + "All inside one APK. No Termux. No root.",
                13.5f, MUTED, false));
        header.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(header);

        // Status card
        statusView = text("", 13.5f, Color.parseColor("#FFD9C7"), false);
        statusView.setBackground(card(SURFACE, 16, BORDER));
        statusView.setPadding(dp(16), dp(13), dp(16), dp(13));
        LinearLayout.LayoutParams statusLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(22);
        statusView.setLayoutParams(statusLp);
        content.addView(statusView);

        // Main menu card
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(card(SURFACE, 22, BORDER));
        LinearLayout.LayoutParams menuLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        menuLp.topMargin = dp(16);
        menu.setLayoutParams(menuLp);
        addMenu(menu, menuRow("🐧", Color.parseColor("#00C98A"),
                Color.parseColor("#5CFFC4"), "Terminal",
                "Real Ubuntu 24.04 shell, root@ubuntu", true,
                v -> openTerminal("ubuntu")));
        addMenu(menu, menuRow("🤖", Color.parseColor("#00C98A"),
                Color.parseColor("#00C98A"), "Mdroid AI Chat",
                "Your provider · commands · MCP · skills", false,
                v -> startActivity(
                        new Intent(this, AiAgentActivity.class))));
        addMenu(menu, menuRow("🌐", Color.parseColor("#00C98A"),
                Color.parseColor("#5CFFC4"), "Local Web",
                "Ubuntu web servers at 127.0.0.1, in-app", false,
                v -> startActivity(
                        new Intent(this, LocalWebActivity.class))));
        addMenu(menu, menuRow("📱", Color.parseColor("#14664A"),
                Color.parseColor("#6FA98C"), "Android Shell",
                "Plain Android shell terminal", false,
                v -> openTerminal("shell")));
        addMenu(menu, menuRow("⚙", Color.parseColor("#08241A"),
                Color.parseColor("#00C98A"), "Settings",
                "AI provider · MCP · Local Web · Ubuntu", false,
                v -> startActivity(
                        new Intent(this, SettingsActivity.class))));
        content.addView(menu);

        // Inside this APK
        TextView infoTitle = text("Inside this APK", 16, TEXT, true);
        infoTitle.setPadding(dp(4), dp(26), 0, dp(10));
        content.addView(infoTitle);
        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(card(SURFACE, 20, BORDER));
        info.setPadding(dp(18), dp(16), dp(18), dp(16));
        String[] features = {
            "🖥  Terminal emulator with extra keys, like Termux",
            "🐧  Ubuntu 24.04 rootfs, bundled — extracts offline",
            "⚙  proot + PTY helper — real shell, Ctrl-C, job control",
            "🤖  AI agents that run approved Ubuntu commands",
            "🔌  MCP servers + agent skills, installed by the agent",
            "🌐  Local Web for Ubuntu web servers, in-app",
        };
        for (String f : features) {
            TextView row = text(f, 13.5f, MUTED, false);
            row.setPadding(0, dp(4), 0, dp(4));
            info.addView(row);
        }
        TextView tryIt = text("Try in Ubuntu:  apt update && "
                + "apt install -y nano curl git", 12.5f, FAINT, false);
        tryIt.setTypeface(Typeface.MONOSPACE);
        tryIt.setPadding(0, dp(12), 0, 0);
        info.addView(tryIt);
        content.addView(info);

        // Danger zone
        LinearLayout danger = new LinearLayout(this);
        danger.setOrientation(LinearLayout.VERTICAL);
        danger.setBackground(card(Color.parseColor("#062018"), 20,
                Color.parseColor("#5C2E0E")));
        LinearLayout.LayoutParams dangerLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        dangerLp.topMargin = dp(16);
        danger.setLayoutParams(dangerLp);
        addMenu(danger, menuRow("♻", Color.parseColor("#00A874"),
                Color.parseColor("#C0392B"), "Reinstall Ubuntu",
                "Reset Ubuntu to a fresh copy", true,
                v -> confirmReinstall()));
        content.addView(danger);

        String version = "";
        try {
            version = "v" + getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) { }
        TextView foot = text("Mdroid AI " + version
                + " · First terminal open extracts Ubuntu "
                + "(a few seconds). Internet is only needed "
                + "for apt and your AI provider.",
                12, FAINT, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(dp(8), dp(22), dp(8), 0);
        content.addView(foot);

        setContentView(root);
        root.post(() -> UiFx.stagger(root, 1));
    }

    private void refreshStatus() {
        if (statusView == null) return;
        String abi = Build.SUPPORTED_ABIS.length > 0
                ? Build.SUPPORTED_ABIS[0] : "?";
        if (!abi.startsWith("arm64")) {
            statusView.setText("⚠ This phone reports " + abi + ".\n"
                    + "Built-in Ubuntu needs 64-bit ARM (arm64). "
                    + "The Android Shell still works.");
            return;
        }
        if (RootfsInstaller.isInstalled(this)) {
            statusView.setText("● Ubuntu installed inside this app. "
                    + "Ready at root@ubuntu.");
            statusView.setTextColor(Color.parseColor("#9AD1A5"));
        } else {
            statusView.setText("● Ubuntu is bundled in this APK and "
                    + "extracts on first terminal open. "
                    + "No download, no Termux.");
        }
    }

    private void openTerminal(String mode) {
        Intent i = new Intent(this, TerminalActivity.class);
        i.putExtra("mode", mode);
        startActivity(i);
    }

    private void confirmReinstall() {
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Reinstall Ubuntu?")
                .setMessage("This deletes the Ubuntu system and your "
                        + "files inside it, then extracts a fresh copy "
                        + "from the APK on next terminal open. "
                        + "AI provider settings are kept.")
                .setPositiveButton("Reinstall", (dialog, which) -> {
                    new Thread(() -> {
                        try {
                            RootfsInstaller.deleteRecursively(
                                    RootfsInstaller.rootfsDir(this));
                            new File(getFilesDir(),
                                    "ubuntu-installed.txt").delete();
                            runOnUiThread(() -> {
                                refreshStatus();
                                Toast.makeText(this,
                                        "Ubuntu reset. Open the "
                                        + "terminal to reinstall.",
                                        Toast.LENGTH_LONG).show();
                            });
                        } catch (Exception e) {
                            runOnUiThread(() -> Toast.makeText(this,
                                    "Reset failed: " + e.getMessage(),
                                    Toast.LENGTH_LONG).show());
                        }
                    }).start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
