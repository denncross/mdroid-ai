package com.mdroid.ai;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.widget.ArrayAdapter;
import android.widget.HorizontalScrollView;
import android.widget.ListView;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.MediaController;
import android.widget.VideoView;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.io.ByteArrayOutputStream;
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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AI agents inside the APK.
 *
 * Uses the user's own AI provider API: base URL, model and
 * API key are entered in Settings and stored only in this app's private
 * storage. Nothing is sent anywhere except to that provider.
 *
 * Agent presets: Agent (Ubuntu + coding) can run commands inside the
 * bundled Ubuntu (through proot) via tool calling. Every command needs
 * the user's approval first. General Chat never runs commands.
 */
public class AiAgentActivity extends Activity {

    private static final String PREFS = "ai_agent";
    private static final String[] AGENTS = {"Agent", "General Chat"};
    static final String LANGUAGE_RULE =
        "\n\nLanguage rule: reply in the language of "
        + "the user's LATEST message. Match it exactly "
        + "and never switch language - earlier messages, "
        + "tool output and file contents must not pull "
        + "the reply into another language. An English "
        + "prompt is answered in English only, never in "
        + "roman Hindi/Urdu or any other language.";
    private static final String[] SYSTEM_PROMPTS = {
        "You are an AI agent and expert coding assistant running inside "
        + "an Ubuntu 24.04 terminal app on an Android phone (proot, "
        + "root user, home /root). You handle both Ubuntu system tasks "
        + "and software development: inspect files, install packages "
        + "with apt (DEBIAN_FRONTEND=noninteractive is set), write "
        + "clean code, test it by running it, debug, and explain your "
        + "changes briefly. You can run shell commands in Ubuntu with "
        + "the run_bash tool plus read_file, write_file, edit_file, search_code, web_fetch, open_local_web, mcp_tool and sub_agent tools; the user approves bash, write and edit. Reply in the language the user types. Automatic Error Detection and Repair: when a command, build, test or install fails, read the full error, explain the cause simply, checkpoint first, propose the fix, fix the cause, retest, max 3 tries then stop and explain, save a successful fix as a skill in /root/skills. Dangerous fixes always ask first. Keep "
        + "commands non-interactive. Commands may run up to 10 "
        + "minutes, so run installs directly in the foreground "
        + "(e.g. apt-get install -y nodejs) and wait for them. NEVER "
        + "background a command with &, nohup or setsid, and never "
        + "sleep to poll: background processes are killed when the "
        + "command returns. LOCAL WEB RULE: Mdroid's Local Web "
        + "screen already manages a persistent server serving "
        + "/root/output at http://127.0.0.1:8080. NEVER start or "
        + "check a local web server yourself: no python "
        + "http.server, no background serve/server script, no "
        + "curl/wget to 127.0.0.1/localhost, no pgrep/kill/"
        + "socket/urllib server "
        + "check - the app blocks those commands and curl may "
        + "not be installed. After writing a web file to "
        + "/root/output, verify only that the file exists "
        + "(ls -l). You CAN open Local Web yourself with "
        + "the open_local_web tool (no approval): when the "
        + "user asks to open/show the page, call it with "
        + "the file path, e.g. /root/output/speedtest.html. "
        + "Never tell the user to tap Local Web themselves "
        + "or claim you cannot open the screen. Prefer "
        + "installing only what was asked "
        + "for." + " MCP servers: the app connects to every server listed in " + "/root/.mcp-servers.txt (one per line, format: name = command; " + "# lines are comments), re-read before each user message. To add " + "a new MCP server for the user: install/test it first (stdio " + "JSON-RPC, initialize + tools/list), then append its line to " + "that file, creating it with the existing filesystem server " + "line if missing, and tell the user its tools appear from " + "their next message with Use MCP servers ticked. Never put " + "secrets in that file unless the user gave them for that " + "server.",
        "You are a helpful general-purpose AI assistant. Answer clearly and "
        + "concisely." + LANGUAGE_RULE
    };

    private LinearLayout chatLayout;
    private ScrollView chatScroll;
    private EditText input;
    private Button[] agentButtons;
    private int selectedAgentIndex = 0;
    private TextView statusView;
    private boolean sendBusyStyled = false;
    private CheckBox toolsCheck;
    private CheckBox mcpCheck;
    private final Map<String, McpClient> mcpClients = new LinkedHashMap<>();
    private final Map<String, McpClient> mcpToolOwners = new HashMap<>();
    private final Map<String, String> mcpToolNames = new HashMap<>();
    private Button sendButton;
    private final JSONArray history = new JSONArray(); // user/assistant/tool msgs
    private volatile boolean busy = false;
    private volatile boolean lastSendHadImage = false;
    private volatile boolean resumed = false;
    private volatile boolean cancelled = false;
    private volatile Process currentProcess = null;
    private volatile String currentActivity = "Idle";
    // True while an agent loop runs in this process. Lets a reopened
    // screen tell "still running" apart from "app was closed mid-task".
    private static final AtomicBoolean PROCESS_BUSY =
            new AtomicBoolean(false);
    private volatile int savedAgentIndex = 0;
    private volatile boolean savedToolsChecked = true;
    private volatile boolean savedMcpChecked = false;
    private String lastSkillsShown = "";
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private LinearLayout attachRow;
    private LinearLayout slashPanel;
    private LinearLayout slashTabs;
    private LinearLayout slashList;
    private int slashFilter = 0; // 0 all, 1 commands, 2 skills
    private String displayOverride = null;
    private TextView headerAvatar;
    private static final String[] AGENT_FACES =
            { "M", "G" };
    private String currentChatId = "main";
    private String currentChatTitle = "New chat";
    private boolean currentPinned = false;
    private String currentProject = "";
    private String customAgentName = "";
    private boolean foregroundServiceOn = false;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady = false;
    // v0.8 Full Agent sound + voice (shared with Phone Agent)
    private AgentVoice agentVoice;
    private boolean taskLocalLang = false;
    private Button soundToggleButton;
    private Button voiceToggleButton;
    private LinearLayout modelBar;
    private File cameraFile;
    // name, description, argument hint, icon
    private static final String[][] SLASH_COMMANDS = {
        {"new", "Start a new chat (old chat is kept)", "", "✚"},
        {"chats", "Your saved chats: switch, rename, delete", "",
                "🗨"},
        {"clear", "Start a fresh conversation", "", "✚"},
        {"help", "List all commands and skills", "", "?"},
        {"web", "Open Local Web in this app", "[url]", "🌐"},
        {"files", "Watch agent files live", "", "📁"},
        {"output", "Show newest files in /root/output", "", "🖼"},
        {"skills", "List installed skills", "", "📚"},
        {"skill", "Use an installed skill", "<name> <task>", "✦"},
        {"mcp", "MCP servers status and on/off", "[on|off]", "🔌"},
        {"memory", "Ask what the agent remembers", "", "🧠"},
        {"run", "Run an Ubuntu command directly, no model",
                "<command>", "⌨"},
        {"status", "Agent, MCP, skills and server status", "", "●"},
        {"agent", "Switch agent", "<agent|general>", "🤖"},
        {"tools", "Ubuntu commands on/off", "<on|off>", "🛠"},
        {"terminal", "Open the Ubuntu terminal", "", ">_"},
        {"settings", "Open Settings", "", "⚙"},
        {"stop", "Stop the agent and MCP servers", "", "■"},
        {"image", "Generate an image with your provider",
                "<prompt>", "🖼"},
        {"team", "Multi-agent team: plan, implement, review",
                "<task>", "👥"},
        {"plugins", "List installed plugins", "", "🧩"},
        {"plugin", "Enable or disable a plugin",
                "<enable|disable> <name>", "🧩"},
        {"split", "Open split view with Local Web", "",
                "◫"},
    };
    private final List<Attachment> pendingAttachments = new ArrayList<>();
    private static class QueuedMessage {
        String text;
        String display;
        List<Attachment> attachments;
    }
    private final List<QueuedMessage> messageQueue =
            new ArrayList<>();
    private LinearLayout queueLayout;
    private LinearLayout progressLayout;
    private TextView progressText;
    private ThinkingView progressAnim;
    private boolean progressShown = false;
    private boolean progressDotsRunning = false;
    private boolean drainingQueue = false;
    private int pendingUserHistoryIndex = -1;
    private View resumeCard = null;
    private long loopStartMs = 0;
    // v0.17 chat meta: timestamps, token stats, live speed
    private long lastBubbleDay = -1;
    private TextView lastAssistantMeta = null;
    private JSONObject lastAssistantMsg = null;
    private volatile long turnInTokens = 0;
    private volatile long turnOutTokens = 0;
    private volatile long turnGenMs = 0;
    private volatile boolean turnEstimate = false;
    private volatile boolean turnCounted = false;
    private final java.util.Set<String> shownMedia =
            new java.util.HashSet<>();

    private static class Attachment {
        String name;
        String guestPath;   // path inside Ubuntu, /root/uploads/...
        String mime;
        Bitmap preview;     // thumbnail for UI, may be null
        String imageDataUrl; // for images / video frames, may be null
        List<String> frameDataUrls; // video frames
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Button agentBarButton(String label,
            View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13.5f);
        b.setTextColor(Color.WHITE);
        UiFx.styleButton(b, false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setContentDescription(label);
        b.setOnClickListener(listener);
        return b;
    }

    private void refreshAgentToggles() {
        if (soundToggleButton != null) {
            soundToggleButton.setText("Sound "
                    + (AgentSounds.isEnabled(this)
                            ? "ON" : "OFF"));
        }
        if (voiceToggleButton != null) {
            voiceToggleButton.setText("Voice "
                    + (AgentVoice.isEnabled(this)
                            ? "ON" : "OFF"));
        }
    }

    /** Speak a major step in the task language. Short
     *  lines only; code/output/secrets are never spoken. */
    private void narrate(String english, String localLang,
            boolean priority) {
        String line = taskLocalLang ? localLang : english;
        LiveCodeStore.narration(line);
        if (agentVoice != null) {
            agentVoice.speak(line, taskLocalLang, priority);
        }
    }

    private String baseName(String path) {
        if (path == null) return "";
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    /** Guest path (/root/...) to the real file in app
     *  storage, for Live Coding before/after content. */
    private File hostFileForGuest(String guestPath) {
        if (guestPath == null || guestPath.isEmpty()) {
            return null;
        }
        File rootfs = RootfsInstaller.rootfsDir(this);
        String clean = guestPath.startsWith("/")
                ? guestPath.substring(1) : guestPath;
        return new File(rootfs, clean);
    }

    private String readHostFile(String guestPath) {
        try {
            File f = hostFileForGuest(guestPath);
            if (f == null || !f.isFile()
                    || f.length() > 400000) {
                return "";
            }
            byte[] data = new byte[(int) f.length()];
            try (InputStream in =
                    new java.io.FileInputStream(f)) {
                int off = 0;
                int n;
                while (off < data.length
                        && (n = in.read(data, off,
                                data.length - off)) > 0) {
                    off += n;
                }
            }
            return new String(data, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    /** Rounded surface with a subtle border. */
    private GradientDrawable card(int color, int radiusDp, int stroke) {
        GradientDrawable d = rounded(color, radiusDp);
        d.setStroke(dp(1), stroke);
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

    /** Chat bubble with one squared corner on the speaker's side. */
    private GradientDrawable bubbleBg(int color, int stroke,
                                      boolean fromUser) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        if (stroke != 0) d.setStroke(dp(1), stroke);
        float r = dp(18), small = dp(5);
        d.setCornerRadii(fromUser
                ? new float[] { r, r, r, r, small, small, r, r }
                : new float[] { small, small, r, r, r, r, r, r });
        return d;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private String agentFace(int index) {
        return prefs().getString("avatar_face_" + index,
                AGENT_FACES[index]);
    }

    private JSONArray customAgents() {
        try {
            return new JSONArray(prefs().getString(
                    "custom_agents", "[]"));
        } catch (Exception e) { return new JSONArray(); }
    }

    private JSONObject activeCustomAgent() {
        if (customAgentName == null
                || customAgentName.isEmpty()) return null;
        JSONArray arr = customAgents();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && customAgentName.equals(
                    o.optString("name"))) return o;
        }
        return null;
    }

    private String displayAgentName() {
        JSONObject c = activeCustomAgent();
        return c != null ? c.optString("name")
                : AGENTS[selectedAgentIndex];
    }

    private String displayAgentFace() {
        JSONObject c = activeCustomAgent();
        return c != null ? c.optString("face", "🤖")
                : agentFace(selectedAgentIndex);
    }

    private void showCustomAgentPicker() {
        JSONArray arr = customAgents();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(6));
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Custom agents")
                .setView(scrollableBox(box)).create();
        if (arr.length() == 0) {
            TextView t = new TextView(this);
            t.setText("No custom agents yet. Create one in "
                    + "Settings -> Chat -> Custom agents.");
            t.setTextColor(Color.WHITE);
            t.setPadding(dp(18), dp(14), dp(18), dp(14));
            box.addView(t);
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final String name = o.optString("name");
            box.addView(menuDialogRow("🤖",
                    o.optString("face", "🤖") + "  " + name
                            + (name.equals(customAgentName)
                                    ? "  (using now)" : ""),
                    v -> {
                        dialog.dismiss();
                        if (busy) {
                            Toast.makeText(this,
                                    "Stop the agent first",
                                    Toast.LENGTH_SHORT).show();
                            return;
                        }
                        customAgentName = name;
                        if (headerAvatar != null) {
                            headerAvatar.setText(
                                    displayAgentFace());
                        }
                        saveState(false);
                        refreshStatusUi();
                        Toast.makeText(this,
                                "Custom agent: " + name,
                                Toast.LENGTH_SHORT).show();
                    }));
        }
        box.addView(menuDialogRow("✚",
                "Create custom agent in Settings", v -> {
                    dialog.dismiss();
                    showSettings();
                }));
        dialog.show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        AgentPrefs.migrate(this);
        AgentSounds.init(this);
        agentVoice = new AgentVoice(this,
                (message, failed) -> {
                    if (failed) {
                        runOnUiThread(() -> addBubble(
                                "system", "Voice: "
                                        + message));
                    }
                });
        agentVoice.init();
        LiveCodeStore.init(this);
        LiveCodeStore.setStopCallback(() -> {
            if (busy) stopAgent();
        });
        buildUi();
        migrateShellChat();
        if (!PROCESS_BUSY.get()) {
            AgentForegroundService.stop(this);
        }
        restoreState();
        if (!prefs().contains("tools_enabled")
                || !prefs().contains("mcp_enabled")) {
            // First run after the move: keep current on/off state.
            prefs().edit()
                    .putBoolean("tools_enabled",
                            toolsCheck.isChecked())
                    .putBoolean("mcp_enabled",
                            mcpCheck.isChecked())
                    .apply();
        } else {
            applyTogglePrefs();
        }
        String prefill = getIntent() == null ? null
                : getIntent().getStringExtra("prefill");
        if (prefill != null && !prefill.isEmpty() && input != null) {
            input.setText(prefill);
            input.setSelection(prefill.length());
            if (getIntent().getBooleanExtra("auto_send", false)) {
                input.post(() -> sendMessage());
            }
        }
        handleShareIntent(getIntent());
        checkAppLock();
        if (!prefs().getBoolean("onboarded_v01", false)) {
            showWelcomeFlow();
        }
    }

    /** One-time: old normal-chat history becomes its own
     *  chat in the unified chat list. Nothing is deleted;
     *  the old saved copy stays in preferences. */
    private void migrateShellChat() {
        try {
            if (prefs().getBoolean("shell_chat_migrated",
                    false)) {
                return;
            }
            JSONArray arr = new JSONArray(prefs().getString(
                    "shell_chat", "[]"));
            if (arr.length() == 0) {
                prefs().edit().putBoolean(
                        "shell_chat_migrated", true).apply();
                return;
            }
            JSONArray hist = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String body = o.optString("content", "");
                if (body.isEmpty()) continue;
                String role = o.optString("role",
                        "assistant");
                if (!"user".equals(role)
                        && !"assistant".equals(role)) {
                    role = "assistant";
                }
                hist.put(new JSONObject().put("role", role)
                        .put("content", body));
            }
            if (hist.length() > 0) {
                JSONObject state = new JSONObject();
                state.put("history", hist);
                state.put("taskRunning", false);
                state.put("agentIndex", 0);
                state.put("agentSchema", 2);
                state.put("toolsChecked", true);
                state.put("mcpChecked", false);
                state.put("updatedAt",
                        System.currentTimeMillis());
                state.put("chatId", "chat-shell-import");
                state.put("title", "Imported chat");
                state.put("pinned", false);
                state.put("project", "");
                state.put("customAgent", "");
                writeStateFile(chatFile("chat-shell-import"),
                        state.toString().getBytes(
                                StandardCharsets.UTF_8));
            }
            prefs().edit().putBoolean(
                    "shell_chat_migrated", true).apply();
        } catch (Exception ignored) { }
    }

    private void handleShareIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (Intent.ACTION_SEND.equals(action)) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null && !text.isEmpty() && input != null) {
                input.setText(text);
                input.setSelection(text.length());
            }
            android.net.Uri stream = intent.getParcelableExtra(
                    Intent.EXTRA_STREAM);
            if (stream != null) {
                Toast.makeText(this,
                        "Shared file received. Attach it with + "
                        + "to send it to the agent.",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void checkAppLock() {
        android.content.SharedPreferences sys =
                getSharedPreferences("systems", MODE_PRIVATE);
        String pinHash = sys.getString("app_lock_pin", "");
        if (pinHash == null || pinHash.isEmpty()) return;
        EditText e = new EditText(this);
        e.setHint("PIN");
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setTextColor(Color.WHITE);
        e.setPadding(dp(20), dp(14), dp(20), dp(14));
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style",
                        getPackageName()))
                .setTitle("App Lock")
                .setMessage("Enter your PIN to open Mdroid AI.")
                .setView(e)
                .setCancelable(false)
                .setPositiveButton("Unlock", (d, w) -> {
                    String entered = Integer.toString(
                            e.getText().toString().trim().hashCode());
                    if (!entered.equals(pinHash)) {
                        Toast.makeText(this, "Wrong PIN",
                                Toast.LENGTH_SHORT).show();
                        finish();
                    }
                })
                .setNegativeButton("Exit", (d, w) -> finish())
                .show();
    }

    /** First open: Welcome, Setup AI, Ubuntu install, Ready.
     *  Wide panel: near full width, one-line title, AI styles
     *  in two columns, wide Start. */
    private void showWelcomeFlow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(18), dp(22), dp(14));
        ImageView logo = new ImageView(this);
        logo.setImageResource(getResources().getIdentifier(
                "mdroid_logo", "drawable", getPackageName()));
        logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams logoLp =
                new LinearLayout.LayoutParams(dp(84), dp(84));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(logo, logoLp);
        TextView title = drawerText("Mdroid AI", 24,
                Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        title.setSingleLine(true);
        title.setPadding(0, dp(12), 0, dp(4));
        box.addView(title);
        TextView sub = drawerText("Neural AI coding agent", 15,
                Color.parseColor("#9AD8BE"), false);
        sub.setGravity(Gravity.CENTER);
        sub.setSingleLine(true);
        box.addView(sub);
        TextView themeLabel = drawerText("AI style", 14,
                Color.WHITE, true);
        themeLabel.setPadding(0, dp(18), 0, dp(8));
        box.addView(themeLabel);
        AlertDialog[] holder = new AlertDialog[1];
        for (int i = 0; i < Theme.STYLE_NAMES.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = i; j < Math.min(i + 2,
                    Theme.STYLE_NAMES.length); j++) {
                final String style = Theme.STYLE_NAMES[j];
                final String label = Theme.STYLE_LABELS[j];
                boolean current = style.equals(
                        Theme.styleName(this));
                Button btn = new Button(this);
                btn.setText((current ? "\u2713 " : "") + label);
                btn.setAllCaps(false);
                btn.setSingleLine(true);
                UiFx.styleButton(btn, current);
                btn.setOnClickListener(v -> {
                    Theme.prefs(this).edit()
                            .putString("theme", style)
                            .putString("accent", style).apply();
                    if (holder[0] != null) holder[0].dismiss();
                    recreate();
                });
                LinearLayout.LayoutParams blp =
                        new LinearLayout.LayoutParams(0, dp(46),
                                1f);
                blp.bottomMargin = dp(8);
                if (j == i) blp.rightMargin = dp(8);
                row.addView(btn, blp);
            }
            box.addView(row);
        }
        Button start = new Button(this);
        start.setText("Start");
        start.setAllCaps(false);
        start.setTypeface(Typeface.DEFAULT_BOLD);
        UiFx.styleButton(start, true);
        start.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            showSetupAiFlow();
        });
        LinearLayout.LayoutParams startLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(50));
        startLp.topMargin = dp(6);
        box.addView(start, startLp);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setView(scroll)
                .setCancelable(false)
                .create();
        holder[0] = dialog;
        dialog.show();
        UiFx.dialogIn(dialog);
        if (dialog.getWindow() != null) {
            int w = getResources().getDisplayMetrics()
                    .widthPixels;
            dialog.getWindow().setLayout(w * 92 / 100,
                    android.view.ViewGroup.LayoutParams
                            .WRAP_CONTENT);
        }
    }

    private void showSetupAiFlow() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(14), dp(22), dp(6));
        TextView note = drawerText(
                "Empty. No provider names in the app. "
                + "Your provider, your key, stored only here.",
                13, Color.parseColor("#9AD8BE"), false);
        box.addView(note);
        EditText base = flowField(box, "Base URL", "https://...");
        EditText model = flowField(box, "Model", "model name");
        EditText key = flowField(box, "API Key", "your key");
        key.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style",
                        getPackageName()))
                .setTitle("Setup AI")
                .setView(box)
                .setCancelable(false)
                .setPositiveButton("Save and continue", (d, w) -> {
                    prefs().edit()
                            .putString("base_url",
                                    base.getText().toString().trim())
                            .putString("model",
                                    model.getText().toString().trim())
                            .putString("api_key",
                                    key.getText().toString().trim())
                            .apply();
                    showUbuntuFlow();
                })
                .setNeutralButton("Test connection", (d, w) -> {
                    prefs().edit()
                            .putString("base_url",
                                    base.getText().toString().trim())
                            .putString("model",
                                    model.getText().toString().trim())
                            .putString("api_key",
                                    key.getText().toString().trim())
                            .apply();
                    Toast.makeText(this,
                            "Saved. Test it in Settings, AI Provider, "
                            + "or just send a chat message.",
                            Toast.LENGTH_LONG).show();
                    showUbuntuFlow();
                })
                .setNegativeButton("Skip for now",
                        (d, w) -> showUbuntuFlow())
                .show();
    }

    private EditText flowField(LinearLayout box, String label,
            String hint) {
        TextView l = drawerText(label, 14, Color.WHITE, true);
        l.setPadding(0, dp(14), 0, dp(6));
        box.addView(l);
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.parseColor("#9AD8BE"));
        e.setBackground(card(Color.parseColor("#0C3224"), 14,
                Color.parseColor("#14664A")));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        box.addView(e);
        return e;
    }

    private void showUbuntuFlow() {
        if (RootfsInstaller.isInstalled(this)) {
            showReadyFlow();
            return;
        }
        TextView msg = drawerText(
                "Installing Ubuntu inside the app...\n"
                + "Keep the app open. This happens once.",
                15, Color.WHITE, false);
        msg.setPadding(dp(22), dp(18), dp(22), dp(18));
        AlertDialog dlg = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style",
                        getPackageName()))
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
                showReadyFlow();
            });
        }).start();
    }

    private void showReadyFlow() {
        prefs().edit().putBoolean("onboarded_v01", true).apply();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(16), dp(22), dp(8));
        TextView title = drawerText("What shall we build today?",
                22, Color.WHITE, true);
        box.addView(title);
        String[] chips = {"Build an app", "Make a website",
                "Check a project"};
        AlertDialog[] holder = new AlertDialog[1];
        for (String chip : chips) {
            Button b = smallButton(chip, v -> {
                if (input != null) {
                    input.setText(chip + ": ");
                    input.setSelection(input.getText().length());
                    input.requestFocus();
                }
                if (holder[0] != null) holder[0].dismiss();
            });
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            b.setLayoutParams(lp);
            box.addView(b);
        }
        holder[0] = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style",
                        getPackageName()))
                .setView(box)
                .setPositiveButton("Start chatting", null)
                .create();
        holder[0].show();
    }

    /** Commands/MCP on-off lives in Settings (MCP Servers);
     *  re-read it whenever this screen comes back. */
    private void applyTogglePrefs() {
        if (toolsCheck == null || mcpCheck == null) return;
        if (prefs().contains("tools_enabled")) {
            toolsCheck.setChecked(
                    prefs().getBoolean("tools_enabled", true));
            savedToolsChecked = toolsCheck.isChecked();
        }
        if (prefs().contains("mcp_enabled")) {
            mcpCheck.setChecked(
                    prefs().getBoolean("mcp_enabled", false));
            savedMcpChecked = mcpCheck.isChecked();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        applyTogglePrefs();
        ModelPicker.refreshBar(this, modelBar);
        refreshThinkingButton();
        applyMode(agentMode(), false);
    }

    @Override
    public void onBackPressed() {
        if (leftDrawer != null
                && leftDrawer.getVisibility() == View.VISIBLE) {
            closeDrawers();
            return;
        }
        showExitDialog();
    }

    /** Exit confirmation: stacked Yes exit / No stay,
     *  neon outline, zoom + fade, no sound. */
    private void showExitDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(18), dp(22), dp(16));
        TextView title = drawerText("Exit Mdroid AI?",
                19, Color.WHITE, true);
        box.addView(title);
        TextView msg = drawerText(busy
                ? "The agent is still working. Your chat "
                        + "and files are saved."
                : "Close the app?",
                14.5f, Color.parseColor("#9AD8BE"), false);
        msg.setPadding(0, dp(6), 0, dp(14));
        box.addView(msg);
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setView(box).create();
        Button yes = new Button(this);
        yes.setText("Yes, exit");
        yes.setTextSize(15);
        UiFx.styleButton(yes, true);
        yes.setMinHeight(dp(48));
        yes.setMinimumHeight(dp(48));
        yes.setOnClickListener(v -> {
            dialog.dismiss();
            finish();
        });
        box.addView(yes, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        Button no = new Button(this);
        no.setText("No, stay");
        no.setTextSize(15);
        UiFx.styleButton(no, false);
        no.setMinHeight(dp(48));
        no.setMinimumHeight(dp(48));
        no.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams noLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        noLp.topMargin = dp(10);
        box.addView(no, noLp);
        dialog.show();
        UiFx.dialogIn(dialog);
    }

    // ---- Persistent chat / interrupted-task recovery ----
    // The conversation is saved to app-private storage after every
    // step. If the app is closed (or Android kills it) mid-task, the
    // next open restores the chat, marks the task interrupted, and
    // offers a one-tap Resume. Files the agent made stay in Ubuntu.

    private File stateFile() {
        return new File(getFilesDir(), "ai-agent-state.json");
    }

    private File chatsDir() {
        File dir = new File(getFilesDir(), "ai-chats");
        dir.mkdirs();
        return dir;
    }

    private File chatFile(String id) {
        return new File(chatsDir(),
                id.replaceAll("[^A-Za-z0-9_-]", "_") + ".json");
    }

    private void trimHistoryLocked() {
        while (history.length() > 80) history.remove(0);
        // If the window has no user message at all (long
        // tool exchange), keep it as-is rather than deleting
        // the whole history.
        boolean hasUser = false;
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.optJSONObject(i);
            if (m != null && "user".equals(
                    m.optString("role", ""))) {
                hasUser = true;
                break;
            }
        }
        if (!hasUser) return;
        // Never start mid tool-call exchange; providers reject that.
        while (history.length() > 0
                && !"user".equals(history.optJSONObject(0) == null
                        ? "" : history.optJSONObject(0)
                                .optString("role", ""))) {
            history.remove(0);
        }
    }

    /** Deep copy of history with base64 image parts replaced by a
     *  note, so the state file stays small. Caller holds the lock. */
    private JSONArray sanitizedHistoryLocked() {
        try {
            JSONArray copy = new JSONArray(history.toString());
            for (int i = 0; i < copy.length(); i++) {
                JSONObject msg = copy.optJSONObject(i);
                if (msg == null) continue;
                Object content = msg.opt("content");
                if (content instanceof JSONArray) {
                    JSONArray parts = (JSONArray) content;
                    StringBuilder text = new StringBuilder();
                    for (int j = 0; j < parts.length(); j++) {
                        JSONObject part = parts.optJSONObject(j);
                        if (part != null && "text".equals(
                                part.optString("type"))) {
                            text.append(part.optString("text", ""));
                        }
                    }
                    text.append("\n[image(s) were attached; files are "
                            + "in /root/uploads/]");
                    msg.put("content", text.toString());
                }
            }
            return copy;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveState(boolean taskRunning) {
        try {
            JSONObject state = new JSONObject();
            synchronized (history) {
                trimHistoryLocked();
                state.put("history", sanitizedHistoryLocked());
            }
            state.put("taskRunning", taskRunning);
            state.put("agentIndex", savedAgentIndex);
            state.put("agentSchema", 2);
            state.put("toolsChecked", savedToolsChecked);
            state.put("mcpChecked", savedMcpChecked);
            state.put("updatedAt", System.currentTimeMillis());
            state.put("chatId", currentChatId);
            state.put("title", currentChatTitle);
            state.put("pinned", currentPinned);
            state.put("project", currentProject);
            state.put("customAgent", customAgentName);
            byte[] data = state.toString()
                    .getBytes(StandardCharsets.UTF_8);
            writeStateFile(chatFile(currentChatId), data);
            // Mirror to the old single file so older backups and
            // downgrades still see the current chat.
            writeStateFile(stateFile(), data);
            prefs().edit().putString("current_chat_id",
                    currentChatId).apply();
        } catch (Exception ignored) {
        }
    }

    private void writeStateFile(File target, byte[] data) {
        try {
            File tmp = new File(target.getParentFile(),
                    target.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
            }
            if (!tmp.renameTo(target)) {
                try (FileOutputStream out =
                             new FileOutputStream(target)) {
                    out.write(data);
                }
                tmp.delete();
            }
        } catch (Exception ignored) {
        }
    }

    private String bubbleText(String text) {
        if (text == null) return "";
        return text.length() > 20000
                ? text.substring(0, 20000) + "\n…(truncated)" : text;
    }

    private void restoreState() {
        String savedId = prefs().getString("current_chat_id", "");
        File file = savedId.isEmpty() ? stateFile()
                : chatFile(savedId);
        if (!file.isFile()) file = stateFile();
        if (!file.isFile()) {
            currentChatId = "chat-" + System.currentTimeMillis();
            currentChatTitle = "New chat";
            return;
        }
        boolean taskRunning = false;
        try {
            byte[] buf = new byte[(int) Math.min(file.length(),
                    8 * 1024 * 1024)];
            try (InputStream in = new FileInputStream(file)) {
                int off = 0;
                int n;
                while (off < buf.length
                        && (n = in.read(buf, off,
                                buf.length - off)) > 0) {
                    off += n;
                }
            }
            JSONObject state = new JSONObject(
                    new String(buf, StandardCharsets.UTF_8));
            currentChatId = state.optString("chatId",
                    savedId.isEmpty() ? "main" : savedId);
            currentChatTitle = state.optString("title", "New chat");
            currentPinned = state.optBoolean("pinned", false);
            currentProject = state.optString("project", "");
            customAgentName = state.optString("customAgent", "");
            JSONArray saved = state.optJSONArray("history");
            if (saved == null) saved = new JSONArray();
            synchronized (history) {
                for (int i = 0; i < saved.length(); i++) {
                    JSONObject msg = saved.optJSONObject(i);
                    if (msg != null) history.put(msg);
                }
            }
            taskRunning = state.optBoolean("taskRunning", false);
            savedAgentIndex = AgentPrefs.mapChatAgentIndex(state);
            savedToolsChecked =
                    state.optBoolean("toolsChecked", true);
            savedMcpChecked = state.optBoolean("mcpChecked", false);
            String savedCustom = customAgentName;
            selectAgent(savedAgentIndex);
            customAgentName = savedCustom;
            if (headerAvatar != null) {
                headerAvatar.setText(displayAgentFace());
            }
            toolsCheck.setChecked(savedToolsChecked);
            mcpCheck.setChecked(savedMcpChecked);
        } catch (Exception e) {
            return;
        }

        // Rebuild the chat bubbles from the restored history.
        synchronized (history) {
            for (int i = 0; i < history.length(); i++) {
                JSONObject msg = history.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role", "");
                String content = msg.isNull("content") ? ""
                        : msg.optString("content", "");
                if ("user".equals(role)
                        && !content.trim().isEmpty()) {
                    addBubble("user", bubbleText(content),
                            msg.optLong("_ts", 0), null);
                } else if ("assistant".equals(role)) {
                    if (ToolMarkup.hasMarkup(content)) {
                        // Old leaked markup: show clean text
                        // only, never execute from history.
                        content = ToolMarkup.parse(content)
                                .cleanText;
                    }
                    if (!content.trim().isEmpty()) {
                        addBubble("assistant", bubbleText(content),
                                msg.optLong("_ts", 0),
                                msg.optString("_stats", null));
                    }
                    JSONArray calls = msg.optJSONArray("tool_calls");
                    if (calls != null) {
                        for (int j = 0; j < calls.length(); j++) {
                            JSONObject fn = calls.optJSONObject(j)
                                    == null ? null
                                    : calls.optJSONObject(j)
                                            .optJSONObject("function");
                            if (fn == null) continue;
                            String name = ToolMarkup
                                    .cleanToolName(
                                            fn.isNull("name") ? ""
                                                    : fn.optString(
                                                            "name",
                                                            ""));
                            String args = fn.isNull("arguments")
                                    ? "{}"
                                    : fn.optString("arguments",
                                            "{}");
                            args = cleanToolCallText(name, args);
                            addBubble("tool", args);
                        }
                    }
                } else if ("tool".equals(role)
                        && !content.trim().isEmpty()) {
                    addBubble("tool", content);
                }
            }
        }

        if (taskRunning && PROCESS_BUSY.get()) {
            addBubble("system", "Your agent task is still running "
                    + "in the background. Reopen Mdroid AI in a "
                    + "moment to see the result.");
        } else if (taskRunning) {
            repairInterruptedHistory();
            showResumeCard("Task interrupted");
            // Keep taskRunning=true in the file (with the repaired
            // history) so Resume is offered again if they close and
            // reopen without resuming. Sending any message and
            // finishing, or Clear, resets it.
            saveState(true);
        }
    }

    /** If the app died after the model asked for tools but before
     *  all results came back, answer the missing calls with an
     *  "interrupted" result. Providers reject a history where a
     *  tool call has no matching tool message. */
    private void repairInterruptedHistory() {
        try {
            synchronized (history) {
                for (int i = history.length() - 1; i >= 0; i--) {
                    JSONObject msg = history.optJSONObject(i);
                    if (msg == null || !"assistant".equals(
                            msg.optString("role", ""))) {
                        continue;
                    }
                    JSONArray calls = msg.optJSONArray("tool_calls");
                    if (calls == null || calls.length() == 0) return;
                    java.util.Set<String> answered =
                            new java.util.HashSet<>();
                    for (int j = i + 1; j < history.length(); j++) {
                        JSONObject later = history.optJSONObject(j);
                        if (later != null && "tool".equals(
                                later.optString("role", ""))) {
                            answered.add(later.optString(
                                    "tool_call_id", ""));
                        }
                    }
                    for (int j = 0; j < calls.length(); j++) {
                        JSONObject call = calls.optJSONObject(j);
                        if (call == null) continue;
                        String id = call.optString("id", "call_" + j);
                        if (!answered.contains(id)) {
                            history.put(new JSONObject()
                                    .put("role", "tool")
                                    .put("tool_call_id", id)
                                    .put("content", "[Interrupted: "
                                            + "the app was closed "
                                            + "before this finished. "
                                            + "Check the current state "
                                            + "in Ubuntu before "
                                            + "retrying; files may be "
                                            + "partially written.]"));
                        }
                    }
                    return;
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Professional Resume card shown after an error or when
     *  reopening with an interrupted task. One card at a time;
     *  Resume continues the task (agent checks what was already
     *  done first), Dismiss removes it. */
    private void showResumeCard(String title) {
        runOnUiThread(() -> {
            if (busy) return; // a queued/manual message already
                              // restarted work; card would be stale
            if (resumeCard != null
                    && resumeCard.getParent() != null) {
                return; // already showing, no duplicates
            }
            LinearLayout cardLayout = new LinearLayout(this);
            cardLayout.setOrientation(LinearLayout.VERTICAL);
            cardLayout.setBackground(card(
                    Color.parseColor("#2A1A33"), 20,
                    Color.parseColor("#7A3B2E")));
            cardLayout.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams cardLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.topMargin = dp(10);
            cardLp.rightMargin = dp(24);
            cardLayout.setLayoutParams(cardLp);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iconView = new ImageView(this);
            iconView.setImageBitmap(Icons.bitmap("warning",
                    dp(24), Color.WHITE));
            iconView.setScaleType(
                    ImageView.ScaleType.CENTER_INSIDE);
            iconView.setPadding(dp(10), dp(10), dp(10), dp(10));
            iconView.setBackground(gradient(
                    Color.parseColor("#00C98A"),
                    Color.parseColor("#5CFFC4"), 999, true));
            head.addView(iconView,
                    new LinearLayout.LayoutParams(dp(44), dp(44)));
            LinearLayout titles = new LinearLayout(this);
            titles.setOrientation(LinearLayout.VERTICAL);
            titles.setPadding(dp(12), 0, 0, 0);
            TextView t = new TextView(this);
            t.setText(title);
            t.setTextColor(Color.WHITE);
            t.setTextSize(17);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            titles.addView(t);
            TextView sub = new TextView(this);
            sub.setText(title.startsWith("Provider busy")
                    ? "The provider was busy or the request "
                            + "was too large. Retry sends a "
                            + "smaller request, or start a "
                            + "new task."
                    : "Task paused. Your context is saved.");
            sub.setTextColor(Color.parseColor("#D4D4D8"));
            sub.setTextSize(13.5f);
            titles.addView(sub);
            head.addView(titles,
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f));
            cardLayout.addView(head);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, dp(14), 0, 0);
            Button resume = new Button(this);
            resume.setText("Retry");
            resume.setAllCaps(false);
            resume.setTypeface(Typeface.DEFAULT_BOLD);
            resume.setTextColor(Color.WHITE);
            resume.setTextSize(15);
            UiFx.styleButton(resume, true);
            resume.setPadding(dp(18), dp(10), dp(18), dp(10));
            resume.setMinWidth(0);
            resume.setMinimumWidth(0);
            resume.setOnClickListener(v -> {
                if (busy) return;
                removeResumeCard();
                input.setText("Continue the task that was "
                        + "interrupted. First check what was "
                        + "already done in Ubuntu, then finish "
                        + "it without redoing completed work.");
                sendMessage();
            });
            actions.addView(resume,
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1.4f));
            Button dismiss = new Button(this);
            dismiss.setText("Dismiss");
            dismiss.setAllCaps(false);
            dismiss.setTextColor(Color.parseColor("#E6DDF2"));
            dismiss.setTextSize(15);
            UiFx.styleButton(dismiss, false);
            dismiss.setPadding(dp(18), dp(10), dp(18), dp(10));
            dismiss.setMinWidth(0);
            dismiss.setMinimumWidth(0);
            dismiss.setOnClickListener(v -> {
                removeResumeCard();
                // Do not offer Resume again on next open.
                saveState(false);
            });
            LinearLayout.LayoutParams dismissLp =
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f);
            dismissLp.leftMargin = dp(10);
            actions.addView(dismiss, dismissLp);
            Button newTask = new Button(this);
            newTask.setText("New task");
            newTask.setAllCaps(false);
            newTask.setTextColor(Color.parseColor("#E6DDF2"));
            newTask.setTextSize(15);
            UiFx.styleButton(newTask, false);
            newTask.setPadding(dp(14), dp(10), dp(14), dp(10));
            newTask.setMinWidth(0);
            newTask.setMinimumWidth(0);
            newTask.setOnClickListener(v -> {
                removeResumeCard();
                newChat();
            });
            LinearLayout.LayoutParams newLp =
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f);
            newLp.leftMargin = dp(10);
            actions.addView(newTask, newLp);
            cardLayout.addView(actions);
            resumeCard = cardLayout;
            chatLayout.addView(cardLayout);
            chatScroll.post(() ->
                    chatScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void removeResumeCard() {
        if (resumeCard != null) {
            chatLayout.removeView(resumeCard);
            resumeCard = null;
        }
    }

    /** Display-only crop for long tool/command/MCP bubbles:
     *  first ~5 lines + blue "\u22ef N more lines". The exit
     *  code line of a result stays visible. Stored history and
     *  API context keep the full text; long-press copies it. */
    private CharSequence compactToolText(String text) {
        if (text == null) return "";
        String[] lines = text.split("\n", -1);
        int total = lines.length;
        while (total > 0 && lines[total - 1].trim().isEmpty()) {
            total--;
        }
        if (total <= 8 && text.length() <= 500) return text;
        String exitLine = null;
        if (total > 0) {
            String last = lines[total - 1].trim();
            if (last.matches(".*\\[exit code -?\\d+\\].*")
                    || last.contains("[command timed out")) {
                exitLine = lines[total - 1];
            }
        }
        int shown = Math.min(5, total);
        android.text.SpannableStringBuilder out =
                new android.text.SpannableStringBuilder();
        for (int i = 0; i < shown; i++) {
            if (i > 0) out.append("\n");
            out.append(capLine(lines[i]));
        }
        int hidden = total - shown
                - (exitLine != null && total - 1 >= shown ? 1 : 0);
        String more = hidden > 0
                ? "\u22ef " + hidden + " more lines"
                        + " \u00b7 long-press copies full"
                : "\u22ef truncated \u00b7 " + text.length()
                        + " chars total"
                        + " \u00b7 long-press copies full";
        out.append("\n");
        int moreStart = out.length();
        out.append(more);
        out.setSpan(new android.text.style
                        .ForegroundColorSpan(
                        Color.parseColor("#5CFFC4")),
                moreStart, out.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (exitLine != null && total - 1 >= shown) {
            out.append("\n").append(exitLine);
        }
        return out;
    }

    /** Live command output: show the newest ~5 lines so the
     *  bubble stays small while still showing progress. */
    private CharSequence compactLiveText(String text) {
        if (text == null) return "";
        String[] lines = text.split("\n", -1);
        int total = lines.length;
        while (total > 0 && lines[total - 1].trim().isEmpty()) {
            total--;
        }
        if (total <= 8 && text.length() <= 500) return text;
        int shown = Math.min(5, total);
        android.text.SpannableStringBuilder out =
                new android.text.SpannableStringBuilder();
        int hidden = total - shown;
        if (hidden > 0) {
            String more = "\u22ef " + hidden + " earlier lines";
            out.append(more);
            out.setSpan(new android.text.style
                            .ForegroundColorSpan(
                            Color.parseColor("#5CFFC4")),
                    0, more.length(),
                    android.text.Spanned
                            .SPAN_EXCLUSIVE_EXCLUSIVE);
            out.append("\n");
        }
        for (int i = total - shown; i < total; i++) {
            if (i > total - shown) out.append("\n");
            out.append(capLine(lines[i]));
        }
        return out;
    }

    private String capLine(String line) {
        return line.length() > 120
                ? line.substring(0, 120) + "\u2026" : line;
    }

    private void copyToClipboard(String label, String text,
                                 String toast) {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(android.content.ClipData
                    .newPlainText(label, text));
            Toast.makeText(this, toast,
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void selectAgent(int index) {
        customAgentName = "";
        selectedAgentIndex = Math.max(0,
                Math.min(AGENTS.length - 1, index));
        savedAgentIndex = selectedAgentIndex;
        if (agentButtons == null) return;
        for (int i = 0; i < agentButtons.length; i++) {
            Button b = agentButtons[i];
            if (b == null) continue;
            boolean selected = i == selectedAgentIndex;
            b.setBackground(selected
                    ? UiFx.neon(this, Theme.current(this),
                            true, 12)
                    : rounded(Color.TRANSPARENT, 12));
            b.setTextColor(selected ? Color.WHITE
                    : Color.parseColor("#9AD8BE"));
            b.setTypeface(selected ? Typeface.DEFAULT_BOLD
                    : Typeface.DEFAULT);
        }
        if (headerAvatar != null) {
            headerAvatar.setText(agentFace(selectedAgentIndex));
            String[][] colors = {
                { "#00C98A", "#00C98A" },
                { "#0F766E", "#22C55E" } };
            headerAvatar.setBackground(gradient(
                    Color.parseColor(colors[selectedAgentIndex][0]),
                    Color.parseColor(colors[selectedAgentIndex][1]),
                    999, true));
        }
        refreshStatusUi();
    }

    private String emptyHintText() {
        if (prefs().getString("api_key", "").isEmpty()
                || prefs().getString("base_url", "")
                        .trim().isEmpty()) {
            return "Welcome\nHow can I help you today?\n\n"
                    + "Add your AI provider in Settings to start. "
                    + "Terminal and Ubuntu work without it.";
        }
        return "Welcome\nHow can I help you today?";
    }

    /** Switching agent tab also switches face AND chat: each agent
     *  keeps its own latest conversation. */
    private void switchAgent(int index) {
        index = Math.max(0, Math.min(AGENTS.length - 1, index));
        if (index == selectedAgentIndex) return;
        if (busy) {
            Toast.makeText(this,
                    "Stop the agent first, then switch agent",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        boolean empty;
        synchronized (history) { empty = history.length() == 0; }
        if (empty) {
            // Nothing said yet: just change face/agent in place.
            selectAgent(index);
            saveState(false);
            return;
        }
        saveState(false);
        // Find this agent's newest saved chat.
        String bestId = null;
        long bestAt = -1;
        File[] files = chatsDir().listFiles(
                (d, name) -> name.endsWith(".json"));
        if (files != null) {
            for (File f : files) {
                JSONObject meta = readChatMeta(f);
                if (meta == null) continue;
                if (AgentPrefs.mapChatAgentIndex(meta) != index) continue;
                String id = meta.optString("chatId",
                        f.getName().replace(".json", ""));
                if (id.equals(currentChatId)) continue;
                long at = meta.optLong("updatedAt", 0);
                if (at > bestAt) { bestAt = at; bestId = id; }
            }
        }
        if (bestId != null) {
            switchChat(bestId);
        } else {
            selectAgent(index);
            currentChatId = "chat-" + System.currentTimeMillis();
            currentChatTitle = "New chat";
            currentPinned = false;
            currentProject = "";
            chatLayout.removeAllViews();
        lastBubbleDay = -1;
            synchronized (history) {
                while (history.length() > 0) history.remove(0);
            }
            pendingAttachments.clear();
            refreshAttachRow();
            shownMedia.clear();
            lastSkillsShown = "";
            saveState(false);
            refreshStatusUi();
        }
        Toast.makeText(this, agentFace(index) + " "
                + AGENTS[index], Toast.LENGTH_SHORT).show();
    }

    private void styleToggle(CheckBox cb) {
        boolean on = cb.isChecked();
        cb.setBackground(card(on ? Color.parseColor("#2A1A0D")
                        : Color.parseColor("#08241A"), 999,
                on ? Color.parseColor("#00C98A")
                        : Color.parseColor("#14664A")));
        cb.setTextColor(on ? Color.WHITE
                : Color.parseColor("#9AD8BE"));
        cb.setButtonTintList(ColorStateList.valueOf(
                on ? Color.parseColor("#00C98A")
                        : Color.parseColor("#9AD8BE")));
    }

    private Button iconButton(String label, String description,
                              View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText("");
        b.setAllCaps(false);
        b.setContentDescription(description);
        b.setBackground(Icons.layered(this,
                new android.graphics.drawable.ColorDrawable(
                        Color.TRANSPARENT),
                label, dp(24), dp(7)));
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                dp(42), dp(42));
        lp.leftMargin = dp(5);
        b.setLayoutParams(lp);
        UiFx.pressScale(b);
        b.setOnClickListener(onClick);
        return b;
    }

    /** Keeps the header status line, Send/Stop colour and the empty
     *  state in sync with the agent, once a second. */
    private void startWorkService() {
        foregroundServiceOn = true;
        AgentForegroundService.start(this);
    }

    private void stopWorkService() {
        foregroundServiceOn = false;
        AgentForegroundService.stop(this);
    }


    /** Friendly progress label from the raw activity string. */
    private String progressLabel(String activity) {
        String label = progressLabelEn(activity);
        if (!taskLocalLang) return label;
        switch (label) {
            case "Thinking": return "Berfikir";
            case "Testing": return "Menguji";
            case "Reading file": return "Baca fail";
            case "Running tool": return "Jalankan tool";
            case "Generating image":
                return "Buat gambar";
            case "Team working": return "Team bekerja";
            case "Compacting context":
                return "Padatkan konteks";
            case "Waiting for your approval":
                return "Tunggu approval awak";
            default: return label;
        }
    }

    private String progressLabelEn(String activity) {
        if (activity == null) return "Thinking";
        String a = activity.trim();
        if (a.startsWith("Thinking")
                || a.contains("waiting for the model")) {
            return "Thinking";
        }
        if (a.startsWith("Running:")) {
            String low = a.toLowerCase();
            if (low.contains("test")) return "Testing";
            if (low.contains("cat ") || low.contains("head ")
                    || low.contains("read")) {
                return "Reading file";
            }
            return "Running tool";
        }
        if (a.startsWith("Generating image")) {
            return "Generating image";
        }
        if (a.startsWith("Team")) return "Team working";
        if (a.startsWith("Compacting")) {
            return "Compacting context";
        }
        if (a.startsWith("Using MCP tool:")) return a;
        if (a.startsWith("Waiting for your approval")) {
            return "Waiting for your approval";
        }
        if (a.startsWith("Provider busy")) return a;
        while (a.endsWith("\u2026") || a.endsWith(".")) {
            a = a.substring(0, a.length() - 1);
        }
        return a.isEmpty() || "Idle".equals(a)
                ? "Thinking" : a;
    }

    /** Spinner + status + animated gradient progress bar
     *  above the input while the agent is busy (approved
     *  example); hidden when idle. Dots keep cycling. */
    private void updateProgressUi(String activity) {
        if (progressLayout == null) return;
        if (!busy) {
            if (progressShown) {
                progressShown = false;
                progressLayout.setVisibility(View.GONE);
                if (progressAnim != null) progressAnim.stop();
            }
            return;
        }
        String label = progressLabel(activity);
        int dots = (int) ((System.currentTimeMillis() / 400)
                % 4);
        StringBuilder text = new StringBuilder(label);
        if (!label.contains("\u2026")) {
            for (int i = 0; i < dots; i++) text.append('.');
        }
        if (!text.toString().equals(
                progressText.getText().toString())) {
            progressText.setText(text.toString());
        }
        if (!progressShown) {
            progressShown = true;
            progressLayout.setVisibility(View.VISIBLE);
            if (!progressDotsRunning) {
                progressDotsRunning = true;
                Runnable[] dotsTick = new Runnable[1];
                dotsTick[0] = () -> {
                    if (!progressShown || !busy
                            || progressLayout.getParent() == null) {
                        progressDotsRunning = false;
                        return;
                    }
                    updateProgressUi(currentActivity);
                    uiHandler.postDelayed(dotsTick[0], 400);
                };
                uiHandler.postDelayed(dotsTick[0], 400);
            }
            if (progressAnim != null) progressAnim.start();
        }
    }

    private CharSequence welcomeSpannable() {
        String text = emptyHintText();
        android.text.SpannableString span =
                new android.text.SpannableString(text);
        int nl = text.indexOf('\n');
        if (nl > 0) {
            span.setSpan(new android.text.style
                    .RelativeSizeSpan(2.1f), 0, nl, 0);
            span.setSpan(new android.text.style.StyleSpan(
                    Typeface.BOLD), 0, nl, 0);
            span.setSpan(new android.text.style
                    .ForegroundColorSpan(Color.WHITE), 0, nl, 0);
        }
        return span;
    }

    private void refreshStatusUi() {
        ModelPicker.refreshBar(this, modelBar);
        drainMessageQueue();
        if (busy != foregroundServiceOn) {
            foregroundServiceOn = busy;
            if (busy) {
                AgentForegroundService.start(this);
            } else {
                AgentForegroundService.stop(this);
            }
        }
        if (statusView == null) return;
        String activity = currentActivity == null
                ? "Idle" : currentActivity;
        // Model before chat title: a long chat title ellipsizes
        // itself, never the model the user asked to always see.
        String text = ("Idle".equals(activity) ? "● Idle · "
                : "● " + activity + " · ")
                + prefs().getString("model", "no model set")
                + (prefs().getBoolean("thinking_enabled",
                        false)
                        ? " · 🧠" + prefs().getString(
                                "thinking_level", "medium")
                        : "")
                + " · " + displayAgentName()
                + (currentProject.isEmpty() ? ""
                        : " · " + currentProject)
                + " · " + currentChatTitle;
        if (!text.equals(statusView.getText().toString())) {
            statusView.setText(text);
        }
        Theme themeNow = Theme.current(this);
        statusView.setTextColor(themeNow.light
                ? themeNow.muted
                : busy ? Color.parseColor("#8FFFD2")
                        : Color.parseColor("#9AD1A5"));
        updateProgressUi(activity);
        if (sendButton != null && sendBusyStyled != busy) {
            sendBusyStyled = busy;
            sendButton.setText(busy ? "\u25A0" : "\u2192");
            // Matrix green square send/stop, same as chat.
UiFx.styleButton(sendButton, true);
        }
        if (chatLayout != null) {
            View hint = chatLayout.findViewWithTag("emptyHint");
            if (chatLayout.getChildCount() == 0 && hint == null) {
                TextView empty = new TextView(this);
                empty.setTag("emptyHint");
                empty.setText(welcomeSpannable());
                empty.setTextColor(Color.parseColor("#9AD8BE"));
                empty.setTextSize(16);
                empty.setGravity(Gravity.START);
                empty.setLineSpacing(0, 1.35f);
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(26);
                empty.setLayoutParams(lp);
                chatLayout.addView(empty);
            } else if (hint != null
                    && chatLayout.getChildCount() > 1) {
                chatLayout.removeView(hint);
            } else if (hint instanceof TextView) {
                String want = emptyHintText();
                if (!want.equals(((TextView) hint).getText()
                        .toString())) {
                    ((TextView) hint).setText(welcomeSpannable());
                }
            }
        }
    }

    /** Header sub-folder: all actions in one menu. */
    /** Modern-icon menu row for dialogs. */
    private View menuDialogRow(String iconEmoji, String label,
                               View.OnClickListener onClick) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(11), dp(24), dp(11));
        row.setClickable(true);
        ImageView iconView = new ImageView(this);
        iconView.setImageBitmap(Icons.bitmap(
                Icons.nameFor(iconEmoji), dp(24), Color.WHITE));
        iconView.setScaleType(
                ImageView.ScaleType.CENTER_INSIDE);
        iconView.setPadding(dp(9), dp(9), dp(9), dp(9));
        // Blue gradient icon circle (approved example).
        iconView.setBackground(gradient(
                Color.parseColor("#00C98A"),
                Color.parseColor("#5CFFC4"), 999, true));
        row.addView(iconView, new LinearLayout.LayoutParams(
                dp(42), dp(42)));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setPadding(dp(14), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(onClick);
        wrap.addView(row);
        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#0C3224"));
        LinearLayout.LayoutParams divLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        Math.max(1, dp(1) / 2));
        divLp.leftMargin = dp(74);
        divLp.rightMargin = dp(18);
        wrap.addView(divider, divLp);
        return wrap;
    }

    /** Scrollable menu with a thin blue gradient
     *  scrollbar thumb on the right edge, a bottom fade and a
     *  chevron while more items are below (approved example).
     *  Thumb/chevron hide when everything fits or the user
     *  reaches the bottom. */
    private View scrollableBox(LinearLayout box) {
        FrameLayout frame = new FrameLayout(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(box);
        frame.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        // Faint track + glowing gradient thumb.
        View track = new View(this);
        track.setBackground(rounded(
                Color.parseColor("#0C3224"), 999));
        FrameLayout.LayoutParams trackLp =
                new FrameLayout.LayoutParams(dp(4),
                        FrameLayout.LayoutParams.MATCH_PARENT);
        trackLp.gravity = Gravity.TOP | Gravity.END;
        trackLp.rightMargin = dp(5);
        trackLp.topMargin = dp(10);
        trackLp.bottomMargin = dp(10);
        frame.addView(track, trackLp);
        View thumb = new View(this);
        thumb.setBackground(gradient(
                Color.parseColor("#5CFFC4"),
                Color.parseColor("#00C98A"), 999, false));
        FrameLayout.LayoutParams thumbLp =
                new FrameLayout.LayoutParams(dp(4), dp(48));
        thumbLp.gravity = Gravity.TOP | Gravity.END;
        thumbLp.rightMargin = dp(5);
        thumbLp.topMargin = dp(10);
        frame.addView(thumb, thumbLp);
        // Bottom fade hinting at more items below.
        View fade = new View(this);
        GradientDrawable fadeBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { Color.TRANSPARENT,
                        Color.parseColor("#E61A1226") });
        fade.setBackground(fadeBg);
        FrameLayout.LayoutParams fadeLp =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        dp(46));
        fadeLp.gravity = Gravity.BOTTOM;
        frame.addView(fade, fadeLp);
        TextView chevron = new TextView(this);
        chevron.setText("\u00b7\u00b7\u00b7");
        chevron.setTextColor(Color.parseColor("#5CFFC4"));
        chevron.setTextSize(18);
        chevron.setGravity(Gravity.CENTER);
        chevron.setContentDescription("Scroll for more");
        FrameLayout.LayoutParams chevLp =
                new FrameLayout.LayoutParams(dp(44), dp(30));
        chevLp.gravity = Gravity.BOTTOM
                | Gravity.CENTER_HORIZONTAL;
        frame.addView(chevron, chevLp);
        chevron.setOnClickListener(v -> scroll.smoothScrollBy(
                0, Math.max(dp(120), scroll.getHeight() * 2 / 3)));
        Runnable[] update = new Runnable[1];
        update[0] = () -> {
            int viewport = scroll.getHeight();
            int content = box.getHeight();
            boolean scrollable = viewport > 0
                    && content > viewport + dp(4);
            track.setVisibility(scrollable
                    ? View.VISIBLE : View.GONE);
            thumb.setVisibility(scrollable
                    ? View.VISIBLE : View.GONE);
            if (!scrollable) {
                fade.setVisibility(View.GONE);
                chevron.setVisibility(View.GONE);
                return;
            }
            int maxScroll = content - viewport;
            int y = Math.max(0, Math.min(maxScroll,
                    scroll.getScrollY()));
            int trackH = Math.max(dp(40), viewport - dp(20));
            int thumbH = Math.max(dp(36),
                    trackH * viewport / content);
            FrameLayout.LayoutParams lp =
                    (FrameLayout.LayoutParams)
                            thumb.getLayoutParams();
            lp.height = thumbH;
            lp.topMargin = dp(10) + (maxScroll == 0 ? 0
                    : (trackH - thumbH) * y / maxScroll);
            thumb.setLayoutParams(lp);
            boolean moreBelow = y < maxScroll - dp(4);
            fade.setVisibility(moreBelow
                    ? View.VISIBLE : View.GONE);
            chevron.setVisibility(moreBelow
                    ? View.VISIBLE : View.GONE);
        };
        scroll.setOnScrollChangeListener(
                (v, x, y, ox, oy) -> update[0].run());
        scroll.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, orr, ob) ->
                        update[0].run());
        box.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, orr, ob) ->
                        update[0].run());
        frame.post(update[0]);
        return frame;
    }

    private void showHeaderMenu() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(6));
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Mdroid AI")
                .setView(scrollableBox(box))
                .create();
        box.addView(menuDialogRow("🌐", "Local Web", v -> {
            dialog.dismiss();
            startActivity(new Intent(this,
                    LocalWebActivity.class));
        }));
        box.addView(menuDialogRow("📁",
                "Files — agent workspace", v -> {
                    dialog.dismiss();
                    showWorkspace();
                }));
        box.addView(menuDialogRow("✚", "New chat", v -> {
            dialog.dismiss();
            newChat();
        }));
        box.addView(menuDialogRow("🗨", "Your chats", v -> {
            dialog.dismiss();
            showChatList();
        }));
        box.addView(menuDialogRow("🔀", "Switch provider",
                v -> {
                    dialog.dismiss();
                    showProviderSwitcher();
                }));
        box.addView(menuDialogRow("🤖", "Thinking mode", v -> {
            dialog.dismiss();
            showThinkingPicker();
        }));
        box.addView(menuDialogRow("⧉", "Copy chat", v -> {
            dialog.dismiss();
            copyChat();
        }));
        box.addView(menuDialogRow("↗", "Share chat", v -> {
            dialog.dismiss();
            shareChat();
        }));
        box.addView(menuDialogRow("↻", "Regenerate reply", v -> {
            dialog.dismiss();
            regenerateReply();
        }));
        box.addView(menuDialogRow("🔊",
                prefs().getBoolean("tts_enabled", false)
                        ? "Speak last reply / stop"
                        : "Speak last reply (TTS off in Settings)",
                v -> {
                    dialog.dismiss();
                    speakLastReply();
                }));
        box.addView(menuDialogRow("🤖", "Custom agents",
                v -> {
                    dialog.dismiss();
                    showCustomAgentPicker();
                }));
        box.addView(menuDialogRow("◫", "Split view", v -> {
            dialog.dismiss();
            startActivity(new Intent(this,
                    SplitActivity.class));
        }));
        box.addView(menuDialogRow("⚙", "Settings", v -> {
            dialog.dismiss();
            showSettings();
        }));
        dialog.show();
    }

    private void refreshThinkingButton() {
        if (modeButton != null) {
            modeButton.setText(RequestShrink.thinkingLabel(
                    prefs().getBoolean("thinking_enabled",
                            false),
                    prefs().getString("thinking_level",
                            "medium")));
        }
    }

    private void showThinkingPicker() {
        boolean on = prefs().getBoolean("thinking_enabled",
                false);
        String level = prefs().getString("thinking_level",
                "medium");
        String[] levels = {"low", "medium", "high", "xhigh"};
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(6));
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Thinking")
                .setView(scrollableBox(box))
                .create();
        box.addView(menuDialogRow("🤖",
                on ? "✓ Thinking ON — tap to turn OFF"
                        : "Thinking OFF — tap to turn ON",
                v -> {
                    prefs().edit().putBoolean(
                            "thinking_enabled", !on).apply();
                    Providers.syncActive(prefs());
                    refreshStatusUi();
                    refreshThinkingButton();
                    dialog.dismiss();
                    Toast.makeText(this, "Thinking "
                            + (!on ? "ON (" + level + ")"
                                    : "OFF"),
                            Toast.LENGTH_SHORT).show();
                }));
        for (String lv : levels) {
            box.addView(menuDialogRow("🤖",
                    (lv.equals(level) ? "✓ " : "")
                            + "Level: " + lv, v -> {
                        prefs().edit()
                                .putString("thinking_level", lv)
                                .putBoolean("thinking_enabled",
                                        true)
                                .apply();
                        Providers.syncActive(prefs());
                        refreshStatusUi();
                        refreshThinkingButton();
                        dialog.dismiss();
                        Toast.makeText(this,
                                "Thinking ON · " + lv,
                                Toast.LENGTH_SHORT).show();
                    }));
        }
        dialog.show();
        UiFx.rise(box);
        UiFx.stagger(box, 1);
    }

    private void showProviderSwitcher() {
        java.util.List<JSONObject> list =
                Providers.load(prefs());
        int active = Providers.activeIndex(prefs(),
                list.size());
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(6));
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Switch provider")
                .setView(scrollableBox(box))
                .create();
        for (int i = 0; i < list.size(); i++) {
            final int index = i;
            String label = (i == active ? "✓ " : "")
                    + list.get(i).optString("name", "Provider")
                    + "  ·  "
                    + list.get(i).optString("model", "");
            box.addView(menuDialogRow("🤖", label, v -> {
                dialog.dismiss();
                Providers.syncActive(prefs());
                java.util.List<JSONObject> l2 =
                        Providers.load(prefs());
                Providers.activate(prefs(), l2, index);
                refreshStatusUi();
                Toast.makeText(this, "✓ Provider: "
                        + l2.get(index).optString("name", "")
                        + " · " + l2.get(index)
                                .optString("model", ""),
                        Toast.LENGTH_LONG).show();
            }));
        }
        box.addView(menuDialogRow("✚",
                "Add provider in Settings", v -> {
                    dialog.dismiss();
                    showSettings();
                }));
        dialog.show();
    }

    private boolean fetchingModels;

    /** Tap the header model name: fetch + searchable picker. */
    private void fetchModelsForPicker() {
        fetchModelsForPicker(false);
    }

    private void fetchModelsForPicker(boolean forceFetch) {
        if (fetchingModels) return;
        if (!forceFetch) {
            // Pinned header tap opens instantly from cache;
            // no fetch unless the user taps Refresh.
            try {
                SharedPreferences p = prefs();
                JSONObject cache = new JSONObject(p.getString(
                        "models_cache", "{}"));
                String base = p.getString("base_url", "");
                if (base.equals(cache.optString("base_url"))) {
                    JSONArray arr = cache.optJSONArray("ids");
                    if (arr != null && arr.length() > 0) {
                        List<String> ids = new ArrayList<>();
                        for (int i = 0; i < arr.length(); i++) {
                            ids.add(arr.getString(i));
                        }
                        String current =
                                p.getString("model", "");
                        if (ids.remove(current)) {
                            ids.add(0, current);
                        }
                        showModelPicker(ids, current);
                        return;
                    }
                }
            } catch (Exception ignored) { }
        }
        fetchingModels = true;
        Toast.makeText(this, "Fetching models…",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                SharedPreferences p = prefs();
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
                    LogBuffer.log("API", "HTTP " + code,
                            "Provider did not list models");
                    throw new ProviderErrors.Clean(code,
                            ProviderErrors.cleanHttp(code,
                                    sb.toString()));
                }
                JSONObject root = new JSONObject(sb.toString());
                JSONArray data = root.optJSONArray("data");
                if (data == null) {
                    data = root.optJSONArray("models");
                }
                java.util.LinkedHashSet<String> set =
                        new java.util.LinkedHashSet<>();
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
                List<String> ids = new ArrayList<>(set);
                java.util.Collections.sort(ids);
                String current = p.getString("model", "");
                if (ids.remove(current)) ids.add(0, current);
                if (ids.isEmpty()) {
                    throw new Exception("Provider returned an "
                            + "empty model list.");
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
                runOnUiThread(() -> {
                    fetchingModels = false;
                    if (isFinishing() || isDestroyed()) return;
                    showModelPicker(ids, current);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    fetchingModels = false;
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this, "✗ " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private java.util.Set<String> disabledModels() {
        java.util.Set<String> out =
                new java.util.HashSet<>();
        try {
            JSONArray arr = new JSONArray(prefs().getString(
                    "disabled_models", "[]"));
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.getString(i));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void saveDisabledModels(
            java.util.Set<String> disabled) {
        JSONArray arr = new JSONArray();
        for (String id : disabled) arr.put(id);
        prefs().edit().putString("disabled_models",
                arr.toString()).apply();
    }

    private void showModelPicker(List<String> ids,
                                 String current) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(4));
        EditText search = new EditText(this);
        search.setHint("Search " + ids.size() + " models…");
        search.setCompoundDrawablesWithIntrinsicBounds(
                new android.graphics.drawable.BitmapDrawable(
                        getResources(), Icons.bitmap("search",
                                dp(20),
                                Color.parseColor("#9AD8BE"))),
                null, null, null);
        search.setCompoundDrawablePadding(dp(8));
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.parseColor("#9AD8BE"));
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(search);
        LinearLayout allRow = new LinearLayout(this);
        allRow.setOrientation(LinearLayout.HORIZONTAL);
        Button allOn = smallButton("All ON", v -> {
            saveDisabledModels(new java.util.HashSet<>());
            // rebuild rows
            search.setText(search.getText().toString());
            Toast.makeText(this, "✓ All models ON",
                    Toast.LENGTH_SHORT).show();
        });
        Button allOff = smallButton("All OFF", v -> {
            saveDisabledModels(
                    new java.util.HashSet<>(ids));
            search.setText(search.getText().toString());
            Toast.makeText(this, "All models OFF",
                    Toast.LENGTH_SHORT).show();
        });
        allRow.addView(allOn);
        allRow.addView(allOff);
        box.addView(allRow);
        ListView list = new ListView(this);
        list.setDividerHeight(0);
        box.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(380)));
        final List<String> shown = new ArrayList<>(ids);
        final java.util.Set<String> disabled =
                disabledModels();
        ArrayAdapter<String> adapter =
                new ArrayAdapter<String>(this,
                        android.R.layout.simple_list_item_1,
                        new ArrayList<>()) {
                    @Override
                    public View getView(int pos, View reuse,
                                        ViewGroup parent) {
                        String id = shown.get(pos);
                        boolean off = disabledModels()
                                .contains(id);
                        LinearLayout row = new LinearLayout(
                                AiAgentActivity.this);
                        row.setOrientation(
                                LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(4), dp(6), dp(4),
                                dp(6));
                        TextView t = new TextView(
                                AiAgentActivity.this);
                        t.setText(id.equals(current)
                                ? "✓ " + id + "  (using now)"
                                : id);
                        t.setTextColor(off
                                ? Color.parseColor("#6E5F82")
                                : id.equals(current)
                                        ? Color.parseColor(
                                                "#9AD1A5")
                                        : Color.WHITE);
                        t.setTextSize(15);
                        row.addView(t,
                                new LinearLayout.LayoutParams(
                                        0, LinearLayout
                                                .LayoutParams
                                                .WRAP_CONTENT,
                                        1f));
                        android.widget.Switch sw =
                                new android.widget.Switch(
                                        AiAgentActivity.this);
                        sw.setChecked(!off);
                        sw.setContentDescription(
                                "Model on/off: " + id);
                        sw.setOnCheckedChangeListener(
                                (btn, checked) -> {
                                    java.util.Set<String> d =
                                            disabledModels();
                                    if (checked) {
                                        d.remove(id);
                                    } else {
                                        d.add(id);
                                    }
                                    saveDisabledModels(d);
                                    notifyDataSetChanged();
                                });
                        row.addView(sw);
                        return row;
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
                .setNeutralButton("Refresh",
                        (d, w) -> fetchModelsForPicker(true))
                .setNegativeButton("Cancel", null)
                .create();
        list.setOnItemClickListener((parent, view, pos, id) -> {
            String chosen = shown.get(pos);
            if (disabledModels().contains(chosen)) {
                Toast.makeText(this,
                        "Model is OFF — turn its switch ON first",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            prefs().edit().putString("model", chosen).apply();
            Providers.syncActive(prefs());
            refreshStatusUi();
            Toast.makeText(this, "✓ Model: " + chosen,
                    Toast.LENGTH_LONG).show();
            dialog.dismiss();
        });
        dialog.show();
        // Own line icon on Refresh, no emoji.
        Button refreshBtn = dialog.getButton(
                AlertDialog.BUTTON_NEUTRAL);
        if (refreshBtn != null) {
            refreshBtn.setCompoundDrawablesWithIntrinsicBounds(
                    new android.graphics.drawable.BitmapDrawable(
                            getResources(), Icons.bitmap("retry",
                                    dp(18),
                                    Color.parseColor("#5CFFC4"))),
                    null, null, null);
            refreshBtn.setCompoundDrawablePadding(dp(6));
        }
    }

    // ---- Mdroid AI Phase 1 shell: main chat + left/right drawers ----
    private Button modeButton;
    private boolean currentTurnLight;
    private String currentTurnText = "";
    private View drawerScrim;
    private LinearLayout leftDrawer;

    private String agentMode() {
        String m = prefs().getString("agent_mode", "auto");
        return "manual".equals(m) || "plan".equals(m) ? m : "auto";
    }

    private String modeLabel(String mode) {
        return "manual".equals(mode) ? "Manual"
                : "plan".equals(mode) ? "Plan" : "Auto";
    }

    /** Auto: agent, approval setting as chosen in Permissions.
     *  Manual: agent, ask before every command/tool.
     *  Plan: chat only, no commands are run. */
    private void applyMode(String mode, boolean announce) {
        prefs().edit().putString("agent_mode", mode).apply();
        if ("plan".equals(mode)) {
            selectAgent(1);
            if (toolsCheck != null) toolsCheck.setChecked(false);
        } else {
            selectAgent(0);
            if (toolsCheck != null) toolsCheck.setChecked(true);
            if ("manual".equals(mode)) {
                prefs().edit().putString("approval_mode", "ask")
                        .apply();
            }
        }
        refreshStatusUi();
        if (announce) {
            Toast.makeText(this, "Agent mode: " + modeLabel(mode),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void showLiveActivity() {
        String model = prefs().getString("model", "").trim();
        String msg = "Status: " + (busy ? "Running" : "Idle")
                + "\nActivity: " + currentActivity
                + "\nMode: " + modeLabel(agentMode())
                + "\nModel: " + (model.isEmpty()
                        ? "not set" : model)
                + "\nChat: " + currentChatTitle;
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle("Live Activity")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    private void openSettingsSection(String section) {
        Intent intent = new Intent(this, SettingsActivity.class);
        if (section != null) intent.putExtra("open_section", section);
        startActivity(intent);
    }

    private void closeDrawers() {
        if (drawerScrim != null) drawerScrim.setVisibility(View.GONE);
        if (leftDrawer != null) leftDrawer.setVisibility(View.GONE);
    }

    private void openLeftDrawer() {
        closeDrawers();
        drawerScrim.setVisibility(View.VISIBLE);
        drawerScrim.setAlpha(0f);
        drawerScrim.animate().alpha(1f).setDuration(200).start();
        leftDrawer.setVisibility(View.VISIBLE);
        leftDrawer.bringToFront();
        // Smooth Matrix slide-in from the left.
        leftDrawer.post(() -> {
            leftDrawer.setTranslationX(-leftDrawer.getWidth());
            if (leftDrawer instanceof ViewGroup
                    && ((ViewGroup) leftDrawer).getChildCount() > 0
                    && ((ViewGroup) leftDrawer).getChildAt(0)
                            instanceof ViewGroup) {
                UiFx.stagger((ViewGroup) ((ViewGroup)
                        ((ViewGroup) leftDrawer).getChildAt(0))
                        .getChildAt(0), -1);
            }
            leftDrawer.animate().translationX(0f)
                    .setDuration(240)
                    .setInterpolator(new android.view.animation
                            .DecelerateInterpolator())
                    .start();
        });
    }

    private TextView drawerText(String s, float size, int color,
                                boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private View drawerHeader(boolean right) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        AnimatedLogoView logo = new AnimatedLogoView(this,
                Theme.accentColor(this));
        logo.setWorkingSupplier(() -> busy);
        head.addView(logo, new LinearLayout.LayoutParams(
                dp(28), dp(28)));
        TextView name = drawerText("Mdroid AI", 17, Color.WHITE, true);
        name.setPadding(dp(10), 0, 0, 0);
        head.addView(name, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button close = new Button(this);
        close.setText("✕");
        close.setTextSize(17);
        close.setTextColor(Color.WHITE);
        close.setAllCaps(false);
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setContentDescription("Close panel");
        close.setMinWidth(0); close.setMinimumWidth(0);
        close.setMinHeight(0); close.setMinimumHeight(0);
        close.setOnClickListener(v -> closeDrawers());
        head.addView(close, new LinearLayout.LayoutParams(
                dp(36), dp(36)));
        return head;
    }

    private View drawerGroup(String iconName, String title) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(2), dp(10), dp(2), dp(3));
        ImageView icon = new ImageView(this);
        icon.setImageBitmap(Icons.bitmap(iconName, dp(18),
                Theme.accentColor(this)));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        row.addView(icon, new LinearLayout.LayoutParams(
                dp(24), dp(24)));
        TextView t = drawerText(title, 14.5f, Color.WHITE, true);
        t.setPadding(dp(8), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private View drawerRow(String iconName, String label,
                           boolean highlighted,
                           View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(7), dp(10), dp(7));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(label);
        if (highlighted) {
row.setBackground(UiFx.neon(this, Theme.current(this), true, 10));
        }
        ImageView icon = new ImageView(this);
        icon.setImageBitmap(Icons.bitmap(iconName, dp(21),
                highlighted ? Color.parseColor("#5CFFC4")
                        : Color.parseColor("#D4D4D8")));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        row.addView(icon, new LinearLayout.LayoutParams(
                dp(24), dp(24)));
        TextView t = drawerText(label, 14.5f,
                highlighted ? Color.WHITE
                        : Color.parseColor("#E4E4E7"), false);
        t.setPadding(dp(10), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        lp.topMargin = dp(1);
        row.setLayoutParams(lp);
        UiFx.pressScale(row);
        row.setOnClickListener(v -> { closeDrawers(); onClick.onClick(v); });
        return row;
    }

    private View controlRow(String iconName, String label,
                            String value,
                            View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(13), dp(12), dp(13));
        row.setBackground(UiFx.neonRow(this, Theme.current(this)));
        row.setClickable(true);
        row.setFocusable(true);
        row.setContentDescription(label);
        ImageView icon = new ImageView(this);
        icon.setImageBitmap(Icons.bitmap(iconName, dp(22),
                Color.parseColor("#00C98A")));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        row.addView(icon, new LinearLayout.LayoutParams(
                dp(30), dp(30)));
        TextView t = drawerText(label, 15.5f, Color.WHITE, false);
        t.setPadding(dp(10), 0, 0, 0);
        row.addView(t, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (value != null && !value.isEmpty()) {
            TextView v = drawerText(value, 12.5f,
                    Color.parseColor("#9AD8BE"), false);
            v.setPadding(0, 0, dp(6), 0);
            row.addView(v);
        }
        row.addView(drawerText("·", 20,
                Color.parseColor("#9AD8BE"), false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        row.setLayoutParams(lp);
        UiFx.pressScale(row);
        row.setOnClickListener(v -> { closeDrawers(); onClick.onClick(v); });
        return row;
    }

    private LinearLayout buildLeftDrawer() {
        LinearLayout drawer = new LinearLayout(this);
        drawer.setOrientation(LinearLayout.VERTICAL);
        drawer.setBackgroundColor(Color.parseColor("#03130C"));
        drawer.setPadding(dp(14), dp(10), dp(14), dp(10));
        drawer.setClickable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_ALWAYS);
        // Drag left to close; vertical scroll untouched
        // (listener never consumes the event).
        final float[] dragStart = new float[2];
        scroll.setOnTouchListener((v, e) -> {
            if (e.getActionMasked()
                    == android.view.MotionEvent.ACTION_DOWN) {
                dragStart[0] = e.getRawX();
                dragStart[1] = e.getRawY();
            } else if (e.getActionMasked()
                    == android.view.MotionEvent.ACTION_MOVE) {
                float dx = e.getRawX() - dragStart[0];
                float dy = e.getRawY() - dragStart[1];
                if (dx < -dp(72)
                        && Math.abs(dx) > Math.abs(dy) * 2) {
                    closeDrawers();
                }
            }
            return false;
        });
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        drawer.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        content.addView(drawerHeader(false));

        content.addView(drawerGroup("bot", "Agent"));
        content.addView(drawerRow("chat", "New Chat", true,
                v -> newChat()));
        content.addView(drawerRow("clock", "Chat History", false,
                v -> showChatList()));

        content.addView(drawerGroup("code", "Code"));
        content.addView(drawerRow("terminal", "Terminal", false,
                v -> {
                    Intent i = new Intent(this,
                            TerminalActivity.class);
                    i.putExtra("mode", "ubuntu");
                    startActivity(i);
                }));
        content.addView(drawerRow("folder", "Files", false,
                v -> showWorkspace()));
        content.addView(drawerRow("globe", "Local Web", false,
                v -> startActivity(new Intent(this,
                        LocalWebActivity.class))));

        content.addView(drawerGroup("book", "Library"));
        content.addView(drawerRow("memory", "Memory", false,
                v -> openSettingsSection("Agent Memory")));
        content.addView(drawerRow("book", "Skills", false,
                v -> openSettingsSection("Agent Skills")));
        content.addView(drawerRow("wrench", "Tools", false,
                v -> openSettingsSection("MCP Servers")));

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#14664A"));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        dlp.topMargin = dp(10);
        dlp.bottomMargin = dp(4);
        content.addView(divider, dlp);
        content.addView(drawerRow("puzzle", "Systems", false,
                v -> startActivity(new Intent(this,
                        SystemsActivity.class))));
        content.addView(drawerRow("gear", "Settings", false,
                v -> showSettings()));
        return drawer;
    }

    private void buildWelcomeEmptyState() {
        LinearLayout welcome = new LinearLayout(this);
        welcome.setOrientation(LinearLayout.VERTICAL);
        welcome.setTag("emptyHint");
        welcome.setPadding(dp(4), dp(36), dp(4), dp(10));
        TextView title = drawerText(
                "What shall we build today?", 27, Color.WHITE, true);
        welcome.addView(title);
        TextView sub = drawerText(
                "Neural AI coding agent  \u00B7  50 systems  "
                        + "\u00B7  453 tools", 14,
                Color.parseColor("#9AD8BE"), false);
        sub.setPadding(0, dp(8), 0, dp(20));
        welcome.addView(sub);
        String[][] starters = {
            {"Build an app", "Plan, code, test"},
            {"Make a website", "Design and code"},
            {"Check a project", "Read, fix, verify"}};
        for (String[] st : starters) {
            final String label = st[0];
            LinearLayout rowView = new LinearLayout(this);
            rowView.setOrientation(LinearLayout.HORIZONTAL);
            rowView.setGravity(Gravity.CENTER_VERTICAL);
            rowView.setBackground(card(
                    Color.parseColor("#08241A"), 10,
                    Color.parseColor("#14664A")));
            rowView.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams rlp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(10);
            rowView.setLayoutParams(rlp);
            View node = new View(this);
            node.setBackground(rounded(
                    Color.parseColor("#00FFAA"), 999));
            LinearLayout.LayoutParams nodeLp =
                    new LinearLayout.LayoutParams(dp(10), dp(10));
            nodeLp.rightMargin = dp(14);
            rowView.addView(node, nodeLp);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(drawerText(st[0], 16, Color.WHITE, true));
            texts.addView(drawerText(st[1], 13,
                    Color.parseColor("#9AD8BE"), false));
            rowView.addView(texts);
            rowView.setOnClickListener(v -> {
                if (input != null) {
                    input.setText(label + ": ");
                    input.setSelection(input.getText().length());
                    input.requestFocus();
                }
            });
            welcome.addView(rowView);
        }
        chatLayout.addView(welcome,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** Input height explicit and capped 52dp-140dp,
     *  same contract as the shell chat composer. */
    private void capAgentInputHeight() {
        if (input == null) return;
        int lines = Math.max(1, input.getLineCount());
        int h = Math.min(dp(140), Math.max(dp(52),
                lines * dp(24) + dp(28)));
        android.view.ViewGroup.LayoutParams p =
                input.getLayoutParams();
        if (p != null && p.height != h) {
            p.height = h;
            input.setLayoutParams(p);
        }
    }

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.parseColor("#03130C"));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#03130C"));
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // Header: hamburger | logo + Mdroid AI | control panel
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(10), dp(10), dp(6));
        bar.addView(iconButton("☰", "Open navigation menu",
                v -> openLeftDrawer()));
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.HORIZONTAL);
        center.setGravity(Gravity.CENTER);
        AnimatedLogoView logo = new AnimatedLogoView(this,
                Theme.accentColor(this));
        logo.setWorkingSupplier(() -> busy);
        center.addView(logo, new LinearLayout.LayoutParams(
                dp(30), dp(30)));
        TextView title = drawerText("Mdroid AI", 20,
                Color.WHITE, true);
        title.setPadding(dp(8), 0, 0, 0);
        title.setSingleLine(true);
        center.addView(title);
        bar.addView(center, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        View headerSpacer = new View(this);
        bar.addView(headerSpacer,
                new LinearLayout.LayoutParams(dp(44), dp(44)));
        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));

        // v0.8: Agent sound / voice toggles (shared with
        // Phone Agent) + Live Coding entry.
        LinearLayout agentBar = new LinearLayout(this);
        agentBar.setOrientation(LinearLayout.HORIZONTAL);
        agentBar.setGravity(Gravity.CENTER_VERTICAL);
        agentBar.setPadding(dp(12), dp(2), dp(12), dp(6));
        soundToggleButton = agentBarButton("", v -> {
            boolean on = !AgentSounds.isEnabled(this);
            AgentSounds.setEnabled(this, on);
            refreshAgentToggles();
            if (on) AgentSounds.tap();
        });
        LinearLayout.LayoutParams soundLp =
                new LinearLayout.LayoutParams(0, dp(42), 1f);
        soundLp.rightMargin = dp(6);
        agentBar.addView(soundToggleButton, soundLp);
        voiceToggleButton = agentBarButton("", v -> {
            boolean on = !AgentVoice.isEnabled(this);
            AgentVoice.setEnabled(this, on);
            if (!on && agentVoice != null) {
                agentVoice.stop();
            }
            refreshAgentToggles();
            if (on && agentVoice != null) {
                agentVoice.test(taskLocalLang);
            }
        });
        LinearLayout.LayoutParams voiceLp =
                new LinearLayout.LayoutParams(0, dp(42), 1f);
        voiceLp.rightMargin = dp(6);
        agentBar.addView(voiceToggleButton, voiceLp);
        Button liveButton = agentBarButton("Live Coding",
                v -> startActivity(new Intent(this,
                        LiveCodingActivity.class)));
        agentBar.addView(liveButton,
                new LinearLayout.LayoutParams(0, dp(42), 1f));
        root.addView(agentBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        refreshAgentToggles();

        // v0.13: slim MODEL bar under Sound/Voice/Live
        // Coding, same picker + sync as normal chat.
        modelBar = ModelPicker.createBar(this,
                Theme.current(this), model -> {
                    ModelPicker.refreshBar(this, modelBar);
                    refreshStatusUi();
                });
        LinearLayout.LayoutParams modelLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(40));
        modelLp.setMargins(dp(12), dp(0), dp(12), dp(2));
        root.addView(modelBar, modelLp);

        // Hidden state holders (commands / MCP on-off live in
        // Settings and the agent mode).
        toolsCheck = new CheckBox(this);
        toolsCheck.setChecked(true);
        toolsCheck.setVisibility(View.GONE);
        toolsCheck.setOnCheckedChangeListener(
                (v, checked) -> styleToggle(toolsCheck));
        mcpCheck = new CheckBox(this);
        mcpCheck.setVisibility(View.GONE);
        mcpCheck.setOnCheckedChangeListener(
                (v, checked) -> styleToggle(mcpCheck));
        root.addView(toolsCheck);
        root.addView(mcpCheck);
        statusView = new TextView(this);
        statusView.setVisibility(View.GONE);
        root.addView(statusView);
        selectAgent(0);

        // Chat area
        chatScroll = new ScrollView(this);
        chatScroll.setFillViewport(false);
        chatScroll.setVerticalScrollBarEnabled(false);
        chatLayout = new LinearLayout(this);
        chatLayout.setOrientation(LinearLayout.VERTICAL);
        chatLayout.setPadding(dp(14), dp(4), dp(14), dp(8));
        chatScroll.addView(chatLayout,
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT));
        root.addView(chatScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        buildWelcomeEmptyState();

        // Command palette (shown while typing "/...")
        slashPanel = new LinearLayout(this);
        slashPanel.setOrientation(LinearLayout.VERTICAL);
        slashPanel.setBackground(UiFx.neon(this, Theme.current(this), false, 16));
        slashPanel.setPadding(dp(18), dp(12), dp(18), dp(14));
        LinearLayout.LayoutParams panelLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        panelLp.setMargins(dp(10), dp(6), dp(10), dp(2));
        slashPanel.setLayoutParams(panelLp);
        View handle = new View(this);
        handle.setBackground(card(Color.parseColor("#14664A"), 999, 0));
        LinearLayout.LayoutParams handleLp =
                new LinearLayout.LayoutParams(dp(64), dp(5));
        handleLp.gravity = Gravity.CENTER_HORIZONTAL;
        handleLp.bottomMargin = dp(12);
        slashPanel.addView(handle, handleLp);
        slashTabs = new LinearLayout(this);
        slashTabs.setOrientation(LinearLayout.HORIZONTAL);
        slashPanel.addView(slashTabs);
        ScrollView slashScrollView = new ScrollView(this);
        slashScrollView.setVerticalScrollBarEnabled(false);
        slashList = new LinearLayout(this);
        slashList.setOrientation(LinearLayout.VERTICAL);
        slashList.setPadding(0, dp(10), 0, 0);
        slashScrollView.addView(slashList);
        int screenDp = Math.round(getResources().getDisplayMetrics()
                .heightPixels
                / getResources().getDisplayMetrics().density);
        slashPanel.addView(slashScrollView,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(Math.max(220, Math.min(430,
                                screenDp * 45 / 100)))));
        slashPanel.setVisibility(View.GONE);
        root.addView(slashPanel);

        // Pending attachments row
        HorizontalScrollView attachScroll = new HorizontalScrollView(this);
        attachScroll.setHorizontalScrollBarEnabled(false);
        attachRow = new LinearLayout(this);
        attachRow.setOrientation(LinearLayout.HORIZONTAL);
        attachRow.setPadding(dp(12), dp(6), dp(12), dp(2));
        attachScroll.addView(attachRow);
        attachScroll.setVisibility(View.GONE);
        attachScroll.setTag("attachScroll");
        root.addView(attachScroll);

        // Progress while busy
        progressLayout = new LinearLayout(this);
        progressLayout.setOrientation(LinearLayout.VERTICAL);
        progressLayout.setPadding(dp(14), dp(4), dp(14), dp(2));
        progressLayout.setVisibility(View.GONE);
        LinearLayout progressRow = new LinearLayout(this);
        progressRow.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        progressAnim = new ThinkingView(this,
                Color.parseColor("#00E6A0"));
        progressRow.addView(progressAnim,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        progressText = new TextView(this);
        progressText.setText("Thinking");
        progressText.setTextColor(Color.parseColor("#5CFFC4"));
        progressText.setTextSize(14.5f);
        progressText.setSingleLine(true);
        progressText.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        progressRow.addView(progressText,
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        progressLayout.addView(progressRow);
        root.addView(progressLayout);

        // Composer card at the absolute bottom: input row on top,
        // + / attach / mode / mic / send below. No navigation
        // below the composer.
        LinearLayout inputOuter = new LinearLayout(this);
        inputOuter.setOrientation(LinearLayout.VERTICAL);
        inputOuter.setPadding(dp(12), dp(6), dp(12), dp(12));
        queueLayout = new LinearLayout(this);
        queueLayout.setOrientation(LinearLayout.VERTICAL);
        queueLayout.setVisibility(View.GONE);
        inputOuter.addView(queueLayout);
        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setBackground(card(Color.parseColor("#08241A"), 10,
                Color.parseColor("#14664A")));
        composer.setPadding(dp(14), dp(8), dp(10), dp(10));
        input = new EditText(this);
        input.setHint("Ask anything...");
        input.setHintTextColor(Color.parseColor("#9AD8BE"));
        input.setTextColor(Color.WHITE);
        input.setTextSize(16);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(dp(2), dp(8), dp(2), dp(8));
        input.setMinLines(1);
        input.setMaxLines(5);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType
                        .TYPE_TEXT_FLAG_CAP_SENTENCES
                | android.text.InputType
                        .TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(android.view.inputmethod.EditorInfo
                .IME_ACTION_NONE);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence t,
                    int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence t,
                    int start, int before, int count) { }
            @Override public void afterTextChanged(Editable t) {
                capAgentInputHeight();
                refreshSlashRow();
            }
        });
        // Explicit capped height, same contract as shell
        // chat: composer can never fill the screen.
        composer.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));
        LinearLayout composerRow = new LinearLayout(this);
        composerRow.setOrientation(LinearLayout.HORIZONTAL);
        composerRow.setGravity(Gravity.CENTER_VERTICAL);
        Button attachButton = new Button(this);
        attachButton.setText("");
        attachButton.setAllCaps(false);
        attachButton.setContentDescription(
                "Attach image, video or file");
        attachButton.setBackground(Icons.layered(this,
                new android.graphics.drawable.ColorDrawable(
                        Color.TRANSPARENT),
                "squareplus", dp(22), dp(8)));
        attachButton.setPadding(0, 0, 0, 0);
        attachButton.setMinWidth(0); attachButton.setMinimumWidth(0);
        attachButton.setMinHeight(0); attachButton.setMinimumHeight(0);
        LinearLayout.LayoutParams attachLp =
                new LinearLayout.LayoutParams(dp(42), dp(42));
        attachLp.leftMargin = dp(4);
        attachButton.setLayoutParams(attachLp);
        UiFx.pressScale(attachButton);
        attachButton.setOnClickListener(v -> showAttachChooser());
        composerRow.addView(attachButton);
        modeButton = new Button(this);
        modeButton.setText(RequestShrink.thinkingLabel(
                prefs().getBoolean("thinking_enabled", false),
                prefs().getString("thinking_level", "medium")));
        modeButton.setTextSize(14);
        modeButton.setAllCaps(false);
        modeButton.setTextColor(Color.WHITE);
        modeButton.setContentDescription("Thinking level");
UiFx.styleButton(modeButton, false);
        modeButton.setPadding(dp(14), 0, dp(14), 0);
        modeButton.setMinWidth(0); modeButton.setMinimumWidth(0);
        modeButton.setMinHeight(dp(40));
        modeButton.setMinimumHeight(dp(40));
        LinearLayout.LayoutParams modeLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        modeLp.leftMargin = dp(6);
        modeButton.setLayoutParams(modeLp);
        modeButton.setOnClickListener(v -> showThinkingPicker());
        composerRow.addView(modeButton);
        View spacer = new View(this);
        composerRow.addView(spacer, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button micButton = new Button(this);
        micButton.setText("");
        micButton.setAllCaps(false);
        micButton.setContentDescription("Voice input");
        micButton.setBackground(Icons.layered(this,
                UiFx.neon(this, Theme.current(this), false, 10),
                "🎤", dp(21), dp(9)));
        UiFx.pressScale(micButton);
        micButton.setPadding(0, 0, 0, 0);
        micButton.setMinWidth(0); micButton.setMinimumWidth(0);
        micButton.setMinHeight(0); micButton.setMinimumHeight(0);
        micButton.setLayoutParams(new LinearLayout.LayoutParams(
                dp(42), dp(42)));
        micButton.setOnClickListener(v -> startVoiceInput());
        composerRow.addView(micButton);
        sendButton = new Button(this);
        sendButton.setText("\u2192");
        sendButton.setTextSize(22);
        sendButton.setSingleLine(true);
        sendButton.setGravity(Gravity.CENTER);
        sendButton.setContentDescription("Send");
        sendButton.setAllCaps(false);
        sendButton.setTypeface(Typeface.DEFAULT_BOLD);
UiFx.styleButton(sendButton, true);
        sendButton.setMinWidth(0); sendButton.setMinimumWidth(0);
        sendButton.setMinHeight(0); sendButton.setMinimumHeight(0);
        sendButton.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams sendLp =
                new LinearLayout.LayoutParams(dp(46), dp(46));
        sendLp.leftMargin = dp(8);
        sendButton.setLayoutParams(sendLp);
        sendButton.setOnClickListener(v -> {
            boolean hasContent = !input.getText().toString()
                    .trim().isEmpty()
                    || !pendingAttachments.isEmpty();
            if (busy && !hasContent) {
                stopAgent();
            } else {
                sendMessage();
            }
        });
        composerRow.addView(sendButton);
        composer.addView(composerRow,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(48)));
        inputOuter.addView(composer,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(inputOuter,
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));

        // Bottom navigation: Chat / Code / Terminal / Plugin.
        LinearLayout bottomNav = new LinearLayout(this);
        bottomNav.setOrientation(LinearLayout.HORIZONTAL);
        bottomNav.setBackgroundColor(Color.parseColor("#041A12"));
        bottomNav.setPadding(dp(8), dp(6), dp(8), dp(8));
        String[][] navItems = {
            {"Chat", "chat"}, {"Code", "code"},
            {"Terminal", "terminal"}, {"Plugin", "puzzle"}};
        for (int i = 0; i < navItems.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            ImageView navIcon = new ImageView(this);
            navIcon.setImageBitmap(Icons.bitmap(navItems[i][1],
                    dp(22), i == 0 ? Color.parseColor("#5CFFC4")
                            : Color.parseColor("#9AD8BE")));
            navIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            LinearLayout.LayoutParams iconLp =
                    new LinearLayout.LayoutParams(dp(26), dp(26));
            iconLp.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(navIcon, iconLp);
            TextView navLabel = new TextView(this);
            navLabel.setText(navItems[i][0]);
            navLabel.setTextSize(12);
            navLabel.setGravity(Gravity.CENTER);
            navLabel.setTextAlignment(
                    View.TEXT_ALIGNMENT_CENTER);
            navLabel.setTextColor(i == 0
                    ? Color.WHITE : Color.parseColor("#9AD8BE"));
            if (i == 0) navLabel.setTypeface(Typeface.DEFAULT_BOLD);
            item.addView(navLabel, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            // No active dot: it overflowed the 60dp nav and
            // pushed the Chat label off-centre. Active state
            // is the accent icon + bold white label.
            item.setContentDescription(navItems[i][0]);
            item.setOnClickListener(v -> {
                if (idx == 1) {
                    Intent ci = new Intent(this,
                            SystemsActivity.class);
                    ci.putExtra("mode", "code");
                    startActivity(ci);
                } else if (idx == 2) {
                    startActivity(new Intent(this,
                            TerminalActivity.class));
                } else if (idx == 3) {
                    Intent pi = new Intent(this,
                            SystemsActivity.class);
                    pi.putExtra("mode", "plugin");
                    startActivity(pi);
                }
            });
            bottomNav.addView(item, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(bottomNav, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(60)));

        // Drawers over the chat, with a dim scrim.
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(Color.parseColor("#B3000000"));
        drawerScrim.setVisibility(View.GONE);
        drawerScrim.setOnClickListener(v -> closeDrawers());
        frame.addView(drawerScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        int screenW = getResources().getDisplayMetrics().widthPixels;
        leftDrawer = buildLeftDrawer();
        leftDrawer.setVisibility(View.GONE);
        FrameLayout.LayoutParams leftLp = new FrameLayout.LayoutParams(
                Math.min(dp(330), screenW * 86 / 100),
                FrameLayout.LayoutParams.MATCH_PARENT);
        leftLp.gravity = Gravity.START;
        frame.addView(leftDrawer, leftLp);

        setContentView(frame);
        applyMode(agentMode(), false);

        final Runnable[] ticker = new Runnable[1];
        ticker[0] = () -> {
            if (statusView == null || statusView.getParent() == null) {
                return;
            }
            refreshStatusUi();
            uiHandler.postDelayed(ticker[0], 900);
        };
        uiHandler.postDelayed(ticker[0], 300);
    }


    private Button smallButton(String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        UiFx.styleButton(b, false);
        b.setPadding(dp(11), dp(6), dp(11), dp(6));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(5);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private float chatFontSize() {
        String v = prefs().getString("chat_font_size", "medium");
        return "small".equals(v) ? 13.5f
                : "large".equals(v) ? 17.5f : 15f;
    }


    // ---- Tool cards (v14.6, approved example style) ----

    /** Clean one-line text for a tool call card: "$ command"
     *  for bash, "name target" for file/search/web tools.
     *  Never raw JSON (restored chats showed
     *  run_bash {"command": ...}). */
    private String cleanToolCallText(String name, String args) {
        String a = args == null ? "" : args.trim();
        try {
            JSONObject j = new JSONObject(a);
            if ("run_bash".equals(name)
                    || "run_command".equals(name)) {
                return "$ " + j.optString("command", a);
            }
            String[] keys = {"path", "file", "filename",
                    "query", "url", "task", "command", "name"};
            for (String k : keys) {
                String v = j.optString(k, "").trim();
                if (!v.isEmpty()) return name + " " + v;
            }
            return name;
        } catch (Exception e) {
            if ("run_bash".equals(name)
                    || "run_command".equals(name)) {
                return a.startsWith("$") ? a : "$ " + a;
            }
            return a.isEmpty() ? name : name + " " + a;
        }
    }

    /** Clean any legacy raw-JSON tool text before display. */
    private String cleanToolDisplay(String text) {
        String t = text == null ? "" : text.trim();
        for (String name : new String[] {"run_bash",
                "run_command", "read_file", "write_file",
                "edit_file", "search_code", "web_fetch",
                "sub_agent", "mcp_tool"}) {
            if (t.startsWith(name + " {")) {
                return cleanToolCallText(name,
                        t.substring(name.length()).trim());
            }
        }
        return text;
    }

    /** Header label for a tool bubble: bash / MCP server /
     *  result, parsed from the bubble text so restored chats
     *  get cards too. */
    private String toolHeaderFor(String text) {
        String t = text == null ? "" : text.trim();
        if (t.startsWith("$")) return "Tool \u00b7 bash";
        if (t.startsWith("mcp__")) {
            String[] parts = t.split("__", 3);
            if (parts.length >= 2 && !parts[1].isEmpty()) {
                return "Tool \u00b7 " + parts[1];
            }
            return "Tool \u00b7 MCP";
        }
        if (t.startsWith("MCP ")) {
            String rest = t.substring(4).trim();
            int dot = rest.indexOf(" \u00b7 ");
            if (dot > 0) {
                return "Tool \u00b7 " + rest.substring(0, dot);
            }
            return "Tool \u00b7 MCP";
        }
        return "Tool \u00b7 result";
    }

    /** Best-effort target file name for the card header:
     *  cat > file, tee file, > file, editor file, or a
     *  "path" in MCP JSON args. Null when none is clear. */
    private String detectToolFile(String text) {
        if (text == null) return null;
        String head = text.length() > 2000
                ? text.substring(0, 2000) : text;
        String[] patterns = {
            "(?:cat|printf|echo)\\b[^\\n|;]*?>>?\\s*"
                    + "['\"]?([^\\s'\";|&<>]+)",
            "\\btee\\s+(?:-a\\s+)?['\"]?([^\\s'\";|&<>]+)",
            "\\b(?:nano|vim|vi|nvim|emacs|code)\\s+"
                    + "(?:-\\S+\\s+)*['\"]?([^\\s'\";|&<>]+)",
            "\"(?:path|file|filename)\"\\s*:\\s*"
                    + "\"([^\"]+)\"",
        };
        for (String pat : patterns) {
            java.util.regex.Matcher m =
                    java.util.regex.Pattern.compile(pat)
                            .matcher(head);
            if (m.find()) {
                String f = cleanToolFile(m.group(1));
                if (f != null) return f;
            }
        }
        // Generic redirect, first line only, needs an
        // extension or a slash so JS comparisons in a heredoc
        // body do not invent a file name.
        String firstLine = head.split("\\n", 2)[0];
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile(">>?\\s*['\"]?([^\\s'\";|&<>]+)")
                .matcher(firstLine);
        if (m.find()) {
            String cand = m.group(1);
            if (cand.contains(".") || cand.contains("/")) {
                return cleanToolFile(cand);
            }
        }
        return null;
    }

    private String cleanToolFile(String f) {
        if (f == null) return null;
        f = f.trim();
        while (f.endsWith(")") || f.endsWith(",")
                || f.endsWith(":")) {
            f = f.substring(0, f.length() - 1);
        }
        if (f.contains("[") || f.contains("]")
                || f.isEmpty() || f.equals("/dev/null")
                || f.startsWith("&") || f.startsWith("$")
                || f.equals("EOF")) {
            return null;
        }
        int slash = f.lastIndexOf('/');
        String base = slash >= 0 ? f.substring(slash + 1) : f;
        return base.isEmpty() ? null : base;
    }

    /** Split a trailing [exit code N] / timeout line off a
     *  result so it can render as its own pill. Returns
     *  {body, pillText or null, pillOk "1"/"0"}. */
    private String[] splitExitPill(String text) {
        String t = text == null ? "" : text;
        String[] lines = t.split("\\n", -1);
        int total = lines.length;
        while (total > 0 && lines[total - 1].trim().isEmpty()) {
            total--;
        }
        if (total == 0) return new String[] { t, null, "1" };
        String last = lines[total - 1].trim();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\[exit code (-?\\d+)\\]")
                .matcher(last);
        String pill = null;
        boolean ok = true;
        if (m.find()) {
            int code = 0;
            try { code = Integer.parseInt(m.group(1)); }
            catch (Exception ignored) { }
            ok = code == 0;
            // A pipe (cmd | tail) used to mask failures as
            // exit code 0; command-not-found is a failure.
            if (ok && t.contains("command not found")) {
                ok = false;
                pill = "\u2715 failed \u00b7 command not found";
            } else {
                pill = (ok ? "\u2713" : "\u2715")
                        + " exit code " + code;
            }
        } else if (last.contains("[command timed out")) {
            ok = false;
            pill = "\u2715 timed out";
        }
        if (pill == null) return new String[] { t, null, "1" };
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < total - 1; i++) {
            if (i > 0) body.append("\n");
            body.append(lines[i]);
        }
        return new String[] { body.toString(), pill,
                ok ? "1" : "0" };
    }

    private TextView exitPill(String label, boolean ok) {
        TextView pill = new TextView(this);
        pill.setText(label);
        pill.setTextSize(13);
        pill.setTypeface(Typeface.DEFAULT_BOLD);
        pill.setTextColor(ok ? Color.parseColor("#8FE3A0")
                : Color.parseColor("#5CFFC4"));
        pill.setBackground(card(ok
                        ? Color.parseColor("#123524")
                        : Color.parseColor("#062018"),
                10, ok ? Color.parseColor("#1F4D33")
                        : Color.parseColor("#00A874")));
        pill.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(9);
        pill.setLayoutParams(lp);
        return pill;
    }

    /** Tool card: header row (>_ icon, Tool \u00b7 name, file
     *  name, copy button), divider, cropped code below.
     *  Code view tag "toolCode", body tag "toolBody", copy
     *  button tag "toolCopy" so the live-output card can be
     *  updated in place. */
    private LinearLayout buildToolCard(String header,
                                       String fileName,
                                       CharSequence codeText,
                                       String fullCopyText,
                                       boolean compact) {
        LinearLayout cardLayout = new LinearLayout(this);
        cardLayout.setOrientation(LinearLayout.VERTICAL);
        cardLayout.setBackground(card(
                Color.parseColor("#0A1F14"), 18,
                Color.parseColor("#1F4D33")));
        cardLayout.setPadding(dp(14), dp(10), dp(10), dp(12));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView prompt = new TextView(this);
        prompt.setText(">\\_");
        prompt.setTextColor(Color.parseColor("#8FE3A0"));
        prompt.setTypeface(Typeface.MONOSPACE,
                Typeface.BOLD);
        prompt.setTextSize(13);
        prompt.setGravity(Gravity.CENTER);
        prompt.setBackground(card(
                Color.parseColor("#123524"), 8,
                Color.parseColor("#1F4D33")));
        head.addView(prompt, new LinearLayout.LayoutParams(
                dp(34), dp(30)));
        TextView title = new TextView(this);
        android.text.SpannableStringBuilder titleText =
                new android.text.SpannableStringBuilder(header);
        int dotAt = header.indexOf('\u00b7');
        if (dotAt >= 0 && dotAt + 1 < header.length()) {
            titleText.setSpan(new android.text.style
                            .ForegroundColorSpan(
                            Color.parseColor("#8FE3A0")),
                    dotAt + 1, header.length(),
                    android.text.Spanned
                            .SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        title.setText(titleText);
        title.setTextColor(Color.WHITE);
        title.setTextSize(14.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(10), 0, dp(6), 0);
        head.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (fileName != null && !fileName.isEmpty()) {
            ImageView fileIcon = new ImageView(this);
            fileIcon.setImageBitmap(Icons.bitmap("file",
                    dp(16), Color.parseColor("#9AD8BE")));
            fileIcon.setScaleType(
                    ImageView.ScaleType.CENTER_INSIDE);
            head.addView(fileIcon,
                    new LinearLayout.LayoutParams(
                            dp(18), dp(18)));
            TextView file = new TextView(this);
            file.setText(fileName);
            file.setTextColor(Color.parseColor("#D4D4D8"));
            file.setTextSize(13);
            file.setSingleLine(true);
            file.setMaxWidth(dp(110));
            file.setEllipsize(
                    android.text.TextUtils.TruncateAt.END);
            file.setPadding(dp(4), 0, dp(2), 0);
            LinearLayout.LayoutParams fileLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            head.addView(file, fileLp);
        }
        ImageView copy = new ImageView(this);
        copy.setTag("toolCopy");
        copy.setImageBitmap(Icons.bitmap("copy", dp(19),
                Color.parseColor("#9AD8BE")));
        copy.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        copy.setPadding(dp(8), dp(8), dp(8), dp(8));
        copy.setContentDescription("Copy full tool text");
        copy.setClickable(true);
        final String copyText = fullCopyText == null
                ? "" : fullCopyText;
        copy.setOnClickListener(v -> copyToClipboard(
                "tool output", copyText,
                "Full tool text copied"));
        head.addView(copy, new LinearLayout.LayoutParams(
                dp(36), dp(36)));
        cardLayout.addView(head);
        View divider = new View(this);
        divider.setBackgroundColor(
                Color.parseColor("#1F4D33"));
        LinearLayout.LayoutParams divLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        Math.max(1, dp(1) / 2));
        divLp.topMargin = dp(9);
        divLp.bottomMargin = dp(9);
        divLp.rightMargin = dp(4);
        cardLayout.addView(divider, divLp);
        LinearLayout body = new LinearLayout(this);
        body.setTag("toolBody");
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, 0, dp(4), 0);
        TextView code = new TextView(this);
        code.setTag("toolCode");
        code.setText(codeText);
        code.setTextColor(Color.parseColor("#8FE3A0"));
        code.setTypeface(Typeface.MONOSPACE);
        code.setTextSize(chatFontSize() - 2);
        code.setLineSpacing(0, compact ? 1.15f : 1.3f);
        body.addView(code);
        cardLayout.addView(body);
        cardLayout.setOnLongClickListener(v -> {
            showBubbleMenu("tool", copyText);
            return true;
        });
        return cardLayout;
    }

    /** Full tool bubble as a card (command / MCP / result). */
    private View makeToolCard(String fullText, boolean compact) {
        String clean = cleanToolDisplay(fullText);
        String[] split = splitExitPill(clean);
        String bodyText = split[0];
        CharSequence shown = bodyText.trim().isEmpty()
                ? "(no output)" : compactToolText(bodyText);
        // File name in the header only for bash command
        // cards; output text invented bogus names ("0]").
        String fileName = clean.trim().startsWith("$")
                ? detectToolFile(clean) : null;
        LinearLayout cardLayout = buildToolCard(
                toolHeaderFor(clean),
                fileName, shown, clean,
                compact);
        if (split[1] != null) {
            LinearLayout body = (LinearLayout)
                    cardLayout.findViewWithTag("toolBody");
            body.addView(exitPill(split[1],
                    "1".equals(split[2])));
        }
        return cardLayout;
    }

    private void addBubble(String role, String text) {
        long ts = ("user".equals(role)
                || "assistant".equals(role))
                ? System.currentTimeMillis() : 0;
        addBubble(role, text, ts, null);
    }

    private void addBubble(String role, String text,
            long ts, String stats) {
        if ("error".equals(role)) {
            LogBuffer.log("agent", text);
        }
        final String fullText = text == null ? "" : text;
        runOnUiThread(() -> {
            maybeDateDivider(ts);
            if ("tool".equals(role)) {
                boolean compactDensity = "compact".equals(
                        prefs().getString("bubble_density",
                                "comfortable"));
                View cardView = makeToolCard(fullText,
                        compactDensity);
                LinearLayout.LayoutParams cardLp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams
                                        .MATCH_PARENT,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT);
                cardLp.topMargin = dp(compactDensity ? 4 : 6);
                cardLp.rightMargin = dp(24);
                cardView.setLayoutParams(cardLp);
                chatLayout.addView(cardView);
                if (ts > 0) {
                    TextView meta = metaView(
                            ChatMeta.formatTime(ts), false);
                    chatLayout.addView(meta);
                }
                refreshStatusUi();
                chatScroll.post(() -> chatScroll.fullScroll(
                        View.FOCUS_DOWN));
                return;
            }
            TextView t = new TextView(this);
            // Long tool/command/MCP bubbles are cropped for
            // display only; history/context keep the full text.
            if ("assistant".equals(role)
                    || "system".equals(role)) {
                t.setText(Markdown.render(fullText));
            } else {
                t.setText("tool".equals(role)
                        ? compactToolText(fullText) : fullText);
            }
            t.setTextSize(chatFontSize());
            t.setTextIsSelectable(false);
            t.setOnLongClickListener(v -> {
                showBubbleMenu(role, fullText);
                return true;
            });
            boolean compact = "compact".equals(
                    prefs().getString("bubble_density",
                            "comfortable"));
            t.setLineSpacing(0, compact ? 1.12f : 1.22f);
            t.setPadding(dp(compact ? 11 : 14),
                    dp(compact ? 5 : 8), dp(compact ? 11 : 14),
                    dp(compact ? 5 : 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(compact ? 4 : 6);
            if ("user".equals(role)) {
                // Neon Outline bubble: dark fill, accent
                // outline + glow (Appearance accent).
                t.setBackground(UiFx.neonBubble(this,
                        Theme.current(this), true));
                t.setTextColor(Color.WHITE);
                lp.gravity = Gravity.END;
                lp.leftMargin = dp(56);
            } else if ("tool".equals(role)) {
                t.setBackground(card(Color.parseColor("#0E2016"), 14,
                        Color.parseColor("#1F4D33")));
                t.setTextColor(Color.parseColor("#8FE3A0"));
                t.setTypeface(Typeface.MONOSPACE);
                t.setTextSize(chatFontSize() - 2);
                lp.rightMargin = dp(24);
            } else if ("error".equals(role)) {
                t.setBackground(card(Color.parseColor("#062018"), 16,
                        Color.parseColor("#00A874")));
                t.setTextColor(Color.parseColor("#FFE4CC"));
                // Full-width error card, never squeezed.
                lp.width = LinearLayout.LayoutParams.MATCH_PARENT;
                lp.rightMargin = dp(24);
            } else if ("system".equals(role)) {
                t.setBackground(card(Color.parseColor("#08241A"), 16,
                        Color.parseColor("#14664A")));
                t.setTextColor(Color.parseColor("#D4D4D8"));
                t.setTextSize(chatFontSize() - 1.5f);
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                lp.leftMargin = dp(20);
                lp.rightMargin = dp(20);
            } else {
                t.setBackground(UiFx.neonBubble(this,
                        Theme.current(this), false));
                t.setTextColor(Color.parseColor("#FFFFFF"));
                lp.rightMargin = dp(56);
            }
            // Wrapper: bubble (or long-answer scroll box)
            // plus time / stats line underneath.
            LinearLayout wrap = new LinearLayout(this);
            wrap.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams wrapLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            wrapLp.topMargin = lp.topMargin;
            wrapLp.leftMargin = lp.leftMargin;
            wrapLp.rightMargin = lp.rightMargin;
            wrapLp.gravity = lp.gravity;
            if (lp.width == LinearLayout.LayoutParams
                    .MATCH_PARENT) {
                wrapLp.width = LinearLayout.LayoutParams
                        .MATCH_PARENT;
            }
            wrap.setLayoutParams(wrapLp);
            boolean longAnswer = "assistant".equals(role)
                    && ChatMeta.isLongAnswer(fullText);
            if (longAnswer) {
                wrapLp.width = LinearLayout.LayoutParams
                        .MATCH_PARENT;
                LinearLayout headRow = new LinearLayout(this);
                headRow.setOrientation(
                        LinearLayout.HORIZONTAL);
                headRow.setGravity(Gravity.CENTER_VERTICAL);
                TextView headLabel = new TextView(this);
                headLabel.setText("Long answer");
                headLabel.setTextSize(12.5f);
                headLabel.setTextColor(
                        Color.parseColor("#9AD8BE"));
                headRow.addView(headLabel,
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT, 1f));
                Button expand = smallButton("Expand",
                        v -> showFullAnswer(fullText));
                headRow.addView(expand);
                wrap.addView(headRow);
                ScrollView box = new ScrollView(this);
                box.setBackground(UiFx.neonBubble(this,
                        Theme.current(this), false));
                box.setVerticalScrollBarEnabled(true);
                box.setScrollbarFadingEnabled(false);
                // Nested scroll: dragging inside the box
                // scrolls the box, not the chat behind it.
                box.setOnTouchListener((v, e) -> {
                    int a = e.getActionMasked();
                    if (a == android.view.MotionEvent
                            .ACTION_DOWN
                            || a == android.view.MotionEvent
                                    .ACTION_MOVE) {
                        v.getParent()
                                .requestDisallowInterceptTouchEvent(
                                        true);
                    } else if (a == android.view.MotionEvent
                            .ACTION_UP
                            || a == android.view.MotionEvent
                                    .ACTION_CANCEL) {
                        v.getParent()
                                .requestDisallowInterceptTouchEvent(
                                        false);
                    }
                    return false;
                });
                t.setBackground(null);
                box.addView(t, new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT));
                wrap.addView(box, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(340)));
            } else {
                t.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
                wrap.addView(t);
            }
            String metaText = stats != null
                    && !stats.isEmpty() ? stats
                    : ts > 0 ? ChatMeta.formatTime(ts) : "";
            if (!metaText.isEmpty()
                    || "assistant".equals(role)) {
                TextView meta = metaView(metaText,
                        "user".equals(role));
                wrap.addView(meta);
                if ("assistant".equals(role)) {
                    lastAssistantMeta = meta;
                }
            }
            chatLayout.addView(wrap);
            refreshStatusUi();
            chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
            if (!"tool".equals(role)
                    && fullText.endsWith("\u2026")
                    && fullText.length() < 40) {
                animateDots(t,
                        fullText.substring(0, fullText.length() - 1),
                        () -> busy);
            }
        });
    }

    private TextView metaView(String text, boolean end) {
        TextView meta = new TextView(this);
        meta.setText(text);
        meta.setTextSize(11f);
        meta.setSingleLine(true);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.setTextColor(Color.parseColor("#7FB89A"));
        meta.setPadding(dp(6), dp(2), dp(6), 0);
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = end ? Gravity.END : Gravity.START;
        meta.setLayoutParams(lp);
        return meta;
    }

    private void maybeDateDivider(long ts) {
        if (ts <= 0 || chatLayout == null) return;
        long day = ChatMeta.dayKey(ts);
        if (day == lastBubbleDay) return;
        lastBubbleDay = day;
        TextView div = new TextView(this);
        div.setText(ChatMeta.dayLabel(ts,
                System.currentTimeMillis()));
        div.setTextSize(12);
        div.setTextColor(Color.parseColor("#9AD8BE"));
        div.setGravity(Gravity.CENTER);
        div.setBackground(card(Color.parseColor("#08241A"),
                999, Color.parseColor("#14664A")));
        div.setPadding(dp(14), dp(4), dp(14), dp(4));
        LinearLayout.LayoutParams lp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(0);
        div.setLayoutParams(lp);
        chatLayout.addView(div);
    }

    /** Plain text for copy/share/speak: markdown markers
     *  removed, code kept raw inside. */
    private String plainForCopy(String role, String text) {
        if (text == null) return "";
        if ("user".equals(role) || "tool".equals(role)) {
            return text;
        }
        return Markdown.strip(text);
    }

    /** Long-press menu on any bubble/card: Copy, Select
     *  text, Share, Speak (user bubbles also Edit). */
    private void showBubbleMenu(String role, String text) {
        final String plain = plainForCopy(role, text);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(14));
        final AlertDialog[] holder = new AlertDialog[1];
        String[][] items = {
            {"Copy", "copy"}, {"Select text", "select"},
            {"Share", "share"}, {"Speak", "speak"}};
        java.util.List<String[]> all =
                new java.util.ArrayList<>(
                        java.util.Arrays.asList(items));
        if ("user".equals(role)) {
            all.add(new String[] {"Edit & resend", "edit"});
        }
        for (String[] item : all) {
            Button b = new Button(this);
            b.setText(item[0]);
            b.setAllCaps(false);
            b.setTextSize(15);
            b.setTextColor(Color.WHITE);
            UiFx.styleButton(b, false);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            dp(48));
            lp.topMargin = dp(8);
            b.setLayoutParams(lp);
            final String action = item[1];
            b.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if ("copy".equals(action)) {
                    copyToClipboard("Mdroid AI", plain,
                            "Copied");
                } else if ("select".equals(action)) {
                    showSelectableText(plain);
                } else if ("share".equals(action)) {
                    Intent intent = new Intent(
                            Intent.ACTION_SEND);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TEXT, plain);
                    startActivity(Intent.createChooser(
                            intent, "Share"));
                } else if ("speak".equals(action)) {
                    speakText(plain);
                } else if ("edit".equals(action)) {
                    showEditResend(text);
                }
            });
            box.addView(b);
        }
        holder[0] = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle("Message")
                .setView(box)
                .create();
        holder[0].show();
    }

    private void showSelectableText(String plain) {
        ScrollView scroll = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(plain);
        tv.setTextSize(15);
        tv.setTextColor(Color.WHITE);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(18), dp(14), dp(18), dp(14));
        scroll.addView(tv);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle("Select text")
                .setView(scroll)
                .setPositiveButton("Copy all", (d, w) ->
                        copyToClipboard("Mdroid AI", plain,
                                "Copied"))
                .setNegativeButton("Close", null)
                .show();
    }

    /** Expand a long answer to a full scrollable view. */
    private void showFullAnswer(String text) {
        ScrollView scroll = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(Markdown.render(text));
        tv.setTextSize(chatFontSize());
        tv.setTextColor(Color.WHITE);
        tv.setLineSpacing(0, 1.3f);
        tv.setPadding(dp(18), dp(14), dp(18), dp(14));
        tv.setOnLongClickListener(v -> {
            showBubbleMenu("assistant", text);
            return true;
        });
        scroll.addView(tv);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog",
                        "style", getPackageName()))
                .setTitle("Answer")
                .setView(scroll)
                .setPositiveButton("Copy", (d, w) ->
                        copyToClipboard("Mdroid AI",
                                plainForCopy("assistant", text),
                                "Copied"))
                .setNegativeButton("Close", null)
                .show();
    }

    /** Animated trailing dots: base. -> base.. -> base... -> base
     *  Cycles every 400ms while keepGoing is true (max ~10 minutes),
     *  then settles on base + ellipsis. */
    private void animateDots(TextView view, String base,
                             java.util.function.BooleanSupplier keepGoing) {
        final long start = System.currentTimeMillis();
        final int[] step = {0};
        Runnable tick = new Runnable() {
            @Override public void run() {
                if (view.getParent() == null) return;
                boolean go = keepGoing.getAsBoolean()
                        && System.currentTimeMillis() - start < 600000;
                if (!go) {
                    // Settle only if the bubble still shows the animated
                    // label. The running-output bubble reuses this view
                    // for real command output; overwriting it here left
                    // a stuck "running…" over the finished output.
                    String cur = view.getText() == null
                            ? "" : view.getText().toString();
                    if (cur.equals(base) || cur.equals(base + ".")
                            || cur.equals(base + "..")
                            || cur.equals(base + "...")
                            || cur.equals(base + "\u2026")) {
                        view.setText(base + "\u2026");
                    }
                    return;
                }
                step[0] = (step[0] + 1) % 4;
                StringBuilder dots = new StringBuilder();
                for (int i = 0; i < step[0]; i++) dots.append('.');
                String cur = view.getText() == null
                        ? "" : view.getText().toString();
                if (cur.equals(base) || cur.equals(base + ".")
                        || cur.equals(base + "..")
                        || cur.equals(base + "...")
                        || cur.equals(base + "\u2026")) {
                    view.setText(base + dots);
                } else {
                    // Real output is showing (running command): keep the
                    // dots alive as a suffix line instead of replacing
                    // the output. The final output replaces it cleanly.
                    String body = cur;
                    for (String suffix : new String[] {
                            "\n" + base, "\n" + base + ".",
                            "\n" + base + "..", "\n" + base + "...",
                            "\n" + base + "\u2026" }) {
                        if (body.endsWith(suffix)) {
                            body = body.substring(
                                    0, body.length() - suffix.length());
                            break;
                        }
                    }
                    view.setText(body + "\n" + base + dots);
                }
                uiHandler.postDelayed(this, 400);
            }
        };
        uiHandler.postDelayed(tick, 400);
    }

    /** Single live status row: the progress row above the
     *  composer (Matrix node pulse + wave + status text).
     *  v0.6: no second Thinking bubble in the chat - after
     *  two approvals two rows showed at once. Exactly one
     *  Thinking/Running row at a time, shell and agent. */
    private View showThinking() {
        runOnUiThread(this::refreshStatusUi);
        return null;
    }

    private void hideThinking(View t) {
        if (t != null) {
            runOnUiThread(() -> chatLayout.removeView(t));
        }
        runOnUiThread(this::refreshStatusUi);
    }

    // ---- Settings (full-screen sub-app) ----

    private void showSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    // ---- Chat + agent loop ----


    private boolean isImageFile(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".png") || n.endsWith(".jpg")
                || n.endsWith(".jpeg") || n.endsWith(".gif")
                || n.endsWith(".webp") || n.endsWith(".bmp");
    }

    private boolean isVideoFile(String name) {
        String n = name.toLowerCase();
        return n.endsWith(".mp4") || n.endsWith(".webm")
                || n.endsWith(".mov") || n.endsWith(".mkv")
                || n.endsWith(".3gp");
    }

    /** Show images/videos the agent created in /root/output/ during
     *  this turn, plus any media path it mentioned in its reply. */
    private void showNewOutputMedia() {
        File dir = new File(RootfsInstaller.rootfsDir(this), "root/output");
        File[] files = dir.listFiles();
        if (files == null) return;
        java.util.Arrays.sort(files,
                (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File f : files) {
            if (!f.isFile()) continue;
            if (f.lastModified() < loopStartMs - 2000) continue;
            showMediaFile(f);
        }
    }

    /** Tappable Open Local Web card when an answer
     *  mentions a localhost URL. */
    private void showLocalWebButton(String content) {
        String url = LocalWebUrl.extract(content);
        if (url == null) return;
        runOnUiThread(() -> {
            android.widget.Button b =
                    new android.widget.Button(this);
            b.setText("Open Local Web");
            b.setAllCaps(false);
            b.setTextColor(Color.WHITE);
            UiFx.styleButton(b, false);
            b.setOnClickListener(v -> {
                Intent intent = new Intent(this,
                        LocalWebActivity.class);
                intent.putExtra("url", url);
                startActivity(intent);
            });
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT);
            lp.topMargin = dp(6);
            b.setLayoutParams(lp);
            chatLayout.addView(b);
            chatScroll.post(() -> chatScroll.fullScroll(
                    View.FOCUS_DOWN));
        });
    }

    private void showMentionedMedia(String content) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "(/root/[^\\s'\"\\)\\]]+\\.(?:png|jpg|jpeg|gif|webp|bmp"
                + "|mp4|webm|mov|mkv|3gp|pdf|txt|md|csv|json|html|htm"
                + "|zip|tar|gz|mp3|wav|ogg|m4a|docx|xlsx|pptx|odt))",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(content);
        while (m.find()) {
            String guest = m.group(1);
            File f = new File(RootfsInstaller.rootfsDir(this),
                    guest.substring(1));
            if (f.isFile()) showMediaFile(f);
        }
    }

    private void showMediaFile(File file) {
        String key = file.getAbsolutePath() + "@" + file.lastModified();
        synchronized (shownMedia) {
            if (shownMedia.contains(key)) return;
            shownMedia.add(key);
        }
        boolean video = isVideoFile(file.getName());
        Bitmap thumb = null;
        if (video) {
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            try {
                r.setDataSource(file.getAbsolutePath());
                thumb = r.getFrameAtTime(0,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            } catch (Exception ignored) {
            } finally {
                try { r.release(); } catch (Exception ignored) { }
            }
        } else {
            thumb = decodeScaled(file, 1024);
        }
        final Bitmap shown = thumb;
        runOnUiThread(() -> {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(card(Color.parseColor("#08241A"), 18,
                    Color.parseColor("#14664A")));
            card.setPadding(dp(10), dp(10), dp(10), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            card.setLayoutParams(lp);
            if (shown != null) {
                ImageView img = new ImageView(this);
                img.setImageBitmap(shown);
                img.setAdjustViewBounds(true);
                img.setMaxWidth(dp(300));
                img.setMaxHeight(dp(300));
                card.addView(img);
            }
            TextView label = new TextView(this);
            boolean image = isImageFile(file.getName());
            label.setText((video ? "Video: " : image ? "Image: " : "File: ")
                    + file.getName() + "  (" + humanSize(file.length())
                    + ", tap for options)");
            label.setTextColor(Color.WHITE);
            label.setTextSize(13);
            label.setPadding(0, dp(6), 0, 0);
            card.addView(label);
            card.setOnClickListener(v -> showFileOptions(file));
            chatLayout.addView(card);
            chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
        });
    }


    private String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB",
                bytes / 1048576.0);
    }

    // ---- Live workspace viewer (Files button) ----

    private File rootHome() {
        return new File(RootfsInstaller.rootfsDir(this), "root");
    }

    /** True only for /root itself or a real path inside it, so a
     *  symlink the agent creates cannot lead Browse outside /root. */
    private boolean isInsideRootHome(File file) {
        try {
            String home = rootHome().getCanonicalPath();
            String path = file.getCanonicalPath();
            return path.equals(home)
                    || path.startsWith(home + File.separator);
        } catch (Exception e) {
            return false;
        }
    }

    private String guestPath(File file) {
        String home = rootHome().getAbsolutePath();
        String path = file.getAbsolutePath();
        if (path.equals(home)) return "/root";
        if (path.startsWith(home + File.separator)) {
            return "/root/" + path.substring(home.length() + 1)
                    .replace(File.separatorChar, '/');
        }
        return path;
    }

    private String modifiedAgo(long when) {
        long secs = Math.max(0,
                (System.currentTimeMillis() - when) / 1000);
        if (secs < 5) return "just now";
        if (secs < 60) return secs + "s ago";
        if (secs < 3600) return (secs / 60) + "m ago";
        if (secs < 86400) return (secs / 3600) + "h ago";
        return (secs / 86400) + "d ago";
    }

    private String fileIcon(File file) {
        if (file.isDirectory()) return "\uD83D\uDCC1 ";
        String n = file.getName().toLowerCase();
        if (isImageFile(n)) return "\uD83D\uDDBC ";
        if (isVideoFile(n)) return "\uD83C\uDFAC ";
        if (n.endsWith(".py") || n.endsWith(".js") || n.endsWith(".ts")
                || n.endsWith(".java") || n.endsWith(".c")
                || n.endsWith(".cpp") || n.endsWith(".sh")
                || n.endsWith(".html") || n.endsWith(".css")
                || n.endsWith(".json") || n.endsWith(".php")
                || n.endsWith(".rb") || n.endsWith(".go")
                || n.endsWith(".rs")) {
            return "\uD83D\uDCBB ";
        }
        if (n.endsWith(".mp3") || n.endsWith(".wav") || n.endsWith(".ogg")
                || n.endsWith(".m4a")) {
            return "\uD83C\uDFB5 ";
        }
        return "\uD83D\uDCC4 ";
    }

    /** Collect recently changed files under /root, skipping package
     *  caches and dependency folders that would flood the list. */
    private void collectRecent(File dir, String rootCanon,
                               List<File> out, int depth) {
        if (depth > 7 || out.size() > 3000) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String name = f.getName();
            if (f.isDirectory()) {
                if (name.equals(".npm") || name.equals(".cache")
                        || name.equals(".git")
                        || name.equals("node_modules")
                        || name.equals("__pycache__")
                        || name.equals(".venv") || name.equals("venv")
                        || name.equals(".local")) {
                    continue;
                }
                try {
                    String canon = f.getCanonicalPath();
                    if (!canon.equals(rootCanon) && !canon.startsWith(
                            rootCanon + File.separator)) {
                        continue; // symlink pointing outside /root
                    }
                } catch (Exception ignored) {
                    continue;
                }
                collectRecent(f, rootCanon, out, depth + 1);
            } else if (f.isFile()) {
                out.add(f);
            }
        }
    }

    /** Files button: watch what the agent is working on, live.
     *  Recent = newest changed files anywhere in /root; Browse =
     *  walk the folders. The list refreshes itself every 1.5s while
     *  open, and tapping a file opens a live preview of it. */
    private void showCreateInWorkspace(boolean folder,
            File home, int[] mode, File[] currentDir,
            String[] lastSignature, Runnable[] refreshHolder) {
        File target = mode[0] == 1 ? currentDir[0] : home;
        String guest = "/root" + (target.equals(home) ? ""
                : target.getAbsolutePath().substring(
                        home.getAbsolutePath().length()));
        EditText nameField = new EditText(this);
        nameField.setHint(folder ? "folder-name"
                : "file-name.txt");
        nameField.setTextColor(Color.WHITE);
        nameField.setHintTextColor(
                Color.parseColor("#9AD8BE"));
        nameField.setSingleLine(true);
        nameField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView where = new TextView(this);
        where.setText("Create in " + guest + "/");
        where.setTextColor(Color.parseColor("#9AD8BE"));
        where.setTextSize(13);
        box.addView(where);
        box.addView(nameField);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(folder ? "New folder"
                        : "New file")
                .setView(box)
                .setPositiveButton("Create", (d, w) -> {
                    String name = nameField.getText()
                            .toString().trim();
                    if (name.isEmpty() || name.contains("/")
                            || name.equals(".")
                            || name.equals("..")) {
                        Toast.makeText(this,
                                "Enter a valid name (no /)",
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    try {
                        File out = new File(target, name);
                        if (out.exists()) {
                            Toast.makeText(this,
                                    "Already exists: " + name,
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        boolean ok = folder ? out.mkdirs()
                                : out.createNewFile();
                        if (!ok) {
                            throw new java.io.IOException(
                                    "could not create");
                        }
                        Toast.makeText(this, "✓ Created "
                                + guest + "/" + name
                                + (folder ? "/" : ""),
                                Toast.LENGTH_LONG).show();
                        mode[0] = 1;
                        currentDir[0] = target;
                        lastSignature[0] = "";
                        if (refreshHolder[0] != null) {
                            refreshHolder[0].run();
                        }
                    } catch (Exception e) {
                        Toast.makeText(this, "✗ "
                                + e.getMessage(),
                                Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showWorkspace() {
        final File home = rootHome();
        if (!home.isDirectory()) {
            Toast.makeText(this, "Ubuntu is not installed yet. Open the "
                    + "Terminal once first.", Toast.LENGTH_LONG)
                    .show();
            return;
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.parseColor("#03130C"));
        layout.setPadding(dp(14), dp(12), dp(14), dp(12));

        final TextView status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(14);
        layout.addView(status);

        final TextView hint = new TextView(this);
        hint.setText("This list refreshes itself while the agent works. "
                + "Tap a script, image or video to watch it live.");
        hint.setTextColor(Color.parseColor("#9AD8BE"));
        hint.setTextSize(12);
        hint.setPadding(0, dp(4), 0, dp(8));
        layout.addView(hint);

        // 0 = recent, 1 = browse, 2 = format folders,
        // 3 = one format folder's files. Format folders first,
        // as the user asked: files grouped by format.
        final int[] mode = {2};
        final String[] selectedCategory = {""};
        final File[] currentDir = {home};
        final String[] lastSignature = {""};
        final AlertDialog[] dialogHolder = new AlertDialog[1];
        final Runnable[] refreshHolder = new Runnable[1];

        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        final Button formatBtn = smallButton("By format", v -> {
            mode[0] = 2;
            lastSignature[0] = "";
            if (refreshHolder[0] != null) refreshHolder[0].run();
        });
        final Button recentBtn = smallButton("Recent", v -> {
            mode[0] = 0;
            lastSignature[0] = "";
            if (refreshHolder[0] != null) refreshHolder[0].run();
        });
        final Button browseBtn = smallButton("Browse /root", v -> {
            mode[0] = 1;
            currentDir[0] = home;
            lastSignature[0] = "";
            if (refreshHolder[0] != null) refreshHolder[0].run();
        });
        modeRow.addView(formatBtn);
        modeRow.addView(recentBtn);
        modeRow.addView(browseBtn);
        layout.addView(modeRow);

        LinearLayout createRow = new LinearLayout(this);
        createRow.setOrientation(LinearLayout.HORIZONTAL);
        createRow.setPadding(0, dp(6), 0, 0);
        createRow.addView(smallButton("New folder", v ->
                showCreateInWorkspace(true, home, mode,
                        currentDir, lastSignature,
                        refreshHolder)));
        createRow.addView(smallButton("New file", v ->
                showCreateInWorkspace(false, home, mode,
                        currentDir, lastSignature,
                        refreshHolder)));
        layout.addView(createRow);

        final TextView pathLabel = new TextView(this);
        pathLabel.setTextColor(Color.parseColor("#E4E4E7"));
        pathLabel.setTypeface(Typeface.MONOSPACE);
        pathLabel.setTextSize(13);
        pathLabel.setPadding(0, dp(8), 0, dp(4));
        layout.addView(pathLabel);

        final ScrollView listScroll = new ScrollView(this);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        listScroll.addView(list);
        layout.addView(listScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(430)));

        refreshHolder[0] = new Runnable() {
            @Override public void run() {
                AlertDialog dialog = dialogHolder[0];
                if (dialog != null && !dialog.isShowing()) return;
                status.setText((busy ? "\u25CF Agent working: "
                        : "\u25CB Agent idle")
                        + (busy ? currentActivity : ""));
                UiFx.styleButton(formatBtn, mode[0] >= 2);
                UiFx.styleButton(recentBtn, mode[0] == 0);
                UiFx.styleButton(browseBtn, mode[0] == 1);
                pathLabel.setText(mode[0] == 0
                        ? "Newest files in /root first"
                        : mode[0] == 1 ? guestPath(currentDir[0])
                        : mode[0] == 2
                        ? "Folders by file format"
                        : selectedCategory[0] + " folder");

                final List<File> entries = new ArrayList<>();
                if (mode[0] != 1) {
                    String rootCanon;
                    try {
                        rootCanon = home.getCanonicalPath();
                    } catch (Exception e) {
                        rootCanon = home.getAbsolutePath();
                    }
                    collectRecent(home, rootCanon, entries, 0);
                    java.util.Collections.sort(entries, (a, b) ->
                            Long.compare(b.lastModified(),
                                    a.lastModified()));
                    int cap = mode[0] == 0 ? 80 : 1000;
                    while (entries.size() > cap) {
                        entries.remove(entries.size() - 1);
                    }
                } else {
                    File[] files = currentDir[0].listFiles();
                    if (files != null) {
                        java.util.Arrays.sort(files, (a, b) -> {
                            if (a.isDirectory() != b.isDirectory()) {
                                return a.isDirectory() ? -1 : 1;
                            }
                            return a.getName().compareToIgnoreCase(
                                    b.getName());
                        });
                        java.util.Collections.addAll(entries, files);
                    }
                }

                StringBuilder sig = new StringBuilder();
                sig.append(mode[0]).append('|')
                        .append(selectedCategory[0]).append('|')
                        .append(currentDir[0].getAbsolutePath())
                        .append('|')
                        .append(System.currentTimeMillis() / 10000);
                for (File e : entries) {
                    sig.append('|').append(e.getAbsolutePath())
                            .append('@').append(e.lastModified())
                            .append(':').append(e.length());
                }
                if (!sig.toString().equals(lastSignature[0])) {
                    lastSignature[0] = sig.toString();
                    final int scrollY = listScroll.getScrollY();
                    list.removeAllViews();
                    if (mode[0] == 3) {
                        TextView up = workspaceRow(
                                "📁 .. (all format folders)", "");
                        up.setOnClickListener(v -> {
                            mode[0] = 2;
                            lastSignature[0] = "";
                            refreshHolder[0].run();
                        });
                        list.addView(up);
                    }
                    if (mode[0] == 1
                            && !currentDir[0].equals(home)) {
                        TextView up = workspaceRow(
                                "\uD83D\uDCC1 .. (up one folder)", "");
                        up.setOnClickListener(v -> {
                            File parent = currentDir[0].getParentFile();
                            if (parent != null) currentDir[0] = parent;
                            lastSignature[0] = "";
                            refreshHolder[0].run();
                        });
                        list.addView(up);
                    }
                    if (entries.isEmpty()) {
                        TextView empty = workspaceRow(
                                "Nothing here yet.", "");
                        list.addView(empty);
                    }
                    if (mode[0] == 2) {
                        String[][] categories = {
                            {"🎬", "Videos"}, {"🖼", "Images"},
                            {"💻", "Code & scripts"},
                            {"📄", "Documents"}, {"🎵", "Audio"},
                            {"📦", "Archives"}, {"📁", "Other files"}
                        };
                        for (String[] cat : categories) {
                            int count = 0;
                            long total = 0;
                            long newest = 0;
                            for (File e : entries) {
                                if (fileCategory(e).equals(cat[1])) {
                                    count++;
                                    total += e.length();
                                    newest = Math.max(newest,
                                            e.lastModified());
                                }
                            }
                            if (count == 0) continue;
                            final String categoryName = cat[1];
                            TextView folder = workspaceRow(
                                    cat[0] + " " + cat[1] + "  ("
                                            + count + ")",
                                    humanSize(total)
                                            + "  ·  newest "
                                            + modifiedAgo(newest)
                                            + "  ·  tap to open");
                            folder.setOnClickListener(v -> {
                                selectedCategory[0] = categoryName;
                                mode[0] = 3;
                                lastSignature[0] = "";
                                refreshHolder[0].run();
                            });
                            list.addView(folder);
                        }
                    }
                    int shown = 0;
                    for (final File entry : entries) {
                        if (mode[0] == 2) break;
                        if (mode[0] == 3 && !fileCategory(entry)
                                .equals(selectedCategory[0])) {
                            continue;
                        }
                        if (++shown > 200) break;
                        boolean live = System.currentTimeMillis()
                                - entry.lastModified() < 15000;
                        String title = fileIcon(entry) + (mode[0] != 1
                                ? guestPath(entry) : entry.getName()
                                + (entry.isDirectory() ? "/" : ""));
                        String detail = entry.isDirectory()
                                ? "folder"
                                : humanSize(entry.length()) + "  \u00B7  "
                                + modifiedAgo(entry.lastModified())
                                + (live ? "  \u00B7  \u25CF LIVE" : "");
                        TextView row = workspaceRow(title, detail);
                        if (live && !entry.isDirectory()) {
                            row.setTextColor(
                                    Color.parseColor("#A6E22E"));
                        }
                        row.setOnClickListener(v -> {
                            if (entry.isDirectory()) {
                                if (!isInsideRootHome(entry)) {
                                    Toast.makeText(AiAgentActivity.this,
                                            "That link points outside "
                                            + "/root, so Browse will "
                                            + "not follow it.",
                                            Toast.LENGTH_LONG).show();
                                    return;
                                }
                                mode[0] = 1;
                                currentDir[0] = entry;
                                lastSignature[0] = "";
                                refreshHolder[0].run();
                            } else {
                                showLiveFilePreview(entry);
                            }
                        });
                        list.addView(row);
                    }
                    listScroll.post(() -> listScroll.scrollTo(0, scrollY));
                }
                // Cancel any pending run first: taps call run()
                // directly, and without this each tap would add
                // another 1.5s refresh loop scanning /root.
                uiHandler.removeCallbacks(this);
                uiHandler.postDelayed(this, 1500);
            }
        };

        AlertDialog dialog = new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Agent workspace")
                .setView(layout)
                .setPositiveButton("Close", null)
                .create();
        dialogHolder[0] = dialog;
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        refreshHolder[0].run();
    }

    private String fileCategory(File file) {
        String n = file.getName().toLowerCase();
        int dot = n.lastIndexOf('.');
        String ext = dot >= 0 ? n.substring(dot + 1) : "";
        switch (ext) {
            case "mp4": case "mov": case "webm": case "mkv":
            case "avi": case "3gp": case "m4v":
                return "Videos";
            case "png": case "jpg": case "jpeg": case "gif":
            case "webp": case "bmp": case "svg": case "ico":
                return "Images";
            case "py": case "js": case "mjs": case "ts": case "tsx":
            case "jsx": case "java": case "kt": case "c": case "h":
            case "cpp": case "hpp": case "sh": case "bash":
            case "html": case "htm": case "css": case "json":
            case "xml": case "yml": case "yaml": case "toml":
            case "rs": case "go": case "rb": case "php":
                return "Code & scripts";
            case "pdf": case "doc": case "docx": case "txt":
            case "md": case "csv": case "xls": case "xlsx":
            case "ppt": case "pptx": case "odt": case "rtf":
                return "Documents";
            case "mp3": case "wav": case "m4a": case "ogg":
            case "flac": case "aac": case "opus":
                return "Audio";
            case "zip": case "tar": case "gz": case "xz":
            case "bz2": case "7z": case "rar": case "deb":
            case "apk":
                return "Archives";
            default:
                return "Other files";
        }
    }

    private TextView workspaceRow(String title, String detail) {
        TextView row = new TextView(this);
        row.setText(detail.isEmpty() ? title : title + "\n" + detail);
        row.setTextColor(Color.WHITE);
        row.setTextSize(14);
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        row.setBackground(card(Color.parseColor("#08241A"), 12, Color.parseColor("#14664A")));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        row.setLayoutParams(lp);
        return row;
    }

    private boolean looksLikeText(File file) {
        String n = file.getName().toLowerCase();
        String[] exts = {".py", ".js", ".ts", ".java", ".c", ".h",
                ".cpp", ".sh", ".bash", ".html", ".htm", ".css",
                ".json", ".md", ".txt", ".log", ".csv", ".xml",
                ".yml", ".yaml", ".toml", ".ini", ".cfg", ".php",
                ".rb", ".go", ".rs", ".sql", ".env", ".gitignore"};
        for (String ext : exts) {
            if (n.endsWith(ext)) return true;
        }
        if (n.equals("dockerfile") || n.equals("makefile")
                || n.equals(".mcp-servers.txt")) {
            return true;
        }
        if (file.length() > 1024 * 1024) return false;
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[4096];
            int read = in.read(buf);
            if (read <= 0) return true;
            for (int i = 0; i < read; i++) {
                if (buf[i] == 0) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String readTextPreview(File file) {
        final int limit = 256 * 1024;
        try (java.io.RandomAccessFile raf =
                     new java.io.RandomAccessFile(file, "r")) {
            long len = raf.length();
            long start = Math.max(0, len - limit);
            raf.seek(start);
            byte[] buf = new byte[(int) (len - start)];
            raf.readFully(buf);
            String text = new String(buf, StandardCharsets.UTF_8);
            if (start > 0) {
                text = "[showing the last 256 KB of "
                        + humanSize(len) + "]\n" + text;
            }
            return text.isEmpty() ? "(empty file)" : text;
        } catch (Exception e) {
            return "Could not read file: " + e.getMessage();
        }
    }

    /** Live preview of one file: code/text updates as the agent
     *  writes it (following the end, unless you scroll up), images
     *  reload when they change, videos get a thumbnail + Play. */
    private void showLiveFilePreview(final File file) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.parseColor("#03130C"));
        layout.setPadding(dp(14), dp(12), dp(14), dp(12));

        final TextView header = new TextView(this);
        header.setTextColor(Color.WHITE);
        header.setTextSize(13);
        header.setTypeface(Typeface.MONOSPACE);
        layout.addView(header);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, dp(8));
        String openLabel = isVideoFile(file.getName()) ? "Play"
                : isImageFile(file.getName()) ? "Enlarge" : "Open";
        actions.addView(smallButton(openLabel, v -> {
            if (isVideoFile(file.getName())) playVideo(file);
            else if (isImageFile(file.getName())) enlargeImage(file);
            else openFileExternal(file);
        }));
        actions.addView(smallButton("Share", v -> shareFile(file)));
        actions.addView(smallButton("Save", v -> saveFileToPhone(file)));
        layout.addView(actions);

        final boolean image = isImageFile(file.getName());
        final boolean video = isVideoFile(file.getName());
        final boolean text = !image && !video && looksLikeText(file);

        final ImageView imageView = new ImageView(this);
        imageView.setAdjustViewBounds(true);
        imageView.setMaxHeight(dp(460));
        final ScrollView textScroll = new ScrollView(this);
        final TextView textView = new TextView(this);
        textView.setTextColor(Color.parseColor("#E8F5D6"));
        textView.setTypeface(Typeface.MONOSPACE);
        textView.setTextSize(12);
        textView.setTextIsSelectable(true);
        textView.setHorizontallyScrolling(true);
        textView.setPadding(dp(10), dp(10), dp(10), dp(10));
        textView.setBackground(rounded(Color.parseColor("#1E1E1E"), 10));
        textScroll.addView(textView);
        final TextView info = new TextView(this);
        info.setTextColor(Color.WHITE);
        info.setTextSize(14);

        if (image || video) {
            ScrollView imgScroll = new ScrollView(this);
            imgScroll.addView(imageView);
            layout.addView(imgScroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(460)));
        } else if (text) {
            layout.addView(textScroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(460)));
        } else {
            info.setText("Binary file. Use Open, Share or Save above.");
            layout.addView(info);
        }

        final long[] lastStamp = {-1, -1};
        final boolean[] firstLoad = {true};
        final AlertDialog[] dialogHolder = new AlertDialog[1];
        Runnable refresh = new Runnable() {
            @Override public void run() {
                AlertDialog dialog = dialogHolder[0];
                if (dialog != null && !dialog.isShowing()) return;
                long stamp = file.lastModified();
                long size = file.length();
                boolean live = System.currentTimeMillis() - stamp < 4000;
                header.setText(guestPath(file) + "\n"
                        + humanSize(size) + "  \u00B7  changed "
                        + modifiedAgo(stamp)
                        + (live ? "  \u00B7  \u25CF LIVE"
                                : busy ? "  \u00B7  agent working\u2026"
                                : ""));
                header.setTextColor(live
                        ? Color.parseColor("#A6E22E") : Color.WHITE);
                if (stamp != lastStamp[0] || size != lastStamp[1]) {
                    lastStamp[0] = stamp;
                    lastStamp[1] = size;
                    if (text) {
                        int y = textScroll.getScrollY();
                        int childH = textView.getHeight();
                        boolean follow = firstLoad[0]
                                || y + textScroll.getHeight()
                                >= childH - dp(60);
                        textView.setText(readTextPreview(file));
                        textScroll.post(() -> {
                            if (follow) {
                                textScroll.fullScroll(
                                        View.FOCUS_DOWN);
                            } else {
                                textScroll.scrollTo(0, y);
                            }
                        });
                    } else if (image) {
                        Bitmap bmp = decodeScaled(file, 1600);
                        if (bmp != null) imageView.setImageBitmap(bmp);
                    } else if (video) {
                        MediaMetadataRetriever r =
                                new MediaMetadataRetriever();
                        try {
                            r.setDataSource(file.getAbsolutePath());
                            Bitmap frame = r.getFrameAtTime(0,
                                    MediaMetadataRetriever
                                            .OPTION_CLOSEST_SYNC);
                            if (frame != null) {
                                imageView.setImageBitmap(frame);
                            }
                        } catch (Exception ignored) {
                        } finally {
                            try { r.release(); }
                            catch (Exception ignored) { }
                        }
                    }
                    firstLoad[0] = false;
                }
                uiHandler.removeCallbacks(this);
                uiHandler.postDelayed(this, 1200);
            }
        };

        AlertDialog dialog = new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(file.getName())
                .setView(layout)
                .setPositiveButton("Close", null)
                .create();
        dialogHolder[0] = dialog;
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        refresh.run();
    }

    /** Tap on an agent-made file: view/play, share, or save to phone. */
    private void showFileOptions(File file) {
        boolean video = isVideoFile(file.getName());
        boolean image = isImageFile(file.getName());
        String[] options = {
                video ? "Play video" : image ? "View image" : "Open file",
                "Share to another app",
                "Save to phone (Downloads)"};
        new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(file.getName())
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        if (video) playVideo(file);
                        else if (image) enlargeImage(file);
                        else openFileExternal(file);
                    } else if (which == 1) {
                        shareFile(file);
                    } else {
                        saveFileToPhone(file);
                    }
                })
                .show();
    }

    private void openFileExternal(File file) {
        Uri uri = OutputFileProvider.uriFor(this, file);
        if (uri == null) {
            Toast.makeText(this, "Cannot open this file",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, OutputFileProvider.mimeOf(file.getName()));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(intent, "Open with"));
        } catch (Exception e) {
            Toast.makeText(this, "No app can open this file type",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void shareFile(File file) {
        Uri uri = OutputFileProvider.uriFor(this, file);
        if (uri == null) {
            Toast.makeText(this, "Cannot share this file",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(OutputFileProvider.mimeOf(file.getName()));
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(intent,
                    "Share " + file.getName()));
        } catch (Exception e) {
            Toast.makeText(this, "Sharing failed: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Copy an agent-made file into the phone's Downloads folder. */
    private void saveFileToPhone(File file) {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this,
                    "Use Share on this Android version to save the file",
                    Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            String message;
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, file.getName());
                values.put(MediaStore.Downloads.MIME_TYPE,
                        OutputFileProvider.mimeOf(file.getName()));
                values.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS);
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new Exception("insert failed");
                try (InputStream in = new FileInputStream(file);
                     OutputStream out = getContentResolver()
                             .openOutputStream(uri)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                values.clear();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                getContentResolver().update(uri, values, null, null);
                message = "Saved to Downloads: " + file.getName();
            } catch (Exception e) {
                message = "Save failed: " + e.getMessage();
            }
            final String shown = message;
            runOnUiThread(() -> Toast.makeText(this, shown,
                    Toast.LENGTH_LONG).show());
        }).start();
    }

    private void enlargeImage(File file) {
        Bitmap bmp = decodeScaled(file, 2048);
        if (bmp == null) return;
        ImageView img = new ImageView(this);
        img.setImageBitmap(bmp);
        img.setAdjustViewBounds(true);
        new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(file.getName())
                .setView(img)
                .setPositiveButton("Close", null)
                .show();
    }

    private void playVideo(File file) {
        VideoView video = new VideoView(this);
        video.setVideoPath(file.getAbsolutePath());
        MediaController controls = new MediaController(this);
        controls.setAnchorView(video);
        video.setMediaController(controls);
        AlertDialog dialog = new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle(file.getName())
                .setView(video)
                .setPositiveButton("Close", (d, w) -> video.stopPlayback())
                .create();
        dialog.setOnShowListener(d -> {
            video.requestFocus();
            video.start();
        });
        dialog.show();
    }

    private JSONObject imagePart(String dataUrl) throws Exception {
        return new JSONObject().put("type", "image_url")
                .put("image_url", new JSONObject().put("url", dataUrl));
    }

    /** Replace base64 image parts in history with a text note so later
     *  requests stay small; the file itself remains in /root/uploads. */
    private void stripHistoryImages() {
        try {
            if (pendingUserHistoryIndex < 0
                    || pendingUserHistoryIndex >= history.length()) return;
            JSONObject msg = history.getJSONObject(pendingUserHistoryIndex);
            Object content = msg.opt("content");
            if (content instanceof JSONArray) {
                JSONArray parts = (JSONArray) content;
                StringBuilder text = new StringBuilder();
                for (int i = 0; i < parts.length(); i++) {
                    JSONObject part = parts.getJSONObject(i);
                    if ("text".equals(part.optString("type"))) {
                        text.append(part.optString("text", ""));
                    }
                }
                text.append("\n[image(s) were attached and shown to you; "
                        + "files are in /root/uploads/]");
                msg.put("content", text.toString());
            }
        } catch (Exception ignored) { }
        pendingUserHistoryIndex = -1;
    }

    private android.media.MediaRecorder voiceRecorder;
    private java.io.File voiceFile;
    private AlertDialog voiceDialog;
    private TextView voiceTimer;
    private long voiceStartedMs;

    private void startVoiceInput() {
        if (LocalVoice.isPhoneMode(this)) {
            startPhoneSpeechInput();
            return;
        }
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
        LocalVoice.recordAndTranscribe(this,
                Theme.current(this),
                new LocalVoice.TranscriptCallback() {
                    @Override
                    public void onTranscript(String text) {
                        String current = input.getText()
                                .toString();
                        String joined = current.trim()
                                .isEmpty() ? text
                                : current.trim() + " " + text;
                        input.setText(joined);
                        input.setSelection(joined.length());
                        input.requestFocus();
                        if (prefs().getBoolean(
                                "voice_auto_send", false)
                                && !busy) {
                            sendMessage();
                        }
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

    private void startPhoneSpeechInput() {
        Intent intent = new Intent(
                android.speech.RecognizerIntent
                        .ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(android.speech.RecognizerIntent
                .EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent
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
                startActivityForResult(intent, 43);
                return;
            } catch (Exception ignored) { }
        }
        addBubble("system", "Voice input: Phone speech is "
                + "not available on this phone. Choose Local "
                + "model or Provider API in Settings, "
                + "Speech-to-Text.");
    }

    private void startRecognizerInput() {
        // Provider mode fallback: phone recognizer if present.
        Intent intent = new Intent(
                android.speech.RecognizerIntent
                        .ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(android.speech.RecognizerIntent
                .EXTRA_LANGUAGE_MODEL,
                android.speech.RecognizerIntent
                        .LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(android.speech.RecognizerIntent
                .EXTRA_PROMPT, "Speak to your agent");
        if (intent.resolveActivity(getPackageManager()) != null) {
            try {
                startActivityForResult(intent, 43);
                return;
            } catch (Exception ignored) { }
        }
        // No recognizer on this phone: record in-app instead, then
        // transcribe with the user's own provider.
        if (checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO)
                != android.content.pm.PackageManager
                        .PERMISSION_GRANTED) {
            requestPermissions(new String[] {
                    android.Manifest.permission.RECORD_AUDIO }, 44);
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
            Toast.makeText(this, "Microphone permission is needed "
                    + "for voice input", Toast.LENGTH_LONG).show();
        }
    }

    private void startRecording() {
        try {
            voiceFile = new java.io.File(getCacheDir(),
                    "voice-" + System.currentTimeMillis() + ".m4a");
            voiceRecorder = new android.media.MediaRecorder();
            voiceRecorder.setAudioSource(
                    android.media.MediaRecorder.AudioSource.MIC);
            voiceRecorder.setOutputFormat(
                    android.media.MediaRecorder.OutputFormat.MPEG_4);
            voiceRecorder.setAudioEncoder(
                    android.media.MediaRecorder.AudioEncoder.AAC);
            voiceRecorder.setAudioSamplingRate(44100);
            voiceRecorder.setAudioEncodingBitRate(96000);
            voiceRecorder.setOutputFile(
                    voiceFile.getAbsolutePath());
            voiceRecorder.prepare();
            voiceRecorder.start();
            voiceStartedMs = System.currentTimeMillis();
            voiceTimer = new TextView(this);
            voiceTimer.setText("🔴 Recording… 0s\nTap Stop when "
                    + "you finish speaking. Your provider "
                    + "transcribes it into the message box.");
            voiceTimer.setTextSize(15);
            voiceTimer.setPadding(dp(22), dp(14), dp(22), dp(6));
            voiceDialog = new AlertDialog.Builder(this,
                    getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                    .setTitle("🎤 Voice input")
                    .setView(voiceTimer)
                    .setCancelable(false)
                    .setPositiveButton("Stop & transcribe",
                            (d, w) -> stopRecording(true))
                    .setNeutralButton("Attach recording",
                            (d, w) -> stopRecording(false))
                    .setNegativeButton("Cancel",
                            (d, w) -> cancelRecording())
                    .create();
            voiceDialog.show();
            uiHandler.postDelayed(new Runnable() {
                @Override public void run() {
                    if (voiceRecorder == null) return;
                    long secs = (System.currentTimeMillis()
                            - voiceStartedMs) / 1000;
                    if (voiceTimer != null) {
                        voiceTimer.setText("🔴 Recording… " + secs
                                + "s\nTap Stop when you finish "
                                + "speaking. Your provider "
                                + "transcribes it into the "
                                + "message box.");
                    }
                    if (secs >= 120) {
                        if (voiceDialog != null) voiceDialog.dismiss();
                        stopRecording(true);
                        return;
                    }
                    uiHandler.postDelayed(this, 500);
                }
            }, 500);
        } catch (Exception e) {
            Toast.makeText(this, "Could not start recording: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
            cancelRecording();
        }
    }

    private void cancelRecording() {
        try {
            if (voiceRecorder != null) {
                voiceRecorder.stop();
                voiceRecorder.release();
            }
        } catch (Exception ignored) { }
        voiceRecorder = null;
        if (voiceFile != null) voiceFile.delete();
        voiceFile = null;
    }

    private void stopRecording(boolean transcribe) {
        java.io.File recorded = voiceFile;
        try {
            if (voiceRecorder != null) {
                voiceRecorder.stop();
                voiceRecorder.release();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Recording too short",
                    Toast.LENGTH_SHORT).show();
            voiceRecorder = null;
            if (recorded != null) recorded.delete();
            return;
        }
        voiceRecorder = null;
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
        Toast.makeText(this, "Transcribing…", Toast.LENGTH_SHORT)
                .show();
        new Thread(() -> {
            try {
                String text = transcribeWithProvider(recorded);
                recorded.delete();
                runOnUiThread(() -> {
                    String current = input.getText().toString();
                    String joined = current.trim().isEmpty() ? text
                            : current.trim() + " " + text;
                    input.setText(joined);
                    input.setSelection(joined.length());
                    input.requestFocus();
                    if (prefs().getBoolean("voice_auto_send",
                            false) && !busy) {
                        sendMessage();
                    }
                });
            } catch (Exception e) {
                // Provider cannot transcribe: keep the recording as
                // an attachment so the agent can process it in
                // Ubuntu instead of losing it.
                runOnUiThread(() -> attachRecording(recorded,
                        "Transcription failed (" + e.getMessage()
                        + "). Recording attached instead — send it "
                        + "and ask the agent to transcribe it in "
                        + "Ubuntu."));
            }
        }).start();
    }

    private void attachRecording(java.io.File recorded, String note) {
        new Thread(() -> {
            try {
                Attachment a = new Attachment();
                a.name = recorded.getName();
                a.mime = "audio/mp4";
                java.io.File uploads = new java.io.File(
                        RootfsInstaller.rootfsDir(this),
                        "root/uploads");
                uploads.mkdirs();
                java.io.File dest = new java.io.File(uploads,
                        a.name);
                try (InputStream in = new java.io.FileInputStream(
                        recorded);
                     OutputStream out =
                             new java.io.FileOutputStream(dest)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                    }
                }
                recorded.delete();
                a.guestPath = "/root/uploads/" + a.name;
                runOnUiThread(() -> {
                    pendingAttachments.add(a);
                    refreshAttachRow();
                    if (note != null) addBubble("system", note);
                    else Toast.makeText(this,
                            "Recording attached",
                            Toast.LENGTH_SHORT).show();
                });
            } catch (Exception e) {
                addBubble("error", "Could not attach recording: "
                        + e.getMessage());
            }
        }).start();
    }

    /** Provider transcription: POST /audio/transcriptions
     *  using the user's own provider/key. */
    private String transcribeWithProvider(java.io.File audio)
            throws Exception {
        SharedPreferences p = prefs();
        String base = p.getString("base_url",
                "").trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/chat/completions")) {
            base = base.substring(0,
                    base.length() - "/chat/completions".length());
        }
        String boundary = "----UbuntuTerminal"
                + System.currentTimeMillis();
        String endpoint = p.getString("stt_endpoint",
                "/audio/transcriptions").trim();
        String url = endpoint.contains("://") ? endpoint
                : base + (endpoint.startsWith("/") ? endpoint
                        : "/" + endpoint);
        String sttModel = p.getString("stt_model", "")
                .trim();
        if (sttModel.isEmpty()) sttModel = "";
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(120000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type",
                "multipart/form-data; boundary=" + boundary);
        String key = p.getString("api_key", "").trim();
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
            try (InputStream in =
                    new java.io.FileInputStream(audio)) {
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
            LogBuffer.log("API", "HTTP " + status,
                    "Transcription failed");
            throw new ProviderErrors.Clean(status,
                    ProviderErrors.cleanHttp(status, response));
        }
        String text = new JSONObject(response)
                .optString("text", "").trim();
        if (text.isEmpty()) throw new Exception("empty transcript");
        return text;
    }

    private void pickAttachments() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, 42);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 43) {
            if (resultCode == RESULT_OK && data != null) {
                java.util.ArrayList<String> heard =
                        data.getStringArrayListExtra(
                                android.speech.RecognizerIntent
                                        .EXTRA_RESULTS);
                if (heard != null && !heard.isEmpty()) {
                    String current = input.getText().toString();
                    String joined = current.trim().isEmpty()
                            ? heard.get(0)
                            : current.trim() + " " + heard.get(0);
                    input.setText(joined);
                    input.setSelection(joined.length());
                    input.requestFocus();
                    if (prefs().getBoolean("voice_auto_send",
                            false) && !busy) {
                        sendMessage();
                    }
                }
            }
            return;
        }
        if (requestCode == 45) {
            if (resultCode == RESULT_OK && cameraFile != null
                    && cameraFile.isFile()
                    && cameraFile.length() > 0) {
                final File shot = cameraFile;
                cameraFile = null;
                new Thread(() -> {
                    try {
                        Attachment a = attachmentFromFile(shot,
                                "image/jpeg");
                        runOnUiThread(() -> {
                            pendingAttachments.add(a);
                            refreshAttachRow();
                            Toast.makeText(this,
                                    "Photo attached — tap send",
                                    Toast.LENGTH_SHORT).show();
                        });
                    } catch (Exception e) {
                        addBubble("error",
                                "Could not attach photo: "
                                        + e.getMessage());
                    }
                }).start();
            }
            return;
        }
        if (requestCode != 42 || resultCode != RESULT_OK || data == null) {
            return;
        }
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return;
        Toast.makeText(this, "Attaching " + uris.size() + " file(s)...",
                Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            for (Uri uri : uris) {
                try {
                    Attachment a = importAttachment(uri);
                    runOnUiThread(() -> {
                        pendingAttachments.add(a);
                        refreshAttachRow();
                    });
                } catch (Exception e) {
                    addBubble("error", "Could not attach file: "
                            + e.getMessage());
                }
            }
        }).start();
    }

    /** Copies the picked file into Ubuntu /root/uploads/, prepares a
     *  preview and, for images/video frames, base64 data for the model. */
    private Attachment importAttachment(Uri uri) throws Exception {
        String name = queryDisplayName(uri);
        String mime = getContentResolver().getType(uri);
        if (mime == null) mime = "application/octet-stream";
        File uploads = new File(RootfsInstaller.rootfsDir(this),
                "root/uploads");
        if (!uploads.exists()) uploads.mkdirs();
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        File dest = new File(uploads, safe);
        int n = 1;
        while (dest.exists()) {
            int dot = safe.lastIndexOf('.');
            String renamed = dot > 0
                    ? safe.substring(0, dot) + "-" + n + safe.substring(dot)
                    : safe + "-" + n;
            dest = new File(uploads, renamed);
            n++;
        }
        try (InputStream in = getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[65536];
            int read;
            while ((read = in.read(buf)) > 0) out.write(buf, 0, read);
        }
        Attachment a = new Attachment();
        a.name = name;
        a.mime = mime;
        a.guestPath = "/root/uploads/" + dest.getName();
        if (mime.startsWith("image/")) {
            Bitmap bmp = decodeScaled(dest, 1568);
            if (bmp != null) {
                a.preview = bmp;
                a.imageDataUrl = "data:image/jpeg;base64,"
                        + Base64.encodeToString(
                                jpegBytes(bmp, 85), Base64.NO_WRAP);
            }
        } else if (mime.startsWith("video/")) {
            a.frameDataUrls = extractVideoFrames(dest);
            if (!a.frameDataUrls.isEmpty()) {
                byte[] first = Base64.decode(a.frameDataUrls.get(0)
                        .substring(a.frameDataUrls.get(0).indexOf(',') + 1),
                        Base64.DEFAULT);
                a.preview = BitmapFactory.decodeByteArray(
                        first, 0, first.length);
            }
        }
        return a;
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name = c.getString(0);
                if (name != null && !name.isEmpty()) return name;
            }
        } catch (Exception ignored) { }
        return "attachment";
    }

    private Bitmap decodeScaled(File file, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2)
                >= maxDim) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bmp == null) return null;
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (Math.max(w, h) > maxDim) {
            float scale = (float) maxDim / Math.max(w, h);
            bmp = Bitmap.createScaledBitmap(bmp,
                    Math.round(w * scale), Math.round(h * scale), true);
        }
        return bmp;
    }

    private byte[] jpegBytes(Bitmap bmp, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out);
        return out.toByteArray();
    }

    /** Up to 4 frames spread through the video, as JPEG data URLs. */
    private List<String> extractVideoFrames(File file) {
        List<String> frames = new ArrayList<>();
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.getAbsolutePath());
            String dur = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durationMs = dur != null ? Long.parseLong(dur) : 0;
            double[] points = durationMs > 4000
                    ? new double[]{0.05, 0.35, 0.65, 0.95}
                    : new double[]{0.1, 0.9};
            for (double point : points) {
                Bitmap frame = retriever.getFrameAtTime(
                        (long) (durationMs * point * 1000),
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (frame == null) continue;
                int w = frame.getWidth(), h = frame.getHeight();
                if (Math.max(w, h) > 1024) {
                    float scale = 1024f / Math.max(w, h);
                    frame = Bitmap.createScaledBitmap(frame,
                            Math.round(w * scale), Math.round(h * scale),
                            true);
                }
                frames.add("data:image/jpeg;base64,"
                        + Base64.encodeToString(
                                jpegBytes(frame, 80), Base64.NO_WRAP));
            }
        } catch (Exception ignored) {
        } finally {
            try { retriever.release(); } catch (Exception ignored) { }
        }
        return frames;
    }

    private void refreshAttachRow() {
        attachRow.removeAllViews();
        View scroll = ((View) attachRow.getParent());
        scroll.setVisibility(pendingAttachments.isEmpty()
                ? View.GONE : View.VISIBLE);
        for (int i = 0; i < pendingAttachments.size(); i++) {
            Attachment a = pendingAttachments.get(i);
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.VERTICAL);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(card(Color.parseColor("#08241A"), 14,
                    Color.parseColor("#14664A")));
            chip.setPadding(dp(8), dp(8), dp(8), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setLayoutParams(lp);
            if (a.preview != null) {
                ImageView img = new ImageView(this);
                img.setImageBitmap(a.preview);
                img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                chip.addView(img, new LinearLayout.LayoutParams(
                        dp(72), dp(72)));
            }
            TextView label = new TextView(this);
            String kind = a.mime.startsWith("image/") ? "image"
                    : a.mime.startsWith("video/") ? "video" : "file";
            label.setText(kind + ": " + a.name);
            label.setTextColor(Color.WHITE);
            label.setTextSize(12);
            label.setMaxWidth(dp(140));
            chip.addView(label);
            final int index = i;
            Button remove = smallButton("Remove", v -> {
                pendingAttachments.remove(index);
                refreshAttachRow();
            });
            chip.addView(remove);
            attachRow.addView(chip);
        }
    }


    private void clearChat() {
        if (busy) {
            Toast.makeText(this, "Stop the agent first, then Clear",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        chatLayout.removeAllViews();
        lastBubbleDay = -1;
        synchronized (history) {
            while (history.length() > 0) history.remove(0);
        }
        currentChatTitle = "New chat";
        saveState(false);
        refreshStatusUi();
    }

    /** New chat: the old conversation is kept in Your chats. */
    private void newChat() {
        if (busy) {
            Toast.makeText(this,
                    "Stop the agent first, then New chat",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        saveState(false);
        currentChatId = "chat-" + System.currentTimeMillis();
        currentChatTitle = "New chat";
        currentPinned = false;
        currentProject = "";
        chatLayout.removeAllViews();
        lastBubbleDay = -1;
        synchronized (history) {
            while (history.length() > 0) history.remove(0);
        }
        pendingAttachments.clear();
        refreshAttachRow();
        shownMedia.clear();
        lastSkillsShown = "";
        input.setText("");
        saveState(false);
        refreshStatusUi();
        Toast.makeText(this, "✚ New chat — old chat kept in 🗨",
                Toast.LENGTH_SHORT).show();
    }

    private JSONObject readChatMeta(File file) {
        try {
            byte[] buf = new byte[(int) Math.min(file.length(),
                    8 * 1024 * 1024)];
            try (InputStream in = new FileInputStream(file)) {
                int off = 0;
                int n;
                while (off < buf.length
                        && (n = in.read(buf, off,
                                buf.length - off)) > 0) {
                    off += n;
                }
            }
            return new JSONObject(
                    new String(buf, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private void switchChat(String id) {
        if (busy) {
            Toast.makeText(this,
                    "Stop the agent first, then switch chats",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (id.equals(currentChatId)) return;
        if (!"__deleted__".equals(currentChatId)) {
            saveState(false);
        }
        prefs().edit().putString("current_chat_id", id).apply();
        // Identity first: if restoreState fails to parse this
        // chat, the next save must not overwrite the previous
        // chat file with empty history.
        currentChatId = id;
        currentChatTitle = "New chat";
        currentPinned = false;
        currentProject = "";
        customAgentName = "";
        chatLayout.removeAllViews();
        lastBubbleDay = -1;
        synchronized (history) {
            while (history.length() > 0) history.remove(0);
        }
        pendingAttachments.clear();
        refreshAttachRow();
        shownMedia.clear();
        lastSkillsShown = "";
        restoreState();
        applyTogglePrefs();
        refreshStatusUi();
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }

    // ---- Phase 2: copy/share, regenerate, edit, camera, TTS, image ----

    private String transcriptText() {
        StringBuilder sb = new StringBuilder();
        sb.append(currentChatTitle).append("\n\n");
        synchronized (history) {
            for (int i = 0; i < history.length(); i++) {
                JSONObject msg = history.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role", "");
                String content = msg.isNull("content") ? ""
                        : msg.optString("content", "");
                if (content.trim().isEmpty()) continue;
                String who = "user".equals(role) ? "You"
                        : "assistant".equals(role)
                                ? AGENTS[selectedAgentIndex]
                                : "tool".equals(role) ? "Tool"
                                : role;
                sb.append(who).append(": ").append(content)
                        .append("\n\n");
            }
        }
        return sb.toString().trim();
    }

    private void copyChat() {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(android.content.ClipData
                    .newPlainText("Mdroid AI chat",
                            transcriptText()));
        }
        Toast.makeText(this, "Chat copied",
                Toast.LENGTH_SHORT).show();
    }

    private void shareChat() {
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_SUBJECT, currentChatTitle);
        intent.putExtra(Intent.EXTRA_TEXT, transcriptText());
        startActivity(Intent.createChooser(intent,
                "Share chat"));
    }

    private void rebuildBubblesFromHistory() {
        chatLayout.removeAllViews();
        lastBubbleDay = -1;
        shownMedia.clear();
        synchronized (history) {
            for (int i = 0; i < history.length(); i++) {
                JSONObject msg = history.optJSONObject(i);
                if (msg == null) continue;
                String role = msg.optString("role", "");
                String content = msg.isNull("content") ? ""
                        : msg.optString("content", "");
                if (("user".equals(role)
                        || "assistant".equals(role)
                        || "tool".equals(role))
                        && !content.trim().isEmpty()) {
                    addBubble(role, "tool".equals(role)
                            ? content : bubbleText(content),
                            msg.optLong("_ts", 0),
                            msg.optString("_stats", null));
                }
            }
        }
        refreshStatusUi();
    }

    private void startAgentLoopFromHistory() {
        String lastUser = "";
        synchronized (history) {
            for (int i = history.length() - 1; i >= 0; i--) {
                JSONObject m = history.optJSONObject(i);
                if (m != null && "user".equals(
                        m.optString("role", ""))) {
                    lastUser = m.optString("content", "");
                    break;
                }
            }
        }
        currentTurnText = lastUser;
        taskLocalLang = AgentVoice.usesLocalLanguage(lastUser);
        LiveCodeStore.beginTask(lastUser, taskLocalLang);
        AgentSounds.start();
        narrate("Okay, working on it.",
                "Baik, saya buat sekarang.", true);
        busy = true;
        startWorkService();
        cancelled = false;
        PROCESS_BUSY.set(true);
        savedAgentIndex = selectedAgentIndex;
        savedToolsChecked = toolsCheck.isChecked();
        savedMcpChecked = mcpCheck.isChecked();
        currentActivity = "Starting…";
        sendButton.setText("■");
        saveState(true);
        new Thread(this::agentLoop).start();
    }

    private void regenerateReply() {
        if (busy) {
            Toast.makeText(this, "Stop the agent first",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        int lastUser = -1;
        synchronized (history) {
            for (int i = history.length() - 1; i >= 0; i--) {
                JSONObject m = history.optJSONObject(i);
                if (m != null && "user".equals(
                        m.optString("role", ""))) {
                    lastUser = i;
                    break;
                }
            }
            if (lastUser < 0) {
                Toast.makeText(this, "Nothing to regenerate yet",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            while (history.length() > lastUser + 1) {
                history.remove(history.length() - 1);
            }
        }
        rebuildBubblesFromHistory();
        addBubble("system", "Regenerating reply…");
        startAgentLoopFromHistory();
    }

    private void showEditResend(String bubbleText) {
        if (busy) {
            Toast.makeText(this, "Stop the agent first",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        // Strip attachment marker lines from the display text.
        StringBuilder clean = new StringBuilder();
        for (String line : bubbleText.split("\n")) {
            if (line.startsWith("[attached:")) continue;
            if (clean.length() > 0) clean.append("\n");
            clean.append(line);
        }
        EditText field = new EditText(this);
        field.setText(clean.toString());
        field.setSelection(field.getText().length());
        field.setMinLines(2);
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Edit & resend")
                .setMessage("History after this message will be "
                        + "removed, then your edited message is "
                        + "sent again.")
                .setView(field)
                .setPositiveButton("Resend", (d, w) -> {
                    String edited = field.getText().toString()
                            .trim();
                    if (edited.isEmpty()) return;
                    // Find the matching user message (search
                    // from the end by first line).
                    String firstLine = clean.toString()
                            .split("\n")[0].trim();
                    int idx = -1;
                    synchronized (history) {
                        for (int i = history.length() - 1;
                                i >= 0; i--) {
                            JSONObject m =
                                    history.optJSONObject(i);
                            if (m == null || !"user".equals(
                                    m.optString("role", ""))) {
                                continue;
                            }
                            String c = m.isNull("content") ? ""
                                    : m.optString("content", "");
                            if (c.startsWith(firstLine)
                                    || firstLine.isEmpty()) {
                                idx = i;
                                break;
                            }
                        }
                        if (idx >= 0) {
                            while (history.length() > idx) {
                                history.remove(
                                        history.length() - 1);
                            }
                        }
                    }
                    rebuildBubblesFromHistory();
                    input.setText(edited);
                    sendMessage();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAttachChooser() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(6), 0, dp(6));
        AlertDialog dialog = new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Attach")
                .setView(scrollableBox(box))
                .create();
        box.addView(menuDialogRow("📁",
                "Files, images or video", v -> {
                    dialog.dismiss();
                    pickAttachments();
                }));
        box.addView(menuDialogRow("📷", "Camera photo", v -> {
            dialog.dismiss();
            takePhoto();
        }));
        dialog.show();
    }

    private void takePhoto() {
        try {
            File uploads = new File(
                    RootfsInstaller.rootfsDir(this),
                    "root/uploads");
            uploads.mkdirs();
            cameraFile = new File(uploads, "camera-"
                    + System.currentTimeMillis() + ".jpg");
            Uri uri = OutputFileProvider.uriFor(this,
                    cameraFile);
            if (uri == null) {
                Toast.makeText(this,
                        "Ubuntu is not installed yet",
                        Toast.LENGTH_LONG).show();
                return;
            }
            Intent intent = new Intent(
                    MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(MediaStore.EXTRA_OUTPUT, uri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (intent.resolveActivity(getPackageManager())
                    == null) {
                Toast.makeText(this, "No camera app found",
                        Toast.LENGTH_LONG).show();
                return;
            }
            startActivityForResult(intent, 45);
        } catch (Exception e) {
            Toast.makeText(this, "Camera failed: "
                    + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private Attachment attachmentFromFile(File dest, String mime)
            throws Exception {
        Attachment a = new Attachment();
        a.name = dest.getName();
        a.mime = mime;
        a.guestPath = "/root/uploads/" + dest.getName();
        if (mime.startsWith("image/")) {
            Bitmap bmp = decodeScaled(dest, 1568);
            if (bmp != null) {
                a.preview = bmp;
                a.imageDataUrl = "data:image/jpeg;base64,"
                        + Base64.encodeToString(
                                jpegBytes(bmp, 85),
                                Base64.NO_WRAP);
            }
        }
        return a;
    }

    private void speakLastReply() {
        if (tts != null && tts.isSpeaking()) {
            tts.stop();
            Toast.makeText(this, "Speech stopped",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        String last = "";
        synchronized (history) {
            for (int i = history.length() - 1; i >= 0; i--) {
                JSONObject m = history.optJSONObject(i);
                if (m != null && "assistant".equals(
                        m.optString("role", ""))
                        && !m.isNull("content")
                        && !m.optString("content", "")
                                .trim().isEmpty()) {
                    last = m.optString("content", "");
                    break;
                }
            }
        }
        if (last.isEmpty()) {
            Toast.makeText(this, "No reply to speak yet",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        speakText(last);
    }

    private void speakText(String text) {
        String clean = text.replaceAll("[#*_`>]", "")
                .trim();
        if (clean.length() > 3000) {
            clean = clean.substring(0, 3000);
        }
        final String toSpeak = clean;
        runOnUiThread(() -> {
            if (tts == null) {
                tts = new android.speech.tts.TextToSpeech(
                        this, status -> {
                            ttsReady = status
                                    == android.speech.tts
                                            .TextToSpeech.SUCCESS;
                            if (ttsReady && tts != null) {
                                tts.setLanguage(
                                        java.util.Locale
                                                .getDefault());
                                tts.speak(toSpeak,
                                        android.speech.tts
                                                .TextToSpeech
                                                .QUEUE_FLUSH,
                                        null, "code-reply");
                            } else {
                                Toast.makeText(this,
                                        "Text-to-speech is not "
                                                + "available on "
                                                + "this phone",
                                        Toast.LENGTH_LONG)
                                        .show();
                            }
                        });
            } else if (ttsReady) {
                tts.speak(toSpeak,
                        android.speech.tts.TextToSpeech
                                .QUEUE_FLUSH, null,
                        "code-reply");
            }
        });
    }

    private void generateImage(String prompt) {
        if (busy) return;
        if (prefs().getString("api_key", "").isEmpty()) {
            showSettings();
            Toast.makeText(this, "Enter your API key first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        addBubble("user", "/image " + prompt);
        try {
            synchronized (history) {
                history.put(new JSONObject()
                        .put("role", "user")
                        .put("content", "[Image request] "
                                + prompt));
            }
        } catch (Exception ignored) { }
        saveState(true);
        busy = true;
        startWorkService();
        cancelled = false;
        PROCESS_BUSY.set(true);
        currentActivity = "Generating image…";
        sendButton.setText("■");
        new Thread(() -> {
            View thinking = showThinking();
            try {
                SharedPreferences p = prefs();
                String base = p.getString("base_url",
                        "").trim();
                while (base.endsWith("/")) {
                    base = base.substring(0,
                            base.length() - 1);
                }
                if (base.endsWith("/chat/completions")) {
                    base = base.substring(0, base.length()
                            - "/chat/completions".length());
                }
                String model = p.getString("image_model",
                        "").trim();
                if (model.isEmpty()) throw new Exception(
                        "Set an image model in Settings first");
                String size = p.getString("image_size",
                        "1024x1024").trim();
                if (size.isEmpty()) size = "1024x1024";
                JSONObject body = new JSONObject();
                body.put("model", model);
                body.put("prompt", prompt);
                body.put("size", size);
                body.put("n", 1);
                HttpURLConnection conn =
                        (HttpURLConnection) new URL(
                                base + "/images/generations")
                                .openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(30000);
                conn.setReadTimeout(300000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type",
                        "application/json");
                String key = p.getString("api_key", "").trim();
                if (!key.isEmpty()) {
                    conn.setRequestProperty("Authorization",
                            "Bearer " + key);
                }
                try (OutputStream os =
                             conn.getOutputStream()) {
                    os.write(body.toString().getBytes(
                            StandardCharsets.UTF_8));
                }
                int status = conn.getResponseCode();
                String response = readAll(status >= 400
                        ? conn.getErrorStream()
                        : conn.getInputStream());
                if (status >= 400) {
                    String detail = response.length() > 400
                            ? response.substring(0, 400)
                            : response;
                    LogBuffer.log("API", "HTTP " + status,
                            "Image generation failed: "
                            + detail);
                    throw new ProviderErrors.Clean(status,
                            "Image generation failed. "
                            + ProviderErrors.cleanHttp(
                                    status, response));
                }
                JSONObject data = new JSONObject(response)
                        .getJSONArray("data").getJSONObject(0);
                File outDir = new File(
                        RootfsInstaller.rootfsDir(this),
                        "root/output");
                outDir.mkdirs();
                File out = new File(outDir, "image-"
                        + System.currentTimeMillis() + ".png");
                if (data.has("b64_json")
                        && !data.isNull("b64_json")) {
                    byte[] bytes = Base64.decode(
                            data.getString("b64_json"),
                            Base64.DEFAULT);
                    try (FileOutputStream fos =
                                 new FileOutputStream(out)) {
                        fos.write(bytes);
                    }
                } else if (data.has("url")
                        && !data.isNull("url")) {
                    HttpURLConnection dl =
                            (HttpURLConnection) new URL(
                                    data.getString("url"))
                                    .openConnection();
                    dl.setConnectTimeout(30000);
                    dl.setReadTimeout(120000);
                    try (InputStream in = dl.getInputStream();
                         FileOutputStream fos =
                                 new FileOutputStream(out)) {
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                        }
                    }
                } else {
                    throw new Exception(
                            "provider returned no image data");
                }
                try {
                    synchronized (history) {
                        history.put(new JSONObject()
                                .put("role", "assistant")
                                .put("content",
                                        "Image saved to "
                                                + "/root/output/"
                                                + out.getName()));
                    }
                } catch (Exception ignored) { }
                addBubble("assistant", "Image saved to "
                        + "/root/output/" + out.getName());
                showMentionedMedia("/root/output/"
                        + out.getName());
            } catch (Exception e) {
                addBubble("error", "Image generation failed: "
                        + e.getMessage());
            } finally {
                hideThinking(thinking);
                saveState(false);
                busy = false;
                stopWorkService();
                PROCESS_BUSY.set(false);
                currentActivity = "Idle";
                runOnUiThread(() -> sendButton.setText("↑"));
            }
        }).start();
    }

    private void showChatList() {
        saveState(busy);
        File[] files = chatsDir().listFiles(
                (d, name) -> name.endsWith(".json"));
        List<JSONObject> chats = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                JSONObject meta = readChatMeta(f);
                if (meta != null) {
                    if (!meta.has("chatId")) {
                        try {
                            meta.put("chatId", f.getName()
                                    .replace(".json", ""));
                        } catch (Exception ignored) { }
                    }
                    chats.add(meta);
                }
            }
        }
        // Pinned first, then newest.
        java.util.Collections.sort(chats, (a, b) -> {
            boolean pa = a.optBoolean("pinned", false);
            boolean pb = b.optBoolean("pinned", false);
            if (pa != pb) return pa ? -1 : 1;
            return Long.compare(b.optLong("updatedAt", 0),
                    a.optLong("updatedAt", 0));
        });
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(Color.parseColor("#03130C"));
        layout.setPadding(dp(14), dp(10), dp(14), dp(10));
        EditText search = new EditText(this);
        search.setHint("Search chats by title or content");
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.parseColor("#9AD8BE"));
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setBackground(UiFx.neonRow(this,
                Theme.current(this)));
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        layout.addView(search);
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionLp =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        actionLp.topMargin = dp(10);
        actionLp.bottomMargin = dp(4);
        Button newButton = smallButton("New chat", null);
        LinearLayout.LayoutParams newLp =
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f);
        newLp.leftMargin = 0;
        actionRow.addView(newButton, newLp);
        final String[] projectFilter = {""};
        Button projectButton = smallButton(
                "Project: All", null);
        LinearLayout.LayoutParams projLp =
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f);
        projLp.leftMargin = dp(8);
        actionRow.addView(projectButton, projLp);
        layout.addView(actionRow, actionLp);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        int listHeight = Math.min(dp(430),
                dp(72) * Math.max(1, chats.size()) + dp(8));
        layout.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                listHeight));
        final AlertDialog[] holder = new AlertDialog[1];
        newButton.setOnClickListener(v -> {
            if (holder[0] != null) holder[0].dismiss();
            newChat();
        });
        Runnable[] renderHolder = new Runnable[1];
        projectButton.setOnClickListener(v -> {
            java.util.List<String> projects =
                    new java.util.ArrayList<>();
            projects.add("");
            for (JSONObject meta : chats) {
                String pr = meta.optString("project", "");
                if (!pr.isEmpty()
                        && !projects.contains(pr)) {
                    projects.add(pr);
                }
            }
            int idx = projects.indexOf(projectFilter[0]);
            projectFilter[0] = projects.get(
                    (idx + 1) % projects.size());
            projectButton.setText("Project: "
                    + (projectFilter[0].isEmpty() ? "All"
                            : projectFilter[0]));
            if (renderHolder[0] != null) {
                renderHolder[0].run();
            }
        });
        Runnable render = () -> {
            list.removeAllViews();
            String q = search.getText().toString().trim()
                    .toLowerCase(java.util.Locale.ROOT);
            int shown = 0;
            for (JSONObject meta : chats) {
                final String id = meta.optString("chatId", "");
                final String title = meta.optString("title",
                        "New chat");
                if (!projectFilter[0].isEmpty()
                        && !projectFilter[0].equals(
                                meta.optString("project",
                                        ""))) {
                    continue;
                }
                if (!q.isEmpty()
                        && !title.toLowerCase(
                                java.util.Locale.ROOT)
                                .contains(q)
                        && !meta.toString().toLowerCase(
                                java.util.Locale.ROOT)
                                .contains(q)) {
                    continue;
                }
                shown++;
                int count = meta.optJSONArray("history") == null
                        ? 0 : meta.optJSONArray("history")
                                .length();
                boolean current = id.equals(currentChatId);
                boolean pinned = meta.optBoolean("pinned",
                        false);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(UiFx.neon(this,
                        Theme.current(this), current, 12));
                row.setPadding(dp(12), dp(8), dp(6), dp(8));
                LinearLayout.LayoutParams rowLp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams
                                        .MATCH_PARENT,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT);
                rowLp.topMargin = dp(6);
                row.setLayoutParams(rowLp);
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView label = new TextView(this);
                label.setText((pinned ? "Pinned · " : "")
                        + title);
                label.setTextColor(Color.WHITE);
                label.setTextSize(15);
                label.setTypeface(Typeface.DEFAULT_BOLD);
                label.setSingleLine(true);
                label.setEllipsize(
                        android.text.TextUtils.TruncateAt.END);
                texts.addView(label);
                TextView detail = new TextView(this);
                detail.setText(count + " messages · "
                        + modifiedAgo(meta.optLong(
                                "updatedAt", 0))
                        + (meta.optString("project",
                                "").isEmpty() ? ""
                                : " · Project: "
                                        + meta.optString(
                                                "project")));
                detail.setTextColor(
                        Color.parseColor("#9AD8BE"));
                detail.setTextSize(12.5f);
                detail.setSingleLine(true);
                detail.setEllipsize(
                        android.text.TextUtils.TruncateAt.END);
                texts.addView(detail);
                if (current) {
                    TextView tag = new TextView(this);
                    tag.setText("Current");
                    tag.setTextColor(Theme.accentColor(this));
                    tag.setTextSize(11.5f);
                    tag.setTypeface(Typeface.DEFAULT_BOLD);
                    texts.addView(tag);
                }
                texts.setLayoutParams(
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT, 1f));
                texts.setClickable(true);
                texts.setOnClickListener(v -> {
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                    switchChat(id);
                });
                row.addView(texts);
                Button pin = iconButton("📌",
                        pinned ? "Unpin chat" : "Pin chat",
                        v -> togglePinChat(id, meta, holder));
                row.addView(pin);
                Button rename = iconButton("✏", "Rename chat",
                        v -> renameChat(id, title, holder));
                row.addView(rename);
                Button project = iconButton("📁",
                        "Set project",
                        v -> setChatProject(id, meta,
                                holder));
                row.addView(project);
                Button delete = iconButton("🗑", "Delete chat",
                        v -> confirmDeleteChat(id, title,
                                holder));
                row.addView(delete);
                for (Button b : new Button[] { pin, rename,
                        project, delete }) {
                    LinearLayout.LayoutParams blp =
                            new LinearLayout.LayoutParams(
                                    dp(36), dp(36));
                    blp.leftMargin = dp(2);
                    b.setLayoutParams(blp);
                }
                list.addView(row);
            }
            if (shown == 0) {
                list.addView(workspaceRow(q.isEmpty()
                        ? "No saved chats yet."
                        : "No chats match your search.", ""));
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(
                    CharSequence t, int a, int b, int c) { }
            @Override public void onTextChanged(
                    CharSequence t, int a, int b, int c) { }
            @Override public void afterTextChanged(
                    Editable e) { render.run(); }
        });
        renderHolder[0] = render;
        render.run();
        AlertDialog dialog = new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Your chats")
                .setView(layout)
                .setPositiveButton("Close", null)
                .create();
        holder[0] = dialog;
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    android.view.ViewGroup.LayoutParams
                            .MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams
                            .WRAP_CONTENT);
        }
    }

    private void setChatProject(String id, JSONObject meta,
                                AlertDialog[] holder) {
        EditText field = new EditText(this);
        field.setHint("Project name (blank = none)");
        field.setText(meta.optString("project", ""));
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Chat project")
                .setView(field)
                .setPositiveButton("Save", (d, w) -> {
                    String project = field.getText()
                            .toString().trim();
                    if (id.equals(currentChatId)) {
                        currentProject = project;
                        saveState(busy);
                        refreshStatusUi();
                    } else {
                        try {
                            meta.put("project", project);
                            writeStateFile(chatFile(id),
                                    meta.toString().getBytes(
                                            StandardCharsets
                                                    .UTF_8));
                        } catch (Exception ignored) { }
                    }
                    Toast.makeText(this, project.isEmpty()
                            ? "Project cleared"
                            : "Project: " + project,
                            Toast.LENGTH_SHORT).show();
                    if (holder[0] != null) {
                        holder[0].dismiss();
                    }
                    showChatList();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void togglePinChat(String id, JSONObject meta,
                               AlertDialog[] holder) {
        boolean pinned = !meta.optBoolean("pinned", false);
        if (id.equals(currentChatId)) {
            currentPinned = pinned;
            saveState(busy);
        } else {
            try {
                meta.put("pinned", pinned);
                writeStateFile(chatFile(id), meta.toString()
                        .getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) { }
        }
        Toast.makeText(this,
                pinned ? "Chat pinned" : "Chat unpinned",
                Toast.LENGTH_SHORT).show();
        if (holder[0] != null) holder[0].dismiss();
        showChatList();
    }

    private void renameChat(String id, String oldTitle,
                            AlertDialog[] holder) {
        EditText field = new EditText(this);
        field.setText(oldTitle);
        field.setSelection(oldTitle.length());
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Rename chat")
                .setView(field)
                .setPositiveButton("Save", (d, w) -> {
                    String title = field.getText().toString().trim();
                    if (title.isEmpty()) return;
                    if (id.equals(currentChatId)) {
                        currentChatTitle = title;
                        saveState(busy);
                        refreshStatusUi();
                    } else {
                        File f = chatFile(id);
                        JSONObject meta = readChatMeta(f);
                        if (meta != null) {
                            try {
                                meta.put("title", title);
                                writeStateFile(f, meta.toString()
                                        .getBytes(
                                                StandardCharsets
                                                        .UTF_8));
                            } catch (Exception ignored) { }
                        }
                    }
                    if (holder[0] != null) holder[0].dismiss();
                    showChatList();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void confirmDeleteChat(String id, String title,
                                   AlertDialog[] holder) {
        if (busy && id.equals(currentChatId)) {
            Toast.makeText(this,
                    "Stop the agent first, then delete",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Delete this chat?")
                .setMessage("\"" + title + "\" will be deleted. "
                        + "Files in Ubuntu are not touched.")
                .setPositiveButton("Delete", (d, w) -> {
                    boolean wasCurrent = id.equals(currentChatId);
                    chatFile(id).delete();
                    if (holder[0] != null) holder[0].dismiss();
                    if (wasCurrent) {
                        // Switch to the newest remaining chat,
                        // or start fresh if none is left.
                        File[] files = chatsDir().listFiles(
                                (dir, name) ->
                                        name.endsWith(".json"));
                        String next = null;
                        long newest = -1;
                        if (files != null) {
                            for (File f : files) {
                                if (f.lastModified() > newest) {
                                    newest = f.lastModified();
                                    next = f.getName()
                                            .replace(".json", "");
                                }
                            }
                        }
                        if (next != null) {
                            currentChatId = "__deleted__";
                            switchChat(next);
                        } else {
                            currentChatId = "chat-"
                                    + System.currentTimeMillis();
                            currentChatTitle = "New chat";
                            currentPinned = false;
                            currentProject = "";
                            chatLayout.removeAllViews();
        lastBubbleDay = -1;
                            synchronized (history) {
                                while (history.length() > 0) {
                                    history.remove(0);
                                }
                            }
                            saveState(false);
                            refreshStatusUi();
                        }
                    } else {
                        showChatList();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void stopAgent() {
        if (!busy) {
            addBubble("system", "Agent is not running.");
            return;
        }
        cancelled = true;
        if (agentVoice != null) agentVoice.stop();
        AgentSounds.stop();
        Process proc = currentProcess;
        if (proc != null) proc.destroyForcibly();
        stopAllMcp();
        addBubble("system", "Stopping…"
                + (messageQueue.isEmpty() ? ""
                        : " (" + messageQueue.size()
                                + " queued message(s) kept)"));
    }

    /** Command palette while the user types "/...": filter tabs
     *  (All / Commands / Skills with counts) over a scrollable list
     *  of icon + /name + description + argument-hint rows. */
    private void refreshSlashRow() {
        if (slashPanel == null || input == null) return;
        String text = input.getText().toString();
        if (!text.startsWith("/") || text.contains(" ")
                || text.contains("\n")) {
            slashPanel.setVisibility(View.GONE);
            return;
        }
        String typed = text.substring(1).toLowerCase();
        List<String[]> skills = scanSkills();

        // Filter tabs with counts
        slashTabs.removeAllViews();
        String[] tabLabels = {
            "All " + (SLASH_COMMANDS.length + skills.size()),
            "Commands " + SLASH_COMMANDS.length,
            "Skills " + skills.size(),
        };
        for (int i = 0; i < tabLabels.length; i++) {
            final int filter = i;
            boolean selected = slashFilter == i;
            Button tab = new Button(this);
            tab.setText((selected ? "✓ " : "") + tabLabels[i]);
            tab.setTextSize(15f);
            tab.setAllCaps(false);
            UiFx.styleButton(tab, selected);
            tab.setPadding(dp(20), dp(10), dp(20), dp(10));
            tab.setMinWidth(0);
            tab.setMinimumWidth(0);
            tab.setMinHeight(dp(48));
            tab.setMinimumHeight(dp(48));
            LinearLayout.LayoutParams tlp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) tlp.leftMargin = dp(10);
            tab.setLayoutParams(tlp);
            tab.setOnClickListener(v -> {
                slashFilter = filter;
                refreshSlashRow();
                input.requestFocus();
            });
            slashTabs.addView(tab);
        }

        slashList.removeAllViews();
        int shown = 0;
        if (slashFilter != 2) {
            for (String[] cmd : SLASH_COMMANDS) {
                if (!cmd[0].startsWith(typed)) continue;
                shown++;
                final String name = cmd[0];
                final boolean needsArg = !cmd[2].isEmpty()
                        && !cmd[2].startsWith("[");
                slashList.addView(paletteRow(cmd[3], "/" + name,
                        cmd[1], cmd[2], v -> {
                            if (needsArg) {
                                input.setText("/" + name + " ");
                                input.setSelection(
                                        input.getText().length());
                                input.requestFocus();
                            } else {
                                input.setText("/" + name);
                                sendMessage();
                            }
                        }));
            }
        }
        if (slashFilter != 1) {
            for (String[] sk : skills) {
                if (!typed.isEmpty()
                        && !sk[0].toLowerCase().startsWith(typed)
                        && !sk[0].toLowerCase().contains(typed)) {
                    continue;
                }
                shown++;
                final String skillName = sk[0];
                slashList.addView(paletteRow("✦", "/" + skillName,
                        sk[1], "task", v -> {
                            input.setText("/skill " + skillName + " ");
                            input.setSelection(
                                    input.getText().length());
                            input.requestFocus();
                        }));
            }
        }
        if (shown == 0) {
            TextView none = new TextView(this);
            none.setText("No matching command or skill");
            none.setTextColor(Color.parseColor("#9AA2B1"));
            none.setTextSize(14);
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, dp(24), 0, dp(24));
            slashList.addView(none);
        }
        boolean wasHidden = slashPanel.getVisibility()
                != View.VISIBLE;
        slashPanel.setVisibility(View.VISIBLE);
        if (wasHidden) UiFx.rise(slashPanel);
    }

    private View paletteRow(String icon, String name, String desc,
                            String hint, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(card(Color.parseColor("#2A2F3A"), 20, 0));
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        row.setClickable(true);
        row.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);

        TextView iconView = new TextView(this);
        iconView.setText(icon);
        iconView.setTextSize(17);
        iconView.setTextColor(Color.parseColor("#E6E9F0"));
        iconView.setGravity(Gravity.CENTER);
        iconView.setBackground(card(Color.parseColor("#3D4457"), 999, 0));
        row.addView(iconView, new LinearLayout.LayoutParams(
                dp(52), dp(52)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, dp(10), 0);
        TextView nameView = new TextView(this);
        nameView.setText(name);
        nameView.setTextSize(18);
        nameView.setTextColor(Color.WHITE);
        nameView.setTypeface(Typeface.MONOSPACE);
        nameView.setSingleLine(true);
        nameView.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        titles.addView(nameView);
        TextView descView = new TextView(this);
        descView.setText(desc);
        descView.setTextSize(14f);
        descView.setTextColor(Color.parseColor("#B7BDC9"));
        descView.setSingleLine(true);
        descView.setEllipsize(
                android.text.TextUtils.TruncateAt.END);
        titles.addView(descView);
        row.addView(titles, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (hint != null && !hint.isEmpty()) {
            TextView hintView = new TextView(this);
            hintView.setText(hint.replace("<", "").replace(">", "")
                    .replace("[", "").replace("]", ""));
            hintView.setTextSize(12.5f);
            hintView.setTextColor(Color.parseColor("#C9CEDA"));
            hintView.setSingleLine(true);
            hintView.setBackground(card(
                    Color.parseColor("#20242E"), 999, 0));
            hintView.setPadding(dp(14), dp(8), dp(14), dp(8));
            row.addView(hintView);
        }
        row.setOnClickListener(onClick);
        return row;
    }

    /**
     * Slash commands: typed at the start of the message, handled by
     * the app itself (not sent to the model, no API cost). A message
     * like "/root/output list files" is NOT a command (the first
     * word contains another slash) and goes to the agent normally.
     * Returns true if the text was a slash command (or an unknown
     * one, which is reported instead of being sent).
     */
    private boolean handleSlashCommand(String text) {
        if (!text.startsWith("/")) return false;
        String first = text.split("\\s+", 2)[0];
        if (first.length() < 2 || first.indexOf('/', 1) >= 0
                || !first.substring(1).matches("[A-Za-z?][A-Za-z0-9_-]*")) {
            return false;
        }
        String name = first.substring(1).toLowerCase();
        String arg = text.length() > first.length()
                ? text.substring(first.length()).trim() : "";
        boolean known = name.equals("commands") || name.equals("?")
                || name.equals("localweb");
        for (String[] cmd : SLASH_COMMANDS) {
            if (cmd[0].equals(name)) known = true;
        }
        if (!known) {
            addBubble("system", "Unknown command /" + name
                    + ". Type /help to see all commands. "
                    + "(To talk about a path, write it inside a "
                    + "sentence, e.g. list /root/output.)");
            return true;
        }
        boolean allowedWhileBusy = name.equals("help")
                || name.equals("commands") || name.equals("?")
                || name.equals("status") || name.equals("web")
                || name.equals("localweb")
                || name.equals("files") || name.equals("output")
                || name.equals("skills") || name.equals("stop")
                || name.equals("terminal") || name.equals("settings")
                || (name.equals("mcp") && arg.isEmpty());
        if (busy && !allowedWhileBusy) {
            addBubble("system", "Agent is working — /" + name
                    + " must wait. /stop stops him.");
            return true;
        }
        input.setText("");
        switch (name) {
            case "help":
            case "commands":
            case "?": {
                StringBuilder sb = new StringBuilder(
                        "Slash commands (type / and tap, or type "
                        + "and Send):");
                for (String[] cmd : SLASH_COMMANDS) {
                    sb.append("\n/").append(cmd[0]);
                    if (!cmd[2].isEmpty()) {
                        sb.append(' ').append(cmd[2]);
                    }
                    sb.append(" — ").append(cmd[1]);
                }
                sb.append("\nNormal messages still go to the agent. "
                        + "Paths like /root/output inside a sentence "
                        + "are fine.");
                addBubble("system", sb.toString());
                break;
            }
            case "web":
            case "localweb": {
                Intent intent = new Intent(this, LocalWebActivity.class);
                if (!arg.isEmpty()) {
                    String url = arg.split("\\s+")[0];
                    if (!url.contains("://")) url = "http://" + url;
                    intent.putExtra("url", url);
                }
                startActivity(intent);
                break;
            }
            case "files":
                showWorkspace();
                break;
            case "output":
                showOutputFiles();
                break;
            case "skills": {
                List<String[]> skills = scanSkills();
                if (skills.isEmpty()) {
                    addBubble("system", "No skills installed yet "
                            + "(/root/skills is empty). Ask the agent "
                            + "to install or create one.");
                } else {
                    StringBuilder sb = new StringBuilder(
                            "Installed skills (use /skill <name> "
                            + "<task>):");
                    for (String[] sk : skills) {
                        sb.append("\n- ").append(sk[0])
                          .append(": ").append(sk[1]);
                    }
                    java.util.Set<String> off = prefs()
                            .getStringSet("disabled_skills",
                                    new java.util.HashSet<>());
                    if (!off.isEmpty()) {
                        sb.append("\nSwitched OFF in Settings: ")
                          .append(String.join(", ", off));
                    }
                    addBubble("system", sb.toString());
                }
                break;
            }
            case "skill": {
                String[] parts = arg.split("\\s+", 2);
                if (arg.isEmpty() || parts.length < 2) {
                    addBubble("system", "Usage: /skill <name> <task>"
                            + "\nExample: /skill ubuntu-helper "
                            + "check disk space and clean apt cache"
                            + "\n/skills lists installed skills.");
                    break;
                }
                String skillName = parts[0];
                boolean installed = false;
                for (String[] sk : scanSkills()) {
                    if (sk[0].equalsIgnoreCase(skillName)) {
                        installed = true;
                        skillName = sk[0];
                    }
                }
                if (!installed && prefs().getStringSet(
                        "disabled_skills",
                        new java.util.HashSet<>())
                        .contains(skillName)) {
                    addBubble("system", "Skill \"" + skillName
                            + "\" is switched OFF in Settings "
                            + "→ Agent Skills. Turn it on there "
                            + "first.");
                    break;
                }
                if (!installed) {
                    addBubble("system", "Skill \"" + skillName
                            + "\" is not installed. /skills lists "
                            + "what you have, or ask the agent to "
                            + "install it.");
                    break;
                }
                sendConstructedPrompt("Use the " + skillName
                        + " skill: " + parts[1]);
                break;
            }
            case "mcp": {
                if (arg.equalsIgnoreCase("on")
                        || arg.equalsIgnoreCase("off")) {
                    mcpCheck.setChecked(arg.equalsIgnoreCase("on"));
                    prefs().edit().putBoolean("mcp_enabled",
                            mcpCheck.isChecked()).apply();
                    addBubble("system", "Use MCP servers: "
                            + (mcpCheck.isChecked() ? "ON" : "OFF"));
                } else {
                    addBubble("system", mcpStatusText());
                }
                break;
            }
            case "memory": {
                if (!mcpCheck.isChecked()) {
                    mcpCheck.setChecked(true);
                    prefs().edit().putBoolean("mcp_enabled", true)
                            .apply();
                    addBubble("system",
                            "Turned Use MCP servers ON for memory.");
                }
                sendConstructedPrompt("What do you remember about "
                        + "me? Use the memory MCP server "
                        + "(read_graph) and tell me everything "
                        + "stored.");
                break;
            }
            case "run": {
                if (arg.isEmpty()) {
                    addBubble("system", "Usage: /run <Ubuntu "
                            + "command>\nExample: /run ls -la "
                            + "/root/output\nRuns directly in Ubuntu, "
                            + "no model, no API cost. Stop button "
                            + "stops it.");
                } else {
                    runDirectCommand(arg);
                }
                break;
            }
            case "status":
                addBubble("system", statusText());
                break;
            case "agent": {
                int index = -1;
                if (arg.equalsIgnoreCase("agent")
                        || arg.equalsIgnoreCase("ubuntu")
                        || arg.equalsIgnoreCase("coder")) {
                    index = 0;
                } else if (arg.equalsIgnoreCase("general")) {
                    index = 1;
                }
                if (index < 0) {
                    addBubble("system", "Usage: /agent agent "
                            + "or /agent general");
                } else {
                    switchAgent(index);
                    if (selectedAgentIndex == index) {
                        addBubble("system", AGENT_FACES[index]
                                + " Agent: " + AGENTS[index]);
                    }
                }
                break;
            }
            case "tools": {
                if (arg.equalsIgnoreCase("on")
                        || arg.equalsIgnoreCase("off")) {
                    toolsCheck.setChecked(arg.equalsIgnoreCase("on"));
                    prefs().edit().putBoolean("tools_enabled",
                            toolsCheck.isChecked()).apply();
                    addBubble("system", "Run Ubuntu commands: "
                            + (toolsCheck.isChecked() ? "ON" : "OFF"));
                } else {
                    addBubble("system", "Usage: /tools on or "
                            + "/tools off");
                }
                break;
            }
            case "terminal": {
                Intent intent = new Intent(this,
                        TerminalActivity.class);
                intent.putExtra("mode", "ubuntu");
                startActivity(intent);
                break;
            }
            case "settings":
                showSettings();
                break;
            case "new":
                newChat();
                break;
            case "chats":
                showChatList();
                break;
            case "clear":
                clearChat();
                break;
            case "stop":
                stopAgent();
                break;
            case "team":
                if (arg.isEmpty()) {
                    addBubble("system",
                            "Usage: /team <task>\nUbuntu "
                                    + "plans and implements, "
                                    + "General reviews.");
                } else if (!checkDailyLimit()) {
                    // message already shown
                } else {
                    runTeam(arg);
                }
                break;
            case "image":
                if (arg.isEmpty()) {
                    addBubble("system", "Usage: /image <prompt>"
                            + "\nUses the image model + size from"
                            + " Settings -> Chat. Saved to"
                            + " /root/output/.");
                } else {
                    generateImage(arg);
                }
                break;
            case "plugins": {
                java.util.List<Plugins.Plugin> plugins =
                        Plugins.scan(this);
                if (plugins.isEmpty()) {
                    addBubble("system", "No plugins in "
                            + "/root/plugins/. A plugin is a "
                            + "folder with plugin.json.");
                } else {
                    StringBuilder sb = new StringBuilder(
                            "Plugins:\n");
                    for (Plugins.Plugin pl : plugins) {
                        sb.append(Plugins.isEnabled(this, pl)
                                        ? "● " : "○ ")
                                .append(pl.name);
                        if (!pl.description.isEmpty()) {
                            sb.append(" — ")
                                    .append(pl.description);
                        }
                        sb.append("\n");
                    }
                    sb.append("/plugin enable <name>");
                    addBubble("system", sb.toString());
                }
                break;
            }
            case "plugin": {
                String[] pp = arg.split("\\s+", 2);
                if (pp.length < 2) {
                    addBubble("system", "Usage: /plugin "
                            + "enable <name> or /plugin "
                            + "disable <name>");
                    break;
                }
                Plugins.Plugin found = null;
                for (Plugins.Plugin pl : Plugins.scan(this)) {
                    if (pl.name.equalsIgnoreCase(pp[1].trim())
                            || pl.dirName.equalsIgnoreCase(
                                    pp[1].trim())) {
                        found = pl;
                        break;
                    }
                }
                if (found == null) {
                    addBubble("system", "Plugin not found: "
                            + pp[1]);
                    break;
                }
                final Plugins.Plugin target = found;
                final boolean enable =
                        pp[0].equalsIgnoreCase("enable");
                new Thread(() -> {
                    try {
                        String result = enable
                                ? Plugins.enable(this, target)
                                : Plugins.disable(this, target);
                        addBubble("system", target.name
                                + ": " + result);
                    } catch (Exception e) {
                        LogBuffer.log("plugin",
                                e.getMessage());
                        addBubble("error", "Plugin failed: "
                                + e.getMessage());
                    }
                }).start();
                break;
            }
            case "split":
                startActivity(new Intent(this,
                        SplitActivity.class));
                break;
            default: {
                // Plugin slash commands: /<command> <task>
                boolean handledPlugin = false;
                for (Plugins.Plugin pl : Plugins.scan(this)) {
                    if (Plugins.isEnabled(this, pl)
                            && pl.slashCommand != null
                            && pl.slashCommand
                                    .equalsIgnoreCase(name)) {
                        sendConstructedPrompt(
                                (pl.slashPrompt == null
                                        ? "" : pl.slashPrompt)
                                        + arg);
                        handledPlugin = true;
                        break;
                    }
                }
                if (handledPlugin) break;
                addBubble("system", "Unknown command /" + name
                        + ". Type /help.");
                break;
            }
        }
        return true;
    }

    private long dailyTokens() {
        String today = new java.text.SimpleDateFormat(
                "yyyy-MM-dd", java.util.Locale.US)
                .format(new java.util.Date());
        return today.equals(prefs().getString(
                "token_daily_date", ""))
                ? prefs().getLong("token_daily_total", 0) : 0;
    }

    private boolean checkDailyLimit() {
        long limit = prefs().getLong("daily_token_limit", 0);
        if (limit <= 0) return true;
        long used = dailyTokens();
        if (used >= limit) {
            addBubble("error", "Daily token limit reached: "
                    + used + " / " + limit
                    + " tokens today. Raise or clear it in "
                    + "Settings -> Token Usage.");
            return false;
        }
        if (used >= limit * 0.8) {
            addBubble("system", "Token usage warning: "
                    + used + " / " + limit
                    + " tokens today (over 80% of your "
                    + "daily limit).");
        }
        return true;
    }

    /** /team: Agent plans, Agent implements, General reviews.
     *  Plain sequential API calls (no tool execution in team
     *  steps) so the flow stays bounded and predictable. */
    private void runTeam(String task) {
        if (prefs().getString("api_key", "").isEmpty()) {
            showSettings();
            Toast.makeText(this, "Enter your API key first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        addBubble("user", "/team " + task);
        try {
            history.put(new JSONObject().put("role", "user")
                    .put("content", "[Team task] " + task));
        } catch (Exception ignored) { }
        busy = true;
        startWorkService();
        cancelled = false;
        PROCESS_BUSY.set(true);
        currentActivity = "Team working…";
        sendButton.setText("■");
        saveState(true);
        refreshStatusUi();
        new Thread(() -> {
            String plan = "";
            String impl = "";
            String review = "";
            try {
                String[][] steps = {
                    { "Agent (plan)",
                      "You are the Agent planning a "
                              + "task. Give a concrete step "
                              + "plan only." },
                    { "Agent (implement)",
                      "You are the Agent. Implement the "
                              + "plan: give the code/commands "
                              + "and exact steps." },
                    { "General Chat (review)",
                      "You are the reviewer. Check the "
                              + "plan and implementation, "
                              + "point out risks, and give "
                              + "the final answer." } };
                for (int i = 0; i < steps.length
                        && !cancelled; i++) {
                    currentActivity = "Team: " + steps[i][0];
                    String prompt = i == 0
                            ? "Task: " + task
                            : i == 1
                                    ? "Task: " + task
                                            + "\n\nPlan:\n"
                                            + plan
                                    : "Task: " + task
                                            + "\n\nPlan:\n"
                                            + plan
                                            + "\n\nImplementation:\n"
                                            + impl;
                    JSONArray msgs = new JSONArray();
                    msgs.put(new JSONObject()
                            .put("role", "system")
                            .put("content", steps[i][1]
                                    + LANGUAGE_RULE
                                    + ReplyLanguage.hint(task)
                                    + MdroidKnowledge
                                            .text(this)));
                    msgs.put(new JSONObject()
                            .put("role", "user")
                            .put("content", prompt));
                    View thinking = showThinking();
                    JSONObject resp;
                    try {
                        resp = callApiWithRetry(msgs, false,
                                null);
                    } finally {
                        hideThinking(thinking);
                    }
                    JSONObject teamMsg = resp.getJSONArray(
                            "choices").getJSONObject(0)
                            .getJSONObject("message");
                    String content = teamMsg.isNull("content")
                            ? "" : teamMsg.optString(
                                    "content", "");
                    if (i == 0) plan = content;
                    else if (i == 1) impl = content;
                    else review = content;
                    addBubble("assistant", steps[i][0]
                            + ":\n" + content);
                }
                String finalText = "Team result\n\nPlan:\n"
                        + plan + "\n\nImplementation:\n"
                        + impl + "\n\nReview:\n" + review;
                history.put(new JSONObject()
                        .put("role", "assistant")
                        .put("content", finalText));
            } catch (Exception e) {
                addBubble("error", "Team error: "
                        + e.getMessage());
            } finally {
                busy = false;
                stopWorkService();
                PROCESS_BUSY.set(false);
                currentActivity = "Idle";
                saveState(false);
                runOnUiThread(() -> {
                    sendButton.setText("↑");
                    refreshStatusUi();
                });
            }
        }).start();
    }

    private void sendConstructedPrompt(String prompt) {
        input.setText(prompt);
        sendMessage();
    }

    private void sendConstructedPrompt(String display, String prompt) {
        displayOverride = display;
        input.setText(prompt);
        sendMessage();
        displayOverride = null;
    }

    /** /compact: summarize the conversation and replace the history
     *  the model sees with that summary, freeing context. */
    private void compactContext() {
        if (prefs().getString("api_key", "").isEmpty()) {
            showSettings();
            Toast.makeText(this, "Enter your API key first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (history.length() < 4) {
            addBubble("system", "Nothing to compact yet — the "
                    + "conversation is still short.");
            return;
        }
        addBubble("user", "/compact");
        busy = true;
        startWorkService();
        cancelled = false;
        PROCESS_BUSY.set(true);
        currentActivity = "Compacting context…";
        sendButton.setText("■");
        new Thread(() -> {
            try {
                JSONArray msgs = new JSONArray();
                synchronized (history) {
                    for (int i = 0; i < history.length(); i++) {
                        msgs.put(history.getJSONObject(i));
                    }
                }
                msgs.put(new JSONObject().put("role", "user")
                        .put("content", "Summarize our conversation "
                                + "so far into a compact context "
                                + "summary for continuing later. Keep: "
                                + "the goal, decisions, files created "
                                + "or changed with exact paths, "
                                + "installed tools/servers/skills, "
                                + "important results and errors, and "
                                + "what remains to do. Be brief but "
                                + "complete. Reply with only the "
                                + "summary."));
                JSONObject resp = callApiWithRetry(msgs, false, null);
                JSONObject m = resp.getJSONArray("choices")
                        .getJSONObject(0).getJSONObject("message");
                String summary = m.isNull("content") ? ""
                        : m.optString("content", "").trim();
                if (summary.isEmpty()) {
                    throw new Exception("model returned no summary");
                }
                synchronized (history) {
                    while (history.length() > 0) history.remove(0);
                    history.put(new JSONObject().put("role", "user")
                            .put("content",
                                    "[Earlier conversation summary]\n"
                                    + summary));
                    history.put(new JSONObject()
                            .put("role", "assistant")
                            .put("content", "Understood — continuing "
                                    + "from that summary."));
                }
                saveState(false);
                addBubble("system", "✓ Context compacted. The agent "
                        + "now continues from this summary:");
                addBubble("assistant", summary);
            } catch (Exception e) {
                addBubble("error", "Compact failed: "
                        + e.getMessage());
            } finally {
                busy = false;
                stopWorkService();
                PROCESS_BUSY.set(false);
                currentActivity = "Idle";
                runOnUiThread(() -> sendButton.setText("↑"));
            }
        }).start();
    }

    private String statusText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Agent: ")
          .append(AGENTS[selectedAgentIndex])
          .append(busy ? " — working: " + currentActivity
                       : " — idle");
        sb.append("\nRun Ubuntu commands: ")
          .append(toolsCheck.isChecked() ? "ON" : "OFF");
        sb.append("\nUse MCP servers: ")
          .append(mcpCheck.isChecked() ? "ON" : "OFF");
        if (!mcpClients.isEmpty()) {
            sb.append(" (connected: ")
              .append(String.join(", ", mcpClients.keySet()))
              .append(')');
        }
        sb.append("\nSkills installed: ").append(scanSkills().size());
        sb.append("\nLocal Web server: ")
          .append(LocalWebActivity.isServerRunning()
                  ? "RUNNING — "
                        + LocalWebActivity.serverCommandSummary()
                  : "not running (/web starts it)");
        return sb.toString();
    }

    private String mcpStatusText() {
        String config;
        File configFile = new File(rootHome(), ".mcp-servers.txt");
        try {
            if (configFile.isFile()) {
                config = new String(java.nio.file.Files.readAllBytes(
                        configFile.toPath()), StandardCharsets.UTF_8)
                        .trim();
            } else {
                config = prefs().getString("mcp_command", "").trim();
            }
        } catch (Exception e) {
            config = "(could not read config: " + e.getMessage() + ")";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Use MCP servers: ")
          .append(mcpCheck.isChecked() ? "ON" : "OFF")
          .append("  (/mcp on, /mcp off)");
        sb.append("\nConnected now: ")
          .append(mcpClients.isEmpty()
                  ? "none (they connect on your next message)"
                  : String.join(", ", mcpClients.keySet()));
        sb.append("\nConfigured servers:\n")
          .append(config.isEmpty() ? "(none)" : config);
        return sb.toString();
    }

    private void showOutputFiles() {
        File dir = new File(rootHome(), "output");
        File[] files = dir.listFiles();
        List<File> shown = new ArrayList<>();
        if (files != null) {
            for (File f : files) if (f.isFile()) shown.add(f);
        }
        if (shown.isEmpty()) {
            addBubble("system", "/root/output is empty. Ask the "
                    + "agent to make something and save it there.");
            return;
        }
        java.util.Collections.sort(shown, (a, b) ->
                Long.compare(b.lastModified(), a.lastModified()));
        while (shown.size() > 8) shown.remove(shown.size() - 1);
        addBubble("system", "Newest files in /root/output:");
        for (File f : shown) {
            synchronized (shownMedia) {
                shownMedia.remove(f.getAbsolutePath() + "@"
                        + f.lastModified());
            }
            showMediaFile(f);
        }
    }

    /** /run: the user's own command, straight into Ubuntu. */
    private void runDirectCommand(String command) {
        if (!RootfsInstaller.isInstalled(this)) {
            addBubble("error", "Ubuntu is not installed yet. Open "
                    + "the Mdroid AI once first.");
            return;
        }
        addBubble("user", "/run " + command);
        busy = true;
        startWorkService();
        cancelled = false;
        PROCESS_BUSY.set(true);
        currentActivity = "Running: $ " + command;
        sendButton.setText("■");
        new Thread(() -> {
            try {
                runUbuntuCommand(command);
            } catch (Exception e) {
                addBubble("error", ProviderErrors.cleanException(e));
            } finally {
                busy = false;
                stopWorkService();
                PROCESS_BUSY.set(false);
                currentActivity = "Idle";
                currentProcess = null;
                runOnUiThread(() -> sendButton.setText("↑"));
            }
        }).start();
    }

    private boolean isAllowedWhileBusySlash(String text) {
        if (!text.startsWith("/")) return false;
        String name = text.split("\\s+", 2)[0]
                .substring(1).toLowerCase();
        return name.equals("help") || name.equals("commands")
                || name.equals("?") || name.equals("status")
                || name.equals("web")
                || name.equals("localweb")
                || name.equals("files") || name.equals("output")
                || name.equals("skills") || name.equals("stop")
                || name.equals("terminal")
                || name.equals("settings")
                || name.equals("mcp");
    }

    private void refreshQueueUi() {
        if (queueLayout == null) return;
        runOnUiThread(() -> {
            queueLayout.removeAllViews();
            if (messageQueue.isEmpty()) {
                queueLayout.setVisibility(View.GONE);
                return;
            }
            queueLayout.setVisibility(View.VISIBLE);
            TextView header = new TextView(this);
            header.setText("Queued (" + messageQueue.size()
                    + ") — sends when agent is idle. "
                    + "Long-press a message to remove it.");
            header.setTextColor(Color.parseColor("#9AD8BE"));
            header.setTextSize(12);
            header.setPadding(dp(6), dp(2), dp(6), dp(4));
            queueLayout.addView(header);
            for (int i = 0; i < messageQueue.size(); i++) {
                final int index = i;
                QueuedMessage q = messageQueue.get(i);
                String label = (i + 1) + ". "
                        + (q.display != null && !q.display.isEmpty()
                                ? q.display : q.text);
                if (q.attachments != null
                        && !q.attachments.isEmpty()) {
                    label += "  [" + q.attachments.size()
                            + " attachment(s)]";
                }
                if (label.length() > 90) {
                    label = label.substring(0, 90) + "…";
                }
                TextView chip = new TextView(this);
                chip.setText(label);
                chip.setTextColor(Color.WHITE);
                chip.setTextSize(13);
                chip.setBackground(card(
                        Color.parseColor("#0C3224"), 999,
                        Color.parseColor("#14664A")));
                chip.setPadding(dp(14), dp(8), dp(14), dp(8));
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams
                                        .MATCH_PARENT,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT);
                lp.bottomMargin = dp(6);
                chip.setLayoutParams(lp);
                chip.setContentDescription("Queued message "
                        + (i + 1) + ". Long-press to remove.");
                chip.setOnLongClickListener(v -> {
                    if (index < messageQueue.size()) {
                        messageQueue.remove(index);
                        refreshQueueUi();
                        Toast.makeText(this,
                                "Queued message removed",
                                Toast.LENGTH_SHORT).show();
                    }
                    return true;
                });
                queueLayout.addView(chip);
            }
        });
    }

    private void drainMessageQueue() {
        if (busy || drainingQueue || messageQueue.isEmpty()) {
            return;
        }
        drainingQueue = true;
        try {
            QueuedMessage q = messageQueue.remove(0);
            refreshQueueUi();
            sendMessageInternal(q.text,
                    q.attachments == null
                            ? new ArrayList<>() : q.attachments,
                    q.display);
        } finally {
            drainingQueue = false;
        }
    }

    private void sendMessage() {
        String text = input.getText().toString().trim();
        if (busy && !isAllowedWhileBusySlash(text)) {
            if (text.isEmpty() && pendingAttachments.isEmpty()) {
                return;
            }
            QueuedMessage q = new QueuedMessage();
            q.text = text;
            q.display = displayOverride;
            displayOverride = null;
            q.attachments = new ArrayList<>(pendingAttachments);
            pendingAttachments.clear();
            refreshAttachRow();
            input.setText("");
            messageQueue.add(q);
            refreshQueueUi();
            Toast.makeText(this, "Queued ("
                    + messageQueue.size()
                    + ") — sends when agent is idle",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        List<Attachment> attached =
                new ArrayList<>(pendingAttachments);
        pendingAttachments.clear();
        refreshAttachRow();
        String disp = displayOverride;
        displayOverride = null;
        sendMessageInternal(text, attached, disp);
    }

    private void sendMessageInternal(String text,
            List<Attachment> attached, String dispOverride) {
        if (handleSlashCommand(text)) return;
        if ((text.isEmpty() && attached.isEmpty()) || busy) {
            if (busy && (!text.isEmpty()
                    || !attached.isEmpty())) {
                QueuedMessage q = new QueuedMessage();
                q.text = text;
                q.display = dispOverride;
                q.attachments = attached;
                messageQueue.add(q);
                refreshQueueUi();
            }
            return;
        }
        if (!checkDailyLimit()) return;
        if (prefs().getString("api_key", "").isEmpty()) {
            showSettings();
            Toast.makeText(this, "Enter your API key first", Toast.LENGTH_LONG).show();
            return;
        }
        removeResumeCard();
        input.setText("");
        StringBuilder display = new StringBuilder(
                dispOverride != null ? dispOverride : text);
        StringBuilder forAgent = new StringBuilder(text);
        for (Attachment a : attached) {
            if (display.length() > 0) display.append("\n");
            display.append("[attached: ").append(a.name).append("]");
            if (forAgent.length() > 0) forAgent.append("\n");
            forAgent.append("[Attached file saved in Ubuntu at ")
                    .append(a.guestPath).append(" (").append(a.mime)
                    .append("). Read/process it with your tools if needed.]");
        }
        final long userTs = System.currentTimeMillis();
        addBubble("user", display.toString(), userTs, null);
        if ("New chat".equals(currentChatTitle)
                && !display.toString().trim().isEmpty()) {
            String t = display.toString().trim()
                    .replace("\n", " ");
            currentChatTitle = t.length() > 42
                    ? t.substring(0, 42) + "…" : t;
        }
        try {
            boolean hasImages = false;
            lastSendHadImage = false;
            for (Attachment a : attached) {
                if (a.imageDataUrl != null
                        || (a.frameDataUrls != null
                            && !a.frameDataUrls.isEmpty())) {
                    hasImages = true;
                    lastSendHadImage = true;
                }
            }
            if (!hasImages) {
                history.put(new JSONObject().put("role", "user")
                        .put("_ts", userTs)
                        .put("content", forAgent.toString()));
            } else {
                JSONArray parts = new JSONArray();
                parts.put(new JSONObject().put("type", "text")
                        .put("text", forAgent.toString()));
                for (Attachment a : attached) {
                    if (a.imageDataUrl != null) {
                        parts.put(imagePart(a.imageDataUrl));
                    }
                    if (a.frameDataUrls != null) {
                        for (String frame : a.frameDataUrls) {
                            parts.put(imagePart(frame));
                        }
                    }
                }
                history.put(new JSONObject().put("role", "user")
                        .put("_ts", userTs)
                        .put("content", parts));
            }
            pendingUserHistoryIndex = history.length() - 1;
        } catch (Exception ignored) { }
        taskLocalLang = AgentVoice.usesLocalLanguage(text);
        currentTurnText = text;
        boolean onlyImages = !attached.isEmpty();
        for (Attachment a : attached) {
            if (a.imageDataUrl == null
                    && (a.frameDataUrls == null
                            || a.frameDataUrls.isEmpty())) {
                onlyImages = false;
            }
        }
        // Unified chat: light questions get a small plain
        // request; tool tasks run the agent in this chat.
        currentTurnLight = "plan".equals(agentMode())
                || (!RequestShrink.looksLikeTask(text)
                        && (attached.isEmpty() || onlyImages));
        LiveCodeStore.beginTask(display.toString(),
                taskLocalLang);
        AgentSounds.start();
        narrate("Okay, working on it.",
                "Baik, saya buat sekarang.", true);
        busy = true;
        startWorkService();
        cancelled = false;
        PROCESS_BUSY.set(true);
        savedAgentIndex = selectedAgentIndex;
        savedToolsChecked = toolsCheck.isChecked();
        savedMcpChecked = mcpCheck.isChecked();
        currentActivity = "Starting…";
        sendButton.setText("■");
        saveState(true);
        new Thread(this::agentLoop).start();
    }

    private void agentLoop() {
        boolean failed = false;
        String failureTitle = null;
        loopStartMs = System.currentTimeMillis();
        turnInTokens = 0;
        turnOutTokens = 0;
        turnGenMs = 0;
        turnEstimate = false;
        turnCounted = false;
        lastAssistantMeta = null;
        lastAssistantMsg = null;
        boolean light = currentTurnLight;
        int agentIndex = light ? 1 : 0;
        JSONObject customAgent = light ? null
                : activeCustomAgent();
        boolean useTools = !light && toolsCheck.isChecked()
                && (customAgent != null
                        ? customAgent.optBoolean("tools", true)
                        : true);
        JSONArray extraTools = null;
        if (!light && mcpCheck.isChecked()
                && RequestShrink.relevantTools(
                        currentTurnText, true)
                        .contains("mcp_tool")) {
            try {
                extraTools = ensureMcpTools();
            } catch (Exception e) {
                addBubble("error", "MCP server failed to start: " + e.getMessage());
            }
        }
        try {
            for (int step = 0; step < 8 && !cancelled; step++) {
                JSONArray msgs = new JSONArray();
                String systemPrompt = customAgent != null
                        ? customAgent.optString("prompt",
                                "You are a helpful AI agent.")
                        : SYSTEM_PROMPTS[agentIndex];
                String custom = prefs().getString(
                        "custom_prompt_" + agentIndex, "")
                        .trim();
                if (!custom.isEmpty()) {
                    systemPrompt += "\n\nUser's extra "
                            + "instructions for this agent: "
                            + custom;
                }
                systemPrompt += LANGUAGE_RULE
                        + ReplyLanguage.hint(
                                currentTurnText);
                // Identity in EVERY request: compact for
                // light chat, full for agent turns and
                // capability/self questions.
                if (!light || MdroidKnowledge
                        .isCapabilityQuestion(
                                currentTurnText)) {
                    systemPrompt += MdroidKnowledge.text(this);
                } else {
                    systemPrompt += MdroidKnowledge
                            .compact(this);
                }
                if (useTools) {
                    systemPrompt += skillsPromptSection();
                }
                msgs.put(new JSONObject().put("role", "system")
                        .put("content", systemPrompt));
                // Context length: send only the newest N
                // history messages (system prompt always kept).
                int contextMax = prefs().getInt(
                        "context_messages", 80);
                if (light) {
                    contextMax = Math.min(contextMax, 20);
                }
                int from = contextMax > 0
                        ? Math.max(0, history.length()
                                - contextMax) : 0;
                // Never start mid tool-exchange: a tool result
                // whose assistant tool_call was trimmed is
                // rejected by strict providers.
                while (from < history.length()
                        && "tool".equals(history
                                .getJSONObject(from)
                                .optString("role"))) {
                    from++;
                }
                for (int i = from; i < history.length(); i++) {
                    JSONObject orig = history.getJSONObject(i);
                    JSONObject copy = new JSONObject(
                            orig.toString());
                    Object content = copy.opt("content");
                    if (content instanceof String) {
                        boolean toolMsg = "tool".equals(
                                copy.optString("role"));
                        boolean old = i < history.length() - 6;
                        int max = toolMsg
                                ? RequestShrink.TOOL_OUTPUT_MAX
                                : old ? RequestShrink
                                        .OLD_MESSAGE_MAX
                                        : 20000;
                        String text = (String) content;
                        if ("assistant".equals(
                                copy.optString("role"))
                                && ToolMarkup.hasMarkup(text)) {
                            text = ToolMarkup.parse(text)
                                    .cleanText;
                        }
                        copy.put("content",
                                RequestShrink.compress(
                                        text, max));
                    }
                    msgs.put(copy);
                }
                // Hard character budget: drop oldest turns
                // (never system, never the newest exchange)
                // so the provider does not answer 503 for a
                // huge request. Stored history is untouched.
                int budget = light
                        ? RequestShrink.LIGHT_CHAR_BUDGET
                        : RequestShrink.AGENT_CHAR_BUDGET;
                while (msgs.length() > 4
                        && msgs.toString().length() > budget) {
                    msgs.remove(1);
                    while (msgs.length() > 4 && "tool".equals(
                            msgs.getJSONObject(1)
                                    .optString("role"))) {
                        msgs.remove(1);
                    }
                }
                JSONObject resp;
                currentActivity = "Thinking / waiting for the model reply";
                View thinking = showThinking();
                try {
                    resp = callApiWithRetry(msgs, useTools, extraTools);
                } catch (ApiException e) {
                    if (useTools && e.status == 400
                            && !lastSendHadImage) {
                        // Provider may not support tool calling: retry as chat.
                        useTools = false;
                        addBubble("system", "This provider/model rejected tool "
                                + "calling, continuing as plain chat.");
                        resp = callApiWithRetry(msgs, false, null);
                    } else {
                        throw e;
                    }
                } finally {
                    hideThinking(thinking);
                }
                JSONObject message = resp.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message");
                normalizeMarkupToolCalls(message);
                final long assistantTs =
                        System.currentTimeMillis();
                try {
                    message.put("_ts", assistantTs);
                } catch (Exception ignored) { }
                lastAssistantMsg = message;
                history.put(message);
                saveState(true);
                String content = message.isNull("content")
                        ? "" : message.optString("content", "");
                if (!content.trim().isEmpty()) {
                    addBubble("assistant", content,
                            assistantTs, null);
                    showMentionedMedia(content);
                    showLocalWebButton(content);
                    if (prefs().getBoolean("tts_enabled",
                            false)) {
                        speakText(content);
                    }
                }
                JSONArray toolCalls = message.optJSONArray("tool_calls");
                if ((toolCalls == null || toolCalls.length() == 0)
                        && content.trim().isEmpty()
                        && !cancelled) {
                    // Never silent: empty model reply, most
                    // often an image sent to a text-only model.
                    addBubble("error", lastSendHadImage
                            ? "This model cannot read images, "
                              + "or it returned an empty reply. "
                              + "Pick a vision model in "
                              + "Settings, AI Provider, or send "
                              + "text only, then try again."
                            : "The model returned an empty "
                              + "reply. Try again, or pick "
                              + "another model in Settings, "
                              + "AI Provider.");
                }
                if (toolCalls == null || toolCalls.length() == 0) break;
                for (int i = 0; i < toolCalls.length(); i++) {
                    JSONObject call = toolCalls.getJSONObject(i);
                    String result = handleToolCall(call);
                    history.put(new JSONObject()
                            .put("role", "tool")
                            .put("tool_call_id", call.optString("id", "call_" + i))
                            .put("content", result));
                    saveState(true);
                }
            }
        } catch (Exception e) {
            failed = true;
            if (e instanceof ApiException) {
                int status = ((ApiException) e).status;
                failureTitle = (status == 429 || status >= 500)
                        ? "Provider busy (HTTP " + status + ")"
                        : "Provider error (HTTP " + status + ")";
            } else {
                failureTitle = "Task interrupted";
            }
            // User pressed Stop: the Stopping bubble already
            // explains it; no error bubble / Resume card.
            if (!cancelled) {
                addBubble("error", ProviderErrors.cleanException(e));
            }
        } finally {
            showNewOutputMedia();
            stripHistoryImages();
            busy = false;
                stopWorkService();
            PROCESS_BUSY.set(false);
            Notifier.cancel(this, Notifier.ID_APPROVAL);
            prefs().edit().putString("agent_last_activity",
                    failed ? "Last task: error"
                            : cancelled ? "Last task: stopped"
                                    : "Last task: done")
                    .apply();
            if (!resumed) {
                if (cancelled) {
                    Notifier.notify(this, Notifier.ID_AGENT,
                            "⏹ Agent stopped",
                            "The task was stopped before it "
                                    + "finished. Tap to see where "
                                    + "it got to.",
                            AiAgentActivity.class);
                } else if (failed) {
                    Notifier.notify(this, Notifier.ID_AGENT,
                            "⚠ Agent hit an error",
                            "The task did not complete. "
                                    + "Tap to see the error.",
                            AiAgentActivity.class);
                } else {
                    Notifier.notify(this, Notifier.ID_AGENT,
                            "🤖 Agent finished",
                            "Your agent completed its task. "
                                    + "Tap to see the result.",
                            AiAgentActivity.class);
                }
            }
            currentActivity = "Idle";
            currentProcess = null;
            if (cancelled) {
                AgentSounds.stop();
                narrate("Okay, stopped.",
                        "Baik, saya berhenti.", true);
            } else if (failed) {
                AgentSounds.error();
                narrate("Sorry, there was a problem. "
                                + "I stopped.",
                        "Maaf, ada masalah. Saya berhenti.",
                        true);
            } else {
                AgentSounds.done();
                narrate("Done.", "Siap.", true);
            }
            LiveCodeStore.finish(!failed, cancelled);
            // Final time + token stats under the last
            // assistant answer, persisted in history.
            if (turnCounted && lastAssistantMsg != null) {
                String stats = ChatMeta.statsLine(
                        lastAssistantMsg.optLong("_ts",
                                System.currentTimeMillis()),
                        System.currentTimeMillis()
                                - loopStartMs,
                        turnGenMs > 0 ? turnGenMs
                                : System.currentTimeMillis()
                                        - loopStartMs,
                        turnInTokens, turnOutTokens,
                        turnEstimate);
                try {
                    lastAssistantMsg.put("_stats", stats);
                } catch (Exception ignored) { }
                final TextView meta = lastAssistantMeta;
                if (meta != null) {
                    runOnUiThread(() -> meta.setText(stats));
                }
            }
            saveState(false);
            runOnUiThread(() -> sendButton.setText("↑"));
            if (failed && !cancelled && failureTitle != null) {
                showResumeCard(failureTitle);
            }
        }
    }

    /** Approval mode: ask (default) / auto-safe (read-only-ish
     *  commands auto-approved, MCP always asks) / approve-all. */
    private boolean approvalNeeded(String command,
                                   boolean isMcp) {
        String mode = prefs().getString("approval_mode", "ask");
        if ("approve-all".equals(mode)) return false;
        if (isMcp || !"auto-safe".equals(mode)) return true;
        return !isSafeCommand(command);
    }

    private boolean isSafeCommand(String command) {
        if (command == null) return false;
        String c = command.trim();
        if (c.isEmpty()) return false;
        // Any chaining/backgrounding/redirection/substitution:
        // ask. A single & backgrounds and chains just like &&,
        // and $VAR/${...} can smuggle arguments, so both count.
        if (c.contains(";") || c.contains("&")
                || c.contains("|") || c.contains(">")
                || c.contains("<") || c.contains("`")
                || c.contains("$") || c.contains("\n")
                || c.contains("\r") || c.contains("(")
                || c.contains(")") || c.contains("'")
                || c.contains("\"") || c.contains("\\")) {
            // Quotes/backslash too: find '-exec' would slip
            // past the token checks below once the shell
            // strips the quotes.
            return false;
        }
        String[] tokens = c.split("\\s+");
        String first = tokens[0];
        String base = first.substring(
                first.lastIndexOf('/') + 1);
        // Basename alone is not trust: /tmp/ls or ./cat could
        // be a planted executable. Only bare names (PATH) or
        // the system bin dirs count.
        if (!first.equals(base)
                && !first.equals("/usr/bin/" + base)
                && !first.equals("/bin/" + base)
                && !first.equals("/usr/sbin/" + base)
                && !first.equals("/sbin/" + base)) {
            return false;
        }
        // Read-only is not harmless for secrets: output goes
        // back to the model provider. Ask first for these.
        String lower = c.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains(".ssh") || lower.contains("shadow")
                || lower.contains(".mcp-servers")
                || lower.contains("/proc/")
                || lower.contains("id_rsa")
                || lower.contains(".env")
                || lower.contains("shared_prefs")) {
            return false;
        }
        // Read-only commands whose flags cannot write or execute.
        // Deliberately no "--help/--version" fallback for other
        // commands: "python3 script.py --help" still runs the
        // script, so that shortcut approved arbitrary code.
        switch (base) {
            case "ls": case "cat": case "echo": case "pwd":
            case "whoami": case "df": case "free": case "ps":
            case "head": case "tail": case "grep":
            case "date": case "uname": case "id":
            case "which": case "stat": case "du": case "wc":
            case "uptime": case "lsblk":
                // date/hostname can also SET values; see below.
                if ("date".equals(base)) {
                    for (String t : tokens) {
                        if (t.equals("-s")
                                || t.startsWith("--set")) {
                            return false;
                        }
                    }
                }
                return true;
            case "hostname":
                // Bare hostname prints; an argument sets it.
                return tokens.length == 1
                        || tokens[1].startsWith("-");
            case "env":
            case "printenv":
                // "env" alone prints; "env FOO=bar cmd" and
                // "env cmd" EXECUTE cmd. Only allow assignments
                // and options with no command after them.
                for (int i = 1; i < tokens.length; i++) {
                    String t = tokens[i];
                    if (t.startsWith("-")) continue;
                    if (t.matches("[A-Za-z_][A-Za-z0-9_]*=.*")
                            && "env".equals(base)) {
                        continue;
                    }
                    // printenv NAME reads one variable: safe.
                    if ("printenv".equals(base)
                            && t.matches(
                                    "[A-Za-z_][A-Za-z0-9_]*")) {
                        continue;
                    }
                    return false;
                }
                return true;
            case "find":
                if (c.contains("*") || c.contains("?")
                        || c.contains("[")) return false;
                // find can execute (-exec/-ok), delete, and
                // write files (-fprint/-fprintf/-fls).
                for (String t : tokens) {
                    if (t.equals("-exec") || t.equals("-execdir")
                            || t.equals("-ok")
                            || t.equals("-okdir")
                            || t.equals("-delete")
                            || t.startsWith("-fprint")
                            || t.startsWith("-fprintf")
                            || t.equals("-fls")) {
                        return false;
                    }
                }
                return true;
            case "file":
                // -C/--compile writes a .mgc file.
                for (String t : tokens) {
                    if (t.equals("-C")
                            || t.startsWith("--compile")) {
                        return false;
                    }
                }
                return true;
            case "tree":
                // -o writes the listing to a file.
                for (String t : tokens) {
                    if (t.equals("-o")
                            || t.startsWith("-o")) {
                        return false;
                    }
                }
                return true;
            case "ip":
                // Only read-only show/list forms; "ip link
                // set", "ip addr add/del" change the network.
                if (tokens.length == 1) return true;
                String sub = tokens[1];
                if (sub.equals("-br") || sub.equals("-brief")
                        || sub.equals("-4") || sub.equals("-6")
                        || sub.equals("-s")
                        || sub.equals("-statistics")) {
                    sub = tokens.length > 2 ? tokens[2] : "";
                }
                if (!(sub.equals("addr") || sub.equals("address")
                        || sub.equals("link")
                        || sub.equals("route")
                        || sub.equals("neigh")
                        || sub.equals("rule"))) {
                    return false;
                }
                for (String t : tokens) {
                    if (t.equals("add") || t.equals("del")
                            || t.equals("delete")
                            || t.equals("set")
                            || t.equals("flush")
                            || t.equals("change")
                            || t.equals("replace")) {
                        return false;
                    }
                }
                return true;
            default:
                return false;
        }
    }

    /** Some providers emit tool calls as text markup
     *  (DSML invoke etc.) instead of structured tool_calls.
     *  Convert to real tool calls and strip the markup so
     *  it never shows in a bubble; approval flow and the
     *  agent loop then run exactly as for native calls. */
    static void normalizeMarkupToolCalls(JSONObject message) {
        try {
            String content = message.isNull("content") ? ""
                    : message.optString("content", "");
            // Repair structured calls too: JSON-null delta
            // pieces may have corrupted name/id/arguments.
            JSONArray existing =
                    message.optJSONArray("tool_calls");
            if (existing != null) {
                for (int i = 0; i < existing.length(); i++) {
                    JSONObject call =
                            existing.optJSONObject(i);
                    if (call == null) continue;
                    if (call.isNull("id")
                            || call.optString("id", "")
                                    .isEmpty()
                            || "null".equals(call
                                    .optString("id", ""))) {
                        call.put("id", "call_" + i);
                    }
                    JSONObject fn =
                            call.optJSONObject("function");
                    if (fn != null) {
                        fn.put("name", ToolMarkup
                                .cleanToolName(fn.isNull("name")
                                        ? "" : fn.optString(
                                                "name", "")));
                        if (fn.isNull("arguments")) {
                            fn.put("arguments", "{}");
                        }
                    }
                }
            }
            if (!ToolMarkup.hasMarkup(content)) return;
            ToolMarkup.Result r = ToolMarkup.parse(content);
            message.put("content", r.cleanText);
            if (r.calls.isEmpty()) return;
            JSONArray arr = message.optJSONArray("tool_calls");
            if (arr == null) {
                arr = new JSONArray();
                message.put("tool_calls", arr);
            }
            for (int i = 0; i < r.calls.size(); i++) {
                ToolMarkup.Call c = r.calls.get(i);
                arr.put(new JSONObject()
                        .put("id", "call_markup_"
                                + System.currentTimeMillis()
                                + "_" + i)
                        .put("type", "function")
                        .put("function", new JSONObject()
                                .put("name", c.name)
                                .put("arguments",
                                        c.argumentsJson)));
            }
            LogBuffer.log("agent", "Markup tool calls converted: "
                    + r.calls.size());
        } catch (Exception ignored) { }
    }

    private String handleToolCall(JSONObject call) {
        try {
            JSONObject fn = call.getJSONObject("function");
            String name = ToolMarkup.cleanToolName(
                    fn.isNull("name") ? ""
                            : fn.optString("name", ""));
            JSONObject args = new JSONObject(
                    fn.isNull("arguments") ? "{}"
                            : fn.optString("arguments", "{}"));
            if (name.startsWith("mcp__")) {
                McpClient owner = mcpToolOwners.get(name);
                String toolName = mcpToolNames.get(name);
                if (owner == null || toolName == null) {
                    return "MCP tool not connected anymore: " + name;
                }
                currentActivity = "Waiting for your approval: MCP "
                        + toolName;
                if (approvalNeeded(toolName, true)
                        && !askApproval(
                                "Agent wants to use MCP tool:",
                                toolName + "\n"
                                        + args.toString())) {
                    addBubble("system", "MCP tool rejected: " + toolName);
                    return "The user rejected this MCP tool call.";
                }
                currentActivity = "Using MCP tool: " + toolName;
                String serverName = "MCP";
                for (Map.Entry<String, McpClient> e
                        : mcpClients.entrySet()) {
                    if (e.getValue() == owner) {
                        serverName = e.getKey();
                        break;
                    }
                }
                addBubble("tool", "MCP " + serverName
                        + " \u00b7 " + toolName + " "
                        + args.toString());
                AgentSounds.tool();
                LiveCodeStore.step(taskLocalLang
                        ? "Guna tool MCP" : "Using MCP tool",
                        "Running");
                String result = owner.callTool(toolName, args);
                LiveCodeStore.terminal("MCP " + toolName,
                        result.length() > 2000
                                ? result.substring(0, 2000)
                                : result);
                addBubble("tool", result);
                return result.length() > 8000
                        ? result.substring(0, 8000) + "\n…(truncated)" : result;
            }
            if ("open_local_web".equals(name)) {
                String target = args.optString("path", "");
                if (target.trim().isEmpty()) {
                    target = args.optString("url", "");
                }
                String url = LocalWebUrl.normalize(target);
                if (url == null) {
                    return "Refused: open_local_web only opens "
                            + "localhost pages (127.0.0.1/localhost) "
                            + "or files under /root/output. "
                            + "Give a path like "
                            + "/root/output/speedtest.html.";
                }
                addBubble("tool", "open_local_web " + url);
                AgentSounds.tool();
                LiveCodeStore.step(taskLocalLang
                        ? "Buka Local Web" : "Opening Local Web",
                        "Running");
                runOnUiThread(() -> {
                    Intent intent = new Intent(this,
                            LocalWebActivity.class);
                    intent.putExtra("url", url);
                    startActivity(intent);
                });
                return "Opened Local Web at " + url
                        + " (server auto-starts if needed). "
                        + "Tell the user briefly it is open; "
                        + "do not tell them to tap anything.";
            }
            if ("read_file".equals(name)) {
                String path = args.optString("path", "");
                addBubble("tool", "read_file " + path);
                AgentSounds.tool();
                LiveCodeStore.step(taskLocalLang
                        ? "Baca " + baseName(path)
                        : "Reading " + baseName(path),
                        "Running");
                String out = runUbuntuCommand(
                        "head -c 8000 -- '" + path.replace("'", "")
                        + "' 2>&1");
                LiveCodeStore.fileRead(path,
                        readHostFile(path));
                return out;
            }
            if ("search_code".equals(name)) {
                String q = args.optString("query", "");
                String dir = args.optString("path", "/root");
                if (dir.isEmpty()) dir = "/root";
                addBubble("tool", "search_code " + q);
                AgentSounds.tool();
                LiveCodeStore.step(taskLocalLang
                        ? "Cari dalam code"
                        : "Searching code", "Running");
                return runUbuntuCommand("grep -rn -- '"
                        + q.replace("'", "") + "' '"
                        + dir.replace("'", "")
                        + "' 2>/dev/null | head -60");
            }
            if ("web_fetch".equals(name)) {
                String url = args.optString("url", "");
                addBubble("tool", "web_fetch " + url);
                AgentSounds.tool();
                LiveCodeStore.step(taskLocalLang
                        ? "Ambil dari web" : "Fetching web",
                        "Running");
                return runUbuntuCommand("curl -fsSL --max-time 25 '"
                        + url.replace("'", "")
                        + "' | sed -e 's/<[^>]*>/ /g' | head -c 6000");
            }
            if ("write_file".equals(name) || "edit_file".equals(name)) {
                String path = args.optString("path", "");
                String detail = "write_file".equals(name)
                        ? path + "\n" + args.optString("content", "")
                        : path + "\n- " + args.optString("old_text", "")
                                + "\n+ " + args.optString("new_text", "");
                if (approvalNeeded(path, true)
                        && !askApproval("Agent wants to "
                                + ("write_file".equals(name)
                                        ? "write file:" : "edit file:"),
                                detail)) {
                    return "The user rejected this file change.";
                }
                addBubble("tool", name + " " + path);
                AgentSounds.tool();
                boolean writing = "write_file".equals(name);
                LiveCodeStore.step(taskLocalLang
                        ? (writing ? "Tulis " : "Edit ")
                                + baseName(path)
                        : (writing ? "Writing " : "Editing ")
                                + baseName(path), "Running");
                narrate((writing ? "Writing " : "Editing ")
                                + baseName(path) + ".",
                        (writing ? "Saya tulis "
                                : "Saya edit ")
                                + baseName(path) + ".",
                        false);
                String beforeContent = readHostFile(path);
                String afterContent;
                if (writing) {
                    afterContent = args.optString(
                            "content", "");
                } else {
                    String oldText = args.optString(
                            "old_text", "");
                    String newText = args.optString(
                            "new_text", "");
                    afterContent = beforeContent.contains(
                            oldText)
                            ? beforeContent.replace(oldText,
                                    newText)
                            : beforeContent;
                }
                String b64;
                if ("write_file".equals(name)) {
                    b64 = android.util.Base64.encodeToString(
                            args.optString("content", "")
                                    .getBytes(StandardCharsets.UTF_8),
                            android.util.Base64.NO_WRAP);
                    String writeOut = runUbuntuCommand(
                            "mkdir -p \"$(dirname '"
                            + path.replace("'", "")
                            + "')\" && echo '"
                            + b64 + "' | base64 -d > '"
                            + path.replace("'", "")
                            + "' && ls -l '"
                            + path.replace("'", "") + "'");
                    LiveCodeStore.fileChanged(path,
                            beforeContent, afterContent);
                    LiveCodeStore.terminal(
                            "write_file " + path, writeOut);
                    return writeOut;
                }
                String oldB64 = android.util.Base64.encodeToString(
                        args.optString("old_text", "")
                                .getBytes(StandardCharsets.UTF_8),
                        android.util.Base64.NO_WRAP);
                String newB64 = android.util.Base64.encodeToString(
                        args.optString("new_text", "")
                                .getBytes(StandardCharsets.UTF_8),
                        android.util.Base64.NO_WRAP);
                String editOut = runUbuntuCommand(
                        "python3 - <<'PYEOF'\n"
                        + "import base64,sys\n"
                        + "p='" + path.replace("'", "") + "'\n"
                        + "old=base64.b64decode('" + oldB64
                        + "').decode()\n"
                        + "new=base64.b64decode('" + newB64
                        + "').decode()\n"
                        + "s=open(p).read()\n"
                        + "n=s.count(old)\n"
                        + "print('matches',n)\n"
                        + "sys.exit(1) if n!=1 else None\n"
                        + "open(p,'w').write(s.replace(old,new,1))\n"
                        + "print('edited',p)\nPYEOF");
                if (editOut != null
                        && editOut.contains("edited")) {
                    LiveCodeStore.fileChanged(path,
                            beforeContent, afterContent);
                }
                LiveCodeStore.terminal(
                        "edit_file " + path, editOut);
                return editOut;
            }
            if ("sub_agent".equals(name)) {
                String task = args.optString("task", "");
                addBubble("tool", "sub_agent " + task);
                return "Sub-agent task queued for the team: " + task
                        + ". Continue with the main plan and use "
                        + "/team in chat for a full team run.";
            }
            if ("mcp_tool".equals(name)) {
                return "Use the connected MCP tool directly by its "
                        + "mcp__ name. Requested: "
                        + args.optString("name", "");
            }
            if (!"run_command".equals(name)
                    && !"run_bash".equals(name)) {
                return "Unknown tool: " + name;
            }
            String command = args.optString("command", "");
            if (command.trim().isEmpty()) return "Empty command.";
            String localWebBlock =
                    LocalWebGuard.blockedGuidance(command);
            if (localWebBlock != null) {
                // Local Web owns local servers; do not run
                // or ask approval for a doomed server
                // start/check. The guidance goes back to
                // the agent as the tool result.
                addBubble("tool", "$ " + command);
                return localWebBlock;
            }
            if (!RootfsInstaller.isInstalled(this)) {
                addBubble("error", "Ubuntu is not installed yet. Open the "
                        + "Mdroid AI once first.");
                return "Ubuntu rootfs not installed yet.";
            }
            currentActivity = "Waiting for your approval to run a command";
            if (approvalNeeded(command, false)
                    && !askApproval(
                            "Agent wants to run in Ubuntu:",
                            command)) {
                String[] rejLines = command.split("\n", -1);
                addBubble("system", "Command rejected: "
                        + capLine(rejLines[0])
                        + (rejLines.length > 1
                                ? " \u22ef " + (rejLines.length - 1)
                                        + " more lines" : ""));
                return "The user rejected this command. Do not run it. "
                        + "Ask what they would prefer instead.";
            }
            String firstLine = command.split("\n")[0];
            currentActivity = "Running: $ " + (firstLine.length() > 90
                    ? firstLine.substring(0, 90) + "…" : firstLine);
            addBubble("tool", "$ " + command);
            AgentSounds.tool();
            String lowCmd = command.toLowerCase(
                    java.util.Locale.ROOT);
            boolean installing = lowCmd.contains(
                    "apt-get install")
                    || lowCmd.contains("apt install")
                    || lowCmd.contains("pip install")
                    || lowCmd.contains("pip3 install")
                    || lowCmd.contains("npm install")
                    || lowCmd.contains("npm i ");
            boolean testing = lowCmd.contains("test")
                    || lowCmd.startsWith("python")
                    || lowCmd.startsWith("node");
            LiveCodeStore.step(taskLocalLang
                    ? (installing ? "Install pakej"
                            : testing ? "Run test"
                                    : "Jalankan command")
                    : (installing ? "Installing packages"
                            : testing ? "Running test"
                                    : "Running command"),
                    "Running");
            narrate(installing
                            ? "Installing what is needed."
                            : "Running a command.",
                    installing
                            ? "Saya install yang perlu."
                            : "Saya jalankan command.",
                    false);
            String output = runUbuntuCommand(command);
            LiveCodeStore.terminal(command,
                    output.length() > 6000
                            ? output.substring(0, 6000)
                            : output);
            return output.length() > 8000
                    ? output.substring(0, 8000) + "\n…(truncated)" : output;
        } catch (Exception e) {
            return "Tool error: " + e.getMessage();
        }
    }

    private boolean askApproval(String title, String command)
            throws InterruptedException {
        AgentSounds.approval();
        narrate("I need your approval.",
                "Saya perlukan approval awak.", true);
        LiveCodeStore.step(taskLocalLang
                ? "Perlu approval" : "Approval needed",
                "Running");
        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean approved = new AtomicBoolean(false);
        AtomicReference<AlertDialog> dialogRef =
                new AtomicReference<>();
        runOnUiThread(() -> {
            // Modern approval card: icon + title, command in a
            // terminal-style code box, pill actions.
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(gradient(
                    Color.parseColor("#08241A"),
                    Color.parseColor("#041A12"), 24, false));
            box.setPadding(dp(20), dp(18), dp(20), dp(16));
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            ImageView iconView = new ImageView(this);
            iconView.setImageBitmap(Icons.bitmap("shield",
                    dp(26), Color.WHITE));
            iconView.setScaleType(
                    ImageView.ScaleType.CENTER_INSIDE);
            iconView.setPadding(dp(10), dp(10), dp(10),
                    dp(10));
            iconView.setBackground(gradient(
                    Color.parseColor("#00C98A"),
                    Color.parseColor("#5CFFC4"), 999, true));
            head.addView(iconView,
                    new LinearLayout.LayoutParams(dp(46),
                            dp(46)));
            LinearLayout titles = new LinearLayout(this);
            titles.setOrientation(LinearLayout.VERTICAL);
            titles.setPadding(dp(12), 0, 0, 0);
            TextView t = new TextView(this);
            t.setText("Approval needed");
            t.setTextColor(Color.WHITE);
            t.setTextSize(18);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            titles.addView(t);
            TextView sub = new TextView(this);
            sub.setText(title);
            sub.setTextColor(Color.parseColor("#9AD8BE"));
            sub.setTextSize(13);
            titles.addView(sub);
            head.addView(titles,
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT, 1f));
            box.addView(head);
            String fullCommand = command == null ? "" : command;
            String[] lines = fullCommand.split("\n", -1);
            int lineCount = fullCommand.isEmpty() ? 0 : lines.length;
            int charCount = fullCommand.length();
            boolean longCommand = lineCount > 8 || charCount > 400;
            // Compact preview for long commands: first ~6 lines
            // (each capped) + a "more lines" line. No expand /
            // Show full button by design -- the popup stays
            // short and the buttons always fit. Long-press the
            // code box to copy the full command.
            LinearLayout codeBox = new LinearLayout(this);
            codeBox.setOrientation(LinearLayout.VERTICAL);
            codeBox.setPadding(dp(14), dp(12), dp(14), dp(12));
            codeBox.setBackground(card(
                    Color.parseColor("#03130C"), 16,
                    Color.parseColor("#14664A")));
            TextView code = new TextView(this);
            code.setTextColor(Color.parseColor("#9AD1A5"));
            code.setTypeface(Typeface.MONOSPACE);
            code.setTextSize(13.5f);
            if (longCommand) {
                StringBuilder preview = new StringBuilder();
                int shown = Math.min(6, lines.length);
                for (int i = 0; i < shown; i++) {
                    String line = lines[i];
                    if (line.length() > 60) {
                        line = line.substring(0, 60) + "\u2026";
                    }
                    if (i > 0) preview.append("\n");
                    preview.append(line);
                }
                code.setText(preview.toString());
            } else {
                code.setText(fullCommand);
                code.setTextIsSelectable(true);
            }
            codeBox.addView(code);
            if (longCommand) {
                TextView more = new TextView(this);
                int hidden = Math.max(0, lineCount - 6);
                more.setText(hidden > 0
                        ? "\u22ef " + hidden
                                + " more lines \u00b7 "
                                + charCount
                                + " chars total"
                                + " \u00b7 long-press"
                                + " to copy full"
                        : "\u22ef truncated \u00b7 "
                                + charCount
                                + " chars total"
                                + " \u00b7 long-press"
                                + " to copy full");
                more.setTextColor(
                        Color.parseColor("#5CFFC4"));
                more.setTypeface(Typeface.MONOSPACE);
                more.setTextSize(12.5f);
                more.setPadding(0, dp(6), 0, 0);
                codeBox.addView(more);
            }
            codeBox.setOnLongClickListener(v -> {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager)
                                getSystemService(
                                        CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(
                            android.content.ClipData
                                    .newPlainText("command",
                                            fullCommand));
                    Toast.makeText(this,
                            "Full command copied",
                            Toast.LENGTH_SHORT).show();
                }
                return true;
            });
            LinearLayout.LayoutParams codeLp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams
                                    .MATCH_PARENT,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT);
            codeLp.topMargin = dp(14);
            codeBox.setLayoutParams(codeLp);
            box.addView(codeBox);
            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setPadding(0, dp(16), 0, 0);
            AlertDialog[] holder = new AlertDialog[1];
            Button reject = new Button(this);
            reject.setText("Reject");
            reject.setAllCaps(false);
            reject.setTextColor(
                    Color.parseColor("#FF9A9A"));
            reject.setTextSize(15);
            UiFx.styleButton(reject, false);
            reject.setTextColor(Color.parseColor("#FF9A9A"));
            reject.setPadding(dp(18), dp(10), dp(18),
                    dp(10));
            reject.setMinWidth(0);
            reject.setMinimumWidth(0);
            reject.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                latch.countDown();
            });
            actions.addView(reject,
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT, 1f));
            Button run = new Button(this);
            run.setText("Run it");
            run.setAllCaps(false);
            run.setTextColor(Color.WHITE);
            run.setTextSize(15);
            run.setTypeface(Typeface.DEFAULT_BOLD);
            UiFx.styleButton(run, true);
            run.setPadding(dp(18), dp(10), dp(18), dp(10));
            run.setMinWidth(0);
            run.setMinimumWidth(0);
            run.setOnClickListener(v -> {
                approved.set(true);
                if (holder[0] != null) holder[0].dismiss();
                latch.countDown();
            });
            LinearLayout.LayoutParams runLp =
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams
                                    .WRAP_CONTENT, 1f);
            runLp.leftMargin = dp(10);
            actions.addView(run, runLp);
            box.addView(actions);
            AlertDialog dialog = new AlertDialog.Builder(this,
                    getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                    .setView(box)
                    // Back button = Reject (safe way out);
                    // outside taps still do not dismiss.
                    .setCancelable(true)
                    .setOnCancelListener(d -> latch.countDown())
                    .create();
            holder[0] = dialog;
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(
                        new android.graphics.drawable
                                .ColorDrawable(
                                        Color.TRANSPARENT));
            }
            dialog.setCanceledOnTouchOutside(false);
            dialogRef.set(dialog);
            dialog.show();
        });
        // Wait up to an hour: the approval notification is only
        // useful if the dialog is still there when the user taps
        // it. Notify once if the user leaves the app while the
        // dialog is waiting (not just if they were already away
        // when it appeared), and stop promptly on Stop.
        boolean notified = false;
        long deadline = System.currentTimeMillis()
                + TimeUnit.HOURS.toMillis(1);
        try {
            while (!latch.await(2, TimeUnit.SECONDS)) {
                if (cancelled) {
                    AlertDialog dialog = dialogRef.get();
                    if (dialog != null) {
                        runOnUiThread(dialog::dismiss);
                    }
                    return false;
                }
                if (!resumed && !notified) {
                    notified = true;
                    Notifier.notify(this, Notifier.ID_APPROVAL,
                            "✋ Agent needs your approval",
                            title + " " + (command.length() > 120
                                    ? command.substring(0, 120) + "…"
                                    : command),
                            AiAgentActivity.class);
                }
                if (System.currentTimeMillis() > deadline) {
                    AlertDialog dialog = dialogRef.get();
                    if (dialog != null) {
                        runOnUiThread(dialog::dismiss);
                    }
                    addBubble("system", "Approval timed out after "
                            + "1 hour — treated as rejected.");
                    return false;
                }
            }
            return approved.get();
        } finally {
            Notifier.cancel(this, Notifier.ID_APPROVAL);
        }
    }

    private ProcessBuilder ubuntuProcessBuilder(String command) {
        return UbuntuRunner.processBuilder(this, command);
    }

    private String runUbuntuCommand(String command) throws Exception {
        // pipefail: a piped command (cmd | tail) must report
        // the real failure, not tail's exit code 0.
        ProcessBuilder pb = ubuntuProcessBuilder(
                "set -o pipefail\n" + command);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        currentProcess = process;
        StringBuilder out = new StringBuilder();
        // Live output bubble, updated as lines arrive.
        final TextView[] liveView = new TextView[1];
        final java.util.concurrent.atomic.AtomicBoolean sawOutput =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        CountDownLatch uiLatch = new CountDownLatch(1);
        final LinearLayout[] liveCard = new LinearLayout[1];
        runOnUiThread(() -> {
            boolean compactDensity = "compact".equals(
                    prefs().getString("bubble_density",
                            "comfortable"));
            LinearLayout cardLayout = buildToolCard(
                    "Tool \u00b7 output",
                    detectToolFile(command), "running\u2026",
                    command, compactDensity);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            lp.rightMargin = dp(24);
            cardLayout.setLayoutParams(lp);
            chatLayout.addView(cardLayout);
            liveCard[0] = cardLayout;
            TextView t = (TextView)
                    cardLayout.findViewWithTag("toolCode");
            liveView[0] = t;
            animateDots(t, "running", () -> process.isAlive());
            uiLatch.countDown();
        });
        uiLatch.await(5, TimeUnit.SECONDS);
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sawOutput.set(true);
                    synchronized (out) {
                        if (out.length() < 20000) out.append(line).append('\n');
                    }
                    String snapshot;
                    synchronized (out) { snapshot = out.toString(); }
                    CharSequence shown = compactLiveText(snapshot);
                    runOnUiThread(() -> {
                        if (liveView[0] != null) liveView[0].setText(shown);
                        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
                    });
                }
            } catch (Exception ignored) { }
        });
        reader.start();
        int cmdTimeout = Math.max(10, prefs().getInt(
                "command_timeout", 600));
        boolean finished = process.waitFor(cmdTimeout,
                TimeUnit.SECONDS);
        String result;
        if (!finished) {
            process.destroyForcibly();
            reader.join(2000);
            synchronized (out) {
                result = out + "\n[command timed out after "
                        + cmdTimeout + "s and was killed]";
            }
            LogBuffer.log("Agent", "TIMEOUT",
                    "Command timed out after " + cmdTimeout
                    + "s: " + command);
        } else {
            reader.join(2000);
            synchronized (out) {
                result = out + "[exit code " + process.exitValue() + "]";
            }
            if (process.exitValue() != 0) {
                LogBuffer.log("Agent",
                        "exit " + process.exitValue(),
                        "Command failed: " + command);
            }
        }
        currentProcess = null;
        sawOutput.set(true);
        runOnUiThread(() -> {
            if (liveView[0] != null) {
                String[] split = splitExitPill(result);
                liveView[0].setText(split[0].trim().isEmpty()
                        ? "(no output)"
                        : compactToolText(split[0]));
                if (liveCard[0] != null) {
                    if (split[1] != null) {
                        LinearLayout body = (LinearLayout)
                                liveCard[0].findViewWithTag(
                                        "toolBody");
                        if (body != null) {
                            body.addView(exitPill(split[1],
                                    "1".equals(split[2])));
                        }
                    }
                    View copyBtn = liveCard[0]
                            .findViewWithTag("toolCopy");
                    if (copyBtn != null) {
                        copyBtn.setOnClickListener(v ->
                                copyToClipboard("tool output",
                                        result,
                                        "Full tool text copied"));
                    }
                    liveCard[0].setOnLongClickListener(v -> {
                        copyToClipboard("tool output", result,
                                "Full tool text copied");
                        return true;
                    });
                }
                chatScroll.post(() -> chatScroll.fullScroll(
                        View.FOCUS_DOWN));
            }
        });
        return result;
    }

    // ---- API ----

    private static class ApiException extends Exception {
        final int status;
        ApiException(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    /** Retries transient provider errors (429 / 5xx, e.g. 524
     *  timeout) a few times instead of killing the turn.
     *
     *  Thinking params differ by provider family and strict
     *  providers reject unknown fields with HTTP 400, so sending
     *  reasoning_effort AND thinking{...} together (v12.6) made
     *  thinking fail everywhere strict. Instead try one style at
     *  a time, remember the style that worked for this
     *  provider+model, and only fall back to no-thinking (with a
     *  notice) when every style is rejected. */
    private JSONObject callApiWithRetry(JSONArray messages,
            boolean useTools, JSONArray extraTools) throws Exception {
        SharedPreferences p = prefs();
        if (!p.getBoolean("thinking_enabled", false)) {
            return callApiTransient(messages, useTools,
                    extraTools, "none");
        }
        String level = p.getString("thinking_level", "medium");
        java.util.List<String> styles =
                new java.util.ArrayList<>();
        styles.add("effort");
        if ("xhigh".equals(level)) styles.add("effort_high");
        styles.add("thinking_obj");
        styles.add("none");
        String styleFor = p.getString("base_url", "") + "|"
                + p.getString("model", "");
        String known = styleFor.equals(p.getString(
                "thinking_style_for", ""))
                ? p.getString("thinking_style", "") : "";
        int start = styles.indexOf(known);
        if (start < 0) start = 0;
        ApiException last = null;
        for (int i = start; i < styles.size(); i++) {
            String style = styles.get(i);
            try {
                JSONObject resp = callApiTransient(messages,
                        useTools, extraTools, style);
                if (!style.equals(known)) {
                    p.edit().putString("thinking_style", style)
                            .putString("thinking_style_for",
                                    styleFor).apply();
                    Providers.syncActive(p);
                    if ("none".equals(style)) {
                        addBubble("system", "This provider/model "
                                + "rejected every thinking style "
                                + "(HTTP 400), so this chat "
                                + "continues without thinking. "
                                + "Turn Thinking off in Settings "
                                + "to hide the \uD83E\uDDE0 mark.");
                    } else if ("effort_high".equals(style)) {
                        addBubble("system", "This provider/model "
                                + "does not accept xhigh — using "
                                + "high for it instead.");
                    }
                }
                return resp;
            } catch (ApiException e) {
                last = e;
                if (e.status != 400
                        || i == styles.size() - 1) throw e;
                // 400: this style is not accepted here; silently
                // try the next one. If the 400 is really about
                // tools, every style fails and the caller's
                // plain-chat retry re-tests thinking cleanly.
            }
        }
        throw last;
    }

    /** One live system bubble for provider-busy retries,
     *  updated with the countdown instead of spamming a new
     *  bubble per attempt. Returns the view (may be null). */
    private TextView showRetryBubble(String text) {
        final TextView[] holder = new TextView[1];
        CountDownLatch latch = new CountDownLatch(1);
        runOnUiThread(() -> {
            TextView t = new TextView(this);
            t.setText(text);
            t.setTextSize(chatFontSize() - 1.5f);
            t.setTextColor(Color.parseColor("#D4D4D8"));
            t.setBackground(card(Color.parseColor("#08241A"), 16,
                    Color.parseColor("#14664A")));
            t.setPadding(dp(15), dp(11), dp(15), dp(11));
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(9);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            lp.leftMargin = dp(20);
            lp.rightMargin = dp(20);
            t.setLayoutParams(lp);
            chatLayout.addView(t);
            chatScroll.post(() ->
                    chatScroll.fullScroll(View.FOCUS_DOWN));
            holder[0] = t;
            latch.countDown();
        });
        try { latch.await(5, TimeUnit.SECONDS); }
        catch (Exception ignored) { }
        return holder[0];
    }

    private void hideRetryBubble(TextView t) {
        if (t == null) return;
        runOnUiThread(() -> chatLayout.removeView(t));
    }

    private JSONObject callApiTransient(JSONArray messages,
            boolean useTools, JSONArray extraTools, String style)
            throws Exception {
        ApiException last = null;
        // User setting is the max attempts (default 5 since
        // v14.5). Only provider-busy errors (429 / 5xx) retry;
        // 4xx client errors fail immediately.
        int maxAttempts = Math.max(1, Math.min(10,
                prefs().getInt("retry_count", 5)));
        int[] backoffSec = {5, 10, 20, 30};
        TextView retryBubble = null;
        try {
            for (int attempt = 1; attempt <= maxAttempts
                    && !cancelled; attempt++) {
                try {
                    JSONObject resp = callApi(messages, useTools,
                            extraTools, style);
                    hideRetryBubble(retryBubble);
                    retryBubble = null;
                    return resp;
                } catch (ApiException e) {
                    last = e;
                    boolean transientErr = e.status == 429
                            || e.status >= 500;
                    if (!transientErr
                            || attempt == maxAttempts) throw e;
                    int waitSec = backoffSec[Math.min(
                            attempt - 1, backoffSec.length - 1)];
                    for (int remaining = waitSec;
                            remaining > 0 && !cancelled;
                            remaining--) {
                        String status = "Provider busy (HTTP "
                                + e.status + "), retrying in "
                                + remaining + "s\u2026 ("
                                + attempt + "/" + maxAttempts
                                + ")";
                        currentActivity = status;
                        if (retryBubble == null) {
                            retryBubble =
                                    showRetryBubble(status);
                        } else {
                            final TextView bubble = retryBubble;
                            runOnUiThread(() ->
                                    bubble.setText(status));
                        }
                        try {
                            Thread.sleep(1000L);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    // Stop during the wait: do not fire another
                    // request; the loop condition exits and the
                    // last error is thrown (agentLoop suppresses
                    // the error bubble/card when cancelled).
                }
            }
        } finally {
            hideRetryBubble(retryBubble);
        }
        if (last == null) {
            throw new ApiException(0, "Stopped.");
        }
        throw last;
    }

    /** Strip null fields (e.g. reasoning_content: null from a
     *  thinking model) — strict providers reject them with
     *  HTTP 400 "Expected string, received null". */
    private JSONArray sanitizeMessages(JSONArray messages)
            throws Exception {
        JSONArray out = new JSONArray();
        for (int i = 0; i < messages.length(); i++) {
            JSONObject m = messages.getJSONObject(i);
            JSONObject copy = new JSONObject();
            java.util.Iterator<String> keys = m.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object v = m.get(k);
                if (v == JSONObject.NULL) continue;
                if (k.startsWith("_")) continue;
                copy.put(k, v);
            }
            out.put(copy);
        }
        return out;
    }

    private JSONObject toolDef(String name, String desc,
            String[][] props, String... required) throws Exception {
        JSONObject properties = new JSONObject();
        for (String[] pr : props) {
            properties.put(pr[0], new JSONObject()
                    .put("type", pr[1]).put("description", pr[2]));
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

    private JSONObject callApi(JSONArray messages, boolean useTools,
            JSONArray extraTools, String thinkingStyle)
            throws Exception {
        // Streaming first (live token speed); providers
        // that reject stream options / streaming with
        // HTTP 400 fall back step by step. A 400 means
        // nothing was generated, so retrying is safe.
        ApiException last400 = null;
        for (int mode = 2; mode >= 0; mode--) {
            try {
                return callApiOnce(messages, useTools,
                        extraTools, thinkingStyle, mode);
            } catch (ApiException e) {
                if (e.status != 400 || mode == 0) throw e;
                last400 = e;
            }
        }
        throw last400;
    }

    private JSONObject callApiOnce(JSONArray messages,
            boolean useTools, JSONArray extraTools,
            String thinkingStyle, int streamMode)
            throws Exception {
        SharedPreferences p = prefs();
        String base = p.getString("base_url", "").trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        String url = base.endsWith("/chat/completions")
                ? base : base + "/chat/completions";

        JSONObject body = new JSONObject();
        body.put("model", p.getString("model", ""));
        body.put("messages", sanitizeMessages(messages));
        float temperature = p.getFloat("temperature", -1f);
        if (temperature >= 0) {
            body.put("temperature",
                    Math.max(0, Math.min(2, temperature)));
        }
        int maxOutput = p.getInt("max_output_tokens", 0);
        if (maxOutput > 0) {
            body.put("max_tokens", maxOutput);
        }
        if ("effort".equals(thinkingStyle)) {
            body.put("reasoning_effort", p.getString(
                    "thinking_level", "medium"));
        } else if ("effort_high".equals(thinkingStyle)) {
            body.put("reasoning_effort", "high");
        } else if ("thinking_obj".equals(thinkingStyle)) {
            body.put("thinking", new JSONObject()
                    .put("type", "enabled"));
        }
        JSONArray tools = new JSONArray();
        java.util.List<String> wanted = RequestShrink
                .relevantTools(currentTurnText,
                        mcpCheck != null
                                && mcpCheck.isChecked());
        if (useTools) {
            if (wanted.contains("run_bash")) tools.put(toolDef("run_bash",
                    "Run a non-interactive shell command in Ubuntu "
                    + "24.04 (root, /root). User approves first. "
                    + "Never start or check a local web server "
                    + "here (no http.server, no curl/wget to "
                    + "localhost, no pgrep/kill/socket/urllib "
                    + "check): Mdroid's Local Web "
                    + "screen serves /root/output at "
                    + "http://127.0.0.1:8080 persistently.",
                    new String[][]{{"command", "string",
                            "The bash command to run"}}, "command"));
            if (wanted.contains("read_file")) tools.put(toolDef("read_file",
                    "Read a text file in Ubuntu. Runs directly.",
                    new String[][]{{"path", "string", "File path"}},
                    "path"));
            if (wanted.contains("write_file")) tools.put(toolDef("write_file",
                    "Write a whole text file. User approves first.",
                    new String[][]{{"path", "string", "File path"},
                            {"content", "string", "Full file content"}},
                    "path", "content"));
            if (wanted.contains("edit_file")) tools.put(toolDef("edit_file",
                    "Replace one exact unique snippet in a file. "
                    + "User approves first.",
                    new String[][]{{"path", "string", "File path"},
                            {"old_text", "string", "Exact snippet"},
                            {"new_text", "string", "Replacement"}},
                    "path", "old_text", "new_text"));
            if (wanted.contains("search_code")) tools.put(toolDef("search_code",
                    "Search text in the project. Runs directly.",
                    new String[][]{{"query", "string", "Text to find"},
                            {"path", "string", "Folder, default /root"}},
                    "query"));
            if (wanted.contains("web_fetch")) tools.put(toolDef("web_fetch",
                    "Fetch a web page as text. Runs directly.",
                    new String[][]{{"url", "string", "Page URL"}}, "url"));
            if (wanted.contains("open_local_web")) tools.put(toolDef("open_local_web",
                    "Open Mdroid's Local Web screen yourself at a "
                    + "localhost page and auto-start its server. "
                    + "No approval needed. Use whenever the user "
                    + "asks to open/show Local Web or a web file "
                    + "(html) you created. Never tell the user to "
                    + "tap Local Web themselves.",
                    new String[][]{{"path", "string",
                            "File path e.g. /root/output/speedtest.html, or localhost URL; empty opens Local Web home"}},
                    new String[0]));
            if (wanted.contains("mcp_tool")) tools.put(toolDef("mcp_tool",
                    "Call a connected MCP server tool by name. "
                    + "User approves first.",
                    new String[][]{{"name", "string", "MCP tool name"},
                            {"arguments", "string",
                                    "JSON arguments string"}},
                    "name"));
            if (wanted.contains("sub_agent")) tools.put(toolDef("sub_agent",
                    "Delegate a sub-task to the agent team.",
                    new String[][]{{"task", "string", "Sub-task"}},
                    "task"));
        }
        if (extraTools != null
                && wanted.contains("mcp_tool")) {
            int cap = Math.min(extraTools.length(), 20);
            for (int i = 0; i < cap; i++) {
                tools.put(extraTools.getJSONObject(i));
            }
        }
        if (tools.length() > 0) {
            body.put("tools", tools);
            body.put("tool_choice", "auto");
        }
        if (streamMode > 0) {
            body.put("stream", true);
            if (streamMode == 2) {
                body.put("stream_options", new JSONObject()
                        .put("include_usage", true));
            }
        }

        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(Math.max(10, p.getInt(
                "request_timeout", 180)) * 1000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        String key = p.getString("api_key", "").trim();
        if (!key.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + key);
        }
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        long reqStart = System.currentTimeMillis();
        try (OutputStream os = conn.getOutputStream()) {
            os.write(payload);
        }
        int status = conn.getResponseCode();
        InputStream stream = status >= 400 ? conn.getErrorStream()
                : conn.getInputStream();
        if (status >= 400) {
            String response = readAll(stream);
            String detail = response.length() > 500
                    ? response.substring(0, 500) : response;
            LogBuffer.log("API", "HTTP " + status,
                    "Provider error: " + detail);
            throw new ApiException(status,
                    ProviderErrors.cleanHttp(status, response));
        }
        JSONObject resp = streamMode > 0
                ? readStreamResponse(stream, reqStart)
                : new JSONObject(readAll(stream));
        if (resp == null) {
            throw new ApiException(0,
                    "Empty response from provider.");
        }
        long genMs = resp.optLong("_gen_ms", 0);
        if (genMs <= 0) {
            genMs = System.currentTimeMillis() - reqStart;
        }
        resp.remove("_gen_ms");
        recordTokenUsage(resp);
        accumulateTurnUsage(resp, messages, genMs);
        return resp;
    }

    /** Read an SSE stream, assembling content, tool calls
     *  and usage into the same shape as a plain response.
     *  Live output counter + tok/s go to the thinking row.
     *  Providers that ignore streaming and answer plain
     *  JSON are handled too. */
    private JSONObject readStreamResponse(InputStream stream,
            long reqStart) throws Exception {
        if (stream == null) return null;
        StringBuilder content = new StringBuilder();
        java.util.Map<Integer, JSONObject> calls =
                new java.util.TreeMap<>();
        JSONObject usage = null;
        long firstDeltaMs = 0;
        long liveChars = 0;
        long lastUiMs = 0;
        boolean sawData = false;
        StringBuilder plain = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(stream,
                        StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (cancelled) {
                    throw new ApiException(0, "Stopped.");
                }
                String t = line.trim();
                if (!sawData && !t.startsWith("data:")) {
                    plain.append(line);
                    continue;
                }
                if (!t.startsWith("data:")) continue;
                sawData = true;
                String data = t.substring(5).trim();
                if (data.isEmpty()
                        || "[DONE]".equals(data)) {
                    continue;
                }
                JSONObject chunk;
                try {
                    chunk = new JSONObject(data);
                } catch (Exception e) {
                    continue;
                }
                if (chunk.optJSONObject("usage") != null) {
                    usage = chunk.optJSONObject("usage");
                }
                JSONArray choices =
                        chunk.optJSONArray("choices");
                if (choices == null || choices.length() == 0) {
                    continue;
                }
                JSONObject delta = choices.optJSONObject(0)
                        == null ? null
                        : choices.optJSONObject(0)
                                .optJSONObject("delta");
                if (delta == null) {
                    JSONObject msg = choices.optJSONObject(0)
                            == null ? null
                            : choices.optJSONObject(0)
                                    .optJSONObject("message");
                    if (msg != null) delta = msg;
                    else continue;
                }
                String piece = delta.isNull("content") ? ""
                        : delta.optString("content", "");
                String reasoning =
                        delta.isNull("reasoning_content") ? ""
                        : delta.optString(
                                "reasoning_content", "");
                if (!piece.isEmpty()) content.append(piece);
                liveChars += piece.length()
                        + reasoning.length();
                JSONArray tcs =
                        delta.optJSONArray("tool_calls");
                if (tcs != null) {
                    for (int i = 0; i < tcs.length(); i++) {
                        JSONObject tc = tcs.optJSONObject(i);
                        if (tc == null) continue;
                        int idx = tc.optInt("index", i);
                        JSONObject cur = calls.get(idx);
                        if (cur == null) {
                            cur = new JSONObject()
                                    .put("id", tc.isNull("id")
                                            || tc.optString("id", "")
                                                    .isEmpty()
                                            || "null".equals(tc
                                                    .optString("id", ""))
                                            ? "call_" + idx
                                            : tc.optString("id"))
                                    .put("type", "function")
                                    .put("function",
                                            new JSONObject()
                                            .put("name", "")
                                            .put("arguments",
                                                    ""));
                            calls.put(idx, cur);
                        }
                        if (!tc.isNull("id")
                                && !tc.optString("id", "")
                                        .isEmpty()
                                && !"null".equals(tc
                                        .optString("id", ""))) {
                            cur.put("id",
                                    tc.optString("id"));
                        }
                        JSONObject fn =
                                tc.optJSONObject("function");
                        if (fn != null) {
                            JSONObject curFn = cur
                                    .getJSONObject("function");
                            String name = fn.isNull("name")
                                    ? "" : fn.optString(
                                            "name", "");
                            curFn.put("name",
                                    ToolMarkup.appendNamePiece(
                                            curFn.optString(
                                                    "name", ""),
                                            name));
                            String args = fn.isNull("arguments")
                                    ? "" : fn.optString(
                                            "arguments", "");
                            if (!args.isEmpty()) {
                                curFn.put("arguments",
                                        curFn.optString(
                                                "arguments",
                                                "") + args);
                                liveChars += args.length();
                            }
                        }
                    }
                }
                if (liveChars > 0) {
                    long now = System.currentTimeMillis();
                    if (firstDeltaMs == 0) {
                        firstDeltaMs = now;
                    }
                    if (now - lastUiMs >= 250) {
                        lastUiMs = now;
                        long outEst = Math.max(1,
                                liveChars / 4);
                        currentActivity = ChatMeta.liveLabel(
                                outEst, now - firstDeltaMs);
                        runOnUiThread(this::refreshStatusUi);
                    }
                }
            }
        }
        if (!sawData) {
            String text = plain.toString().trim();
            return text.isEmpty() ? null
                    : new JSONObject(text);
        }
        JSONObject message = new JSONObject()
                .put("role", "assistant")
                .put("content", content.toString());
        if (!calls.isEmpty()) {
            JSONArray arr = new JSONArray();
            for (JSONObject c : calls.values()) arr.put(c);
            message.put("tool_calls", arr);
        }
        JSONObject resp = new JSONObject().put("choices",
                new JSONArray().put(new JSONObject()
                        .put("message", message)));
        if (usage != null) resp.put("usage", usage);
        long end = System.currentTimeMillis();
        resp.put("_gen_ms", firstDeltaMs > 0
                ? Math.max(1, end - firstDeltaMs)
                : Math.max(1, end - reqStart));
        return resp;
    }

    /** Sum this call into the turn totals. Provider usage
     *  when sent; otherwise a labelled estimate. */
    private void accumulateTurnUsage(JSONObject resp,
            JSONArray messages, long genMs) {
        try {
            JSONObject usage = resp.optJSONObject("usage");
            long in;
            long out;
            if (usage != null
                    && (usage.optLong("prompt_tokens", 0) > 0
                    || usage.optLong(
                            "completion_tokens", 0) > 0)) {
                in = usage.optLong("prompt_tokens", 0);
                out = usage.optLong("completion_tokens", 0);
            } else {
                turnEstimate = true;
                long estIn = 0;
                for (int i = 0; i < messages.length(); i++) {
                    JSONObject m =
                            messages.optJSONObject(i);
                    if (m == null) continue;
                    Object c = m.opt("content");
                    if (c instanceof String) {
                        estIn += ChatMeta.estimateTokens(
                                (String) c);
                    }
                }
                in = estIn;
                StringBuilder outText = new StringBuilder();
                JSONObject msg = resp.getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message");
                outText.append(msg.isNull("content") ? ""
                        : msg.optString("content", ""));
                JSONArray tcs =
                        msg.optJSONArray("tool_calls");
                if (tcs != null) {
                    outText.append(tcs.toString());
                }
                out = ChatMeta.estimateTokens(
                        outText.toString());
            }
            turnInTokens += in;
            turnOutTokens += out;
            turnGenMs += Math.max(1, genMs);
            turnCounted = true;
        } catch (Exception ignored) { }
    }

    /** Record provider-reported token usage for Settings ->
     *  Token Usage. Providers that omit usage leave the last
     *  values untouched and flag the estimate note. */
    private void recordTokenUsage(JSONObject resp) {
        try {
            JSONObject usage = resp.optJSONObject("usage");
            SharedPreferences p = prefs();
            if (usage == null) {
                p.edit().putBoolean("token_usage_reported",
                        false).apply();
                return;
            }
            long prompt = usage.optLong("prompt_tokens", 0);
            long completion = usage.optLong(
                    "completion_tokens", 0);
            long total = usage.optLong("total_tokens",
                    prompt + completion);
            p.edit()
                    .putBoolean("token_usage_reported", true)
                    .putLong("token_last_prompt", prompt)
                    .putLong("token_last_completion",
                            completion)
                    .putLong("token_last_total", total)
                    .putLong("token_total_prompt",
                            p.getLong("token_total_prompt", 0)
                                    + prompt)
                    .putLong("token_total_completion",
                            p.getLong("token_total_completion",
                                    0) + completion)
                    .putLong("token_total_all",
                            p.getLong("token_total_all", 0)
                                    + total)
                    .putLong("token_requests",
                            p.getLong("token_requests", 0) + 1)
                    .putString("token_daily_date",
                            new java.text.SimpleDateFormat(
                                    "yyyy-MM-dd",
                                    java.util.Locale.US).format(
                                            new java.util.Date()))
                    .putLong("token_daily_total",
                            dailyTokens() + total)
                    .apply();
        } catch (Exception ignored) { }
    }

    private String readAll(InputStream stream) throws Exception {
        if (stream == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    @Override
    protected void onDestroy() {
        if (agentVoice != null) {
            agentVoice.shutdown();
            agentVoice = null;
        }
        if (tts != null) {
            try { tts.stop(); tts.shutdown(); }
            catch (Exception ignored) { }
            tts = null;
        }
        if (busy) saveState(true);
        stopAllMcp();
        super.onDestroy();
    }

    private void stopAllMcp() {
        for (McpClient c : mcpClients.values()) c.stop();
        mcpClients.clear();
        mcpToolOwners.clear();
        mcpToolNames.clear();
    }

    /**
     * Agent Skills: folders in /root/skills/<name>/SKILL.md (or single
     * /root/skills/<name>.md files) inside Ubuntu. Scanned before every
     * message; name + description go into the system prompt so the
     * agent can pick a skill and read its full SKILL.md when relevant.
     * The agent can install skills itself by copying folders there.
     */
    private String skillsPromptSection() {
        List<String[]> skills = scanSkills();
        StringBuilder names = new StringBuilder();
        for (String[] sk : skills) {
            if (names.length() > 0) names.append(", ");
            names.append(sk[0]);
        }
        if (!names.toString().equals(lastSkillsShown)) {
            lastSkillsShown = names.toString();
            if (skills.isEmpty()) {
                addBubble("system", "No agent skills installed yet "
                        + "(/root/skills is empty). Ask the agent to "
                        + "install one.");
            } else {
                addBubble("system", "Skills available: " + names + ".");
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(" When you create a picture, video, chart or any file")
          .append(" FOR THE USER to see, save it in /root/output/")
          .append(" (create the folder if needed) and mention its full")
          .append(" path in your reply; the app shows files from there")
          .append(" in the chat automatically and the user can view,")
          .append(" share or save them to the phone. For videos use MP4")
          .append(" with H.264 and yuv420p so the phone can play them.")
          .append(" Do NOT read back media files you just created")
          .append(" (e.g. read_media_file) to show the user; the app")
          .append(" already displays them.")
          .append(" LOCAL WEB RULE: the app's Local Web screen")
          .append(" (Web button here, Local Web on the home")
          .append(" screen) manages a persistent server serving")
          .append(" /root/output at http://127.0.0.1:8080 and")
          .append(" opens it in a built-in browser. NEVER start")
          .append(" or check a local server yourself: no python")
          .append(" http.server, no background serve/server")
          .append(" script, no curl/wget to 127.0.0.1/localhost,")
          .append(" no pgrep/kill/socket/urllib server check")
          .append(" - run_bash cannot keep")
          .append(" a server alive, those commands are blocked,")
          .append(" and curl may not be installed. After writing")
          .append(" a web file to /root/output, verify only that")
          .append(" the file exists (ls -l). You CAN open")
          .append(" Local Web yourself with open_local_web")
          .append(" (no approval) when the user asks to")
          .append(" open/show the page; never tell them to")
          .append(" tap Local Web themselves.")
          .append(" Only if the user needs a different server")
          .append(" command, give it for Local Web settings -")
          .append(" never run it in run_bash.")
          .append(" The user also has slash commands in this chat")
          .append(" (handled by the app, not sent to you): /help,")
          .append(" /web, /files, /output, /skills,")
          .append(" /skill <name> <task>, /mcp, /memory,")
          .append(" /run <command>, /status, /agent, /tools,")
          .append(" /terminal, /settings, /new, /chats, /clear,")
          .append(" /stop. Suggest")
          .append(" them when useful.");
        sb.append(" Agent skills are stored in /root/skills/<name>/SKILL.md")
          .append(" inside Ubuntu. To install a skill the user asks for,")
          .append(" download/clone it into /root/skills/<name>/ so its")
          .append(" SKILL.md is at /root/skills/<name>/SKILL.md, verify")
          .append(" the file exists, and tell the user it is available")
          .append(" from their next message. You may also create a new")
          .append(" skill yourself: write SKILL.md with YAML frontmatter")
          .append(" (name: and description: lines between --- markers)")
          .append(" followed by clear instructions.");
        if (!skills.isEmpty()) {
            sb.append(" Installed skills (read the full SKILL.md with")
              .append(" read_file or run_bash, e.g. cat, BEFORE starting a task")
              .append(" that matches its description, then follow it):");
            for (String[] sk : skills) {
                sb.append("\n- ").append(sk[0]).append(": ")
                  .append(sk[1]).append(" (").append(sk[2]).append(")");
            }
        }
        return sb.toString();
    }

    private List<String[]> scanSkills() {
        List<String[]> skills = new ArrayList<>();
        File dir = new File(RootfsInstaller.rootfsDir(this), "root/skills");
        File[] entries = dir.listFiles();
        if (entries == null) return skills;
        java.util.Arrays.sort(entries,
                (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File entry : entries) {
            if (skills.size() >= 50) break;
            File skillMd = null;
            String guestPath = null;
            if (entry.isDirectory()) {
                skillMd = new File(entry, "SKILL.md");
                guestPath = "/root/skills/" + entry.getName() + "/SKILL.md";
            } else if (entry.getName().toLowerCase().endsWith(".md")) {
                skillMd = entry;
                guestPath = "/root/skills/" + entry.getName();
            }
            if (skillMd == null || !skillMd.isFile()) continue;
            String[] parsed = parseSkillFile(skillMd, entry.getName());
            java.util.Set<String> disabled = prefs().getStringSet(
                    "disabled_skills", new java.util.HashSet<>());
            if (disabled.contains(parsed[0])
                    || disabled.contains(entry.getName()
                            .replaceAll("(?i)\\.md$", ""))) {
                continue; // switched OFF in Settings
            }
            skills.add(new String[]{parsed[0], parsed[1], guestPath});
        }
        return skills;
    }

    private String[] parseSkillFile(File file, String fallbackName) {
        String name = fallbackName.replaceAll("(?i)\\.md$", "");
        String description = "";
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            boolean inFrontmatter = false;
            boolean firstLine = true;
            int read = 0;
            while ((line = r.readLine()) != null && read++ < 60) {
                String t = line.trim();
                if (firstLine && t.equals("---")) {
                    inFrontmatter = true;
                    firstLine = false;
                    continue;
                }
                firstLine = false;
                if (inFrontmatter) {
                    if (t.equals("---")) break;
                    if (t.toLowerCase().startsWith("name:")) {
                        name = unquote(t.substring(5).trim());
                    } else if (t.toLowerCase().startsWith("description:")) {
                        description = unquote(t.substring(12).trim());
                    }
                } else if (description.isEmpty() && t.startsWith("#")) {
                    description = t.replaceAll("^#+\\s*", "");
                } else if (description.isEmpty() && !t.isEmpty()) {
                    description = t;
                }
                if (!inFrontmatter && !description.isEmpty()) break;
            }
        } catch (Exception ignored) { }
        if (description.length() > 300) {
            description = description.substring(0, 300) + "...";
        }
        if (description.isEmpty()) description = "(no description)";
        return new String[]{name, description};
    }

    private String unquote(String v) {
        if (v.length() >= 2
                && ((v.startsWith("\"") && v.endsWith("\""))
                    || (v.startsWith("'") && v.endsWith("'")))) {
            return v.substring(1, v.length() - 1);
        }
        return v;
    }

    /**
     * MCP servers come from /root/.mcp-servers.txt inside Ubuntu when
     * that file has entries (so the agent itself can add servers),
     * otherwise from Settings. One server per line:
     *   name = command
     * Lines starting with # are comments. The list is re-read before
     * every message, running servers are reused, removed ones stopped.
     */
    private JSONArray ensureMcpTools() throws Exception {
        Map<String, String> wanted = readMcpServerList();
        // Per-server on/off (Settings -> MCP Servers): disabled
        // servers stay registered but never connect.
        java.util.Set<String> disabledMcp = prefs()
                .getStringSet("disabled_mcp_servers",
                        new java.util.HashSet<>());
        if (!disabledMcp.isEmpty()) {
            wanted.keySet().removeIf(name -> {
                for (String d : disabledMcp) {
                    if (d.equalsIgnoreCase(name)) return true;
                }
                return false;
            });
        }
        if (wanted.isEmpty()) {
            throw new Exception("No MCP servers enabled. Add lines to "
                    + "/root/.mcp-servers.txt in Ubuntu (name = command) "
                    + "or set them in Settings.");
        }
        // Stop servers that were removed or whose command changed.
        List<String> toStop = new ArrayList<>();
        for (Map.Entry<String, McpClient> e : mcpClients.entrySet()) {
            String cmd = wanted.get(e.getKey());
            if (cmd == null || !cmd.equals(e.getValue().command)
                    || !e.getValue().alive()) {
                toStop.add(e.getKey());
            }
        }
        for (String name : toStop) mcpClients.remove(name).stop();

        JSONArray allTools = new JSONArray();
        mcpToolOwners.clear();
        mcpToolNames.clear();
        StringBuilder summary = new StringBuilder();
        for (Map.Entry<String, String> e : wanted.entrySet()) {
            String server = e.getKey();
            McpClient client = mcpClients.get(server);
            try {
                if (client == null) {
                    addBubble("system", "Starting MCP server '" + server
                            + "' in Ubuntu: " + e.getValue());
                    client = new McpClient(server, e.getValue());
                    mcpClients.put(server, client);
                }
                JSONArray tools = client.listToolsAsOpenAi();
                for (int i = 0; i < tools.length(); i++) {
                    JSONObject fn = tools.getJSONObject(i)
                            .getJSONObject("function");
                    mcpToolOwners.put(fn.getString("name"), client);
                    mcpToolNames.put(fn.getString("name"),
                            client.rawToolName(fn.getString("name")));
                    allTools.put(tools.getJSONObject(i));
                }
                if (summary.length() > 0) summary.append(", ");
                summary.append(server).append(" (").append(tools.length())
                        .append(" tools)");
            } catch (Exception ex) {
                if (client != null) {
                    client.stop();
                    mcpClients.remove(server);
                }
                addBubble("error", "MCP server '" + server
                        + "' failed to start: " + ex.getMessage()
                        + " — if it is not installed yet, use "
                        + "Settings → MCP Servers → Set up "
                        + "starter tools, or ask me to install it.");
            }
        }
        if (allTools.length() == 0) {
            throw new Exception("No MCP server could be started. "
                    + "If this is a fresh setup, go to Settings → "
                    + "MCP Servers → Set up starter tools and "
                    + "let the agent install them first.");
        }
        addBubble("system", "MCP connected: " + summary + ".");
        return allTools;
    }

    private Map<String, String> readMcpServerList() {
        Map<String, String> servers = new LinkedHashMap<>();
        File config = new File(RootfsInstaller.rootfsDir(this),
                "root/.mcp-servers.txt");
        if (config.isFile()) {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new java.io.FileInputStream(config),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    parseMcpLine(servers, line);
                }
            } catch (Exception ignored) { }
        }
        // The Ubuntu file is authoritative when it exists — even
        // empty/comment-only (user removed every tool in
        // Settings). Only a missing file falls back to the
        // Settings list, or a deleted tool would resurrect.
        if (!config.isFile()) {
            String setting = prefs().getString("mcp_command",
                    "filesystem = mcp-server-filesystem /root\n"
                        + "memory = mcp-server-memory\n"
                        + "fetch = uvx mcp-server-fetch\n"
                        + "time = uvx mcp-server-time");
            for (String line : setting.split("\n")) {
                parseMcpLine(servers, line);
            }
        }
        return servers;
    }

    private void parseMcpLine(Map<String, String> servers, String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return;
        String name;
        String command;
        int eq = trimmed.indexOf('=');
        // "name = command" (spaces around =) vs a bare command that
        // starts with an env assignment like FOO=bar cmd (no spaces).
        String beforeEq = eq > 0 ? trimmed.substring(0, eq).trim() : "";
        boolean namedLine = eq > 0
                && beforeEq.matches("[A-Za-z0-9_-]+")
                && (trimmed.charAt(eq - 1) == ' '
                    || (eq + 1 < trimmed.length()
                        && trimmed.charAt(eq + 1) == ' '));
        if (namedLine) {
            name = trimmed.substring(0, eq).trim();
            command = trimmed.substring(eq + 1).trim();
        } else {
            command = trimmed;
            name = "server" + (servers.size() + 1);
        }
        name = name.replaceAll("[^A-Za-z0-9_-]", "_");
        if (!command.isEmpty() && !servers.containsKey(name)) {
            servers.put(name, command);
        }
    }

    /**
     * Minimal MCP client over stdio (JSON-RPC, newline delimited).
     * The server runs inside Ubuntu via proot.
     */
    private class McpClient {
        final String serverName;
        final String command;
        private final Map<String, String> rawNames = new HashMap<>();
        private final Process process;
        private final BufferedReader in;
        private final BufferedWriter out;
        private int nextId = 1;

        McpClient(String serverName, String command) throws Exception {
            this.serverName = serverName;
            this.command = command;
            ProcessBuilder pb = ubuntuProcessBuilder(command);
            pb.redirectErrorStream(false);
            process = pb.start();
            in = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8));
            out = new BufferedWriter(new OutputStreamWriter(
                    process.getOutputStream(), StandardCharsets.UTF_8));
            // Drain stderr so the server never blocks on it.
            new Thread(() -> {
                try (BufferedReader err = new BufferedReader(
                        new InputStreamReader(process.getErrorStream(),
                                StandardCharsets.UTF_8))) {
                    while (err.readLine() != null) { }
                } catch (Exception ignored) { }
            }).start();
            JSONObject init = request("initialize", new JSONObject()
                    .put("protocolVersion", "2024-11-05")
                    .put("capabilities", new JSONObject())
                    .put("clientInfo", new JSONObject()
                            .put("name", "Mdroid AI Agent")
                            .put("version", "5.0")));
            notify("notifications/initialized", new JSONObject());
        }

        boolean alive() {
            return process.isAlive();
        }

        void stop() {
            try { out.close(); } catch (Exception ignored) { }
            process.destroyForcibly();
        }

        private synchronized void send(JSONObject msg) throws Exception {
            out.write(msg.toString());
            out.write("\n");
            out.flush();
        }

        private void notify(String method, JSONObject params) throws Exception {
            send(new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("method", method)
                    .put("params", params));
        }

        private synchronized JSONObject request(String method, JSONObject params)
                throws Exception {
            int id = nextId++;
            send(new JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", id)
                    .put("method", method)
                    .put("params", params));
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                JSONObject msg;
                try {
                    msg = new JSONObject(line);
                } catch (Exception e) {
                    continue; // ignore non-JSON noise on stdout
                }
                if (msg.optInt("id", -1) != id) continue; // notification/other
                if (msg.has("error")) {
                    JSONObject err = msg.getJSONObject(
                            "error");
                    LogBuffer.log("MCP",
                            "RPC " + err.optInt("code", 0),
                            "MCP error: " + err.optString(
                                    "message",
                                    err.toString()));
                    throw new Exception("MCP error: "
                            + err.optString("message",
                                    err.toString()));
                }
                return msg.optJSONObject("result") != null
                        ? msg.getJSONObject("result") : new JSONObject();
            }
            throw new Exception("MCP server exited unexpectedly. Check the "
                    + "command in Settings (is the package installed?).");
        }

        JSONArray listToolsAsOpenAi() throws Exception {
            JSONObject result = request("tools/list", new JSONObject());
            JSONArray mcpTools = result.optJSONArray("tools");
            JSONArray tools = new JSONArray();
            if (mcpTools == null) return tools;
            for (int i = 0; i < mcpTools.length(); i++) {
                JSONObject t = mcpTools.getJSONObject(i);
                JSONObject schema = t.optJSONObject("inputSchema");
                if (schema == null) {
                    schema = new JSONObject().put("type", "object")
                            .put("properties", new JSONObject());
                }
                tools.put(new JSONObject()
                        .put("type", "function")
                        .put("function", new JSONObject()
                                .put("name", prefixedName(t.optString("name", "tool")))
                                .put("description",
                                        t.optString("description", "MCP tool"))
                                .put("parameters", schema)));
            }
            return tools;
        }

        private String prefixedName(String raw) {
            String prefixed = "mcp__" + serverName + "__"
                    + raw.replaceAll("[^A-Za-z0-9_-]", "_");
            rawNames.put(prefixed, raw);
            return prefixed;
        }

        String rawToolName(String prefixed) {
            String raw = rawNames.get(prefixed);
            return raw != null ? raw : prefixed;
        }

        String callTool(String name, JSONObject arguments) throws Exception {
            JSONObject result = request("tools/call", new JSONObject()
                    .put("name", name)
                    .put("arguments", arguments));
            StringBuilder sb = new StringBuilder();
            JSONArray content = result.optJSONArray("content");
            if (content != null) {
                for (int i = 0; i < content.length(); i++) {
                    JSONObject part = content.getJSONObject(i);
                    if ("text".equals(part.optString("type"))) {
                        sb.append(part.optString("text", "")).append("\n");
                    } else if (part.has("data")) {
                        // Never dump base64 media into chat/history.
                        sb.append("[").append(part.optString("type", "media"))
                          .append(" data, ")
                          .append(part.optString("mimeType", ""))
                          .append(", ")
                          .append(part.optString("data", "").length())
                          .append(" base64 chars]\n");
                    } else {
                        sb.append(part.toString()).append("\n");
                    }
                }
            }
            if (sb.length() == 0) sb.append(result.toString());
            if (result.optBoolean("isError")) {
                return "MCP tool error: " + sb;
            }
            return sb.toString().trim();
        }
    }
}
