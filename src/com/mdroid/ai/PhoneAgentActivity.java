package com.mdroid.ai;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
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

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Phone Agent screen + agent loop (v0.7).
 *
 * The user gives a command (typed or spoken). The model,
 * through the user's own configured provider, drives the
 * phone with phone_* tools executed by PhoneAgentService
 * (Accessibility). Max 20 steps, Stop any time, approval
 * before send/delete/login/pay-type taps, passwords and
 * codes are never read or typed.
 */
public class PhoneAgentActivity extends Activity {
    private static final int MAX_STEPS = 20;
    private static final Pattern RISKY = Pattern.compile(
            "(?i)\\b(send|submit|delete|remove|pay|buy|purchase"
            + "|checkout|login|log in|sign in|install|uninstall"
            + "|allow|grant|hantar|padam|bayar|beli|log masuk"
            + "|pasang|benarkan)\\b");

    private Theme theme;
    private TextView statusText;
    private EditText commandInput;
    private Button runButton;
    private Button stopButton;
    private Button soundButton;
    private Button voiceButton;
    private LinearLayout logLayout;
    private ScrollView logScroll;

    private volatile boolean running;
    private volatile HttpURLConnection currentConn;
    private AgentVoice voice;
    private boolean commandLocalLang;
    private final Set<String> rejectedLabels = new HashSet<>();
    private int consecutiveEmptyScreens;

    private SharedPreferences prefs() {
        return getSharedPreferences("ai_agent", MODE_PRIVATE);
    }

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

    // -------------------------------------------------- UI

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        theme = Theme.current(this);
        AgentSounds.init(this);
        voice = new AgentVoice(this,
                (message, failed) -> runOnUiThread(() ->
                        addLog("Voice", message, failed)));
        voice.init();
        buildScreen();
        String prefill = getIntent() == null ? null
                : getIntent().getStringExtra("prefill");
        if (prefill != null && !prefill.isEmpty()) {
            commandInput.setText(prefill);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        if (running) stopTask();
        if (voice != null) voice.shutdown();
        super.onDestroy();
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.bg);

        // Header.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(8), dp(8), dp(12), 0);
        Button back = iconButton("back", "Back",
                v -> finish());
        header.addView(back, lp(dp(44), dp(44)));
        ImageView phone = new ImageView(this);
        phone.setImageBitmap(Icons.bitmap("phone", dp(24),
                theme.accent));
        header.addView(phone, lp(dp(30), dp(30)));
        TextView title = text("Phone Agent", 20, theme.text,
                true);
        title.setPadding(dp(6), 0, 0, 0);
        header.addView(title, lp(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        statusText = text("", 13, theme.accent, true);
        statusText.setPadding(dp(10), dp(5), dp(10), dp(5));
        statusText.setBackground(card(theme.surface, 6,
                theme.border));
        header.addView(statusText);
        root.addView(header, lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(16), dp(16), dp(16));
        scroll.addView(body);
        root.addView(scroll, lp(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Setup explanation card.
        LinearLayout setup = panel();
        setup.addView(text("Let Mdroid AI control this phone",
                17, theme.text, true));
        TextView explain = text(
                "Phone Agent reads the screen and taps, types "
                + "and scrolls for you. Android needs your "
                + "permission first: turn ON Mdroid AI in "
                + "Accessibility Settings.\n\n"
                + "Visible screen text is sent to your own AI "
                + "provider, like chat. Passwords and codes "
                + "are never read or typed. Chat and the full "
                + "agent keep working with this OFF.",
                14, theme.muted, false);
        explain.setPadding(0, dp(8), 0, dp(12));
        setup.addView(explain);
        Button openSettings = rectButton(
                "Open Accessibility Settings", false);
        openSettings.setOnClickListener(v -> {
            try {
                startActivity(new Intent(
                        Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (Exception e) {
                Toast.makeText(this,
                        "Could not open Android Settings",
                        Toast.LENGTH_LONG).show();
            }
        });
        setup.addView(openSettings, lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));
        body.addView(setup);

        // Command card.
        LinearLayout command = panel();
        LinearLayout commandRow = new LinearLayout(this);
        commandRow.setOrientation(LinearLayout.HORIZONTAL);
        commandRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageView micIcon = new ImageView(this);
        micIcon.setImageBitmap(Icons.bitmap("mic", dp(22),
                theme.accent));
        commandRow.addView(micIcon, lp(dp(28), dp(28)));
        commandRow.addView(text("Your command", 16,
                theme.text, true));
        command.addView(commandRow);
        commandInput = new EditText(this);
        commandInput.setHint("Example: Open Chrome and search "
                + "for phone price");
        commandInput.setHintTextColor(theme.faint);
        commandInput.setTextColor(theme.text);
        commandInput.setTextSize(16);
        commandInput.setMinLines(2);
        commandInput.setMaxLines(4);
        commandInput.setGravity(Gravity.TOP);
        commandInput.setBackground(card(theme.surface2, 6,
                theme.border));
        commandInput.setPadding(dp(12), dp(10), dp(12),
                dp(10));
        LinearLayout.LayoutParams inputLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.topMargin = dp(10);
        command.addView(commandInput, inputLp);
        LinearLayout micRow = new LinearLayout(this);
        micRow.setOrientation(LinearLayout.HORIZONTAL);
        micRow.setPadding(0, dp(10), 0, 0);
        Button mic = rectButton("Speak command", false);
        mic.setOnClickListener(v -> startVoiceInput());
        micRow.addView(mic, lp(0, dp(48), 1f));
        body.addView(command);
        command.addView(micRow);

        runButton = rectButton("Run Phone Agent", true);
        runButton.setTextSize(17);
        runButton.setOnClickListener(v -> startTask());
        LinearLayout.LayoutParams runLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        runLp.topMargin = dp(14);
        body.addView(runButton, runLp);

        stopButton = rectButton("Stop", false);
        stopButton.setTextColor(Color.parseColor("#FF5A5A"));
        stopButton.setBackground(card(Color.TRANSPARENT, 6,
                Color.parseColor("#FF5A5A")));
        stopButton.setVisibility(View.GONE);
        stopButton.setOnClickListener(v -> stopTask());
        LinearLayout.LayoutParams stopLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        stopLp.topMargin = dp(10);
        body.addView(stopButton, stopLp);

        // Sound + voice toggles.
        LinearLayout toggles = new LinearLayout(this);
        toggles.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams togLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        togLp.topMargin = dp(12);
        soundButton = rectButton("", false);
        soundButton.setOnClickListener(v -> {
            boolean on = !AgentSounds.isEnabled(this);
            AgentSounds.setEnabled(this, on);
            refreshToggles();
            if (on) AgentSounds.tap();
        });
        LinearLayout.LayoutParams half = lp(0, dp(50), 1f);
        half.rightMargin = dp(6);
        toggles.addView(soundButton, half);
        voiceButton = rectButton("", false);
        voiceButton.setOnClickListener(v -> {
            boolean on = !AgentVoice.isEnabled(this);
            AgentVoice.setEnabled(this, on);
            if (!on && voice != null) voice.stop();
            refreshToggles();
        });
        LinearLayout.LayoutParams half2 = lp(0, dp(50), 1f);
        half2.leftMargin = dp(6);
        toggles.addView(voiceButton, half2);
        body.addView(toggles, togLp);
        refreshToggles();
        Button testVoice = rectButton("Test voice", false);
        testVoice.setOnClickListener(v -> {
            if (voice != null) {
                voice.test(AgentVoice.usesLocalLanguage(
                        commandInput.getText().toString()));
            }
        });
        LinearLayout.LayoutParams testLp = lp(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        testLp.topMargin = dp(10);
        body.addView(testVoice, testLp);

        // Step log.
        TextView logTitle = text("Steps", 16, theme.text,
                true);
        logTitle.setPadding(0, dp(18), 0, dp(8));
        body.addView(logTitle);
        logLayout = new LinearLayout(this);
        logLayout.setOrientation(LinearLayout.VERTICAL);
        body.addView(logLayout);
        logScroll = scroll;

        setContentView(root);
        refreshStatus();
    }

    private LinearLayout panel() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(card(theme.surface, 8, theme.border));
        p.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams params = lp(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(10);
        p.setLayoutParams(params);
        return p;
    }

    private Button rectButton(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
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

    private Button iconButton(String icon, String desc,
            View.OnClickListener listener) {
        Button b = new Button(this);
        b.setBackground(Icons.layered(this,
                card(theme.surface, 8, theme.border),
                icon, dp(20), dp(10)));
        b.setContentDescription(desc);
        b.setOnClickListener(listener);
        return b;
    }

    private void refreshToggles() {
        if (soundButton != null) {
            soundButton.setText("Agent sound: "
                    + (AgentSounds.isEnabled(this)
                            ? "ON" : "OFF"));
        }
        if (voiceButton != null) {
            voiceButton.setText("Agent voice: "
                    + (AgentVoice.isEnabled(this)
                            ? "ON" : "OFF"));
        }
    }

    private void refreshStatus() {
        if (statusText == null) return;
        boolean connected = PhoneAgentService.instance != null;
        boolean enabled = connected
                || PhoneAgentService.isEnabledInSettings(this);
        statusText.setText(enabled ? "Access ON"
                : "Access OFF");
        statusText.setTextColor(enabled ? theme.accent
                : Color.parseColor("#FF5A5A"));
    }

    private void addLog(String title, String body,
            boolean failed) {
        runOnUiThread(() -> {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setBackground(card(theme.surface, 6,
                    failed ? Color.parseColor("#FF5A5A")
                            : theme.border));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            ImageView icon = new ImageView(this);
            icon.setImageBitmap(Icons.bitmap(
                    failed ? "warning" : "check", dp(20),
                    failed ? Color.parseColor("#FF5A5A")
                            : theme.accent));
            row.addView(icon, lp(dp(26), dp(26)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(8), 0, 0, 0);
            texts.addView(text(title, 15, theme.text, true));
            if (body != null && !body.isEmpty()) {
                TextView b = text("", 14, theme.muted,
                        false);
                b.setText(Markdown.render(body));
                b.setPadding(0, dp(2), 0, 0);
                texts.addView(b);
            }
            row.addView(texts, lp(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams params = lp(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(8);
            logLayout.addView(row, params);
            if (logScroll != null) {
                logScroll.post(() -> logScroll.fullScroll(
                        View.FOCUS_DOWN));
            }
        });
    }

    // -------------------------------------------------- mic

    private void startVoiceInput() {
        if (LocalVoice.isPhoneMode(this)) {
            startRecognizerInput();
            return;
        }
        if (LocalVoice.isLocalMode(this)) {
            if (!LocalVoice.isDownloaded(this)) {
                LocalVoice.showNotDownloaded(this,
                        this::startRecognizerInput);
                return;
            }
            if (!LocalVoice.hasMicPermission(this)) {
                LocalVoice.requestMicPermission(this, 72);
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
                        commandInput.setText(text);
                        commandInput.setSelection(
                                text.length());
                    }

                    @Override
                    public void onError(String message) {
                        addLog("Voice input", message,
                                true);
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
        if (requestCode == 72 && grantResults.length > 0
                && grantResults[0] == android.content.pm
                        .PackageManager.PERMISSION_GRANTED) {
            startLocalVoiceInput();
        } else if (requestCode == 72) {
            addLog("Voice input",
                    "Microphone permission is needed for "
                    + "voice input.", true);
        }
    }

    private void startRecognizerInput() {
        Intent intent = new Intent(android.speech
                .RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(android.speech.RecognizerIntent
                .EXTRA_LANGUAGE_MODEL, android.speech
                        .RecognizerIntent
                        .LANGUAGE_MODEL_FREE_FORM);
        String lang = LocalVoice.language(this);
        if (!"auto".equals(lang)) {
            intent.putExtra(android.speech.RecognizerIntent
                    .EXTRA_LANGUAGE, lang);
        }
        intent.putExtra(android.speech.RecognizerIntent
                .EXTRA_PROMPT, "Speak to Mdroid AI");
        if (intent.resolveActivity(getPackageManager())
                != null) {
            try {
                startActivityForResult(intent, 71);
                return;
            } catch (Exception ignored) { }
        }
        Toast.makeText(this, LocalVoice.isPhoneMode(this)
                ? "Phone speech is not available on this "
                        + "phone. Choose Local model or "
                        + "Provider API in Settings, "
                        + "Speech-to-Text."
                : "No speech recognizer on this phone. "
                        + "Type the command instead.",
                Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onActivityResult(int requestCode,
            int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 71 && resultCode == RESULT_OK
                && data != null) {
            ArrayList<String> heard = data
                    .getStringArrayListExtra(android.speech
                            .RecognizerIntent.EXTRA_RESULTS);
            if (heard != null && !heard.isEmpty()) {
                commandInput.setText(heard.get(0));
                commandInput.setSelection(
                        heard.get(0).length());
            }
        }
    }

    // -------------------------------------------------- task

    private void startTask() {
        if (running) return;
        String command = commandInput.getText().toString()
                .trim();
        if (command.isEmpty()) {
            addLog("No command",
                    "Type or speak a command first.", true);
            return;
        }
        SharedPreferences p = prefs();
        if (p.getString("base_url", "").trim().isEmpty()
                || p.getString("model", "").trim().isEmpty()) {
            addLog("AI not set up",
                    "Set your provider and model in Settings, "
                    + "AI Provider first. Phone Agent uses "
                    + "the same provider as chat.", true);
            AgentSounds.error();
            return;
        }
        if (PhoneAgentService.instance == null) {
            boolean enabled = PhoneAgentService
                    .isEnabledInSettings(this);
            addLog("Accessibility is OFF",
                    enabled
                            ? "Mdroid AI is ON in Settings but "
                                    + "not connected yet. Turn "
                                    + "it OFF and ON again in "
                                    + "Accessibility Settings, "
                                    + "then run again."
                            : "Turn ON Mdroid AI in "
                                    + "Accessibility Settings "
                                    + "first (button above), "
                                    + "then run again. Chat "
                                    + "still works with it OFF.",
                    true);
            AgentSounds.error();
            refreshStatus();
            return;
        }
        running = true;
        answeredOnly = false;
        commandLocalLang = AgentVoice.usesLocalLanguage(command);
        rejectedLabels.clear();
        consecutiveEmptyScreens = 0;
        PhoneAgentService.stopRequested = false;
        PhoneAgentService.stopListener = this::stopTask;
        runOnUiThread(() -> {
            runButton.setVisibility(View.GONE);
            stopButton.setVisibility(View.VISIBLE);
        });
        addLog(L("Task", "Arahan"), command, false);
        AgentSounds.start();
        speak(commandLocalLang ? "Baik, saya buat sekarang."
                : "Okay, working on it.", true);
        new Thread(() -> agentLoop(command),
                "phone-agent").start();
    }

    private void stopTask() {
        PhoneAgentService.stopRequested = true;
        if (voice != null) voice.stop();
        HttpURLConnection conn = currentConn;
        if (conn != null) {
            try { conn.disconnect(); }
            catch (Exception ignored) { }
        }
    }

    /** Step text follows the command language. */
    private String L(String english, String localLang) {
        return commandLocalLang ? localLang : english;
    }

    private void speak(String text, boolean priority) {
        if (voice != null) {
            voice.speak(text, commandLocalLang, priority);
        }
    }

    private void agentLoop(String command) {
        PhoneAgentService service = PhoneAgentService.instance;
        String finalMessage = null;
        boolean failed = false;
        boolean stopped = false;
        try {
            JSONArray messages = new JSONArray();
            String prompt = systemPrompt()
                    + (commandLocalLang
                            ? "\nThe command is not in "
                                    + "English. Every sentence "
                                    + "and summary must stay in "
                                    + "the command's language."
                            : "\nThe command is in English. "
                                    + "Every sentence and "
                                    + "summary must be in "
                                    + "English.");
            messages.put(new JSONObject().put("role", "system")
                    .put("content", prompt));
            messages.put(new JSONObject().put("role", "user")
                    .put("content", command));
            service.showBar("Reading screen",
                    "Next: planning the task");
            int steps = 0;
            while (steps < MAX_STEPS) {
                if (PhoneAgentService.stopRequested) {
                    stopped = true;
                    break;
                }
                service.updateBar("Thinking",
                        "Next: choosing the next step");
                JSONObject message = callModel(messages);
                JSONArray calls = message
                        .optJSONArray("tool_calls");
                String content = message.isNull("content")
                        ? "" : message.optString("content", "");
                if (calls == null || calls.length() == 0) {
                    // A pure question needs no phone tool:
                    // a text answer is a valid finish, shown
                    // as a clean Done card. Only an empty
                    // reply with no tool use is an error.
                    if (content.trim().isEmpty()) {
                        throw new ProviderErrors.Clean(0,
                                L("The model returned an "
                                        + "empty reply and did "
                                        + "not use phone tools. "
                                        + "Try again, or pick a "
                                        + "tool-calling model in "
                                        + "Settings, AI "
                                        + "Provider.",
                                        "Model balas kosong dan "
                                        + "tak guna phone tools. "
                                        + "Cuba lagi, atau pilih "
                                        + "model yang sokong tool "
                                        + "calling dalam "
                                        + "Settings, AI "
                                        + "Provider."));
                    }
                    finalMessage = content.trim();
                    answeredOnly = steps == 0;
                    break;
                }
                // Append a clean assistant message (strict
                // providers reject null/extra fields).
                JSONObject assistant = new JSONObject();
                assistant.put("role", "assistant");
                assistant.put("content", content);
                assistant.put("tool_calls", calls);
                messages.put(assistant);
                if (!content.trim().isEmpty()) {
                    addLog("Agent", trimForLog(content), false);
                }
                for (int i = 0; i < calls.length()
                        && steps < MAX_STEPS; i++) {
                    if (PhoneAgentService.stopRequested) {
                        stopped = true;
                        break;
                    }
                    steps++;
                    JSONObject call = calls.getJSONObject(i);
                    String result = executeTool(call);
                    messages.put(new JSONObject()
                            .put("role", "tool")
                            .put("tool_call_id",
                                    call.optString("id",
                                            "call_" + i))
                            .put("content", result));
                    if (fatalMessage != null) {
                        finalMessage = fatalMessage;
                        fatalMessage = null;
                        failed = true;
                        steps = MAX_STEPS;
                        break;
                    }
                }
                if (stopped || failed) break;
                if (steps >= MAX_STEPS
                        && finalMessage == null) {
                    finalMessage = "Stopped after " + MAX_STEPS
                            + " steps so it does not loop "
                            + "forever. Run it again to "
                            + "continue, or give a smaller task.";
                    failed = true;
                }
            }
        } catch (Exception e) {
            if (PhoneAgentService.stopRequested) {
                stopped = true;
            } else {
                failed = true;
                finalMessage = ProviderErrors.cleanException(e);
            }
        } finally {
            running = false;
            PhoneAgentService.stopListener = null;
            if (service != null) service.hideOverlays();
            runOnUiThread(() -> {
                runButton.setVisibility(View.VISIBLE);
                stopButton.setVisibility(View.GONE);
                refreshStatus();
            });
            if (stopped) {
                addLog(L("Stopped", "Berhenti"),
                        L("Phone Agent stopped. Nothing else "
                                + "was tapped.",
                                "Phone Agent berhenti. Tiada "
                                + "apa-apa lagi ditekan."),
                        false);
                AgentSounds.stop();
                speak(commandLocalLang ? "Baik, saya berhenti."
                        : "Okay, stopped.", true);
            } else if (failed) {
                addLog(L("Could not finish", "Tak dapat siapkan"),
                        finalMessage == null
                                ? "Something went wrong."
                                : finalMessage, true);
                AgentSounds.error();
                speak(commandLocalLang
                        ? "Maaf, ada masalah. Saya berhenti."
                        : "Sorry, there was a problem. "
                                + "I stopped.", true);
            } else {
                addLog(answeredOnly
                                ? L("Answer", "Jawapan")
                                : L("Done", "Siap"),
                        finalMessage == null
                                ? "Task finished."
                                : finalMessage, false);
                AgentSounds.done();
                speak(shortSummary(finalMessage), true);
            }
        }
    }

    private volatile String fatalMessage;
    private volatile boolean answeredOnly;

    private String shortSummary(String message) {
        if (message == null || message.trim().isEmpty()) {
            return commandLocalLang ? "Siap." : "Done.";
        }
        String clean = message.replaceAll("[#*_`>]", "")
                .replaceAll("\\s+", " ").trim();
        int end = clean.indexOf(". ");
        if (end > 0) clean = clean.substring(0, end + 1);
        if (clean.length() > 160) {
            clean = clean.substring(0, 160);
        }
        return clean;
    }

    private String trimForLog(String s) {
        String clean = s.trim();
        return clean.length() > 300
                ? clean.substring(0, 300) + "..." : clean;
    }

    private String systemPrompt() {
        return "You are Mdroid AI Phone Agent. You control the "
                + "user's Android phone with the phone_* tools "
                + "to complete their command.\n"
                + "Rules:\n"
                + "- Reply in the same language as the command. "
                + "Match the command language exactly.\n"
                + "- Usually open the needed app first with "
                + "phone_open_app, then phone_read_screen. "
                + "After each action you get the new screen, "
                + "so do not read again unless needed.\n"
                + "- Tap by element index from the latest "
                + "screen, and also pass its label text so the "
                + "app can verify the target.\n"
                + "- To search: tap the search box, "
                + "phone_type the search text, then "
                + "phone_press_enter or tap a suggestion.\n"
                + "- Before opening a search result or link "
                + "the user did not explicitly ask to open, "
                + "call phone_request_approval first. The app "
                + "itself also asks approval before "
                + "send/delete/login/pay-type taps.\n"
                + "- Never type or ask for passwords or "
                + "verification codes. If a password or code "
                + "field appears, stop and tell the user to "
                + "type it themselves.\n"
                + "- Do not change phone settings (Wi-Fi, "
                + "Bluetooth, toggles) unless the user "
                + "explicitly asked. Showing a settings page "
                + "is fine.\n"
                + "- If the screen is empty or unreadable, the "
                + "app may block accessibility. Try once more, "
                + "then finish and say so plainly.\n"
                + "- Finish with a short summary when the "
                + "command is done. Do not keep tapping after "
                + "the goal is reached. Max " + MAX_STEPS
                + " steps."
                + "\n- If the command is a question that "
                + "needs no phone control, just answer it "
                + "in text without tools."
                + MdroidKnowledge.text(this);
    }

    // -------------------------------------------------- tools

    private String executeTool(JSONObject call) {
        PhoneAgentService service = PhoneAgentService.instance;
        if (service == null) {
            fatalMessage = "Accessibility turned OFF during "
                    + "the task. Turn Mdroid AI ON in "
                    + "Accessibility Settings and try again.";
            return fatalMessage;
        }
        JSONObject fn = call.optJSONObject("function");
        String name = fn == null ? ""
                : fn.optString("name", "");
        JSONObject args = new JSONObject();
        try {
            Object raw = fn == null ? null
                    : fn.opt("arguments");
            if (raw instanceof JSONObject) {
                args = (JSONObject) raw;
            } else if (raw instanceof String
                    && !((String) raw).trim().isEmpty()) {
                args = new JSONObject((String) raw);
            }
        } catch (Exception ignored) { }

        try {
            switch (name) {
                case "phone_read_screen": {
                    service.updateBar("Reading screen",
                            "Next: reading visible elements");
                    PhoneAgentService.Screen screen =
                            service.snapshot();
                    return screenResult(screen,
                            "Read the screen.");
                }
                case "phone_open_app": {
                    String app = args.optString("name", "");
                    service.updateBar("Opening app",
                            "Next: open " + app);
                    speak(commandLocalLang
                            ? "Saya buka " + app + "."
                            : "Opening " + app + ".", false);
                    PhoneAgentService.Result r =
                            service.openApp(app);
                    addLog(L("Open app", "Buka app"),
                            r.ok ? L(r.message,
                                    "Dah buka " + app + ".")
                                    : r.message, !r.ok);
                    if (r.ok) AgentSounds.tap();
                    return withScreen(service, r, true);
                }
                case "phone_tap": {
                    return tapTool(service, args);
                }
                case "phone_type": {
                    String textToType =
                            args.optString("text", "");
                    service.updateBar("Typing",
                            "Next: type \"" + trimForLog(
                                    textToType) + "\"");
                    speak(commandLocalLang
                            ? "Saya taip: "
                                    + shortText(textToType)
                            : "Typing: "
                                    + shortText(textToType),
                            false);
                    PhoneAgentService.Result r = service.type(
                            textToType,
                            args.optInt("index", -1),
                            args.optString("label", ""),
                            args.optBoolean("append", false));
                    addLog(L("Type", "Taip"),
                            r.ok ? L(r.message,
                                    "Dah taip \"" + textToType
                                            + "\".")
                                    : r.message, !r.ok);
                    if (r.fatal != null) {
                        fatalMessage = r.fatal;
                        return r.message;
                    }
                    return withScreen(service, r);
                }
                case "phone_press_enter": {
                    service.updateBar("Searching",
                            "Next: press Enter/Search");
                    PhoneAgentService.Result r =
                            service.pressEnter();
                    addLog(L("Enter/Search", "Enter/Search"),
                            r.ok ? L(r.message,
                                    "Dah tekan Enter/Search.")
                                    : r.message, !r.ok);
                    if (r.fatal != null) {
                        fatalMessage = r.fatal;
                        return r.message;
                    }
                    return withScreen(service, r);
                }
                case "phone_scroll": {
                    String dir = args.optString("direction",
                            "down");
                    service.updateBar("Scrolling",
                            "Next: scroll " + dir);
                    PhoneAgentService.Result r =
                            service.scroll(dir);
                    addLog(L("Scroll", "Scroll"),
                            r.ok ? L(r.message,
                                    "Dah scroll " + dir + ".")
                                    : r.message, !r.ok);
                    return withScreen(service, r);
                }
                case "phone_back": {
                    service.updateBar("Going back",
                            "Next: press Back");
                    PhoneAgentService.Result r = service.back();
                    addLog(L("Back", "Balik"),
                            r.ok ? L(r.message,
                                    "Dah tekan Back.")
                                    : r.message, !r.ok);
                    return withScreen(service, r);
                }
                case "phone_home": {
                    service.updateBar("Going home",
                            "Next: press Home");
                    PhoneAgentService.Result r = service.home();
                    addLog(L("Home", "Home"),
                            r.ok ? L(r.message,
                                    "Dah tekan Home.")
                                    : r.message, !r.ok);
                    return withScreen(service, r);
                }
                case "phone_request_approval": {
                    String action = args.optString("action",
                            "Continue?");
                    String detail = args.optString("detail",
                            "");
                    return approvalTool(service, action,
                            detail.isEmpty() ? action : detail,
                            "Nothing has been sent or changed "
                            + "yet.");
                }
                default:
                    return "Unknown tool: " + name
                            + ". Use the phone_* tools only.";
            }
        } catch (Exception e) {
            addLog(L("Step failed", "Langkah gagal"),
                    L("That step failed. The agent can try "
                            + "another way.",
                            "Langkah tu gagal. Agent boleh "
                            + "cuba cara lain."), true);
            return "Tool " + name + " failed: "
                    + ProviderErrors.cleanException(e);
        }
    }

    private String shortText(String s) {
        String clean = s == null ? "" : s.trim();
        return clean.length() > 60
                ? clean.substring(0, 60) : clean;
    }

    private String tapTool(PhoneAgentService service,
            JSONObject args) {
        int index = args.optInt("index", -1);
        String label = args.optString("label", "");
        PhoneAgentService.Screen screen = service.snapshot();
        PhoneAgentService.Item target =
                service.findTarget(screen, index, label);
        if (target == null) {
            // Screen may still be loading: wait, re-read
            // with fresh elements, retry once cleanly.
            addLog(L("Tap", "Tekan"),
                    L("Element not found. Reading the "
                            + "screen again and retrying.",
                            "Elemen tak jumpa. Baca skrin "
                            + "semula dan cuba lagi."),
                    false);
            PhoneAgentService.sleep(700);
            screen = service.snapshot();
            target = service.findTarget(screen, index, label);
        }
        if (target == null) {
            addLog(L("Tap", "Tekan"),
                    L("Element not found after retry.",
                            "Elemen masih tak jumpa lepas "
                            + "cuba lagi."), true);
            return "Element not found (index " + index
                    + ", label \"" + label + "\").\n"
                    + screen.forModel();
        }
        String targetLabel = target.label();
        service.updateBar("Reading screen",
                "Next: tap \"" + shortText(targetLabel)
                + "\"");
        // Deterministic approval gate, in code.
        boolean risky = RISKY.matcher(targetLabel).find()
                || (target.checkable
                        && "com.android.settings"
                                .equals(screen.pkg));
        if (risky) {
            String key = targetLabel.toLowerCase(Locale.ROOT);
            if (rejectedLabels.contains(key)) {
                fatalMessage = "You already rejected \""
                        + targetLabel + "\", so Phone Agent "
                        + "stopped instead of asking again.";
                return fatalMessage;
            }
            String approval = approvalTool(service,
                    "Tap \"" + targetLabel + "\"?",
                    "Tap \"" + targetLabel + "\"?",
                    "Nothing has been sent or changed yet.");
            if (approval.startsWith("REJECTED")) {
                rejectedLabels.add(key);
                return approval + " Do not retry this tap. "
                        + "Finish with a summary or choose a "
                        + "safe alternative.";
            }
        }
        PhoneAgentService.Result r = service.tap(target);
        if (!r.ok
                && !PhoneAgentService.stopRequested) {
            // One clean retry on a fresh snapshot.
            addLog(L("Tap", "Tekan"),
                    L("Tap failed. Reading the screen "
                            + "again and retrying once.",
                            "Tekan gagal. Baca skrin semula "
                            + "dan cuba sekali lagi."),
                    false);
            PhoneAgentService.sleep(600);
            PhoneAgentService.Screen fresh =
                    service.snapshot();
            PhoneAgentService.Item retry =
                    service.findTarget(fresh, -1,
                            targetLabel);
            if (retry != null) {
                r = service.tap(retry);
            }
        }
        addLog(L("Tap", "Tekan"),
                r.ok ? L(r.message,
                        "Dah tekan \"" + targetLabel + "\".")
                        : r.message, !r.ok);
        if (r.ok) AgentSounds.tap();
        return withScreen(service, r);
    }

    private String approvalTool(PhoneAgentService service,
            String title, String detail, String statusLine) {
        service.updateBar("Approval needed",
                "Next: waiting for your choice");
        addLog(L("Approval needed", "Perlu approval"), detail, false);
        speak(commandLocalLang ? "Saya perlukan approval awak."
                : "I need your approval.", true);
        boolean approved = service.requestApproval(detail,
                statusLine);
        if (PhoneAgentService.stopRequested) {
            return "REJECTED: task stopped during approval.";
        }
        addLog(approved
                        ? L("Approved", "Diluluskan")
                        : L("Rejected", "Ditolak"),
                detail, !approved);
        return approved
                ? "APPROVED by the user. Continue."
                : "REJECTED by the user.";
    }

    private String withScreen(PhoneAgentService service,
            PhoneAgentService.Result r) {
        return withScreen(service, r, false);
    }

    private String withScreen(PhoneAgentService service,
            PhoneAgentService.Result r, boolean waitForApp) {
        if (!r.ok) return r.message;
        // After opening an app, wait and re-read until the
        // app's own screen is up, so the next tap never aims
        // at a half-loaded screen.
        PhoneAgentService.Screen screen = null;
        long deadline = System.currentTimeMillis()
                + (waitForApp ? 5000 : 350);
        while (true) {
            PhoneAgentService.sleep(waitForApp ? 500 : 350);
            screen = service.snapshot();
            boolean ownScreen = getPackageName()
                    .equals(screen.pkg);
            if (!waitForApp || (!ownScreen
                    && !screen.empty())
                    || System.currentTimeMillis()
                            >= deadline
                    || PhoneAgentService.stopRequested) {
                break;
            }
        }
        return screenResult(screen, r.message);
    }

    private String screenResult(
            PhoneAgentService.Screen screen, String prefix) {
        if (screen.empty()) {
            consecutiveEmptyScreens++;
            if (consecutiveEmptyScreens >= 2) {
                fatalMessage = "This app's screen cannot be "
                        + "read. Some apps (banking, DRM "
                        + "video) block accessibility, so "
                        + "Phone Agent stopped instead of "
                        + "looping.";
                return prefix + "\n" + fatalMessage;
            }
            return prefix + "\nThe screen looks empty or "
                    + "unreadable. Wait, then read once more. "
                    + "If it stays empty, the app may block "
                    + "accessibility; finish and say so.";
        }
        consecutiveEmptyScreens = 0;
        String own = getPackageName().equals(screen.pkg)
                ? "\nNote: this is the Mdroid AI screen "
                        + "itself. Open the target app first."
                : "";
        return prefix + own + "\n" + screen.forModel();
    }

    // -------------------------------------------------- model

    private JSONObject toolDef(String name, String desc,
            String[][] props, String... required)
            throws Exception {
        JSONObject properties = new JSONObject();
        for (String[] pr : props) {
            properties.put(pr[0], new JSONObject()
                    .put("type", pr[1])
                    .put("description", pr[2]));
        }
        JSONArray req = new JSONArray();
        for (String r : required) req.put(r);
        return new JSONObject().put("type", "function")
                .put("function", new JSONObject()
                        .put("name", name)
                        .put("description", desc)
                        .put("parameters", new JSONObject()
                                .put("type", "object")
                                .put("properties", properties)
                                .put("required", req)));
    }

    private JSONArray phoneTools() throws Exception {
        JSONArray tools = new JSONArray();
        tools.put(toolDef("phone_read_screen",
                "Read the visible screen: elements with index, "
                + "label, clickable/editable flags and bounds.",
                new String[][]{}));
        tools.put(toolDef("phone_open_app",
                "Open an app by its name, for example Chrome "
                + "or Settings.",
                new String[][]{{"name", "string",
                        "App name or package"}},
                "name"));
        tools.put(toolDef("phone_tap",
                "Tap an element from the latest screen. Pass "
                + "its index and label.",
                new String[][]{
                        {"index", "integer",
                                "Element index"},
                        {"label", "string",
                                "Element label text"}},
                "index", "label"));
        tools.put(toolDef("phone_type",
                "Type text into a text/search field. Never "
                + "for passwords or codes.",
                new String[][]{
                        {"text", "string", "Text to type"},
                        {"index", "integer",
                                "Field index, optional"},
                        {"label", "string",
                                "Field label, optional"},
                        {"append", "boolean",
                                "Append instead of replace"}},
                "text"));
        tools.put(toolDef("phone_press_enter",
                "Press Enter/Search on the keyboard after "
                + "typing.",
                new String[][]{}));
        tools.put(toolDef("phone_scroll",
                "Scroll the screen.",
                new String[][]{{"direction", "string",
                        "down, up, left or right"}},
                "direction"));
        tools.put(toolDef("phone_back",
                "Press the Android Back button.",
                new String[][]{}));
        tools.put(toolDef("phone_home",
                "Press the Android Home button.",
                new String[][]{}));
        tools.put(toolDef("phone_request_approval",
                "Ask the user to Approve or Reject before "
                + "opening a result/link or any action that "
                + "sends, deletes, logs in or pays.",
                new String[][]{
                        {"action", "string",
                                "Short action name"},
                        {"detail", "string",
                                "Plain question for the user"}},
                "action", "detail"));
        return tools;
    }

    /** One model call with the user's configured provider.
     *  Retries provider-busy (429/5xx) a few times; a 400 on
     *  tools becomes a clean tool-calling error. */
    private JSONObject callModel(JSONArray messages)
            throws Exception {
        Exception last = null;
        int[] backoffSec = {3, 6, 10};
        for (int attempt = 1; attempt <= 3; attempt++) {
            if (PhoneAgentService.stopRequested) {
                throw new ProviderErrors.Clean(0, "Stopped.");
            }
            try {
                return callModelOnce(messages);
            } catch (ProviderErrors.Clean e) {
                last = e;
                boolean busy = e.status == 429
                        || e.status >= 500;
                if (!busy || attempt == 3) throw e;
                addLog(L("Provider busy",
                                "Provider sibuk"),
                        L("Retrying in ",
                                "Cuba lagi dalam ")
                                + backoffSec[attempt - 1]
                                + "s...", false);
                for (int s = 0; s < backoffSec[attempt - 1]
                        && !PhoneAgentService.stopRequested;
                        s++) {
                    Thread.sleep(1000L);
                }
            }
        }
        throw last == null
                ? new ProviderErrors.Clean(0, "Stopped.")
                : last;
    }

    private JSONObject callModelOnce(JSONArray messages)
            throws Exception {
        SharedPreferences p = prefs();
        String base = p.getString("base_url", "").trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String url = base.endsWith("/chat/completions")
                ? base : base + "/chat/completions";
        JSONObject body = new JSONObject();
        body.put("model", p.getString("model", ""));
        body.put("messages", messages);
        float temperature = p.getFloat("temperature", -1f);
        if (temperature >= 0) {
            body.put("temperature",
                    Math.max(0, Math.min(2, temperature)));
        }
        body.put("tools", phoneTools());
        body.put("tool_choice", "auto");

        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        currentConn = conn;
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(30000);
            int timeoutSec = Math.max(15, Math.min(120,
                    p.getInt("request_timeout", 120)));
            conn.setReadTimeout(timeoutSec * 1000);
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
                    ? conn.getErrorStream()
                    : conn.getInputStream();
            String response = readAll(stream);
            if (status >= 400) {
                String lower = response
                        .toLowerCase(Locale.ROOT);
                if ((status == 400 || status == 422)
                        && (lower.contains("tool")
                                || lower.contains("function"))) {
                    LogBuffer.log("error",
                            "Phone Agent tool calling HTTP "
                            + status,
                            response.length() > 800
                                    ? response.substring(0, 800)
                                    : response);
                    throw new ProviderErrors.Clean(status,
                            "This provider/model rejected tool "
                            + "calling, so Phone Agent cannot "
                            + "control the phone with it. Pick "
                            + "a tool-calling model in "
                            + "Settings, AI Provider.");
                }
                throw new ProviderErrors.Clean(status,
                        ProviderErrors.cleanHttp(status,
                                response));
            }
            JSONObject resp = new JSONObject(response);
            JSONArray choices = resp.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                throw new ProviderErrors.Clean(0,
                        "The model returned an empty reply. "
                        + "Try again, or pick another model "
                        + "in Settings, AI Provider.");
            }
            JSONObject message = choices.getJSONObject(0)
                    .optJSONObject("message");
            if (message == null) {
                throw new ProviderErrors.Clean(0,
                        "The model returned an empty reply. "
                        + "Try again.");
            }
            return message;
        } finally {
            currentConn = null;
            try { conn.disconnect(); }
            catch (Exception ignored) { }
        }
    }

    private String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(in,
                        StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }
}
