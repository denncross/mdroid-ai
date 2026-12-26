package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Mdroid AI fresh chat shell (v0.2).
 *
 * Written from scratch. It does NOT reuse the old agent chat
 * Activity layout hierarchy that produced the full-screen
 * composer bug three times. The old Activity remains only as
 * the full tool-agent backend route.
 *
 * Structural layout contract (cannot fill the screen):
 *   root vertical MATCH_PARENT x MATCH_PARENT
 *   header      height = 56dp fixed
 *   chat scroll height = 0, weight = 1 (only flexible child)
 *   composer    height = WRAP_CONTENT, input height is set
 *               explicitly between 52dp and 140dp, button
 *               row height = 48dp fixed
 *   bottom nav  height = 60dp fixed, always visible
 */
public class MdroidShellActivity extends Activity {
    private static final String PREFS = "ai_agent";
    private Theme theme;
    private ScrollView chatScroll;
    private LinearLayout chatLayout;
    private LinearLayout welcomeView;
    private EditText input;
    private Button modeButton;
    private LinearLayout modelBar;
    private Button sendButton;
    private boolean busy;
    private View thinkingRowView;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<String[]> history = new ArrayList<>();
    private String pendingAttachmentNote;

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable card(int fill, int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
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

    private LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Unified chat: normal chat and the agent are one
        // chat now (AiAgentActivity). This launcher entry
        // forwards there, keeping share/prefill extras.
        Intent forward = new Intent(this,
                AiAgentActivity.class);
        if (getIntent() != null) {
            if (getIntent().getExtras() != null) {
                forward.putExtras(getIntent().getExtras());
            }
            forward.setAction(getIntent().getAction());
            forward.setType(getIntent().getType());
        }
        startActivity(forward);
        finish();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String prefill = intent.getStringExtra("prefill");
        if (prefill != null && !prefill.isEmpty()) {
            input.setText(prefill);
            input.setSelection(prefill.length());
            input.requestFocus();
        }
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.isEmpty()) {
                input.setText(shared);
                input.setSelection(shared.length());
            }
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (stream != null) {
                addBubble("system", "Shared file received. "
                        + "Use attach to send it to the agent.");
            }
        }
    }

    // ------------------------------------------------ shell layout

    private void buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bg);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Header: fixed 56dp.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), 0, dp(10), 0);
        header.addView(headerButton("menu", "Open menu",
                v -> showMainMenu()), lp(dp(44), dp(44)));
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.HORIZONTAL);
        center.setGravity(Gravity.CENTER);
        AnimatedLogoView logo =
                new AnimatedLogoView(this, theme.accent);
        logo.setWorkingSupplier(() -> busy);
        center.addView(logo, lp(dp(30), dp(30)));
        TextView title = text("Mdroid AI", 20, theme.text, true);
        title.setPadding(dp(8), 0, 0, 0);
        title.setSingleLine(true);
        center.addView(title);
        header.addView(center, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(headerButton("sliders", "Settings",
                v -> startActivity(new Intent(this,
                        SettingsActivity.class))), lp(dp(44), dp(44)));
        root.addView(header, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        // v0.13: slim MODEL bar under the header. Fixed
        // height; chat scroll stays the only flexible child.
        modelBar = ModelPicker.createBar(this, theme,
                model -> ModelPicker.refreshBar(this,
                        modelBar));
        LinearLayout.LayoutParams modelLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        modelLp.setMargins(dp(12), dp(2), dp(12), dp(6));
        root.addView(modelBar, modelLp);

        // Chat area: the ONLY flexible child.
        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(false);
        chatScroll.setVerticalScrollBarEnabled(false);
        chatLayout = new LinearLayout(this);
        chatLayout.setOrientation(LinearLayout.VERTICAL);
        chatLayout.setPadding(dp(18), dp(10), dp(18), dp(12));
        chatScroll.addView(chatLayout, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(chatScroll,
                lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        buildWelcome();

        // Composer: wrap height, hard-capped input.
        LinearLayout composerOuter = new LinearLayout(this);
        composerOuter.setOrientation(LinearLayout.VERTICAL);
        composerOuter.setPadding(dp(12), dp(6), dp(12), dp(8));
        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setBackground(card(theme.surface, 10, theme.border));
        composer.setPadding(dp(14), dp(6), dp(10), dp(8));

        input = new EditText(this);
        input.setHint("Ask anything...");
        input.setHintTextColor(theme.muted);
        input.setTextColor(theme.text);
        input.setTextSize(16);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(dp(2), dp(6), dp(2), dp(6));
        input.setMinLines(1);
        input.setMaxLines(5);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,
                    int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s,
                    int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                capInputHeight();
            }
        });
        // Explicit height, never wrap-measured by the parent.
        composer.addView(input,
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // Attach: Square plus (model 6, user pick). The old
        // "+" menu button and paperclip duplicate are gone;
        // menu lives in the header.
        Button attach = smallIconButton("", "Attach file",
                v -> pickAttachment());
        attach.setBackground(Icons.layered(this,
                card(theme.surface2, 10, theme.border),
                "squareplus", dp(22), dp(8)));
        row.addView(attach, lp(dp(40), dp(40)));
        modeButton = new Button(this);
        modeButton.setText(modeLabel());
        modeButton.setTextSize(14);
        modeButton.setAllCaps(false);
        modeButton.setTextColor(theme.text);
        UiFx.styleButton(modeButton, false);
        modeButton.setPadding(dp(14), 0, dp(14), 0);
        modeButton.setMinWidth(0);
        modeButton.setMinimumWidth(0);
        modeButton.setOnClickListener(v -> showModePicker());
        LinearLayout.LayoutParams modeLp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        modeLp.leftMargin = dp(6);
        row.addView(modeButton, modeLp);
        row.addView(new View(this), lp(0, dp(1), 1f));
        Button mic = smallIconButton("", "Voice input",
                v -> startVoiceInput());
        mic.setBackground(Icons.layered(this,
                card(theme.surface2, 10, theme.border),
                "mic", dp(20), dp(9)));
        row.addView(mic, lp(dp(42), dp(42)));
        sendButton = new Button(this);
        sendButton.setText("\u2192");
        sendButton.setTextSize(22);
        sendButton.setSingleLine(true);
        sendButton.setGravity(Gravity.CENTER);
        sendButton.setContentDescription("Send");
        sendButton.setAllCaps(false);
        sendButton.setTypeface(Typeface.DEFAULT_BOLD);
        sendButton.setTextColor(theme.light ? Color.WHITE
                : Color.parseColor("#03130C"));
        UiFx.styleButton(sendButton, true);
        sendButton.setMinWidth(0);
        sendButton.setMinimumWidth(0);
        sendButton.setMinHeight(0);
        sendButton.setMinimumHeight(0);
        sendButton.setPadding(0, 0, 0, 0);
        sendButton.setOnClickListener(v -> onSend());
        LinearLayout.LayoutParams sendLp = lp(dp(46), dp(46));
        sendLp.leftMargin = dp(8);
        row.addView(sendButton, sendLp);
        composer.addView(row,
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        composerOuter.addView(composer, lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(composerOuter, lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        // Bottom nav: fixed 60dp, always visible.
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(theme.surface);
        nav.setPadding(dp(8), dp(4), dp(8), dp(4));
        String[][] items = {{"Chat", "chat"}, {"Code", "code"},
                {"Terminal", "terminal"}, {"Plugin", "puzzle"}};
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            ImageView icon = new ImageView(this);
            icon.setImageBitmap(Icons.bitmap(items[i][1], dp(22),
                    i == 0 ? theme.accent : theme.muted));
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            LinearLayout.LayoutParams iconLp = lp(dp(26), dp(26));
            iconLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(icon, iconLp);
            TextView label = text(items[i][0], 12,
                    i == 0 ? theme.text : theme.muted, i == 0);
            label.setGravity(Gravity.CENTER);
            label.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            item.addView(label, lp(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            item.setContentDescription(items[i][0]);
            item.setOnClickListener(v -> onNav(idx));
            nav.addView(item, lp(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
        root.addView(nav,
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));

        setContentView(root);
    }

    /** Input height is explicit and capped: 52dp to 140dp. */
    private void capInputHeight() {
        int lines = Math.max(1, input.getLineCount());
        int h = Math.min(dp(140), Math.max(dp(52),
                lines * dp(24) + dp(28)));
        ViewGroup.LayoutParams p = input.getLayoutParams();
        if (p != null && p.height != h) {
            p.height = h;
            input.setLayoutParams(p);
        }
    }

    private Button headerButton(String icon, String desc,
            View.OnClickListener click) {
        Button b = new Button(this);
        b.setText("");
        b.setAllCaps(false);
        b.setContentDescription(desc);
        b.setBackground(Icons.layered(this,
                new android.graphics.drawable.ColorDrawable(
                        Color.TRANSPARENT), icon, dp(24), dp(8)));
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setOnClickListener(click);
        return b;
    }

    private Button smallIconButton(String label, String desc,
            View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(20);
        b.setAllCaps(false);
        b.setTextColor(theme.text);
        b.setContentDescription(desc);
        UiFx.styleButton(b, false);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setOnClickListener(click);
        return b;
    }

    private void onNav(int idx) {
        if (idx == 1) {
            Intent i = new Intent(this, SystemsActivity.class);
            i.putExtra("mode", "code");
            startActivity(i);
        } else if (idx == 2) {
            startActivity(new Intent(this, TerminalActivity.class));
        } else if (idx == 3) {
            Intent i = new Intent(this, SystemsActivity.class);
            i.putExtra("mode", "plugin");
            startActivity(i);
        }
    }

    // ------------------------------------------------ welcome/chat

    private void buildWelcome() {
        welcomeView = new LinearLayout(this);
        welcomeView.setOrientation(LinearLayout.VERTICAL);
        welcomeView.setPadding(dp(4), dp(28), dp(4), dp(10));
        // Neural node motif: three node dots joined by lines.
        LinearLayout nodes = new LinearLayout(this);
        nodes.setOrientation(LinearLayout.HORIZONTAL);
        nodes.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < 3; i++) {
            View dot = new View(this);
            dot.setBackground(card(theme.accent, 999, 0));
            nodes.addView(dot, lp(dp(12), dp(12)));
            if (i < 2) {
                View line = new View(this);
                line.setBackgroundColor(theme.border);
                nodes.addView(line, lp(dp(46), dp(2)));
            }
        }
        welcomeView.addView(nodes);
        TextView name = text("Mdroid AI", 30, theme.text, true);
        name.setPadding(0, dp(16), 0, 0);
        welcomeView.addView(name);
        TextView title = text("What shall we build today?",
                24, theme.text, true);
        title.setPadding(0, dp(6), 0, 0);
        welcomeView.addView(title);
        TextView sub = text("Neural AI coding agent  \u00B7  "
                + "50 systems  \u00B7  453 tools", 14,
                theme.muted, false);
        sub.setPadding(0, dp(8), 0, dp(20));
        welcomeView.addView(sub);
        String[][] starters = {
            {"Build an app", "Plan, code, test"},
            {"Make a website", "Design and code"},
            {"Check a project", "Read, fix, verify"}};
        for (String[] st : starters) {
            final String label = st[0];
            LinearLayout rowView = new LinearLayout(this);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            rowView.setBackground(card(theme.surface, 10, theme.border));
            rowView.setPadding(dp(16), dp(14), dp(16), dp(14));
            View dot = new View(this);
            dot.setBackground(card(theme.accent, 999, 0));
            LinearLayout.LayoutParams dotLp = lp(dp(10), dp(10));
            dotLp.rightMargin = dp(14);
            rowView.addView(dot, dotLp);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text(st[0], 16, theme.text, true));
            texts.addView(text(st[1], 13, theme.muted, false));
            rowView.addView(texts);
            rowView.setOnClickListener(v -> {
                input.setText(label + ": ");
                input.setSelection(input.getText().length());
                input.requestFocus();
            });
            LinearLayout.LayoutParams rlp = lp(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(10);
            welcomeView.addView(rowView, rlp);
        }
        chatLayout.addView(welcomeView, lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void addBubble(String role, String body) {
        if (welcomeView != null && welcomeView.getParent() != null) {
            chatLayout.removeView(welcomeView);
        }
        boolean user = "user".equals(role);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(user ? Gravity.END : Gravity.START);
        TextView bubble = text(body, 15,
                user ? Color.WHITE : theme.text, false);
        if (!user) {
            // Render markdown cleanly: no raw ** in chat.
            bubble.setText(Markdown.render(body));
        }
        bubble.setBackground(UiFx.neonBubble(this, theme,
                user));
        bubble.setPadding(dp(14), dp(10), dp(14), dp(10));
        bubble.setTextIsSelectable(true);
        LinearLayout.LayoutParams blp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = user ? dp(48) : 0;
        blp.rightMargin = user ? 0 : dp(48);
        wrap.addView(bubble, blp);
        LinearLayout.LayoutParams wlp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.bottomMargin = dp(10);
        chatLayout.addView(wrap, wlp);
        chatScroll.post(() ->
                chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void restoreHistory() {
        try {
            JSONArray arr = new JSONArray(
                    prefs().getString("shell_chat", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String role = o.optString("role", "assistant");
                String body = ToolMarkup.clean(
                        o.optString("content", ""));
                if (!body.isEmpty()) {
                    history.add(new String[]{role, body});
                    addBubble(role, body);
                }
            }
        } catch (Exception ignored) { }
    }

    private void saveHistory() {
        try {
            JSONArray arr = new JSONArray();
            int from = Math.max(0, history.size() - 60);
            for (int i = from; i < history.size(); i++) {
                arr.put(new JSONObject()
                        .put("role", history.get(i)[0])
                        .put("content", history.get(i)[1]));
            }
            prefs().edit().putString("shell_chat", arr.toString())
                    .apply();
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------ send / agent

    private String agentMode() {
        String m = prefs().getString("agent_mode", "auto");
        return "manual".equals(m) || "plan".equals(m) ? m : "auto";
    }

    private String modeLabel() {
        String m = agentMode();
        return "manual".equals(m) ? "Manual"
                : "plan".equals(m) ? "Plan" : "Auto";
    }

    private void showModePicker() {
        String[] labels = {"Auto", "Manual", "Plan"};
        String[] modes = {"auto", "manual", "plan"};
        new AlertDialog.Builder(this, dialogStyle())
                .setTitle("Agent mode")
                .setItems(labels, (d, w) -> {
                    prefs().edit().putString("agent_mode", modes[w])
                            .apply();
                    if ("manual".equals(modes[w])) {
                        prefs().edit()
                                .putString("approval_mode", "ask")
                                .apply();
                    }
                    modeButton.setText(modeLabel());
                }).show();
    }

    private int dialogStyle() {
        return getResources().getIdentifier("MdroidDialog",
                "style", getPackageName());
    }

    private boolean looksLikeTask(String t) {
        String s = t.toLowerCase();
        String[] keys = {"build", "create", "make", "code",
                "install", "run ", "fix", "edit", "write",
                "develop", "generate", "download", "check a project",
                "build an app", "make a website", "terminal",
                "ubuntu", "file", "project", "app", "website",
                "script", "program", "debug", "test"};
        for (String k : keys) if (s.contains(k)) return true;
        return false;
    }

    private void onSend() {
        if (busy) return;
        String body = input.getText().toString().trim();
        if (body.isEmpty() && pendingAttachmentNote == null) return;
        String full = pendingAttachmentNote == null ? body
                : body + "\n\n" + pendingAttachmentNote;
        if (!"plan".equals(agentMode()) && looksLikeTask(full)) {
            new AlertDialog.Builder(this, dialogStyle())
                    .setTitle("Run with agent?")
                    .setMessage("This looks like a task. The full "
                            + "agent can use Ubuntu, files and "
                            + "tools with your approval. Chat here "
                            + "answers with your model only.")
                    .setPositiveButton("Run with agent", (d, w) -> {
                        input.setText("");
                        pendingAttachmentNote = null;
                        openFullAgent(full, true);
                    })
                    .setNegativeButton("Chat here",
                            (d, w) -> sendChat(full))
                    .show();
            return;
        }
        sendChat(full);
    }

    private void openFullAgent(String prompt, boolean autoSend) {
        Intent i = new Intent(this, AiAgentActivity.class);
        i.putExtra("prefill", prompt);
        i.putExtra("auto_send", autoSend);
        startActivity(i);
    }

    private void sendChat(String body) {
        sendChat(body, false);
    }

    private void sendChat(String body, boolean retry) {
        String base = prefs().getString("base_url", "").trim();
        String model = prefs().getString("model", "").trim();
        if (base.isEmpty() || model.isEmpty()) {
            new AlertDialog.Builder(this, dialogStyle())
                    .setTitle("Setup AI first")
                    .setMessage("Add your provider base URL and "
                            + "model in Settings, AI Provider. "
                            + "Nothing is built in: your provider, "
                            + "your key.")
                    .setPositiveButton("Open Settings", (d, w) -> {
                        Intent i = new Intent(this,
                                SettingsActivity.class);
                        i.putExtra("open_section", "AI Provider");
                        startActivity(i);
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        input.setText("");
        pendingAttachmentNote = null;
        capInputHeight();
        if (!retry) {
            history.add(new String[]{"user", body});
            addBubble("user", body);
            saveHistory();
        }
        busy = true;
        sendButton.setText("\u25A0");
        // Exactly one Thinking row: drop any previous row.
        if (thinkingRowView != null
                && thinkingRowView.getParent() != null) {
            chatLayout.removeView(thinkingRowView);
        }
        // Matrix thinking animation: node pulse + wave bars
        // + moving dots. Stops when the reply/error lands.
        LinearLayout thinkingRow = new LinearLayout(this);
        thinkingRow.setOrientation(LinearLayout.HORIZONTAL);
        thinkingRow.setGravity(Gravity.CENTER_VERTICAL);
        thinkingRow.setPadding(dp(2), dp(4), 0, dp(10));
        ThinkingView thinkingAnim =
                new ThinkingView(this, theme.accent);
        thinkingRow.addView(thinkingAnim,
                lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView thinking = text("Thinking", 14,
                theme.accent, false);
        thinkingRow.addView(thinking);
        chatLayout.addView(thinkingRow);
        thinkingRowView = thinkingRow;
        thinkingAnim.start();
        final long thinkStart = System.currentTimeMillis();
        final int[] dotStep = {0};
        Runnable dotTick = new Runnable() {
            @Override public void run() {
                if (thinkingRow.getParent() == null) return;
                dotStep[0] = (dotStep[0] + 1) % 4;
                StringBuilder dots = new StringBuilder();
                for (int i = 0; i < dotStep[0]; i++) {
                    dots.append('.');
                }
                long secs = (System.currentTimeMillis()
                        - thinkStart) / 1000;
                thinking.setText((secs >= 20
                        ? "Still thinking" : "Thinking")
                        + dots);
                ui.postDelayed(this, 400);
            }
        };
        ui.postDelayed(dotTick, 400);
        chatScroll.post(() ->
                chatScroll.fullScroll(View.FOCUS_DOWN));
        new Thread(() -> {
            String reply = null;
            String error = null;
            try {
                reply = providerChat(base, model);
            } catch (Exception e) {
                // Clean English only; raw provider text is
                // already in the Error Log.
                error = ProviderErrors.cleanException(e);
            }
            final String r = reply;
            final String err = error;
            runOnUiThread(() -> {
                ui.removeCallbacks(dotTick);
                thinkingAnim.stop();
                chatLayout.removeView(thinkingRow);
                if (thinkingRowView == thinkingRow) {
                    thinkingRowView = null;
                }
                busy = false;
                sendButton.setText("\u2192");
                if (err != null) {
                    addErrorBubble(err, body);
                } else {
                    history.add(new String[]{"assistant", r});
                    addBubble("assistant", r);
                    saveHistory();
                }
            });
        }).start();
    }

    /** Clean English error card with Retry. */
    private void addErrorBubble(String message,
            String retryBody) {
        if (welcomeView != null
                && welcomeView.getParent() != null) {
            chatLayout.removeView(welcomeView);
        }
        LinearLayout cardView = new LinearLayout(this);
        cardView.setOrientation(LinearLayout.VERTICAL);
        cardView.setBackground(card(theme.surface, 12,
                theme.border));
        cardView.setPadding(dp(14), dp(10), dp(14), dp(10));
        cardView.addView(text(message, 15, theme.text, false));
        Button retryBtn = new Button(this);
        retryBtn.setText("Retry");
        retryBtn.setAllCaps(false);
        retryBtn.setTextSize(14);
        retryBtn.setTextColor(theme.accent);
        UiFx.styleButton(retryBtn, false);
        retryBtn.setMinWidth(0);
        retryBtn.setMinimumWidth(0);
        retryBtn.setPadding(dp(22), 0, dp(22), 0);
        LinearLayout.LayoutParams rlp = lp(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
        rlp.topMargin = dp(10);
        retryBtn.setOnClickListener(v -> {
            chatLayout.removeView(cardView);
            sendChat(retryBody, true);
        });
        cardView.addView(retryBtn, rlp);
        // Full-width error card, same width as other
        // bubbles: message never squeezed or cut.
        LinearLayout.LayoutParams clp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = dp(24);
        clp.bottomMargin = dp(10);
        chatLayout.addView(cardView, clp);
        chatScroll.post(() ->
                chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    private String latestUserText() {
        for (int i = history.size() - 1; i >= 0; i--) {
            if ("user".equals(history.get(i)[0])) {
                return history.get(i)[1];
            }
        }
        return "";
    }

    private String providerChat(String base, String model)
            throws Exception {
        String url = base.endsWith("/chat/completions") ? base
                : base.endsWith("/") ? base + "chat/completions"
                : base + "/chat/completions";
        HttpURLConnection c = (HttpURLConnection)
                new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(30000);
        c.setReadTimeout(180000);
        c.setRequestProperty("Content-Type", "application/json");
        String key = prefs().getString("api_key", "").trim();
        if (!key.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + key);
        }
        JSONObject body = new JSONObject();
        body.put("model", model);
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system").put("content",
                "You are Mdroid AI, a neural AI coding agent. "
                + "Reply in the language the user types. "
                + "Match the user's language exactly. Short "
                + "ambiguous greetings like \"oi\" or \"hi\" "
                + "keep the language of the conversation so "
                + "far; never switch language on a greeting "
                + "alone. "
                + "Be helpful and concise. "
                + ReplyLanguage.hint(latestUserText())
                + " Mdroid AI has "
                + "real agent tools (Ubuntu terminal, files, "
                + "web, Phone Agent) that run in this same "
                + "chat when a task needs them; never claim "
                + "those tools do not exist."
                + MdroidKnowledge.text(this)));
        int from = Math.max(0, history.size() - 20);
        for (int i = from; i < history.size(); i++) {
            msgs.put(new JSONObject()
                    .put("role", history.get(i)[0])
                    .put("content", history.get(i)[1]));
        }
        body.put("messages", msgs);
        float temp = prefs().getFloat("temperature", -1f);
        if (temp >= 0) body.put("temperature", (double) temp);
        c.setDoOutput(true);
        try (OutputStream os = c.getOutputStream()) {
            os.write(body.toString()
                    .getBytes(StandardCharsets.UTF_8));
        }
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 300
                ? c.getInputStream() : c.getErrorStream();
        String resp = readAll(in);
        if (code < 200 || code >= 300) {
            throw new ProviderErrors.Clean(code,
                    ProviderErrors.cleanHttp(code, resp));
        }
        JSONObject j = new JSONObject(resp);
        JSONObject usage = j.optJSONObject("usage");
        if (usage != null) {
            prefs().edit().putLong("token_total",
                    prefs().getLong("token_total", 0)
                            + usage.optLong("total_tokens", 0))
                    .apply();
        }
        String content = j.getJSONArray("choices")
                .getJSONObject(0).getJSONObject("message")
                .optString("content", "").trim();
        content = ToolMarkup.clean(content);
        return content.isEmpty() ? "(empty reply)" : content;
    }

    private String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }

    // ------------------------------------------------ menu/attach

    private void showMainMenu() {
        String[] items = {"New chat", "Full agent (tools)",
                "Phone Agent", "Tool Catalog 453",
                "Systems 50", "Skills", "MCP Servers",
                "Settings", "Terminal"};
        String[] menuIcons = {"chat", "node", "phone",
                "puzzle", "node", "star", "terminal",
                "sliders", "terminal"};
        ScrollView menuScroll = new ScrollView(this);
        LinearLayout menuBox = new LinearLayout(this);
        menuBox.setOrientation(LinearLayout.VERTICAL);
        menuBox.setPadding(dp(14), dp(10), dp(14), dp(14));
        TextView menuTitle = text("Mdroid AI", 20,
                theme.text, true);
        menuTitle.setPadding(dp(8), dp(8), 0, dp(14));
        menuBox.addView(menuTitle);
        AlertDialog dialog = new AlertDialog.Builder(
                this, dialogStyle())
                .setView(menuScroll).create();
        for (int i = 0; i < items.length; i++) {
            final int which = i;
            LinearLayout rowView = new LinearLayout(this);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            rowView.setPadding(dp(8), dp(10), dp(8), dp(10));
            ImageView icon = new ImageView(this);
            icon.setImageBitmap(Icons.bitmap(menuIcons[i],
                    dp(22), theme.accent));
            icon.setScaleType(
                    ImageView.ScaleType.CENTER_INSIDE);
            icon.setBackground(card(theme.surface2, 10,
                    theme.border));
            icon.setPadding(dp(8), dp(8), dp(8), dp(8));
            rowView.addView(icon, lp(dp(42), dp(42)));
            View dot = new View(this);
            dot.setBackground(card(theme.accent, 999, 0));
            LinearLayout.LayoutParams dotLp = lp(dp(8), dp(8));
            dotLp.leftMargin = dp(14);
            dotLp.rightMargin = dp(12);
            rowView.addView(dot, dotLp);
            rowView.addView(text(items[i], 16,
                    theme.text, false));
            rowView.setContentDescription(items[i]);
            rowView.setOnClickListener(v -> {
                dialog.dismiss();
                onMainMenuPick(which);
            });
            menuBox.addView(rowView, lp(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        menuScroll.addView(menuBox);
        dialog.show();
        // Menu slides in from the left, node-green panel.
        if (dialog.getWindow() != null) {
            android.view.WindowManager.LayoutParams wp =
                    dialog.getWindow().getAttributes();
            wp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            wp.width = (int) (getResources()
                    .getDisplayMetrics().widthPixels * 0.86f);
            dialog.getWindow().setAttributes(wp);
            dialog.getWindow().setWindowAnimations(
                    getResources().getIdentifier(
                            "MdroidMenuAnim", "style",
                            getPackageName()));
        }
    }

    private void onMainMenuPick(int w) {
        switch (w) {
            case 0:
                history.clear();
                prefs().edit().remove("shell_chat").apply();
                chatLayout.removeAllViews();
                buildWelcome();
                break;
            case 1:
                openFullAgent(input.getText().toString(),
                        false);
                break;
            case 2: {
                Intent i = new Intent(this,
                        PhoneAgentActivity.class);
                String cmd = input.getText().toString().trim();
                if (!cmd.isEmpty()) {
                    i.putExtra("prefill", cmd);
                }
                startActivity(i);
                break;
            }
            case 3:
                startActivity(new Intent(this,
                        ToolCatalogActivity.class));
                break;
            case 4: {
                Intent i = new Intent(this,
                        SystemsActivity.class);
                i.putExtra("mode", "systems");
                startActivity(i);
                break;
            }
            case 5: {
                Intent i = new Intent(this,
                        SettingsActivity.class);
                i.putExtra("open_section", "Agent Skills");
                startActivity(i);
                break;
            }
            case 6: {
                Intent i = new Intent(this,
                        SettingsActivity.class);
                i.putExtra("open_section", "MCP Servers");
                startActivity(i);
                break;
            }
            case 7:
                startActivity(new Intent(this,
                        SettingsActivity.class));
                break;
            default:
                startActivity(new Intent(this,
                        TerminalActivity.class));
        }
    }

    private void pickAttachment() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(intent, 42);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker available",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode,
            int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 43) {
            if (resultCode == RESULT_OK && data != null) {
                ArrayList<String> heard = data
                        .getStringArrayListExtra(android.speech
                                .RecognizerIntent.EXTRA_RESULTS);
                if (heard != null && !heard.isEmpty()) {
                    putTranscript(heard.get(0));
                }
            }
            return;
        }
        if (requestCode != 42 || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        new Thread(() -> {
            try {
                String name = "attachment-"
                        + System.currentTimeMillis();
                File uploads = new File(
                        RootfsInstaller.rootfsDir(this),
                        "root/uploads");
                uploads.mkdirs();
                File dest = new File(uploads, name);
                try (InputStream in = getContentResolver()
                        .openInputStream(uri);
                     OutputStream out =
                             new FileOutputStream(dest)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while (in != null && (n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                pendingAttachmentNote = "Attached file: "
                        + "/root/uploads/" + name;
                runOnUiThread(() -> addBubble("system",
                        "File attached. Send a message and run "
                                + "it with the agent to use it."));
            } catch (Exception e) {
                runOnUiThread(() -> addBubble("error",
                        "Could not attach file: "
                                + e.getMessage()));
            }
        }).start();
    }

    // ------------------------------------------------ mic

    private android.media.MediaRecorder recorder;
    private File voiceFile;
    private AlertDialog voiceDialog;
    private TextView voiceTimer;
    private LinearLayout waveRow;
    private long voiceStartedMs;
    private final Random random = new Random();

    private void startVoiceInput() {
        if (LocalVoice.isLocalMode(this)) {
            if (!LocalVoice.isDownloaded(this)) {
                LocalVoice.showNotDownloaded(this,
                        this::startRecognizerInput);
                return;
            }
            if (!LocalVoice.hasMicPermission(this)) {
                LocalVoice.requestMicPermission(this, 45);
                return;
            }
            startLocalVoiceInput();
            return;
        }
        startRecognizerInput();
    }

    private void startLocalVoiceInput() {
        LocalVoice.recordAndTranscribe(this, theme,
                new LocalVoice.TranscriptCallback() {
                    @Override
                    public void onTranscript(String text) {
                        putTranscript(text);
                    }

                    @Override
                    public void onError(String message) {
                        addBubble("system",
                                "Voice input: " + message);
                    }

                    @Override
                    public void onCancelled() { }
                });
    }

    private void startRecognizerInput() {
        Intent intent = new Intent(android.speech.RecognizerIntent
                .ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(android.speech.RecognizerIntent
                .EXTRA_LANGUAGE_MODEL, android.speech
                .RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(android.speech.RecognizerIntent
                .EXTRA_PROMPT, "Speak to Mdroid AI");
        if (intent.resolveActivity(getPackageManager()) != null) {
            try {
                startActivityForResult(intent, 43);
                return;
            } catch (Exception ignored) { }
        }
        if (checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager
                        .PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    android.Manifest.permission.RECORD_AUDIO}, 44);
            return;
        }
        startRecording();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == 45 && grantResults.length > 0
                && grantResults[0] == android.content.pm
                        .PackageManager.PERMISSION_GRANTED) {
            startLocalVoiceInput();
        } else if (requestCode == 45) {
            Toast.makeText(this, "Microphone permission is "
                    + "needed for voice input",
                    Toast.LENGTH_LONG).show();
        } else if (requestCode == 44
                && grantResults.length > 0
                && grantResults[0] == android.content.pm
                        .PackageManager.PERMISSION_GRANTED) {
            startRecording();
        } else if (requestCode == 44) {
            Toast.makeText(this, "Microphone permission is "
                    + "needed for voice input",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void startRecording() {
        try {
            voiceFile = new File(getCacheDir(), "voice-"
                    + System.currentTimeMillis() + ".m4a");
            recorder = new android.media.MediaRecorder();
            recorder.setAudioSource(
                    android.media.MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(android.media.MediaRecorder
                    .OutputFormat.MPEG_4);
            recorder.setAudioEncoder(android.media.MediaRecorder
                    .AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);
            recorder.setAudioEncodingBitRate(96000);
            recorder.setOutputFile(voiceFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            voiceStartedMs = System.currentTimeMillis();
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(dp(22), dp(16), dp(22), dp(8));
            voiceTimer = text("Recording  0s", 16, theme.text, true);
            box.addView(voiceTimer);
            waveRow = new LinearLayout(this);
            waveRow.setOrientation(LinearLayout.HORIZONTAL);
            waveRow.setGravity(Gravity.CENTER_VERTICAL);
            waveRow.setPadding(0, dp(18), 0, dp(10));
            for (int i = 0; i < 18; i++) {
                View bar = new View(this);
                bar.setBackground(card(theme.accent, 6, 0));
                LinearLayout.LayoutParams blp = lp(dp(8), dp(30));
                blp.rightMargin = dp(6);
                waveRow.addView(bar, blp);
            }
            box.addView(waveRow, lp(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(90)));
            TextView note = text("Speak in your language. "
                    + "Stop and transcribe puts text in the "
                    + "composer. Auto-send is OFF: you check "
                    + "the text, then tap send.", 13,
                    theme.muted, false);
            box.addView(note);
            voiceDialog = new AlertDialog.Builder(this, dialogStyle())
                    .setTitle("Voice input")
                    .setView(box)
                    .setCancelable(false)
                    .setPositiveButton("Stop and transcribe",
                            (d, w) -> stopRecording(true))
                    .setNeutralButton("Attach recording",
                            (d, w) -> stopRecording(false))
                    .setNegativeButton("Cancel",
                            (d, w) -> cancelRecording())
                    .create();
            voiceDialog.show();
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    if (recorder == null) return;
                    long secs = (System.currentTimeMillis()
                            - voiceStartedMs) / 1000;
                    if (voiceTimer != null) {
                        voiceTimer.setText(
                                "Recording  " + secs + "s");
                    }
                    if (waveRow != null) {
                        for (int i = 0;
                                i < waveRow.getChildCount(); i++) {
                            View bar = waveRow.getChildAt(i);
                            ViewGroup.LayoutParams p =
                                    bar.getLayoutParams();
                            p.height = dp(14 + random.nextInt(64));
                            bar.setLayoutParams(p);
                        }
                    }
                    if (secs >= 120) {
                        if (voiceDialog != null) {
                            voiceDialog.dismiss();
                        }
                        stopRecording(true);
                        return;
                    }
                    ui.postDelayed(this, 280);
                }
            }, 280);
        } catch (Exception e) {
            Toast.makeText(this, "Could not start recording: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            cancelRecording();
        }
    }

    private void cancelRecording() {
        try {
            if (recorder != null) {
                recorder.stop();
                recorder.release();
            }
        } catch (Exception ignored) { }
        recorder = null;
        if (voiceFile != null) voiceFile.delete();
        voiceFile = null;
    }

    private void stopRecording(boolean transcribe) {
        File recorded = voiceFile;
        try {
            if (recorder != null) {
                recorder.stop();
                recorder.release();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Recording too short",
                    Toast.LENGTH_SHORT).show();
            recorder = null;
            if (recorded != null) recorded.delete();
            return;
        }
        recorder = null;
        voiceFile = null;
        if (recorded == null || !recorded.isFile()
                || recorded.length() < 1000) {
            Toast.makeText(this, "Recording too short",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!transcribe) {
            attachRecording(recorded, null);
            return;
        }
        Toast.makeText(this, "Transcribing...",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String heard = transcribeWithProvider(recorded);
                recorded.delete();
                runOnUiThread(() -> putTranscript(heard));
            } catch (Exception e) {
                runOnUiThread(() -> attachRecording(recorded,
                        "Transcription failed (" + e.getMessage()
                        + "). Recording attached instead."));
            }
        }).start();
    }

    private void putTranscript(String heard) {
        String current = input.getText().toString();
        String joined = current.trim().isEmpty() ? heard
                : current.trim() + " " + heard;
        input.setText(joined);
        input.setSelection(joined.length());
        input.requestFocus();
        capInputHeight();
        // Auto-send OFF in the fresh shell: user checks, then sends.
    }

    private void attachRecording(File recorded, String note) {
        new Thread(() -> {
            try {
                File uploads = new File(
                        RootfsInstaller.rootfsDir(this),
                        "root/uploads");
                uploads.mkdirs();
                File dest = new File(uploads, recorded.getName());
                try (InputStream in = new FileInputStream(recorded);
                     OutputStream out =
                             new FileOutputStream(dest)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                recorded.delete();
                pendingAttachmentNote = "Attached recording: "
                        + "/root/uploads/" + dest.getName()
                        + ". Transcribe it in Ubuntu.";
                runOnUiThread(() -> addBubble("system",
                        note != null ? note
                                : "Recording attached. Send a "
                                + "message to use it with the agent."));
            } catch (Exception e) {
                runOnUiThread(() -> addBubble("error",
                        "Could not attach recording: "
                                + e.getMessage()));
            }
        }).start();
    }

    private String transcribeWithProvider(File audio)
            throws Exception {
        String base = prefs().getString("base_url", "").trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/chat/completions")) {
            base = base.substring(0, base.length()
                    - "/chat/completions".length());
        }
        if (base.isEmpty()) throw new Exception("Setup AI first");
        String endpoint = prefs().getString("stt_endpoint",
                "/audio/transcriptions").trim();
        String url = endpoint.contains("://") ? endpoint
                : base + (endpoint.startsWith("/") ? endpoint
                        : "/" + endpoint);
        String sttModel = prefs().getString("stt_model", "").trim();
        String boundary = "----MdroidAI"
                + System.currentTimeMillis();
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(120000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type",
                "multipart/form-data; boundary=" + boundary);
        String key = prefs().getString("api_key", "").trim();
        if (!key.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + key);
        }
        try (OutputStream out = conn.getOutputStream()) {
            String head = "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; "
                    + "name=\"model\"\r\n\r\n" + sttModel + "\r\n"
                    + "--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; "
                    + "name=\"file\"; filename=\""
                    + audio.getName() + "\"\r\n"
                    + "Content-Type: audio/mp4\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.UTF_8));
            try (InputStream in = new FileInputStream(audio)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            out.write(("\r\n--" + boundary + "--\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        int status = conn.getResponseCode();
        String response = readAll(status >= 400
                ? conn.getErrorStream() : conn.getInputStream());
        if (status >= 400) {
            throw new ProviderErrors.Clean(status,
                    ProviderErrors.cleanHttp(status, response));
        }
        String heard = new JSONObject(response)
                .optString("text", "").trim();
        if (heard.isEmpty()) throw new Exception("empty transcript");
        return heard;
    }

    // ------------------------------------------------ first open

    private void checkAppLock() {
        SharedPreferences sys = getSharedPreferences("systems",
                MODE_PRIVATE);
        String pinHash = sys.getString("app_lock_pin", "");
        if (pinHash == null || pinHash.isEmpty()) return;
        EditText e = new EditText(this);
        e.setHint("PIN");
        e.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setTextColor(theme.text);
        e.setPadding(dp(20), dp(14), dp(20), dp(14));
        new AlertDialog.Builder(this, dialogStyle())
                .setTitle("App Lock")
                .setMessage("Enter your PIN to open Mdroid AI.")
                .setView(e)
                .setCancelable(false)
                .setPositiveButton("Unlock", (d, w) -> {
                    String entered = Integer.toString(e.getText()
                            .toString().trim().hashCode());
                    if (!entered.equals(pinHash)) {
                        Toast.makeText(this, "Wrong PIN",
                                Toast.LENGTH_SHORT).show();
                        finish();
                    }
                })
                .setNegativeButton("Exit", (d, w) -> finish())
                .show();
    }

    private void showFirstOpen() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(18), dp(22), dp(10));
        ImageView logo = new ImageView(this);
        logo.setImageResource(getResources().getIdentifier(
                "mdroid_logo", "drawable", getPackageName()));
        logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams logoLp = lp(dp(84), dp(84));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(logo, logoLp);
        TextView title = text("Mdroid AI", 24, theme.text, true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(12), 0, dp(4));
        box.addView(title);
        TextView sub = text("Neural AI coding agent", 15,
                theme.muted, false);
        sub.setGravity(Gravity.CENTER);
        box.addView(sub);
        TextView themeLabel = text("AI style", 14, theme.text, true);
        themeLabel.setPadding(0, dp(18), 0, dp(8));
        box.addView(themeLabel);
        for (int i = 0; i < Theme.STYLE_NAMES.length; i++) {
            final String style = Theme.STYLE_NAMES[i];
            Button b = new Button(this);
            b.setText(Theme.STYLE_LABELS[i]);
            b.setAllCaps(false);
            b.setTextColor(theme.text);
            UiFx.styleButton(b, false);
            b.setOnClickListener(v -> {
                Theme.prefs(this).edit()
                        .putString("theme", style).apply();
                Toast.makeText(this, "Style: " + b.getText(),
                        Toast.LENGTH_SHORT).show();
                recreate();
            });
            LinearLayout.LayoutParams blp = lp(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            blp.bottomMargin = dp(8);
            box.addView(b, blp);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this, dialogStyle())
                .setView(scroll)
                .setCancelable(false)
                .setPositiveButton("Start",
                        (d, w) -> showSetupAi())
                .show();
    }

    private EditText flowField(LinearLayout box, String label,
            String hint) {
        TextView l = text(label, 14, theme.text, true);
        l.setPadding(0, dp(14), 0, dp(6));
        box.addView(l);
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(theme.text);
        e.setHintTextColor(theme.muted);
        e.setBackground(card(theme.surface2, 10, theme.border));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.addView(e, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private void showSetupAi() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(14), dp(22), dp(6));
        box.addView(text("Empty. No provider names in the app. "
                + "Your provider, your key, stored only here.",
                13, theme.muted, false));
        EditText base = flowField(box, "Base URL", "https://...");
        EditText model = flowField(box, "Model", "model name");
        EditText key = flowField(box, "API Key", "your key");
        key.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this, dialogStyle())
                .setTitle("Setup AI")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("Save and continue", (d, w) -> {
                    saveProvider(base, model, key);
                    showUbuntuInstall();
                })
                .setNeutralButton("Test connection", (d, w) -> {
                    saveProvider(base, model, key);
                    Toast.makeText(this, "Saved. Send a chat "
                            + "message to test it.",
                            Toast.LENGTH_LONG).show();
                    showUbuntuInstall();
                })
                .setNegativeButton("Skip for now",
                        (d, w) -> showUbuntuInstall())
                .show();
    }

    private void saveProvider(EditText base, EditText model,
            EditText key) {
        prefs().edit()
                .putString("base_url",
                        base.getText().toString().trim())
                .putString("model",
                        model.getText().toString().trim())
                .putString("api_key",
                        key.getText().toString().trim())
                .apply();
        Providers.syncActive(prefs());
    }

    private void showUbuntuInstall() {
        if (RootfsInstaller.isInstalled(this)) {
            finishFirstOpen();
            return;
        }
        TextView msg = text("Installing Ubuntu inside the app...\n"
                + "Keep the app open. This happens once.",
                15, theme.text, false);
        msg.setPadding(dp(22), dp(18), dp(22), dp(18));
        AlertDialog dlg = new AlertDialog.Builder(this, dialogStyle())
                .setTitle("Ubuntu")
                .setView(msg)
                .setCancelable(false)
                .create();
        dlg.show();
        new Thread(() -> {
            String error = null;
            try {
                RootfsInstaller.install(this,
                        new RootfsInstaller.Progress() {
                            @Override public void onStatus(String m) { }
                            @Override public void onCopyProgress(
                                    long done, long total) {
                                runOnUiThread(() -> msg.setText(
                                        "Installing Ubuntu inside "
                                        + "the app...\n"
                                        + (total > 0
                                                ? (done * 100 / total)
                                                        + "%  "
                                                : "")
                                        + "Keep the app open."));
                            }
                        });
            } catch (Exception e) {
                error = String.valueOf(e.getMessage());
            }
            final String err = error;
            runOnUiThread(() -> {
                dlg.dismiss();
                if (err != null) {
                    Toast.makeText(this, "Ubuntu install failed: "
                            + err, Toast.LENGTH_LONG).show();
                }
                finishFirstOpen();
            });
        }).start();
    }

    private void finishFirstOpen() {
        prefs().edit().putBoolean("onboarded_v01", true).apply();
        Toast.makeText(this, "Ready. What shall we build today?",
                Toast.LENGTH_LONG).show();
    }
}
