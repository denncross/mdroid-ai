package com.mdroid.ai;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Split view (Phase 4): simple chat panel + Local Web WebView
 *  with a draggable divider. The full agent lives in Mdroid AI;
 *  this is a companion view for watching a local page while
 *  chatting. */
public class SplitActivity extends Activity {

    private LinearLayout root;
    private LinearLayout chatPane;
    private LinearLayout webPane;
    private View divider;
    private android.webkit.WebView web;
    private float splitRatio = 0.5f;
    private boolean vertical = true;

    private int dp(int v) {
        return Math.round(v * getResources()
                .getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        Theme theme = Theme.current(this);
        vertical = getResources().getConfiguration()
                .orientation
                != android.content.res.Configuration
                        .ORIENTATION_LANDSCAPE;
        root = new LinearLayout(this);
        root.setOrientation(vertical
                ? LinearLayout.VERTICAL
                : LinearLayout.HORIZONTAL);
        root.setBackgroundColor(theme.bg);

        // Chat pane: quick note + open full Mdroid AI.
        chatPane = new LinearLayout(this);
        chatPane.setOrientation(LinearLayout.VERTICAL);
        chatPane.setBackgroundColor(theme.surface);
        chatPane.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView title = new TextView(this);
        title.setText("Mdroid AI (split)");
        title.setTextColor(theme.text);
        title.setTextSize(17);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        chatPane.addView(title);
        TextView hint = new TextView(this);
        hint.setText("Watch your Local Web page while you "
                + "chat. Drag the divider to resize. The full "
                + "agent (tools, MCP, skills) opens below; "
                + "this pane keeps the page visible beside "
                + "your notes.");
        hint.setTextColor(theme.muted);
        hint.setTextSize(13);
        hint.setPadding(0, dp(6), 0, dp(10));
        chatPane.addView(hint);
        EditText notes = new EditText(this);
        notes.setHint("Notes / prompt draft…");
        notes.setTextColor(theme.text);
        notes.setHintTextColor(theme.faint);
        notes.setMinLines(4);
        notes.setGravity(Gravity.TOP);
        ScrollView noteScroll = new ScrollView(this);
        noteScroll.addView(notes);
        chatPane.addView(noteScroll,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0, 1f));
        Button openAgents = new Button(this);
        openAgents.setText("Open Mdroid AI");
        openAgents.setAllCaps(false);
        openAgents.setTextColor(Color.WHITE);
        UiFx.styleButton(openAgents, true);
        openAgents.setOnClickListener(v -> startActivity(
                new android.content.Intent(this,
                        AiAgentActivity.class)));
        chatPane.addView(openAgents);
        root.addView(chatPane, paneParams(splitRatio));

        // Divider (draggable)
        divider = new View(this);
        divider.setBackgroundColor(theme.accent);
        LinearLayout.LayoutParams divLp = vertical
                ? new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(10))
                : new LinearLayout.LayoutParams(dp(10),
                        LinearLayout.LayoutParams.MATCH_PARENT);
        divider.setLayoutParams(divLp);
        divider.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_MOVE) {
                int[] loc = new int[2];
                root.getLocationOnScreen(loc);
                float pos = vertical
                        ? (event.getRawY() - loc[1])
                                / Math.max(1, root.getHeight())
                        : (event.getRawX() - loc[0])
                                / Math.max(1, root.getWidth());
                splitRatio = Math.max(0.2f,
                        Math.min(0.8f, pos));
                chatPane.setLayoutParams(
                        paneParams(splitRatio));
                webPane.setLayoutParams(
                        paneParams(1f - splitRatio));
            }
            return true;
        });
        root.addView(divider);

        // Web pane
        webPane = new LinearLayout(this);
        webPane.setOrientation(LinearLayout.VERTICAL);
        LinearLayout urlRow = new LinearLayout(this);
        urlRow.setOrientation(LinearLayout.HORIZONTAL);
        urlRow.setPadding(dp(8), dp(6), dp(8), dp(6));
        EditText urlField = new EditText(this);
        String savedUrl = getSharedPreferences("local_web",
                MODE_PRIVATE).getString("url",
                        "http://127.0.0.1:8080");
        urlField.setText(savedUrl);
        urlField.setTextColor(theme.text);
        urlField.setSingleLine(true);
        urlField.setTextSize(13);
        urlRow.addView(urlField, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());
        Button go = new Button(this);
        go.setText("Go");
        go.setAllCaps(false);
        UiFx.styleButton(go, true);
        go.setOnClickListener(v -> {
            String u = urlField.getText().toString().trim();
            if (!u.contains("://")) u = "http://" + u;
            web.loadUrl(u);
        });
        urlRow.addView(go);
        Button openWeb = new Button(this);
        openWeb.setText("Local Web");
        openWeb.setAllCaps(false);
        UiFx.styleButton(openWeb, false);
        openWeb.setOnClickListener(v -> startActivity(
                new android.content.Intent(this,
                        LocalWebActivity.class)));
        urlRow.addView(openWeb);
        webPane.addView(urlRow);
        webPane.addView(web, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        web.loadUrl(savedUrl);
        root.addView(webPane, paneParams(1f - splitRatio));

        setContentView(root);
        root.post(() -> UiFx.stagger(root, 1));
    }

    @Override
    public void onConfigurationChanged(
            android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        // configChanges keeps this activity alive on rotation,
        // so re-lay the panes out ourselves (notes, ratio and
        // the WebView page all survive).
        vertical = config.orientation
                != android.content.res.Configuration
                        .ORIENTATION_LANDSCAPE;
        root.setOrientation(vertical
                ? LinearLayout.VERTICAL
                : LinearLayout.HORIZONTAL);
        chatPane.setLayoutParams(paneParams(splitRatio));
        webPane.setLayoutParams(paneParams(1f - splitRatio));
        divider.setLayoutParams(vertical
                ? new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(10))
                : new LinearLayout.LayoutParams(dp(10),
                        LinearLayout.LayoutParams.MATCH_PARENT));
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private LinearLayout.LayoutParams paneParams(float weight) {
        return vertical
                ? new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0, weight)
                : new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        weight);
    }
}
