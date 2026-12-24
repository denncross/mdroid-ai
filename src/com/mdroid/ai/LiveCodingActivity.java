package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live Coding screen (v0.8): watch the Full Agent code as
 * it works. File tabs auto-open the file being written,
 * real changes are revealed line by line with a green
 * cursor (the agent writes in chunks; this plays back the
 * real diff), new lines green with +, changed lines amber,
 * removed lines in the Diff tab. Agent steps, real
 * terminal output, changed files, Stop, and a voice
 * narration bar when Agent voice is ON.
 */
public class LiveCodingActivity extends Activity {
    private Theme theme;
    private final Handler ui = new Handler(
            Looper.getMainLooper());
    private TextView liveText;
    private Button stopButton;
    private Button clearButton;
    private LinearLayout fileTabs;
    private LinearLayout codeLayout;
    private ScrollView codeScroll;
    private LinearLayout stepsLayout;
    private LinearLayout panelLayout;
    private LinearLayout voiceBar;
    private TextView voiceText;
    private Button terminalTab;
    private Button diffTab;
    private Button filesTab;
    private String panel = "terminal";
    private String shownPath = "";
    private long shownUpdatedMs;
    private int revealCount;
    private long lastVersion = -1;
    private boolean destroyed;

    private int dp(int v) {
        return Math.round(v * getResources()
                .getDisplayMetrics().density);
    }

    private GradientDrawable card(int fill, int radiusDp,
            int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private TextView text(String s, float sp, int color,
            boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout.LayoutParams lp(int w, int h,
            float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        theme = Theme.current(this);
        LiveCodeStore.init(this);
        buildScreen();
        LiveCodeStore.setListener(() -> ui.post(this::refresh));
        ui.postDelayed(poll, 400);
        refresh();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        LiveCodeStore.setListener(null);
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (LiveCodeStore.version() != lastVersion) {
                refresh();
            }
            ui.postDelayed(this, 400);
        }
    };

    private Button rectButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        if (primary) {
            b.setTextColor(Color.BLACK);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setBackground(card(theme.accent, 6, 0));
        } else {
            b.setTextColor(theme.text);
            b.setBackground(card(theme.surface, 6,
                    theme.border));
        }
        b.setContentDescription(label);
        return b;
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bg);
        root.setPadding(0, dp(8), 0, 0);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), 0, dp(12), 0);
        Button back = new Button(this);
        back.setBackground(Icons.layered(this,
                card(theme.surface, 8, theme.border),
                "back", dp(20), dp(10)));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> finish());
        header.addView(back, lp(dp(44), dp(44)));
        ImageView codeIcon = new ImageView(this);
        codeIcon.setImageBitmap(Icons.bitmap("code", dp(24),
                theme.accent));
        LinearLayout.LayoutParams iconLp = lp(dp(30), dp(30));
        iconLp.leftMargin = dp(4);
        header.addView(codeIcon, iconLp);
        TextView title = text("Live Coding", 20, theme.text,
                true);
        title.setPadding(dp(6), 0, 0, 0);
        header.addView(title, lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        liveText = text("", 13, theme.accent, true);
        header.addView(liveText);
        clearButton = rectButton("Clear", false);
        clearButton.setTextSize(13);
        LinearLayout.LayoutParams clearLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        clearLp.leftMargin = dp(10);
        clearButton.setLayoutParams(clearLp);
        clearButton.setVisibility(View.GONE);
        clearButton.setOnClickListener(
                v -> confirmClearSession());
        header.addView(clearButton);
        stopButton = rectButton("Stop", false);
        stopButton.setTextColor(Color.parseColor("#FF5A5A"));
        stopButton.setBackground(card(Color.TRANSPARENT, 6,
                Color.parseColor("#FF5A5A")));
        LinearLayout.LayoutParams stopLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        stopLp.leftMargin = dp(10);
        stopButton.setLayoutParams(stopLp);
        stopButton.setOnClickListener(v -> {
            LiveCodeStore.requestStop();
            Toast.makeText(this, "Stopping agent...",
                    Toast.LENGTH_SHORT).show();
        });
        header.addView(stopButton);
        root.addView(header, lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        HorizontalScrollView tabsScroll =
                new HorizontalScrollView(this);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        fileTabs = new LinearLayout(this);
        fileTabs.setOrientation(LinearLayout.HORIZONTAL);
        fileTabs.setPadding(dp(12), dp(6), dp(12), dp(6));
        tabsScroll.addView(fileTabs);
        root.addView(tabsScroll, lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        codeScroll = new ScrollView(this);
        codeScroll.setBackground(card(theme.surface, 8,
                theme.border));
        codeLayout = new LinearLayout(this);
        codeLayout.setOrientation(LinearLayout.VERTICAL);
        codeLayout.setPadding(dp(10), dp(10), dp(10),
                dp(14));
        codeScroll.addView(codeLayout);
        LinearLayout.LayoutParams codeLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        codeLp.leftMargin = dp(12);
        codeLp.rightMargin = dp(12);
        root.addView(codeScroll, codeLp);

        stepsLayout = new LinearLayout(this);
        stepsLayout.setOrientation(LinearLayout.VERTICAL);
        stepsLayout.setPadding(dp(16), dp(10), dp(16),
                dp(4));
        root.addView(stepsLayout, lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout panelTabs = new LinearLayout(this);
        panelTabs.setOrientation(LinearLayout.HORIZONTAL);
        panelTabs.setPadding(dp(12), dp(6), dp(12), 0);
        terminalTab = rectButton("Terminal", false);
        terminalTab.setOnClickListener(v -> {
            panel = "terminal";
            refresh();
        });
        panelTabs.addView(terminalTab, lp(0, dp(44), 1f));
        diffTab = rectButton("Diff", false);
        diffTab.setOnClickListener(v -> {
            panel = "diff";
            refresh();
        });
        LinearLayout.LayoutParams midLp = lp(0, dp(44), 1f);
        midLp.leftMargin = dp(6);
        midLp.rightMargin = dp(6);
        panelTabs.addView(diffTab, midLp);
        filesTab = rectButton("Files", false);
        filesTab.setOnClickListener(v -> {
            panel = "files";
            refresh();
        });
        panelTabs.addView(filesTab, lp(0, dp(44), 1f));
        root.addView(panelTabs, lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView panelScroll = new ScrollView(this);
        panelScroll.setBackground(card(theme.surface, 8,
                theme.border));
        panelLayout = new LinearLayout(this);
        panelLayout.setOrientation(LinearLayout.VERTICAL);
        panelLayout.setPadding(dp(12), dp(10), dp(12),
                dp(12));
        panelScroll.addView(panelLayout);
        LinearLayout.LayoutParams panelLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(170));
        panelLp.leftMargin = dp(12);
        panelLp.rightMargin = dp(12);
        panelLp.topMargin = dp(8);
        root.addView(panelScroll, panelLp);

        voiceBar = new LinearLayout(this);
        voiceBar.setOrientation(LinearLayout.HORIZONTAL);
        voiceBar.setGravity(Gravity.CENTER_VERTICAL);
        voiceBar.setBackground(card(theme.surface, 8,
                theme.border));
        voiceBar.setPadding(dp(12), dp(10), dp(12), dp(10));
        ImageView voiceIcon = new ImageView(this);
        voiceIcon.setImageBitmap(Icons.bitmap("speaker",
                dp(20), theme.accent));
        voiceBar.addView(voiceIcon, lp(dp(26), dp(26)));
        voiceText = text("", 14, theme.muted, false);
        voiceText.setPadding(dp(8), 0, 0, 0);
        voiceBar.addView(voiceText, lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams voiceLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        voiceLp.leftMargin = dp(12);
        voiceLp.rightMargin = dp(12);
        voiceLp.topMargin = dp(8);
        voiceLp.bottomMargin = dp(12);
        root.addView(voiceBar, voiceLp);

        setContentView(root);
    }

    private void confirmClearSession() {
        if (LiveCodeStore.isRunning()
                || !LiveCodeStore.hasSession()) {
            refresh();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(16));
        TextView title = text("Clear Live Coding?", 17,
                theme.text, true);
        box.addView(title);
        TextView body = text(
                "This clears the saved Live Coding view "
                + "only: file tabs, diff, steps and "
                + "terminal. Your real files in Ubuntu "
                + "are not deleted.", 14, theme.muted,
                false);
        body.setLineSpacing(0, 1.3f);
        body.setPadding(0, dp(8), 0, dp(16));
        box.addView(body);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel = rectButton("Cancel", false);
        row.addView(cancel, lp(0, dp(46), 1f));
        Button clear = rectButton("Clear", true);
        LinearLayout.LayoutParams clearLp = lp(0, dp(46),
                1f);
        clearLp.leftMargin = dp(8);
        row.addView(clear, clearLp);
        box.addView(row);
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier(
                        "MdroidDialog", "style",
                        getPackageName()))
                .setView(box).create();
        cancel.setOnClickListener(v -> dialog.dismiss());
        clear.setOnClickListener(v -> {
            dialog.dismiss();
            if (LiveCodeStore.clearSession()) {
                shownPath = "";
                shownUpdatedMs = 0;
                revealCount = Integer.MAX_VALUE;
                panel = "terminal";
                Toast.makeText(this,
                        "Live Coding cleared",
                        Toast.LENGTH_SHORT).show();
            }
            refresh();
        });
        dialog.show();
    }

    private String baseName(String path) {
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    private void refresh() {
        if (destroyed) return;
        lastVersion = LiveCodeStore.version();
        boolean running = LiveCodeStore.isRunning();
        liveText.setText(running ? "LIVE" : "Idle");
        liveText.setTextColor(running ? theme.accent
                : theme.faint);
        stopButton.setVisibility(running
                ? View.VISIBLE : View.GONE);
        // Clear only when idle with a saved session, so
        // it can never disturb a running task.
        clearButton.setVisibility(!running
                && LiveCodeStore.hasSession()
                ? View.VISIBLE : View.GONE);
        diffTab.setText("Diff  +" + LiveCodeStore.totalAdded()
                + " -" + LiveCodeStore.totalRemoved());
        stylePanelTabs();
        refreshFileTabs();
        refreshCode();
        refreshSteps();
        refreshPanel();
        String narration = LiveCodeStore.narration();
        boolean showVoice = AgentVoice.isEnabled(this)
                && narration != null && !narration.isEmpty();
        voiceBar.setVisibility(showVoice
                ? View.VISIBLE : View.GONE);
        if (showVoice) {
            voiceText.setText("Agent: " + narration);
        }
    }

    private void stylePanelTabs() {
        styleTab(terminalTab, "terminal".equals(panel));
        styleTab(diffTab, "diff".equals(panel));
        styleTab(filesTab, "files".equals(panel));
    }

    private void styleTab(Button b, boolean selected) {
        if (b == null) return;
        if (selected) {
            b.setTextColor(Color.BLACK);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setBackground(card(theme.accent, 6, 0));
        } else {
            b.setTextColor(theme.text);
            b.setTypeface(Typeface.DEFAULT);
            b.setBackground(card(theme.surface, 6,
                    theme.border));
        }
    }

    private void refreshFileTabs() {
        fileTabs.removeAllViews();
        List<LiveCodeStore.FileChange> files =
                LiveCodeStore.files();
        if (files.isEmpty()) {
            TextView none = text("No files yet", 13,
                    theme.faint, false);
            none.setPadding(dp(4), dp(8), 0, dp(8));
            fileTabs.addView(none);
            return;
        }
        String active = LiveCodeStore.activePath();
        for (LiveCodeStore.FileChange f : files) {
            Button tab = rectButton(baseName(f.path),
                    f.path.equals(active));
            tab.setTextSize(13);
            LinearLayout.LayoutParams tabLp = lp(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(42));
            tabLp.rightMargin = dp(6);
            tab.setLayoutParams(tabLp);
            tab.setOnClickListener(v -> {
                shownPath = f.path;
                shownUpdatedMs = 0;
                revealCount = Integer.MAX_VALUE;
                refresh();
            });
            fileTabs.addView(tab);
        }
    }

    private LiveCodeStore.FileChange currentFile() {
        if (!shownPath.isEmpty()) {
            LiveCodeStore.FileChange f =
                    LiveCodeStore.file(shownPath);
            if (f != null) return f;
        }
        String active = LiveCodeStore.activePath();
        if (!active.isEmpty()) {
            LiveCodeStore.FileChange f =
                    LiveCodeStore.file(active);
            if (f != null) return f;
        }
        List<LiveCodeStore.FileChange> files =
                LiveCodeStore.files();
        return files.isEmpty() ? null
                : files.get(files.size() - 1);
    }

    private void refreshCode() {
        codeLayout.removeAllViews();
        LiveCodeStore.FileChange file = currentFile();
        if (file == null) {
            TextView empty = text(
                    "No coding session yet\n\nStart a task "
                    + "in Full Agent to watch it code here.",
                    15, theme.muted, false);
            empty.setLineSpacing(0, 1.35f);
            codeLayout.addView(empty);
            return;
        }
        TextView path = text(file.path, 12, theme.faint,
                false);
        path.setTypeface(Typeface.MONOSPACE);
        path.setPadding(0, 0, 0, dp(8));
        codeLayout.addView(path);
        List<LiveCodeStore.DiffLine> diff = file.diff;
        // Playback: a fresh change reveals line by line
        // from the first changed line, cursor at the end.
        if (!file.path.equals(shownPath)
                || file.updatedMs != shownUpdatedMs) {
            shownPath = file.path;
            shownUpdatedMs = file.updatedMs;
            int firstChange = diff.size();
            for (int i = 0; i < diff.size(); i++) {
                if (diff.get(i).type
                        != LiveCodeStore.DiffLine.SAME) {
                    firstChange = i;
                    break;
                }
            }
            revealCount = LiveCodeStore.isRunning()
                    ? Math.max(0, firstChange)
                    : Integer.MAX_VALUE;
            scheduleReveal(file);
        }
        int shown = 0;
        int lineNo = 0;
        for (int i = 0; i < diff.size() && shown < 700;
                i++) {
            LiveCodeStore.DiffLine line = diff.get(i);
            if (line.type
                    == LiveCodeStore.DiffLine.REMOVED) {
                continue;
            }
            lineNo++;
            if (i >= revealCount) break;
            shown++;
            codeLayout.addView(codeRow(lineNo, line,
                    i == revealCount - 1
                            && revealCount < diff.size()));
        }
        if (revealCount < diff.size()) {
            TextView cursor = text("▌", 14, theme.accent,
                    true);
            cursor.setTypeface(Typeface.MONOSPACE);
            codeLayout.addView(cursor);
        }
        codeScroll.post(() -> codeScroll.fullScroll(
                View.FOCUS_DOWN));
    }

    private void scheduleReveal(
            final LiveCodeStore.FileChange file) {
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (destroyed) return;
                if (!file.path.equals(shownPath)) return;
                if (revealCount >= file.diff.size()) return;
                revealCount++;
                refreshCode();
                ui.postDelayed(this, 70);
            }
        }, 70);
    }

    private View codeRow(int lineNo,
            LiveCodeStore.DiffLine line, boolean cursorHere) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int bg = Color.TRANSPARENT;
        int fg = theme.text;
        String marker = " ";
        if (line.type == LiveCodeStore.DiffLine.ADDED) {
            bg = Color.parseColor("#0A2E20");
            fg = Color.parseColor("#B9FFDD");
            marker = "+";
        } else if (line.type
                == LiveCodeStore.DiffLine.CHANGED) {
            bg = Color.parseColor("#33270A");
            fg = Color.parseColor("#FFD479");
            marker = "~";
        }
        row.setBackgroundColor(bg);
        row.setPadding(dp(4), dp(1), dp(4), dp(1));
        TextView num = text(String.valueOf(lineNo), 12,
                theme.faint, false);
        num.setTypeface(Typeface.MONOSPACE);
        num.setGravity(Gravity.END);
        row.addView(num, lp(dp(36),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView mark = text(marker, 13, theme.accent, true);
        mark.setTypeface(Typeface.MONOSPACE);
        mark.setGravity(Gravity.CENTER);
        row.addView(mark, lp(dp(18),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView code = new TextView(this);
        code.setText(highlight(line.text, fg));
        code.setTextSize(13);
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextColor(fg);
        row.addView(code, lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (cursorHere) {
            TextView cursor = text("▌", 13, theme.accent,
                    true);
            cursor.setTypeface(Typeface.MONOSPACE);
            row.addView(cursor);
        }
        return row;
    }

    private static final Pattern STRING_OR_COMMENT =
            Pattern.compile(
                    "(\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^'\\\\]"
                    + "|\\\\.)*'|#.*$|//.*$)");

    private CharSequence highlight(String line, int base) {
        SpannableStringBuilder out =
                new SpannableStringBuilder(line);
        try {
            Matcher m = STRING_OR_COMMENT.matcher(line);
            while (m.find()) {
                String hit = m.group();
                int color = hit.startsWith("#")
                        || hit.startsWith("//")
                        ? theme.faint
                        : Color.parseColor("#FFD479");
                out.setSpan(new ForegroundColorSpan(color),
                        m.start(), m.end(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void refreshSteps() {
        stepsLayout.removeAllViews();
        List<LiveCodeStore.Step> steps =
                LiveCodeStore.steps();
        if (steps.isEmpty()) return;
        TextView head = text("AGENT STEPS", 11, theme.faint,
                true);
        stepsLayout.addView(head);
        int from = Math.max(0, steps.size() - 5);
        for (int i = from; i < steps.size(); i++) {
            LiveCodeStore.Step s = steps.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(3), 0, dp(3));
            String icon = "Done".equals(s.status)
                    ? "check" : "Failed".equals(s.status)
                            ? "warning" : "retry";
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(Icons.bitmap(icon, dp(16),
                    "Failed".equals(s.status)
                            ? Color.parseColor("#FF5A5A")
                            : theme.accent));
            row.addView(iv, lp(dp(22), dp(22)));
            row.addView(text(s.label, 14, theme.text,
                    false), lp(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f));
            row.addView(text(s.status, 12,
                    "Running".equals(s.status)
                            ? theme.accent : theme.faint,
                    false));
            stepsLayout.addView(row);
        }
    }

    private void refreshPanel() {
        panelLayout.removeAllViews();
        if ("diff".equals(panel)) {
            List<LiveCodeStore.FileChange> files =
                    LiveCodeStore.files();
            boolean any = false;
            for (LiveCodeStore.FileChange f : files) {
                boolean hasChange = f.added > 0
                        || f.removed > 0;
                if (!hasChange) continue;
                any = true;
                TextView head = text(f.path + "   +"
                        + f.added + " -" + f.removed, 13,
                        theme.accent, true);
                head.setTypeface(Typeface.MONOSPACE);
                head.setPadding(0, dp(6), 0, dp(4));
                panelLayout.addView(head);
                for (LiveCodeStore.DiffLine line : f.diff) {
                    if (line.type
                            == LiveCodeStore.DiffLine.SAME) {
                        continue;
                    }
                    String marker = line.type
                            == LiveCodeStore.DiffLine.ADDED
                            ? "+ " : line.type
                                    == LiveCodeStore
                                            .DiffLine.CHANGED
                                    ? "~ " : "- ";
                    int color = line.type
                            == LiveCodeStore.DiffLine.REMOVED
                            ? Color.parseColor("#FF9A9A")
                            : line.type
                                    == LiveCodeStore
                                            .DiffLine.CHANGED
                                    ? Color.parseColor(
                                            "#FFD479")
                                    : Color.parseColor(
                                            "#B9FFDD");
                    TextView t = text(marker + line.text,
                            12.5f, color, false);
                    t.setTypeface(Typeface.MONOSPACE);
                    panelLayout.addView(t);
                }
            }
            if (!any) {
                panelLayout.addView(text(
                        "No changes yet.", 14, theme.muted,
                        false));
            }
            return;
        }
        if ("files".equals(panel)) {
            List<LiveCodeStore.FileChange> files =
                    LiveCodeStore.files();
            if (files.isEmpty()) {
                panelLayout.addView(text("No files yet.",
                        14, theme.muted, false));
                return;
            }
            for (LiveCodeStore.FileChange f : files) {
                TextView t = text(f.path + "   +"
                        + f.added + " -" + f.removed,
                        13.5f, theme.text, false);
                t.setTypeface(Typeface.MONOSPACE);
                t.setPadding(0, dp(4), 0, dp(4));
                final String path = f.path;
                t.setOnClickListener(v -> {
                    shownPath = path;
                    shownUpdatedMs = 0;
                    revealCount = Integer.MAX_VALUE;
                    refresh();
                });
                panelLayout.addView(t);
            }
            return;
        }
        String term = LiveCodeStore.terminalText();
        TextView t = text(term.isEmpty()
                ? "No command output yet." : term,
                12.5f, Color.parseColor("#B9FFDD"), false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setLineSpacing(0, 1.25f);
        panelLayout.addView(t);
    }
}
