package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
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
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Systems hub: every built-in system of Mdroid AI as a real
 * screen or action. Chat stays clean; everything lives here,
 * in Settings sub-apps, Plugin, Projects and Terminal.
 * No chevron rows, no grey dialogs, English only.
 */
public class SystemsActivity extends Activity {

    private Theme theme;
    private LinearLayout content;
    private static final int REQ_IMAGE = 41;
    private static final int REQ_PDF = 42;
    private static final int REQ_QR = 43;
    private String pendingImageMode = "";
    // v0.15 Systems Category Tabs
    private final java.util.List<LinearLayout> catContainers =
            new java.util.ArrayList<>();
    private final java.util.List<String> catNames =
            new java.util.ArrayList<>();
    private final java.util.List<Button> catTabs =
            new java.util.ArrayList<>();
    private LinearLayout currentCat = null;
    private String selectedCat = "CORE";
    private boolean systemsTabs = false;

    private SharedPreferences prefs() {
        return getSharedPreferences("ai_agent", MODE_PRIVATE);
    }

    private SharedPreferences sys() {
        return getSharedPreferences("systems", MODE_PRIVATE);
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

    private GradientDrawable gradient(int radius) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{theme.accent, Color.parseColor("#5CFFC4")});
        g.setCornerRadius(dp(radius));
        return g;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        theme = Theme.current(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(theme.bg);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(18), dp(18), dp(30));
        scroll.addView(content);
        setContentView(scroll);
        build();
        content.post(() -> UiFx.stagger(content, 1));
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

    private void section(String title) {
        if (systemsTabs) {
            String name = title.toUpperCase();
            if (name.startsWith("POWER")) name = "POWER";
            else if (name.startsWith("MORE")) name = "MORE";
            else if (name.startsWith("PRO")) name = "PRO";
            else if (name.startsWith("REPAIR")) name = "REPAIR";
            currentCat = new LinearLayout(this);
            currentCat.setOrientation(LinearLayout.VERTICAL);
            currentCat.setVisibility(name.equals(selectedCat)
                    ? View.VISIBLE : View.GONE);
            content.addView(currentCat);
            catContainers.add(currentCat);
            catNames.add(name);
            return;
        }
        TextView t = text(title.toUpperCase(), 13, theme.accent, true);
        t.setPadding(dp(4), dp(22), 0, dp(10));
        content.addView(t);
    }

    private void systemsTabsBar() {
        systemsTabs = true;
        EditText search = new EditText(this);
        search.setHint("Search systems");
        search.setHintTextColor(theme.muted);
        search.setTextColor(theme.text);
        search.setTextSize(14);
        search.setSingleLine(true);
        search.setBackground(UiFx.neonRow(this, theme));
        search.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(12);
        content.addView(search, slp);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"CORE", "POWER", "MORE", "PRO", "REPAIR"};
        for (String name : names) {
            Button tab = new Button(this);
            tab.setText(name);
            tab.setTextSize(12.5f);
            tab.setTypeface(Typeface.DEFAULT_BOLD);
            UiFx.styleButton(tab, name.equals(selectedCat));
            tab.setPadding(dp(4), dp(8), dp(4), dp(8));
            tab.setMinWidth(0);
            tab.setMinimumWidth(0);
            tab.setMinHeight(dp(42));
            tab.setMinimumHeight(dp(42));
            LinearLayout.LayoutParams tlp =
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (catTabs.size() > 0) tlp.leftMargin = dp(6);
            tabs.addView(tab, tlp);
            catTabs.add(tab);
            final String cat = name;
            tab.setOnClickListener(v -> selectCategory(cat));
        }
        LinearLayout.LayoutParams trow =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        trow.bottomMargin = dp(14);
        content.addView(tabs, trow);
        search.addTextChangedListener(
                new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence c,
                    int a, int b, int d) { }
            public void onTextChanged(CharSequence c,
                    int a, int b, int d) {
                filterSystems(c == null ? ""
                        : c.toString().trim().toLowerCase());
            }
            public void afterTextChanged(
                    android.text.Editable e) { }
        });
    }

    private void selectCategory(String cat) {
        selectedCat = cat;
        String[] names = {"CORE", "POWER", "MORE", "PRO", "REPAIR"};
        for (int i = 0; i < catTabs.size(); i++) {
            UiFx.styleButton(catTabs.get(i),
                    names[i].equals(cat));
        }
        for (int i = 0; i < catContainers.size(); i++) {
            LinearLayout box = catContainers.get(i);
            boolean show = catNames.get(i).equals(cat);
            box.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                for (int j = 0; j < box.getChildCount(); j++) {
                    box.getChildAt(j).setVisibility(View.VISIBLE);
                }
                UiFx.stagger(box, 1);
            }
        }
    }

    private void filterSystems(String query) {
        if (query.isEmpty()) {
            selectCategory(selectedCat);
            return;
        }
        for (LinearLayout box : catContainers) {
            boolean any = false;
            for (int j = 0; j < box.getChildCount(); j++) {
                View row = box.getChildAt(j);
                Object tag = row.getTag();
                boolean match = tag != null
                        && tag.toString().contains(query);
                row.setVisibility(match
                        ? View.VISIBLE : View.GONE);
                if (match) any = true;
            }
            box.setVisibility(any ? View.VISIBLE : View.GONE);
            if (any) UiFx.stagger(box, 1);
        }
    }

    private void row(String icon, String title, String sub,
                     View.OnClickListener click) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackground(UiFx.neonRow(this, theme));
        r.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        r.setLayoutParams(lp);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(Icons.bitmap(Icons.nameFor(icon),
                dp(20), theme.accent));
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setPadding(dp(8), dp(8), dp(8), dp(8));
        iv.setBackground(UiFx.neon(this, theme, false, 10));
        r.addView(iv, new LinearLayout.LayoutParams(dp(38), dp(38)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, dp(8), 0);
        texts.addView(text(title, 15, theme.text, true));
        texts.addView(text(sub, 12.5f, theme.muted, false));
        r.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        View dot = new View(this);
        dot.setBackground(card(theme.accent, 999, 0));
        r.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
        r.setOnClickListener(click);
        UiFx.pressScale(r);
        r.setTag((title + " " + sub).toLowerCase());
        if (systemsTabs && currentCat != null) {
            currentCat.addView(r);
        } else {
            content.addView(r);
        }
    }

    private void build() {
        String mode = getIntent() == null ? "systems"
                : getIntent().getStringExtra("mode");
        if (mode == null) mode = "systems";
        if ("code".equals(mode)) { buildCode(); return; }
        if ("plugin".equals(mode)) { buildPlugin(); return; }
        header("Systems", "Every system built in. One APK.");
        systemsTabsBar();
        section("Core");
        row("🐧", "Ubuntu", ubuntuStatus(), v -> ubuntuScreen());
        row("⌨", "Terminal", "Ubuntu shell inside the app",
                v -> startActivity(new Intent(this, TerminalActivity.class)));
        row("🤖", "Agent Harness", "Model + Harness = Agent",
                v -> showText("Agent Harness",
                        "Own native plugin harness in harness "
                        + "style. Core stays small: chat, session log, "
                        + "Approve/Reject. Everything else is a plugin "
                        + "you can turn ON or OFF in Plugin. The agent "
                        + "can install and register new plugins, skills "
                        + "and MCP servers itself."));
        row("🧩", "Plugins", pluginCount(), v -> openMode("plugin"));
        row("📚", "Skills", "SKILL.md skills in /root/skills",
                v -> openSettings("Agent Skills"));
        row("🔌", "MCP Servers", "Tool servers, agent can add more",
                v -> openSettings("MCP Servers"));
        row("💻", "Code Editor", "Projects and files",
                v -> openMode("code"));
        row("🌐", "Git", "Status, diff, commit in Ubuntu",
                v -> gitScreen());
        row("📁", "Files", "Browse Ubuntu /root",
                v -> fileBrowser(new File(rootfs(), "root")));
        row("🧠", "Memory", "What the agent remembers",
                v -> openSettings("Agent Memory"));
        row("🎤", "Mic + Voice", "Record, transcribe, read replies",
                v -> openSettings("Speech-to-Text"));
        row("💾", "Backup", "Whole Ubuntu backup and restore",
                v -> openSettings("Backup & Restore"));
        row("🌐", "Local Web", "Preview web apps in the app",
                v -> startActivity(new Intent(this, LocalWebActivity.class)));
        row("🔀", "Proxy", "http, https, socks5 for AI traffic",
                v -> proxyScreen());
        row("🔔", "Notifications", "Agent done, approval, backup",
                v -> openSettings("Notifications"));
        row("🎨", "Themes", "Matrix AI, Orb, Aurora, Galaxy, Pulse, Crystal, Solar, Pearl, Void, Holo",
                v -> openSettings("Appearance"));

        section("Power 1-16");
        row("👥", "1 Sub-agent Team", "Plan, implement, review together",
                v -> toChat("/team "));
        row("📅", "2 Plan + Todo", "Steps with ticks",
                v -> todoScreen());
        row("💾", "3 Checkpoint Undo", "Snapshot before big changes",
                v -> checkpointScreen());
        row("💻", "4 Diff Review", "Changed lines before Approve",
                v -> runUbuntu("cd /root && git diff 2>/dev/null | head -200; "
                        + "echo ---; git status --short 2>/dev/null",
                        "Diff Review"));
        row("📊", "5 Token Usage", "Tokens, cost, context",
                v -> openSettings("Token Usage"));
        row("🖼", "6 Vision Attach", "Send an image to the agent",
                v -> toChat(""));
        row("🖼", "7 Media Preview", "Files the agent made",
                v -> fileBrowser(new File(rootfs(), "root/output")));
        row("📅", "8 Scheduler", "Agent tasks on a schedule",
                v -> openSettings("Scheduled Tasks"));
        row("🔑", "9 Remote CLI SSH", "Key-only, password login OFF",
                v -> openSettings("Remote CLI"));
        row("🌐", "10 Web Browser", "Agent reads docs and sites",
                v -> webFetchScreen());
        row("💻", "11 Python + Node", "Check or install in Ubuntu",
                v -> packagesScreen());
        row("🎬", "12 FFmpeg", "Video and audio tools",
                v -> packagesScreen());
        row("💽", "13 SQLite Database", "Create and query a database",
                v -> sqliteScreen());
        row("🧪", "14 API Tester", "Vision, tools, coding check",
                v -> apiTesterScreen());
        row("🐛", "15 Error Log", "Every error recorded",
                v -> openSettings("Error Log"));
        row("📦", "16 Export Zip", "Project, chat, setup as one file",
                v -> exportZip());

        section("More 17-32");
        row("🔀", "17 Multi Provider", "Many providers, one tap switch",
                v -> openSettings("AI Provider"));
        row("🧠", "18 Thinking Control", "Off, low, medium, high",
                v -> openSettings("AI Provider"));
        row("⌨", "19 Slash Commands", "Type / in chat",
                v -> showText("Slash Commands",
                        "/new /chats /clear /help /web /files /output "
                        + "/skills /skill /mcp /memory /run /status "
                        + "/agent /tools /terminal /settings /stop "
                        + "/image /team /plugins /plugin /split\n\n"
                        + "Type / in the chat composer and tap one."));
        row("📚", "20 Prompt Library", "Saved prompts, tap to use",
                v -> promptLibrary());
        row("🔍", "21 Search Everything", "Chats, files, code, skills",
                v -> searchScreen());
        row("🔑", "22 App Lock", "PIN lock for the app",
                v -> appLockScreen());
        row("📱", "23 Home Widget", "Chat, Terminal, Local Web widget",
                v -> showText("Home Widget",
                        "Long-press your home screen, tap Widgets, "
                        + "find Mdroid AI and place it. Buttons "
                        + "open Chat, Terminal and Local Web."));
        row("↗", "24 Share to App", "Share text or files into chat",
                v -> showText("Share to App",
                        "In any other app tap Share and choose Mdroid AI "
                        + "Code Pro. Text lands in the composer, files "
                        + "and images attach to the chat."));
        row("⧉", "25 Clipboard Tools", "Copy, paste, history",
                v -> clipboardScreen());
        row("📷", "26 Screenshot OCR", "Read text from an image",
                v -> pickImage("ocr"));
        row("📄", "27 PDF Reader", "Open a PDF, ask the agent",
                v -> pickPdf());
        row("🖼", "28 Image Editor", "Resize, rotate, convert",
                v -> pickImage("edit"));
        row("📷", "29 QR Scanner", "Scan a QR code with camera",
                v -> pickImage("qr"));
        row("⬇", "30 Download Manager", "Download with progress",
                v -> downloadScreen());
        row("♻", "31 Storage Cleaner", "Cache sizes, safe clean",
                v -> storageScreen());
        row("🔁", "32 Self Update", "Check for a new version",
                v -> selfUpdate());

        section("Pro 33-48");
        row("🧩", "33 Workflow Builder", "Steps that run in order",
                v -> workflowScreen());
        row("🤖", "34 Agent Profiles", "Coding, Chat, Research",
                v -> profilesScreen());
        row("📚", "35 Custom Rules", "Your rules for the agent",
                v -> customRules());
        row("🛡", "36 Approval Modes", "Ask, Auto-safe, Approve-all",
                v -> openSettings("MCP Servers"));
        row("🔑", "37 Secrets Vault", "Encrypted secrets storage",
                v -> vaultScreen());
        row("🧪", "38 Model Checker", "Catch fake model claims",
                v -> apiTesterScreen());
        row("💰", "39 Cost Guard", "Daily token and cost limit",
                v -> costGuard());
        row("🧠", "40 Context Saver", "Long chats summarised",
                v -> contextSaver());
        row("🔁", "41 Resume Session", "Continue where you left off",
                v -> toChat(""));
        row("🔀", "42 Branch Chat", "Try another path, keep original",
                v -> branchChat());
        row("✏", "43 Code Formatter", "Format code in Ubuntu",
                v -> formatterScreen());
        row("🧪", "44 Test Runner", "Run project tests",
                v -> testRunner());
        row("🌐", "45 Port Manager", "Servers and open ports",
                v -> runUbuntu("ss -tlnp 2>/dev/null || netstat -tlnp "
                        + "2>/dev/null || cat /proc/net/tcp",
                        "Port Manager"));
        row("🔗", "46 Tunnel Preview", "Share a preview link",
                v -> tunnelScreen());
        row("🔤", "47 Translate", "Translate with your model",
                v -> translateScreen());
        row("📄", "48 Summarize", "Long text to key points",
                v -> summarizeScreen());

        section("Repair and tools");
        row("🐛", "49 Automatic Error Detection & Repair",
                "Watch, explain, fix, retest",
                v -> repairScreen());
        row("🛠", "50 AI Agent Tool Execution",
                "The agent hands: 8 built-in tools",
                v -> toolScreen());
    }

    private void buildCode() {
        header("Projects + Code", "Files live in Ubuntu /root");
        row("📁", "Projects", "Folders in /root",
                v -> fileBrowser(new File(rootfs(), "root")));
        row("💻", "Code Editor", "Open and edit a file",
                v -> fileBrowser(new File(rootfs(), "root")));
        row("🧪", "Run Test", "Run project tests in Ubuntu",
                v -> testRunner());
        row("🌐", "Git Diff", "Changed lines",
                v -> runUbuntu("cd /root && git diff 2>/dev/null | head -200",
                        "Git Diff"));
        row("📦", "Export Zip", "Export /root/project",
                v -> exportZip());
    }

    private void buildPlugin() {
        header("Plugin", "Harness control center");
        section("Catalog and systems");
        row("\uD83E\uDDE9", "Tool Catalog",
                "453 tools, 26 categories",
                v -> startActivity(new Intent(this,
                        ToolCatalogActivity.class)));
        row("\uD83E\uDDE9", "Systems",
                "All 50 built-in systems, ON or OFF",
                v -> openMode("systems"));
        row("\uD83D\uDCDA", "Skills",
                "Install from file or link, create, update",
                v -> openSettings("Agent Skills"));
        row("\uD83D\uDD0C", "MCP Servers",
                "Add and control tool servers",
                v -> openSettings("MCP Servers"));
        row("\uD83D\uDC65", "Sub-agents",
                "Team, profiles, tasks, results",
                v -> toChat("/team "));
        row("\uD83E\uDD16", "Agent Profiles",
                "Coding, Chat, Research",
                v -> openMode("systems"));
        row("\uD83E\uDDE9", "Workflows",
                "Automatic step chains",
                v -> openMode("systems"));
        row("\uD83D\uDEE0", "Auto Repair",
                "Detect, fix, retest, max 3 tries",
                v -> openMode("systems"));
        section("Harness plugins ON or OFF");
        String[][] plugins = {
            {"terminal", "Terminal", "Ubuntu shell"},
            {"file_tools", "File Tools", "Read, write, edit files"},
            {"skills", "Skills", "SKILL.md skills"},
            {"mcp", "MCP", "Tool servers"},
            {"sub_agent", "Sub-agent", "Agent team"},
            {"memory", "Memory", "Remember projects"},
            {"web_fetch", "Web Fetch", "Read docs and sites"},
            {"proxy", "Proxy", "Network route"},
            {"blender", "Blender", "Hidden, off by default"},
            {"godot", "Godot", "Hidden, off by default"},
        };
        for (String[] p : plugins) {
            final String key = "plugin_" + p[0];
            boolean def = !p[0].equals("blender") && !p[0].equals("godot");
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setBackground(UiFx.neonRow(this, theme));
            r.setPadding(dp(14), dp(10), dp(14), dp(10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(10);
            r.setLayoutParams(lp);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text(p[1], 16, theme.text, true));
            texts.addView(text(p[2], 13, theme.muted, false));
            r.addView(texts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Switch sw = new Switch(this);
            sw.setChecked(sys().getBoolean(key, def));
            sw.setOnCheckedChangeListener((v, checked) -> {
                sys().edit().putBoolean(key, checked).apply();
                toast(p[1] + (checked ? " ON" : " OFF"));
            });
            r.addView(sw);
            content.addView(r);
        }
        section("Installed plugin bundles");
        try {
            List<Plugins.Plugin> list = Plugins.scan(this);
            if (list.isEmpty()) {
                content.addView(text("No plugin bundles installed yet. "
                        + "Ask the agent to install one, or use "
                        + "Settings, Agent Skills.", 14, theme.muted, false));
            }
            for (Plugins.Plugin pl : list) {
                row("🧩", pl.name, Plugins.isEnabled(this, pl)
                        ? "ON" : "OFF", v -> showText(pl.name,
                        "Toggle plugin bundles in Settings, "
                        + "Agent Skills, or with /plugin in chat."));
            }
        } catch (Exception e) {
            content.addView(text("Plugin scan: " + e.getMessage(),
                    14, theme.muted, false));
        }
    }

    // ---------- helpers ----------

    private File rootfs() {
        return RootfsInstaller.rootfsDir(this);
    }

    private String ubuntuStatus() {
        return RootfsInstaller.isInstalled(this)
                ? "Ubuntu 24.04 installed" : "Not installed yet";
    }

    private String pluginCount() {
        String[] keys = {"terminal", "file_tools", "skills", "mcp",
                "sub_agent", "memory", "web_fetch", "proxy"};
        int on = 0;
        for (String k : keys) {
            if (sys().getBoolean("plugin_" + k, true)) on++;
        }
        return on + " plugins ON";
    }

    private void openMode(String mode) {
        Intent i = new Intent(this, SystemsActivity.class);
        i.putExtra("mode", mode);
        startActivity(i);
    }

    private void openSettings(String section) {
        Intent i = new Intent(this, SettingsActivity.class);
        if (section != null) i.putExtra("open_section", section);
        startActivity(i);
    }

    private void toChat(String prefill) {
        Intent i = new Intent(this, MdroidShellActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (prefill != null && !prefill.isEmpty()) {
            i.putExtra("prefill", prefill);
        }
        startActivity(i);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this,
                getResources().getIdentifier("MdroidDialog", "style",
                        getPackageName()));
    }

    private void showText(String title, String body) {
        ScrollView sv = new ScrollView(this);
        TextView t = text(body == null ? "" : body, 14, theme.text, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setPadding(dp(20), dp(14), dp(20), dp(14));
        t.setTextIsSelectable(true);
        sv.addView(t);
        dialog().setTitle(title).setView(sv)
                .setPositiveButton("OK", null)
                .setNeutralButton("Copy", (d, w) -> copy(body))
                .show();
    }

    private void copy(String s) {
        ClipboardManager cm = (ClipboardManager)
                getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Mdroid AI",
                    s == null ? "" : s));
            toast("Copied");
        }
    }

    private interface InputCb { void on(String value); }

    private void inputDialog(String title, String hint, String initial,
                             InputCb cb) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(initial == null ? "" : initial);
        e.setTextColor(theme.text);
        e.setHintTextColor(theme.muted);
        e.setPadding(dp(20), dp(14), dp(20), dp(14));
        dialog().setTitle(title).setView(e)
                .setPositiveButton("OK", (d, w) ->
                        cb.on(e.getText().toString()))
                .setNegativeButton("Cancel", null).show();
    }

    private void runUbuntu(String command, String title) {
        if (!RootfsInstaller.isInstalled(this)) {
            showText(title, "Ubuntu is not installed yet. "
                    + "Open Terminal once to install it.");
            return;
        }
        toast("Running...");
        new Thread(() -> {
            String out;
            try {
                Process p = UbuntuRunner.processBuilder(this, command)
                        .redirectErrorStream(true).start();
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(p.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append("\n");
                        if (sb.length() > 12000) {
                            sb.append("...(truncated)\n");
                            break;
                        }
                    }
                }
                int code = p.waitFor();
                out = sb.toString() + "\n[exit " + code + "]";
                if (code != 0) {
                    LogBuffer.log("error", title + " exit " + code
                            + ": " + sb.toString());
                }
            } catch (Exception e) {
                out = "Error: " + e.getMessage();
            }
            final String result = out;
            runOnUiThread(() -> showText(title, result));
        }).start();
    }

    private interface ProviderCb { void on(String reply); }

    private void providerCall(String prompt, ProviderCb cb) {
        String base = prefs().getString("base_url", "").trim();
        String model = prefs().getString("model", "").trim();
        String key = prefs().getString("api_key", "").trim();
        if (base.isEmpty() || model.isEmpty()) {
            showText("Setup AI first",
                    "Add your provider base URL and model in "
                    + "Settings, AI Provider. Nothing is built in: "
                    + "your provider, your key.");
            return;
        }
        toast("Asking your model...");
        new Thread(() -> {
            String reply;
            try {
                String url = base.endsWith("/") ? base + "chat/completions"
                        : base + "/chat/completions";
                if (base.endsWith("/chat/completions")) url = base;
                HttpURLConnection c = (HttpURLConnection)
                        new URL(url).openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(30000);
                c.setReadTimeout(120000);
                c.setRequestProperty("Content-Type", "application/json");
                if (!key.isEmpty()) {
                    c.setRequestProperty("Authorization", "Bearer " + key);
                }
                JSONObject body = new JSONObject();
                body.put("model", model);
                JSONArray msgs = new JSONArray();
                msgs.put(new JSONObject().put("role", "user")
                        .put("content", prompt));
                body.put("messages", msgs);
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.toString()
                            .getBytes(StandardCharsets.UTF_8));
                }
                int code = c.getResponseCode();
                InputStream in = code >= 200 && code < 300
                        ? c.getInputStream() : c.getErrorStream();
                String resp = readAll(in);
                if (code >= 200 && code < 300) {
                    JSONObject j = new JSONObject(resp);
                    reply = ToolMarkup.clean(
                            j.getJSONArray("choices")
                                    .getJSONObject(0)
                                    .getJSONObject("message")
                                    .optString("content",
                                            "(empty reply)"));
                    JSONObject usage = j.optJSONObject("usage");
                    if (usage != null) {
                        long total = usage.optLong("total_tokens", 0);
                        prefs().edit().putLong("token_total",
                                prefs().getLong("token_total", 0) + total)
                                .apply();
                    }
                } else {
                    reply = ProviderErrors.cleanHttp(code, resp);
                }
            } catch (Exception e) {
                reply = ProviderErrors.cleanException(e);
            }
            final String r = reply;
            runOnUiThread(() -> cb.on(r));
        }).start();
    }

    private String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString("UTF-8");
    }

    // ---------- screens ----------

    private void ubuntuScreen() {
        if (RootfsInstaller.isInstalled(this)) {
            runUbuntu("uname -a; cat /etc/os-release | head -2; "
                    + "df -h / | tail -1; free -m | head -2", "Ubuntu");
        } else {
            dialog().setTitle("Install Ubuntu")
                    .setMessage("Ubuntu 24.04 is bundled in the APK. "
                            + "Install it now? No download needed.")
                    .setPositiveButton("Install", (d, w) -> installUbuntu())
                    .setNegativeButton("Cancel", null).show();
        }
    }

    private void installUbuntu() {
        toast("Installing Ubuntu...");
        new Thread(() -> {
            try {
                RootfsInstaller.install(this,
                        new RootfsInstaller.Progress() {
                            @Override public void onStatus(String m) { }
                            @Override public void onCopyProgress(
                                    long done, long total) { }
                        });
                runOnUiThread(() -> {
                    toast("Ubuntu installed");
                    recreate();
                });
            } catch (Exception e) {
                runOnUiThread(() -> showText("Ubuntu install failed",
                        String.valueOf(e.getMessage())));
            }
        }).start();
    }

    private void gitScreen() {
        String[] items = {"Status", "Diff", "Log", "Commit all"};
        dialog().setTitle("Git").setItems(items, (d, w) -> {
            if (w == 0) runUbuntu("cd /root && git status", "Git Status");
            else if (w == 1) runUbuntu("cd /root && git diff | head -200",
                    "Git Diff");
            else if (w == 2) runUbuntu("cd /root && git log --oneline -10",
                    "Git Log");
            else inputDialog("Commit message", "message", "update", msg ->
                    runUbuntu("cd /root && git add -A && git -c "
                            + "user.email=agent@local -c user.name=Agent "
                            + "commit -m '" + msg.replace("'", "")
                            + "' ; git status --short", "Git Commit"));
        }).show();
    }

    private void proxyScreen() {
        inputDialog("Proxy URL",
                "http://host:port or socks5://host:port, empty = direct",
                sys().getString("proxy_url", ""), v -> {
                    sys().edit().putString("proxy_url", v.trim()).apply();
                    toast(v.trim().isEmpty() ? "Direct connection"
                            : "Proxy saved. AI traffic uses it; "
                            + "local services stay direct.");
                });
    }

    private void todoScreen() {
        List<String> items = loadList("todos");
        String[] arr = items.toArray(new String[0]);
        dialog().setTitle("Plan + Todo")
                .setItems(arr, (d, w) -> {
                    String it = items.get(w);
                    items.set(w, it.startsWith("[x] ")
                            ? "[ ] " + it.substring(4)
                            : "[x] " + it.substring(4));
                    saveList("todos", items);
                    todoScreen();
                })
                .setPositiveButton("Add", (d, w) ->
                        inputDialog("New todo", "step", "", v -> {
                            if (!v.trim().isEmpty()) {
                                items.add("[ ] " + v.trim());
                                saveList("todos", items);
                            }
                            todoScreen();
                        }))
                .setNeutralButton("Clear done", (d, w) -> {
                    items.removeIf(s -> s.startsWith("[x] "));
                    saveList("todos", items);
                    todoScreen();
                })
                .setNegativeButton("Close", null).show();
    }

    private List<String> loadList(String key) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sys().getString(key, "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private void saveList(String key, List<String> items) {
        JSONArray a = new JSONArray();
        for (String s : items) a.put(s);
        sys().edit().putString(key, a.toString()).apply();
    }

    private void checkpointScreen() {
        String[] items = {"Create checkpoint", "List checkpoints",
                "Restore latest"};
        dialog().setTitle("Checkpoint Undo").setItems(items, (d, w) -> {
            File dir = new File(getFilesDir(), "checkpoints");
            dir.mkdirs();
            if (w == 0) {
                toast("Saving checkpoint...");
                new Thread(() -> {
                    try {
                        File src = new File(rootfs(), "root/project");
                        if (!src.exists()) src = new File(rootfs(), "root");
                        File zip = new File(dir, "checkpoint-"
                                + System.currentTimeMillis() + ".zip");
                        zipFolder(src, zip);
                        runOnUiThread(() -> showText("Checkpoint saved",
                                zip.getAbsolutePath() + "\n"
                                + (zip.length() / 1024) + " KB"));
                    } catch (Exception e) {
                        runOnUiThread(() -> showText("Checkpoint failed",
                                String.valueOf(e.getMessage())));
                    }
                }).start();
            } else if (w == 1) {
                File[] f = dir.listFiles();
                StringBuilder sb = new StringBuilder();
                if (f != null) for (File x : f) {
                    sb.append(x.getName()).append("  ")
                            .append(x.length() / 1024).append(" KB\n");
                }
                showText("Checkpoints", sb.length() == 0
                        ? "No checkpoints yet." : sb.toString());
            } else {
                showText("Restore checkpoint",
                        "Ask the agent in chat: restore my latest "
                        + "checkpoint. It unzips with approval, so "
                        + "nothing is overwritten silently.");
            }
        }).show();
    }

    private void zipFolder(File src, File zip) throws Exception {
        try (ZipOutputStream zos = new ZipOutputStream(
                new FileOutputStream(zip))) {
            zipInto(src, src, zos);
        }
    }

    private void zipInto(File root, File f, ZipOutputStream zos)
            throws Exception {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) zipInto(root, k, zos);
            return;
        }
        String name = root.toURI().relativize(f.toURI()).getPath();
        zos.putNextEntry(new ZipEntry(name));
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
        }
        zos.closeEntry();
    }

    private void webFetchScreen() {
        inputDialog("Fetch URL", "https://...", "", url -> {
            if (url.trim().isEmpty()) return;
            toast("Fetching...");
            new Thread(() -> {
                String out;
                try {
                    HttpURLConnection c = (HttpURLConnection)
                            new URL(url.trim()).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(30000);
                    c.setRequestProperty("User-Agent", "MdroidAI/0.1");
                    String html = readAll(c.getInputStream());
                    String textOnly = html
                            .replaceAll("(?is)<script.*?</script>", " ")
                            .replaceAll("(?is)<style.*?</style>", " ")
                            .replaceAll("<[^>]+>", " ")
                            .replaceAll("\\s+", " ").trim();
                    out = textOnly.length() > 6000
                            ? textOnly.substring(0, 6000) : textOnly;
                } catch (Exception e) {
                    out = "Error: " + e.getMessage();
                }
                final String r = out;
                runOnUiThread(() -> showText("Web Fetch", r));
            }).start();
        });
    }

    private void packagesScreen() {
        String[] items = {"Check Python, Node, FFmpeg, Git, SQLite",
                "Install Python + Node + Git + SQLite",
                "Install FFmpeg"};
        dialog().setTitle("Ubuntu packages").setItems(items, (d, w) -> {
            if (w == 0) {
                runUbuntu("python3 --version; node --version; "
                        + "ffmpeg -version 2>/dev/null | head -1; "
                        + "git --version; sqlite3 --version",
                        "Package check");
            } else if (w == 1) {
                runUbuntu("apt-get update && DEBIAN_FRONTEND=noninteractive "
                        + "apt-get install -y python3 nodejs git sqlite3 "
                        + "curl ca-certificates unzip",
                        "Install packages");
            } else {
                runUbuntu("apt-get update && DEBIAN_FRONTEND=noninteractive "
                        + "apt-get install -y ffmpeg", "Install FFmpeg");
            }
        }).show();
    }

    private void sqliteScreen() {
        inputDialog("SQLite SQL",
                "CREATE TABLE t(a); INSERT INTO t VALUES(1); SELECT * FROM t;",
                "SELECT sqlite_version();", sql -> {
                    try {
                        File dbFile = new File(getFilesDir(), "app.db");
                        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(
                                dbFile, null);
                        StringBuilder sb = new StringBuilder();
                        for (String stmt : sql.split(";")) {
                            String s = stmt.trim();
                            if (s.isEmpty()) continue;
                            if (s.toUpperCase().startsWith("SELECT")
                                    || s.toUpperCase().startsWith("PRAGMA")) {
                                Cursor cur = db.rawQuery(s, null);
                                while (cur.moveToNext()) {
                                    for (int i = 0; i < cur.getColumnCount(); i++) {
                                        sb.append(cur.getColumnName(i))
                                                .append("=")
                                                .append(cur.getString(i))
                                                .append("  ");
                                    }
                                    sb.append("\n");
                                }
                                cur.close();
                            } else {
                                db.execSQL(s);
                                sb.append("OK: ").append(s).append("\n");
                            }
                        }
                        db.close();
                        showText("SQLite", sb.toString());
                    } catch (Exception e) {
                        showText("SQLite error", String.valueOf(e.getMessage()));
                    }
                });
    }

    private void apiTesterScreen() {
        String[] items = {"Chat test", "Coding test", "Tools test",
                "Vision test (attach in chat)"};
        dialog().setTitle("API Tester / Model Checker")
                .setItems(items, (d, w) -> {
                    if (w == 0) providerCall(
                            "Reply with exactly: OK", r ->
                            showText("Chat test", r));
                    else if (w == 1) providerCall(
                            "Write a Python function add(a,b) and show "
                            + "add(2,3) result. Code only.", r ->
                            showText("Coding test", r));
                    else if (w == 2) providerCall(
                            "If you support tool calling, say TOOLS-READY. "
                            + "The real tool test is asking the agent in "
                            + "chat to create a file: approval card must "
                            + "appear.", r -> showText("Tools test", r));
                    else toChat("Describe this image exactly: ");
                }).show();
    }

    private void exportZip() {
        toast("Exporting...");
        new Thread(() -> {
            try {
                File src = new File(rootfs(), "root/project");
                if (!src.exists()) src = new File(rootfs(), "root/output");
                src.mkdirs();
                File zip = new File(getExternalFilesDir(null),
                        "mdroid-ai-export-"
                        + System.currentTimeMillis() + ".zip");
                zipFolder(src, zip);
                runOnUiThread(() -> showText("Export Zip",
                        zip.getAbsolutePath() + "\n"
                        + (zip.length() / 1024) + " KB"));
            } catch (Exception e) {
                runOnUiThread(() -> showText("Export failed",
                        String.valueOf(e.getMessage())));
            }
        }).start();
    }

    private void promptLibrary() {
        List<String> items = loadList("prompts");
        if (items.isEmpty()) {
            items.add("Check this project, list files, run tests");
            items.add("Explain this error simply, fix cause, retest");
            saveList("prompts", items);
        }
        dialog().setTitle("Prompt Library")
                .setItems(items.toArray(new String[0]),
                        (d, w) -> toChat(items.get(w)))
                .setPositiveButton("Add", (d, w) ->
                        inputDialog("New prompt", "prompt", "", v -> {
                            if (!v.trim().isEmpty()) {
                                items.add(v.trim());
                                saveList("prompts", items);
                            }
                            promptLibrary();
                        }))
                .setNegativeButton("Close", null).show();
    }

    private void searchScreen() {
        inputDialog("Search", "word to find", "", q -> {
            if (q.trim().isEmpty()) return;
            runUbuntu("grep -ril '" + q.replace("'", "")
                    + "' /root --exclude-dir=.cache 2>/dev/null | head -50; "
                    + "echo ---; ls /root/skills 2>/dev/null",
                    "Search: " + q);
        });
    }

    private void appLockScreen() {
        boolean has = sys().contains("app_lock_pin");
        String[] items = has
                ? new String[]{"Change PIN", "Remove PIN"}
                : new String[]{"Set PIN"};
        dialog().setTitle("App Lock").setItems(items, (d, w) -> {
            if (has && w == 1) {
                sys().edit().remove("app_lock_pin").apply();
                toast("App Lock off");
            } else {
                inputDialog("Set PIN", "4+ digits", "", pin -> {
                    if (pin.trim().length() >= 4) {
                        sys().edit().putString("app_lock_pin",
                                Integer.toString(pin.trim().hashCode()))
                                .apply();
                        toast("App Lock on. PIN asked on next open.");
                    } else toast("PIN too short");
                });
            }
        }).show();
    }

    private void clipboardScreen() {
        ClipboardManager cm = (ClipboardManager)
                getSystemService(CLIPBOARD_SERVICE);
        String cur = "";
        if (cm != null && cm.hasPrimaryClip()
                && cm.getPrimaryClip().getItemCount() > 0) {
            CharSequence cs = cm.getPrimaryClip().getItemAt(0)
                    .coerceToText(this);
            cur = cs == null ? "" : cs.toString();
        }
        List<String> hist = loadList("clip_history");
        if (!cur.isEmpty() && (hist.isEmpty()
                || !hist.get(0).equals(cur))) {
            hist.add(0, cur);
            while (hist.size() > 20) hist.remove(hist.size() - 1);
            saveList("clip_history", hist);
        }
        final String curFinal = cur;
        dialog().setTitle("Clipboard Tools")
                .setItems(hist.toArray(new String[0]),
                        (d, w) -> copy(hist.get(w)))
                .setPositiveButton("Use in chat",
                        (d, w) -> toChat(curFinal))
                .setNegativeButton("Close", null).show();
    }

    private void pickImage(String mode) {
        pendingImageMode = mode;
        Intent i = new Intent(Intent.ACTION_PICK,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
        startActivityForResult(i, REQ_IMAGE);
    }

    private void pickPdf() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("application/pdf");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, REQ_PDF);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_PDF) {
            toChat("Read this PDF and summarize it. File: "
                    + displayName(uri));
            toast("PDF name sent to chat. Attach it with + if needed.");
            return;
        }
        if (req != REQ_IMAGE) return;
        try {
            Bitmap bmp = MediaStore.Images.Media.getBitmap(
                    getContentResolver(), uri);
            if ("edit".equals(pendingImageMode)) {
                imageEditor(bmp);
            } else if ("qr".equals(pendingImageMode)) {
                visionAsk(bmp, "Read the QR code in this image. "
                        + "Reply with its exact content only. "
                        + "If there is no QR code, say NO-QR.");
            } else {
                visionAsk(bmp, "Read all text in this image exactly, "
                        + "line by line. No extra words.");
            }
        } catch (Exception e) {
            showText("Image error", String.valueOf(e.getMessage()));
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null,
                null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) { }
        return uri.toString();
    }

    private void visionAsk(Bitmap bmp, String prompt) {
        String base = prefs().getString("base_url", "").trim();
        String model = prefs().getString("model", "").trim();
        String key = prefs().getString("api_key", "").trim();
        if (base.isEmpty() || model.isEmpty()) {
            showText("Setup AI first",
                    "Vision needs your provider. Add it in Settings, "
                    + "AI Provider.");
            return;
        }
        toast("Asking your vision model...");
        new Thread(() -> {
            String reply;
            try {
                Bitmap small = Bitmap.createScaledBitmap(bmp, 1024,
                        Math.max(1, bmp.getHeight() * 1024
                                / Math.max(1, bmp.getWidth())), true);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                small.compress(Bitmap.CompressFormat.JPEG, 85, bos);
                String b64 = Base64.encodeToString(bos.toByteArray(),
                        Base64.NO_WRAP);
                String url = base.endsWith("/chat/completions") ? base
                        : (base.endsWith("/") ? base + "chat/completions"
                        : base + "/chat/completions");
                HttpURLConnection c = (HttpURLConnection)
                        new URL(url).openConnection();
                c.setRequestMethod("POST");
                c.setConnectTimeout(30000);
                c.setReadTimeout(120000);
                c.setRequestProperty("Content-Type", "application/json");
                if (!key.isEmpty()) {
                    c.setRequestProperty("Authorization", "Bearer " + key);
                }
                JSONObject body = new JSONObject();
                body.put("model", model);
                JSONArray content = new JSONArray();
                content.put(new JSONObject().put("type", "text")
                        .put("text", prompt));
                content.put(new JSONObject().put("type", "image_url")
                        .put("image_url", new JSONObject().put("url",
                                "data:image/jpeg;base64," + b64)));
                JSONArray msgs = new JSONArray();
                msgs.put(new JSONObject().put("role", "user")
                        .put("content", content));
                body.put("messages", msgs);
                c.setDoOutput(true);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(body.toString()
                            .getBytes(StandardCharsets.UTF_8));
                }
                int code = c.getResponseCode();
                String resp = readAll(code >= 200 && code < 300
                        ? c.getInputStream() : c.getErrorStream());
                reply = code >= 200 && code < 300
                        ? ToolMarkup.clean(new JSONObject(resp)
                                .getJSONArray("choices")
                                .getJSONObject(0)
                                .getJSONObject("message")
                                .optString("content", "(empty)"))
                        : ProviderErrors.cleanHttp(code, resp);
            } catch (Exception e) {
                reply = ProviderErrors.cleanException(e);
            }
            final String r = reply;
            runOnUiThread(() -> showText("Result", r));
        }).start();
    }

    private void imageEditor(Bitmap bmp) {
        String[] items = {"Resize to 1024 wide", "Rotate 90 degrees",
                "Save as PNG", "Save as JPEG"};
        dialog().setTitle("Image Editor").setItems(items, (d, w) -> {
            try {
                Bitmap out = bmp;
                String ext = "jpg";
                if (w == 0) {
                    out = Bitmap.createScaledBitmap(bmp, 1024,
                            Math.max(1, bmp.getHeight() * 1024
                                    / Math.max(1, bmp.getWidth())), true);
                } else if (w == 1) {
                    Matrix m = new Matrix();
                    m.postRotate(90);
                    out = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(),
                            bmp.getHeight(), m, true);
                } else if (w == 2) {
                    ext = "png";
                }
                File dir = new File(rootfs(), "root/output");
                dir.mkdirs();
                File f = new File(dir, "edited-"
                        + System.currentTimeMillis() + "." + ext);
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    out.compress("png".equals(ext)
                            ? Bitmap.CompressFormat.PNG
                            : Bitmap.CompressFormat.JPEG, 90, fos);
                }
                showText("Image saved", f.getAbsolutePath());
            } catch (Exception e) {
                showText("Image editor error",
                        String.valueOf(e.getMessage()));
            }
        }).show();
    }

    private void downloadScreen() {
        inputDialog("Download URL", "https://...", "", url -> {
            if (url.trim().isEmpty()) return;
            toast("Downloading...");
            new Thread(() -> {
                String result;
                try {
                    HttpURLConnection c = (HttpURLConnection)
                            new URL(url.trim()).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(60000);
                    long total = c.getContentLengthLong();
                    String name = url.trim();
                    name = name.substring(name.lastIndexOf('/') + 1);
                    if (name.isEmpty()) name = "download.bin";
                    File dir = new File(rootfs(), "root/output");
                    dir.mkdirs();
                    File f = new File(dir, name);
                    long done = 0;
                    try (InputStream in = c.getInputStream();
                         FileOutputStream out = new FileOutputStream(f)) {
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                            done += n;
                        }
                    }
                    result = f.getAbsolutePath() + "\n" + done + " bytes"
                            + (total > 0 ? " of " + total : "");
                } catch (Exception e) {
                    result = "Error: " + e.getMessage();
                }
                final String r = result;
                runOnUiThread(() -> showText("Download Manager", r));
            }).start();
        });
    }

    private void storageScreen() {
        long cache = folderSize(getCacheDir());
        long files = folderSize(getFilesDir());
        dialog().setTitle("Storage Cleaner")
                .setMessage("Cache: " + (cache / 1024) + " KB\n"
                        + "App files incl. Ubuntu: "
                        + (files / 1024 / 1024) + " MB\n\n"
                        + "Clean cache only. Ubuntu and chats stay.")
                .setPositiveButton("Clean cache", (d, w) -> {
                    deleteChildren(getCacheDir());
                    toast("Cache cleaned");
                })
                .setNegativeButton("Close", null).show();
    }

    private long folderSize(File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long total = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) total += folderSize(k);
        return total;
    }

    private void deleteChildren(File f) {
        File[] kids = f == null ? null : f.listFiles();
        if (kids != null) for (File k : kids) {
            if (k.isDirectory()) deleteChildren(k);
            k.delete();
        }
    }

    private void selfUpdate() {
        showText("Self Update",
                "Mdroid AI "
                + MdroidKnowledge.installedVersion(this)
                + "\n\n"
                + "No update server is built in, so this app cannot "
                + "honestly check online yet. Install a newer "
                + "Mdroid-AI APK over this one to update; "
                + "chats, Ubuntu and settings stay.");
    }

    private void workflowScreen() {
        List<String> steps = loadList("workflow");
        dialog().setTitle("Workflow Builder")
                .setItems(steps.toArray(new String[0]), null)
                .setPositiveButton("Add step", (d, w) ->
                        inputDialog("Workflow step", "step", "", v -> {
                            if (!v.trim().isEmpty()) {
                                steps.add(v.trim());
                                saveList("workflow", steps);
                            }
                            workflowScreen();
                        }))
                .setNeutralButton("Run workflow", (d, w) -> {
                    StringBuilder sb = new StringBuilder(
                            "Run this workflow in order, approve each "
                            + "tool, report each step:\n");
                    for (int i = 0; i < steps.size(); i++) {
                        sb.append(i + 1).append(". ")
                                .append(steps.get(i)).append("\n");
                    }
                    toChat(sb.toString());
                })
                .setNegativeButton("Close", null).show();
    }

    private void profilesScreen() {
        String[] items = {"Coding", "Chat", "Research"};
        dialog().setTitle("Agent Profiles").setItems(items, (d, w) -> {
            sys().edit().putString("agent_profile", items[w]).apply();
            prefs().edit().putString("custom_prompt_0",
                    "Profile: " + items[w] + ". "
                    + prefs().getString("custom_prompt_0", ""))
                    .apply();
            toast("Profile: " + items[w]);
        }).show();
    }

    private void customRules() {
        inputDialog("Custom Rules", "Rules the agent always follows",
                prefs().getString("custom_prompt_0", ""), v -> {
                    prefs().edit().putString("custom_prompt_0", v).apply();
                    toast("Rules saved");
                });
    }

    private void vaultScreen() {
        String[] items = {"Save secret", "Read secret", "Delete secret"};
        dialog().setTitle("Secrets Vault").setItems(items, (d, w) -> {
            if (w == 0) {
                inputDialog("Secret name", "name", "", name ->
                        inputDialog("Secret value", "value", "", value -> {
                            try {
                                sys().edit().putString("vault_" + name,
                                        vaultEncrypt(value)).apply();
                                toast("Saved encrypted");
                            } catch (Exception e) {
                                showText("Vault error",
                                        String.valueOf(e.getMessage()));
                            }
                        }));
            } else if (w == 1) {
                inputDialog("Secret name", "name", "", name -> {
                    try {
                        String enc = sys().getString("vault_" + name, "");
                        showText(name, enc.isEmpty()
                                ? "No secret with that name."
                                : vaultDecrypt(enc));
                    } catch (Exception e) {
                        showText("Vault error",
                                String.valueOf(e.getMessage()));
                    }
                });
            } else {
                inputDialog("Secret name", "name", "", name -> {
                    sys().edit().remove("vault_" + name).apply();
                    toast("Deleted");
                });
            }
        }).show();
    }

    private SecretKey vaultKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias("mdroid_vault")) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry("mdroid_vault",
                    null)).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(
                android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore");
        kg.init(new android.security.keystore.KeyGenParameterSpec.Builder(
                "mdroid_vault",
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT
                        | android.security.keystore.KeyProperties
                        .PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties
                        .BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore
                        .KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return kg.generateKey();
    }

    private String vaultEncrypt(String plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, vaultKey());
        byte[] iv = c.getIV();
        byte[] enc = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
        byte[] all = new byte[iv.length + enc.length];
        System.arraycopy(iv, 0, all, 0, iv.length);
        System.arraycopy(enc, 0, all, iv.length, enc.length);
        return Base64.encodeToString(all, Base64.NO_WRAP);
    }

    private String vaultDecrypt(String stored) throws Exception {
        byte[] all = Base64.decode(stored, Base64.NO_WRAP);
        byte[] iv = new byte[12];
        System.arraycopy(all, 0, iv, 0, 12);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, vaultKey(),
                new GCMParameterSpec(128, iv));
        return new String(c.doFinal(all, 12, all.length - 12),
                StandardCharsets.UTF_8);
    }

    private void costGuard() {
        inputDialog("Daily token limit", "0 = no limit",
                Long.toString(sys().getLong("cost_daily_limit", 0)), v -> {
                    try {
                        sys().edit().putLong("cost_daily_limit",
                                Long.parseLong(v.trim())).apply();
                        toast("Cost Guard saved. Used total: "
                                + prefs().getLong("token_total", 0)
                                + " tokens");
                    } catch (Exception e) {
                        toast("Enter a number");
                    }
                });
    }

    private void contextSaver() {
        boolean on = sys().getBoolean("context_saver", true);
        dialog().setTitle("Context Saver")
                .setMessage("Long chats are summarised before sending "
                        + "so huge context does not fail. Currently "
                        + (on ? "ON" : "OFF") + ".")
                .setPositiveButton(on ? "Turn OFF" : "Turn ON", (d, w) -> {
                    sys().edit().putBoolean("context_saver", !on).apply();
                    toast("Context Saver " + (!on ? "ON" : "OFF"));
                })
                .setNegativeButton("Close", null).show();
    }

    private void branchChat() {
        toChat("Branch from here: keep the original chat safe and "
                + "try another path for this task: ");
        toast("Branch prompt ready in chat");
    }

    private void formatterScreen() {
        inputDialog("File to format", "/root/project/main.py", "", path ->
                runUbuntu("f='" + path.replace("'", "") + "'; "
                        + "case \"$f\" in *.py) python3 -m py_compile \"$f\" "
                        + "&& echo Python syntax OK;; "
                        + "*.js) node --check \"$f\" && echo JS syntax OK;; "
                        + "*.json) python3 -m json.tool \"$f\" > /tmp/fmt.json "
                        + "&& mv /tmp/fmt.json \"$f\" && echo JSON formatted;; "
                        + "*) echo No formatter for this type;; esac",
                        "Code Formatter"));
    }

    private void testRunner() {
        inputDialog("Test command", "cd /root/project && python3 -m pytest -q",
                sys().getString("test_command",
                        "cd /root && ls"), cmd -> {
                    sys().edit().putString("test_command", cmd).apply();
                    runUbuntu(cmd, "Test Runner");
                });
    }

    private void tunnelScreen() {
        showText("Tunnel Preview",
                "Start Local Web first, then use Remote CLI in "
                + "Settings for a key-only SSH tunnel. Free tunnel "
                + "addresses change every session and can drop; "
                + "the app never claims a tunnel works until a "
                + "real login succeeds.");
    }

    private void translateScreen() {
        inputDialog("Text to translate", "text", "", text ->
                providerCall("Translate this text. If it is English, "
                        + "translate it to the user's language. "
                        + "Otherwise translate it to English. "
                        + "Translation only:\n" + text,
                        r -> showText("Translate", r)));
    }

    private void summarizeScreen() {
        inputDialog("Text to summarize", "paste long text", "", text ->
                providerCall("Summarize into short key points:\n" + text,
                        r -> showText("Summarize", r)));
    }

    private void repairScreen() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(10));
        String[][] rows = {
            {"repair_detect", "Auto detect", "Watch commands, builds, tests"},
            {"repair_ask", "Ask before repair", "Approve repair first"},
            {"repair_checkpoint", "Checkpoint first", "Snapshot before fix"},
            {"repair_skill", "Save fix as skill", "Remember the fix"},
        };
        for (String[] r : rows) {
            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.addView(text(r[1], 15, theme.text, true));
            texts.addView(text(r[2], 12, theme.muted, false));
            line.addView(texts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Switch sw = new Switch(this);
            sw.setChecked(sys().getBoolean(r[0], true));
            sw.setOnCheckedChangeListener((v, c) ->
                    sys().edit().putBoolean(r[0], c).apply());
            line.addView(sw);
            box.addView(line);
        }
        TextView note = text("Max 3 tries, then stop and explain. "
                + "Dangerous fixes always ask first.", 13,
                theme.muted, false);
        note.setPadding(0, dp(12), 0, 0);
        box.addView(note);
        dialog().setTitle("Automatic Error Detection & Repair")
                .setView(box)
                .setPositiveButton("Repair last error", (d, w) ->
                        toChat("Automatic repair: read the last error "
                                + "from the Error Log, explain the cause "
                                + "simply, save a checkpoint, propose "
                                + "the fix for my approval, fix the "
                                + "cause, retest. Max 3 tries, then stop "
                                + "and explain. Save a successful fix "
                                + "as a skill."))
                .setNegativeButton("Close", null).show();
    }

    private void toolScreen() {
        showText("AI Agent Tool Execution",
                "Built-in tools the agent can execute:\n\n"
                + "run_bash - Ubuntu commands (approve first)\n"
                + "read_file - read files (direct)\n"
                + "write_file - write files (approve first)\n"
                + "edit_file - small edits (approve first)\n"
                + "search_code - search the project (direct)\n"
                + "web_fetch - read a web page (direct)\n"
                + "mcp_tool - MCP server tools (approve first)\n"
                + "sub_agent - delegate to agent team\n\n"
                + "Timeout, output limit, parallel tools and max "
                + "steps are enforced. The agent can install and "
                + "register new tools, skills and MCP servers.\n\n"
                + "Your model must support tool calling. Without "
                + "it the app warns clearly and chat is text only.");
    }

    private void fileBrowser(File dir) {
        if (!dir.exists()) dir.mkdirs();
        File[] kids = dir.listFiles();
        List<String> names = new ArrayList<>();
        List<File> files = new ArrayList<>();
        if (dir.getParentFile() != null
                && dir.getAbsolutePath().contains("root")) {
            names.add(".. (up)");
            files.add(dir.getParentFile());
        }
        if (kids != null) {
            java.util.Arrays.sort(kids, (a, b) -> {
                if (a.isDirectory() != b.isDirectory()) {
                    return a.isDirectory() ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            });
            for (File k : kids) {
                names.add((k.isDirectory() ? "[folder] " : "") + k.getName());
                files.add(k);
            }
        }
        dialog().setTitle(dir.getAbsolutePath()
                        .replace(rootfs().getAbsolutePath(), "Ubuntu"))
                .setItems(names.toArray(new String[0]), (d, w) -> {
                    File f = files.get(w);
                    if (f.isDirectory()) fileBrowser(f);
                    else editFile(f);
                })
                .setPositiveButton("New file", (d, w) ->
                        inputDialog("New file name", "name.txt", "", name -> {
                            File f = new File(dir, name);
                            editFile(f);
                        }))
                .setNegativeButton("Close", null).show();
    }

    private void editFile(File f) {
        String contentText = "";
        try {
            if (f.exists() && f.length() < 500000) {
                contentText = new String(java.nio.file.Files
                        .readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            } else if (f.exists()) {
                showText(f.getName(), "File is large ("
                        + (f.length() / 1024) + " KB). "
                        + "Ask the agent to read it in parts.");
                return;
            }
        } catch (Exception e) {
            showText("Open failed", String.valueOf(e.getMessage()));
            return;
        }
        EditText e = new EditText(this);
        e.setText(contentText);
        e.setTextColor(theme.text);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextSize(13);
        e.setGravity(Gravity.TOP);
        e.setPadding(dp(16), dp(12), dp(16), dp(12));
        ScrollView sv = new ScrollView(this);
        sv.addView(e);
        dialog().setTitle(f.getName()).setView(sv)
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        f.getParentFile().mkdirs();
                        java.nio.file.Files.write(f.toPath(),
                                e.getText().toString()
                                        .getBytes(StandardCharsets.UTF_8));
                        toast("Saved " + f.getName());
                    } catch (Exception ex) {
                        showText("Save failed",
                                String.valueOf(ex.getMessage()));
                    }
                })
                .setNeutralButton("Copy", (d, w) ->
                        copy(e.getText().toString()))
                .setNegativeButton("Close", null).show();
    }
}
