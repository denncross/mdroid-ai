package com.mdroid.ai;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;

/** Scheduled agent prompts. Stored as JSON in ai_agent prefs
 *  ("scheduled_tasks"): {id,prompt,agent,hour,minute,
 *  intervalHours,enabled}. Daily time when intervalHours<=0,
 *  otherwise every N hours. Receiver runs one plain API call
 *  (no tools), saves the result as a chat + notification. */
final class ScheduledTasks {
    private ScheduledTasks() { }

    static JSONArray load(Context ctx) {
        try {
            return new JSONArray(ctx.getSharedPreferences(
                    "ai_agent", Context.MODE_PRIVATE)
                    .getString("scheduled_tasks", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static void save(Context ctx, JSONArray tasks) {
        ctx.getSharedPreferences("ai_agent",
                Context.MODE_PRIVATE).edit()
                .putString("scheduled_tasks", tasks.toString())
                .apply();
        scheduleAll(ctx);
    }

    static void scheduleAll(Context ctx) {
        try {
            JSONArray tasks = load(ctx);
            AlarmManager am = (AlarmManager) ctx
                    .getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject t = tasks.optJSONObject(i);
                if (t == null) continue;
                PendingIntent pi = pending(ctx,
                        t.optString("id", ""));
                am.cancel(pi);
                if (!t.optBoolean("enabled", true)) continue;
                long when = t.optLong("nextRunAt", 0);
                if (when <= System.currentTimeMillis()) {
                    when = nextRun(t);
                    t.put("nextRunAt", when);
                }
                try {
                    if (Build.VERSION.SDK_INT >= 23) {
                        am.setAndAllowWhileIdle(
                                AlarmManager.RTC_WAKEUP, when, pi);
                    } else {
                        am.set(AlarmManager.RTC_WAKEUP, when, pi);
                    }
                } catch (Exception e) {
                    am.set(AlarmManager.RTC_WAKEUP, when, pi);
                }
            }
            // Persist computed nextRunAt values (directly, not
            // via save(), which would re-enter scheduleAll).
            ctx.getSharedPreferences("ai_agent",
                    Context.MODE_PRIVATE).edit()
                    .putString("scheduled_tasks",
                            tasks.toString()).apply();
        } catch (Exception ignored) { }
    }

    private static PendingIntent pending(Context ctx,
                                         String id) {
        Intent i = new Intent(ctx,
                ScheduledTaskReceiver.class);
        i.setAction("com.mdroid.ai.SCHEDULED_TASK");
        i.putExtra("task_id", id);
        return PendingIntent.getBroadcast(ctx,
                Math.abs(id.hashCode()), i,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
    }

    static long nextRun(JSONObject t) {
        int interval = t.optInt("intervalHours", 0);
        long now = System.currentTimeMillis();
        if (interval > 0) {
            return now + interval * 3600_000L;
        }
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY,
                Math.max(0, Math.min(23,
                        t.optInt("hour", 9))));
        c.set(Calendar.MINUTE,
                Math.max(0, Math.min(59,
                        t.optInt("minute", 0))));
        c.set(Calendar.SECOND, 0);
        if (c.getTimeInMillis() <= now) {
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        return c.getTimeInMillis();
    }
}

class ScheduledTaskReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        LogBuffer.init(ctx);
        final String id = intent == null ? ""
                : intent.getStringExtra("task_id");
        final PendingResult result = goAsync();
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            android.os.PowerManager.WakeLock lock = null;
            try {
                android.os.PowerManager pm =
                        (android.os.PowerManager) app
                                .getSystemService(
                                        Context.POWER_SERVICE);
                if (pm != null) {
                    lock = pm.newWakeLock(
                            android.os.PowerManager
                                    .PARTIAL_WAKE_LOCK,
                            "code:scheduled");
                    lock.setReferenceCounted(false);
                    lock.acquire(10 * 60 * 1000L);
                }
            } catch (Exception ignored) { }
            try {
                runTask(app, id == null ? "" : id);
            } catch (Exception ignored) {
            } finally {
                try {
                    // Only the task that just ran advances;
                    // other interval tasks keep their time.
                    JSONArray tasks =
                            ScheduledTasks.load(app);
                    for (int i = 0; i < tasks.length(); i++) {
                        JSONObject t = tasks.optJSONObject(i);
                        if (t != null && id != null
                                && id.equals(
                                        t.optString("id"))) {
                            t.put("nextRunAt", 0);
                        }
                    }
                    app.getSharedPreferences("ai_agent",
                            Context.MODE_PRIVATE).edit()
                            .putString("scheduled_tasks",
                                    tasks.toString()).apply();
                } catch (Exception ignored) { }
                ScheduledTasks.scheduleAll(app);
                if (lock != null && lock.isHeld()) {
                    lock.release();
                }
                result.finish();
            }
        }).start();
    }

    private void runTask(Context ctx, String id)
            throws Exception {
        JSONArray tasks = ScheduledTasks.load(ctx);
        JSONObject task = null;
        for (int i = 0; i < tasks.length(); i++) {
            JSONObject t = tasks.optJSONObject(i);
            if (t != null && id.equals(t.optString("id"))
                    && t.optBoolean("enabled", true)) {
                task = t;
            }
        }
        if (task == null) return;
        String prompt = task.optString("prompt", "");
        String agent = task.optString("agent", "General Chat");
        if (!"General Chat".equals(agent)
                && !"General".equals(agent)) {
            agent = "Agent";
        }
        SharedPreferences p = ctx.getSharedPreferences(
                "ai_agent", Context.MODE_PRIVATE);
        String reply;
        try {
            reply = callApi(ctx, p, agent, prompt);
        } catch (Exception e) {
            LogBuffer.log("System", "SCHEDULED",
                    "Scheduled task failed: "
                    + e.getMessage());
            reply = "Scheduled task failed: "
                    + e.getMessage();
        }
        // Save as a chat so it shows in Your chats.
        try {
            File dir = new File(ctx.getFilesDir(), "ai-chats");
            dir.mkdirs();
            String chatId = "scheduled-"
                    + id.replaceAll("[^A-Za-z0-9_-]", "_")
                    + "-" + System.currentTimeMillis();
            JSONObject state = new JSONObject();
            JSONArray history = new JSONArray();
            history.put(new JSONObject().put("role", "user")
                    .put("content", "[Scheduled task] "
                            + prompt));
            history.put(new JSONObject()
                    .put("role", "assistant")
                    .put("content", reply));
            state.put("history", history);
            state.put("taskRunning", false);
            state.put("agentIndex",
                    "General Chat".equals(agent)
                            || "General".equals(agent)
                            ? 1 : 0);
            state.put("agentSchema", 2);
            state.put("chatId", chatId);
            String title = "Scheduled: " + prompt;
            state.put("title", title.length() > 42
                    ? title.substring(0, 42) + "…" : title);
            state.put("pinned", false);
            state.put("project", "Scheduled");
            state.put("updatedAt",
                    System.currentTimeMillis());
            try (FileOutputStream out = new FileOutputStream(
                    new File(dir, chatId + ".json"))) {
                out.write(state.toString().getBytes(
                        StandardCharsets.UTF_8));
            }
            try (FileOutputStream out = new FileOutputStream(
                    new File(ctx.getFilesDir(),
                            "scheduled-results.txt"), true)) {
                out.write(("[" + new java.util.Date()
                        + "] " + prompt + "\n" + reply
                        + "\n\n").getBytes(
                        StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
        Notifier.notify(ctx, 1005,
                "Scheduled task done",
                reply.length() > 180
                        ? reply.substring(0, 180) + "…"
                        : reply,
                AiAgentActivity.class);
    }

    private String callApi(Context ctx, SharedPreferences p,
                           String agent, String prompt)
            throws Exception {
        String base = p.getString("base_url",
                "").trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String url = base.endsWith("/chat/completions")
                ? base : base + "/chat/completions";
        JSONObject body = new JSONObject();
        body.put("model", p.getString("model",
                ""));
        JSONArray msgs = new JSONArray();
        msgs.put(new JSONObject().put("role", "system")
                .put("content", "You are " + agent
                        + ", running a scheduled task for the "
                        + "user. Answer directly and briefly. "
                        + "No tools are available in this "
                        + "scheduled run. Local Web rule: "
                        + "Mdroid's Local Web screen serves "
                        + "/root/output at "
                        + "http://127.0.0.1:8080; never tell "
                        + "the user to start or check a local "
                        + "server with http.server, curl or "
                        + "pgrep/kill/socket/urllib check - "
                        + "tell them to open Local Web with "
                        + "the exact URL."
                        + ReplyLanguage.hint(prompt)));
        msgs.put(new JSONObject().put("role", "user")
                .put("content", prompt));
        body.put("messages", msgs);
        HttpURLConnection conn = (HttpURLConnection)
                new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(30000);
        conn.setReadTimeout(180000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type",
                "application/json");
        String key = p.getString("api_key", "").trim();
        if (!key.isEmpty()) {
            conn.setRequestProperty("Authorization",
                    "Bearer " + key);
        }
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.toString().getBytes(
                    StandardCharsets.UTF_8));
        }
        int status = conn.getResponseCode();
        InputStream stream = status >= 400
                ? conn.getErrorStream()
                : conn.getInputStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(stream,
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line);
                }
            }
        }
        if (status >= 400) {
            throw new ProviderErrors.Clean(status,
                    ProviderErrors.cleanHttp(status,
                            sb.toString()));
        }
        JSONObject resp = new JSONObject(sb.toString());
        // Record usage like the chat path (totals + daily).
        try {
            JSONObject usage = resp.optJSONObject("usage");
            if (usage != null) {
                long total = usage.optLong("total_tokens",
                        usage.optLong("prompt_tokens", 0)
                                + usage.optLong(
                                        "completion_tokens",
                                        0));
                String today = new java.text.SimpleDateFormat(
                        "yyyy-MM-dd", java.util.Locale.US)
                        .format(new java.util.Date());
                long daily = today.equals(p.getString(
                        "token_daily_date", ""))
                        ? p.getLong("token_daily_total", 0)
                        : 0;
                p.edit()
                        .putLong("token_total_prompt",
                                p.getLong("token_total_prompt",
                                        0) + usage.optLong(
                                        "prompt_tokens", 0))
                        .putLong("token_total_completion",
                                p.getLong(
                                        "token_total_completion",
                                        0) + usage.optLong(
                                        "completion_tokens", 0))
                        .putLong("token_total_all",
                                p.getLong("token_total_all", 0)
                                        + total)
                        .putString("token_daily_date", today)
                        .putLong("token_daily_total",
                                daily + total)
                        .apply();
            }
        } catch (Exception ignored) { }
        return ToolMarkup.clean(resp.getJSONArray("choices")
                .getJSONObject(0).getJSONObject("message")
                .optString("content", "(empty reply)"));
    }
}
