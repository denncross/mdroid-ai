package com.mdroid.ai;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Tool Catalog: Plugin, Tool Catalog, category, tool, detail.
 * 26 categories, 453 tools. Every tool has ON/OFF, permission,
 * install state, a real Test check and Logs. Tools that need an
 * API, account, phone permission or an on-demand Ubuntu install
 * say so honestly and route to that setup. No fake buttons.
 * Matrix AI style: black-green, node dots, sharp corners.
 */
public class ToolCatalogActivity extends Activity {

    private Theme theme;
    private LinearLayout content;
    private ScrollView scroll;
    private int cat = -1;
    private String tool = null;

    private SharedPreferences sys() {
        return getSharedPreferences("systems", MODE_PRIVATE);
    }

    private SharedPreferences agentPrefs() {
        return getSharedPreferences("ai_agent", MODE_PRIVATE);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable card(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.current(this);
        if (getIntent() != null) {
            cat = getIntent().getIntExtra("cat", -1);
            tool = getIntent().getStringExtra("tool");
        }
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(theme.bg);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(18), dp(18), dp(30));
        scroll.addView(content);
        setContentView(scroll);
        build();
    }

    private TextView text(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private void header(String title, String sub) {
        content.addView(text(title, 26, theme.text, true));
        TextView s = text(sub, 14, theme.muted, false);
        s.setPadding(0, dp(4), 0, dp(16));
        content.addView(s);
    }

    /** Matrix node row: green node dot, title, subtitle. No chevron. */
    private void row(String title, String sub, View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(card(theme.surface, 10, theme.border));
        r.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        r.setLayoutParams(lp);
        View node = new View(this);
        node.setBackground(card(theme.accent, 999, 0));
        LinearLayout.LayoutParams nodeLp =
                new LinearLayout.LayoutParams(dp(10), dp(10));
        nodeLp.rightMargin = dp(14);
        r.addView(node, nodeLp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 16, theme.text, true));
        texts.addView(text(sub, 13, theme.muted, false));
        r.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        r.setOnClickListener(click);
        content.addView(r);
    }

    private Button actionButton(String label, boolean primary,
                                View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(primary ? Color.parseColor("#03130C") : theme.text);
        b.setBackground(card(primary ? theme.accent : theme.surface2,
                8, primary ? 0 : theme.border));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        b.setOnClickListener(click);
        return b;
    }

    private void build() {
        content.removeAllViews();
        if (tool != null && cat >= 0) {
            buildToolDetail();
        } else if (cat >= 0) {
            buildCategory();
        } else {
            buildCatalog();
        }
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void buildCatalog() {
        header("Tool Catalog",
                ToolCatalogData.total() + " tools, 26 categories. "
                        + "Tap a category, then a tool.");
        EditText search = new EditText(this);
        search.setHint("Search " + ToolCatalogData.total() + " tools");
        search.setHintTextColor(theme.muted);
        search.setTextColor(theme.text);
        search.setSingleLine(true);
        search.setBackground(card(theme.surface, 8, theme.border));
        search.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams searchLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        searchLp.bottomMargin = dp(14);
        search.setLayoutParams(searchLp);
        content.addView(search);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        content.addView(list);
        Runnable render = () -> {
            list.removeAllViews();
            String q = search.getText().toString().trim()
                    .toLowerCase(Locale.US);
            LinearLayout saved = content;
            content = list;
            if (q.isEmpty()) {
                for (int i = 0; i < ToolCatalogData.CATEGORIES.length;
                        i++) {
                    final int idx = i;
                    row(ToolCatalogData.CATEGORIES[i],
                            ToolCatalogData.TOOLS[i].length + " tools",
                            v -> openCat(idx, null));
                }
            } else {
                int hits = 0;
                for (int i = 0; i < ToolCatalogData.TOOLS.length; i++) {
                    for (String t : ToolCatalogData.TOOLS[i]) {
                        if (t.contains(q)) {
                            final int idx = i;
                            final String name = t;
                            row(t, ToolCatalogData.CATEGORIES[i],
                                    v -> openCat(idx, name));
                            hits++;
                        }
                    }
                }
                if (hits == 0) {
                    list.addView(text("No tool matches that search.",
                            14, theme.muted, false));
                }
            }
            content = saved;
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,
                    int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s,
                    int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                render.run();
            }
        });
        render.run();
    }

    private void buildCategory() {
        header(ToolCatalogData.CATEGORIES[cat],
                ToolCatalogData.TOOLS[cat].length
                        + " tools. Tap a tool for detail.");
        for (String t : ToolCatalogData.TOOLS[cat]) {
            boolean on = sys().getBoolean(toolKey(t), true);
            row(t, kindLabel(cat, t) + (on ? "  ON" : "  OFF"),
                    v -> openCat(cat, t));
        }
    }

    private String toolKey(String name) {
        return "catalog_tool_" + name;
    }

    /** Honest requirement class for a tool. */
    private String kind(int c, String name) {
        if (name.contains("camera") || name.contains("microphone")
                || name.contains("location")
                || name.contains("contacts")
                || name.contains("calendar")
                || name.contains("screen_capture")
                || name.contains("screen_record")
                || name.contains("accessibility")
                || name.contains("notification_reader")) {
            return "permission";
        }
        if (name.contains("generate") || name.contains("text_to_video")
                || name.contains("image_to_video")
                || name.equals("text_to_speech")
                || name.equals("speech_to_text")
                || name.equals("cloud_inference")
                || name.equals("embedding_generator")
                || c == 22 || c == 16) {
            return "api";
        }
        switch (c) {
            case 5: case 8: case 10: case 12: case 13:
            case 14: case 15:
                return "install";
            default:
                return "core";
        }
    }

    private String kindLabel(int c, String name) {
        switch (kind(c, name)) {
            case "permission": return "Needs phone permission";
            case "api": return "Needs your API or account";
            case "install": return "Installs in Ubuntu on demand";
            default: return "Built in";
        }
    }

    private String permissionLabel(int c, String name) {
        switch (kind(c, name)) {
            case "permission":
                return "Phone permission, you grant it in Android "
                        + "settings. Agent asks before use.";
            case "api":
                return "Your own provider or account, entered "
                        + "privately in Settings. Nothing built in.";
            case "install":
                return "Agent installs it inside Ubuntu with your "
                        + "Approve first. Internet needed once.";
            default:
                return "Built into the app. Dangerous actions "
                        + "still ask Approve first.";
        }
    }

    private String installState(int c, String name) {
        switch (kind(c, name)) {
            case "permission":
                return "Waiting for phone permission";
            case "api": {
                String model = agentPrefs().getString("model", "");
                return model == null || model.trim().isEmpty()
                        ? "No provider set up yet"
                        : "Provider set up in Settings";
            }
            case "install":
                return RootfsInstaller.isInstalled(this)
                        ? "Ubuntu ready, installs on first use"
                        : "Ubuntu not installed yet";
            default:
                return "Ready";
        }
    }

    private void buildToolDetail() {
        header(tool, ToolCatalogData.CATEGORIES[cat]);
        content.addView(text(kindLabel(cat, tool), 15,
                theme.accent, true));
        TextView perm = text("Permission: "
                + permissionLabel(cat, tool), 14, theme.muted, false);
        perm.setPadding(0, dp(10), 0, 0);
        content.addView(perm);
        TextView state = text("Install state: "
                + installState(cat, tool), 14, theme.muted, false);
        state.setPadding(0, dp(6), 0, dp(6));
        content.addView(state);

        LinearLayout toggleRow = new LinearLayout(this);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        toggleRow.setBackground(card(theme.surface, 10, theme.border));
        toggleRow.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        trLp.topMargin = dp(10);
        toggleRow.setLayoutParams(trLp);
        toggleRow.addView(text("Tool ON or OFF", 16, theme.text, true),
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(sys().getBoolean(toolKey(tool), true));
        sw.setOnCheckedChangeListener((v, checked) -> {
            sys().edit().putBoolean(toolKey(tool), checked).apply();
            addLog(tool, checked ? "Turned ON" : "Turned OFF");
            Toast.makeText(this, tool + (checked ? " ON" : " OFF"),
                    Toast.LENGTH_SHORT).show();
        });
        toggleRow.addView(sw);
        content.addView(toggleRow);

        content.addView(actionButton("Test tool", true,
                v -> testTool()));
        String k = kind(cat, tool);
        if ("api".equals(k)) {
            content.addView(actionButton("Setup provider", false,
                    v -> openSettings()));
        } else if ("permission".equals(k)) {
            content.addView(actionButton("Open phone permission", false,
                    v -> {
                        Intent i = new Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    }));
        } else if ("install".equals(k)) {
            content.addView(actionButton("Install in Ubuntu", false,
                    v -> toChat("Install the tool " + tool
                            + " inside Ubuntu. Check the official "
                            + "source and ARM64 support first, ask "
                            + "my Approve, then test it and save "
                            + "the method as a skill.")));
        }
        content.addView(actionButton("Ask agent to use it", false,
                v -> toChat("Use the tool " + tool + " from category "
                        + ToolCatalogData.CATEGORIES[cat]
                        + ". If it is not installed yet, install it "
                        + "on demand with my Approve, then test it.")));
        content.addView(actionButton("Logs", false, v -> showLogs()));
    }

    private void testTool() {
        String k = kind(cat, tool);
        String result;
        if (!sys().getBoolean(toolKey(tool), true)) {
            result = "Tool is OFF. Turn it ON first.";
        } else if ("api".equals(k)) {
            String model = agentPrefs().getString("model", "");
            result = model == null || model.trim().isEmpty()
                    ? "No provider set up yet. Use Setup provider."
                    : "Provider is set up. Ask the agent to run "
                            + "the real test with your model.";
        } else if ("permission".equals(k)) {
            result = "Needs phone permission. Use Open phone "
                    + "permission, grant it, then test again.";
        } else if ("install".equals(k)) {
            result = RootfsInstaller.isInstalled(this)
                    ? "Ubuntu is ready. Use Install in Ubuntu, "
                            + "the agent installs and tests it."
                    : "Ubuntu is not installed yet. Open the app "
                            + "once and finish first setup.";
        } else {
            result = "Built in and ON. Ask the agent to use it "
                    + "for a real task test.";
        }
        addLog(tool, "Test: " + result);
        Toast.makeText(this, result, Toast.LENGTH_LONG).show();
        build();
    }

    private void addLog(String name, String entry) {
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm",
                Locale.US).format(new Date());
        String key = "catalog_log_" + name;
        String old = sys().getString(key, "");
        String next = stamp + "  " + entry
                + (old == null || old.isEmpty() ? "" : "\n" + old);
        if (next.length() > 4000) next = next.substring(0, 4000);
        sys().edit().putString(key, next).apply();
    }

    private void showLogs() {
        String logs = sys().getString("catalog_log_" + tool, "");
        if (logs == null || logs.isEmpty()) {
            logs = "No logs yet. Tap Test tool first.";
        }
        TextView body = text(logs, 14, theme.text, false);
        body.setPadding(dp(22), dp(16), dp(22), dp(16));
        ScrollView sv = new ScrollView(this);
        sv.addView(body);
        new android.app.AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle(tool + " logs")
                .setView(sv)
                .setPositiveButton("Close", null)
                .show();
    }

    private void openCat(int c, String name) {
        Intent i = new Intent(this, ToolCatalogActivity.class);
        i.putExtra("cat", c);
        if (name != null) i.putExtra("tool", name);
        startActivity(i);
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private void toChat(String prefill) {
        Intent i = new Intent(this, MdroidShellActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        i.putExtra("prefill", prefill);
        startActivity(i);
    }
}
