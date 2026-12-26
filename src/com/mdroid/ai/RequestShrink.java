package com.mdroid.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pure request-size and routing helpers (host-testable).
 *  Keeps light chat requests small and agent requests from
 *  growing until the provider answers 503. */
final class RequestShrink {
    private RequestShrink() { }

    static final int LIGHT_CHAR_BUDGET = 24000;
    static final int AGENT_CHAR_BUDGET = 90000;
    static final int TOOL_OUTPUT_MAX = 6000;
    static final int OLD_MESSAGE_MAX = 3000;

    /** Does this message need tools (files/commands/web)? */
    static boolean looksLikeTask(String text) {
        if (text == null) return false;
        String t = " " + text.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9 ]", " ") + " ";
        String[] words = {
            " build ", " create ", " make ", " code ",
            " install ", " run ", " fix ", " edit ",
            " write ", " develop ", " generate ",
            " download ", " debug ", " command ",
            " compile ", " deploy ", " delete ",
            " rename ", " move ", " copy ", " zip ",
            " unzip ", " extract ", " convert ",
            " buat ", " bina ", " pasang ", " jalankan ",
            " baiki ", " betulkan ", " tulis ", " ubah ",
            " padam ", " muat turun ", " fail ",
            " projek ", " laman ", " arahan ",
            " semak fail ", " senaraikan fail ",
            " check the project ", " build an app ",
            " make a website ", " search the web ",
            " fetch ", " open the file ", " read the file ",
            " open ", " buka ", " local web ", " html "
        };
        for (String w : words) {
            if (t.contains(w)) return true;
        }
        return false;
    }

    /** Built-in tools relevant to this task. Core file/command
     *  tools always stay for tool tasks; web/MCP/sub-agent only
     *  when the task asks for them. */
    static List<String> relevantTools(String text,
            boolean mcpEnabled) {
        String t = text == null ? ""
                : text.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        out.add("run_bash");
        out.add("read_file");
        out.add("write_file");
        out.add("edit_file");
        out.add("open_local_web");
        if (containsAny(t, "search", "find", "grep", "cari",
                "where is", "codebase")) {
            out.add("search_code");
        }
        if (containsAny(t, "http", "www.", "website", "web",
                "url", "fetch", "download", "laman",
                "internet", "online")) {
            out.add("web_fetch");
        }
        if (mcpEnabled && containsAny(t, "mcp", "tool",
                "memory", "ingat", "server")) {
            out.add("mcp_tool");
        }
        if (containsAny(t, "sub-agent", "sub agent", "team",
                "delegate", "parallel", "pasukan")) {
            out.add("sub_agent");
        }
        return out;
    }

    private static boolean containsAny(String t,
            String... needles) {
        for (String n : needles) {
            if (t.contains(n)) return true;
        }
        return false;
    }

    /** Compress one message body for the request copy only.
     *  Keeps head and tail so errors/results stay visible. */
    static String compress(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        int head = max * 2 / 3;
        int tail = max - head;
        int cut = s.length() - max;
        return s.substring(0, head)
                + "\n[trimmed " + cut
                + " characters to keep the request small]\n"
                + s.substring(s.length() - tail);
    }

    static String thinkingLabel(boolean enabled,
            String level) {
        if (!enabled) return "Thinking \u00B7 Off";
        String l = level == null ? "medium"
                : level.trim().toLowerCase(Locale.ROOT);
        String nice;
        switch (l) {
            case "low": nice = "Low"; break;
            case "high": nice = "High"; break;
            case "xhigh": nice = "XHigh"; break;
            default: nice = "Medium"; break;
        }
        return "Thinking \u00B7 " + nice;
    }

    /** Settings group for a section title; every section
     *  belongs to exactly one group. */
    static String groupForSection(String title) {
        if (title == null) return "App";
        switch (title) {
            case "AI Provider":
            case "Token Usage":
            case "Chat":
            case "Speech-to-Text":
            case "Agent Voice":
                return "AI";
            case "Agent Control":
            case "MCP Servers":
            case "Agent Skills":
            case "Scheduled Tasks":
            case "Agent Memory":
                return "Agent";
            case "Local Web":
            case "Ubuntu":
            case "Packages":
            case "Storage":
            case "SSH & Ports":
            case "Remote CLI":
                return "Ubuntu";
            case "Backup & Restore":
            case "Notifications":
            case "Share & Export":
            case "Cloud Backup":
                return "Data";
            default:
                return "App";
        }
    }

    static final String[] GROUPS = {
        "AI", "Agent", "Ubuntu", "Data", "App" };
    static final String[] GROUP_SUBS = {
        "Provider, model, chat, voice",
        "Mode, permissions, skills, memory",
        "Terminal, packages, storage, ports",
        "Backup, share, cloud, alerts",
        "Appearance, plugins, systems, about" };

    static String normalizeSttMode(String mode,
            boolean hasProviderModel) {
        if ("phone".equals(mode) || "local".equals(mode)
                || "provider".equals(mode)) {
            return mode;
        }
        return hasProviderModel ? "provider" : "local";
    }
}
