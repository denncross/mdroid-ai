package com.mdroid.ai;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Phone Agent accessibility service (v0.7).
 *
 * Reads the visible screen (text, descriptions, clickable /
 * editable flags, bounds), taps, types, scrolls, Back, Home
 * and opens apps for the agent loop in PhoneAgentActivity.
 * Password-field text is never read and never typed.
 *
 * The floating control bar, target highlight and approval
 * card are accessibility overlays (TYPE_ACCESSIBILITY_OVERLAY),
 * so they stay visible over the controlled app and Stop works
 * without returning to Mdroid AI.
 */
public class PhoneAgentService extends AccessibilityService {
    static volatile PhoneAgentService instance;
    static volatile boolean stopRequested;
    static volatile Runnable stopListener;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private View barView;
    private TextView barStatus;
    private TextView barNext;
    private View highlightView;
    private View approvalView;

    // -------------------------------------------------- model

    static final class Item {
        int index;
        String text = "";
        String desc = "";
        String cls = "";
        boolean clickable;
        boolean editable;
        boolean password;
        boolean focused;
        boolean scrollable;
        boolean checkable;
        Rect bounds = new Rect();
        AccessibilityNodeInfo node;

        String label() {
            String t = text.trim();
            String d = desc.trim();
            if (t.isEmpty()) return d;
            if (d.isEmpty() || d.equalsIgnoreCase(t)) return t;
            return t + " (" + d + ")";
        }
    }

    static final class Screen {
        String pkg = "";
        final List<Item> items = new ArrayList<>();
        boolean hasPasswordField;

        boolean empty() {
            return items.isEmpty();
        }

        /** Capped plain-text summary for the model. */
        String forModel() {
            StringBuilder sb = new StringBuilder();
            sb.append("App package: ")
                    .append(pkg.isEmpty() ? "(unknown)" : pkg)
                    .append("\nVisible elements:\n");
            if (items.isEmpty()) {
                sb.append("(nothing readable on this screen)\n");
            }
            for (Item it : items) {
                StringBuilder line = new StringBuilder();
                line.append("[").append(it.index).append("] ");
                if (it.password) {
                    line.append("[password field - never read "
                            + "or type here]");
                } else {
                    String label = it.label();
                    if (label.length() > 120) {
                        label = label.substring(0, 120) + "...";
                    }
                    line.append("\"").append(label).append("\"");
                }
                if (!it.cls.isEmpty()) {
                    line.append(" ").append(it.cls);
                }
                if (it.clickable) line.append(" clickable");
                if (it.editable) line.append(" editable");
                if (it.focused) line.append(" focused");
                if (it.scrollable) line.append(" scrollable");
                if (it.checkable) line.append(" switch/check");
                line.append(" bounds=").append(it.bounds.left)
                        .append(",").append(it.bounds.top)
                        .append("-").append(it.bounds.right)
                        .append(",").append(it.bounds.bottom);
                if (sb.length() + line.length() > 7000) {
                    sb.append("... (more elements cut)\n");
                    break;
                }
                sb.append(line).append("\n");
            }
            return sb.toString();
        }
    }

    static final class Result {
        final boolean ok;
        final String message;
        /** Non-null: stop the whole task with this message. */
        final String fatal;

        Result(boolean ok, String message) {
            this(ok, message, null);
        }

        Result(boolean ok, String message, String fatal) {
            this.ok = ok;
            this.message = message;
            this.fatal = fatal;
        }
    }

    // -------------------------------------------------- state

    @Override
    protected void onServiceConnected() {
        instance = this;
        wm = (WindowManager) getSystemService(
                Context.WINDOW_SERVICE);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // The agent reads the screen on demand; no event work.
    }

    @Override
    public void onInterrupt() {
        stopRequested = true;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        hideOverlays();
        if (instance == this) instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        hideOverlays();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    /** True when Android Settings has the service switched ON,
     *  even if it has not bound to us yet. */
    static boolean isEnabledInSettings(Context ctx) {
        try {
            String enabled = Settings.Secure.getString(
                    ctx.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            String flat = new ComponentName(ctx,
                    PhoneAgentService.class).flattenToString();
            String shortFlat = new ComponentName(ctx,
                    PhoneAgentService.class)
                    .flattenToShortString();
            for (String part : enabled.split(":")) {
                if (part.equalsIgnoreCase(flat)
                        || part.equalsIgnoreCase(shortFlat)) {
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    // -------------------------------------------------- screen

    Screen snapshot() {
        Screen screen = new Screen();
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
        } catch (Exception ignored) { }
        if (root == null) return screen;
        try {
            CharSequence p = root.getPackageName();
            screen.pkg = p == null ? "" : p.toString();
            ArrayDeque<AccessibilityNodeInfo> stack =
                    new ArrayDeque<>();
            stack.push(root);
            int visited = 0;
            while (!stack.isEmpty() && visited < 700
                    && screen.items.size() < 140) {
                AccessibilityNodeInfo node = stack.pop();
                visited++;
                try {
                    collect(screen, node);
                    int count = node.getChildCount();
                    for (int i = count - 1; i >= 0; i--) {
                        AccessibilityNodeInfo child =
                                node.getChild(i);
                        if (child != null) stack.push(child);
                    }
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        return screen;
    }

    private void collect(Screen screen,
            AccessibilityNodeInfo node) {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (bounds.width() <= 0 || bounds.height() <= 0) return;
        if (!node.isVisibleToUser()) return;
        boolean password = node.isPassword();
        String text = password ? "" : str(node.getText());
        String desc = str(node.getContentDescription());
        if (desc.isEmpty() && Build.VERSION.SDK_INT >= 26) {
            desc = str(node.getHintText());
        }
        boolean clickable = node.isClickable();
        boolean editable = node.isEditable();
        boolean scrollable = node.isScrollable();
        if (password) screen.hasPasswordField = true;
        if (text.trim().isEmpty() && desc.trim().isEmpty()
                && !clickable && !editable && !scrollable
                && !password) {
            return;
        }
        // Skip our own overlay controls if they ever appear in
        // the active window tree.
        String label = (text + " " + desc).trim();
        if ("Stop".equals(label) && clickable
                && getPackageName().equals(screen.pkg)) {
            return;
        }
        Item it = new Item();
        it.index = screen.items.size();
        it.text = text;
        it.desc = desc;
        String cls = str(node.getClassName());
        int dot = cls.lastIndexOf('.');
        it.cls = dot >= 0 ? cls.substring(dot + 1) : cls;
        it.clickable = clickable;
        it.editable = editable;
        it.password = password;
        it.focused = node.isFocused();
        it.scrollable = scrollable;
        it.checkable = node.isCheckable();
        it.bounds = bounds;
        it.node = node;
        screen.items.add(it);
    }

    private static String str(CharSequence cs) {
        return cs == null ? "" : cs.toString();
    }

    /** Find a target by index and/or label text on a fresh
     *  snapshot. Label search wins when the index no longer
     *  matches the label (screen changed between steps). */
    Item findTarget(Screen screen, int index, String query) {
        String q = query == null ? ""
                : query.trim().toLowerCase(Locale.ROOT);
        if (index >= 0 && index < screen.items.size()) {
            Item it = screen.items.get(index);
            if (q.isEmpty() || it.label().toLowerCase(Locale.ROOT)
                    .contains(q)) {
                return it;
            }
        }
        if (q.isEmpty()) return null;
        Item best = null;
        int bestScore = -1;
        for (Item it : screen.items) {
            String label = it.label().toLowerCase(Locale.ROOT);
            int score = -1;
            if (label.equals(q)) score = 3;
            else if (label.startsWith(q)) score = 2;
            else if (label.contains(q)) score = 1;
            if (score >= 0 && it.clickable) score += 1;
            if (score > bestScore) {
                bestScore = score;
                best = it;
            }
        }
        return bestScore >= 0 ? best : null;
    }

    // -------------------------------------------------- actions

    Result tap(Item item) {
        if (item == null) {
            return new Result(false,
                    "That element is not on the screen anymore. "
                    + "Read the screen again.");
        }
        highlight(item.bounds);
        sleep(650);
        AccessibilityNodeInfo node = item.node;
        for (int depth = 0; depth < 6 && node != null; depth++) {
            if (node.isClickable()
                    && node.performAction(
                            AccessibilityNodeInfo.ACTION_CLICK)) {
                sleep(900);
                return new Result(true,
                        "Tapped \"" + item.label() + "\".");
            }
            node = node.getParent();
        }
        if (gestureTap(item.bounds.centerX(),
                item.bounds.centerY())) {
            sleep(900);
            return new Result(true,
                    "Tapped \"" + item.label() + "\" by touch.");
        }
        return new Result(false,
                "Tap on \"" + item.label() + "\" failed.");
    }

    Result type(String text, int index, String query,
            boolean append) {
        Screen screen = snapshot();
        Item target = null;
        if (index >= 0 || (query != null
                && !query.trim().isEmpty())) {
            target = findTarget(screen, index, query);
        }
        if (target == null || !target.editable) {
            target = null;
            for (Item it : screen.items) {
                if (it.editable && it.focused) {
                    target = it;
                    break;
                }
            }
        }
        if (target == null) {
            for (Item it : screen.items) {
                if (it.editable && !it.password) {
                    target = it;
                    break;
                }
            }
        }
        if (target == null) {
            if (screen.hasPasswordField) {
                return passwordHandback();
            }
            return new Result(false,
                    "No text field found on this screen. "
                    + "Tap a search or text box first.");
        }
        String label = target.label().toLowerCase(Locale.ROOT);
        if (target.password || label.contains("password")
                || label.contains("otp")
                || label.contains("verification code")
                || label.contains("one-time")) {
            return passwordHandback();
        }
        highlight(target.bounds);
        sleep(450);
        try {
            target.node.performAction(
                    AccessibilityNodeInfo.ACTION_FOCUS);
        } catch (Exception ignored) { }
        String value = append
                ? target.text + text : text;
        Bundle args = new Bundle();
        args.putCharSequence(
                AccessibilityNodeInfo
                        .ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                value);
        boolean ok = false;
        try {
            ok = target.node.performAction(
                    AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        } catch (Exception ignored) { }
        if (!ok) {
            // Clipboard paste fallback.
            try {
                ClipboardManager cm = (ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText(
                        "Mdroid AI", value));
                target.node.performAction(
                        AccessibilityNodeInfo.ACTION_PASTE);
                ok = true;
            } catch (Exception ignored) { }
        }
        sleep(600);
        if (ok) {
            AgentSounds.typing();
            return new Result(true, "Typed \"" + text + "\".");
        }
        return new Result(false,
                "Typing into that field failed.");
    }

    private Result passwordHandback() {
        return new Result(false,
                "Password or code field reached.",
                "A password or verification-code field is on "
                + "the screen. Phone Agent never reads or types "
                + "passwords or codes, so it stopped here. "
                + "Please type it yourself, then run the task "
                + "again if you still need help.");
    }

    Result pressEnter() {
        Screen screen = snapshot();
        for (Item it : screen.items) {
            if (it.editable && it.focused && it.password) {
                return passwordHandback();
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            for (Item it : screen.items) {
                if (it.editable && it.focused) {
                    try {
                        if (it.node.performAction(
                                AccessibilityNodeInfo
                                        .AccessibilityAction
                                        .ACTION_IME_ENTER
                                        .getId())) {
                            sleep(1100);
                            return new Result(true,
                                    "Pressed Enter/Search.");
                        }
                    } catch (Exception ignored) { }
                }
            }
        }
        // Older Android: find the keyboard's Search/Enter key
        // in another window and tap it.
        try {
            for (AccessibilityWindowInfo win : getWindows()) {
                AccessibilityNodeInfo root = win.getRoot();
                if (root == null) continue;
                Item key = findKey(root);
                if (key != null) {
                    Result r = tap(key);
                    if (r.ok) {
                        return new Result(true,
                                "Pressed the keyboard "
                                + "Search/Enter key.");
                    }
                }
            }
        } catch (Exception ignored) { }
        return new Result(false,
                "Could not press Enter on this phone. Tap a "
                + "search suggestion or the Search button "
                + "instead.");
    }

    private Item findKey(AccessibilityNodeInfo root) {
        ArrayDeque<AccessibilityNodeInfo> stack =
                new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        while (!stack.isEmpty() && visited < 300) {
            AccessibilityNodeInfo node = stack.pop();
            visited++;
            String label = (str(node.getText()) + " "
                    + str(node.getContentDescription()))
                    .trim().toLowerCase(Locale.ROOT);
            if (node.isClickable() && (label.equals("search")
                    || label.equals("enter")
                    || label.equals("go")
                    || label.equals("done")
                    || label.contains("search key"))) {
                Item it = new Item();
                it.text = label;
                it.clickable = true;
                it.node = node;
                node.getBoundsInScreen(it.bounds);
                if (it.bounds.width() > 0) return it;
            }
            int count = node.getChildCount();
            for (int i = count - 1; i >= 0; i--) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.push(child);
            }
        }
        return null;
    }

    Result scroll(String direction) {
        String dir = direction == null ? "down"
                : direction.trim().toLowerCase(Locale.ROOT);
        Screen screen = snapshot();
        Item best = null;
        long bestArea = 0;
        for (Item it : screen.items) {
            if (!it.scrollable) continue;
            long area = (long) it.bounds.width()
                    * it.bounds.height();
            if (area > bestArea) {
                bestArea = area;
                best = it;
            }
        }
        boolean forward = !"up".equals(dir)
                && !"left".equals(dir);
        if (best != null) {
            int action = forward
                    ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo
                            .ACTION_SCROLL_BACKWARD;
            try {
                if (best.node.performAction(action)) {
                    AgentSounds.scroll();
                    sleep(800);
                    return new Result(true,
                            "Scrolled " + dir + ".");
                }
            } catch (Exception ignored) { }
        }
        // Gesture swipe fallback across the middle of the screen.
        int w = getResources().getDisplayMetrics().widthPixels;
        int h = getResources().getDisplayMetrics().heightPixels;
        float x1 = w * 0.5f, y1 = h * 0.65f;
        float x2 = w * 0.5f, y2 = h * 0.35f;
        if ("up".equals(dir)) { y1 = h * 0.35f; y2 = h * 0.65f; }
        if ("left".equals(dir)) {
            x1 = w * 0.8f; x2 = w * 0.2f; y1 = y2 = h * 0.5f;
        }
        if ("right".equals(dir)) {
            x1 = w * 0.2f; x2 = w * 0.8f; y1 = y2 = h * 0.5f;
        }
        if (gestureSwipe(x1, y1, x2, y2)) {
            AgentSounds.scroll();
            sleep(800);
            return new Result(true, "Scrolled " + dir + ".");
        }
        return new Result(false, "Scroll failed.");
    }

    Result back() {
        boolean ok = performGlobalAction(GLOBAL_ACTION_BACK);
        sleep(800);
        return new Result(ok, ok ? "Pressed Back."
                : "Back failed.");
    }

    Result home() {
        boolean ok = performGlobalAction(GLOBAL_ACTION_HOME);
        sleep(800);
        return new Result(ok, ok ? "Pressed Home."
                : "Home failed.");
    }

    Result openApp(String name) {
        String query = name == null ? "" : name.trim();
        if (query.isEmpty()) {
            return new Result(false, "No app name given.");
        }
        PackageManager pm = getPackageManager();
        Intent launch = null;
        String opened = query;
        if (query.contains(".")) {
            launch = pm.getLaunchIntentForPackage(query);
            if (launch != null) opened = query;
        }
        if (launch == null) {
            String alias = aliasPackage(
                    query.toLowerCase(Locale.ROOT));
            if (alias != null) {
                launch = pm.getLaunchIntentForPackage(alias);
                if (launch != null) opened = query;
            }
        }
        if (launch == null) {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> apps = pm.queryIntentActivities(
                    main, 0);
            String q = query.toLowerCase(Locale.ROOT);
            ResolveInfo best = null;
            int bestScore = -1;
            for (ResolveInfo ri : apps) {
                String label = ri.loadLabel(pm).toString()
                        .toLowerCase(Locale.ROOT);
                int score = -1;
                if (label.equals(q)) score = 3;
                else if (label.startsWith(q)) score = 2;
                else if (label.contains(q)) score = 1;
                if (score > bestScore) {
                    bestScore = score;
                    best = ri;
                }
            }
            if (best != null && bestScore >= 0) {
                launch = pm.getLaunchIntentForPackage(
                        best.activityInfo.packageName);
                opened = best.loadLabel(pm).toString();
            }
        }
        if (launch == null) {
            return new Result(false,
                    "App \"" + query + "\" was not found on "
                    + "this phone.");
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(launch);
        } catch (Exception e) {
            return new Result(false,
                    "Opening \"" + opened + "\" failed.");
        }
        sleep(1600);
        return new Result(true, "Opened " + opened + ".");
    }

    private String aliasPackage(String q) {
        switch (q) {
            case "chrome": case "google chrome":
                return "com.android.chrome";
            case "settings": case "setting":
                return "com.android.settings";
            case "youtube": return "com.google.android.youtube";
            case "whatsapp": return "com.whatsapp";
            case "telegram": return "org.telegram.messenger";
            case "camera": return "com.android.camera";
            case "gallery": case "photos":
                return "com.google.android.apps.photos";
            case "gmail": return "com.google.android.gm";
            case "maps": case "google maps":
                return "com.google.android.apps.maps";
            case "play store": case "google play":
                return "com.android.vending";
            case "clock": return "com.android.deskclock";
            case "calculator": return "com.android.calculator2";
            default: return null;
        }
    }

    private boolean gestureTap(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        return dispatch(path, 90);
    }

    private boolean gestureSwipe(float x1, float y1,
            float x2, float y2) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        return dispatch(path, 320);
    }

    private boolean dispatch(Path path, long durationMs) {
        try {
            GestureDescription gesture =
                    new GestureDescription.Builder()
                            .addStroke(new GestureDescription
                                    .StrokeDescription(
                                            path, 0, durationMs))
                            .build();
            final boolean[] done = {false};
            final CountDownLatch latch = new CountDownLatch(1);
            boolean sent = dispatchGesture(gesture,
                    new GestureResultCallback() {
                        @Override
                        public void onCompleted(
                                GestureDescription g) {
                            done[0] = true;
                            latch.countDown();
                        }

                        @Override
                        public void onCancelled(
                                GestureDescription g) {
                            latch.countDown();
                        }
                    }, null);
            if (!sent) return false;
            latch.await(4, TimeUnit.SECONDS);
            return done[0];
        } catch (Exception e) {
            return false;
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // -------------------------------------------------- overlay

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

    private WindowManager.LayoutParams overlayParams(
            int width, int height, int gravity, int flags) {
        WindowManager.LayoutParams p =
                new WindowManager.LayoutParams(width, height,
                        WindowManager.LayoutParams
                                .TYPE_ACCESSIBILITY_OVERLAY,
                        flags, PixelFormat.TRANSLUCENT);
        p.gravity = gravity;
        return p;
    }

    void showBar(String status, String next) {
        main.post(() -> {
            try {
                Theme theme = Theme.current(this);
                if (barView == null) {
                    LinearLayout box = new LinearLayout(this);
                    box.setOrientation(LinearLayout.VERTICAL);
                    box.setBackground(card(theme.surface, 8,
                            theme.accent));
                    box.setPadding(dp(14), dp(10), dp(14),
                            dp(12));
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    ImageView eye = new ImageView(this);
                    eye.setImageBitmap(Icons.bitmap("eye",
                            dp(20), theme.accent));
                    row.addView(eye, new LinearLayout
                            .LayoutParams(dp(24), dp(24)));
                    barStatus = new TextView(this);
                    barStatus.setTextSize(16);
                    barStatus.setTextColor(theme.text);
                    barStatus.setTypeface(Typeface.DEFAULT_BOLD);
                    barStatus.setPadding(dp(8), 0, 0, 0);
                    row.addView(barStatus);
                    box.addView(row);
                    barNext = new TextView(this);
                    barNext.setTextSize(14);
                    barNext.setTextColor(theme.muted);
                    barNext.setPadding(dp(32), dp(2), 0, dp(8));
                    box.addView(barNext);
                    Button stop = new Button(this);
                    stop.setText("Stop");
                    stop.setAllCaps(false);
                    stop.setTextSize(16);
                    stop.setTextColor(Color.parseColor("#FF5A5A"));
                    stop.setBackground(card(Color.TRANSPARENT, 6,
                            Color.parseColor("#FF5A5A")));
                    stop.setContentDescription(
                            "Stop Phone Agent");
                    stop.setOnClickListener(v -> {
                        stopRequested = true;
                        AgentSounds.stop();
                        if (barStatus != null) {
                            barStatus.setText("Stopping...");
                        }
                        Runnable listener = stopListener;
                        if (listener != null) listener.run();
                    });
                    box.addView(stop, new LinearLayout
                            .LayoutParams(
                                    LinearLayout.LayoutParams
                                            .MATCH_PARENT,
                                    dp(46)));
                    LinearLayout wrap = new LinearLayout(this);
                    wrap.setOrientation(LinearLayout.VERTICAL);
                    wrap.setPadding(dp(12), 0, dp(12), dp(12));
                    wrap.addView(box);
                    barView = wrap;
                    WindowManager.LayoutParams p = overlayParams(
                            WindowManager.LayoutParams.MATCH_PARENT,
                            WindowManager.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM,
                            WindowManager.LayoutParams
                                    .FLAG_NOT_FOCUSABLE
                                    | WindowManager.LayoutParams
                                            .FLAG_LAYOUT_IN_SCREEN);
                    wm.addView(barView, p);
                }
                if (barStatus != null) barStatus.setText(status);
                if (barNext != null) barNext.setText(next);
            } catch (Exception ignored) { }
        });
    }

    void updateBar(String status, String next) {
        showBar(status, next);
    }

    void highlight(Rect bounds) {
        if (bounds == null || bounds.width() <= 0) return;
        final Rect target = new Rect(bounds);
        main.post(() -> {
            try {
                removeView(highlightView);
                highlightView = null;
                Theme theme = Theme.current(this);
                View view = new View(this) {
                    @Override
                    protected void onDraw(Canvas canvas) {
                        super.onDraw(canvas);
                        Paint paint = new Paint(
                                Paint.ANTI_ALIAS_FLAG);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(dp(3));
                        paint.setColor(theme.accent);
                        RectF rect = new RectF(target.left,
                                target.top, target.right,
                                target.bottom);
                        canvas.drawRoundRect(rect, dp(8),
                                dp(8), paint);
                        canvas.drawCircle(target.centerX(),
                                target.centerY(), dp(16), paint);
                        paint.setStyle(Paint.Style.FILL);
                        canvas.drawCircle(target.centerX(),
                                target.centerY(), dp(4), paint);
                    }
                };
                highlightView = view;
                wm.addView(view, overlayParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        Gravity.TOP | Gravity.START,
                        WindowManager.LayoutParams
                                .FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams
                                        .FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams
                                        .FLAG_LAYOUT_IN_SCREEN));
                main.postDelayed(() -> {
                    removeView(view);
                    if (highlightView == view) {
                        highlightView = null;
                    }
                }, 1000);
            } catch (Exception ignored) { }
        });
    }

    /** Blocking approval card over the controlled app.
     *  Returns true only when the user taps Approve. */
    boolean requestApproval(String detail, String statusLine) {
        AgentSounds.approval();
        final boolean[] approved = {false};
        final CountDownLatch latch = new CountDownLatch(1);
        main.post(() -> {
            try {
                Theme theme = Theme.current(this);
                removeView(approvalView);
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setGravity(Gravity.CENTER_HORIZONTAL);
                box.setBackground(card(theme.surface, 8,
                        theme.accent));
                box.setPadding(dp(20), dp(18), dp(20), dp(18));
                ImageView shield = new ImageView(this);
                shield.setImageBitmap(Icons.bitmap("shield",
                        dp(44), theme.accent));
                box.addView(shield, new LinearLayout
                        .LayoutParams(dp(52), dp(52)));
                TextView title = new TextView(this);
                title.setText("Approval needed");
                title.setTextSize(21);
                title.setTextColor(theme.text);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setGravity(Gravity.CENTER);
                title.setPadding(0, dp(8), 0, dp(6));
                box.addView(title);
                TextView body = new TextView(this);
                body.setText(detail);
                body.setTextSize(16);
                body.setTextColor(theme.text);
                body.setGravity(Gravity.CENTER);
                box.addView(body);
                if (statusLine != null
                        && !statusLine.isEmpty()) {
                    TextView status = new TextView(this);
                    status.setText(statusLine);
                    status.setTextSize(14);
                    status.setTextColor(theme.muted);
                    status.setGravity(Gravity.CENTER);
                    status.setPadding(0, dp(8), 0, 0);
                    box.addView(status);
                }
                LinearLayout buttons = new LinearLayout(this);
                buttons.setOrientation(LinearLayout.HORIZONTAL);
                buttons.setPadding(0, dp(16), 0, 0);
                Button reject = new Button(this);
                reject.setText("Reject");
                reject.setAllCaps(false);
                reject.setTextSize(16);
                reject.setTextColor(theme.text);
                reject.setBackground(card(Color.TRANSPARENT, 6,
                        theme.border));
                reject.setOnClickListener(v -> {
                    approved[0] = false;
                    removeView(approvalView);
                    approvalView = null;
                    latch.countDown();
                });
                Button approve = new Button(this);
                approve.setText("Approve");
                approve.setAllCaps(false);
                approve.setTextSize(16);
                approve.setTextColor(Color.BLACK);
                approve.setTypeface(Typeface.DEFAULT_BOLD);
                approve.setBackground(card(theme.accent, 6, 0));
                approve.setOnClickListener(v -> {
                    approved[0] = true;
                    removeView(approvalView);
                    approvalView = null;
                    latch.countDown();
                });
                LinearLayout.LayoutParams half =
                        new LinearLayout.LayoutParams(0, dp(50),
                                1f);
                half.rightMargin = dp(6);
                buttons.addView(reject, half);
                LinearLayout.LayoutParams half2 =
                        new LinearLayout.LayoutParams(0, dp(50),
                                1f);
                half2.leftMargin = dp(6);
                buttons.addView(approve, half2);
                box.addView(buttons, new LinearLayout
                        .LayoutParams(LinearLayout.LayoutParams
                                .MATCH_PARENT,
                                LinearLayout.LayoutParams
                                        .WRAP_CONTENT));
                LinearLayout wrap = new LinearLayout(this);
                wrap.setOrientation(LinearLayout.VERTICAL);
                wrap.setPadding(dp(18), 0, dp(18), 0);
                wrap.addView(box);
                approvalView = wrap;
                wm.addView(wrap, overlayParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER,
                        WindowManager.LayoutParams
                                .FLAG_NOT_FOCUSABLE
                                | WindowManager.LayoutParams
                                        .FLAG_LAYOUT_IN_SCREEN));
            } catch (Exception e) {
                latch.countDown();
            }
        });
        long deadline = System.currentTimeMillis() + 120000;
        try {
            while (System.currentTimeMillis() < deadline) {
                if (latch.await(400, TimeUnit.MILLISECONDS)) {
                    return approved[0];
                }
                if (stopRequested) {
                    main.post(() -> {
                        removeView(approvalView);
                        approvalView = null;
                    });
                    return false;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        main.post(() -> {
            removeView(approvalView);
            approvalView = null;
        });
        return false;
    }

    void hideOverlays() {
        main.post(() -> {
            removeView(barView);
            barView = null;
            barStatus = null;
            barNext = null;
            removeView(highlightView);
            highlightView = null;
            removeView(approvalView);
            approvalView = null;
        });
    }

    private void removeView(View view) {
        if (view == null || wm == null) return;
        try {
            wm.removeView(view);
        } catch (Exception ignored) { }
    }
}
