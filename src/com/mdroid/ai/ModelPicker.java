package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Chat model switcher (v0.13): slim rectangular MODEL bar
 * under the header / Sound-Voice-Live Coding row, and a
 * Choose model panel with Search models + Fetch models.
 * Reuses the same models_cache and /models fetch as the
 * Full Agent and Settings pickers. Switching writes the
 * shared "model" pref and syncs the active provider
 * profile, so chat, Full Agent, Phone Agent and Settings
 * all stay in sync. No provider names or defaults.
 */
final class ModelPicker {
    private ModelPicker() { }

    interface OnChanged {
        void onModelChanged(String model);
    }

    private static SharedPreferences prefs(Activity a) {
        return a.getSharedPreferences("ai_agent",
                Activity.MODE_PRIVATE);
    }

    static String currentModel(Activity a) {
        return prefs(a).getString("model", "").trim();
    }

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

    private static int dialogStyle(Activity a) {
        return a.getResources().getIdentifier("MdroidDialog",
                "style", a.getPackageName());
    }

    // ------------------------------------------------ bar

    /**
     * Slim rectangular MODEL bar: "MODEL  <name>  v".
     * Long names ellipsize; height is fixed so the
     * composer and bottom nav never move. The model name
     * TextView is stored as the bar's tag for refreshBar().
     */
    static LinearLayout createBar(Activity a, Theme theme,
            OnChanged onChanged) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(card(a, theme.surface, 6,
                theme.border));
        bar.setPadding(dp(a, 12), dp(a, 4), dp(a, 12),
                dp(a, 4));
        bar.setContentDescription("Choose model");
        TextView label = new TextView(a);
        label.setText("MODEL");
        label.setTextSize(11);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextColor(theme.muted);
        label.setLetterSpacing(0.12f);
        bar.addView(label);
        TextView name = new TextView(a);
        name.setTextSize(14);
        name.setTextColor(theme.text);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setPadding(dp(a, 10), 0, dp(a, 6), 0);
        bar.addView(name, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView triangle = new TextView(a);
        triangle.setText("\u25BC");
        triangle.setTextSize(11);
        triangle.setTextColor(theme.accent);
        bar.addView(triangle);
        bar.setTag(name);
        bar.setOnClickListener(v -> open(a, theme, onChanged));
        refreshBar(a, bar);
        return bar;
    }

    static void refreshBar(Activity a, LinearLayout bar) {
        if (bar == null) return;
        Object tag = bar.getTag();
        if (!(tag instanceof TextView)) return;
        String model = currentModel(a);
        ((TextView) tag).setText(model.isEmpty()
                ? "No model set" : model);
    }

    // ------------------------------------------------ logic
    // Pure helpers, host-tested.

    /** Strip trailing slashes and a /chat/completions tail. */
    static String normalizeBase(String base) {
        String b = base == null ? "" : base.trim();
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        if (b.endsWith("/chat/completions")) {
            b = b.substring(0, b.length()
                    - "/chat/completions".length());
        }
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        return b;
    }

    /** Current model pinned first, rest in given order,
     *  duplicates and blanks removed. */
    static List<String> orderIds(List<String> ids,
            String current) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (current != null && !current.trim().isEmpty()) {
            set.add(current.trim());
        }
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.trim().isEmpty()) {
                    set.add(id.trim());
                }
            }
        }
        return new ArrayList<>(set);
    }

    /** Case-insensitive substring filter; blank query
     *  returns everything. */
    static List<String> filterIds(List<String> ids,
            String query) {
        String q = query == null ? ""
                : query.trim().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        if (ids == null) return out;
        for (String id : ids) {
            if (q.isEmpty() || id.toLowerCase(Locale.ROOT)
                    .contains(q)) {
                out.add(id);
            }
        }
        return out;
    }

    // ------------------------------------------------ picker

    private static boolean fetching;

    static void open(Activity a, Theme theme,
            OnChanged onChanged) {
        SharedPreferences p = prefs(a);
        String base = p.getString("base_url", "").trim();
        String current = currentModel(a);
        if (base.isEmpty() || current.isEmpty()) {
            new AlertDialog.Builder(a, dialogStyle(a))
                    .setTitle("No model set")
                    .setMessage("Add your provider base URL "
                            + "and model in Settings, "
                            + "AI Provider first. Nothing is "
                            + "built in: your provider, "
                            + "your key.")
                    .setPositiveButton("Open Settings",
                            (d, w) -> {
                                Intent i = new Intent(a,
                                        SettingsActivity.class);
                                i.putExtra("open_section",
                                        "AI Provider");
                                a.startActivity(i);
                            })
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        List<String> cached = readCache(p, base);
        if (!cached.isEmpty()) {
            showPanel(a, theme, orderIds(cached, current),
                    current, onChanged);
        } else {
            fetch(a, theme, onChanged, true);
        }
    }

    private static List<String> readCache(
            SharedPreferences p, String base) {
        List<String> ids = new ArrayList<>();
        try {
            JSONObject cache = new JSONObject(
                    p.getString("models_cache", "{}"));
            if (base.equals(cache.optString("base_url"))) {
                JSONArray arr = cache.optJSONArray("ids");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        ids.add(arr.getString(i));
                    }
                }
            }
        } catch (Exception ignored) { }
        return ids;
    }

    private static java.util.Set<String> disabledModels(
            Activity a) {
        java.util.Set<String> out = new java.util.HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs(a)
                    .getString("disabled_models", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.getString(i));
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** Fetch /models from the user's own provider, update
     *  models_cache, then show the panel. On failure the
     *  panel still opens with the current model so Fetch
     *  models can be retried from inside it. */
    private static void fetch(Activity a, Theme theme,
            OnChanged onChanged, boolean showPanelAfter) {
        if (fetching) return;
        fetching = true;
        Toast.makeText(a, "Fetching models\u2026",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String error = null;
            List<String> ids = new ArrayList<>();
            try {
                SharedPreferences p = prefs(a);
                String base = normalizeBase(
                        p.getString("base_url", ""));
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(base + "/models")
                                .openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(60000);
                String key = p.getString("api_key", "")
                        .trim();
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
                if (data == null) {
                    data = root.optJSONArray("models");
                }
                LinkedHashSet<String> set =
                        new LinkedHashSet<>();
                if (data != null) {
                    for (int i = 0; i < data.length(); i++) {
                        Object item = data.get(i);
                        String id = item instanceof JSONObject
                                ? ((JSONObject) item)
                                        .optString("id", "")
                                : String.valueOf(item);
                        if (!id.isEmpty()) set.add(id);
                    }
                }
                ids = new ArrayList<>(set);
                java.util.Collections.sort(ids);
                if (ids.isEmpty()) {
                    throw new Exception("Provider returned "
                            + "an empty model list.");
                }
                try {
                    JSONObject cache = new JSONObject();
                    cache.put("base_url",
                            p.getString("base_url", ""));
                    JSONArray arr = new JSONArray();
                    for (String id : ids) arr.put(id);
                    cache.put("ids", arr);
                    p.edit().putString("models_cache",
                            cache.toString()).apply();
                } catch (Exception ignored) { }
            } catch (Exception e) {
                error = e.getMessage() == null
                        ? "Could not fetch models."
                        : e.getMessage();
            }
            final String err = error;
            final List<String> result = ids;
            a.runOnUiThread(() -> {
                fetching = false;
                if (a.isFinishing() || a.isDestroyed()) {
                    return;
                }
                if (err != null) {
                    Toast.makeText(a, err,
                            Toast.LENGTH_LONG).show();
                }
                if (showPanelAfter) {
                    String current = currentModel(a);
                    List<String> show = result.isEmpty()
                            ? orderIds(readCache(prefs(a),
                                    prefs(a).getString(
                                            "base_url", "")
                                            .trim()),
                                    current)
                            : orderIds(result, current);
                    showPanel(a, theme, show, current,
                            onChanged);
                }
            });
        }, "model-fetch").start();
    }

    private static void showPanel(Activity a, Theme theme,
            List<String> ids, String current,
            OnChanged onChanged) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 18), dp(a, 8), dp(a, 18),
                dp(a, 4));
        EditText search = new EditText(a);
        search.setHint("Search models");
        search.setTextColor(theme.text);
        search.setHintTextColor(theme.muted);
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setBackground(card(a, theme.surface, 6,
                theme.border));
        search.setPadding(dp(a, 12), dp(a, 10), dp(a, 12),
                dp(a, 10));
        search.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(search, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout rows = new LinearLayout(a);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(0, dp(a, 8), 0, dp(a, 4));
        scroll.addView(rows, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(a, 340));
        box.addView(scroll, scrollLp);

        final AlertDialog[] dialogRef = new AlertDialog[1];
        Runnable rebuild = () -> {
            rows.removeAllViews();
            List<String> shown = filterIds(ids,
                    search.getText().toString());
            java.util.Set<String> disabled =
                    disabledModels(a);
            if (shown.isEmpty()) {
                TextView empty = new TextView(a);
                empty.setText(ids.isEmpty()
                        ? "No models yet. Tap Fetch models."
                        : "No model matches your search.");
                empty.setTextColor(theme.muted);
                empty.setTextSize(14);
                empty.setPadding(dp(a, 4), dp(a, 12),
                        dp(a, 4), dp(a, 12));
                rows.addView(empty);
                return;
            }
            for (String id : shown) {
                final String chosen = id;
                boolean isCurrent = id.equals(current);
                boolean off = disabled.contains(id);
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(card(a,
                        isCurrent ? theme.surface2
                                : theme.surface,
                        6, isCurrent ? theme.accent
                                : theme.border));
                row.setPadding(dp(a, 12), dp(a, 10),
                        dp(a, 12), dp(a, 10));
                TextView name = new TextView(a);
                name.setText(id);
                name.setTextSize(14);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setTextColor(off ? theme.faint
                        : isCurrent ? theme.accent
                                : theme.text);
                row.addView(name,
                        new LinearLayout.LayoutParams(0,
                                ViewGroup.LayoutParams
                                        .WRAP_CONTENT, 1f));
                if (isCurrent) {
                    TextView tag = new TextView(a);
                    tag.setText("Current \u2713");
                    tag.setTextSize(12);
                    tag.setTypeface(Typeface.DEFAULT_BOLD);
                    tag.setTextColor(theme.accent);
                    tag.setPadding(dp(a, 8), 0, 0, 0);
                    row.addView(tag);
                } else if (off) {
                    TextView tag = new TextView(a);
                    tag.setText("Off");
                    tag.setTextSize(12);
                    tag.setTextColor(theme.faint);
                    tag.setPadding(dp(a, 8), 0, 0, 0);
                    row.addView(tag);
                }
                row.setContentDescription("Model " + id
                        + (isCurrent ? ", current" : ""));
                row.setOnClickListener(v -> {
                    if (off) {
                        Toast.makeText(a, "Model is OFF "
                                + "\u2014 turn it on in the "
                                + "Settings, AI Provider "
                                + "first",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    prefs(a).edit()
                            .putString("model", chosen)
                            .apply();
                    Providers.syncActive(prefs(a));
                    Toast.makeText(a,
                            "\u2713 Model: " + chosen,
                            Toast.LENGTH_LONG).show();
                    if (dialogRef[0] != null) {
                        dialogRef[0].dismiss();
                    }
                    if (onChanged != null) {
                        onChanged.onModelChanged(chosen);
                    }
                });
                LinearLayout.LayoutParams rlp =
                        new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams
                                        .MATCH_PARENT,
                                ViewGroup.LayoutParams
                                        .WRAP_CONTENT);
                rlp.bottomMargin = dp(a, 6);
                rows.addView(row, rlp);
            }
        };
        rebuild.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence s, int st, int c, int af) { }
            @Override public void onTextChanged(
                    CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(
                    Editable e) {
                rebuild.run();
            }
        });

        Button fetchButton = new Button(a);
        fetchButton.setText("Fetch models");
        fetchButton.setAllCaps(false);
        fetchButton.setTextSize(14);
        fetchButton.setTextColor(theme.text);
        fetchButton.setBackground(card(a, theme.surface2, 6,
                theme.border));
        fetchButton.setMinHeight(0);
        fetchButton.setMinimumHeight(0);
        LinearLayout.LayoutParams fetchLp =
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(a, 44));
        fetchLp.topMargin = dp(a, 6);
        box.addView(fetchButton, fetchLp);

        AlertDialog dialog = new AlertDialog.Builder(a,
                dialogStyle(a))
                .setTitle("Choose model")
                .setView(box)
                .setNegativeButton("Cancel", null)
                .create();
        dialogRef[0] = dialog;
        fetchButton.setOnClickListener(v -> {
            dialog.dismiss();
            fetch(a, theme, onChanged, true);
        });
        dialog.show();
    }
}
