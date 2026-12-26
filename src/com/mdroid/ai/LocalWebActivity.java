package com.mdroid.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local Web: opens a web server running inside Ubuntu (for example the
 * a web server in Ubuntu) in a built-in browser, so the
 * user does not need Chrome or split-screen.
 *
 * The terminal itself cannot display a web page, and an AI-agent command
 * cannot keep a server alive after it returns (proot is started with
 * --kill-on-exit). So this screen owns the server process: it starts the
 * configured command in Ubuntu through proot, waits until the port
 * answers, then loads the page. The process is held statically, so
 * leaving this screen (Back) keeps the server running while the app is
 * alive; the Stop button ends it. Swiping the app away still kills it.
 */
public class LocalWebActivity extends Activity {

    public static final String DEFAULT_URL = "http://127.0.0.1:8080";
    public static final String DEFAULT_COMMAND =
            "mkdir -p /root/output && cd /root/output && python3 -m http.server 8080 --bind 127.0.0.1";
    private static final String PREFS = "local_web";
    private static final int FILE_CHOOSER_REQUEST = 77;
    private static final Pattern READY_URL = Pattern.compile(
            "https?://(?:127\\.0\\.0\\.1|localhost):\\d+[^\\s\"']*");

    // Server state survives leaving/re-entering this screen.
    private static Process serverProcess;
    private static String runningCommand;
    private static final StringBuilder serverLog = new StringBuilder();

    private WebView webView;
    private EditText urlField;
    private Button startStopButton;
    private ProgressBar progressBar;
    private LinearLayout overlay;
    private TextView overlayTitle;
    private TextView overlayDetail;
    private FrameLayout rootFrame;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private ValueCallback<Uri[]> fileCallback;
    private volatile boolean destroyed = false;
    private volatile int waitGeneration = 0;
    private volatile String targetUrl = DEFAULT_URL;
    private volatile boolean overlayVisible = true;
    private volatile long lastOverlayUpdateMs = 0;
    private boolean pageLoaded = false;

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private String savedUrl() {
        return prefs().getString("url", DEFAULT_URL);
    }

    private String savedCommand() {
        return prefs().getString("command", DEFAULT_COMMAND);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LogBuffer.init(this);
        buildUi();
        String url = getIntent().getStringExtra("url");
        if (url != null && !url.trim().isEmpty()) {
            // Intent extras (agent/slash) are localhost-only;
            // external pages can still be typed in the bar.
            String normalized = LocalWebUrl.normalize(url);
            url = normalized != null ? normalized : DEFAULT_URL;
        }
        if (url == null || url.trim().isEmpty()) url = savedUrl();
        urlField.setText(url);
        targetUrl = url;
        updateStartStopButton();
        ensureServerAndLoad();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String url = intent.getStringExtra("url");
        String normalized = url == null ? null
                : LocalWebUrl.normalize(url);
        if (normalized != null && urlField != null) {
            urlField.setText(normalized);
            targetUrl = normalized;
            pageLoaded = false;
            ensureServerAndLoad();
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        waitGeneration++;
        if (fileCallback != null) {
            fileCallback.onReceiveValue(null);
            fileCallback = null;
        }
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        // Deliberately do not stop the server: Back should keep it
        // running so the user can return here (or open it in Chrome).
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            hideCustomView();
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        if (isServerAlive()) {
            Toast.makeText(this,
                    "Server still running. Open Local Web to stop it.",
                    Toast.LENGTH_LONG).show();
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- UI

    private Button barButton(String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.WHITE);
        UiFx.styleButton(b, false);
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(40));
        b.setMinimumHeight(dp(40));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(6);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private void buildUi() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(Color.parseColor("#03130C"));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(10), dp(8), dp(10), dp(8));
        bar.setBackgroundColor(Color.parseColor("#041A12"));

        urlField = new EditText(this);
        urlField.setSingleLine(true);
        urlField.setTextSize(14);
        urlField.setTextColor(Color.WHITE);
        urlField.setHintTextColor(Color.parseColor("#9AD8BE"));
        urlField.setHint(DEFAULT_URL);
        urlField.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setBackground(rounded(Color.parseColor("#08241A"), 999));
        urlField.setPadding(dp(10), dp(8), dp(10), dp(8));
        urlField.setMinWidth(0);
        urlField.setOnEditorActionListener((v, actionId, event) -> {
            goToTypedUrl();
            return true;
        });
        bar.addView(urlField, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        bar.addView(barButton("⟳", v -> {
            if (pageLoaded && webView != null) webView.reload();
            else ensureServerAndLoad();
        }));
        startStopButton = barButton("▶ Start", v -> {
            if (isServerAlive()) stopServer();
            else ensureServerAndLoad();
        });
        bar.addView(startStopButton);
        bar.addView(barButton("⋯", v -> showMenu()));
        column.addView(bar);

        progressBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        column.addView(progressBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(3)));

        rootFrame = new FrameLayout(this);
        webView = new WebView(this);
        configureWebView();
        rootFrame.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        rootFrame.addView(buildOverlay());
        column.addView(rootFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(column);
        column.post(() -> UiFx.stagger(column, 1));
    }

    private View buildOverlay() {
        FrameLayout holder = new FrameLayout(this);
        holder.setBackgroundColor(Color.parseColor("#03130C"));

        ScrollView scroll = new ScrollView(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        card.setBackground(rounded(Color.parseColor("#4A1233"), 16));

        overlayTitle = new TextView(this);
        overlayTitle.setText("Starting local server…");
        overlayTitle.setTextSize(19);
        overlayTitle.setTypeface(Typeface.DEFAULT_BOLD);
        overlayTitle.setTextColor(Color.WHITE);
        card.addView(overlayTitle);

        overlayDetail = new TextView(this);
        overlayDetail.setTextSize(13);
        overlayDetail.setTextColor(Color.parseColor("#E4E4E7"));
        overlayDetail.setTypeface(Typeface.MONOSPACE);
        overlayDetail.setTextIsSelectable(true);
        overlayDetail.setPadding(0, dp(12), 0, dp(12));
        card.addView(overlayDetail);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button retry = barButton("▶ Start / retry",
                v -> ensureServerAndLoad());
        retry.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(retry);
        Button chrome = barButton("Open in Chrome",
                v -> openInChrome());
        chrome.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(chrome);
        card.addView(row);

        Button settings = barButton("Server command & URL",
                v -> showSettings());
        LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        settingsLp.topMargin = dp(8);
        settings.setLayoutParams(settingsLp);
        card.addView(settings);

        scroll.addView(card);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        lp.topMargin = dp(16);
        lp.bottomMargin = dp(16);
        holder.addView(scroll, lp);

        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.addView(holder, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return overlay;
    }

    private void showOverlay(String title, String detail) {
        runOnUiThread(() -> {
            if (destroyed) return;
            overlayTitle.setText(title);
            overlayDetail.setText(detail);
            overlay.setVisibility(View.VISIBLE);
            overlayVisible = true;
        });
    }

    private void hideOverlay() {
        runOnUiThread(() -> {
            if (!destroyed) {
                overlay.setVisibility(View.GONE);
                overlayVisible = false;
            }
        });
    }

    private String logTail(int maxChars) {
        synchronized (serverLog) {
            String s = serverLog.toString().trim();
            if (s.length() > maxChars) {
                s = "…" + s.substring(s.length() - maxChars);
            }
            return s;
        }
    }

    private static void appendLog(String line) {
        synchronized (serverLog) {
            serverLog.append(line).append('\n');
            if (serverLog.length() > 16000) {
                serverLog.delete(0, serverLog.length() - 16000);
            }
        }
    }

    // ------------------------------------------------------------ WebView

    private void configureWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowContentAccess(true);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadsImagesAutomatically(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        applyUserAgent(s);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                    WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    return false; // load inside this screen
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(LocalWebActivity.this,
                            "No app can open: " + url,
                            Toast.LENGTH_LONG).show();
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                hideOverlay();
                if (url != null && !url.equals("about:blank")) {
                    urlField.setText(url);
                    if (isLoopbackUrl(url)) {
                        prefs().edit().putString("url", url).apply();
                    }
                }
            }

            @Override
            public void onReceivedError(WebView view,
                    WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame()) return;
                pageLoaded = false;
                String detail = "Could not load "
                        + request.getUrl() + "\n"
                        + error.getDescription()
                        + " (code " + error.getErrorCode() + ")\n\n"
                        + "The server may still be starting, may have "
                        + "stopped, or may be on a different port.\n\n"
                        + logTail(2500);
                LogBuffer.log("System",
                        "WEB " + error.getErrorCode(),
                        "Page did not load: "
                        + request.getUrl() + " "
                        + error.getDescription());
                showOverlay("Page did not load", detail);
                updateStartStopButton();
            }

            @Override
            public void onReceivedSslError(WebView view,
                    SslErrorHandler handler,
                    android.net.http.SslError error) {
                // Self-signed certificates are normal for a server on
                // this phone; never ignore them for other hosts.
                String url = error.getUrl();
                if (url != null && isLoopbackUrl(url)) {
                    handler.proceed();
                } else {
                    handler.cancel();
                    showOverlay("Certificate error",
                            "Refused an invalid certificate for " + url);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int progress) {
                progressBar.setProgress(progress);
                progressBar.setVisibility(progress >= 100
                        ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage msg) {
                appendLog("[web] " + msg.message());
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view,
                    ValueCallback<Uri[]> callback,
                    FileChooserParams params) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
                fileCallback = callback;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("*/*");
                String[] accept = params.getAcceptTypes();
                List<String> mimes = new ArrayList<>();
                if (accept != null) {
                    for (String a : accept) {
                        if (a != null && a.contains("/")) mimes.add(a);
                    }
                }
                if (!mimes.isEmpty()) {
                    intent.putExtra(Intent.EXTRA_MIME_TYPES,
                            mimes.toArray(new String[0]));
                }
                if (params.getMode()
                        == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST);
                } catch (Exception e) {
                    fileCallback = null;
                    callback.onReceiveValue(null);
                    Toast.makeText(LocalWebActivity.this,
                            "No file picker available",
                            Toast.LENGTH_LONG).show();
                    return false;
                }
                return true;
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                request.deny();
                Toast.makeText(LocalWebActivity.this,
                        "Camera/microphone are not enabled in Local Web",
                        Toast.LENGTH_LONG).show();
            }

            @Override
            public void onShowCustomView(View view,
                    CustomViewCallback callback) {
                if (customView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
                customView = view;
                customViewCallback = callback;
                rootFrame.addView(customView, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            }

            @Override
            public void onHideCustomView() {
                hideCustomView();
            }
        });

        webView.setDownloadListener((url, userAgent, contentDisposition,
                mimeType, contentLength) -> {
            if (url.startsWith("blob:") || url.startsWith("data:")) {
                Toast.makeText(this,
                        "This download cannot be saved from Local Web yet. "
                        + "Ask the agent to export it to /root/output, "
                        + "or use Open in Chrome.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            try {
                String name = URLUtil.guessFileName(url,
                        contentDisposition, mimeType);
                DownloadManager.Request request =
                        new DownloadManager.Request(Uri.parse(url));
                request.setMimeType(mimeType);
                request.setTitle(name);
                request.setNotificationVisibility(
                        DownloadManager.Request
                                .VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(
                        Environment.DIRECTORY_DOWNLOADS, name);
                DownloadManager dm = (DownloadManager)
                        getSystemService(DOWNLOAD_SERVICE);
                if (dm != null) dm.enqueue(request);
                Toast.makeText(this, "Downloading " + name,
                        Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "Download failed: " + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void applyUserAgent(WebSettings s) {
        if (prefs().getBoolean("desktop_site", false)) {
            s.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/131.0.0.0 Safari/537.36 UbuntuTerminal/8.1");
        } else {
            s.setUserAgentString(WebSettings.getDefaultUserAgent(this)
                    + " UbuntuTerminal/8.1");
        }
    }

    private void hideCustomView() {
        if (customView != null) {
            rootFrame.removeView(customView);
            customView = null;
        }
        if (customViewCallback != null) {
            customViewCallback.onCustomViewHidden();
            customViewCallback = null;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != FILE_CHOOSER_REQUEST || fileCallback == null) {
            return;
        }
        Uri[] result = null;
        if (resultCode == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int count = data.getClipData().getItemCount();
                result = new Uri[count];
                for (int i = 0; i < count; i++) {
                    result[i] = data.getClipData().getItemAt(i).getUri();
                }
            } else if (data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
        }
        fileCallback.onReceiveValue(result);
        fileCallback = null;
    }

    // ------------------------------------------------------------- Server

    /** For the Mdroid AI /status command. */
    static boolean isServerRunning() {
        return isServerAlive();
    }

    static String serverCommandSummary() {
        String command = runningCommand;
        return command == null ? "" : command;
    }

    private static boolean isServerAlive() {
        Process p = serverProcess;
        return p != null && p.isAlive();
    }

    private void updateStartStopButton() {
        runOnUiThread(() -> {
            if (destroyed || startStopButton == null) return;
            startStopButton.setText(isServerAlive() ? "■ Stop" : "▶ Start");
        });
    }

    private String currentUrl() {
        String url = urlField.getText().toString().trim();
        if (url.isEmpty()) url = savedUrl();
        if (!url.contains("://")) url = "http://" + url;
        targetUrl = url;
        return url;
    }

    private void goToTypedUrl() {
        String url = currentUrl();
        urlField.setText(url);
        if (isLoopbackUrl(url)) {
            prefs().edit().putString("url", url).apply();
            pageLoaded = false;
            ensureServerAndLoad();
        } else {
            pageLoaded = false;
            hideOverlay();
            webView.loadUrl(url);
        }
    }

    private void ensureServerAndLoad() {
        final String url = currentUrl();
        final int generation = ++waitGeneration;
        showOverlay("Starting local server…",
                "Checking " + url + " …\n\n" + logTail(1800));
        new Thread(() -> {
            if (isReachable(url)) {
                loadUrlOnUi(url, generation);
                return;
            }
            if (!isLoopbackUrl(url)) {
                loadUrlOnUi(url, generation);
                return;
            }
            String command = savedCommand();
            if (command.trim().isEmpty()) {
                showOverlay("No server command",
                        "Nothing is answering at " + url + " and no "
                        + "server command is set. Tap Server command "
                        + "& URL and enter the command that starts "
                        + "your server in Ubuntu.");
                return;
            }
            if (!RootfsInstaller.isInstalled(this)) {
                showOverlay("Ubuntu is not extracted yet",
                        "Open Mdroid AI once so Ubuntu is "
                        + "installed, then come back to Local Web.");
                return;
            }
            if (!isServerAlive()) {
                if (!startServer(command)) return;
            } else if (!command.equals(runningCommand)) {
                appendLog("[app] A different server command is already "
                        + "running; stopping it first.");
                stopServerNow(serverProcess);
                if (!startServer(command)) return;
            }
            waitForServer(url, generation);
        }, "local-web-wait").start();
    }

    private boolean startServer(String command) {
        try {
            appendLog("[app] Starting in Ubuntu: " + command);
            ProcessBuilder pb = UbuntuRunner.processBuilder(this, command);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            serverProcess = process;
            runningCommand = command;
            Notifier.notify(this, Notifier.ID_SERVER,
                    "🌐 Local Web server started",
                    command, LocalWebActivity.class);
            updateStartStopButton();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(
                        new InputStreamReader(process.getInputStream(),
                                StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        appendLog(line);
                        noteReadyUrl(line);
                        long now = System.currentTimeMillis();
                        if (!destroyed && overlayVisible
                                && now - lastOverlayUpdateMs > 700) {
                            lastOverlayUpdateMs = now;
                            showOverlay("Starting local server…",
                                    "Waiting for " + targetUrl
                                    + " …\n\n" + logTail(2200));
                        }
                    }
                } catch (Exception ignored) {
                }
                int code;
                try {
                    code = process.waitFor();
                } catch (Exception e) {
                    code = -1;
                }
                appendLog("[app] Server exited with code " + code);
                if (code != 0) {
                    LogBuffer.log("System", "exit " + code,
                            "Local Web server exited");
                }
                Notifier.notify(this, Notifier.ID_SERVER,
                        "🌐 Local Web server stopped",
                        "Server exited with code " + code + ".",
                        LocalWebActivity.class);
                if (serverProcess == process) {
                    serverProcess = null;
                    runningCommand = null;
                }
                updateStartStopButton();
            }, "local-web-log");
            reader.setDaemon(true);
            reader.start();
            return true;
        } catch (Exception e) {
            appendLog("[app] Could not start server: " + e.getMessage());
            LogBuffer.log("System", "LOCALWEB",
                    "Could not start server: "
                    + e.getMessage());
            showOverlay("Could not start server",
                    e.getMessage() + "\n\n" + logTail(2200));
            updateStartStopButton();
            return false;
        }
    }

    /** If the server announces a different loopback URL, follow it. */
    private void noteReadyUrl(String line) {
        Matcher m = READY_URL.matcher(line);
        if (!m.find()) return;
        String found = m.group();
        runOnUiThread(() -> {
            if (destroyed) return;
            String current = currentUrl();
            if (!found.equals(current) && !pageLoaded) {
                targetUrl = found;
                urlField.setText(found);
                prefs().edit().putString("url", found).apply();
            }
        });
    }

    private void waitForServer(String url, int generation) {
        long deadline = System.currentTimeMillis() + 90_000;
        while (!destroyed && generation == waitGeneration
                && System.currentTimeMillis() < deadline) {
            // The server may announce its real URL (different port).
            String target = targetUrl;
            if (isReachable(target)) {
                loadUrlOnUi(target, generation);
                return;
            }
            if (!isServerAlive()) {
                showOverlay("Server stopped",
                        "The server command ended before " + target
                        + " answered.\n\n" + logTail(2800));
                updateStartStopButton();
                return;
            }
            try {
                Thread.sleep(600);
            } catch (InterruptedException e) {
                return;
            }
        }
        if (!destroyed && generation == waitGeneration) {
            showOverlay("Server is taking too long",
                    "Nothing answered at " + targetUrl
                    + " within 90 seconds. The server may still be "
                    + "starting, or it may use a different port. "
                    + "Check the log below, then tap Start / retry.\n\n"
                    + logTail(2800));
        }
    }

    private void loadUrlOnUi(String url, int generation) {
        runOnUiThread(() -> {
            if (destroyed || generation != waitGeneration
                    || webView == null) {
                return;
            }
            targetUrl = url;
            urlField.setText(url);
            showOverlay("Loading…", url);
            webView.loadUrl(url);
            updateStartStopButton();
        });
    }

    private void stopServer() {
        waitGeneration++;
        pageLoaded = false;
        final Process toStop = serverProcess;
        new Thread(() -> {
            stopServerNow(toStop);
            showOverlay("Server stopped",
                    "Tap ▶ Start to run it again inside Ubuntu.\n\n"
                    + logTail(1800));
            updateStartStopButton();
        }, "local-web-stop").start();
    }

    private void stopServerNow(Process p) {
        if (p == null) return;
        // Only clear the shared state if it still points at the
        // process we were asked to stop (a newer server may already
        // have replaced it).
        if (serverProcess == p) {
            serverProcess = null;
            runningCommand = null;
        }
        appendLog("[app] Stopping server…");
        p.destroy();
        try {
            if (!p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
            }
        } catch (Exception ignored) {
            p.destroyForcibly();
        }
    }

    private static boolean isLoopbackUrl(String url) {
        try {
            String host = Uri.parse(url).getHost();
            return "127.0.0.1".equals(host) || "localhost".equals(host)
                    || "::1".equals(host);
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isReachable(String url) {
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null) return false;
            int port = uri.getPort();
            if (port < 0) {
                port = "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
            }
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), 700);
                return true;
            }
        } catch (Exception e) {
            return false;
        }
    }

    // --------------------------------------------------------------- Menu

    private void showMenu() {
        boolean desktop = prefs().getBoolean("desktop_site", false);
        String[] items = {
                "Open in Chrome (server keeps running)",
                "Server command & URL",
                "View server log",
                desktop ? "Desktop site: ON (tap for mobile)"
                        : "Desktop site: OFF (tap for desktop)",
                isServerAlive() ? "Stop server" : "Start server",
        };
        new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Local Web")
                .setItems(items, (dialog, which) -> {
                    if (which == 0) openInChrome();
                    else if (which == 1) showSettings();
                    else if (which == 2) showLog();
                    else if (which == 3) {
                        prefs().edit()
                                .putBoolean("desktop_site", !desktop)
                                .apply();
                        applyUserAgent(webView.getSettings());
                        if (pageLoaded) webView.reload();
                        else ensureServerAndLoad();
                    } else if (which == 4) {
                        if (isServerAlive()) stopServer();
                        else ensureServerAndLoad();
                    }
                })
                .show();
    }

    private void openInChrome() {
        String url = currentUrl();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            Toast.makeText(this,
                    "Don't swipe Mdroid AI away, or the server "
                    + "will stop.",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "No browser found: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showSettings() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(12), dp(20), dp(4));

        TextView urlLabel = new TextView(this);
        urlLabel.setText("URL to open");
        urlLabel.setTypeface(Typeface.DEFAULT_BOLD);
        form.addView(urlLabel);
        EditText urlInput = new EditText(this);
        urlInput.setSingleLine(true);
        urlInput.setText(savedUrl());
        urlInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI);
        form.addView(urlInput);

        TextView commandLabel = new TextView(this);
        commandLabel.setText("Server command (runs in Ubuntu)");
        commandLabel.setTypeface(Typeface.DEFAULT_BOLD);
        commandLabel.setPadding(0, dp(14), 0, 0);
        form.addView(commandLabel);
        EditText commandInput = new EditText(this);
        commandInput.setText(savedCommand());
        commandInput.setMinLines(2);
        commandInput.setGravity(Gravity.TOP);
        commandInput.setTypeface(Typeface.MONOSPACE);
        form.addView(commandInput);

        TextView note = new TextView(this);
        note.setText("Default serves /root/output with Python. For another local "
                + "web app, put its start command and matching "
                + "127.0.0.1 URL here. The server runs only while "
                + "this app is alive; ■ Stop ends it.");
        note.setPadding(0, dp(10), 0, 0);
        form.addView(note);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);

        new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Local Web server")
                .setView(scroll)
                .setPositiveButton("Save & start", (d, w) -> {
                    saveSettings(urlInput, commandInput);
                    pageLoaded = false;
                    if (isServerAlive()
                            && !savedCommand().equals(runningCommand)) {
                        final Process toStop = serverProcess;
                        new Thread(() -> {
                            stopServerNow(toStop);
                            runOnUiThread(this::ensureServerAndLoad);
                        }).start();
                    } else {
                        ensureServerAndLoad();
                    }
                })
                .setNeutralButton("Python defaults", (d, w) -> {
                    prefs().edit()
                            .putString("url", DEFAULT_URL)
                            .putString("command", DEFAULT_COMMAND)
                            .apply();
                    targetUrl = DEFAULT_URL;
                    urlField.setText(DEFAULT_URL);
                    pageLoaded = false;
                    if (isServerAlive()
                            && !DEFAULT_COMMAND.equals(runningCommand)) {
                        final Process toStop = serverProcess;
                        new Thread(() -> {
                            stopServerNow(toStop);
                            runOnUiThread(this::ensureServerAndLoad);
                        }).start();
                    } else {
                        ensureServerAndLoad();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void saveSettings(EditText urlInput, EditText commandInput) {
        String url = urlInput.getText().toString().trim();
        if (url.isEmpty()) url = DEFAULT_URL;
        if (!url.contains("://")) url = "http://" + url;
        prefs().edit()
                .putString("url", url)
                .putString("command",
                        commandInput.getText().toString().trim())
                .apply();
        targetUrl = url;
        urlField.setText(url);
    }

    private void showLog() {
        TextView log = new TextView(this);
        String text = logTail(12000);
        log.setText(text.isEmpty() ? "(no server log yet)" : text);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextSize(12);
        log.setTextIsSelectable(true);
        log.setPadding(dp(16), dp(12), dp(16), dp(12));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(log);
        new AlertDialog.Builder(this,
                        getResources().getIdentifier("MdroidDialog", "style", getPackageName()))
                .setTitle("Server log")
                .setView(scroll)
                .setPositiveButton("Close", null)
                .setNeutralButton("Clear log", (d, w) -> {
                    synchronized (serverLog) {
                        serverLog.setLength(0);
                    }
                })
                .show();
    }
}
