package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings as its own full-screen sub-app (not a dialog): AI provider,
 * MCP servers, Local Web, Ubuntu, skills and about, in section cards
 * matching the AI Agents theme. Everything auto-saves when you leave.
 * The API key is stored only in this app's private storage.
 */
public class SettingsActivity extends Activity {

    private int BG = Color.parseColor("#03130C");
    private int SURFACE = Color.parseColor("#08241A");
    private int SURFACE2 = Color.parseColor("#0C3224");
    private int BORDER = Color.parseColor("#14664A");
    private int TEXT = Color.parseColor("#FFFFFF");
    private int MUTED = Color.parseColor("#9AD8BE");
    private int FAINT = Color.parseColor("#9AD8BE");
    private int ORANGE = Color.parseColor("#00C98A");
    private static final int SECONDARY = Color.parseColor("#5CFFC4");

    private EditText baseUrlField;
    private EditText modelField;
    private EditText apiKeyField;
    private EditText sttModelField;
    private EditText sttEndpointField;
    private TextView sttLocalStatus;
    private Button sttDownloadButton;
    private Button sttDeleteButton;
    private TextView agentVoiceChosen;
    private android.media.MediaPlayer lastRecPlayer;
    private LinearLayout providerRows;
    private final java.util.List<LinearLayout> sectionCards =
            new java.util.ArrayList<>();
    private final java.util.List<String[]> sectionMeta =
            new java.util.ArrayList<>();
    private LinearLayout settingsMenu;
    private int openSection = -1;
    private ScrollView mainScroll;
    private int menuScrollY = 0;
    private String currentGroup = null;
    private EditText mcpField;
    private EditText webUrlField;
    private EditText webCommandField;
    private Switch commandsSwitch;
    private Switch mcpSwitch;
    private Switch thinkingSwitch;
    private EditText temperatureField;
    private EditText retryField;
    private EditText requestTimeoutField;
    private EditText contextField;
    private EditText maxOutputField;
    private EditText commandTimeoutField;
    private EditText dailyLimitField;
    private EditText priceInField;
    private EditText priceOutField;
    private EditText[] customPromptFields = new EditText[2];
    private EditText imageModelField;
    private EditText imageSizeField;
    private boolean suppressThinkingToast;
    // Remote CLI section views (refreshed by a 1s poll while open)
    private TextView remoteStatusText;
    private TextView remoteAddressText;
    private TextView remoteRemainingText;
    private TextView remoteFingerprintText;
    private TextView remoteLogText;
    private ScrollView remoteLogScroll;
    private EditText remoteKeyField;
    private EditText remoteRelayField;
    private Button remoteStartButton;
    private Button remoteStopButton;
    private final java.util.List<Button> remoteAutoStopButtons =
            new java.util.ArrayList<>();
    private final android.os.Handler remotePollHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private String lastRemoteLogShown = null;
    private TextView providerStatus;
    private TextView testResult;
    private TextView ubuntuStatus;
    private boolean keyVisible = false;
    private TextView progressMessage;
    private boolean loaded = false;
    private boolean fetchingModels = false;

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

    private GradientDrawable gradient(int start, int end, int radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] { start, end });
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private SharedPreferences aiPrefs() {
        return getSharedPreferences("ai_agent", MODE_PRIVATE);
    }

    private SharedPreferences webPrefs() {
        return getSharedPreferences("local_web", MODE_PRIVATE);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        AgentPrefs.migrate(this);
        Theme theme = Theme.current(this);
        BG = theme.bg; SURFACE = theme.surface;
        SURFACE2 = theme.surface2; BORDER = theme.border;
        TEXT = theme.text; MUTED = theme.muted;
        FAINT = theme.faint; ORANGE = theme.accent;
        buildUi();
        loaded = true;
        refreshProviderStatus();
        refreshUbuntuStatus();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // Notification taps (e.g. Remote CLI) target a section;
        // honour it even when Settings is already open.
        String open = intent == null ? null
                : intent.getStringExtra("open_section");
        if ("Agent Tools".equals(open)) open = "MCP Servers";
        if ("Debug Log".equals(open)) open = "Error Log";
        if (open != null) {
            for (int i = 0; i < sectionMeta.size(); i++) {
                if (open.equals(sectionMeta.get(i)[1])) {
                    openSection(i);
                    break;
                }
            }
        }
        refreshRemoteCli();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (loaded) {
            refreshProviderStatus();
            refreshUbuntuStatus();
            startRemoteCliPoll();
        }
    }

    @Override
    protected void onPause() {
        remotePollHandler.removeCallbacksAndMessages(null);
        if (loaded) saveAll(false);
        super.onPause();
    }

    // ---- UI building blocks ----

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.3f);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout section(LinearLayout parent, String icon,
                                 String title, String subtitle) {
        LinearLayout cardLayout = new LinearLayout(this);
        cardLayout.setOrientation(LinearLayout.VERTICAL);
        cardLayout.setBackground(card(SURFACE, 20, BORDER));
        cardLayout.setPadding(dp(18), dp(16), dp(18), dp(18));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        cardLayout.setLayoutParams(lp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iconView = new ImageView(this);
        iconView.setImageBitmap(Icons.bitmap(
                Icons.nameFor(icon), dp(24), TEXT));
        iconView.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE);
        iconView.setPadding(dp(9), dp(9), dp(9), dp(9));
        iconView.setBackground(card(SURFACE2, 10, BORDER));
        head.addView(iconView, new LinearLayout.LayoutParams(
                dp(42), dp(42)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(text(title, 17, TEXT, true));
        titles.addView(text(subtitle, 12.5f, FAINT, false));
        head.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        cardLayout.addView(head);
        parent.addView(cardLayout);
        sectionCards.add(cardLayout);
        sectionMeta.add(new String[]{icon, title, subtitle});
        return cardLayout;
    }

    private EditText field(LinearLayout parent, String label, String hint,
                           String value, boolean password,
                           boolean multiline, boolean mono) {
        TextView l = text(label, 13, MUTED, true);
        l.setPadding(0, dp(16), 0, dp(6));
        parent.addView(l);
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(hint);
        e.setHintTextColor(FAINT);
        e.setTextColor(TEXT);
        e.setTextSize(14.5f);
        if (mono) e.setTypeface(Typeface.MONOSPACE);
        e.setBackground(card(SURFACE, 14, BORDER));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        if (password) {
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        } else if (multiline) {
            // Commands/URLs must never be autocorrected.
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setMinLines(2);
            e.setGravity(Gravity.TOP);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setSingleLine(true);
        }
        parent.addView(e, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private EditText numberField(LinearLayout parent,
                                 String label, String hint,
                                 String value, boolean decimal) {
        EditText e = field(parent, label, hint, value,
                false, false, false);
        e.setInputType(InputType.TYPE_CLASS_NUMBER
                | (decimal
                        ? InputType.TYPE_NUMBER_FLAG_DECIMAL
                        : 0));
        return e;
    }

    private int parseIntField(EditText e, int fallback,
                              int min, int max) {
        if (e == null) return fallback;
        try {
            int v = Integer.parseInt(
                    e.getText().toString().trim());
            return Math.max(min, Math.min(max, v));
        } catch (Exception ex) {
            return fallback;
        }
    }

    private Button pillButton(String label, boolean primary,
                              View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackground(primary ? gradient(ORANGE, SECONDARY, 10)
                : card(SURFACE2, 10, BORDER));
        b.setPadding(dp(18), dp(11), dp(18), dp(11));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setOnClickListener(onClick);
        return b;
    }

    private LinearLayout buttonRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        row.setLayoutParams(lp);
        parent.addView(row);
        return row;
    }

    private void addToRow(LinearLayout row, Button b, boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        if (!first) lp.leftMargin = dp(10);
        row.addView(b, lp);
    }

    private Switch switchRow(LinearLayout parent, String icon,
                             String title, String desc,
                             boolean checked) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(card(SURFACE2, 16, BORDER));
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(12);
        row.setLayoutParams(rlp);
        ImageView iconView = new ImageView(this);
        iconView.setImageBitmap(Icons.bitmap(
                Icons.nameFor(icon), dp(22), TEXT));
        iconView.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE);
        iconView.setPadding(dp(7), dp(7), dp(7), dp(7));
        iconView.setBackground(card(SURFACE, 999, BORDER));
        LinearLayout.LayoutParams ilp =
                new LinearLayout.LayoutParams(dp(36), dp(36));
        ilp.rightMargin = dp(12);
        row.addView(iconView, ilp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 15, TEXT, true));
        TextView d = text(desc, 12.5f, MUTED, false);
        d.setPadding(0, dp(3), dp(10), 0);
        texts.addView(d);
        row.addView(texts, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setContentDescription(title);
        row.addView(sw);
        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        parent.addView(row);
        return sw;
    }

    private TextView note(LinearLayout parent, String s) {
        TextView t = text(s, 12.5f, FAINT, false);
        t.setPadding(0, dp(12), 0, 0);
        parent.addView(t);
        return t;
    }

    private String fmtNum(long n) {
        return String.format(java.util.Locale.US, "%,d", n);
    }

    private void statCards(LinearLayout parent,
            String[][] stats) {
        for (int i = 0; i < stats.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, dp(10), 0, 0);
            for (int j = i; j < Math.min(i + 2,
                    stats.length); j++) {
                LinearLayout c = new LinearLayout(this);
                c.setOrientation(LinearLayout.VERTICAL);
                c.setBackground(card(
                        Color.parseColor("#041A12"), 18,
                        Color.parseColor("#14664A")));
                c.setPadding(dp(14), dp(12), dp(14),
                        dp(12));
                TextView label = text(stats[j][0], 11,
                        FAINT, true);
                label.setAllCaps(true);
                label.setLetterSpacing(0.08f);
                c.addView(label);
                TextView value = text(stats[j][1], 21,
                        Color.WHITE, true);
                value.setPadding(0, dp(3), 0, 0);
                c.addView(value);
                if (stats[j].length > 2) {
                    TextView sub = text(stats[j][2],
                            11.5f, FAINT, false);
                    sub.setPadding(0, dp(2), 0, 0);
                    c.addView(sub);
                }
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT, 1f);
                if (j > i) lp.leftMargin = dp(10);
                row.addView(c, lp);
            }
            parent.addView(row);
        }
    }

    private void progressBar(LinearLayout parent,
            float fraction, String caption) {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(card(
                Color.parseColor("#041A12"), 999,
                Color.parseColor("#14664A")));
        float f = Math.max(0f, Math.min(1f, fraction));
        View fill = new View(this);
        fill.setBackground(gradient(
                Color.parseColor("#00C98A"),
                Color.parseColor("#5CFFC4"), 999));
        track.addView(fill, new LinearLayout.LayoutParams(
                0, dp(10), Math.max(f, 0.001f)));
        View rest = new View(this);
        track.addView(rest, new LinearLayout.LayoutParams(
                0, dp(10), Math.max(1f - f, 0.001f)));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams
                                .MATCH_PARENT,
                        LinearLayout.LayoutParams
                                .WRAP_CONTENT);
        lp.topMargin = dp(12);
        parent.addView(track, lp);
        note(parent, caption);
    }

    // ---- Screen ----

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { Color.parseColor("#041A12"), BG });
        root.setBackground(bg);

        // Header
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(12), dp(12), dp(12), dp(4));
        Button back = new Button(this);
        back.setText("←");
        back.setTextSize(19);
        back.setAllCaps(false);
        back.setTextColor(Color.WHITE);
        back.setContentDescription("Back");
        back.setBackground(card(SURFACE2, 10, BORDER));
        back.setPadding(0, 0, 0, 0);
        back.setMinWidth(0);
        back.setMinimumWidth(0);
        back.setMinHeight(0);
        back.setMinimumHeight(0);
        back.setOnClickListener(v -> handleBack());
        bar.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, dp(8), 0);
        titles.addView(text("⚙  Settings", 21, TEXT, true));
        titles.addView(text("Saved automatically when you leave",
                12.5f, FAINT, false));
        bar.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(pillButton("Save", true, v -> {
            saveAll(true);
        }));
        root.addView(bar);

        ScrollView scroll = new ScrollView(this);
        mainScroll = scroll;
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(4), dp(16), dp(28));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        SharedPreferences ai = aiPrefs();
        SharedPreferences web = webPrefs();

        // AI Provider
        LinearLayout provider = section(content, "🤖", "AI Provider",
                "Your own AI provider API");
        providerStatus = text("", 13, MUTED, true);
        providerStatus.setPadding(0, dp(14), 0, 0);
        provider.addView(providerStatus);
        note(provider, "You can save several providers and switch "
                + "anytime. Tap one to use it; the fields below "
                + "edit the active provider.");
        providerRows = new LinearLayout(this);
        providerRows.setOrientation(LinearLayout.VERTICAL);
        provider.addView(providerRows);
        rebuildProviderRows();
        LinearLayout addProviderRow = buttonRow(provider);
        addToRow(addProviderRow, pillButton("Add provider",
                false, v -> showAddProviderDialog()), true);
        baseUrlField = field(provider, "Provider base URL",
                "",
                ai.getString("base_url", ""),
                false, false, false);
        modelField = field(provider, "Model", "",
                ai.getString("model", ""),
                false, false, false);
        apiKeyField = field(provider, "API key",
                "Stored only in this app, never shared",
                ai.getString("api_key", ""), true, false, false);
        LinearLayout providerButtons = buttonRow(provider);
        addToRow(providerButtons, pillButton("Test connection", true,
                v -> testConnection()), true);
        addToRow(providerButtons, pillButton("Show key", false, v -> {
            keyVisible = !keyVisible;
            apiKeyField.setInputType(InputType.TYPE_CLASS_TEXT
                    | (keyVisible
                            ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                            : InputType.TYPE_TEXT_VARIATION_PASSWORD));
            apiKeyField.setSelection(apiKeyField.getText().length());
            ((Button) v).setText(keyVisible ? "🙈 Hide key" : "👁 Show key");
        }), false);
        thinkingSwitch = switchRow(provider, "🧠",
                "Thinking mode",
                "Ask the model to reason before answering "
                        + "(reasoning_effort). Only works if "
                        + "your provider/model supports it.",
                ai.getBoolean("thinking_enabled", false));
        thinkingSwitch.setOnCheckedChangeListener((v, on) -> {
            aiPrefs().edit().putBoolean("thinking_enabled", on)
                    .apply();
            Providers.syncActive(aiPrefs());
            if (suppressThinkingToast) return;
            Toast.makeText(this, "🧠 Thinking "
                    + (on ? "ON" : "OFF"),
                    Toast.LENGTH_SHORT).show();
        });
        note(provider, "Thinking level:");
        LinearLayout levelRow = buttonRow(provider);
        String[] levels = {"low", "medium", "high", "xhigh"};
        String currentLevel = ai.getString("thinking_level",
                "medium");
        for (String lv : levels) {
            addToRow(levelRow, pillButton(
                    (lv.equals(currentLevel) ? "✓ " : "") + lv,
                    lv.equals(currentLevel), v -> {
                        aiPrefs().edit()
                                .putString("thinking_level", lv)
                                .putBoolean("thinking_enabled",
                                        true)
                                .apply();
                        Providers.syncActive(aiPrefs());
                        thinkingSwitch.setChecked(true);
                        Toast.makeText(this,
                                "🧠 Thinking level: " + lv,
                                Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(this,
                                SettingsActivity.class);
                        i.putExtra("open_section",
                                "AI Provider");
                        startActivity(i);
                        finish();
                    }), lv.equals("low"));
        }
        float curTemp = ai.getFloat("temperature", -1f);
        temperatureField = numberField(provider,
                "Temperature (0.0-2.0, blank = provider default)",
                "e.g. 0.7",
                curTemp < 0 ? "" : String.valueOf(curTemp),
                true);
        note(provider, "Lower = precise and repeatable, "
                + "higher = creative. Saved per provider.");
        retryField = numberField(provider,
                "Auto-retry attempts (provider busy / 5xx)",
                "5", String.valueOf(ai.getInt("retry_count", 5)),
                false);
        requestTimeoutField = numberField(provider,
                "Request timeout (seconds)",
                "180", String.valueOf(ai.getInt(
                        "request_timeout", 180)), false);
        LinearLayout fetchRow = buttonRow(provider);
        addToRow(fetchRow, pillButton("Fetch AI models", false,
                v -> fetchModels()), true);
        testResult = note(provider, "");
        testResult.setVisibility(View.GONE);
        note(provider, "The key never leaves this phone except to your "
                + "provider when the agent chats. Nobody else can see it.");

        // Token Usage
        LinearLayout tokens = section(content, "📊",
                "Token Usage",
                "Usage, context length and max output");
        boolean reported = ai.getBoolean(
                "token_usage_reported", false);
        long reqs = ai.getLong("token_requests", 0);
        if (reqs == 0) {
            note(tokens, "No token usage recorded yet. Send a "
                    + "message in Mdroid AI and, if your "
                    + "provider reports usage, it appears here.");
        } else {
            statCards(tokens, new String[][] {
                { "Total tokens",
                  fmtNum(ai.getLong("token_total_all", 0)),
                  fmtNum(reqs) + " requests" },
                { "Last request",
                  fmtNum(ai.getLong("token_last_total", 0)),
                  fmtNum(ai.getLong("token_last_prompt", 0))
                  + " in · " + fmtNum(ai.getLong(
                          "token_last_completion", 0))
                  + " out" },
                { "Prompt (input)",
                  fmtNum(ai.getLong(
                          "token_total_prompt", 0)),
                  "all requests" },
                { "Completion (output)",
                  fmtNum(ai.getLong(
                          "token_total_completion", 0)),
                  "all requests" },
            });
        }
        if (!reported && reqs > 0) {
            note(tokens, "Your provider did not report usage "
                    + "on the last request, so these numbers "
                    + "may be incomplete (estimate only).");
        }
        LinearLayout resetRow = buttonRow(tokens);
        addToRow(resetRow, pillButton("Reset token counters",
                false, v -> {
                    aiPrefs().edit()
                            .putLong("token_last_prompt", 0)
                            .putLong("token_last_completion", 0)
                            .putLong("token_last_total", 0)
                            .putLong("token_total_prompt", 0)
                            .putLong("token_total_completion", 0)
                            .putLong("token_total_all", 0)
                            .putLong("token_requests", 0)
                            .putLong("token_daily_total", 0)
                            .putString("token_daily_date", "")
                            .apply();
                    Toast.makeText(this,
                            "Token counters reset",
                            Toast.LENGTH_SHORT).show();
                    Intent i = new Intent(this,
                            SettingsActivity.class);
                    i.putExtra("open_section", "Token Usage");
                    startActivity(i);
                    finish();
                }), true);
        contextField = numberField(tokens,
                "Context length (history messages to send)",
                "80", String.valueOf(ai.getInt(
                        "context_messages", 80)), false);
        note(tokens, "Only the newest this many chat messages "
                + "are sent each request (the system prompt is "
                + "always kept). Lower = cheaper and faster, "
                + "higher = longer memory.");
        maxOutputField = numberField(tokens,
                "Max output tokens (0 = provider default)",
                "0", String.valueOf(ai.getInt(
                        "max_output_tokens", 0)), false);
        dailyLimitField = numberField(tokens,
                "Daily token limit (0 = off)",
                "0", String.valueOf(ai.getLong(
                        "daily_token_limit", 0)), false);
        String todayStr = new java.text.SimpleDateFormat(
                "yyyy-MM-dd", java.util.Locale.US)
                .format(new java.util.Date());
        long todayTokens = todayStr.equals(ai.getString(
                "token_daily_date", ""))
                ? ai.getLong("token_daily_total", 0) : 0;
        long dailyLimit = ai.getLong(
                "daily_token_limit", 0);
        if (dailyLimit > 0) {
            float frac = todayTokens
                    / (float) dailyLimit;
            progressBar(tokens, frac,
                    "Today: " + fmtNum(todayTokens)
                    + " of " + fmtNum(dailyLimit)
                    + " tokens (" + Math.round(frac * 100)
                    + "%). Warning at 80%, blocked at 100%.");
        } else {
            note(tokens, "Today: " + fmtNum(todayTokens)
                    + " tokens. Set a daily limit above "
                    + "to get a warning at 80% and block "
                    + "sends at 100%.");
        }
        priceInField = numberField(tokens,
                "Price per 100K input tokens (USD)",
                "0", String.valueOf(ai.getFloat(
                        "price_input_per_100k", 0f)), true);
        priceOutField = numberField(tokens,
                "Price per 100K output tokens (USD)",
                "0", String.valueOf(ai.getFloat(
                        "price_output_per_100k", 0f)), true);
        double estCost = ai.getLong("token_total_prompt", 0)
                / 100_000.0
                * ai.getFloat("price_input_per_100k", 0f)
                + ai.getLong("token_total_completion", 0)
                / 100_000.0
                * ai.getFloat("price_output_per_100k", 0f);
        statCards(tokens, new String[][] {
            { "Estimated cost",
              "$" + String.format(java.util.Locale.US,
                      "%.4f", estCost),
              "from your prices above" },
            { "Avg per request",
              reqs > 0 ? fmtNum(ai.getLong(
                      "token_total_all", 0) / reqs) : "0",
              "tokens" },
        });

        // Chat & agent customisation
        LinearLayout chatSec = section(content, "💬", "Chat",
                "Font size and custom agent instructions");
        note(chatSec, "Chat font size:");
        LinearLayout fontRow = buttonRow(chatSec);
        String curFont = ai.getString("chat_font_size",
                "medium");
        for (String fs : new String[] {
                "small", "medium", "large" }) {
            addToRow(fontRow, pillButton(
                    (fs.equals(curFont) ? "✓ " : "") + fs,
                    fs.equals(curFont), v -> {
                        aiPrefs().edit().putString(
                                "chat_font_size", fs).apply();
                        Toast.makeText(this,
                                "Chat font size: " + fs,
                                Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(this,
                                SettingsActivity.class);
                        i.putExtra("open_section", "Chat");
                        startActivity(i);
                        finish();
                    }), fs.equals("small"));
        }
        note(chatSec, "Bubble density:");
        LinearLayout densityRow = buttonRow(chatSec);
        String curDensity = ai.getString("bubble_density",
                "comfortable");
        for (String dn : new String[] {
                "comfortable", "compact" }) {
            addToRow(densityRow, pillButton(
                    (dn.equals(curDensity) ? "✓ " : "") + dn,
                    dn.equals(curDensity), v -> {
                        aiPrefs().edit().putString(
                                "bubble_density", dn).apply();
                        Toast.makeText(this,
                                "Bubble density: " + dn,
                                Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(this,
                                SettingsActivity.class);
                        i.putExtra("open_section", "Chat");
                        startActivity(i);
                        finish();
                    }), dn.equals("comfortable"));
        }
        note(chatSec, "Agent avatar faces (tap to change):");
        String[] defaultFaces = { "🐧", "💬" };
        String[] faceNames = { "Agent", "General Chat" };
        for (int i = 0; i < 2; i++) {
            final int agentIdx = i;
            String face = ai.getString("avatar_face_" + i,
                    defaultFaces[i]);
            LinearLayout faceRow = buttonRow(chatSec);
            addToRow(faceRow, pillButton(face + "  "
                    + faceNames[i] + " avatar", false,
                    v -> showAvatarPicker(agentIdx,
                            faceNames[agentIdx])), true);
        }
        Switch voiceAuto = switchRow(chatSec, "🎤",
                "Voice auto-send",
                "After transcription, send the message "
                        + "automatically",
                ai.getBoolean("voice_auto_send", false));
        voiceAuto.setOnCheckedChangeListener((v, on) ->
                aiPrefs().edit().putBoolean(
                        "voice_auto_send", on).apply());
        Switch ttsSwitch = switchRow(chatSec, "🔊",
                "Text-to-speech replies",
                "Read assistant replies aloud; speak/stop "
                        + "from the chat menu",
                ai.getBoolean("tts_enabled", false));
        ttsSwitch.setOnCheckedChangeListener((v, on) ->
                aiPrefs().edit().putBoolean(
                        "tts_enabled", on).apply());
        imageModelField = field(chatSec, "Image model",
                "",
                ai.getString("image_model", ""),
                false, false, false);
        imageSizeField = field(chatSec, "Image size",
                "1024x1024",
                ai.getString("image_size", "1024x1024"),
                false, false, false);
        note(chatSec, "Generate with /image <prompt> in AI "
                + "Agents. Uses your provider "
                + "/images/generations endpoint; saved to "
                + "/root/output/.");
        LinearLayout exportRow = buttonRow(chatSec);
        addToRow(exportRow, pillButton("Export chats",
                false, v -> exportChats()), true);
        addToRow(exportRow, pillButton("Import chats",
                false, v -> pickImportChats()), false);
        note(chatSec, "Export saves all chats as JSON in "
                + "Downloads. Import restores chats from such "
                + "a file (existing chats with the same id are "
                + "replaced).");
        note(chatSec, "Custom agents (select in Mdroid AI "
                + "menu -> Custom agents):");
        JSONArray customArr = customAgentsList();
        if (customArr.length() == 0) {
            note(chatSec, "No custom agents yet.");
        }
        for (int i = 0; i < customArr.length(); i++) {
            JSONObject ca = customArr.optJSONObject(i);
            if (ca == null) continue;
            final String caName = ca.optString("name");
            LinearLayout caRow = buttonRow(chatSec);
            addToRow(caRow, pillButton(
                    ca.optString("face", "🤖") + "  "
                            + caName + " — delete",
                    false, v -> {
                        JSONArray arr = customAgentsList();
                        JSONArray kept = new JSONArray();
                        for (int j = 0; j < arr.length();
                                j++) {
                            JSONObject o =
                                    arr.optJSONObject(j);
                            if (o != null && !caName.equals(
                                    o.optString("name"))) {
                                kept.put(o);
                            }
                        }
                        aiPrefs().edit().putString(
                                "custom_agents",
                                kept.toString()).apply();
                        Toast.makeText(this,
                                "Custom agent deleted: "
                                        + caName,
                                Toast.LENGTH_SHORT).show();
                        reopenSection("Chat");
                    }), true);
        }
        LinearLayout caAddRow = buttonRow(chatSec);
        addToRow(caAddRow, pillButton("Create custom agent",
                true, v -> showCreateCustomAgent()), true);
        String[] agentNames = { "Agent", "General Chat" };
        for (int i = 0; i < 2; i++) {
            customPromptFields[i] = field(chatSec,
                    "Custom instructions — " + agentNames[i],
                    "Extra instructions appended to this "
                            + "agent's system prompt",
                    ai.getString("custom_prompt_" + i, ""),
                    false, true, false);
        }
        note(chatSec, "Leave blank for the built-in "
                + "instructions only.");

        // Speech-to-Text (voice input): Local model
        // (offline Whisper Base, no provider API) or
        // Provider API.
        LinearLayout stt = section(content, "🎙", "Speech-to-Text",
                "Voice input transcription");
        note(stt, "Mode:");
        LinearLayout sttModeRow = buttonRow(stt);
        String curSttMode = LocalVoice.mode(this);
        addToRow(sttModeRow, pillButton(
                ("phone".equals(curSttMode) ? "\u2713 " : "")
                        + "Phone speech",
                "phone".equals(curSttMode), v -> {
                    LocalVoice.setMode(this, "phone");
                    reopenSection("Speech-to-Text");
                }), true);
        addToRow(sttModeRow, pillButton(
                ("local".equals(curSttMode) ? "\u2713 " : "")
                        + "Local model",
                "local".equals(curSttMode), v -> {
                    LocalVoice.setMode(this, "local");
                    reopenSection("Speech-to-Text");
                }), false);
        addToRow(sttModeRow, pillButton(
                ("provider".equals(curSttMode)
                        ? "\u2713 " : "")
                        + "Provider API",
                "provider".equals(curSttMode), v -> {
                    LocalVoice.setMode(this, "provider");
                    reopenSection("Speech-to-Text");
                }), false);
        note(stt, "Phone speech: uses your phone speech "
                + "recognition. Fast and accurate, no "
                + "download, no provider credit. Some "
                + "phones need internet for it.");
        note(stt, "Local model: " + LocalVoice.MODEL_NAME
                + " runs inside Mdroid AI. Download once "
                + "(about 57 MB), then the mic transcribes "
                + "offline in supported languages. No provider "
                + "API, no API key, no credit, audio never "
                + "leaves this phone. The model is not "
                + "bundled in the APK.");
        sttLocalStatus = note(stt, "");
        LinearLayout sttLocalRow = buttonRow(stt);
        sttDownloadButton = pillButton("Download", true,
                v -> downloadLocalVoice());
        addToRow(sttLocalRow, sttDownloadButton, true);
        sttDeleteButton = pillButton("Delete model", false,
                v -> {
                    if (LocalVoice.deleteModel(this)) {
                        Toast.makeText(this,
                                "Local voice model deleted",
                                Toast.LENGTH_SHORT).show();
                    }
                    refreshLocalVoiceUi();
                });
        addToRow(sttLocalRow, sttDeleteButton, false);
        LinearLayout sttTestRow = buttonRow(stt);
        addToRow(sttTestRow, pillButton("Test microphone",
                false, v -> testMicrophone()), true);
        addToRow(sttTestRow, pillButton("Test engine",
                false, v -> testLocalEngine()), false);
        LinearLayout sttLastRow = buttonRow(stt);
        addToRow(sttLastRow, pillButton(
                "Play last recording", false,
                v -> playLastRecording()), true);
        addToRow(sttLastRow, pillButton(
                "Share last recording", false,
                v -> shareLastRecording()), false);
        note(stt, "The last local recording is kept so "
                + "you can hear what the mic captured if "
                + "transcription fails.");
        note(stt, "Language:");
        LinearLayout sttLangRow = buttonRow(stt);
        String curLang = LocalVoice.language(this);
        boolean otherLang = !"auto".equals(curLang)
                && !"en".equals(curLang);
        String[][] langs = {{"auto", "Auto"},
                {"en", "English"}};
        boolean firstLang = true;
        for (String[] lang : langs) {
            final String code = lang[0];
            addToRow(sttLangRow, pillButton(
                    (code.equals(curLang) ? "\u2713 " : "")
                            + lang[1],
                    code.equals(curLang), v -> {
                        LocalVoice.setLanguage(this, code);
                        reopenSection("Speech-to-Text");
                    }), firstLang);
            firstLang = false;
        }
        addToRow(sttLangRow, pillButton(
                (otherLang ? "\u2713 " : "")
                        + (otherLang
                                ? LocalVoice.languageLabel(
                                        curLang)
                                : "More languages"),
                otherLang, v -> {
                    String[] names = new String[
                            LocalVoice.LANGUAGES.length];
                    for (int i = 0;
                            i < LocalVoice.LANGUAGES.length;
                            i++) {
                        names[i] = LocalVoice.LANGUAGES[i][1];
                    }
                    new AlertDialog.Builder(this,
                            getResources().getIdentifier(
                                    "MdroidDialog", "style",
                                    getPackageName()))
                            .setTitle("Language")
                            .setItems(names, (d, which) -> {
                                LocalVoice.setLanguage(this,
                                        LocalVoice.LANGUAGES[
                                                which][0]);
                                reopenSection(
                                        "Speech-to-Text");
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                }), false);
        note(stt, "The chosen mode is used by the mic in "
                + "the unified chat and in Phone Agent.");
        refreshLocalVoiceUi();
        note(stt, "Provider API mode:");
        sttModelField = field(stt, "Transcription model",
                "",
                ai.getString("stt_model", ""),
                false, false, false);
        sttEndpointField = field(stt, "Transcription endpoint",
                "/audio/transcriptions",
                ai.getString("stt_endpoint",
                        "/audio/transcriptions"),
                false, false, false);
        LinearLayout sttSyncRow = buttonRow(stt);
        addToRow(sttSyncRow, pillButton(
                "Sync from provider", true,
                v -> syncSttModels()), true);
        note(stt, "Sync reads your provider model list "
                + "(the same cache as the model picker) and "
                + "offers transcription / audio models. "
                + "If the cache is empty it fetches /models "
                + "once.");
        note(stt, "Used when you tap 🎤 and record. The app sends "
                + "the audio to your provider base URL + this "
                + "endpoint, with this model. If you get HTTP 404, "
                + "your provider does not offer transcription at "
                + "that address/model — check their docs for the "
                + "the right transcription model name from your provider, or paste "
                + "a full endpoint URL here. If they have none, "
                + "the recording is attached and your agent can "
                + "transcribe it inside Ubuntu instead.");

        // Agent Voice (v0.9): one pinned male/female
        // phone TTS voice for Full Agent + Phone Agent.
        LinearLayout avoice = section(content, "mic",
                "Agent Voice",
                "How the agent speaks");
        note(avoice, "Voice:");
        LinearLayout avGenderRow = buttonRow(avoice);
        String curGender = AgentVoice.gender(this);
        addToRow(avGenderRow, pillButton(
                ("male".equals(curGender) ? "\u2713 " : "")
                        + "Male",
                "male".equals(curGender), v -> {
                    AgentVoice.setGender(this, "male");
                    reopenSection("Agent Voice");
                }), true);
        addToRow(avGenderRow, pillButton(
                ("female".equals(curGender) ? "\u2713 " : "")
                        + "Female",
                "female".equals(curGender), v -> {
                    AgentVoice.setGender(this, "female");
                    reopenSection("Agent Voice");
                }), false);
        final TextView pitchLabel = note(avoice, "");
        SeekBar pitchBar = new SeekBar(this);
        pitchBar.setMax(100);
        pitchBar.setProgress(Math.round(
                (AgentVoice.pitch(this) - 0.5f) * 100));
        pitchLabel.setText("Voice pitch: "
                + String.format(java.util.Locale.US,
                        "%.2f", AgentVoice.pitch(this))
                + " (lower sounds more male)");
        pitchBar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(
                    SeekBar bar, int progress,
                    boolean fromUser) {
                float pitch = 0.5f + progress / 100f;
                AgentVoice.setPitch(
                        SettingsActivity.this, pitch);
                pitchLabel.setText("Voice pitch: "
                        + String.format(
                                java.util.Locale.US,
                                "%.2f", pitch)
                        + " (lower sounds more male)");
            }
            @Override public void onStartTrackingTouch(
                    SeekBar bar) { }
            @Override public void onStopTrackingTouch(
                    SeekBar bar) { }
        });
        avoice.addView(pitchBar);
        final TextView speedLabel = note(avoice, "");
        SeekBar speedBar = new SeekBar(this);
        speedBar.setMax(80);
        speedBar.setProgress(Math.round(
                (AgentVoice.speed(this) - 0.6f) * 100));
        speedLabel.setText("Speaking speed: "
                + String.format(java.util.Locale.US,
                        "%.2f", AgentVoice.speed(this))
                + " (slower is clearer)");
        speedBar.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(
                    SeekBar bar, int progress,
                    boolean fromUser) {
                float speed = 0.6f + progress / 100f;
                AgentVoice.setSpeed(
                        SettingsActivity.this, speed);
                speedLabel.setText("Speaking speed: "
                        + String.format(
                                java.util.Locale.US,
                                "%.2f", speed)
                        + " (slower is clearer)");
            }
            @Override public void onStartTrackingTouch(
                    SeekBar bar) { }
            @Override public void onStopTrackingTouch(
                    SeekBar bar) { }
        });
        avoice.addView(speedBar);
        String chosen = AgentVoice.chosenVoiceName(this);
        agentVoiceChosen = note(avoice, chosen.isEmpty()
                ? "Chosen voice: not picked yet. Tap Test "
                        + "voice and Mdroid pins one voice "
                        + "for every agent line."
                : "Chosen voice: " + chosen
                        + ". This one voice is pinned for "
                        + "every language, so it "
                        + "never switches.");
        LinearLayout avTestRow = buttonRow(avoice);
        addToRow(avTestRow, pillButton("Test voice", true,
                v -> testAgentVoice()), true);
        note(avoice, "Uses your phone text-to-speech. "
                + "No provider, no credit. If speech "
                + "sounds accented, install voice data "
                + "for your language in Android "
                + "Settings, Accessibility, "
                + "Text-to-speech output, gear next to "
                + "the engine, Install voice data.");

        // Agent Control: agent mode + homes for the old
        // right-panel controls (one Settings only).
        LinearLayout agentCtl = section(content, "bot",
                "Agent Control",
                "Agent mode, permissions, workspace");
        note(agentCtl, "Agent mode:");
        LinearLayout modeRow = buttonRow(agentCtl);
        String curMode = ai.getString("agent_mode", "auto");
        String[][] modes = {
                { "auto", "Auto" }, { "manual", "Manual" },
                { "plan", "Plan" } };
        for (String[] md : modes) {
            addToRow(modeRow, pillButton(
                    (md[0].equals(curMode) ? "\u2713 " : "")
                            + md[1],
                    md[0].equals(curMode), v -> {
                        aiPrefs().edit()
                                .putString("agent_mode", md[0])
                                .apply();
                        if ("manual".equals(md[0])) {
                            aiPrefs().edit().putString(
                                    "approval_mode", "ask")
                                    .apply();
                        }
                        reopenSection("Agent Control");
                    }), "auto".equals(md[0]));
        }
        note(agentCtl, "Auto: the agent runs tool tasks, "
                + "approval follows Permissions. Manual: "
                + "ask before every command and file "
                + "change. Plan: chat and plan only, no "
                + "commands run.");
        note(agentCtl, "Permissions (approval mode) and "
                + "temperature live with their other "
                + "settings:");
        LinearLayout ctlRow1 = buttonRow(agentCtl);
        addToRow(ctlRow1, pillButton("Permissions", false,
                v -> openSectionByTitle("MCP Servers")), true);
        addToRow(ctlRow1, pillButton("Temperature", false,
                v -> openSectionByTitle("AI Provider")),
                false);
        LinearLayout ctlRow2 = buttonRow(agentCtl);
        addToRow(ctlRow2, pillButton("Tasks", false,
                v -> openSectionByTitle("Scheduled Tasks")),
                true);
        addToRow(ctlRow2, pillButton("Workspace", false,
                v -> {
                    Intent i = new Intent(this,
                            TerminalActivity.class);
                    i.putExtra("mode", "ubuntu");
                    startActivity(i);
                }), false);
        note(agentCtl, "Workspace is Ubuntu /root. "
                + "Live activity: "
                + ai.getString("agent_last_activity",
                        "Idle"));
        LinearLayout ctlRow3 = buttonRow(agentCtl);
        addToRow(ctlRow3, pillButton("Advanced", false,
                v -> openSectionByTitle("AI Provider")), true);

        // MCP Servers: merged Agent Tools + MCP Servers sub-app
        LinearLayout tools = section(content, "🔌", "MCP Servers",
                "Commands, approval and MCP tool servers");
        commandsSwitch = switchRow(tools, "⌨", "Commands",
                "Agent can run Ubuntu commands "
                        + "(asks your approval first)",
                ai.getBoolean("tools_enabled", true));
        mcpSwitch = switchRow(tools, "🔌", "MCP servers",
                "Agent can use MCP tool servers "
                        + "(asks your approval first)",
                ai.getBoolean("mcp_enabled", false));
        note(tools, "Quick switch without leaving chat: "
                + "/tools on|off and /mcp on|off.");
        note(tools, "Approval mode:");
        LinearLayout approvalRow = buttonRow(tools);
        String curApproval = ai.getString("approval_mode",
                "ask");
        String[][] approvalModes = {
                { "ask", "Ask always" },
                { "auto-safe", "Auto-safe" },
                { "approve-all", "Approve all" } };
        for (String[] am : approvalModes) {
            addToRow(approvalRow, pillButton(
                    (am[0].equals(curApproval) ? "✓ " : "")
                            + am[1],
                    am[0].equals(curApproval), v -> {
                        aiPrefs().edit().putString(
                                "approval_mode", am[0])
                                .apply();
                        Toast.makeText(this,
                                "Approval mode: " + am[1],
                                Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(this,
                                SettingsActivity.class);
                        i.putExtra("open_section",
                                "MCP Servers");
                        startActivity(i);
                        finish();
                    }), am[0].equals("ask"));
        }
        note(tools, "Auto-safe auto-approves read-only "
                + "commands (ls, cat, echo, df, ps, grep, "
                + "--version and similar, no chaining or "
                + "redirection). MCP tools still ask. "
                + "Approve all never asks — use with care.");
        commandTimeoutField = numberField(tools,
                "Command timeout (seconds)",
                "600", String.valueOf(ai.getInt(
                        "command_timeout", 600)), false);
        note(tools, "Your tools (MCP servers). Add more manually "
                + "below, or just ask your agent: \"Add the ___ "
                + "MCP server\" and it installs + registers it "
                + "itself.");
        addToolRows(tools);
        LinearLayout toolButtons = buttonRow(tools);
        addToRow(toolButtons, pillButton("Add tool manually",
                true, v -> showAddToolDialog()), true);
        LinearLayout setupRow = buttonRow(tools);
        addToRow(setupRow, pillButton("Set up starter tools",
                false, v -> setupStarterTools()), true);
        LinearLayout mcpLinkRow = buttonRow(tools);
        addToRow(mcpLinkRow, pillButton(
                "Install MCP server from link", true,
                v -> showMcpLinkDialog()), true);
        addToRow(mcpLinkRow, pillButton(
                "Check MCP updates", false,
                v -> checkMcpUpdates()), false);
        note(tools, "Install from link downloads a GitHub repo "
                + "or direct link with progress, extracts into "
                + "Ubuntu /root/mcp-servers/, detects Node or "
                + "Python servers, registers them and turns MCP "
                + "on. If it cannot detect how to run it, your "
                + "agent gets an install request to finish.");
        note(tools, "New here? Starter tools = filesystem + memory "
                + "+ fetch (web pages) + time. The button asks your "
                + "agent to install and register them in Ubuntu — "
                + "you just approve its commands.");

        // Advanced: raw fallback config (same merged section)
        final LinearLayout mcp = new LinearLayout(this);
        mcp.setOrientation(LinearLayout.VERTICAL);
        mcp.setVisibility(View.GONE);
        LinearLayout advRow = buttonRow(tools);
        addToRow(advRow, pillButton(
                "Advanced: raw server list", false, v -> {
                    mcp.setVisibility(mcp.getVisibility()
                            == View.VISIBLE
                            ? View.GONE : View.VISIBLE);
                }), true);
        tools.addView(mcp);
        mcpField = field(mcp, "Fallback servers, one per line: name = command",
                "filesystem = npx -y @modelcontextprotocol/server-filesystem /root",
                ai.getString("mcp_command",
                        "filesystem = mcp-server-filesystem /root\n"
                        + "memory = mcp-server-memory\n"
                        + "fetch = uvx mcp-server-fetch\n"
                        + "time = uvx mcp-server-time"),
                false, true, true);
        String mcpFile = readGuestFile("root/.mcp-servers.txt");
        if (mcpFile != null && !mcpFile.trim().isEmpty()) {
            note(mcp, "✓ /root/.mcp-servers.txt exists in Ubuntu, so it "
                    + "is used instead of the list above — your agent "
                    + "manages it itself:");
            TextView fileView = text(mcpFile.trim(), 12.5f,
                    Color.parseColor("#8FE3A0"), false);
            fileView.setTypeface(Typeface.MONOSPACE);
            fileView.setTextIsSelectable(true);
            fileView.setBackground(card(
                    Color.parseColor("#0E2016"), 14,
                    Color.parseColor("#1F4D33")));
            fileView.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams flp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            flp.topMargin = dp(10);
            mcp.addView(fileView, flp);
        } else {
            note(mcp, "Tip: your agent can add servers itself by "
                    + "writing /root/.mcp-servers.txt in Ubuntu. "
                    + "That file then replaces this list.");
        }

        // Local Web
        LinearLayout localWeb = section(content, "🌐", "Local Web",
                "Web tools running inside Ubuntu");
        webUrlField = field(localWeb, "URL to open",
                "http://127.0.0.1:8080",
                web.getString("url", "http://127.0.0.1:8080"),
                false, false, false);
        webCommandField = field(localWeb,
                "Server command (runs in Ubuntu)",
                "mkdir -p /root/output && cd /root/output && python3 -m http.server 8080 --bind 127.0.0.1",
                web.getString("command", "mkdir -p /root/output && cd /root/output && python3 -m http.server 8080 --bind 127.0.0.1"),
                false, true, true);
        LinearLayout webButtons = buttonRow(localWeb);
        addToRow(webButtons, pillButton("Open Local Web", true, v -> {
            saveAll(false);
            startActivity(new Intent(this, LocalWebActivity.class));
        }), true);
        addToRow(webButtons, pillButton("Python output", false, v -> {
            webUrlField.setText("http://127.0.0.1:8080");
            webCommandField.setText("mkdir -p /root/output"
                    + " && cd /root/output && python3"
                    + " -m http.server 8080"
                    + " --bind 127.0.0.1");
            saveAll(false);
            Toast.makeText(this, "Python preset set",
                    Toast.LENGTH_SHORT).show();
        }), false);
        LinearLayout webButtons2 = buttonRow(localWeb);
        addToRow(webButtons2, pillButton("Python home", false, v -> {
            webUrlField.setText("http://127.0.0.1:8080");
            webCommandField.setText("cd /root && python3"
                    + " -m http.server 8080"
                    + " --bind 127.0.0.1");
            saveAll(false);
            Toast.makeText(this, "Python home preset set",
                    Toast.LENGTH_SHORT).show();
        }), true);
        note(localWeb, "127.0.0.1 means this phone. The server runs "
                + "only while this app is alive.");

        // Skills
        LinearLayout skills = section(content, "📚", "Agent Skills",
                "Instruction plugins in /root/skills");
        List<String> skillNames = scanSkillNames();
        if (skillNames.isEmpty()) {
            note(skills, "No skills installed yet. Ask your agent to "
                    + "install or create one — it stores them in "
                    + "/root/skills/<name>/SKILL.md.");
        } else {
            java.util.Set<String> disabled = new java.util.HashSet<>(
                    ai.getStringSet("disabled_skills",
                            new java.util.HashSet<>()));
            for (String name : skillNames) {
                Switch sw = switchRow(skills, "📚", name,
                        "/root/skills/" + name
                                + " — off = agent cannot use it",
                        !disabled.contains(name));
                sw.setOnCheckedChangeListener((v, on) -> {
                    java.util.Set<String> d =
                            new java.util.HashSet<>(aiPrefs()
                                    .getStringSet("disabled_skills",
                                            new java.util
                                                    .HashSet<>()));
                    if (on) d.remove(name); else d.add(name);
                    aiPrefs().edit()
                            .putStringSet("disabled_skills", d)
                            .apply();
                    Toast.makeText(this, "📚 " + name + ": "
                            + (on ? "ON" : "OFF"),
                            Toast.LENGTH_SHORT).show();
                });
                LinearLayout delRow = buttonRow(skills);
                addToRow(delRow, pillButton(
                        "🗑 Uninstall " + name, false,
                        v -> confirmUninstallSkill(name)), true);
                LinearLayout updRow = buttonRow(skills);
                addToRow(updRow, pillButton(
                        "Check updates: " + name, false,
                        v -> checkSkillUpdate(name)), true);
            }
            note(skills, "Use one with /skill <name> <task> in "
                    + "AI Agents, or just ask normally — the agent "
                    + "picks matching ON skills itself. OFF skills "
                    + "stay installed, the agent just cannot use "
                    + "them.");
        }

        LinearLayout skillButtons = buttonRow(skills);
        addToRow(skillButtons, pillButton(
                "📦 Install skill from file", true,
                v -> pickSkillFile()), true);
        LinearLayout skillLinkRow = buttonRow(skills);
        addToRow(skillLinkRow, pillButton(
                "🔗 Install skill from link", false,
                v -> showSkillLinkDialog()), true);
        note(skills, "Install from a .zip (containing SKILL.md, "
                + "plus any scripts/files), a single .md file, "
                + "or a .txt instruction file. It is copied into "
                + "Ubuntu /root/skills/ and switched ON.");

        // Scheduled tasks
        LinearLayout sched = section(content, "📅",
                "Scheduled Tasks",
                "Agent prompts that run on a schedule");
        buildScheduledSection(sched, ai);

        // Agent memory
        LinearLayout memory = section(content, "🧠",
                "Agent Memory",
                "What the memory MCP server saved");
        buildMemorySection(memory);

        // Ubuntu
        LinearLayout ubuntu = section(content, "🐧", "Ubuntu",
                "Ubuntu 24.04 inside this app");
        ubuntuStatus = note(ubuntu, "Checking…");
        LinearLayout ubuntuButtons = buttonRow(ubuntu);
        addToRow(ubuntuButtons, pillButton("Open Terminal", true, v -> {
            Intent i = new Intent(this, TerminalActivity.class);
            i.putExtra("mode", "ubuntu");
            startActivity(i);
        }), true);
        addToRow(ubuntuButtons, pillButton("Reinstall…", false,
                v -> confirmReinstall()), false);
        note(ubuntu, "Reinstall deletes the Ubuntu system and your "
                + "files inside it (skills, MCP config, memory, "
                + "output), then extracts a fresh copy. AI provider "
                + "settings above are kept.");

        // Backup & Restore
        LinearLayout backup = section(content, "💾",
                "Backup & Restore",
                "Ubuntu + apps + AI agents, one file");
        note(backup, "One backup file contains EVERYTHING: the "
                + "whole Ubuntu system with every app installed "
                + "inside it, skills, MCP servers, agent memory, "
                + "uploads, output files, AI provider settings "
                + "and the saved agent chat. Restore it on this "
                + "phone or a new phone and continue exactly "
                + "where you left off.");
        note(backup, "⚠ The backup contains your API key. "
                + "Keep the file private, like a password.");
        LinearLayout backupButtons = buttonRow(backup);
        addToRow(backupButtons, pillButton("⬇ Backup to Downloads",
                true, v -> confirmBackup()), true);
        addToRow(backupButtons, pillButton("⬆ Restore…", false,
                v -> pickRestoreFile()), false);
        note(backup, "Backup can take a few minutes and be large "
                + "(everything inside Ubuntu). Keep the app open "
                + "until it finishes.");

        // Notifications
        LinearLayout notif = section(content, "🔔", "Notifications",
                "Agent, backup and server alerts");
        note(notif, Notifier.enabled(this)
                ? "✓ Notifications are ON. You will be notified "
                        + "when the agent finishes or needs "
                        + "approval, backup completes, and the "
                        + "Local Web server starts/stops."
                : "✗ Notifications are OFF. Tap Allow below — "
                        + "if no permission popup appears, Android "
                        + "has blocked them: enable Mdroid AI "
                        + "in phone Settings → Apps → Notifications.");
        String[][] notifChoices = {
                { "notif_agent", "Agent finished",
                        "When a task completes, stops or errors" },
                { "notif_approval", "Approval needed",
                        "When the agent waits for your approval" },
                { "notif_backup", "Backup",
                        "Backup complete or failed" },
                { "notif_server", "Local Web server",
                        "Server started or stopped" } };
        for (String[] nc : notifChoices) {
            Switch nsw = switchRow(notif, "🔔", nc[1], nc[2],
                    ai.getBoolean(nc[0], true));
            nsw.setOnCheckedChangeListener((v, on) ->
                    aiPrefs().edit().putBoolean(nc[0], on)
                            .apply());
        }
        LinearLayout notifButtons = buttonRow(notif);
        addToRow(notifButtons, pillButton("Allow notifications",
                true, v -> {
                    Notifier.requestPermission(this);
                    Toast.makeText(this,
                            "Turn ON notifications for Mdroid AI "
                                    + "Terminal, then come back "
                                    + "and tap Test",
                            Toast.LENGTH_LONG).show();
                }), true);
        addToRow(notifButtons, pillButton("Test", false, v -> {
            Notifier.notify(this, 1099,
                    "Mdroid AI",
                    "Notifications are working! Agent, backup "
                            + "and server alerts will appear here.",
                    SettingsActivity.class);
            Toast.makeText(this, Notifier.enabled(this)
                    ? "Test sent — check your notification shade"
                    : "Notifications are OFF — tap Allow first",
                    Toast.LENGTH_LONG).show();
        }), true);

        // Appearance: AI styles, Matrix AI default.
        LinearLayout appearance = section(content, "\uD83C\uDFA8",
                "Appearance", "AI style for the whole app");
        note(appearance, "Current style: "
                + Theme.styleName(this)
                + ". Matrix AI is the default. Every style has "
                + "its own send button and colours. Changing "
                + "style recreates this screen.");
        for (int i = 0; i < Theme.STYLE_NAMES.length; i++) {
            final String tn = Theme.STYLE_NAMES[i];
            final String label = Theme.STYLE_LABELS[i];
            boolean current = tn.equals(Theme.styleName(this));
            Button styleBtn = pillButton(
                    (current ? "\u25CF " : "\u25CB ") + label,
                    current, v -> {
                        Theme.prefs(this).edit()
                                .putString("theme", tn).apply();
                        reopenSection("Appearance");
                    });
            LinearLayout.LayoutParams styleLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            styleLp.topMargin = dp(8);
            styleBtn.setLayoutParams(styleLp);
            appearance.addView(styleBtn);
        }

        // Plugins
        LinearLayout pluginsSec = section(content, "🧩",
                "Plugins", "Bundles in /root/plugins");
        buildPluginsSection(pluginsSec);

        // Packages
        LinearLayout packages = section(content, "📦",
                "Packages", "apt packages inside Ubuntu");
        buildPackagesSection(packages);

        // Storage
        LinearLayout storage = section(content, "💽",
                "Storage", "Ubuntu size and cache cleanup");
        buildStorageSection(storage);

        // SSH + Ports
        LinearLayout network = section(content, "🔑",
                "SSH & Ports", "Remote access and listening ports");
        buildNetworkSection(network);

        // Remote CLI (key-only SSH + bore tunnel session)
        LinearLayout remoteCli = section(content, "🐧",
                "Remote CLI",
                "SSH tunnel session for remote CLI access");
        buildRemoteCliSection(remoteCli);

        // Share setup + settings export/import
        LinearLayout shareSec = section(content, "↗",
                "Share & Export",
                "Skills, MCP config and settings (no keys)");
        buildShareSection(shareSec);

        // Cloud backup
        LinearLayout cloud = section(content, "☁",
                "Cloud Backup",
                "Backup folder (SAF) and GitHub upload");
        buildCloudSection(cloud);

        // Error log
        LinearLayout debug = section(content, "🐛",
                "Error Log",
                "Recorded from app open, with error codes");
        buildErrorLogSection(debug);

        // Systems hub: all 50 built-in systems
        LinearLayout systemsSec = section(content, "🧩",
                "Systems", "All 50 built-in systems");
        note(systemsSec, "Ubuntu, Terminal, Agent Harness, Plugins, "
                + "Skills, MCP, Editor, Git, Files, Memory, Mic, "
                + "Backup, Local Web, Proxy, Notifications, Themes, "
                + "sub-agent team, plan, checkpoint, diff, token "
                + "usage, vision, media, scheduler, Remote CLI, web, "
                + "Python, Node, FFmpeg, SQLite, API tester, error "
                + "log, export, multi provider, thinking, slash "
                + "commands, prompt library, search, app lock, "
                + "widget, share, clipboard, OCR, PDF, image editor, "
                + "QR, downloads, storage, update, workflows, "
                + "profiles, rules, approval modes, secrets vault, "
                + "model checker, cost guard, context saver, resume, "
                + "branch chat, formatter, test runner, ports, "
                + "tunnel, translate, summarize, automatic error "
                + "repair and agent tool execution.");
        Button openSystems = pillButton("Open Systems", true,
                v -> startActivity(
                        new Intent(this, SystemsActivity.class)));
        systemsSec.addView(openSystems);

        // About
        LinearLayout about = section(content, "ℹ", "About",
                "Mdroid AI");
        String version = "?";
        try {
            android.content.pm.PackageInfo info =
                    getPackageManager().getPackageInfo(getPackageName(), 0);
            version = info.versionName + " (build "
                    + info.versionCode + ")";
        } catch (Exception ignored) { }
        note(about, "Version " + version + "\n"
                + "Ubuntu 24.04 + terminal + proot + AI agents + "
                + "Local Web, all inside one APK.\n"
                + "No Termux. No root. Your API key and files stay "
                + "on this phone.");
        buildUpdateCheck(about);

        buildSettingsMenu(content);
        String open = getIntent() == null ? null
                : getIntent().getStringExtra("open_section");
        if ("Agent Tools".equals(open)) open = "MCP Servers";
        if ("Debug Log".equals(open)) open = "Error Log";
        if (open != null) {
            for (int i = 0; i < sectionMeta.size(); i++) {
                if (open.equals(sectionMeta.get(i)[1])) {
                    openSection(i);
                    break;
                }
            }
        }
        setContentView(root);
    }

    /** Settings home: 5 groups on one screen, tap a group
     *  for its submenu, tap a row to open that sub-app. */
    private void buildSettingsMenu(LinearLayout content) {
        settingsMenu = new LinearLayout(this);
        settingsMenu.setOrientation(LinearLayout.VERTICAL);
        settingsMenu.setBackground(card(SURFACE, 20, BORDER));
        settingsMenu.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        settingsMenu.setLayoutParams(lp);
        content.addView(settingsMenu, 0);
        for (LinearLayout cardLayout : sectionCards) {
            cardLayout.setVisibility(View.GONE);
        }
        showGroups();
    }

    private LinearLayout menuRow(String icon, String title,
            String sub, Runnable onTap) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(13), dp(10), dp(13));
        row.setClickable(true);
        ImageView iconView = new ImageView(this);
        iconView.setImageBitmap(Icons.bitmap(
                Icons.nameFor(icon), dp(24), TEXT));
        iconView.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE);
        iconView.setPadding(dp(9), dp(9), dp(9), dp(9));
        iconView.setBackground(card(SURFACE2, 10, BORDER));
        row.addView(iconView, new LinearLayout.LayoutParams(
                dp(42), dp(42)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, dp(8), 0);
        titles.addView(text(title, 16, TEXT, true));
        titles.addView(text(sub, 12.5f, FAINT, false));
        row.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT,
                1f));
        row.addView(text("\u00B7", 24, FAINT, false));
        row.setOnClickListener(v -> onTap.run());
        return row;
    }

    private void addMenuDivider() {
        View divider = new View(this);
        divider.setBackgroundColor(BORDER);
        LinearLayout.LayoutParams dlp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(1));
        dlp.leftMargin = dp(66);
        settingsMenu.addView(divider, dlp);
    }

    private void showGroups() {
        currentGroup = null;
        openSection = -1;
        settingsMenu.removeAllViews();
        settingsMenu.setVisibility(View.VISIBLE);
        for (LinearLayout cardLayout : sectionCards) {
            cardLayout.setVisibility(View.GONE);
        }
        String[] groupIcons = { "bot", "wrench", "terminal",
                "save", "gear" };
        for (int g = 0; g < RequestShrink.GROUPS.length;
                g++) {
            final String group = RequestShrink.GROUPS[g];
            if (g > 0) addMenuDivider();
            settingsMenu.addView(menuRow(groupIcons[g],
                    group, RequestShrink.GROUP_SUBS[g],
                    () -> showGroup(group)));
        }
        if (mainScroll != null) {
            mainScroll.post(() ->
                    mainScroll.scrollTo(0, 0));
        }
    }

    private void showGroup(String group) {
        currentGroup = group;
        openSection = -1;
        settingsMenu.removeAllViews();
        settingsMenu.setVisibility(View.VISIBLE);
        for (LinearLayout cardLayout : sectionCards) {
            cardLayout.setVisibility(View.GONE);
        }
        TextView head = text(group, 13, ORANGE, true);
        head.setPadding(dp(12), dp(10), dp(12), dp(4));
        settingsMenu.addView(head);
        boolean first = true;
        for (int i = 0; i < sectionMeta.size(); i++) {
            String[] meta = sectionMeta.get(i);
            if (!group.equals(
                    RequestShrink.groupForSection(meta[1]))) {
                continue;
            }
            final int index = i;
            if (!first) addMenuDivider();
            first = false;
            settingsMenu.addView(menuRow(meta[0], meta[1],
                    meta[2], () -> openSection(index)));
        }
        if (mainScroll != null) {
            mainScroll.post(() ->
                    mainScroll.scrollTo(0, 0));
        }
    }

    private void openSectionByTitle(String title) {
        for (int i = 0; i < sectionMeta.size(); i++) {
            if (title.equals(sectionMeta.get(i)[1])) {
                currentGroup = RequestShrink
                        .groupForSection(title);
                openSection(i);
                return;
            }
        }
    }

    private void openSection(int index) {
        if (mainScroll != null) {
            menuScrollY = mainScroll.getScrollY();
        }
        openSection = index;
        if (currentGroup == null) {
            currentGroup = RequestShrink.groupForSection(
                    sectionMeta.get(index)[1]);
        }
        settingsMenu.setVisibility(View.GONE);
        for (int i = 0; i < sectionCards.size(); i++) {
            sectionCards.get(i).setVisibility(
                    i == index ? View.VISIBLE : View.GONE);
        }
        if (mainScroll != null) {
            mainScroll.post(() ->
                    mainScroll.scrollTo(0, 0));
        }
    }

    private void showSettingsMenu() {
        if (currentGroup != null) {
            showGroup(currentGroup);
        } else {
            showGroups();
        }
    }

    private void handleBack() {
        if (openSection >= 0) {
            saveAll(false);
            showSettingsMenu();
        } else if (currentGroup != null) {
            showGroups();
        } else {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    // ---- Data ----

    private String readGuestFile(String guestRelative) {
        try {
            File f = new File(RootfsInstaller.rootfsDir(this),
                    guestRelative);
            if (!f.isFile() || f.length() > 65536) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Current MCP server lines: the Ubuntu file wins when it
     *  exists (even empty/comment-only, e.g. after removing the
     *  last tool — otherwise the Settings fallback would
     *  resurrect a tool the user just deleted), else the
     *  Settings fallback list. */
    private List<String[]> mcpServerLines() {
        List<String[]> out = new ArrayList<>();
        String content = readGuestFile("root/.mcp-servers.txt");
        if (content == null) {
            content = aiPrefs().getString("mcp_command", "");
        }
        for (String line : content.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            int eq = t.indexOf(" = ");
            String name;
            String command;
            if (eq > 0 && t.substring(0, eq).trim()
                    .matches("[A-Za-z0-9_-]+")) {
                name = t.substring(0, eq).trim();
                command = t.substring(eq + 3).trim();
            } else {
                // Bare command, possibly starting with an env
                // assignment (FOO=bar cmd): derive a valid tool
                // name so rewriting the file cannot corrupt it
                // into "FOO=bar = FOO=bar cmd".
                command = t;
                name = deriveToolName(t);
            }
            String base = name;
            int suffix = 2;
            while (hasToolNamed(out, name)) {
                name = base + "-" + suffix++;
            }
            out.add(new String[] { name, command });
        }
        return out;
    }

    private boolean hasToolNamed(List<String[]> servers,
                                 String name) {
        for (String[] sv : servers) {
            if (sv[0].equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /** Valid short tool name from a bare command line: skip env
     *  assignments, take the program's base name, sanitize. */
    private String deriveToolName(String command) {
        for (String token : command.split("\\s+")) {
            if (token.matches("[A-Za-z_][A-Za-z0-9_]*=.*")) continue;
            String base = token.substring(
                    token.lastIndexOf('/') + 1).toLowerCase()
                    .replaceAll("[^a-z0-9_-]", "_")
                    .replaceAll("^_+|_+$", "");
            if (!base.isEmpty()) {
                return base.length() > 24
                        ? base.substring(0, 24) : base;
            }
        }
        return "tool";
    }

    private boolean writeMcpServers(List<String[]> servers) {
        try {
            File root = new File(RootfsInstaller.rootfsDir(this),
                    "root");
            if (!root.isDirectory()) return false;
            StringBuilder sb = new StringBuilder();
            // Keep the user's/agent's comment lines instead of
            // silently dropping them on every add/remove.
            String existing = readGuestFile("root/.mcp-servers.txt");
            if (existing != null) {
                for (String line : existing.split("\n")) {
                    String t = line.trim();
                    if (t.startsWith("#")
                            && !t.startsWith("# No MCP tools")) {
                        sb.append(t).append("\n");
                    }
                }
            }
            if (servers.isEmpty()) {
                // Marker keeps the file non-empty and authoritative:
                // no tools means no tools, not "use the fallback".
                sb.append("# No MCP tools — add lines: "
                        + "name = command\n");
            }
            for (String[] sv : servers) {
                sb.append(sv[0]).append(" = ").append(sv[1])
                        .append("\n");
            }
            File f = new File(root, ".mcp-servers.txt");
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(sb.toString()
                        .getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String[] mcpIconAndColor(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        if (n.contains("file")) return new String[]{"folder", "#2AA198"};
        if (n.contains("memory")) return new String[]{"memory", "#5CFFC4"};
        if (n.contains("fetch") || n.contains("web")
                || n.contains("browser")) {
            return new String[]{"globe", "#00B57E"};
        }
        if (n.contains("time") || n.contains("clock")) {
            return new String[]{"clock", "#00B57E"};
        }
        if (n.contains("git")) return new String[]{"switch", "#00C98A"};
        if (n.contains("search")) return new String[]{"search", "#0891B2"};
        if (n.contains("db") || n.contains("sql")
                || n.contains("postgres")) {
            return new String[]{"storage", "#0F766E"};
        }
        return new String[]{"plug", "#5CFFC4"};
    }

    private void addToolRows(LinearLayout parent) {
        List<String[]> servers = mcpServerLines();
        if (servers.isEmpty()) {
            note(parent, "No MCP servers yet. Add one below, "
                    + "install from a link, or set up starter "
                    + "tools.");
            return;
        }
        for (String[] sv : servers) {
            final String name = sv[0];
            java.util.Set<String> disabledMcp =
                    new java.util.HashSet<>(aiPrefs()
                            .getStringSet(
                                    "disabled_mcp_servers",
                                    new java.util.HashSet<>()));
            boolean mcpOn = true;
            for (String d : disabledMcp) {
                if (d.equalsIgnoreCase(name)) mcpOn = false;
            }
            String[] ic = mcpIconAndColor(name);
            int accent = Color.parseColor(ic[1]);

            LinearLayout cardLayout = new LinearLayout(this);
            cardLayout.setOrientation(LinearLayout.VERTICAL);
            cardLayout.setBackground(card(SURFACE2, 18, BORDER));
            cardLayout.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams clp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.topMargin = dp(12);
            cardLayout.setLayoutParams(clp);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iconView = new ImageView(this);
            iconView.setImageBitmap(Icons.bitmap(ic[0],
                    dp(24), Color.WHITE));
            iconView.setScaleType(
                    ImageView.ScaleType.CENTER_INSIDE);
            iconView.setPadding(dp(10), dp(10), dp(10), dp(10));
            iconView.setBackground(gradient(accent,
                    Color.parseColor("#5CFFC4"), 999));
            top.addView(iconView, new LinearLayout.LayoutParams(
                    dp(46), dp(46)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            LinearLayout nameRow = new LinearLayout(this);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            final View dot = new View(this);
            dot.setBackground(card(mcpOn
                    ? Color.parseColor("#22C55E")
                    : Color.parseColor("#6B7280"), 999, 0));
            LinearLayout.LayoutParams dotLp =
                    new LinearLayout.LayoutParams(dp(10), dp(10));
            dotLp.rightMargin = dp(8);
            nameRow.addView(dot, dotLp);
            nameRow.addView(text(name, 17, TEXT, true));
            texts.addView(nameRow);
            final TextView status = text(mcpOn
                    ? "Enabled" : "Disabled (stays registered)",
                    12, mcpOn ? Color.parseColor("#9AD1A5")
                            : FAINT, false);
            status.setPadding(0, dp(2), 0, 0);
            texts.addView(status);
            TextView cmd = text(sv[1], 11.5f, FAINT, false);
            cmd.setTypeface(Typeface.MONOSPACE);
            cmd.setPadding(0, dp(4), 0, 0);
            texts.addView(cmd);
            top.addView(texts, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            Switch msw = new Switch(this);
            msw.setChecked(mcpOn);
            msw.setContentDescription(
                    name + " MCP server on/off");
            msw.setOnCheckedChangeListener((v, on) -> {
                java.util.Set<String> d =
                        new java.util.HashSet<>(aiPrefs()
                                .getStringSet(
                                        "disabled_mcp_servers",
                                        new java.util
                                                .HashSet<>()));
                d.removeIf(x -> x.equalsIgnoreCase(name));
                if (!on) d.add(name);
                aiPrefs().edit().putStringSet(
                        "disabled_mcp_servers", d).apply();
                dot.setBackground(card(on
                        ? Color.parseColor("#22C55E")
                        : Color.parseColor("#6B7280"), 999, 0));
                status.setText(on ? "Enabled"
                        : "Disabled (stays registered)");
                status.setTextColor(on
                        ? Color.parseColor("#9AD1A5") : FAINT);
                Toast.makeText(this, name + " MCP: "
                        + (on ? "ON" : "OFF (stays registered)"),
                        Toast.LENGTH_SHORT).show();
            });
            top.addView(msw);

            ImageView del = new ImageView(this);
            del.setImageBitmap(Icons.bitmap("trash",
                    dp(20), Color.parseColor("#FF9A9A")));
            del.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            del.setPadding(dp(8), dp(8), dp(8), dp(8));
            del.setBackground(card(SURFACE, 999, BORDER));
            del.setContentDescription("Remove tool " + name);
            del.setClickable(true);
            del.setOnClickListener(v -> confirmRemoveTool(name));
            LinearLayout.LayoutParams delLp =
                    new LinearLayout.LayoutParams(dp(38), dp(38));
            delLp.leftMargin = dp(6);
            top.addView(del, delLp);
            cardLayout.addView(top);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(dp(58), dp(10), 0, 0);
            Button test = pillButton("Test", false,
                    v -> testMcpServer(name, sv[1]));
            test.setTextSize(12.5f);
            test.setMinHeight(dp(36));
            test.setMinimumHeight(dp(36));
            actions.addView(test);
            Button upd = pillButton("Check updates", false,
                    v -> checkMcpUpdate(name));
            upd.setTextSize(12.5f);
            upd.setMinHeight(dp(36));
            upd.setMinimumHeight(dp(36));
            LinearLayout.LayoutParams updLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            updLp.leftMargin = dp(8);
            actions.addView(upd, updLp);
            cardLayout.addView(actions);
            parent.addView(cardLayout);
        }
    }

    private void confirmRemoveTool(String name) {
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Remove tool \"" + name + "\"?")
                .setMessage("The agent will no longer connect to "
                        + "this MCP server. Files it made in Ubuntu "
                        + "stay.")
                .setPositiveButton("Remove", (d, w) -> {
                    List<String[]> servers = mcpServerLines();
                    servers.removeIf(
                            sv -> sv[0].equalsIgnoreCase(name));
                    if (writeMcpServers(servers)) {
                        Toast.makeText(this,
                                "🔌 Tool removed: " + name,
                                Toast.LENGTH_SHORT).show();
                        recreate();
                    } else {
                        Toast.makeText(this,
                                "Could not write "
                                        + "/root/.mcp-servers.txt",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void setupStarterTools() {
        if (mcpSwitch != null) mcpSwitch.setChecked(true);
        if (commandsSwitch != null) commandsSwitch.setChecked(true);
        saveAll(false);
        String prompt = "Set up the starter MCP tools for me in "
                + "Ubuntu: filesystem, memory, fetch, and time. "
                + "Steps: 1) Make sure Node.js 22 is installed "
                + "(check node --version; Ubuntu's apt Node 18 is "
                + "too old for the latest MCP servers — install "
                + "Node 22 into /usr/local if needed). "
                + "2) npm install -g "
                + "@modelcontextprotocol/server-filesystem "
                + "@modelcontextprotocol/server-memory. "
                + "3) Install uv so uvx works (for fetch and time). "
                + "4) Test each server starts (stdio JSON-RPC "
                + "initialize + tools/list). "
                + "5) Write /root/.mcp-servers.txt with exactly "
                + "these lines, keeping any other servers already "
                + "listed there:\n"
                + "filesystem = mcp-server-filesystem /root\n"
                + "memory = mcp-server-memory\n"
                + "fetch = uvx mcp-server-fetch\n"
                + "time = uvx mcp-server-time\n"
                + "Then tell me each server's tool count. The "
                + "tools connect from my next message.";
        Intent intent = new Intent(this, AiAgentActivity.class);
        intent.putExtra("prefill", prompt);
        startActivity(intent);
        Toast.makeText(this,
                "🧰 Starter setup given to your agent — tap Send",
                Toast.LENGTH_LONG).show();
    }

    private void showAddToolDialog() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(8), dp(20), dp(4));
        TextView help = text("A tool is an MCP server running "
                + "inside Ubuntu. Give it a short name and the "
                + "command that starts it. Examples:\n"
                + "fetch = uvx mcp-server-fetch\n"
                + "git = uvx mcp-server-git --repository /root\n"
                + "time = uvx mcp-server-time\n"
                + "Or paste a LINK (GitHub etc.) in the command "
                + "box instead — it opens your agent with an "
                + "install request ready to send, and the agent "
                + "installs + registers the tool itself.", 13,
                MUTED, false);
        layout.addView(help);
        EditText nameField = new EditText(this);
        nameField.setHint("Tool name, e.g. fetch");
        nameField.setTextColor(TEXT);
        nameField.setHintTextColor(FAINT);
        nameField.setSingleLine(true);
        layout.addView(nameField);
        EditText cmdField = new EditText(this);
        cmdField.setHint("Command, or paste a link");
        cmdField.setTextColor(TEXT);
        cmdField.setHintTextColor(FAINT);
        cmdField.setTypeface(Typeface.MONOSPACE);
        layout.addView(cmdField);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("➕ Add tool manually")
                .setView(layout)
                .setPositiveButton("Add tool", (d, w) -> {
                    String name = nameField.getText().toString()
                            .trim().toLowerCase();
                    String cmd = cmdField.getText().toString()
                            .trim().replace("\n", " ");
                    boolean isLink = cmd.startsWith("http://")
                            || cmd.startsWith("https://")
                            || cmd.contains("github.com/");
                    if (isLink) {
                        // A link is not a command: hand it to the
                        // agent, which installs + registers it.
                        // Turn MCP on (switch first, so the onPause
                        // auto-save cannot write the old OFF state
                        // back over it) or the registered tool
                        // would never connect.
                        if (mcpSwitch != null) {
                            mcpSwitch.setChecked(true);
                        }
                        saveAll(false);
                        String prompt = "Add this MCP server tool"
                                + (name.isEmpty() ? ""
                                        : " named \"" + name + "\"")
                                + ": " + cmd + "\nInstall it in "
                                + "Ubuntu, test that it starts, "
                                + "then register it in "
                                + "/root/.mcp-servers.txt (one line: "
                                + "name = command, spaces around =) "
                                + "so it connects on my next "
                                + "message. If it is not an MCP "
                                + "server but a skill or app, set it "
                                + "up the right way instead and tell "
                                + "me what you did.";
                        Intent intent = new Intent(this,
                                AiAgentActivity.class);
                        intent.putExtra("prefill", prompt);
                        startActivity(intent);
                        Toast.makeText(this,
                                "🔗 Link given to your agent — "
                                        + "tap Send",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!name.matches("[a-z0-9_-]{1,24}")
                            || cmd.isEmpty()) {
                        Toast.makeText(this,
                                "Name: letters/numbers/-/_ only, "
                                        + "max 24 characters, and a "
                                        + "command is needed",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    List<String[]> servers = mcpServerLines();
                    servers.removeIf(
                            sv -> sv[0].equalsIgnoreCase(name));
                    servers.add(new String[] { name, cmd });
                    if (writeMcpServers(servers)) {
                        // Switch first: recreate() triggers the
                        // onPause auto-save, which writes the
                        // switch state — setting only the pref
                        // here was silently overwritten back to
                        // OFF when MCP had been off.
                        if (mcpSwitch != null) {
                            mcpSwitch.setChecked(true);
                        }
                        aiPrefs().edit()
                                .putBoolean("mcp_enabled", true)
                                .apply();
                        Toast.makeText(this,
                                "🔌 Tool added: " + name
                                        + " — it connects on your "
                                        + "next agent message",
                                Toast.LENGTH_LONG).show();
                        recreate();
                    } else {
                        Toast.makeText(this,
                                "Open Mdroid AI once first "
                                        + "so Ubuntu is installed",
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private List<String> scanSkillNames() {
        List<String> names = new ArrayList<>();
        try {
            File dir = new File(RootfsInstaller.rootfsDir(this),
                    "root/skills");
            File[] entries = dir.listFiles();
            if (entries != null) {
                java.util.Arrays.sort(entries,
                        (a, b) -> a.getName().compareTo(b.getName()));
                for (File e : entries) {
                    if (e.isDirectory()
                            && new File(e, "SKILL.md").isFile()) {
                        names.add(e.getName());
                    } else if (e.isFile()
                            && e.getName().endsWith(".md")) {
                        names.add(e.getName().replace(".md", ""));
                    }
                }
            }
        } catch (Exception ignored) { }
        return names;
    }

    private float parseFloatField(EditText e) {
        if (e == null) return 0f;
        try {
            return Math.max(0f, Float.parseFloat(
                    e.getText().toString().trim()));
        } catch (Exception ex) { return 0f; }
    }

    private boolean saveAll(boolean toast) {
        if (baseUrlField == null) return true;
        String baseUrl = baseUrlField.getText().toString().trim();
        String model = modelField.getText().toString().trim();
        // Auto-save must never silently throw away everything typed
        // (API key included) just because the base URL is missing its
        // scheme: add https:// for them and save as promised.
        if (!baseUrl.isEmpty() && !baseUrl.contains("://")) {
            baseUrl = "https://" + baseUrl;
            baseUrlField.setText(baseUrl);
            baseUrlField.setSelection(baseUrl.length());
        }
        aiPrefs().edit()
                .putString("base_url", baseUrl)
                .putString("model", model)
                .putString("api_key",
                        apiKeyField.getText().toString().trim())
                .putString("stt_model",
                        sttModelField == null ? ""
                                : sttModelField.getText()
                                        .toString().trim())
                .putString("stt_endpoint",
                        sttEndpointField == null
                                ? "/audio/transcriptions"
                                : sttEndpointField.getText()
                                        .toString().trim())
                .putString("mcp_command",
                        mcpField.getText().toString().trim())
                .putBoolean("tools_enabled",
                        commandsSwitch == null
                                || commandsSwitch.isChecked())
                .putBoolean("mcp_enabled",
                        mcpSwitch != null && mcpSwitch.isChecked())
                .putInt("context_messages", parseIntField(
                        contextField, 80, 1, 1000))
                .putInt("max_output_tokens", parseIntField(
                        maxOutputField, 0, 0, 1000000))
                .putInt("retry_count", parseIntField(
                        retryField, 5, 1, 10))
                .putInt("request_timeout", parseIntField(
                        requestTimeoutField, 180, 10, 3600))
                .putInt("command_timeout", parseIntField(
                        commandTimeoutField, 600, 10, 7200))
                .apply();
        try {
            aiPrefs().edit()
                    .putLong("daily_token_limit",
                            dailyLimitField == null ? 0
                                    : Math.max(0, Long
                                            .parseLong(
                                                    dailyLimitField
                                                            .getText()
                                                            .toString()
                                                            .trim())))
                    .putFloat("price_input_per_100k",
                            parseFloatField(priceInField))
                    .putFloat("price_output_per_100k",
                            parseFloatField(priceOutField))
                    .apply();
        } catch (Exception ignored) { }
        // Temperature: blank = provider default (-1).
        float temp = -1f;
        if (temperatureField != null) {
            String t = temperatureField.getText().toString()
                    .trim();
            if (!t.isEmpty()) {
                try {
                    temp = Math.max(0f, Math.min(2f,
                            Float.parseFloat(t)));
                } catch (Exception ignored) { }
            }
        }
        SharedPreferences.Editor extra = aiPrefs().edit()
                .putFloat("temperature", temp)
                .putString("image_model",
                        imageModelField == null ? ""
                                : imageModelField.getText()
                                        .toString().trim())
                .putString("image_size",
                        imageSizeField == null ? "1024x1024"
                                : imageSizeField.getText()
                                        .toString().trim());
        for (int i = 0; i < 2; i++) {
            if (customPromptFields[i] != null) {
                extra.putString("custom_prompt_" + i,
                        customPromptFields[i].getText()
                                .toString().trim());
            }
        }
        extra.apply();
        String webUrl = webUrlField.getText().toString().trim();
        if (!webUrl.isEmpty() && !webUrl.contains("://")) {
            webUrl = "http://" + webUrl;
        }
        webPrefs().edit()
                .putString("url", webUrl)
                .putString("command",
                        webCommandField.getText().toString().trim())
                .apply();
        Providers.syncActive(aiPrefs());
        refreshProviderStatus();
        if (toast) {
            Toast.makeText(this, "✓ Settings saved",
                    Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void refreshProviderStatus() {
        if (providerStatus == null) return;
        String key = aiPrefs().getString("api_key", "");
        String model = aiPrefs().getString("model", "");
        if (key.isEmpty()) {
            providerStatus.setText("○ Not configured yet — "
                    + "enter your API key below");
            providerStatus.setTextColor(
                    Color.parseColor("#8FFFD2"));
        } else {
            providerStatus.setText("● Configured · model: " + model);
            providerStatus.setTextColor(
                    Color.parseColor("#9AD1A5"));
        }
    }

    private void refreshUbuntuStatus() {
        if (!RootfsInstaller.isInstalled(this)) {
            ubuntuStatus.setText("○ Not extracted yet — open the "
                    + "terminal once and it installs itself "
                    + "(bundled in the APK, no download).");
            return;
        }
        ubuntuStatus.setText("● Installed · measuring size…");
        new Thread(() -> {
            long bytes = dirSize(RootfsInstaller.rootfsDir(this));
            String size = bytes >= 1073741824L
                    ? String.format(java.util.Locale.US, "%.1f GB",
                            bytes / 1073741824.0)
                    : (bytes / 1048576) + " MB";
            runOnUiThread(() -> {
                if (ubuntuStatus != null) {
                    ubuntuStatus.setText("● Installed · using "
                            + size + " on this phone");
                }
            });
        }).start();
    }

    private long dirSize(File f) {
        // Never follow symlinks: Ubuntu's bin/lib/sbin are links to
        // usr/bin, usr/lib, usr/sbin, so following them counted those
        // trees twice and inflated the size badly. A link a package or
        // the agent created pointing at a parent folder would also
        // loop this walk forever. Count the link itself only.
        long total = 0;
        java.util.ArrayDeque<File> stack = new java.util.ArrayDeque<>();
        stack.push(f);
        while (!stack.isEmpty()) {
            File cur = stack.pop();
            if (java.nio.file.Files.isSymbolicLink(cur.toPath())) {
                continue;
            }
            File[] children = cur.listFiles();
            if (children == null) {
                total += cur.length();
            } else {
                for (File c : children) stack.push(c);
            }
        }
        return total;
    }

    // ---- Backup & Restore ----

    private String humanBytes(long bytes) {
        if (bytes >= 1073741824L) {
            return String.format(java.util.Locale.US, "%.1f GB",
                    bytes / 1073741824.0);
        }
        if (bytes >= 1048576) return (bytes / 1048576) + " MB";
        return (bytes / 1024) + " KB";
    }

    private AlertDialog progressDialog(String title,
            java.util.concurrent.atomic.AtomicBoolean cancelled) {
        TextView message = text("Starting…", 14, MUTED, false);
        message.setPadding(dp(22), dp(10), dp(22), dp(6));
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(title)
                .setView(message)
                .setCancelable(false)
                .setNegativeButton("Cancel",
                        (d, w) -> cancelled.set(true))
                .create();
        progressMessage = message;
        dialog.show();
        return dialog;
    }

    private void updateProgress(AlertDialog dialog, String msg,
                                long bytes) {
        runOnUiThread(() -> {
            if (progressMessage != null) {
                progressMessage.setText(msg + "  "
                        + humanBytes(bytes) + " so far\n"
                        + "Keep the app open…");
            }
        });
    }

    private void confirmBackup() {
        saveAll(false);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Back up everything?")
                .setMessage("Creates one backup file in Downloads "
                        + "with Ubuntu, every app inside it, skills, "
                        + "MCP, memory, files, AI settings and chat."
                        + "\n\n⚠ It contains your API key — keep "
                        + "the file private.")
                .setPositiveButton("Back up", (d, w) -> startBackup())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startBackup() {
        String stamp = new java.text.SimpleDateFormat(
                "yyyyMMdd-HHmm", java.util.Locale.US)
                .format(new java.util.Date());
        String fileName = "ubuntu-terminal-backup-" + stamp + ".tar.gz";
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        AlertDialog dialog = progressDialog("Backing up…", cancelled);
        new Thread(() -> {
            Uri uri = null;
            java.io.File fallbackFile = null;
            try {
                OutputStream out;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME,
                            fileName);
                    values.put(MediaStore.Downloads.MIME_TYPE,
                            "application/gzip");
                    values.put(MediaStore.Downloads.RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS);
                    values.put(MediaStore.Downloads.IS_PENDING, 1);
                    uri = getContentResolver().insert(
                            MediaStore.Downloads
                                    .EXTERNAL_CONTENT_URI, values);
                    if (uri == null) {
                        throw new java.io.IOException(
                                "could not create file in Downloads");
                    }
                    out = getContentResolver().openOutputStream(uri);
                } else {
                    java.io.File dir = getExternalFilesDir(
                            Environment.DIRECTORY_DOWNLOADS);
                    if (dir != null) dir.mkdirs();
                    fallbackFile = new java.io.File(dir, fileName);
                    out = new java.io.FileOutputStream(fallbackFile);
                }
                if (out == null) {
                    throw new java.io.IOException(
                            "could not open backup file");
                }
                try (OutputStream backupOut = out) {
                    BackupManager.backup(this, backupOut,
                            (msg, bytes) ->
                                    updateProgress(dialog, msg, bytes),
                            cancelled);
                }
                if (uri != null) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Downloads.IS_PENDING, 0);
                    getContentResolver().update(uri, done, null, null);
                }
                final String where = fallbackFile != null
                        ? fallbackFile.getAbsolutePath()
                        : "Downloads/" + fileName;
                Notifier.notify(this, Notifier.ID_BACKUP,
                        "💾 Backup complete",
                        "Saved to " + where
                                + ". Keep it private — it contains "
                                + "your API key.",
                        SettingsActivity.class);
                runOnUiThread(() -> {
                    dialog.dismiss();
                    new AlertDialog.Builder(this,
                            getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                            .setTitle("✓ Backup complete")
                            .setMessage("Saved to " + where
                                    + "\n\nKeep it private — it "
                                    + "contains your API key. "
                                    + "Restore it any time from "
                                    + "Settings → Backup & Restore.")
                            .setPositiveButton("OK", null)
                            .show();
                });
            } catch (Exception e) {
                if (uri != null) {
                    try {
                        getContentResolver().delete(uri, null, null);
                    } catch (Exception ignored) { }
                }
                if (fallbackFile != null) fallbackFile.delete();
                if (!cancelled.get()) {
                    LogBuffer.log("System", "BACKUP",
                            "Backup failed: "
                            + e.getMessage());
                    Notifier.notify(this, Notifier.ID_BACKUP,
                            "⚠ Backup failed",
                            String.valueOf(e.getMessage()),
                            SettingsActivity.class);
                }
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this,
                            cancelled.get() ? "Backup cancelled"
                                    : "Backup failed: "
                                            + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void confirmUninstallSkill(String name) {
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Uninstall skill?")
                .setMessage("Delete /root/skills/" + name
                        + " from Ubuntu? The agent will no "
                        + "longer have this skill. This cannot "
                        + "be undone (backup first if unsure).")
                .setPositiveButton("Uninstall", (d, w) -> {
                    new Thread(() -> {
                        try {
                            File dir = new File(new File(
                                    RootfsInstaller
                                            .rootfsDir(this),
                                    "root/skills"), name);
                            File md = new File(new File(
                                    RootfsInstaller
                                            .rootfsDir(this),
                                    "root/skills"),
                                    name + ".md");
                            if (dir.exists()) {
                                RootfsInstaller
                                        .deleteRecursively(dir);
                            }
                            if (md.exists()) md.delete();
                            java.util.Set<String> dis =
                                    new java.util.HashSet<>(
                                            aiPrefs().getStringSet(
                                                    "disabled_skills",
                                                    new java.util
                                                            .HashSet<>()));
                            dis.remove(name);
                            aiPrefs().edit().putStringSet(
                                    "disabled_skills", dis)
                                    .apply();
                            runOnUiThread(() -> {
                                Toast.makeText(this,
                                        "✓ Skill uninstalled: "
                                                + name,
                                        Toast.LENGTH_LONG)
                                        .show();
                                Intent i = new Intent(this,
                                        SettingsActivity.class);
                                i.putExtra("open_section",
                                        "Agent Skills");
                                startActivity(i);
                                finish();
                            });
                        } catch (Exception e) {
                            runOnUiThread(() ->
                                    Toast.makeText(this,
                                            "✗ Uninstall failed: "
                                                    + e.getMessage(),
                                            Toast.LENGTH_LONG)
                                            .show());
                        }
                    }).start();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }


    // ---- MCP install from link ----

    private void showMcpLinkDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText name = dialogField(box,
                "Server name (optional)",
                "e.g. fetch — blank = from the repo");
        EditText url = dialogField(box, "Download link",
                "https://github.com/user/mcp-server");
        TextView hint = text("GitHub repo link or direct "
                + ".zip / .js / .py link. Node and Python "
                + "servers are detected and registered "
                + "automatically.", 12.5f, FAINT, false);
        hint.setPadding(0, dp(8), 0, 0);
        box.addView(hint);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Install MCP server from link")
                .setView(box)
                .setPositiveButton("Download & install",
                        (d, w) -> downloadMcp(
                                name.getText().toString().trim(),
                                url.getText().toString().trim()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void downloadMcp(String wantedName, String rawUrl) {
        if (rawUrl.isEmpty()) {
            Toast.makeText(this, "Paste a link first",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!rawUrl.contains("://")) {
            rawUrl = "https://" + rawUrl;
        }
        final String input = rawUrl;
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(
                        false);
        AlertDialog dialog = progressDialog(
                "Installing MCP server…", cancelled);
        new Thread(() -> {
            File tmp = null;
            try {
                java.util.List<String> candidates =
                        new java.util.ArrayList<>();
                java.util.regex.Matcher m =
                        java.util.regex.Pattern.compile(
                                "github\\.com/([^/]+)/([^/#?]+)")
                                .matcher(input);
                boolean isGithubRepo = m.find()
                        && !input.contains("/blob/")
                        && !input.contains("/raw/")
                        && !input.endsWith(".zip")
                        && !input.endsWith(".js")
                        && !input.endsWith(".py");
                String repoName = "";
                if (isGithubRepo) {
                    repoName = m.group(2)
                            .replaceAll("\\.git$", "");
                    candidates.add("https://codeload.github.com/"
                            + m.group(1) + "/" + repoName
                            + "/zip/refs/heads/main");
                    candidates.add("https://codeload.github.com/"
                            + m.group(1) + "/" + repoName
                            + "/zip/refs/heads/master");
                } else {
                    candidates.add(input.replace(
                            "github.com/",
                            "raw.githubusercontent.com/")
                            .replace("/blob/", "/"));
                }
                Exception lastError = null;
                for (String candidate : candidates) {
                    try {
                        tmp = downloadToTemp(candidate,
                                cancelled);
                        break;
                    } catch (Exception e) {
                        lastError = e;
                        if (cancelled.get()) throw e;
                    }
                }
                if (tmp == null) {
                    throw lastError == null
                            ? new java.io.IOException(
                                    "download failed")
                            : lastError;
                }
                String name = sanitizeSkillName(
                        !wantedName.isEmpty() ? wantedName
                                : !repoName.isEmpty() ? repoName
                                : "mcp-server")
                        .replaceAll("-(main|master)$", "");
                if (name.length() > 24) {
                    name = name.substring(0, 24);
                }
                final String serverName = name;
                File base = new File(new File(
                        RootfsInstaller.rootfsDir(this), "root"),
                        "mcp-servers");
                File dir = new File(base, name);
                if (!dir.exists() && !dir.mkdirs()) {
                    throw new java.io.IOException(
                            "Ubuntu not installed yet — open "
                                    + "Ubuntu Terminal once first");
                }
                boolean isZip = false;
                try (FileInputStream in =
                             new FileInputStream(tmp)) {
                    isZip = in.read() == 'P'
                            && in.read() == 'K';
                }
                if (isZip) {
                    extractZipTo(tmp, dir);
                } else if (input.endsWith(".js")
                        || input.endsWith(".py")) {
                    String fn = input.substring(
                            input.lastIndexOf('/') + 1);
                    java.nio.file.Files.copy(tmp.toPath(),
                            new File(dir, fn).toPath(),
                            java.nio.file.StandardCopyOption
                                    .REPLACE_EXISTING);
                } else {
                    throw new java.io.IOException(
                            "not a zip or single .js/.py file");
                }
                skillProgress("Extracted to /root/mcp-servers/"
                        + name + "/\nDetecting server type…");
                String[] detected = detectMcpCommand(dir, name);
                if (detected == null) {
                    // Hand off to the agent to finish.
                    aiPrefs().edit().putString(
                            "mcp_source_" + serverName, input)
                            .apply();
                    runOnUiThread(() -> {
                        dialog.dismiss();
                        if (mcpSwitch != null) {
                            mcpSwitch.setChecked(true);
                        }
                        saveAll(false);
                        String prompt = "Finish installing "
                                + "this MCP server: " + input
                                + "\nIts files are already "
                                + "downloaded in Ubuntu at "
                                + "/root/mcp-servers/" + serverName
                                + "/. Work out how to install "
                                + "and run it (stdio), test it "
                                + "(JSON-RPC initialize + "
                                + "tools/list), then register "
                                + "it in /root/.mcp-servers.txt "
                                + "as: " + serverName + " = <command> "
                                + "(spaces around =). Tell me "
                                + "its tool count.";
                        Intent intent = new Intent(this,
                                AiAgentActivity.class);
                        intent.putExtra("prefill", prompt);
                        startActivity(intent);
                        Toast.makeText(this,
                                "Downloaded — your agent will "
                                        + "finish the install, "
                                        + "tap Send",
                                Toast.LENGTH_LONG).show();
                    });
                    return;
                }
                String installCmd = detected[0];
                String runCmd = detected[1];
                if (installCmd != null
                        && !installCmd.isEmpty()) {
                    skillProgress("Installing dependencies "
                            + "inside Ubuntu (can take a "
                            + "while)…\n$ " + installCmd);
                    String out = runUbuntuForInstall(
                            installCmd, cancelled);
                    skillProgress("Dependencies done.\n"
                            + out);
                }
                List<String[]> servers = mcpServerLines();
                servers.removeIf(sv -> sv[0]
                        .equalsIgnoreCase(serverName));
                servers.add(new String[] { name, runCmd });
                if (!writeMcpServers(servers)) {
                    throw new java.io.IOException(
                            "could not write "
                                    + "/root/.mcp-servers.txt");
                }
                java.util.Set<String> dis =
                        new java.util.HashSet<>(aiPrefs()
                                .getStringSet(
                                        "disabled_mcp_servers",
                                        new java.util
                                                .HashSet<>()));
                dis.removeIf(x -> x
                        .equalsIgnoreCase(serverName));
                aiPrefs().edit()
                        .putStringSet("disabled_mcp_servers",
                                dis)
                        .putBoolean("mcp_enabled", true)
                        .putString("mcp_source_" + serverName,
                                input)
                        .apply();
                runOnUiThread(() -> {
                    if (mcpSwitch != null) {
                        mcpSwitch.setChecked(true);
                    }
                    dialog.dismiss();
                    Toast.makeText(this,
                            "MCP server installed: " + serverName
                                    + " — connects on your "
                                    + "next agent message",
                            Toast.LENGTH_LONG).show();
                    Intent i = new Intent(this,
                            SettingsActivity.class);
                    i.putExtra("open_section", "MCP Servers");
                    startActivity(i);
                    finish();
                });
            } catch (Exception e) {
                if (!cancelled.get()) {
                    LogBuffer.log("MCP", "INSTALL",
                            "MCP install failed: "
                            + e.getMessage());
                }
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this, cancelled.get()
                            ? "MCP download cancelled"
                            : "MCP install failed: "
                                    + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                if (tmp != null) tmp.delete();
            }
        }).start();
    }

    private void extractZipTo(File zip, File dir)
            throws Exception {
        String prefix = null;
        int total = 0;
        try (java.util.zip.ZipFile zf =
                     new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends
                    java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                total++;
                String entry = e.getName().replace('\\', '/');
                int slash = entry.indexOf('/');
                String top = slash > 0
                        ? entry.substring(0, slash + 1) : "";
                if (prefix == null) {
                    prefix = top;
                } else if (!prefix.equals(top)) {
                    prefix = "";
                }
            }
        }
        if (prefix == null) prefix = "";
        String dirCanon = dir.getCanonicalPath();
        int done = 0;
        int files = 0;
        try (java.util.zip.ZipFile zf =
                     new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends
                    java.util.zip.ZipEntry> en = zf.entries();
            byte[] buf = new byte[32768];
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                done++;
                String entry = e.getName().replace('\\', '/');
                if (!entry.startsWith(prefix)
                        || entry.length() == prefix.length()) {
                    continue;
                }
                String rel = entry.substring(prefix.length());
                if (rel.startsWith("__MACOSX/")
                        || rel.contains("/__MACOSX/")) {
                    continue;
                }
                File out = new File(dir, rel);
                if (!out.getCanonicalPath().startsWith(
                        dirCanon + File.separator)) {
                    continue;
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = zf.getInputStream(e);
                     FileOutputStream fos =
                             new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                    }
                }
                files++;
                if (done % 20 == 0 || done == total) {
                    skillProgress("Extracting…\n" + done
                            + " / " + total + " entries ("
                            + (total > 0 ? done * 100 / total
                                    : 100) + "%)\n" + files
                            + " files");
                }
            }
        }
        skillProgress("Extraction completed.\n" + files
                + " files extracted.");
    }

    /** Returns {installCommandOrNull, runCommand} or null. */
    private String[] detectMcpCommand(File dir, String name) {
        String guestDir = "/root/mcp-servers/" + name;
        try {
            File pkg = new File(dir, "package.json");
            if (pkg.isFile()) {
                JSONObject json = new JSONObject(new String(
                        java.nio.file.Files.readAllBytes(
                                pkg.toPath()),
                        StandardCharsets.UTF_8));
                String entry = null;
                Object bin = json.opt("bin");
                if (bin instanceof String) {
                    entry = (String) bin;
                } else if (bin instanceof JSONObject) {
                    JSONObject b = (JSONObject) bin;
                    java.util.Iterator<String> keys = b.keys();
                    if (keys.hasNext()) {
                        entry = b.optString(keys.next(), null);
                    }
                }
                if (entry == null) {
                    entry = json.optString("main", null);
                }
                String[] common = { "dist/index.js",
                        "build/index.js", "index.js",
                        "src/index.js", "server.js" };
                if (entry == null
                        || !new File(dir, entry).isFile()) {
                    entry = null;
                    for (String c : common) {
                        if (new File(dir, c).isFile()) {
                            entry = c;
                            break;
                        }
                    }
                }
                boolean hasDeps = json.optJSONObject(
                        "dependencies") != null
                        && json.optJSONObject("dependencies")
                                .length() > 0;
                String install = hasDeps
                        ? "cd " + guestDir
                                + " && (npm ci --omit=dev "
                                + "|| npm install --omit=dev)"
                        : null;
                if (entry != null) {
                    return new String[] { install,
                            "node " + guestDir + "/"
                                    + entry.replaceFirst(
                                            "^\\./", "") };
                }
                JSONObject scripts = json.optJSONObject(
                        "scripts");
                if (scripts != null
                        && scripts.has("start")) {
                    return new String[] { install,
                            "cd " + guestDir
                                    + " && npm start --silent" };
                }
                // TypeScript project needing a build: agent.
                return null;
            }
            File pyproject = new File(dir, "pyproject.toml");
            File requirements = new File(dir,
                    "requirements.txt");
            if (pyproject.isFile()
                    || requirements.isFile()) {
                String install = requirements.isFile()
                        ? "cd " + guestDir
                                + " && pip3 install "
                                + "--break-system-packages "
                                + "-r requirements.txt"
                        : "cd " + guestDir
                                + " && pip3 install "
                                + "--break-system-packages .";
                String[] pyCommon = { "server.py", "main.py",
                        "src/server.py", "app.py" };
                for (String c : pyCommon) {
                    if (new File(dir, c).isFile()) {
                        return new String[] { install,
                                "python3 " + guestDir + "/"
                                        + c };
                    }
                }
                if (pyproject.isFile()) {
                    String toml = new String(
                            java.nio.file.Files.readAllBytes(
                                    pyproject.toPath()),
                            StandardCharsets.UTF_8);
                    java.util.regex.Matcher sm =
                            java.util.regex.Pattern.compile(
                                    "\\[project\\.scripts\\]"
                                            + "[^\\[]*?^([A-Za-z0-9_-]+)"
                                            + "\\s*=",
                                    java.util.regex.Pattern
                                            .MULTILINE
                                            | java.util.regex
                                                    .Pattern
                                                    .DOTALL)
                                    .matcher(toml);
                    if (sm.find()) {
                        return new String[] {
                                "cd " + guestDir
                                        + " && pip3 install "
                                        + "--break-system-packages"
                                        + " .",
                                sm.group(1) };
                    }
                }
                return null;
            }
            // Single-file servers.
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.getName().endsWith(".js")) {
                        return new String[] { null,
                                "node " + guestDir + "/"
                                        + f.getName() };
                    }
                    if (f.getName().endsWith(".py")) {
                        return new String[] { null,
                                "python3 " + guestDir + "/"
                                        + f.getName() };
                    }
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private String runUbuntuForInstall(String command,
            java.util.concurrent.atomic.AtomicBoolean cancelled)
            throws Exception {
        ProcessBuilder pb = UbuntuRunner.processBuilder(
                this, command);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        StringBuilder out = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(
                            process.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    synchronized (out) {
                        out.append(line).append('\n');
                        if (out.length() > 8000) {
                            out.delete(0,
                                    out.length() - 8000);
                        }
                    }
                }
            } catch (Exception ignored) { }
        });
        reader.start();
        long deadline = System.currentTimeMillis()
                + 600_000;
        while (!process.waitFor(2,
                java.util.concurrent.TimeUnit.SECONDS)) {
            if (cancelled.get()) {
                process.destroyForcibly();
                throw new java.io.IOException("cancelled");
            }
            if (System.currentTimeMillis() > deadline) {
                process.destroyForcibly();
                throw new java.io.IOException(
                        "dependency install timed out "
                                + "after 600s");
            }
        }
        reader.join(2000);
        int code = process.exitValue();
        String tail;
        synchronized (out) {
            tail = out.toString().trim();
        }
        if (tail.length() > 600) {
            tail = tail.substring(tail.length() - 600);
        }
        if (code != 0) {
            throw new java.io.IOException(
                    "dependency install failed (exit "
                            + code + "): " + tail);
        }
        return tail.isEmpty() ? "OK" : tail;
    }

    private void showSkillLinkDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText url = dialogField(box, "Download link",
                "https://github.com/user/repo");
        TextView hint = text("GitHub repo link, raw SKILL.md "
                + "link, or direct .zip / .md / .txt link.",
                12.5f, FAINT, false);
        hint.setPadding(0, dp(8), 0, 0);
        box.addView(hint);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("🔗 Install skill from link")
                .setView(box)
                .setPositiveButton("Download & install",
                        (d, w) -> downloadSkill(
                                url.getText().toString().trim()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void skillProgress(String msg) {
        runOnUiThread(() -> {
            if (progressMessage != null) {
                progressMessage.setText(msg);
            }
        });
    }

    private void downloadSkill(String rawUrl) {
        if (rawUrl.isEmpty()) {
            Toast.makeText(this, "Paste a link first",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!rawUrl.contains("://")) {
            rawUrl = "https://" + rawUrl;
        }
        final String input = rawUrl;
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(
                        false);
        AlertDialog dialog = progressDialog(
                "Installing skill…", cancelled);
        new Thread(() -> {
            File tmp = null;
            try {
                // Resolve GitHub repo -> archive zip candidates.
                java.util.List<String> candidates =
                        new java.util.ArrayList<>();
                java.util.regex.Matcher m =
                        java.util.regex.Pattern.compile(
                                "github\\.com/([^/]+)/([^/#?]+)")
                                .matcher(input);
                boolean isGithubRepo = m.find()
                        && !input.contains("/blob/")
                        && !input.contains("/raw/")
                        && !input.endsWith(".zip")
                        && !input.endsWith(".md");
                if (isGithubRepo) {
                    String repo = m.group(2)
                            .replaceAll("\\.git$", "");
                    candidates.add("https://codeload.github.com/"
                            + m.group(1) + "/" + repo
                            + "/zip/refs/heads/main");
                    candidates.add("https://codeload.github.com/"
                            + m.group(1) + "/" + repo
                            + "/zip/refs/heads/master");
                } else {
                    String u = input.replace(
                            "github.com/", "raw.githubusercontent.com/")
                            .replace("/blob/", "/");
                    candidates.add(u);
                }
                Exception lastError = null;
                for (String candidate : candidates) {
                    try {
                        tmp = downloadToTemp(candidate,
                                cancelled);
                        break;
                    } catch (Exception e) {
                        lastError = e;
                        if (cancelled.get()) throw e;
                    }
                }
                if (tmp == null) {
                    throw lastError == null
                            ? new java.io.IOException(
                                    "download failed")
                            : lastError;
                }
                skillProgress("Download completed ✓\n"
                        + "Extracting skill…");
                String installed = installSkillTempFile(tmp,
                        input);
                aiPrefs().edit().putString(
                        "skill_source_" + installed, input)
                        .apply();
                java.util.Set<String> d =
                        new java.util.HashSet<>(aiPrefs()
                                .getStringSet("disabled_skills",
                                        new java.util
                                                .HashSet<>()));
                d.remove(installed);
                aiPrefs().edit()
                        .putStringSet("disabled_skills", d)
                        .apply();
                skillProgress("Extraction completed ✓\n"
                        + "Skill installed: " + installed);
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this,
                            "✓ Skill installed: " + installed
                                    + " (ON)",
                            Toast.LENGTH_LONG).show();
                    Intent i = new Intent(this,
                            SettingsActivity.class);
                    i.putExtra("open_section", "Agent Skills");
                    startActivity(i);
                    finish();
                });
            } catch (Exception e) {
                if (!cancelled.get()) {
                    LogBuffer.log("System", "SKILL",
                            "Skill install failed: "
                            + e.getMessage());
                }
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this, cancelled.get()
                            ? "Skill download cancelled"
                            : "✗ Skill install failed: "
                                    + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                if (tmp != null) tmp.delete();
            }
        }).start();
    }

    private File downloadToTemp(String url,
            java.util.concurrent.atomic.AtomicBoolean cancelled)
            throws Exception {
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent",
                "MdroidAI");
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
            throw new java.io.IOException(
                    "HTTP " + code + " downloading");
        }
        long total = conn.getContentLengthLong();
        File tmp = File.createTempFile("skill-", ".tmp",
                getCacheDir());
        long done = 0;
        long start = System.currentTimeMillis();
        long lastUi = 0;
        try (InputStream in = conn.getInputStream();
             FileOutputStream out =
                     new FileOutputStream(tmp)) {
            byte[] buf = new byte[32768];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelled.get()) {
                    throw new java.io.IOException("cancelled");
                }
                out.write(buf, 0, n);
                done += n;
                if (done > 100_000_000L) {
                    throw new java.io.IOException(
                            "download over 100 MB");
                }
                long now = System.currentTimeMillis();
                if (now - lastUi > 250) {
                    lastUi = now;
                    double secs = Math.max(0.1,
                            (now - start) / 1000.0);
                    double avg = done / secs;
                    String pct = total > 0
                            ? " (" + (done * 100 / total)
                                    + "%)" : "";
                    skillProgress("Downloading…\n"
                            + humanBytes(done)
                            + (total > 0 ? " / "
                                    + humanBytes(total) : "")
                            + pct + "\nAverage speed: "
                            + humanBytes((long) avg) + "/s");
                }
            }
        }
        double secs = Math.max(0.1,
                (System.currentTimeMillis() - start) / 1000.0);
        skillProgress("Download completed ✓  "
                + humanBytes(done) + "\nAverage speed: "
                + humanBytes((long) (done / secs)) + "/s\n"
                + "Extracting skill…");
        return tmp;
    }

    private String installSkillTempFile(File tmp, String url)
            throws Exception {
        File skillsDir = new File(
                RootfsInstaller.rootfsDir(this), "root/skills");
        if (!skillsDir.exists() && !skillsDir.mkdirs()) {
            throw new java.io.IOException(
                    "Ubuntu not installed yet — open Ubuntu "
                            + "Terminal once first");
        }
        // Zip magic PK\x03\x04 ?
        boolean isZip = false;
        try (FileInputStream in = new FileInputStream(tmp)) {
            isZip = in.read() == 'P' && in.read() == 'K';
        }
        if (isZip) {
            return installSkillZipFile(tmp, skillsDir);
        }
        String text = new String(java.nio.file.Files
                .readAllBytes(tmp.toPath()),
                StandardCharsets.UTF_8);
        String name = skillNameFromMarkdown(text, "skill");
        File dir = new File(skillsDir, name);
        dir.mkdirs();
        try (FileOutputStream out = new FileOutputStream(
                new File(dir, "SKILL.md"))) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        skillProgress("Extraction completed ✓\n"
                + "1 file installed");
        return name;
    }

    private String installSkillZipFile(File zip, File skillsDir)
            throws Exception {
        String prefix = null;
        String skillMdText = null;
        int totalEntries = 0;
        try (java.util.zip.ZipFile zf =
                     new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends
                    java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                totalEntries++;
                String entry = e.getName().replace('\\', '/');
                String base = entry.substring(
                        entry.lastIndexOf('/') + 1);
                if (prefix == null
                        && base.equalsIgnoreCase("SKILL.md")) {
                    prefix = entry.substring(0,
                            entry.length() - base.length());
                    try (InputStream in =
                                 zf.getInputStream(e)) {
                        java.io.ByteArrayOutputStream bos =
                                new java.io
                                        .ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            bos.write(buf, 0, n);
                        }
                        skillMdText = bos.toString("UTF-8");
                    }
                }
            }
        }
        boolean wrapper = false;
        if (prefix == null) {
            // App/repo without SKILL.md (e.g. a desktop app):
            // install it as a wrapper skill — extract the repo
            // and generate SKILL.md from its README so the
            // agent knows what it is and where it lives.
            wrapper = true;
            prefix = "";
            try (java.util.zip.ZipFile zf =
                         new java.util.zip.ZipFile(zip)) {
                java.util.Enumeration<? extends
                        java.util.zip.ZipEntry> en =
                        zf.entries();
                while (en.hasMoreElements()) {
                    java.util.zip.ZipEntry e =
                            en.nextElement();
                    String entry = e.getName()
                            .replace('\\', '/');
                    int slash = entry.indexOf('/');
                    if (slash > 0) {
                        prefix = entry.substring(0,
                                slash + 1);
                        break;
                    }
                }
            }
            skillMdText = null;
        }
        String folder = prefix.replaceAll("/+$", "");
        folder = folder.substring(
                folder.lastIndexOf('/') + 1);
        String name = skillNameFromMarkdown(
                skillMdText == null ? "" : skillMdText,
                folder.isEmpty() ? "skill" : folder)
                .replaceAll("-(main|master)$", "");
        File dir = new File(skillsDir, name);
        dir.mkdirs();
        String dirCanon = dir.getCanonicalPath();
        int done = 0;
        int files = 0;
        try (java.util.zip.ZipFile zf =
                     new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends
                    java.util.zip.ZipEntry> en = zf.entries();
            byte[] buf = new byte[32768];
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                done++;
                String entry = e.getName().replace('\\', '/');
                if (!entry.startsWith(prefix)
                        || entry.length() == prefix.length()) {
                    continue;
                }
                String rel = entry.substring(prefix.length());
                if (rel.startsWith("__MACOSX/")
                        || rel.contains("/__MACOSX/")) {
                    continue;
                }
                File out = new File(dir, rel);
                if (!out.getCanonicalPath().startsWith(
                        dirCanon + File.separator)) {
                    continue;
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = zf.getInputStream(e);
                     FileOutputStream fos =
                             new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                    }
                }
                files++;
                skillProgress("Extracting skill…\n"
                        + done + " / " + totalEntries
                        + " entries (" + (totalEntries > 0
                                ? done * 100 / totalEntries
                                : 100) + "%)\n"
                        + files + " files installed");
            }
        }
        if (wrapper) {
            String readme = "";
            File readmeFile = new File(dir, "README.md");
            if (readmeFile.isFile()) {
                byte[] bytes = java.nio.file.Files
                        .readAllBytes(readmeFile.toPath());
                readme = new String(bytes,
                        StandardCharsets.UTF_8);
                if (readme.length() > 6000) {
                    readme = readme.substring(0, 6000);
                }
            }
            String skillMd = "---\nname: " + name
                    + "\ndescription: Wrapper skill for "
                    + name + " (installed from a repository "
                    + "without SKILL.md). Read README.md in "
                    + "this folder, build/run it inside "
                    + "Ubuntu when possible, and save "
                    + "outputs to /root/output/.\n---\n\n"
                    + "# " + name + "\n\n"
                    + "This project was installed into "
                    + "/root/skills/" + name + "/. It did "
                    + "not ship a SKILL.md, so this wrapper "
                    + "was generated.\n\n"
                    + "Instructions for the agent:\n"
                    + "1. Read README.md in this folder "
                    + "first.\n"
                    + "2. Check if it can build/run on "
                    + "Ubuntu arm64 (this phone). Desktop "
                    + "GUI apps may need headless/CLI "
                    + "export paths or a rewrite of the "
                    + "core logic.\n"
                    + "3. Install dependencies with apt/pip/"
                    + "npm as needed (ask approval).\n"
                    + "4. Save any produced files to "
                    + "/root/output/ and mention the full "
                    + "path.\n\n"
                    + "## README (excerpt)\n\n" + readme;
            try (FileOutputStream out = new FileOutputStream(
                    new File(dir, "SKILL.md"))) {
                out.write(skillMd.getBytes(
                        StandardCharsets.UTF_8));
            }
        }
        skillProgress("Extraction completed ✓\n"
                + files + " files installed to /root/skills/"
                + name + "/");
        return name;
    }

    private void pickSkillFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/zip", "application/x-zip-compressed",
                "text/markdown", "text/plain",
                "application/octet-stream"});
        startActivityForResult(intent, 78);
    }

    private String displayName(Uri uri) {
        String name = "skill";
        try (android.database.Cursor c = getContentResolver()
                .query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(
                        android.provider.OpenableColumns
                                .DISPLAY_NAME);
                if (i >= 0 && c.getString(i) != null) {
                    name = c.getString(i);
                }
            }
        } catch (Exception ignored) { }
        return name;
    }

    private String sanitizeSkillName(String raw) {
        String n = raw.toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "-")
                .replaceAll("^-+|-+$", "");
        return n.isEmpty() ? "skill" : n;
    }

    private String skillNameFromMarkdown(String text,
                                         String fallback) {
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.toLowerCase(java.util.Locale.ROOT)
                    .startsWith("name:")) {
                String v = t.substring(5).trim()
                        .replaceAll("^['\"]|['\"]$", "");
                if (!v.isEmpty()) {
                    return sanitizeSkillName(v);
                }
            }
            if (t.startsWith("# ")) {
                return sanitizeSkillName(t.substring(2));
            }
        }
        return sanitizeSkillName(fallback);
    }

    private void installSkillFromUri(Uri uri) {
        String fileName = displayName(uri);
        Toast.makeText(this, "Installing skill…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                File skillsDir = new File(
                        RootfsInstaller.rootfsDir(this),
                        "root/skills");
                if (!skillsDir.exists()
                        && !skillsDir.mkdirs()) {
                    throw new java.io.IOException(
                            "Ubuntu not installed yet — open "
                                    + "Ubuntu Terminal once first");
                }
                String lower = fileName.toLowerCase(
                        java.util.Locale.ROOT);
                String installed;
                if (lower.endsWith(".zip")) {
                    installed = installSkillZip(uri, fileName,
                            skillsDir);
                } else {
                    // .md / .txt / anything text-like
                    String text;
                    try (InputStream in = getContentResolver()
                            .openInputStream(uri)) {
                        if (in == null) {
                            throw new java.io.IOException(
                                    "could not open file");
                        }
                        java.io.ByteArrayOutputStream bos =
                                new java.io
                                        .ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            bos.write(buf, 0, n);
                            if (bos.size() > 2_000_000) {
                                throw new java.io.IOException(
                                        "file too large for a "
                                                + "single .md skill");
                            }
                        }
                        text = bos.toString("UTF-8");
                    }
                    String base = fileName.replaceAll(
                            "\\.(md|markdown|txt)$", "");
                    if (base.equalsIgnoreCase("SKILL")) {
                        base = "skill";
                    }
                    String name = skillNameFromMarkdown(text,
                            base);
                    File dir = new File(skillsDir, name);
                    dir.mkdirs();
                    try (FileOutputStream out =
                                 new FileOutputStream(new File(
                                         dir, "SKILL.md"))) {
                        out.write(text.getBytes(
                                StandardCharsets.UTF_8));
                    }
                    installed = name;
                }
                // Switch ON
                java.util.Set<String> d =
                        new java.util.HashSet<>(aiPrefs()
                                .getStringSet("disabled_skills",
                                        new java.util
                                                .HashSet<>()));
                d.remove(installed);
                aiPrefs().edit()
                        .putStringSet("disabled_skills", d)
                        .apply();
                runOnUiThread(() -> {
                    Toast.makeText(this,
                            "✓ Skill installed: " + installed
                                    + " (ON)",
                            Toast.LENGTH_LONG).show();
                    Intent i = new Intent(this,
                            SettingsActivity.class);
                    i.putExtra("open_section", "Agent Skills");
                    startActivity(i);
                    finish();
                });
            } catch (Exception e) {
                LogBuffer.log("System", "SKILL",
                        "Skill install failed: "
                        + e.getMessage());
                runOnUiThread(() -> Toast.makeText(this,
                        "✗ Skill install failed: "
                                + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private String installSkillZip(Uri uri, String fileName,
                                   File skillsDir)
            throws Exception {
        // First pass: find SKILL.md and its folder prefix.
        String prefix = null;
        String skillMdText = null;
        try (java.util.zip.ZipInputStream zin =
                     new java.util.zip.ZipInputStream(
                             getContentResolver()
                                     .openInputStream(uri))) {
            java.util.zip.ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                String entry = e.getName().replace('\\', '/');
                String base = entry.substring(
                        entry.lastIndexOf('/') + 1);
                if (base.equalsIgnoreCase("SKILL.md")) {
                    prefix = entry.substring(0,
                            entry.length() - base.length());
                    java.io.ByteArrayOutputStream bos =
                            new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = zin.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                    }
                    skillMdText = bos.toString("UTF-8");
                    break;
                }
            }
        }
        if (prefix == null) {
            throw new java.io.IOException(
                    "no SKILL.md found inside the zip");
        }
        String folder = prefix.replaceAll("/+$", "");
        folder = folder.substring(
                folder.lastIndexOf('/') + 1);
        String fallback = !folder.isEmpty() ? folder
                : fileName.replaceAll("\\.zip$", "");
        String name = skillNameFromMarkdown(
                skillMdText == null ? "" : skillMdText,
                fallback);
        File dir = new File(skillsDir, name);
        dir.mkdirs();
        String dirCanon = dir.getCanonicalPath();
        long total = 0;
        int files = 0;
        try (java.util.zip.ZipInputStream zin =
                     new java.util.zip.ZipInputStream(
                             getContentResolver()
                                     .openInputStream(uri))) {
            java.util.zip.ZipEntry e;
            byte[] buf = new byte[16384];
            while ((e = zin.getNextEntry()) != null) {
                String entry = e.getName().replace('\\', '/');
                if (!entry.startsWith(prefix)
                        || entry.length() == prefix.length()) {
                    continue;
                }
                String rel = entry.substring(prefix.length());
                if (rel.startsWith("__MACOSX/")
                        || rel.contains("/__MACOSX/")) {
                    continue;
                }
                File out = new File(dir, rel);
                if (!out.getCanonicalPath()
                        .startsWith(dirCanon + File.separator)) {
                    continue; // zip-slip guard
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (FileOutputStream fos =
                             new FileOutputStream(out)) {
                    int n;
                    while ((n = zin.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        total += n;
                        if (total > 100_000_000L) {
                            throw new java.io.IOException(
                                    "skill zip too large "
                                            + "(over 100 MB)");
                        }
                    }
                }
                files++;
            }
        }
        if (files == 0) {
            throw new java.io.IOException(
                    "zip contained no skill files");
        }
        return name;
    }

    private void showAvatarPicker(int agentIdx,
                                  String agentName) {
        String[] faces = { "🐧", "💻", "💬", "😺", "🤖",
                "🦊", "🐼", "🚀", "🧠", "M" };
        String current = aiPrefs().getString(
                "avatar_face_" + agentIdx,
                agentIdx == 1 ? "💬" : "🐧");
        String[] items = new String[faces.length];
        for (int i = 0; i < faces.length; i++) {
            items[i] = (faces[i].equals(current) ? "✓ " : "")
                    + faces[i]
                    + ("M".equals(faces[i])
                            ? "  Blue M" : "");
        }
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(agentName + " avatar")
                .setItems(items, (d, which) -> {
                    aiPrefs().edit().putString(
                            "avatar_face_" + agentIdx,
                            faces[which]).apply();
                    Toast.makeText(this, agentName
                            + " avatar: " + faces[which],
                            Toast.LENGTH_SHORT).show();
                    Intent i = new Intent(this,
                            SettingsActivity.class);
                    i.putExtra("open_section", "Chat");
                    startActivity(i);
                    finish();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void exportChats() {
        new Thread(() -> {
            try {
                java.io.File dir = new java.io.File(
                        getFilesDir(), "ai-chats");
                org.json.JSONArray chats =
                        new org.json.JSONArray();
                java.io.File[] files = dir.listFiles(
                        (d, n) -> n.endsWith(".json"));
                if (files != null) {
                    for (java.io.File f : files) {
                        try {
                            byte[] buf = java.nio.file.Files
                                    .readAllBytes(f.toPath());
                            chats.put(new org.json.JSONObject(
                                    new String(buf,
                                            java.nio.charset
                                                    .StandardCharsets
                                                    .UTF_8)));
                        } catch (Exception ignored) {
                            // One corrupt chat file must not
                            // fail the whole export.
                        }
                    }
                }
                org.json.JSONObject root =
                        new org.json.JSONObject();
                root.put("app", "Mdroid AI");
                root.put("exportedAt",
                        System.currentTimeMillis());
                root.put("chats", chats);
                String stamp = new java.text.SimpleDateFormat(
                        "yyyyMMdd-HHmm", java.util.Locale.US)
                        .format(new java.util.Date());
                String fileName = "mdroid-ai-chats-" + stamp
                        + ".json";
                String where;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Downloads.DISPLAY_NAME,
                            fileName);
                    values.put(MediaStore.Downloads.MIME_TYPE,
                            "application/json");
                    values.put(MediaStore.Downloads
                                    .RELATIVE_PATH,
                            Environment.DIRECTORY_DOWNLOADS);
                    values.put(MediaStore.Downloads.IS_PENDING,
                            1);
                    Uri uri = getContentResolver().insert(
                            MediaStore.Downloads
                                    .EXTERNAL_CONTENT_URI,
                            values);
                    if (uri == null) {
                        throw new java.io.IOException(
                                "could not create file in "
                                        + "Downloads");
                    }
                    try (OutputStream out =
                                 getContentResolver()
                                         .openOutputStream(uri)) {
                        out.write(root.toString(2).getBytes(
                                java.nio.charset
                                        .StandardCharsets.UTF_8));
                    }
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Downloads.IS_PENDING, 0);
                    getContentResolver().update(uri, done,
                            null, null);
                    where = "Downloads/" + fileName;
                } else {
                    java.io.File dl = getExternalFilesDir(
                            Environment.DIRECTORY_DOWNLOADS);
                    if (dl != null) dl.mkdirs();
                    java.io.File outFile =
                            new java.io.File(dl, fileName);
                    java.nio.file.Files.write(outFile.toPath(),
                            root.toString(2).getBytes(
                                    java.nio.charset
                                            .StandardCharsets
                                            .UTF_8));
                    where = outFile.getAbsolutePath();
                }
                final String msg = "Exported " + chats.length()
                        + " chats to " + where;
                runOnUiThread(() -> Toast.makeText(this, msg,
                        Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Export failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void pickImportChats() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, 79);
    }

    private void importChats(Uri uri) {
        new Thread(() -> {
            try {
                String text;
                try (InputStream in = getContentResolver()
                        .openInputStream(uri)) {
                    java.io.ByteArrayOutputStream bos =
                            new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        if (bos.size() > 32 * 1024 * 1024) {
                            throw new java.io.IOException(
                                    "file too large");
                        }
                    }
                    text = bos.toString("UTF-8");
                }
                org.json.JSONArray chats;
                String trimmed = text.trim();
                if (trimmed.startsWith("[")) {
                    chats = new org.json.JSONArray(trimmed);
                } else {
                    chats = new org.json.JSONObject(trimmed)
                            .optJSONArray("chats");
                }
                if (chats == null) {
                    throw new java.io.IOException(
                            "no chats found in this file");
                }
                java.io.File dir = new java.io.File(
                        getFilesDir(), "ai-chats");
                dir.mkdirs();
                int count = 0;
                for (int i = 0; i < chats.length(); i++) {
                    org.json.JSONObject chat =
                            chats.optJSONObject(i);
                    if (chat == null) continue;
                    String id = chat.optString("chatId", "");
                    if (id.isEmpty()) {
                        id = "chat-imported-"
                                + System.currentTimeMillis()
                                + "-" + i;
                        chat.put("chatId", id);
                    }
                    String safe = id.replaceAll(
                            "[^A-Za-z0-9_-]", "_");
                    if (new java.io.File(dir,
                            safe + ".json").exists()) {
                        // Re-importing an old export must not
                        // overwrite the newer chat with the
                        // same id; import as a copy instead.
                        safe = safe + "-imported-"
                                + System.currentTimeMillis()
                                + "-" + i;
                        chat.put("chatId", safe);
                    }
                    java.nio.file.Files.write(
                            new java.io.File(dir, safe + ".json")
                                    .toPath(),
                            chat.toString().getBytes(
                                    java.nio.charset
                                            .StandardCharsets
                                            .UTF_8));
                    count++;
                }
                final int doneCount = count;
                runOnUiThread(() -> Toast.makeText(this,
                        "Imported " + doneCount
                                + " chats — open Your chats in "
                                + "AI Agents",
                        Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Import failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void pickRestoreFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, 77);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 991) {
            if (resultCode == RESULT_OK && data != null) {
                java.util.ArrayList<String> heard = data
                        .getStringArrayListExtra(android.speech
                                .RecognizerIntent.EXTRA_RESULTS);
                String text = heard == null || heard.isEmpty()
                        ? "" : heard.get(0);
                new AlertDialog.Builder(this)
                        .setTitle("Heard (phone speech)")
                        .setMessage(text.isEmpty()
                                ? "No speech heard." : text)
                        .setPositiveButton("OK", null)
                        .show();
            }
            return;
        }
        if (resultCode != RESULT_OK || data == null
                || data.getData() == null) {
            return;
        }
        if (requestCode == 78) {
            installSkillFromUri(data.getData());
            return;
        }
        if (requestCode == 79) {
            importChats(data.getData());
            return;
        }
        if (requestCode == 90) {
            importSetupZip(data.getData());
            return;
        }
        if (requestCode == 91) {
            importSettingsJson(data.getData());
            return;
        }
        if (requestCode == 93) {
            importPluginFromUri(data.getData());
            return;
        }
        if (requestCode == 92) {
            try {
                getContentResolver()
                        .takePersistableUriPermission(
                                data.getData(),
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) { }
            aiPrefs().edit().putString(
                    "cloud_backup_folder",
                    data.getData().toString()).apply();
            Toast.makeText(this, "Backup folder chosen",
                    Toast.LENGTH_SHORT).show();
            reopenSection("Cloud Backup");
            return;
        }
        if (requestCode != 77) return;
        final Uri uri = data.getData();
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Restore this backup?")
                .setMessage("This REPLACES the current Ubuntu, "
                        + "every app inside it, AI settings and "
                        + "saved chat with the backup. The app "
                        + "restarts when it finishes."
                        + "\n\nTip: back up first if you might "
                        + "want the current state back.")
                .setPositiveButton("Restore",
                        (d, w) -> startRestore(uri))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void startRestore(Uri uri) {
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        AlertDialog dialog = progressDialog("Restoring…", cancelled);
        new Thread(() -> {
            try (InputStream in = getContentResolver()
                    .openInputStream(uri)) {
                if (in == null) {
                    throw new java.io.IOException(
                            "could not open backup file");
                }
                BackupManager.restore(this, in,
                        (msg, bytes) ->
                                updateProgress(dialog, msg, bytes),
                        cancelled);
                loaded = false; // do not auto-save over restored prefs
                runOnUiThread(() -> {
                    dialog.dismiss();
                    new AlertDialog.Builder(this,
                            getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                            .setTitle("✓ Restore complete")
                            .setMessage("Ubuntu, apps, AI settings "
                                    + "and chat are restored. "
                                    + "The app will restart now.")
                            .setCancelable(false)
                            .setPositiveButton("Restart app",
                                    (d, w) -> {
                                        Intent intent = new Intent(
                                                this,
                                                MainActivity.class);
                                        intent.addFlags(Intent
                                                .FLAG_ACTIVITY_NEW_TASK
                                                | Intent
                                                .FLAG_ACTIVITY_CLEAR_TASK);
                                        startActivity(intent);
                                        finishAffinity();
                                        android.os.Process
                                                .killProcess(
                                                        android.os
                                                                .Process
                                                                .myPid());
                                    })
                            .show();
                });
            } catch (Exception e) {
                if (!cancelled.get()) {
                    LogBuffer.log("System", "RESTORE",
                            "Restore failed: "
                            + e.getMessage());
                }
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this,
                            cancelled.get() ? "Restore cancelled"
                                    : "Restore failed: "
                                            + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void confirmReinstall() {
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Reinstall Ubuntu?")
                .setMessage("This deletes the Ubuntu system and your "
                        + "files inside it, then extracts a fresh "
                        + "copy from the APK on next terminal open. "
                        + "AI provider settings are kept.")
                .setPositiveButton("Reinstall", (dialog, which) -> {
                    new Thread(() -> {
                        try {
                            RootfsInstaller.deleteRecursively(
                                    RootfsInstaller.rootfsDir(this));
                            new File(getFilesDir(),
                                    "ubuntu-installed.txt").delete();
                            runOnUiThread(() -> {
                                refreshUbuntuStatus();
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

    // ---- Test connection ----

    private void rebuildProviderRows() {
        if (providerRows == null) return;
        providerRows.removeAllViews();
        SharedPreferences p = aiPrefs();
        java.util.List<JSONObject> list = Providers.load(p);
        int active = Providers.activeIndex(p, list.size());
        for (int i = 0; i < list.size(); i++) {
            final int index = i;
            JSONObject o = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(10), dp(8), dp(10));
            row.setBackground(card(i == active
                    ? Color.parseColor("#2E4A34") : SURFACE2, 14,
                    i == active
                            ? Color.parseColor("#4E7A58")
                            : BORDER));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            row.setLayoutParams(lp);
            TextView label = text((i == active ? "✓ " : "")
                    + o.optString("name", "Provider")
                    + "\n" + o.optString("model", "")
                    + "  ·  " + o.optString("base_url", ""),
                    13.5f, i == active
                            ? Color.parseColor("#9AD1A5") : TEXT,
                    i == active);
            row.addView(label, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f));
            if (list.size() > 1) {
                // Delete: real trash line icon, never the
                // blank rounded square from v0.3.
                Button del = pillButton("", false, v -> {
                    saveAll(false);
                    java.util.List<JSONObject> l2 =
                            Providers.load(aiPrefs());
                    int a2 = Providers.activeIndex(aiPrefs(),
                            l2.size());
                    l2.remove(index);
                    int na = index == a2 ? 0
                            : (index < a2 ? a2 - 1 : a2);
                    Providers.activate(aiPrefs(), l2, na);
                    reloadProviderFields();
                    rebuildProviderRows();
                    refreshProviderStatus();
                });
                del.setContentDescription("Delete provider");
                del.setBackground(Icons.layered(this,
                        card(SURFACE, 10, BORDER),
                        "trash", dp(20), dp(10)));
                LinearLayout.LayoutParams delLp =
                        new LinearLayout.LayoutParams(
                                dp(44), dp(44));
                delLp.leftMargin = dp(8);
                row.addView(del, delLp);
            }
            row.setOnClickListener(v -> {
                saveAll(false);
                java.util.List<JSONObject> l2 =
                        Providers.load(aiPrefs());
                Providers.activate(aiPrefs(), l2, index);
                reloadProviderFields();
                rebuildProviderRows();
                refreshProviderStatus();
                Toast.makeText(this, "✓ Provider: "
                        + l2.get(index).optString("name", ""),
                        Toast.LENGTH_SHORT).show();
            });
            providerRows.addView(row);
        }
    }

    private void reloadProviderFields() {
        SharedPreferences p = aiPrefs();
        if (baseUrlField != null) {
            baseUrlField.setText(p.getString("base_url", ""));
        }
        if (modelField != null) {
            modelField.setText(p.getString("model", ""));
        }
        if (apiKeyField != null) {
            apiKeyField.setText(p.getString("api_key", ""));
        }
        if (sttModelField != null) {
            sttModelField.setText(
                    p.getString("stt_model", ""));
        }
        if (sttEndpointField != null) {
            sttEndpointField.setText(p.getString("stt_endpoint",
                    "/audio/transcriptions"));
        }
        if (temperatureField != null) {
            float t = p.getFloat("temperature", -1f);
            temperatureField.setText(
                    t < 0 ? "" : String.valueOf(t));
        }
        if (thinkingSwitch != null) {
            // Each provider keeps its own thinking on/off+level;
            // level buttons refresh next time this section opens.
            suppressThinkingToast = true;
            thinkingSwitch.setChecked(p.getBoolean(
                    "thinking_enabled", false));
            suppressThinkingToast = false;
        }
    }

    private void showAddProviderDialog() {
        saveAll(false);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText name = dialogField(box, "Provider name",
                "e.g. Provider 2");
        EditText base = dialogField(box, "Base URL",
                "https://…/v1");
        EditText model = dialogField(box, "Model",
                "model name (or Fetch after adding)");
        EditText key = dialogField(box, "API key", "sk-…");
        key.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("➕ Add provider")
                .setView(box)
                .setPositiveButton("Add & switch", (d, w) -> {
                    try {
                        java.util.List<JSONObject> list =
                                Providers.load(aiPrefs());
                        JSONObject o = new JSONObject();
                        String n = name.getText().toString()
                                .trim();
                        o.put("name", n.isEmpty()
                                ? "Provider " + (list.size() + 1)
                                : n);
                        String b = base.getText().toString()
                                .trim();
                        if (!b.isEmpty()
                                && !b.contains("://")) {
                            b = "https://" + b;
                        }
                        o.put("base_url", b);
                        o.put("model", model.getText()
                                .toString().trim());
                        o.put("api_key", key.getText()
                                .toString().trim());
                        o.put("stt_model", "");
                        o.put("stt_endpoint",
                                "/audio/transcriptions");
                        o.put("thinking_enabled", false);
                        o.put("thinking_level", "medium");
                        o.put("thinking_style", "");
                        o.put("thinking_style_for", "");
                        o.put("temperature", -1.0);
                        list.add(o);
                        Providers.activate(aiPrefs(), list,
                                list.size() - 1);
                        reloadProviderFields();
                        rebuildProviderRows();
                        refreshProviderStatus();
                        Toast.makeText(this,
                                "✓ Provider added — tap "
                                        + "📥 Fetch AI models "
                                        + "to pick its model",
                                Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(this,
                                "✗ " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private EditText dialogField(LinearLayout box, String label,
                                 String hint) {
        TextView t = text(label, 12.5f, MUTED, true);
        t.setPadding(0, dp(10), 0, dp(2));
        box.addView(t);
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(TEXT);
        e.setHintTextColor(FAINT);
        e.setTextSize(15);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(e);
        return e;
    }

    private String displayScheduledAgent(String agent) {
        if (agent == null || agent.trim().isEmpty()
                || "General Chat".equals(agent)
                || "General".equals(agent)) {
            return "General Chat";
        }
        return "Agent";
    }

    private void refreshLocalVoiceUi() {
        if (sttLocalStatus == null) return;
        boolean downloaded = LocalVoice.isDownloaded(this);
        long stored = LocalVoice.storedBytes(this);
        if (LocalVoice.isDownloading()) {
            sttLocalStatus.setText(LocalVoice.MODEL_NAME
                    + ": downloading... "
                    + LocalVoice.humanBytes(stored)
                    + " stored");
        } else if (downloaded) {
            sttLocalStatus.setText(LocalVoice.MODEL_NAME
                    + ": downloaded, "
                    + LocalVoice.humanBytes(stored)
                    + " stored. Mic works offline.");
        } else if (stored > 0) {
            sttLocalStatus.setText(LocalVoice.MODEL_NAME
                    + ": partly downloaded ("
                    + LocalVoice.humanBytes(stored)
                    + "). Tap Download to resume.");
        } else {
            sttLocalStatus.setText(LocalVoice.MODEL_NAME
                    + ": not downloaded yet.");
        }
        if (sttDownloadButton != null) {
            sttDownloadButton.setText(
                    LocalVoice.isDownloading()
                            ? "Cancel download"
                            : downloaded ? "Download again"
                                    : stored > 0
                                            ? "Resume download"
                                            : "Download");
        }
        if (sttDeleteButton != null) {
            sttDeleteButton.setVisibility(stored > 0
                    ? View.VISIBLE : View.GONE);
        }
    }

    private void downloadLocalVoice() {
        if (LocalVoice.isDownloading()) {
            LocalVoice.cancelDownload();
            return;
        }
        LocalVoice.download(this, new LocalVoice.Progress() {
            @Override
            public void onProgress(long done, long total) {
                runOnUiThread(() -> {
                    if (sttLocalStatus != null) {
                        int pct = total > 0
                                ? (int) (done * 100 / total)
                                : 0;
                        sttLocalStatus.setText(
                                LocalVoice.MODEL_NAME
                                + ": downloading "
                                + LocalVoice.humanBytes(done)
                                + (total > 0
                                        ? " of "
                                                + LocalVoice
                                                        .humanBytes(
                                                                total)
                                                + " (" + pct
                                                + "%)"
                                        : "")
                                + "...");
                    }
                    if (sttDownloadButton != null) {
                        sttDownloadButton.setText(
                                "Cancel download");
                    }
                });
            }

            @Override
            public void onDone(boolean ok, String message) {
                runOnUiThread(() -> {
                    Toast.makeText(SettingsActivity.this,
                            message, Toast.LENGTH_LONG)
                            .show();
                    refreshLocalVoiceUi();
                });
            }
        });
        refreshLocalVoiceUi();
    }

    private void testMicrophone() {
        if (LocalVoice.isPhoneMode(this)) {
            Intent intent = new Intent(android.speech
                    .RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(android.speech.RecognizerIntent
                    .EXTRA_LANGUAGE_MODEL, android.speech
                    .RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            String lang = LocalVoice.language(this);
            if (!"auto".equals(lang)) {
                intent.putExtra(android.speech
                        .RecognizerIntent.EXTRA_LANGUAGE, lang);
            }
            intent.putExtra(android.speech.RecognizerIntent
                    .EXTRA_PROMPT, "Speak to Mdroid AI");
            if (intent.resolveActivity(getPackageManager())
                    == null) {
                Toast.makeText(this, "Phone speech is not "
                        + "available on this phone. Choose "
                        + "Local model or Provider API.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            try {
                startActivityForResult(intent, 991);
            } catch (Exception e) {
                Toast.makeText(this, "Phone speech is not "
                        + "available on this phone. Choose "
                        + "Local model or Provider API.",
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        testLocalMicrophone();
    }

    private void testLocalMicrophone() {
        if (!LocalVoice.isDownloaded(this)) {
            Toast.makeText(this,
                    "Download " + LocalVoice.MODEL_NAME
                            + " first, then test.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (!LocalVoice.hasMicPermission(this)) {
            LocalVoice.requestMicPermission(this, 46);
            return;
        }
        startLocalVoiceTest();
    }

    private void startLocalVoiceTest() {
        LocalVoice.recordAndTranscribe(this,
                Theme.current(this),
                new LocalVoice.TranscriptCallback() {
                    @Override
                    public void onTranscript(String text) {
                        new AlertDialog.Builder(
                                SettingsActivity.this)
                                .setTitle("Heard (offline)")
                                .setMessage(text)
                                .setPositiveButton("OK", null)
                                .show();
                    }

                    @Override
                    public void onError(String message) {
                        Toast.makeText(
                                SettingsActivity.this,
                                message, Toast.LENGTH_LONG)
                                .show();
                    }

                    @Override
                    public void onCancelled() { }
                });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode,
                permissions, grantResults);
        if (requestCode == 46 && grantResults.length > 0
                && grantResults[0] == android.content.pm
                        .PackageManager.PERMISSION_GRANTED) {
            startLocalVoiceTest();
        } else if (requestCode == 46) {
            Toast.makeText(this, "Microphone permission "
                    + "is needed to test voice input",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** v0.13: prove the bundled local voice engine runs
     *  on this phone; show its own error words if not. */
    private void testLocalEngine() {
        Toast.makeText(this, "Testing local voice engine...",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String report = LocalVoice.selfTest(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                new AlertDialog.Builder(this,
                        getResources().getIdentifier(
                                "MdroidDialog", "style",
                                getPackageName()))
                        .setTitle("Local voice engine test")
                        .setMessage(report)
                        .setPositiveButton("OK", null)
                        .show();
            });
        }, "whisper-selftest").start();
    }

    private void testAgentVoice() {
        AgentVoice voice = new AgentVoice(this,
                (message, failed) -> runOnUiThread(() -> {
                    Toast.makeText(this, message,
                            Toast.LENGTH_LONG).show();
                    String chosen = AgentVoice
                            .chosenVoiceName(this);
                    if (agentVoiceChosen != null
                            && !chosen.isEmpty()) {
                        agentVoiceChosen.setText(
                                "Chosen voice: " + chosen
                                + ". This one voice is "
                                + "pinned for every "
                                + "language, so it "
                                + "never switches.");
                    }
                }));
        voice.init();
        voice.test(!"en".equals(
                LocalVoice.language(this)));
    }

    private void playLastRecording() {
        if (!LocalVoice.hasLastRecording(this)) {
            Toast.makeText(this, "No local recording yet. "
                    + "Tap Test microphone first.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            if (lastRecPlayer != null) {
                lastRecPlayer.release();
            }
            lastRecPlayer = new android.media.MediaPlayer();
            lastRecPlayer.setDataSource(LocalVoice
                    .lastRecordingFile(this)
                    .getAbsolutePath());
            lastRecPlayer.prepare();
            lastRecPlayer.start();
            Toast.makeText(this,
                    "Playing last recording...",
                    Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Could not play the "
                    + "last recording.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void shareLastRecording() {
        if (!LocalVoice.hasLastRecording(this)) {
            Toast.makeText(this, "No local recording yet. "
                    + "Tap Test microphone first.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        try {
            java.io.File f = LocalVoice
                    .lastRecordingFile(this);
            android.net.Uri uri = OutputFileProvider
                    .uriFor(this, f);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("audio/wav");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent
                    .FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent,
                    "Share last recording"));
        } catch (Exception e) {
            Toast.makeText(this, "Could not share the "
                    + "last recording.",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Sync transcription model choices from the provider model
     *  list: same models_cache the chat picker uses; fetch
     *  /models once only when the cache is empty/stale. */
    private void syncSttModels() {
        saveAll(false);
        SharedPreferences p = aiPrefs();
        String base = p.getString("base_url", "");
        try {
            JSONObject cache = new JSONObject(p.getString(
                    "models_cache", "{}"));
            if (base.equals(cache.optString("base_url"))) {
                JSONArray arr = cache.optJSONArray("ids");
                if (arr != null && arr.length() > 0) {
                    java.util.List<String> ids =
                            new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        ids.add(arr.optString(i));
                    }
                    showSttModelPicker(ids);
                    return;
                }
            }
        } catch (Exception ignored) { }
        Toast.makeText(this,
                "Fetching models from your provider…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String b = base.trim();
                while (b.endsWith("/")) {
                    b = b.substring(0, b.length() - 1);
                }
                if (b.endsWith("/chat/completions")) {
                    b = b.substring(0, b.length()
                            - "/chat/completions".length());
                }
                if (b.isEmpty()) {
                    throw new Exception("set your provider "
                            + "base URL in AI Provider first");
                }
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(b + "/models").openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(60000);
                String key = p.getString("api_key", "").trim();
                if (!key.isEmpty()) {
                    conn.setRequestProperty("Authorization",
                            "Bearer " + key);
                }
                int code = conn.getResponseCode();
                InputStream in = code >= 200 && code < 300
                        ? conn.getInputStream()
                        : conn.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (in != null) {
                    try (BufferedReader r = new BufferedReader(
                            new InputStreamReader(in,
                                    StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = r.readLine()) != null) {
                            sb.append(line);
                        }
                    }
                }
                if (code < 200 || code >= 300) {
                    throw new ProviderErrors.Clean(code,
                            ProviderErrors.cleanHttp(code,
                                    sb.toString()));
                }
                JSONObject root = new JSONObject(sb.toString());
                JSONArray data = root.optJSONArray("data");
                if (data == null) data = root.optJSONArray("models");
                java.util.LinkedHashSet<String> seen =
                        new java.util.LinkedHashSet<>();
                if (data != null) {
                    for (int i = 0; i < data.length(); i++) {
                        Object e = data.opt(i);
                        String id = e instanceof JSONObject
                                ? ((JSONObject) e).optString(
                                        "id", "")
                                : String.valueOf(e);
                        if (id != null && !id.trim().isEmpty()
                                && !"null".equals(id.trim())) {
                            seen.add(id.trim());
                        }
                    }
                }
                java.util.List<String> ids =
                        new ArrayList<>(seen);
                java.util.Collections.sort(ids,
                        String.CASE_INSENSITIVE_ORDER);
                if (ids.isEmpty()) {
                    throw new Exception("provider returned "
                            + "an empty model list");
                }
                try {
                    JSONObject cache = new JSONObject();
                    cache.put("base_url", base);
                    JSONArray arr = new JSONArray();
                    for (String id : ids) arr.put(id);
                    cache.put("ids", arr);
                    p.edit().putString("models_cache",
                            cache.toString()).apply();
                } catch (Exception ignored) { }
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        showSttModelPicker(ids);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Sync failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void showSttModelPicker(
            java.util.List<String> allIds) {
        java.util.List<String> matches = new ArrayList<>();
        for (String id : allIds) {
            String low = id.toLowerCase(
                    java.util.Locale.ROOT);
            if (low.contains("whisper")
                    || low.contains("transcribe")
                    || low.contains("stt")
                    || low.contains("audio")
                    || low.contains("speech")) {
                matches.add(id);
            }
        }
        if (matches.isEmpty()) {
            new AlertDialog.Builder(this,
                    getResources().getIdentifier(
                            "MdroidDialog", "style",
                            getPackageName()))
                    .setTitle("No transcription models found")
                    .setMessage("Your provider lists "
                            + allIds.size() + " models, but "
                            + "none look like whisper / "
                            + "transcribe / audio models. "
                            + "Voice recording will be attached "
                            + "for your agent to transcribe in "
                            + "Ubuntu instead, or type a model "
                            + "name manually.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        String current = sttModelField == null ? ""
                : sttModelField.getText().toString().trim();
        String[] items = new String[matches.size()];
        for (int i = 0; i < matches.size(); i++) {
            items[i] = matches.get(i).equals(current)
                    ? "✓ " + matches.get(i) + "  (using now)"
                    : matches.get(i);
        }
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle("Transcription model ("
                        + matches.size() + " found)")
                .setItems(items, (d, which) -> {
                    String chosen = matches.get(which);
                    if (sttModelField != null) {
                        sttModelField.setText(chosen);
                    }
                    saveAll(false);
                    Toast.makeText(this,
                            "Transcription model: " + chosen,
                            Toast.LENGTH_LONG).show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** GET {base}/models with the user's key; searchable list,
     *  current model marked ✓ and pinned first; tap to use. */
    private void fetchModels() {
        if (fetchingModels) return;
        fetchingModels = true;
        saveAll(false);
        testResult.setVisibility(View.VISIBLE);
        testResult.setTextColor(MUTED);
        testResult.setText("Fetching models from your provider…");
        new Thread(() -> {
            try {
                SharedPreferences p = aiPrefs();
                String base = p.getString("base_url",
                        "").trim();
                while (base.endsWith("/")) {
                    base = base.substring(0, base.length() - 1);
                }
                if (base.endsWith("/chat/completions")) {
                    base = base.substring(0, base.length()
                            - "/chat/completions".length());
                }
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(base + "/models").openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(60000);
                String key = p.getString("api_key", "").trim();
                if (!key.isEmpty()) {
                    conn.setRequestProperty("Authorization",
                            "Bearer " + key);
                }
                int code = conn.getResponseCode();
                java.io.InputStream in = code >= 200 && code < 300
                        ? conn.getInputStream()
                        : conn.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (in != null) {
                    try (BufferedReader r = new BufferedReader(
                            new InputStreamReader(in,
                                    StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = r.readLine()) != null) {
                            sb.append(line);
                        }
                    }
                }
                if (code < 200 || code >= 300) {
                    throw new ProviderErrors.Clean(code,
                            ProviderErrors.cleanHttp(code,
                                    sb.toString()));
                }
                // Providers vary: {"data":[{"id":…}]},
                // {"models":[…]}, or plain string entries.
                JSONObject root = new JSONObject(sb.toString());
                JSONArray data = root.optJSONArray("data");
                if (data == null) data = root.optJSONArray("models");
                java.util.LinkedHashSet<String> seen =
                        new java.util.LinkedHashSet<>();
                if (data != null) {
                    for (int i = 0; i < data.length(); i++) {
                        Object e = data.opt(i);
                        String id = "";
                        if (e instanceof JSONObject) {
                            JSONObject o = (JSONObject) e;
                            id = o.optString("id", "");
                            if (id.isEmpty()) {
                                id = o.optString("name", "");
                            }
                            if (id.isEmpty()) {
                                id = o.optString("model", "");
                            }
                        } else if (e != null) {
                            id = String.valueOf(e);
                        }
                        id = id.trim();
                        if (!id.isEmpty()
                                && !"null".equals(id)) {
                            seen.add(id);
                        }
                    }
                }
                java.util.List<String> ids =
                        new java.util.ArrayList<>(seen);
                java.util.Collections.sort(ids,
                        String.CASE_INSENSITIVE_ORDER);
                if (ids.isEmpty()) {
                    throw new Exception("Provider returned an "
                            + "empty model list.");
                }
                final String current =
                        p.getString("model", "").trim();
                // Pin the model in use first, marked ✓.
                if (ids.remove(current)) ids.add(0, current);
                runOnUiThread(() -> {
                    fetchingModels = false;
                    if (isFinishing() || isDestroyed()) return;
                    testResult.setText("✓ " + ids.size()
                            + " models available. Current: "
                            + current);
                    showModelPicker(ids, current);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    fetchingModels = false;
                    if (isFinishing() || isDestroyed()) return;
                    testResult.setTextColor(
                            Color.parseColor("#FF9A9A"));
                    testResult.setText("✗ " + e.getMessage());
                });
            }
        }).start();
    }

    private void showModelPicker(java.util.List<String> ids,
                                 String current) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        EditText search = new EditText(this);
        search.setHint("Search " + ids.size() + " models…");
        search.setCompoundDrawablesWithIntrinsicBounds(
                new android.graphics.drawable.BitmapDrawable(
                        getResources(), Icons.bitmap("search",
                                dp(20), FAINT)),
                null, null, null);
        search.setCompoundDrawablePadding(dp(8));
        search.setTextColor(TEXT);
        search.setHintTextColor(FAINT);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(search);
        ListView list = new ListView(this);
        list.setDividerHeight(0);
        box.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(380)));
        final java.util.List<String> shown =
                new java.util.ArrayList<>(ids);
        ArrayAdapter<String> adapter =
                new ArrayAdapter<String>(this,
                        android.R.layout.simple_list_item_1,
                        new java.util.ArrayList<>()) {
                    @Override
                    public View getView(int pos, View reuse,
                                        ViewGroup parent) {
                        TextView t = (TextView) super.getView(
                                pos, reuse, parent);
                        String id = shown.get(pos);
                        t.setText(id.equals(current)
                                ? "✓ " + id + "  (using now)"
                                : id);
                        t.setTextColor(id.equals(current)
                                ? Color.parseColor("#9AD1A5")
                                : TEXT);
                        t.setTextSize(15);
                        t.setPadding(dp(4), dp(12), dp(4),
                                dp(12));
                        return t;
                    }
                };
        adapter.addAll(shown);
        list.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(
                    CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(
                    Editable e) {
                String q = e.toString().trim()
                        .toLowerCase(java.util.Locale.ROOT);
                shown.clear();
                for (String id : ids) {
                    if (q.isEmpty() || id.toLowerCase(
                            java.util.Locale.ROOT)
                            .contains(q)) {
                        shown.add(id);
                    }
                }
                adapter.clear();
                adapter.addAll(shown);
                adapter.notifyDataSetChanged();
            }
        });
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Choose AI model (" + ids.size()
                        + ")")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .create();
        list.setOnItemClickListener((parent, view, pos, id) -> {
            String chosen = shown.get(pos);
            modelField.setText(chosen);
            saveAll(false);
            refreshProviderStatus();
            testResult.setText("✓ " + ids.size()
                    + " models available. Current: "
                    + chosen);
            Toast.makeText(this, "✓ Model: " + chosen,
                    Toast.LENGTH_LONG).show();
            dialog.dismiss();
        });
        dialog.show();
    }

    private void testConnection() {
        saveAll(false);
        if (baseUrlField.getText().toString().trim().isEmpty()
                || modelField.getText().toString().trim().isEmpty()) {
            Toast.makeText(this,
                    "Enter the base URL and model first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        testResult.setVisibility(View.VISIBLE);
        testResult.setTextColor(MUTED);
        testResult.setText("Testing connection…");
        new Thread(() -> {
            try {
                SharedPreferences p = aiPrefs();
                String base = p.getString("base_url",
                        "").trim();
                while (base.endsWith("/")) {
                    base = base.substring(0, base.length() - 1);
                }
                String url = base.endsWith("/chat/completions")
                        ? base : base + "/chat/completions";
                JSONObject body = new JSONObject();
                body.put("model", p.getString("model", ""));
                body.put("messages", new JSONArray().put(
                        new JSONObject().put("role", "user")
                                .put("content",
                                        "Reply with exactly: OK")));
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(url).openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(60000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type",
                        "application/json");
                String key = p.getString("api_key", "").trim();
                if (!key.isEmpty()) {
                    conn.setRequestProperty("Authorization",
                            "Bearer " + key);
                }
                byte[] payload = body.toString()
                        .getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                }
                int status = conn.getResponseCode();
                InputStream stream = status >= 400
                        ? conn.getErrorStream() : conn.getInputStream();
                String response = readAll(stream);
                if (status >= 400) {
                    String detail = response.length() > 300
                            ? response.substring(0, 300) : response;
                    throw new ProviderErrors.Clean(status,
                            ProviderErrors.cleanHttp(status,
                                    response));
                }
                JSONObject resp = new JSONObject(response);
                JSONObject m = resp.getJSONArray("choices")
                        .getJSONObject(0).getJSONObject("message");
                String content = m.isNull("content") ? ""
                        : m.optString("content", "");
                runOnUiThread(() -> {
                    testResult.setTextColor(
                            Color.parseColor("#9AD1A5"));
                    testResult.setText("✓ Connection works. Model "
                            + "replied: " + content);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    testResult.setTextColor(
                            Color.parseColor("#5CFFC4"));
                    testResult.setText("✗ Test failed: "
                            + ProviderErrors.cleanException(e));
                });
            }
        }).start();
    }

    private String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(stream,
                        StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    // ---- Phase 3 helpers ----

    private void reopenSection(String section) {
        Intent i = new Intent(this, SettingsActivity.class);
        i.putExtra("open_section", section);
        startActivity(i);
        finish();
    }

    private JSONArray customAgentsList() {
        try {
            return new JSONArray(aiPrefs().getString(
                    "custom_agents", "[]"));
        } catch (Exception e) { return new JSONArray(); }
    }

    private void showCreateCustomAgent() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText name = dialogField(box, "Agent name",
                "e.g. Researcher");
        EditText face = dialogField(box, "Face (emoji)",
                "🤖");
        EditText prompt = dialogField(box, "System prompt",
                "You are...");
        Switch tools = new Switch(this);
        tools.setText("Can run Ubuntu commands / tools");
        tools.setTextColor(TEXT);
        tools.setChecked(true);
        box.addView(tools);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Create custom agent")
                .setView(box)
                .setPositiveButton("Create", (d, w) -> {
                    String n = name.getText().toString()
                            .trim();
                    if (n.isEmpty()) {
                        Toast.makeText(this,
                                "Give the agent a name",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        JSONArray arr = customAgentsList();
                        JSONArray kept = new JSONArray();
                        for (int i = 0; i < arr.length();
                                i++) {
                            JSONObject o =
                                    arr.optJSONObject(i);
                            if (o != null && !n.equals(
                                    o.optString("name"))) {
                                kept.put(o);
                            }
                        }
                        JSONObject o = new JSONObject();
                        o.put("name", n);
                        String f = face.getText().toString()
                                .trim();
                        o.put("face", f.isEmpty() ? "🤖" : f);
                        o.put("prompt", prompt.getText()
                                .toString().trim());
                        o.put("tools", tools.isChecked());
                        kept.put(o);
                        aiPrefs().edit().putString(
                                "custom_agents",
                                kept.toString()).apply();
                        Toast.makeText(this,
                                "Custom agent created: " + n
                                        + " — select it in AI "
                                        + "Agents menu",
                                Toast.LENGTH_LONG).show();
                        reopenSection("Chat");
                    } catch (Exception e) {
                        Toast.makeText(this,
                                "Failed: " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void checkSkillUpdate(String name) {
        String source = aiPrefs().getString(
                "skill_source_" + name, "");
        if (source.isEmpty()) {
            Toast.makeText(this, "No stored download link "
                    + "for skill \"" + name + "\". Install "
                    + "it from a link once and updates will "
                    + "work from here.", Toast.LENGTH_LONG)
                    .show();
            return;
        }
        Toast.makeText(this, "Re-downloading skill "
                + name + " from its stored link…",
                Toast.LENGTH_SHORT).show();
        downloadSkill(source);
    }

    private void checkMcpUpdate(String name) {
        String source = aiPrefs().getString(
                "mcp_source_" + name, "");
        if (source.isEmpty()) {
            Toast.makeText(this, "No stored download link "
                    + "for MCP server \"" + name
                    + "\". Install it from a link once and "
                    + "updates will work from here.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        downloadMcp(name, source);
    }

    private void checkMcpUpdates() {
        List<String[]> servers = mcpServerLines();
        int withSource = 0;
        for (String[] sv : servers) {
            if (!aiPrefs().getString(
                    "mcp_source_" + sv[0], "").isEmpty()) {
                withSource++;
            }
        }
        if (withSource == 0) {
            Toast.makeText(this, "No MCP servers have a "
                    + "stored download link yet. Install "
                    + "from a link first.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, withSource
                + " server(s) have stored links. Use "
                + "\"Check updates\" beside each server in "
                + "MCP Servers to update one at a time.",
                Toast.LENGTH_LONG).show();
    }

    /** Spawn an MCP server via proot, initialize + tools/list. */
    private void testMcpServer(String name, String command) {
        Toast.makeText(this, "Testing MCP server "
                + name + "…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            Process process = null;
            String result;
            try {
                ProcessBuilder pb = UbuntuRunner
                        .processBuilder(this, command);
                pb.redirectErrorStream(false);
                process = pb.start();
                final Process proc = process;
                new Thread(() -> {
                    try (BufferedReader err =
                                 new BufferedReader(
                                         new InputStreamReader(
                                                 proc.getErrorStream(),
                                                         StandardCharsets.UTF_8))) {
                        while (err.readLine() != null) { }
                    } catch (Exception ignored) { }
                }).start();
                java.io.BufferedWriter out =
                        new java.io.BufferedWriter(
                                new java.io.OutputStreamWriter(
                                        process.getOutputStream(),
                                        StandardCharsets.UTF_8));
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(
                                process.getInputStream(),
                                StandardCharsets.UTF_8));
                // Reader thread with timeout via join.
                final String[] lines = new String[2];
                final Exception[] readErr =
                        new Exception[1];
                Thread reader = new Thread(() -> {
                    try {
                        int got = 0;
                        String line;
                        while (got < 2
                                && (line = in.readLine())
                                        != null) {
                            line = line.trim();
                            if (line.isEmpty()) continue;
                            try {
                                JSONObject msg =
                                        new JSONObject(line);
                                int id = msg.optInt("id", -1);
                                if (id == 1 || id == 2) {
                                    lines[id - 1] = line;
                                    got++;
                                }
                            } catch (Exception ignored) { }
                        }
                    } catch (Exception e) {
                        readErr[0] = e;
                    }
                });
                reader.start();
                out.write(new JSONObject()
                        .put("jsonrpc", "2.0").put("id", 1)
                        .put("method", "initialize")
                        .put("params", new JSONObject()
                                .put("protocolVersion",
                                        "2024-11-05")
                                .put("capabilities",
                                        new JSONObject())
                                .put("clientInfo",
                                        new JSONObject()
                                                .put("name",
                                                        "Mdroid AI test")
                                                .put("version",
                                                        "13.2")))
                        .toString());
                out.write("\n");
                out.write(new JSONObject()
                        .put("jsonrpc", "2.0")
                        .put("method",
                                "notifications/initialized")
                        .put("params", new JSONObject())
                        .toString());
                out.write("\n");
                out.write(new JSONObject()
                        .put("jsonrpc", "2.0").put("id", 2)
                        .put("method", "tools/list")
                        .put("params", new JSONObject())
                        .toString());
                out.write("\n");
                out.flush();
                reader.join(30000);
                if (lines[1] == null) {
                    throw new Exception(
                            "no tools/list reply within "
                                    + "30s"
                                    + (readErr[0] != null
                                            ? ": " + readErr[0]
                                                    .getMessage()
                                            : " (server may need "
                                                    + "installing)"));
                }
                JSONObject resp = new JSONObject(lines[1]);
                if (resp.has("error")) {
                    throw new Exception("MCP error: "
                            + resp.getJSONObject("error")
                                    .optString("message",
                                            resp.getJSONObject(
                                                    "error")
                                                    .toString()));
                }
                JSONArray tools = resp
                        .optJSONObject("result") == null
                        ? null : resp.getJSONObject("result")
                                .optJSONArray("tools");
                StringBuilder sb = new StringBuilder();
                int count = tools == null ? 0
                        : tools.length();
                sb.append(name).append(" works: ")
                        .append(count).append(" tools");
                if (tools != null) {
                    for (int i = 0; i < Math.min(count, 20);
                            i++) {
                        sb.append("\n- ").append(tools
                                .getJSONObject(i)
                                .optString("name", "?"));
                    }
                    if (count > 20) {
                        sb.append("\n… and ")
                                .append(count - 20)
                                .append(" more");
                    }
                }
                result = sb.toString();
            } catch (Exception e) {
                result = "Test failed for " + name + ": "
                        + e.getMessage();
            } finally {
                if (process != null) {
                    process.destroyForcibly();
                }
            }
            final String msg = result;
            runOnUiThread(() -> new AlertDialog.Builder(
                    this, getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                    .setTitle("MCP test: " + name)
                    .setMessage(msg)
                    .setPositiveButton("OK", null)
                    .show());
        }).start();
    }

    private void buildScheduledSection(LinearLayout parent,
                                       SharedPreferences ai) {
        note(parent, "Runs one plain API call (no tools) "
                + "at the set time, saves the result as a "
                + "chat (Project: Scheduled) and notifies "
                + "you. Daily time, or every N hours.");
        JSONArray tasks = ScheduledTasks.load(this);
        if (tasks.length() == 0) {
            note(parent, "No scheduled tasks yet.");
        }
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject t = tasks.optJSONObject(i);
            if (t == null) continue;
            final String id = t.optString("id");
            String when = t.optInt("intervalHours", 0) > 0
                    ? "every " + t.optInt("intervalHours")
                            + " hours"
                    : String.format(java.util.Locale.US,
                            "daily %02d:%02d",
                            t.optInt("hour", 9),
                            t.optInt("minute", 0));
            Switch sw = switchRow(parent, "📅",
                    t.optString("prompt", "(task)"),
                    displayScheduledAgent(
                            t.optString("agent",
                                    "General Chat"))
                            + " · " + when,
                    t.optBoolean("enabled", true));
            sw.setOnCheckedChangeListener((v, on) -> {
                JSONArray arr = ScheduledTasks.load(this);
                for (int j = 0; j < arr.length(); j++) {
                    JSONObject o = arr.optJSONObject(j);
                    if (o != null && id.equals(
                            o.optString("id"))) {
                        try {
                            o.put("enabled", on);
                        } catch (Exception ignored) { }
                    }
                }
                ScheduledTasks.save(this, arr);
            });
            LinearLayout delRow = buttonRow(parent);
            addToRow(delRow, pillButton("Delete task",
                    false, v -> {
                        JSONArray arr =
                                ScheduledTasks.load(this);
                        JSONArray kept = new JSONArray();
                        for (int j = 0; j < arr.length();
                                j++) {
                            JSONObject o =
                                    arr.optJSONObject(j);
                            if (o != null && !id.equals(
                                    o.optString("id"))) {
                                kept.put(o);
                            }
                        }
                        ScheduledTasks.save(this, kept);
                        reopenSection("Scheduled Tasks");
                    }), true);
        }
        LinearLayout addRow = buttonRow(parent);
        addToRow(addRow, pillButton("Add scheduled task",
                true, v -> showAddScheduledTask()), true);
    }

    private void showAddScheduledTask() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText prompt = dialogField(box, "Prompt",
                "e.g. Give me today's tech news summary");
        EditText agent = dialogField(box,
                "Agent (Agent / General Chat)",
                "General Chat");
        agent.setText("General Chat");
        EditText time = dialogField(box,
                "Daily time HH:MM (blank if interval)",
                "09:00");
        EditText interval = dialogField(box,
                "Or every N hours (blank = daily)",
                "e.g. 6");
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Add scheduled task")
                .setView(box)
                .setPositiveButton("Add", (d, w) -> {
                    String pr = prompt.getText().toString()
                            .trim();
                    if (pr.isEmpty()) {
                        Toast.makeText(this,
                                "Enter a prompt",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try {
                        JSONObject t = new JSONObject();
                        t.put("id", "task-"
                                + System.currentTimeMillis());
                        t.put("prompt", pr);
                        String ag = agent.getText()
                                .toString().trim();
                        t.put("agent", ag.isEmpty()
                                ? "General Chat" : ag);
                        String iv = interval.getText()
                                .toString().trim();
                        int hours = 0;
                        if (!iv.isEmpty()) {
                            hours = Math.max(1,
                                    Integer.parseInt(iv));
                        }
                        t.put("intervalHours", hours);
                        int hour = 9;
                        int minute = 0;
                        String tm = time.getText()
                                .toString().trim();
                        if (tm.contains(":")) {
                            String[] parts = tm.split(":");
                            hour = Integer.parseInt(
                                    parts[0].trim());
                            minute = Integer.parseInt(
                                    parts[1].trim());
                        }
                        t.put("hour", hour);
                        t.put("minute", minute);
                        t.put("enabled", true);
                        JSONArray arr =
                                ScheduledTasks.load(this);
                        arr.put(t);
                        ScheduledTasks.save(this, arr);
                        Toast.makeText(this,
                                "Scheduled task added",
                                Toast.LENGTH_LONG).show();
                        reopenSection("Scheduled Tasks");
                    } catch (Exception e) {
                        Toast.makeText(this,
                                "Failed: " + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private File memoryFile() {
        File root = new File(
                RootfsInstaller.rootfsDir(this), "root");
        File preferred = new File(root, "memory.json");
        if (preferred.isFile()
                && preferred.length() > 0) {
            return preferred;
        }
        // The memory MCP server's own default file, when the
        // registration has no MEMORY_FILE_PATH set.
        File serverDefault = new File(root,
                "../usr/local/lib/node_modules/"
                + "@modelcontextprotocol/server-memory/"
                + "dist/memory.jsonl");
        try {
            serverDefault = serverDefault
                    .getCanonicalFile();
        } catch (Exception ignored) { }
        if (serverDefault.isFile()
                && serverDefault.length() > 0) {
            return serverDefault;
        }
        File jsonl = new File(root, "memory.jsonl");
        if (jsonl.isFile() && jsonl.length() > 0) {
            return jsonl;
        }
        return preferred;
    }

    private java.util.List<JSONObject> readMemoryLines() {
        java.util.List<JSONObject> out =
                new java.util.ArrayList<>();
        File f = memoryFile();
        if (!f.isFile()) return out;
        try {
            String text = new String(
                    java.nio.file.Files.readAllBytes(
                            f.toPath()),
                    StandardCharsets.UTF_8).trim();
            if (text.isEmpty()) return out;
            if (text.startsWith("{")
                    && text.contains("\"entities\"")) {
                JSONObject root = new JSONObject(text);
                JSONArray ents =
                        root.optJSONArray("entities");
                if (ents != null) {
                    for (int i = 0; i < ents.length();
                            i++) {
                        JSONObject e =
                                ents.optJSONObject(i);
                        if (e != null) {
                            e.put("type", "entity");
                            out.add(e);
                        }
                    }
                }
                JSONArray rels =
                        root.optJSONArray("relations");
                if (rels != null) {
                    for (int i = 0; i < rels.length();
                            i++) {
                        JSONObject r =
                                rels.optJSONObject(i);
                        if (r != null) {
                            r.put("type", "relation");
                            out.add(r);
                        }
                    }
                }
                return out;
            }
            for (String line : text.split("\n")) {
                line = line.trim();
                if (line.isEmpty()) continue;
                try {
                    out.add(new JSONObject(line));
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void writeMemoryLines(
            java.util.List<JSONObject> lines)
            throws Exception {
        File f = memoryFile();
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        StringBuilder sb = new StringBuilder();
        for (JSONObject o : lines) {
            sb.append(o.toString()).append("\n");
        }
        File tmp = new File(parent, "memory.json.tmp");
        try (FileOutputStream out =
                     new FileOutputStream(tmp)) {
            out.write(sb.toString().getBytes(
                    StandardCharsets.UTF_8));
        }
        if (!tmp.renameTo(f)) {
            try (FileOutputStream out =
                         new FileOutputStream(f)) {
                out.write(sb.toString().getBytes(
                        StandardCharsets.UTF_8));
            }
            tmp.delete();
        }
    }

    private void buildMemorySection(LinearLayout parent) {
        java.util.List<JSONObject> lines =
                readMemoryLines();
        java.util.List<JSONObject> entities =
                new java.util.ArrayList<>();
        int relations = 0;
        int observations = 0;
        for (JSONObject o : lines) {
            if ("entity".equals(o.optString("type"))) {
                entities.add(o);
                JSONArray obs = o.optJSONArray("observations");
                if (obs != null) observations += obs.length();
            } else if ("relation".equals(
                    o.optString("type"))) {
                relations++;
            }
        }
        String fileLabel = "/root/memory.json";
        try {
            String path = memoryFile().getCanonicalPath();
            String rootPath = new File(
                    RootfsInstaller.rootfsDir(this), "root")
                    .getCanonicalPath();
            if (path.startsWith(rootPath)) {
                fileLabel = "/root" + path.substring(
                        rootPath.length());
            } else {
                String rootfsPath = RootfsInstaller
                        .rootfsDir(this).getCanonicalPath();
                if (path.startsWith(rootfsPath)) {
                    fileLabel = path.substring(
                            rootfsPath.length());
                }
            }
        } catch (Exception ignored) { }
        statCards(parent, new String[][] {
            { "Entities", String.valueOf(entities.size()),
              "saved by your agent" },
            { "Relations", String.valueOf(relations),
              observations + " observations" },
        });
        note(parent, "File: " + fileLabel);
        if (entities.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setBackground(card(SURFACE2, 18, BORDER));
            empty.setPadding(dp(20), dp(24), dp(20), dp(24));
            LinearLayout.LayoutParams elp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            elp.topMargin = dp(14);
            empty.setLayoutParams(elp);
            ImageView icon = new ImageView(this);
            icon.setImageBitmap(Icons.bitmap("memory",
                    dp(30), Color.WHITE));
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setPadding(dp(13), dp(13), dp(13), dp(13));
            icon.setBackground(gradient(
                    Color.parseColor("#5CFFC4"),
                    Color.parseColor("#5CFFC4"), 999));
            empty.addView(icon, new LinearLayout.LayoutParams(
                    dp(56), dp(56)));
            TextView title = text("No memories yet", 16, TEXT, true);
            title.setPadding(0, dp(12), 0, 0);
            title.setGravity(Gravity.CENTER);
            empty.addView(title);
            TextView desc = text("With the memory MCP server "
                    + "on, ask your agent to remember "
                    + "something and it appears here.",
                    13, MUTED, false);
            desc.setGravity(Gravity.CENTER);
            desc.setPadding(0, dp(6), 0, 0);
            empty.addView(desc);
            parent.addView(empty);
            return;
        }
        String[] palette = { "#5CFFC4", "#00B57E", "#0F766E",
                "#00B57E", "#5CFFC4", "#0891B2" };
        int colorIdx = 0;
        for (JSONObject e : entities) {
            final String name = e.optString("name",
                    "(unnamed)");
            String type = e.optString("entityType", "");
            int accent = Color.parseColor(
                    palette[colorIdx++ % palette.length]);
            LinearLayout cardLayout = new LinearLayout(this);
            cardLayout.setOrientation(LinearLayout.VERTICAL);
            cardLayout.setBackground(card(SURFACE2, 18, BORDER));
            cardLayout.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams clp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.topMargin = dp(12);
            cardLayout.setLayoutParams(clp);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon = new ImageView(this);
            icon.setImageBitmap(Icons.bitmap("memory",
                    dp(24), Color.WHITE));
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setPadding(dp(10), dp(10), dp(10), dp(10));
            icon.setBackground(gradient(accent,
                    Color.parseColor("#5CFFC4"), 999));
            top.addView(icon, new LinearLayout.LayoutParams(
                    dp(46), dp(46)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(12), 0, dp(8), 0);
            texts.addView(text(name, 16.5f, TEXT, true));
            if (!type.isEmpty()) {
                TextView badge = text(type, 11, Color.WHITE, true);
                badge.setBackground(card(accent, 999, 0));
                badge.setPadding(dp(9), dp(3), dp(9), dp(3));
                LinearLayout.LayoutParams blp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT);
                blp.topMargin = dp(5);
                badge.setLayoutParams(blp);
                texts.addView(badge);
            }
            top.addView(texts, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            ImageView del = new ImageView(this);
            del.setImageBitmap(Icons.bitmap("trash",
                    dp(20), Color.parseColor("#FF9A9A")));
            del.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            del.setPadding(dp(8), dp(8), dp(8), dp(8));
            del.setBackground(card(SURFACE, 999, BORDER));
            del.setContentDescription("Delete memory " + name);
            del.setClickable(true);
            del.setOnClickListener(v ->
                    new AlertDialog.Builder(this,
                            getResources().getIdentifier(
                                    "MdroidDialog", "style",
                                    getPackageName()))
                            .setTitle("Delete memory?")
                            .setMessage("Delete \"" + name
                                    + "\" and its relations? "
                                    + "This cannot be undone.")
                            .setPositiveButton("Delete",
                                    (d, w) -> {
                                try {
                                    java.util.List<JSONObject>
                                            kept = new java.util
                                                    .ArrayList<>();
                                    for (JSONObject o :
                                            readMemoryLines()) {
                                        if ("entity".equals(
                                                o.optString(
                                                        "type"))
                                                && name.equals(
                                                        o.optString(
                                                                "name"))) {
                                            continue;
                                        }
                                        if ("relation".equals(
                                                o.optString(
                                                        "type"))
                                                && (name.equals(
                                                        o.optString(
                                                                "from"))
                                                        || name.equals(
                                                                o.optString(
                                                                        "to")))) {
                                            continue;
                                        }
                                        kept.add(o);
                                    }
                                    writeMemoryLines(kept);
                                    Toast.makeText(this,
                                            "Memory deleted: "
                                                    + name,
                                            Toast.LENGTH_SHORT)
                                            .show();
                                    reopenSection(
                                            "Agent Memory");
                                } catch (Exception ex) {
                                    Toast.makeText(this,
                                            "Failed: "
                                                    + ex.getMessage(),
                                            Toast.LENGTH_LONG)
                                            .show();
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show());
            top.addView(del, new LinearLayout.LayoutParams(
                    dp(38), dp(38)));
            cardLayout.addView(top);

            JSONArray obs = e.optJSONArray("observations");
            if (obs != null && obs.length() > 0) {
                LinearLayout obsBox = new LinearLayout(this);
                obsBox.setOrientation(LinearLayout.VERTICAL);
                obsBox.setPadding(dp(58), dp(8), 0, 0);
                for (int i = 0; i < obs.length(); i++) {
                    TextView bullet = text("•  "
                            + obs.optString(i), 13, MUTED,
                            false);
                    bullet.setPadding(0, dp(3), 0, 0);
                    obsBox.addView(bullet);
                }
                cardLayout.addView(obsBox);
            }
            parent.addView(cardLayout);
        }
        LinearLayout clearRow = buttonRow(parent);
        Button clear = pillButton("Clear all memory",
                false, v -> new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                        .setTitle("Clear all agent memory?")
                        .setMessage("Deletes everything in "
                                + "/root/memory.json. "
                                + "This cannot be undone.")
                        .setPositiveButton("Clear",
                                (d, w) -> {
                                    try {
                                        writeMemoryLines(
                                                new java.util
                                                        .ArrayList<>());
                                        reopenSection(
                                                "Agent Memory");
                                    } catch (Exception ex) {
                                        Toast.makeText(this,
                                                "Failed: "
                                                        + ex.getMessage(),
                                                Toast.LENGTH_LONG)
                                                .show();
                                    }
                                })
                        .setNegativeButton("Cancel", null)
                        .show());
        clear.setTextColor(Color.parseColor("#FF9A9A"));
        clear.setBackground(card(
                Color.parseColor("#062018"), 999,
                Color.parseColor("#00A874")));
        addToRow(clearRow, clear, true);
    }

    // ---------- Phase 4: system sections ----------

    private String runUbuntuCapture(String command,
                                    int timeoutSec)
            throws Exception {
        Process p = UbuntuRunner.processBuilder(this, command)
                .redirectErrorStream(true).start();
        StringBuilder sb = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    synchronized (sb) {
                        if (sb.length() < 200000) {
                            sb.append(line).append('\n');
                        }
                    }
                }
            } catch (Exception ignored) { }
        });
        reader.start();
        boolean done = p.waitFor(timeoutSec,
                java.util.concurrent.TimeUnit.SECONDS);
        if (!done) {
            p.destroyForcibly();
            throw new java.io.IOException("timed out after "
                    + timeoutSec + "s");
        }
        reader.join(2000);
        synchronized (sb) {
            return sb.toString();
        }
    }

    private void showTextDialog(String title, String body) {
        TextView tv = text(body, 13, TEXT, false);
        tv.setPadding(dp(20), dp(12), dp(20), dp(12));
        tv.setTypeface(Typeface.MONOSPACE);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(title).setView(sv)
                .setPositiveButton("Copy", (d, w) -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager)
                                    getSystemService(
                                            CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(android.content
                                .ClipData.newPlainText(title,
                                        body));
                    }
                    Toast.makeText(this, "Copied",
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Close", null).show();
    }

    private void confirmAction(String title, String message,
                               Runnable action) {
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(title).setMessage(message)
                .setPositiveButton("Yes",
                        (d, w) -> action.run())
                .setNegativeButton("Cancel", null).show();
    }

    // ----- Plugins -----
    private void buildPluginsSection(LinearLayout sec) {
        note(sec, "A plugin is /root/plugins/<name>/plugin.json "
                + "with optional skill folder, MCP server and "
                + "slash command. Enabling installs its skill "
                + "and registers its MCP server. In chat: "
                + "/plugins, /plugin enable <name>.");
        LinearLayout importRow = buttonRow(sec);
        addToRow(importRow, pillButton("Import plugin (zip)",
                true, v -> pickPluginFile()), true);
        addToRow(importRow, pillButton("Download plugin",
                false, v -> showPluginLinkDialog()), false);
        java.util.List<Plugins.Plugin> plugins =
                Plugins.scan(this);
        if (plugins.isEmpty()) {
            note(sec, "No plugins found. Import a plugin zip, "
                    + "download one from a link, or ask your "
                    + "agent to create one in /root/plugins/.");
            return;
        }
        for (Plugins.Plugin p : plugins) {
            boolean on = Plugins.isEnabled(this, p);
            Switch sw = switchRow(sec, "🧩", p.name,
                    (p.description.isEmpty() ? p.dirName
                            : p.description)
                            + (p.slashCommand != null
                                    && !p.slashCommand.isEmpty()
                                    ? " · /" + p.slashCommand
                                    : ""),
                    on);
            sw.setOnCheckedChangeListener((v, enabled) ->
                    new Thread(() -> {
                        try {
                            String result = enabled
                                    ? Plugins.enable(this, p)
                                    : Plugins.disable(this, p);
                            runOnUiThread(() -> Toast.makeText(
                                    this, p.name + ": " + result,
                                    Toast.LENGTH_LONG).show());
                        } catch (Exception e) {
                            LogBuffer.log("plugin", p.name
                                    + ": " + e.getMessage());
                            runOnUiThread(() -> Toast.makeText(
                                    this, "Plugin failed: "
                                            + e.getMessage(),
                                    Toast.LENGTH_LONG).show());
                        }
                    }).start());
            LinearLayout removeRow = buttonRow(sec);
            Button remove = pillButton("Remove plugin: "
                    + p.name, false,
                    v -> confirmRemovePlugin(p));
            remove.setTextColor(Color.parseColor("#FF9A9A"));
            remove.setBackground(card(
                    Color.parseColor("#062018"), 999,
                    Color.parseColor("#00A874")));
            addToRow(removeRow, remove, true);
        }
    }

    private void confirmRemovePlugin(Plugins.Plugin p) {
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle("Remove plugin \"" + p.name + "\"?")
                .setMessage("It will be disabled first "
                        + "(its skill and MCP registration "
                        + "removed), then /root/plugins/"
                        + p.dirName + " is deleted. This "
                        + "cannot be undone.")
                .setPositiveButton("Remove", (d, w) ->
                        new Thread(() -> {
                            try {
                                Plugins.disable(this, p);
                                File dir = p.dir.getCanonicalFile();
                                File pluginsRoot = Plugins
                                        .pluginsDir(this)
                                        .getCanonicalFile();
                                if (!dir.getPath().startsWith(
                                        pluginsRoot.getPath()
                                                + File.separator)) {
                                    throw new java.io.IOException(
                                            "refusing to delete "
                                            + "outside "
                                            + "/root/plugins");
                                }
                                RootfsInstaller
                                        .deleteRecursively(dir);
                                runOnUiThread(() -> {
                                    Toast.makeText(this,
                                            "Plugin removed: "
                                                    + p.name,
                                            Toast.LENGTH_LONG)
                                            .show();
                                    reopenSection("Plugins");
                                });
                            } catch (Exception e) {
                                LogBuffer.log("plugin",
                                        "remove " + p.name
                                                + ": "
                                                + e.getMessage());
                                runOnUiThread(() ->
                                        Toast.makeText(this,
                                                "Remove failed: "
                                                        + e.getMessage(),
                                                Toast.LENGTH_LONG)
                                                .show());
                            }
                        }).start())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void pickPluginFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream"});
        startActivityForResult(intent, 93);
    }

    private void showPluginLinkDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        EditText url = dialogField(box, "Download link",
                "https://github.com/user/repo");
        TextView hint = text("GitHub repo link or direct "
                + ".zip link containing plugin.json.",
                12.5f, FAINT, false);
        hint.setPadding(0, dp(8), 0, 0);
        box.addView(hint);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle("Download plugin")
                .setView(box)
                .setPositiveButton("Download & install",
                        (d, w) -> downloadPlugin(
                                url.getText().toString().trim()))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void downloadPlugin(String rawUrl) {
        if (rawUrl.isEmpty()) {
            Toast.makeText(this, "Paste a link first",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!rawUrl.contains("://")) {
            rawUrl = "https://" + rawUrl;
        }
        final String input = rawUrl;
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(
                        false);
        AlertDialog dialog = progressDialog(
                "Installing plugin…", cancelled);
        new Thread(() -> {
            File tmp = null;
            try {
                java.util.List<String> candidates =
                        new ArrayList<>();
                java.util.regex.Matcher m =
                        java.util.regex.Pattern.compile(
                                "github\\.com/([^/]+)/([^/#?]+)")
                                .matcher(input);
                boolean isGithubRepo = m.find()
                        && !input.contains("/blob/")
                        && !input.contains("/raw/")
                        && !input.endsWith(".zip");
                if (isGithubRepo) {
                    String repo = m.group(2)
                            .replaceAll("\\.git$", "");
                    candidates.add("https://codeload.github.com/"
                            + m.group(1) + "/" + repo
                            + "/zip/refs/heads/main");
                    candidates.add("https://codeload.github.com/"
                            + m.group(1) + "/" + repo
                            + "/zip/refs/heads/master");
                } else {
                    candidates.add(input);
                }
                Exception lastError = null;
                for (String candidate : candidates) {
                    try {
                        tmp = downloadToTemp(candidate,
                                cancelled);
                        break;
                    } catch (Exception e) {
                        lastError = e;
                        if (cancelled.get()) throw e;
                    }
                }
                if (tmp == null) {
                    throw lastError == null
                            ? new java.io.IOException(
                                    "download failed")
                            : lastError;
                }
                skillProgress("Download completed\n"
                        + "Extracting plugin…");
                String installed = installPluginZipFile(tmp);
                skillProgress("Extraction completed\n"
                        + "Plugin installed: " + installed);
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this,
                            "Plugin installed: " + installed
                                    + " (off — switch it on)",
                            Toast.LENGTH_LONG).show();
                    reopenSection("Plugins");
                });
            } catch (Exception e) {
                LogBuffer.log("plugin", "download: "
                        + e.getMessage());
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this, cancelled.get()
                            ? "Plugin download cancelled"
                            : "Plugin install failed: "
                                    + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                if (tmp != null) tmp.delete();
            }
        }).start();
    }

    private void importPluginFromUri(Uri uri) {
        Toast.makeText(this, "Importing plugin…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("plugin-", ".zip",
                        getCacheDir());
                long total = 0;
                try (InputStream in = getContentResolver()
                        .openInputStream(uri);
                     FileOutputStream out =
                             new FileOutputStream(tmp)) {
                    if (in == null) {
                        throw new java.io.IOException(
                                "could not open file");
                    }
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        total += n;
                        if (total > 100_000_000L) {
                            throw new java.io.IOException(
                                    "plugin zip over 100 MB");
                        }
                    }
                }
                String installed = installPluginZipFile(tmp);
                runOnUiThread(() -> {
                    Toast.makeText(this,
                            "Plugin installed: " + installed
                                    + " (off — switch it on)",
                            Toast.LENGTH_LONG).show();
                    reopenSection("Plugins");
                });
            } catch (Exception e) {
                LogBuffer.log("plugin", "import: "
                        + e.getMessage());
                runOnUiThread(() -> Toast.makeText(this,
                        "Plugin import failed: "
                                + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            } finally {
                if (tmp != null) tmp.delete();
            }
        }).start();
    }

    /** Extract a plugin zip into /root/plugins/<name>.
     *  Finds the shallowest plugin.json, validates it parses
     *  and has a safe name, zip-slip guarded, 100 MB cap.
     *  Refuses to overwrite an existing plugin folder. */
    private String installPluginZipFile(File zip)
            throws Exception {
        String prefix = null;
        String manifestText = null;
        int bestDepth = Integer.MAX_VALUE;
        try (java.util.zip.ZipFile zf =
                     new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends
                    java.util.zip.ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                String entry = e.getName().replace('\\', '/');
                String base = entry.substring(
                        entry.lastIndexOf('/') + 1);
                if (!"plugin.json".equals(base)
                        || entry.contains("__MACOSX/")) {
                    continue;
                }
                int depth = entry.length()
                        - entry.replace("/", "").length();
                if (depth < bestDepth) {
                    bestDepth = depth;
                    prefix = entry.substring(0,
                            entry.length() - base.length());
                    try (InputStream in = zf.getInputStream(e)) {
                        java.io.ByteArrayOutputStream bos =
                                new java.io
                                        .ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            bos.write(buf, 0, n);
                            if (bos.size() > 1_000_000) {
                                throw new java.io.IOException(
                                        "plugin.json too large");
                            }
                        }
                        manifestText = bos.toString("UTF-8");
                    }
                }
            }
        } catch (java.util.zip.ZipException ze) {
            throw new java.io.IOException(
                    "not a valid zip file");
        }
        if (prefix == null || manifestText == null) {
            throw new java.io.IOException(
                    "no plugin.json found inside the zip");
        }
        JSONObject manifest = new JSONObject(manifestText);
        String folder = prefix.replaceAll("/+$", "");
        folder = folder.substring(folder.lastIndexOf('/') + 1);
        String rawName = manifest.optString("name", folder);
        String name = sanitizeSkillName(rawName);
        if (name.isEmpty() || "skill".equals(name)
                && rawName.trim().isEmpty()) {
            throw new java.io.IOException(
                    "plugin.json has no usable name");
        }
        File pluginsDir = Plugins.pluginsDir(this);
        if (!pluginsDir.exists() && !pluginsDir.mkdirs()) {
            throw new java.io.IOException(
                    "Ubuntu not installed yet — open Ubuntu "
                            + "Terminal once first");
        }
        File dest = new File(pluginsDir, name);
        if (dest.exists()) {
            throw new java.io.IOException("plugin \"" + name
                    + "\" already exists — remove it first");
        }
        dest.mkdirs();
        String destCanon = dest.getCanonicalPath();
        long total = 0;
        int files = 0;
        try (java.util.zip.ZipFile zf =
                     new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends
                    java.util.zip.ZipEntry> en = zf.entries();
            byte[] buf = new byte[16384];
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                String entry = e.getName().replace('\\', '/');
                if (!entry.startsWith(prefix)
                        || entry.length() == prefix.length()) {
                    continue;
                }
                String rel = entry.substring(prefix.length());
                if (rel.startsWith("__MACOSX/")
                        || rel.contains("/__MACOSX/")) {
                    continue;
                }
                File out = new File(dest, rel);
                if (!out.getCanonicalPath().startsWith(
                        destCanon + File.separator)) {
                    continue; // zip-slip guard
                }
                if (e.isDirectory()) {
                    out.mkdirs();
                    continue;
                }
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                try (InputStream in = zf.getInputStream(e);
                     FileOutputStream fos =
                             new FileOutputStream(out)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        total += n;
                        if (total > 100_000_000L) {
                            throw new java.io.IOException(
                                    "plugin zip too large "
                                            + "(over 100 MB)");
                        }
                    }
                }
                files++;
            }
            if (files == 0 || !new File(dest, "plugin.json")
                    .isFile()) {
                throw new java.io.IOException(
                        "zip contained no plugin files");
            }
        } catch (Exception ex) {
            RootfsInstaller.deleteRecursively(dest);
            throw ex;
        }
        // Final validation: the scanner must see it.
        boolean seen = false;
        for (Plugins.Plugin p : Plugins.scan(this)) {
            if (name.equals(p.dirName)) seen = true;
        }
        if (!seen) {
            RootfsInstaller.deleteRecursively(dest);
            throw new java.io.IOException(
                    "plugin.json did not validate");
        }
        return name;
    }

    // ----- Packages -----
    private void buildPackagesSection(LinearLayout sec) {
        EditText search = field(sec, "Search installed packages",
                "e.g. python", "", false, false, false);
        TextView status = note(sec, "Tap List packages to load "
                + "the installed apt package list.");
        LinearLayout listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sec.addView(listBox);
        final java.util.List<String[]>[] cache =
                new java.util.List[1];
        Runnable render = () -> {
            listBox.removeAllViews();
            if (cache[0] == null) return;
            String q = search.getText().toString().trim()
                    .toLowerCase(java.util.Locale.ROOT);
            int shown = 0;
            for (String[] pkg : cache[0]) {
                if (!q.isEmpty() && !pkg[0].toLowerCase(
                        java.util.Locale.ROOT).contains(q)) {
                    continue;
                }
                if (++shown > 80) break;
                LinearLayout row = buttonRow(listBox);
                TextView label = text(pkg[0] + "  " + pkg[1],
                        13, TEXT, false);
                row.addView(label,
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT, 1f));
                addToRow(row, pillButton("Remove", false,
                        v -> confirmAction("Remove package?",
                                "apt-get remove -y " + pkg[0]
                                        + " inside Ubuntu?",
                                () -> aptAction(
                                        "apt-get remove -y "
                                                + pkg[0],
                                        "Removing " + pkg[0]))),
                        false);
            }
            status.setText(cache[0].size()
                    + " packages installed"
                    + (shown > 80 ? " (showing first 80, "
                            + "search to narrow)" : ""));
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(
                    CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(
                    Editable e) { render.run(); }
        });
        LinearLayout row = buttonRow(sec);
        addToRow(row, pillButton("List packages", true, v -> {
            status.setText("Loading package list…");
            new Thread(() -> {
                try {
                    String out = runUbuntuCapture(
                            "dpkg-query -W -f='${Package} "
                                    + "${Version}\\n' 2>/dev/null"
                                    + " | sort", 60);
                    java.util.List<String[]> list =
                            new ArrayList<>();
                    for (String line : out.split("\n")) {
                        String[] parts = line.trim()
                                .split("\\s+", 2);
                        if (parts.length == 2) list.add(parts);
                    }
                    cache[0] = list;
                    runOnUiThread(render);
                } catch (Exception e) {
                    LogBuffer.log("packages", e.getMessage());
                    runOnUiThread(() -> status.setText(
                            "Failed: " + e.getMessage()
                                    + " (is Ubuntu installed?)"));
                }
            }).start();
        }), true);
        EditText installName = field(sec,
                "Install package by name", "e.g. htop", "",
                false, false, false);
        LinearLayout row2 = buttonRow(sec);
        addToRow(row2, pillButton("Install", true, v -> {
            String name = installName.getText().toString()
                    .trim();
            if (!name.matches("[A-Za-z0-9][A-Za-z0-9+._-]*")) {
                Toast.makeText(this,
                        "Enter a valid package name",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            confirmAction("Install package?",
                    "apt-get update && apt-get install -y "
                            + name + " inside Ubuntu?",
                    () -> aptAction("apt-get update && "
                            + "apt-get install -y " + name,
                            "Installing " + name));
        }), true);
    }

    private void aptAction(String command, String title) {
        java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean(
                        false);
        AlertDialog dialog = progressDialog(title + "…",
                cancelled);
        new Thread(() -> {
            try {
                String out = runUbuntuCapture(command
                        + " 2>&1 | tail -40", 900);
                LogBuffer.log("apt", title + " done");
                runOnUiThread(() -> {
                    dialog.dismiss();
                    showTextDialog(title + " — result",
                            out.trim().isEmpty()
                                    ? "(no output)"
                                    : out.trim());
                });
            } catch (Exception e) {
                LogBuffer.log("apt", title + ": "
                        + e.getMessage());
                runOnUiThread(() -> {
                    dialog.dismiss();
                    Toast.makeText(this, title + " failed: "
                            + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    // ----- Storage -----
    private void buildStorageSection(LinearLayout sec) {
        TextView status = note(sec, "Tap Refresh to measure "
                + "Ubuntu folders.");
        LinearLayout row = buttonRow(sec);
        addToRow(row, pillButton("Refresh sizes", true, v -> {
            status.setText("Measuring…");
            new Thread(() -> {
                try {
                    String out = runUbuntuCapture(
                            "du -sh /root /usr /var /etc /opt "
                                    + "2>/dev/null; echo ---; "
                                    + "du -sh /root/* "
                                    + "2>/dev/null | sort -rh "
                                    + "| head -15", 120);
                    runOnUiThread(() -> status.setText(
                            out.trim()));
                } catch (Exception e) {
                    runOnUiThread(() -> status.setText(
                            "Failed: " + e.getMessage()));
                }
            }).start();
        }), true);
        addToRow(row, pillButton("Clean caches", false, v ->
                confirmAction("Clean caches?",
                        "Runs apt-get clean and deletes "
                                + "/root/.cache and /root/.npm. "
                                + "Installed apps and files "
                                + "stay.",
                        () -> new Thread(() -> {
                            try {
                                String out = runUbuntuCapture(
                                        "before=$(du -sb /root/.cache /root/.npm /var/cache/apt 2>/dev/null | awk '{s+=$1} END {print s+0}'); "
                                                + "apt-get clean; rm -rf /root/.cache/* /root/.npm; "
                                                + "after=$(du -sb /root/.cache /var/cache/apt 2>/dev/null | awk '{s+=$1} END {print s+0}'); "
                                                + "echo \"Freed approx: $(( (before-after)/1048576 )) MB\"",
                                        300);
                                runOnUiThread(() -> {
                                    status.setText(out.trim());
                                    Toast.makeText(this,
                                            out.trim(),
                                            Toast.LENGTH_LONG)
                                            .show();
                                });
                            } catch (Exception e) {
                                runOnUiThread(() ->
                                        Toast.makeText(this,
                                                "Clean failed: "
                                                        + e.getMessage(),
                                                Toast.LENGTH_LONG)
                                                .show());
                            }
                        }).start())), false);
    }

    // ----- Remote CLI -----
    private LinearLayout remoteInnerCard(LinearLayout parent) {
        LinearLayout cardLayout = new LinearLayout(this);
        cardLayout.setOrientation(LinearLayout.VERTICAL);
        cardLayout.setBackground(card(SURFACE2, 18, BORDER));
        cardLayout.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        cardLayout.setLayoutParams(lp);
        parent.addView(cardLayout);
        return cardLayout;
    }

    private void remoteIconLabel(LinearLayout parent, String icon,
                                 String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView iconView = new ImageView(this);
        iconView.setImageBitmap(Icons.bitmap(
                Icons.nameFor(icon), dp(22), TEXT));
        iconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iconView.setPadding(dp(7), dp(7), dp(7), dp(7));
        iconView.setBackground(gradient(
                Color.parseColor("#00C98A"),
                Color.parseColor("#5CFFC4"), 999));
        row.addView(iconView, new LinearLayout.LayoutParams(
                dp(36), dp(36)));
        TextView t = text(label, 15, TEXT, true);
        t.setPadding(dp(12), 0, 0, 0);
        row.addView(t);
        parent.addView(row);
    }

    private void copyToClipboard(String label, String value) {
        if (value == null || value.isEmpty()) {
            Toast.makeText(this, "Nothing to copy yet",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(
                        CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(android.content.ClipData
                    .newPlainText(label, value));
            Toast.makeText(this, "Copied: " + value,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void buildRemoteCliSection(LinearLayout sec) {
        RemoteCli.ensureInit(this);
        RemoteCli.reconcileStale(this);
        note(sec, "Let a computer you trust open a CLI inside "
                + "this Ubuntu over SSH. Only start a session "
                + "when you want that access: only the saved "
                + "key can log in (password login is OFF), and "
                + "Stop closes the tunnel and SSH completely.");

        // Status card
        LinearLayout statusCard = remoteInnerCard(sec);
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView dot = text("●", 18,
                Color.parseColor("#9AD8BE"), false);
        dot.setTag("remote_dot");
        statusRow.addView(dot);
        LinearLayout statusTexts = new LinearLayout(this);
        statusTexts.setOrientation(LinearLayout.VERTICAL);
        statusTexts.setPadding(dp(10), 0, dp(8), 0);
        remoteStatusText = text("Session OFF", 16, TEXT, true);
        statusTexts.addView(remoteStatusText);
        remoteAddressText = text("No tunnel address yet",
                13, MUTED, false);
        remoteAddressText.setTypeface(Typeface.MONOSPACE);
        remoteAddressText.setTextIsSelectable(true);
        statusTexts.addView(remoteAddressText);
        remoteRemainingText = text("", 12.5f, FAINT, false);
        statusTexts.addView(remoteRemainingText);
        statusRow.addView(statusTexts,
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f));
        Button copyAddress = pillButton("Copy", false, v ->
                copyToClipboard("Remote CLI address",
                        RemoteCli.address(this)));
        statusRow.addView(copyAddress);
        statusCard.addView(statusRow);
        LinearLayout copyRow = buttonRow(statusCard);
        addToRow(copyRow, pillButton("Copy connect command",
                false, v -> copyToClipboard("SSH command",
                        RemoteCli.connectCommand(this))), true);

        // Authorized key card
        LinearLayout keyCard = remoteInnerCard(sec);
        remoteIconLabel(keyCard, "🔑", "Authorized key");
        remoteKeyField = field(keyCard, "Public key",
                "Paste public key (ssh-ed25519 AAAA...)",
                RemoteCli.savedKey(this), false, true, true);
        remoteFingerprintText = note(keyCard, "");
        LinearLayout keyRow = buttonRow(keyCard);
        addToRow(keyRow, pillButton("Save key", true, v -> {
            try {
                String key = RemoteCli.validatePublicKey(
                        remoteKeyField.getText().toString());
                RemoteCli.prefs(this).edit()
                        .putString("public_key", key).apply();
                remoteKeyField.setText(key);
                Toast.makeText(this, "Key saved: "
                        + RemoteCli.fingerprint(key),
                        Toast.LENGTH_LONG).show();
                refreshRemoteCli();
            } catch (IllegalArgumentException e) {
                Toast.makeText(this, e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        }), true);
        addToRow(keyRow, pillButton("Remove key", false, v ->
                confirmAction("Remove authorized key?",
                        "The saved key is deleted and removed "
                        + "from Ubuntu. A running session is "
                        + "stopped first. Nobody can log in "
                        + "until you save a key again.",
                        () -> RemoteCli.removeKey(this, () ->
                                runOnUiThread(() -> {
                                    remoteKeyField.setText("");
                                    Toast.makeText(this,
                                            "Key removed",
                                            Toast.LENGTH_SHORT)
                                            .show();
                                    refreshRemoteCli();
                                })))), false);
        note(keyCard, "Key only · password login OFF. Paste the "
                + "public key from the computer that will "
                + "connect. Never paste a private key.");

        // Relay + auto-stop
        remoteRelayField = field(sec, "Tunnel relay",
                "bore.pub", RemoteCli.relay(this),
                false, false, true);
        note(sec, "The relay only passes encrypted SSH traffic "
                + "through. bore.pub is a free public relay and "
                + "can be down sometimes; the address changes "
                + "every session.");
        TextView autoLabel = text("Auto-stop", 13, MUTED, true);
        autoLabel.setPadding(0, dp(16), 0, dp(6));
        sec.addView(autoLabel);
        LinearLayout autoRow = new LinearLayout(this);
        autoRow.setOrientation(LinearLayout.HORIZONTAL);
        sec.addView(autoRow);
        remoteAutoStopButtons.clear();
        int[] choices = { 30, 60, 120 };
        for (int i = 0; i < choices.length; i++) {
            final int minutes = choices[i];
            Button b = pillButton(minutes + " min", false, v -> {
                if (RemoteCli.isActive(this)) {
                    Toast.makeText(this, "Stop the session "
                            + "before changing auto-stop",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                RemoteCli.prefs(this).edit()
                        .putInt("auto_stop_min", minutes).apply();
                refreshRemoteCli();
            });
            b.setTag(minutes);
            remoteAutoStopButtons.add(b);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f);
            if (i > 0) lp.leftMargin = dp(10);
            autoRow.addView(b, lp);
        }

        // Start / Stop
        remoteStartButton = pillButton("Start session", true, v -> {
            try {
                String keyText = remoteKeyField.getText()
                        .toString().trim();
                if (!keyText.isEmpty()) {
                    String key = RemoteCli.validatePublicKey(
                            keyText);
                    RemoteCli.prefs(this).edit()
                            .putString("public_key", key).apply();
                    remoteKeyField.setText(key);
                }
                String relay = RemoteCli.validateRelay(
                        remoteRelayField.getText().toString());
                RemoteCli.prefs(this).edit()
                        .putString("relay", relay).apply();
                remoteRelayField.setText(relay);
            } catch (IllegalArgumentException e) {
                Toast.makeText(this, e.getMessage(),
                        Toast.LENGTH_LONG).show();
                return;
            }
            String error = RemoteCli.startSession(this);
            Toast.makeText(this, error != null ? error
                    : "Starting session... watch the log below",
                    Toast.LENGTH_LONG).show();
            refreshRemoteCli();
        });
        remoteStartButton.setBackground(gradient(
                Color.parseColor("#00C98A"),
                Color.parseColor("#5CFFC4"), 999));
        LinearLayout.LayoutParams startLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        startLp.topMargin = dp(18);
        sec.addView(remoteStartButton, startLp);

        remoteStopButton = pillButton("Stop", false, v -> {
            RemoteCli.stopSession(this, "Stop button");
            Toast.makeText(this, "Stopping session...",
                    Toast.LENGTH_SHORT).show();
            refreshRemoteCli();
        });
        remoteStopButton.setTextColor(
                Color.parseColor("#5CFFC4"));
        remoteStopButton.setBackground(card(
                Color.parseColor("#2A1220"), 999,
                Color.parseColor("#00A874")));
        LinearLayout.LayoutParams stopLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        stopLp.topMargin = dp(10);
        sec.addView(remoteStopButton, stopLp);

        note(sec, "How to use: 1) Save the public key. "
                + "2) Tap Start session. 3) Copy the tunnel "
                + "address (or connect command) and send it to "
                + "the computer that will connect. "
                + "4) Tap Stop when done.");

        // Session log
        LinearLayout logCard = remoteInnerCard(sec);
        remoteIconLabel(logCard, "🐧", "Session log");
        remoteLogScroll = new ScrollView(this);
        remoteLogScroll.setBackground(card(
                Color.parseColor("#120B1D"), 14, BORDER));
        remoteLogText = text("", 11.5f,
                Color.parseColor("#C9B8E8"), false);
        remoteLogText.setTypeface(Typeface.MONOSPACE);
        remoteLogText.setTextIsSelectable(true);
        remoteLogText.setPadding(dp(12), dp(10), dp(12), dp(10));
        remoteLogScroll.addView(remoteLogText);
        LinearLayout.LayoutParams logLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(230));
        logLp.topMargin = dp(12);
        logCard.addView(remoteLogScroll, logLp);
        LinearLayout logRow = buttonRow(logCard);
        addToRow(logRow, pillButton("Copy log", false, v ->
                copyToClipboard("Remote CLI log",
                        RemoteCli.logText(this))), true);
        addToRow(logRow, pillButton("Clear log", false, v -> {
            RemoteCli.clearLog(this);
            lastRemoteLogShown = null;
            refreshRemoteCli();
        }), false);

        refreshRemoteCli();
        startRemoteCliPoll();
    }

    private void startRemoteCliPoll() {
        if (remoteStatusText == null) return;
        remotePollHandler.removeCallbacksAndMessages(null);
        remotePollHandler.post(new Runnable() {
            @Override public void run() {
                refreshRemoteCli();
                remotePollHandler.postDelayed(this, 1000);
            }
        });
    }

    private void refreshRemoteCli() {
        if (remoteStatusText == null) return;
        String status = RemoteCli.status(this);
        String label;
        int dotColor;
        switch (status) {
            case RemoteCli.READY:
                label = "Session ready";
                dotColor = Color.parseColor("#4ADE80");
                break;
            case RemoteCli.STARTING:
                label = "Starting...";
                dotColor = Color.parseColor("#FACC15");
                break;
            case RemoteCli.STOPPING:
                label = "Stopping...";
                dotColor = Color.parseColor("#FACC15");
                break;
            case RemoteCli.ERROR:
                label = "Session error - see log";
                dotColor = Color.parseColor("#F87171");
                break;
            default:
                label = "Session OFF";
                dotColor = Color.parseColor("#9AD8BE");
                break;
        }
        remoteStatusText.setText(label);
        View dot = ((View) remoteStatusText.getParent()
                .getParent()).findViewWithTag("remote_dot");
        if (dot instanceof TextView) {
            ((TextView) dot).setTextColor(dotColor);
        }
        String address = RemoteCli.address(this);
        remoteAddressText.setText(address.isEmpty()
                ? "No tunnel address yet" : address);
        boolean active = RemoteCli.isActive(this);
        long expires = RemoteCli.expiresAt(this);
        if (active && expires > System.currentTimeMillis()) {
            long secs = (expires
                    - System.currentTimeMillis()) / 1000;
            remoteRemainingText.setText("Auto-stop in "
                    + (secs / 60) + "m "
                    + String.format(java.util.Locale.US, "%02ds",
                            secs % 60));
        } else {
            remoteRemainingText.setText(active
                    ? "Auto-stop soon" : "");
        }
        String saved = RemoteCli.savedKey(this);
        if (saved == null || saved.trim().isEmpty()) {
            remoteFingerprintText.setText(
                    "No key saved yet. Key only · password "
                    + "login OFF.");
        } else {
            try {
                String key = RemoteCli.validatePublicKey(saved);
                remoteFingerprintText.setText(
                        key.split("\\s+")[0] + " · "
                        + RemoteCli.fingerprint(key));
            } catch (Exception e) {
                remoteFingerprintText.setText(
                        "Saved key looks invalid - paste it "
                        + "again and tap Save key.");
            }
        }
        int selected = RemoteCli.autoStopMinutes(this);
        for (Button b : remoteAutoStopButtons) {
            boolean on = ((Integer) b.getTag()) == selected;
            b.setBackground(on ? gradient(
                    Color.parseColor("#00C98A"),
                    Color.parseColor("#5CFFC4"), 999)
                    : card(SURFACE2, 10, BORDER));
            b.setEnabled(!active);
            b.setAlpha(active ? 0.55f : 1f);
        }
        if (remoteStartButton != null) {
            remoteStartButton.setEnabled(!active);
            remoteStartButton.setAlpha(active ? 0.55f : 1f);
        }
        if (remoteStopButton != null) {
            remoteStopButton.setEnabled(active);
            remoteStopButton.setAlpha(active ? 1f : 0.55f);
        }
        if (remoteKeyField != null) {
            remoteKeyField.setEnabled(!active);
        }
        if (remoteRelayField != null) {
            remoteRelayField.setEnabled(!active);
        }
        String log = RemoteCli.logText(this);
        if (!log.equals(lastRemoteLogShown)) {
            lastRemoteLogShown = log;
            remoteLogText.setText(log.isEmpty()
                    ? "No session log yet." : log);
            remoteLogScroll.post(() -> remoteLogScroll
                    .fullScroll(View.FOCUS_DOWN));
        }
    }

    // ----- SSH & Ports -----
    private void buildNetworkSection(LinearLayout sec) {
        TextView sshStatus = note(sec, "SSH: tap Status to "
                + "check. Security warning: anyone on your "
                + "Wi-Fi who knows the password can log into "
                + "Ubuntu as root. Use a strong password, "
                + "stop SSH when done. Note: starting a Remote "
                + "CLI session stops this LAN SSH first, so a "
                + "password login is never exposed through the "
                + "tunnel.");
        EditText sshPassword = field(sec,
                "Root password for SSH (set on Start)",
                "strong password", "", true, false, false);
        LinearLayout row = buttonRow(sec);
        addToRow(row, pillButton("SSH status", true, v ->
                new Thread(() -> {
                    try {
                        String out = runUbuntuCapture(
                                "which sshd dropbear 2>/dev/null; "
                                        + "ss -tln 2>/dev/null | grep -E ':2222\\b' || netstat -tln 2>/dev/null | grep 2222 || echo 'port 2222 not listening'",
                                60);
                        runOnUiThread(() -> sshStatus.setText(
                                "SSH check:\n" + out.trim()
                                        + "\nConnect: ssh -p 2222 "
                                        + "root@" + phoneIp()));
                    } catch (Exception e) {
                        runOnUiThread(() -> sshStatus.setText(
                                "Failed: " + e.getMessage()));
                    }
                }).start()), true);
        addToRow(row, pillButton("Start SSH", false, v -> {
            if (RemoteCli.isActive(this)) {
                Toast.makeText(this, "Remote CLI session is "
                        + "ON. Stop it before starting LAN SSH.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            String pw = sshPassword.getText().toString();
            if (pw.length() < 6) {
                Toast.makeText(this, "Set a root password "
                        + "(6+ chars) first",
                        Toast.LENGTH_LONG).show();
                return;
            }
            confirmAction("Start SSH server?",
                    "Sets root password and starts sshd/"
                            + "dropbear on port 2222 inside "
                            + "Ubuntu. Anyone on your network "
                            + "can try to log in.",
                    () -> new Thread(() -> {
                        try {
                            String escaped = pw.replace("'",
                                    "'\\''");
                            String out = runUbuntuCapture(
                                    "echo 'root:" + escaped
                                            + "' | chpasswd; "
                                            + "mkdir -p /var/run/sshd /etc/dropbear; "
                                            + "if [ -x /usr/sbin/sshd ]; then "
                                            + "ssh-keygen -A >/dev/null 2>&1; "
                                            + "/usr/sbin/sshd -p 2222 -o PermitRootLogin=yes -o PasswordAuthentication=yes && echo sshd-started; "
                                            + "elif command -v dropbear >/dev/null; then "
                                            + "dropbear -p 2222 -R && echo dropbear-started; "
                                            + "else echo NOT_INSTALLED; fi",
                                    120);
                            runOnUiThread(() -> {
                                if (out.contains(
                                        "NOT_INSTALLED")) {
                                    sshStatus.setText(
                                            "No sshd/dropbear "
                                                    + "installed. "
                                                    + "Install via "
                                                    + "Packages: "
                                                    + "openssh-server "
                                                    + "or dropbear, "
                                                    + "then Start "
                                                    + "again.");
                                } else {
                                    sshStatus.setText(
                                            "SSH started. "
                                                    + "Connect:\n"
                                                    + "ssh -p 2222 "
                                                    + "root@"
                                                    + phoneIp());
                                }
                            });
                        } catch (Exception e) {
                            LogBuffer.log("ssh",
                                    e.getMessage());
                            runOnUiThread(() ->
                                    sshStatus.setText(
                                            "SSH start failed: "
                                                    + e.getMessage()));
                        }
                    }).start());
        }), false);
        LinearLayout row2 = buttonRow(sec);
        addToRow(row2, pillButton("Stop SSH", false, v ->
                new Thread(() -> {
                    try {
                        runUbuntuCapture(
                                "pkill -f 'sshd -p 2222' ; "
                                        + "pkill dropbear ; "
                                        + "echo stopped", 60);
                        runOnUiThread(() -> sshStatus.setText(
                                "SSH stopped."));
                    } catch (Exception e) {
                        runOnUiThread(() -> sshStatus.setText(
                                "Stop failed: "
                                        + e.getMessage()));
                    }
                }).start()), true);
        addToRow(row2, pillButton("Listening ports", false,
                v -> showPorts()), false);
    }

    private String phoneIp() {
        try {
            java.util.Enumeration<java.net.NetworkInterface>
                    ifs = java.net.NetworkInterface
                            .getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                java.util.Enumeration<java.net.InetAddress>
                        addrs = ifs.nextElement()
                                .getInetAddresses();
                while (addrs.hasMoreElements()) {
                    java.net.InetAddress a =
                            addrs.nextElement();
                    if (!a.isLoopbackAddress()
                            && a instanceof java.net
                                    .Inet4Address) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) { }
        return "<phone-ip>";
    }

    private void showPorts() {
        new Thread(() -> {
            try {
                String out = runUbuntuCapture(
                        "ss -tlnp 2>/dev/null || ss -tln "
                                + "2>/dev/null || cat "
                                + "/proc/net/tcp", 60);
                java.util.TreeSet<Integer> ports =
                        new java.util.TreeSet<>();
                java.util.regex.Matcher m =
                        java.util.regex.Pattern.compile(
                                ":(\\d{2,5})\\b").matcher(out);
                while (m.find()) {
                    int port = Integer.parseInt(m.group(1));
                    if (port > 0 && port < 65536) {
                        ports.add(port);
                    }
                }
                runOnUiThread(() -> {
                    if (ports.isEmpty()) {
                        showTextDialog("Listening ports",
                                "No listening TCP ports "
                                        + "found.\n\n" + out);
                        return;
                    }
                    String[] items = new String[ports.size()];
                    int i = 0;
                    for (int port : ports) {
                        items[i++] = "127.0.0.1:" + port
                                + " — open in Local Web";
                    }
                    final Integer[] arr = ports.toArray(
                            new Integer[0]);
                    new AlertDialog.Builder(this,
                            getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                            .setTitle("Listening ports")
                            .setItems(items, (d, which) -> {
                                Intent intent = new Intent(
                                        this,
                                        LocalWebActivity.class);
                                intent.putExtra("url",
                                        "http://127.0.0.1:"
                                                + arr[which]);
                                startActivity(intent);
                            })
                            .setNegativeButton("Close", null)
                            .show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Ports failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    // ----- Share / export -----
    private void buildShareSection(LinearLayout sec) {
        note(sec, "Exports never include API keys. QR sharing "
                + "is not included (no QR library in the APK); "
                + "share the zip file instead.");
        LinearLayout row = buttonRow(sec);
        addToRow(row, pillButton("Export setup zip", true,
                v -> exportSetupZip()), true);
        addToRow(row, pillButton("Import setup zip", false,
                v -> pickFile(90)), false);
        LinearLayout row2 = buttonRow(sec);
        addToRow(row2, pillButton("Export settings", false,
                v -> exportSettingsJson()), true);
        addToRow(row2, pillButton("Import settings", false,
                v -> pickFile(91)), false);
    }

    private void pickFile(int requestCode) {
        Intent intent = new Intent(
                Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, requestCode);
    }

    private File writeToDownloads(String name, byte[] bytes)
            throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, name);
            values.put(MediaStore.Downloads.MIME_TYPE,
                    "application/octet-stream");
            Uri uri = getContentResolver().insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values);
            if (uri == null) {
                throw new java.io.IOException(
                        "could not create Downloads file");
            }
            try (OutputStream out = getContentResolver()
                    .openOutputStream(uri)) {
                out.write(bytes);
            }
            return new File("Downloads/" + name);
        }
        File dir = Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS);
        dir.mkdirs();
        File f = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(bytes);
        }
        return f;
    }

    private void exportSetupZip() {
        new Thread(() -> {
            try {
                File root = new File(
                        RootfsInstaller.rootfsDir(this), "root");
                java.io.ByteArrayOutputStream bos =
                        new java.io.ByteArrayOutputStream();
                try (java.util.zip.ZipOutputStream zos =
                             new java.util.zip
                                     .ZipOutputStream(bos)) {
                    File skills = new File(root, "skills");
                    zipTree(zos, skills, "skills");
                    File plugins = new File(root, "plugins");
                    zipTree(zos, plugins, "plugins");
                    File mcp = new File(root,
                            ".mcp-servers.txt");
                    if (mcp.isFile()) {
                        zos.putNextEntry(new java.util.zip
                                .ZipEntry("mcp-servers.txt"));
                        zos.write(java.nio.file.Files
                                .readAllBytes(mcp.toPath()));
                        zos.closeEntry();
                    }
                }
                String name = "mdroid-ai-setup-"
                        + new java.text.SimpleDateFormat(
                                "yyyyMMdd-HHmm",
                                java.util.Locale.US)
                                .format(new java.util.Date())
                        + ".zip";
                writeToDownloads(name, bos.toByteArray());
                runOnUiThread(() -> Toast.makeText(this,
                        "Setup exported to Downloads/" + name,
                        Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                LogBuffer.log("share", e.getMessage());
                runOnUiThread(() -> Toast.makeText(this,
                        "Export failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void zipTree(java.util.zip.ZipOutputStream zos,
                         File file, String prefix)
            throws Exception {
        // Never follow symlinks: a link inside skills/ or
        // plugins/ pointing at app-private files (e.g. the
        // prefs XML holding the API key) must not end up in a
        // setup zip the user shares.
        if (java.nio.file.Files.isSymbolicLink(
                file.toPath())) {
            return;
        }
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] kids = file.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    zipTree(zos, k, prefix + "/" + k.getName());
                }
            }
        } else {
            zos.putNextEntry(new java.util.zip.ZipEntry(
                    prefix));
            zos.write(java.nio.file.Files.readAllBytes(
                    file.toPath()));
            zos.closeEntry();
        }
    }

    private void importSetupZip(Uri uri) {
        confirmAction("Import setup?",
                "Restores skills, plugins and MCP config "
                        + "from the zip into Ubuntu (existing "
                        + "files with same names replaced).",
                () -> new Thread(() -> {
                    try {
                        File root = new File(RootfsInstaller
                                .rootfsDir(this), "root");
                        String rootCanon = root
                                .getCanonicalPath();
                        int files = 0;
                        long totalBytes = 0;
                        try (java.util.zip.ZipInputStream zin =
                                     new java.util.zip
                                             .ZipInputStream(
                                             getContentResolver()
                                                     .openInputStream(
                                                             uri))) {
                            java.util.zip.ZipEntry e;
                            byte[] buf = new byte[16384];
                            while ((e = zin.getNextEntry())
                                    != null) {
                                String entry = e.getName()
                                        .replace('\\', '/');
                                String rel;
                                if (entry.startsWith("skills/")
                                        || entry.startsWith(
                                                "plugins/")) {
                                    rel = entry;
                                } else if (entry.equals(
                                        "mcp-servers.txt")) {
                                    rel = ".mcp-servers.txt";
                                } else {
                                    continue;
                                }
                                File out = new File(root, rel);
                                // Must stay inside skills/ or
                                // plugins/ specifically:
                                // skills/../.bashrc canonicalises
                                // inside /root but overwrites
                                // shell startup files.
                                String canon =
                                        out.getCanonicalPath();
                                String skillsCanon = new File(
                                        root, "skills")
                                        .getCanonicalPath();
                                String pluginsCanon = new File(
                                        root, "plugins")
                                        .getCanonicalPath();
                                boolean inside =
                                        canon.startsWith(
                                                skillsCanon
                                                        + File.separator)
                                        || canon.startsWith(
                                                pluginsCanon
                                                        + File.separator)
                                        || rel.equals(
                                                ".mcp-servers.txt");
                                if (!inside) {
                                    continue;
                                }
                                if (totalBytes > 200_000_000L) {
                                    throw new java.io
                                            .IOException(
                                            "setup zip too "
                                                    + "large");
                                }
                                if (e.isDirectory()) {
                                    out.mkdirs();
                                    continue;
                                }
                                File parent =
                                        out.getParentFile();
                                if (parent != null) {
                                    parent.mkdirs();
                                }
                                try (FileOutputStream fos =
                                             new FileOutputStream(
                                                     out)) {
                                    int n;
                                    while ((n = zin.read(buf))
                                            > 0) {
                                        fos.write(buf, 0, n);
                                        totalBytes += n;
                                        if (totalBytes
                                                > 200_000_000L) {
                                            throw new java.io
                                                    .IOException(
                                                    "setup zip "
                                                            + "too large");
                                        }
                                    }
                                }
                                files++;
                            }
                        }
                        final int count = files;
                        runOnUiThread(() -> Toast.makeText(
                                this, "Setup imported: "
                                        + count + " files",
                                Toast.LENGTH_LONG).show());
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(
                                this, "Import failed: "
                                        + e.getMessage(),
                                Toast.LENGTH_LONG).show());
                    }
                }).start());
    }

    /** Real secrets only: token counters, daily_token_limit
     *  and max_tokens are settings, not credentials. */
    private static boolean isSecretKey(String key) {
        return key.equals("api_key")
                || key.endsWith("_token")
                || key.contains("password")
                || key.contains("secret")
                // Remote CLI lives in its own prefs file that
                // export never reads; belt-and-braces so the
                // authorized key can never ride along in a
                // settings export/import either.
                || key.contains("authorized_key")
                || key.equals("remote_cli_public_key")
                || key.equals("public_key");
    }

    private JSONObject prefsToJson(SharedPreferences prefs,
                                   boolean blankKeys)
            throws Exception {
        JSONObject o = new JSONObject();
        for (java.util.Map.Entry<String, ?> e
                : prefs.getAll().entrySet()) {
            String key = e.getKey();
            Object v = e.getValue();
            if (blankKeys && isSecretKey(key)) {
                o.put(key, "");
                continue;
            }
            if (key.equals("providers") && blankKeys
                    && v instanceof String) {
                try {
                    JSONArray arr = new JSONArray((String) v);
                    for (int i = 0; i < arr.length(); i++) {
                        arr.getJSONObject(i)
                                .put("api_key", "");
                    }
                    o.put(key, arr.toString());
                    continue;
                } catch (Exception ignored) {
                    // Unparseable providers value: blank it
                    // rather than exporting raw API keys.
                    o.put(key, "[]");
                    continue;
                }
            }
            if (v instanceof java.util.Set) {
                JSONArray arr = new JSONArray();
                for (Object item : (java.util.Set<?>) v) {
                    arr.put(String.valueOf(item));
                }
                o.put(key, arr);
            } else {
                o.put(key, v);
            }
        }
        return o;
    }

    private void exportSettingsJson() {
        saveAll(false);
        new Thread(() -> {
            try {
                JSONObject root = new JSONObject();
                root.put("app", "Mdroid AI");
                root.put("exported_without_api_keys", true);
                root.put("ai_agent",
                        prefsToJson(aiPrefs(), true));
                root.put("local_web",
                        prefsToJson(webPrefs(), true));
                root.put("appearance", prefsToJson(
                        Theme.prefs(this), true));
                root.put("terminal", prefsToJson(
                        getSharedPreferences("terminal",
                                MODE_PRIVATE), true));
                String name = "mdroid-ai-settings-"
                        + new java.text.SimpleDateFormat(
                                "yyyyMMdd-HHmm",
                                java.util.Locale.US)
                                .format(new java.util.Date())
                        + ".json";
                writeToDownloads(name, root.toString(2)
                        .getBytes(StandardCharsets.UTF_8));
                runOnUiThread(() -> Toast.makeText(this,
                        "Settings exported (no API keys) to "
                                + "Downloads/" + name,
                        Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        "Export failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void applyPrefsJson(SharedPreferences prefs,
                                JSONObject o) throws Exception {
        SharedPreferences.Editor ed = prefs.edit();
        java.util.Map<String, ?> existing = prefs.getAll();
        java.util.Iterator<String> keys = o.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (isSecretKey(key)) {
                continue; // never import secrets
            }
            if (key.equals("approval_mode")) {
                // An imported file must not silently switch
                // the agent to approve-all.
                continue;
            }
            Object v = o.get(key);
            if (key.equals("providers") && v instanceof String) {
                // The exported providers list has blank keys.
                // Importing it verbatim wiped every provider
                // API key (and a crafted file could plant
                // keys). Merge: take the imported profiles,
                // keep this phone's key for the matching
                // profile (same name, else same position).
                try {
                    JSONArray imported =
                            new JSONArray((String) v);
                    JSONArray current = new JSONArray(
                            prefs.getString("providers",
                                    "[]"));
                    for (int i = 0; i < imported.length();
                            i++) {
                        JSONObject prof =
                                imported.optJSONObject(i);
                        if (prof == null) continue;
                        String keep = "";
                        for (int j = 0;
                                j < current.length(); j++) {
                            JSONObject cur =
                                    current.optJSONObject(j);
                            if (cur != null
                                    && prof.optString("name")
                                            .equals(cur
                                                    .optString(
                                                            "name"))) {
                                keep = cur.optString(
                                        "api_key", "");
                                break;
                            }
                        }
                        if (keep.isEmpty()
                                && i < current.length()) {
                            JSONObject cur =
                                    current.optJSONObject(i);
                            if (cur != null) {
                                keep = cur.optString(
                                        "api_key", "");
                            }
                        }
                        prof.put("api_key", keep);
                    }
                    ed.putString(key, imported.toString());
                } catch (Exception ignored) { }
                continue;
            }
            // Type guard: a malformed import must not change a
            // pref's type (e.g. "theme": 123), which would
            // crash every screen that reads it.
            Object cur = existing.get(key);
            if (cur != null && !samePrefType(cur, v)) {
                continue;
            }
            if (v instanceof Boolean) {
                ed.putBoolean(key, (Boolean) v);
            } else if (v instanceof Integer) {
                if (cur instanceof Float) {
                    ed.putFloat(key,
                            ((Integer) v).floatValue());
                } else if (cur instanceof Long) {
                    ed.putLong(key,
                            ((Integer) v).longValue());
                } else {
                    ed.putInt(key, (Integer) v);
                }
            } else if (v instanceof Long) {
                ed.putLong(key, (Long) v);
            } else if (v instanceof Double) {
                ed.putFloat(key, ((Double) v).floatValue());
            } else if (v instanceof JSONArray) {
                java.util.Set<String> set =
                        new java.util.HashSet<>();
                JSONArray arr = (JSONArray) v;
                for (int i = 0; i < arr.length(); i++) {
                    set.add(arr.getString(i));
                }
                ed.putStringSet(key, set);
            } else if (v instanceof String) {
                ed.putString(key, (String) v);
            }
        }
        ed.apply();
    }

    private static boolean samePrefType(Object current,
                                        Object imported) {
        if (current instanceof Boolean) {
            return imported instanceof Boolean;
        }
        if (current instanceof String) {
            return imported instanceof String;
        }
        if (current instanceof java.util.Set) {
            return imported instanceof JSONArray;
        }
        if (current instanceof Float) {
            return imported instanceof Number;
        }
        if (current instanceof Long
                || current instanceof Integer) {
            return imported instanceof Integer
                    || imported instanceof Long;
        }
        return true;
    }

    private void importSettingsJson(Uri uri) {
        confirmAction("Import settings?",
                "Applies exported settings. API keys in the "
                        + "file are ignored; your current keys "
                        + "stay.",
                () -> new Thread(() -> {
                    try {
                        String text;
                        try (InputStream in =
                                     getContentResolver()
                                             .openInputStream(
                                                     uri)) {
                            java.io.ByteArrayOutputStream bos =
                                    new java.io
                                            .ByteArrayOutputStream();
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                bos.write(buf, 0, n);
                                if (bos.size()
                                        > 8 * 1024 * 1024) {
                                    throw new java.io
                                            .IOException(
                                            "settings file "
                                                    + "too large");
                                }
                            }
                            text = bos.toString("UTF-8");
                        }
                        JSONObject root = new JSONObject(text);
                        if (root.has("ai_agent")) {
                            applyPrefsJson(aiPrefs(),
                                    root.getJSONObject(
                                            "ai_agent"));
                        }
                        if (root.has("local_web")) {
                            applyPrefsJson(webPrefs(),
                                    root.getJSONObject(
                                            "local_web"));
                        }
                        if (root.has("appearance")) {
                            applyPrefsJson(Theme.prefs(this),
                                    root.getJSONObject(
                                            "appearance"));
                        }
                        if (root.has("terminal")) {
                            applyPrefsJson(
                                    getSharedPreferences(
                                            "terminal",
                                            MODE_PRIVATE),
                                    root.getJSONObject(
                                            "terminal"));
                        }
                        ScheduledTasks.scheduleAll(this);
                        runOnUiThread(() -> {
                            Toast.makeText(this,
                                    "Settings imported",
                                    Toast.LENGTH_LONG).show();
                            // Do not let onPause auto-save the
                            // stale pre-import field values over
                            // the settings just imported.
                            loaded = false;
                            reopenSection("Share & Export");
                        });
                    } catch (Exception e) {
                        runOnUiThread(() -> Toast.makeText(
                                this, "Import failed: "
                                        + e.getMessage(),
                                Toast.LENGTH_LONG).show());
                    }
                }).start());
    }

    // ----- Cloud backup -----
    private EditText githubRepoField;
    private EditText githubTokenField;

    private void buildCloudSection(LinearLayout sec) {
        String folder = aiPrefs().getString(
                "cloud_backup_folder", "");
        note(sec, folder.isEmpty()
                ? "No backup folder chosen yet. Pick a folder "
                        + "(e.g. a Drive/OneDrive synced "
                        + "folder) and backups go there."
                : "Backup folder chosen. Backup writes the "
                        + "full backup file there; restore "
                        + "picks a file from anywhere.");
        LinearLayout row = buttonRow(sec);
        addToRow(row, pillButton("Choose folder", true,
                v -> {
                    Intent intent = new Intent(
                            Intent.ACTION_OPEN_DOCUMENT_TREE);
                    startActivityForResult(intent, 92);
                }), true);
        addToRow(row, pillButton("Backup to folder", false,
                v -> backupToCloudFolder()), false);
        LinearLayout row2 = buttonRow(sec);
        addToRow(row2, pillButton("Restore from file…",
                false, v -> pickRestoreFile()), true);
        githubRepoField = field(sec,
                "GitHub repo for backup (owner/repo)",
                "e.g. your-name/mdroid-ai-backup",
                aiPrefs().getString("github_backup_repo", ""),
                false, false, false);
        githubTokenField = field(sec,
                "GitHub token (stored only in app)",
                "fine-grained token, contents write",
                aiPrefs().getString("github_backup_token", ""),
                true, false, false);
        note(sec, "GitHub upload uses the Contents API. "
                + "Backups are usually far over GitHub's "
                + "100 MB file limit, so this only works for "
                + "small Ubuntu installs; the folder backup "
                + "above is the reliable path. The backup "
                + "contains your API keys and GitHub token — use a PRIVATE repo.");
        LinearLayout row3 = buttonRow(sec);
        addToRow(row3, pillButton("Upload backup to GitHub",
                false, v -> uploadBackupGithub()), true);
    }

    private void backupToCloudFolder() {
        String folderUri = aiPrefs().getString(
                "cloud_backup_folder", "");
        if (folderUri.isEmpty()) {
            Toast.makeText(this, "Choose a folder first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        confirmAction("Backup to chosen folder?",
                "Writes the full backup (contains API keys + GitHub token) "
                        + "into your chosen folder.",
                () -> {
                    java.util.concurrent.atomic.AtomicBoolean
                            cancelled = new java.util
                                    .concurrent.atomic
                                    .AtomicBoolean(false);
                    AlertDialog dialog = progressDialog(
                            "Backing up to folder…", cancelled);
                    new Thread(() -> {
                        try {
                            android.net.Uri tree =
                                    android.net.Uri.parse(
                                            folderUri);
                            String docId = android.provider
                                    .DocumentsContract
                                    .getTreeDocumentId(tree);
                            android.net.Uri dirUri =
                                    android.provider
                                            .DocumentsContract
                                            .buildDocumentUriUsingTree(
                                                    tree, docId);
                            String name =
                                    "mdroid-ai-backup-"
                                            + new java.text
                                                    .SimpleDateFormat(
                                                            "yyyyMMdd-HHmm",
                                                            java.util
                                                                    .Locale
                                                                    .US)
                                                    .format(new java
                                                            .util
                                                            .Date())
                                            + ".tar.gz";
                            android.net.Uri fileUri =
                                    android.provider
                                            .DocumentsContract
                                            .createDocument(
                                                    getContentResolver(),
                                                    dirUri,
                                                    "application/gzip",
                                                    name);
                            if (fileUri == null) {
                                throw new java.io.IOException(
                                        "could not create "
                                                + "file in folder");
                            }
                            try (OutputStream out =
                                         getContentResolver()
                                                 .openOutputStream(
                                                         fileUri)) {
                                BackupManager.backup(this, out,
                                        (msg, bytes) ->
                                                updateProgress(
                                                        dialog, msg,
                                                        bytes),
                                        cancelled);
                            }
                            runOnUiThread(() -> {
                                dialog.dismiss();
                                Toast.makeText(this,
                                        "Backup saved: "
                                                + name,
                                        Toast.LENGTH_LONG)
                                        .show();
                            });
                        } catch (Exception e) {
                            LogBuffer.log("cloud-backup",
                                    e.getMessage());
                            runOnUiThread(() -> {
                                dialog.dismiss();
                                Toast.makeText(this,
                                        "Folder backup failed: "
                                                + e.getMessage(),
                                        Toast.LENGTH_LONG)
                                        .show();
                            });
                        }
                    }).start();
                });
    }

    private void uploadBackupGithub() {
        String repo = githubRepoField.getText().toString()
                .trim();
        String token = githubTokenField.getText().toString()
                .trim();
        aiPrefs().edit()
                .putString("github_backup_repo", repo)
                .putString("github_backup_token", token)
                .apply();
        if (!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")
                || token.isEmpty()) {
            Toast.makeText(this, "Enter owner/repo and a "
                    + "GitHub token first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        confirmAction("Upload backup to GitHub?",
                "Creates the full backup and uploads it to "
                        + repo + " (private repo strongly "
                        + "recommended; backup contains API "
                        + "key). Files over 100 MB will be "
                        + "rejected by GitHub.",
                () -> {
                    java.util.concurrent.atomic.AtomicBoolean
                            cancelled = new java.util
                                    .concurrent.atomic
                                    .AtomicBoolean(false);
                    AlertDialog dialog = progressDialog(
                            "Backing up for GitHub…",
                            cancelled);
                    new Thread(() -> {
                        File tmp = null;
                        try {
                            tmp = File.createTempFile(
                                    "mdroid-ai-backup-", ".tar.gz",
                                    getCacheDir());
                            try (FileOutputStream out =
                                         new FileOutputStream(
                                                 tmp)) {
                                BackupManager.backup(this, out,
                                        (msg, bytes) ->
                                                updateProgress(
                                                        dialog, msg,
                                                        bytes),
                                        cancelled);
                            }
                            long size = tmp.length();
                            if (size > 95_000_000L) {
                                throw new java.io.IOException(
                                        "backup is "
                                                + humanBytes(size)
                                                + ", over GitHub's "
                                                + "100 MB limit. "
                                                + "Use folder "
                                                + "backup instead.");
                            }
                            byte[] bytes = java.nio.file.Files
                                    .readAllBytes(tmp.toPath());
                            String name = "mdroid-ai-backup-"
                                    + new java.text
                                            .SimpleDateFormat(
                                                    "yyyyMMdd-HHmm",
                                                    java.util
                                                            .Locale.US)
                                            .format(new java
                                                    .util.Date())
                                    + ".tar.gz";
                            JSONObject body = new JSONObject();
                            body.put("message",
                                    "Mdroid AI backup "
                                            + name);
                            body.put("content",
                                    android.util.Base64
                                            .encodeToString(
                                                    bytes,
                                                    android.util
                                                            .Base64
                                                            .NO_WRAP));
                            HttpURLConnection conn =
                                    (HttpURLConnection)
                                            new URL("https://api.github.com/repos/"
                                                    + repo
                                                    + "/contents/"
                                                    + name)
                                                    .openConnection();
                            conn.setRequestMethod("PUT");
                            conn.setConnectTimeout(30000);
                            conn.setReadTimeout(300000);
                            conn.setDoOutput(true);
                            conn.setRequestProperty(
                                    "Authorization",
                                    "Bearer " + token);
                            conn.setRequestProperty("Accept",
                                    "application/vnd.github+json");
                            conn.setRequestProperty(
                                    "Content-Type",
                                    "application/json");
                            try (OutputStream out =
                                         conn.getOutputStream()) {
                                out.write(body.toString()
                                        .getBytes(
                                                StandardCharsets
                                                        .UTF_8));
                            }
                            int code = conn.getResponseCode();
                            if (code < 200 || code >= 300) {
                                throw new java.io.IOException(
                                        "GitHub HTTP " + code
                                                + " (check repo, "
                                                + "token permission, "
                                                + "file size)");
                            }
                            runOnUiThread(() -> {
                                dialog.dismiss();
                                Toast.makeText(this,
                                        "Backup uploaded to "
                                                + repo + "/"
                                                + name,
                                        Toast.LENGTH_LONG)
                                        .show();
                            });
                        } catch (Exception e) {
                            LogBuffer.log("github-backup",
                                    e.getMessage());
                            runOnUiThread(() -> {
                                dialog.dismiss();
                                Toast.makeText(this,
                                        "GitHub backup failed: "
                                                + e.getMessage(),
                                        Toast.LENGTH_LONG)
                                        .show();
                            });
                        } finally {
                            if (tmp != null) tmp.delete();
                        }
                    }).start();
                });
    }

    // ----- Error log + update check -----
    private String errorLogFilter = "All";
    private String errorLogSearch = "";
    private LinearLayout errorLogList;
    private TextView errorLogInfo;
    private LinearLayout errorLogChips;

    private int categoryColor(String cat) {
        switch (cat) {
            case "API": return Color.parseColor("#00C98A");
            case "MCP": return Color.parseColor("#2AA198");
            case "Agent": return Color.parseColor("#7C5CBF");
            default: return Color.parseColor("#5B7DB1");
        }
    }

    private void buildErrorLogSection(LinearLayout sec) {
        errorLogInfo = note(sec, "");
        EditText search = new EditText(this);
        search.setHint("Search errors or codes…");
        search.setHintTextColor(FAINT);
        search.setTextColor(TEXT);
        search.setTextSize(14.5f);
        search.setSingleLine(true);
        search.setBackground(card(SURFACE, 14, BORDER));
        search.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams slp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(12);
        search.setLayoutParams(slp);
        sec.addView(search);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence c,
                    int a, int b, int d) { }
            public void onTextChanged(CharSequence c, int a,
                    int b, int d) {
                errorLogSearch = c.toString().trim()
                        .toLowerCase(java.util.Locale.US);
                renderErrorLog();
            }
            public void afterTextChanged(Editable e) { }
        });
        errorLogChips = new LinearLayout(this);
        errorLogChips.setOrientation(
                LinearLayout.HORIZONTAL);
        errorLogChips.setPadding(0, dp(10), 0, 0);
        sec.addView(errorLogChips);
        errorLogList = new LinearLayout(this);
        errorLogList.setOrientation(LinearLayout.VERTICAL);
        sec.addView(errorLogList);
        LinearLayout row = buttonRow(sec);
        addToRow(row, pillButton("Refresh", true,
                v -> renderErrorLog()), true);
        addToRow(row, pillButton("Copy all", false, v -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager)
                            getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(android.content.ClipData
                        .newPlainText("Mdroid AI error log",
                                LogBuffer.dump()));
            }
            Toast.makeText(this, "Error log copied",
                    Toast.LENGTH_SHORT).show();
        }), false);
        LinearLayout row2 = buttonRow(sec);
        addToRow(row2, pillButton("Share", false, v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT,
                    "Mdroid AI error log");
            send.putExtra(Intent.EXTRA_TEXT,
                    LogBuffer.dump());
            startActivity(Intent.createChooser(send,
                    "Share error log"));
        }), true);
        addToRow(row2, pillButton("Clear log", false, v ->
                new AlertDialog.Builder(this,
                        getResources().getIdentifier(
                                "MdroidDialog", "style",
                                getPackageName()))
                        .setTitle("Clear error log?")
                        .setMessage("All recorded errors "
                                + "will be deleted.")
                        .setPositiveButton("Clear",
                                (d, w) -> {
                                    LogBuffer.clear();
                                    renderErrorLog();
                                })
                        .setNegativeButton("Cancel", null)
                        .show()), false);
        renderErrorLog();
    }

    private void renderErrorLog() {
        if (errorLogList == null) return;
        // Filter chips
        errorLogChips.removeAllViews();
        String[] cats = {"All", "API", "MCP", "Agent",
                "System"};
        for (String cat : cats) {
            boolean active = cat.equals(errorLogFilter);
            Button chip = pillButton(cat, active, v -> {
                errorLogFilter = cat;
                renderErrorLog();
            });
            chip.setTextSize(12.5f);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setMinHeight(dp(36));
            chip.setMinimumHeight(dp(36));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT);
            lp.rightMargin = dp(7);
            errorLogChips.addView(chip, lp);
        }
        java.util.List<LogBuffer.Entry> all =
                LogBuffer.entries();
        java.util.List<LogBuffer.Entry> shown =
                new java.util.ArrayList<>();
        for (LogBuffer.Entry e : all) {
            if (!"All".equals(errorLogFilter)
                    && !errorLogFilter.equals(e.category)) {
                continue;
            }
            if (!errorLogSearch.isEmpty()
                    && !(e.message + " " + e.code + " "
                            + e.category).toLowerCase(
                                    java.util.Locale.US)
                            .contains(errorLogSearch)) {
                continue;
            }
            shown.add(e);
        }
        String session = LogBuffer.sessionInfo();
        errorLogInfo.setText(shown.size() + " of "
                + all.size() + " entries"
                + (session.isEmpty() ? ""
                        : "\n" + session)
                + "\nRecording since app open; saved on "
                + "this phone (max 500 entries).");
        errorLogList.removeAllViews();
        if (shown.isEmpty()) {
            TextView empty = note(errorLogList,
                    all.isEmpty()
                    ? "No errors recorded yet. Errors from "
                            + "app open will appear here with "
                            + "their error codes."
                    : "No entries match this filter/search.");
            empty.setPadding(0, dp(16), 0, dp(4));
            return;
        }
        int limit = Math.min(shown.size(), 200);
        for (int i = 0; i < limit; i++) {
            LogBuffer.Entry e = shown.get(i);
            LinearLayout cardLayout = new LinearLayout(this);
            cardLayout.setOrientation(
                    LinearLayout.VERTICAL);
            cardLayout.setBackground(card(SURFACE2, 16,
                    BORDER));
            cardLayout.setPadding(dp(13), dp(11), dp(13),
                    dp(11));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams
                                    .MATCH_PARENT,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT);
            lp.topMargin = dp(9);
            cardLayout.setLayoutParams(lp);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView catBadge = text(e.category, 11,
                    Color.WHITE, true);
            catBadge.setBackground(card(
                    categoryColor(e.category), 999, 0));
            catBadge.setPadding(dp(9), dp(3), dp(9),
                    dp(3));
            head.addView(catBadge);
            if (!e.code.isEmpty()) {
                TextView codeBadge = text(e.code, 11,
                        Color.parseColor("#8FFFD2"), true);
                codeBadge.setTypeface(Typeface.MONOSPACE,
                        Typeface.BOLD);
                codeBadge.setBackground(card(
                        Color.parseColor("#3A2030"), 999,
                        Color.parseColor("#00A874")));
                codeBadge.setPadding(dp(9), dp(3), dp(9),
                        dp(3));
                LinearLayout.LayoutParams clp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT);
                clp.leftMargin = dp(7);
                head.addView(codeBadge, clp);
            }
            TextView time = text(e.timeText(), 11.5f,
                    FAINT, false);
            time.setGravity(Gravity.END);
            head.addView(time, new LinearLayout
                    .LayoutParams(0,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT, 1f));
            cardLayout.addView(head);
            TextView msg = text(e.message, 13.5f, TEXT,
                    false);
            msg.setMaxLines(3);
            msg.setEllipsize(android.text.TextUtils
                    .TruncateAt.END);
            msg.setPadding(0, dp(7), 0, 0);
            cardLayout.addView(msg);
            cardLayout.setOnClickListener(v ->
                    new AlertDialog.Builder(this,
                            getResources().getIdentifier(
                                    "MdroidDialog", "style",
                                    getPackageName()))
                            .setTitle(e.category
                                    + (e.code.isEmpty() ? ""
                                            : " · " + e.code))
                            .setMessage(e.timeText()
                                    + "\n\n" + e.message)
                            .setPositiveButton("Copy",
                                    (d, w) -> {
                                android.content
                                        .ClipboardManager cm =
                                        (android.content
                                                .ClipboardManager)
                                                getSystemService(
                                                CLIPBOARD_SERVICE);
                                if (cm != null) {
                                    cm.setPrimaryClip(
                                            android.content
                                                    .ClipData
                                                    .newPlainText(
                                                    "error",
                                                    e.fullText()));
                                }
                                Toast.makeText(this,
                                        "Copied",
                                        Toast.LENGTH_SHORT)
                                        .show();
                            })
                            .setNegativeButton("Close", null)
                            .show());
            errorLogList.addView(cardLayout);
        }
        if (shown.size() > limit) {
            note(errorLogList, "Showing newest " + limit
                    + " — use search/filter for older.");
        }
    }

    private EditText updateRepoField;

    private void buildUpdateCheck(LinearLayout about) {
        updateRepoField = field(about,
                "GitHub repo for update check (owner/repo)",
                "e.g. your-name/mdroid-ai",
                aiPrefs().getString("update_repo", ""),
                false, false, false);
        TextView status = note(about, "Set your repo once it "
                + "exists on GitHub, then check for a newer "
                + "release.");
        LinearLayout row = buttonRow(about);
        addToRow(row, pillButton("Check for updates", true,
                v -> checkForUpdates(status)), true);
    }

    private void checkForUpdates(TextView status) {
        String repo = updateRepoField.getText().toString()
                .trim();
        aiPrefs().edit().putString("update_repo", repo)
                .apply();
        if (!repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+")) {
            status.setText("No repo set yet. Create the "
                    + "GitHub repo first, then enter "
                    + "owner/repo here.");
            return;
        }
        status.setText("Checking " + repo + "…");
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL("https://api.github.com/repos/"
                                + repo + "/releases/latest")
                                .openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(30000);
                conn.setRequestProperty("Accept",
                        "application/vnd.github+json");
                conn.setRequestProperty("User-Agent",
                        "MdroidAI");
                int code = conn.getResponseCode();
                if (code == 404) {
                    throw new java.io.IOException(
                            "no releases found for " + repo
                                    + " yet");
                }
                if (code < 200 || code >= 300) {
                    throw new java.io.IOException(
                            "GitHub HTTP " + code);
                }
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(
                                conn.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line);
                    }
                }
                JSONObject release = new JSONObject(
                        sb.toString());
                String tag = release.optString("tag_name",
                        "");
                String url = release.optString("html_url",
                        "");
                String current = getPackageManager()
                        .getPackageInfo(getPackageName(), 0)
                        .versionName;
                boolean newer = compareVersions(
                        tag.replaceAll("^v", ""), current) > 0;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    status.setText(newer
                            ? "Update available: " + tag
                                    + " (you have " + current
                                    + ")"
                            : "You are up to date (" + current
                                    + ", latest " + tag + ")");
                    if (newer && !url.isEmpty()) {
                        confirmAction("Open release page?",
                                tag + " is available. Open "
                                        + "GitHub to download?",
                                () -> {
                                    try {
                                        startActivity(
                                                new Intent(
                                                        Intent.ACTION_VIEW,
                                                        Uri.parse(url)));
                                    } catch (Exception e) {
                                        Toast.makeText(this,
                                                "No browser "
                                                        + "found",
                                                Toast.LENGTH_SHORT)
                                                .show();
                                    }
                                });
                    }
                });
            } catch (Exception e) {
                LogBuffer.log("update", e.getMessage());
                runOnUiThread(() -> status.setText(
                        "Update check failed: "
                                + e.getMessage()));
            }
        }).start();
    }

    private int compareVersions(String a, String b) {
        String[] pa = a.split("[^0-9]+");
        String[] pb = b.split("[^0-9]+");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = i < pa.length && !pa[i].isEmpty()
                    ? Integer.parseInt(pa[i]) : 0;
            int vb = i < pb.length && !pb[i].isEmpty()
                    ? Integer.parseInt(pb[i]) : 0;
            if (va != vb) return Integer.compare(va, vb);
        }
        return 0;
    }

}
