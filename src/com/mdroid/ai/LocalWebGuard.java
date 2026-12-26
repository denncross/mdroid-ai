package com.mdroid.ai;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic guard for agent run_bash commands that try to
 * start or check a local web server themselves.
 *
 * Mdroid already has a Local Web screen that manages a
 * persistent server (by default python3 http.server serving
 * /root/output at http://127.0.0.1:8080). A server started
 * from run_bash dies when the command returns (proot
 * --kill-on-exit), and checking it with curl/pgrep only
 * produces confusing failures (curl may not even be
 * installed). So those commands are not executed; the tool
 * result tells the agent to verify the file only and send
 * the user to Local Web with the exact URL.
 *
 * Pure logic, host-testable. Mention-only commands (echo,
 * grep, cat, ls, heredocs that write a server script, ...)
 * and external URLs are NOT blocked.
 */
final class LocalWebGuard {
    private LocalWebGuard() { }

    static final String GUIDANCE =
        "Not executed: do not start or check a local web "
        + "server from run_bash. Mdroid's Local Web screen "
        + "already manages a persistent server serving "
        + "/root/output at http://127.0.0.1:8080, and a "
        + "server started here dies when the command "
        + "returns. Do not retry with http.server, curl, "
        + "wget, pgrep, kill, socket/connect_ex or "
        + "urllib checks to localhost (curl may not be "
        + "installed). "
        + "Verify only that the web file exists (ls -l "
        + "/root/output/<file>), then call the "
        + "open_local_web tool with that path to open "
        + "Local Web yourself (no approval needed). "
        + "Never tell the user to tap Local Web.";

    private static final Pattern HEREDOC = Pattern.compile(
            "<<-?\\s*'?([A-Za-z_][A-Za-z0-9_]*)'?.*?\\n\\1\\b",
            Pattern.DOTALL);
    private static final Pattern SEGMENT_SPLIT =
            Pattern.compile("&&|\\|\\||[;|\\n]");
    private static final Pattern LOCAL_HOST = Pattern.compile(
            "127\\.0\\.0\\.1|localhost|\\[::1\\]|0\\.0\\.0\\.0");
    private static final Pattern SERVER_SCRIPT = Pattern.compile(
            "(serve|server)[A-Za-z0-9_.-]*\\.(pl|py|js|rb|php)\\b");
    private static final String[] MENTION_ONLY = {
        "echo", "printf", "grep", "egrep", "fgrep", "cat",
        "head", "tail", "less", "more", "ls", "stat", "test",
        "[", "[[", "wc", "file", "sed", "awk", "tr", "cut",
        "sort", "uniq", "diff", "md5sum", "sha256sum",
        "apt-get", "apt", "pip", "pip3", "npm", "mkdir",
        "cp", "mv", "rm", "touch", "chmod", "which", "command"
    };

    private static final Pattern LOCAL_CHECK = Pattern.compile(
            "connect_ex\\s*\\([^)]*"
            + "(127\\.0\\.0\\.1|localhost|8080)"
            + "|socket[^;\\n]*connect\\s*\\([^)]*"
            + "(127\\.0\\.0\\.1|localhost|8080)"
            + "|(urllib|urlopen|requests\\.|http\\.client)"
            + "[^;\\n]*(127\\.0\\.0\\.1|localhost)"
            + "|/dev/tcp/(127\\.0\\.0\\.1|localhost)/",
            Pattern.DOTALL);

    /** Returns guidance if the command must not run, else null. */
    static String blockedGuidance(String command) {
        if (command == null || command.trim().isEmpty()) {
            return null;
        }
        String lowAll = command.toLowerCase(Locale.ROOT);
        boolean localContext = LOCAL_HOST.matcher(lowAll).find()
                || lowAll.contains("8080")
                || lowAll.contains("http.server")
                || lowAll.contains("http-server")
                || lowAll.contains("local web");
        // Inline interpreter checks hide inside heredocs
        // (python3 - <<'EOF' ... connect_ex ... EOF), so
        // scan the raw command too. Writing a file with
        // cat/tee/echo heredoc is mention-only, allowed.
        String trimmed = lowAll.trim();
        boolean writing = trimmed.startsWith("cat ")
                || trimmed.startsWith("cat>")
                || trimmed.startsWith("tee ")
                || ((trimmed.startsWith("echo ")
                        || trimmed.startsWith("printf "))
                        && !lowAll.contains("/dev/tcp/"));
        if (!writing && LOCAL_CHECK.matcher(lowAll).find()) {
            return GUIDANCE;
        }
        String cleaned = HEREDOC.matcher(command)
                .replaceAll(" ");
        for (String raw : SEGMENT_SPLIT.split(cleaned)) {
            if (segmentBlocked(raw, localContext)) {
                return GUIDANCE;
            }
        }
        return null;
    }

    private static boolean segmentBlocked(String raw,
            boolean localContext) {
        String seg = raw.trim();
        if (seg.isEmpty()) return false;
        boolean background = seg.endsWith("&")
                && !seg.endsWith("&&");
        if (background) {
            seg = seg.substring(0, seg.length() - 1).trim();
        }
        // Strip leading wrappers: ( , VAR=value, sudo,
        // timeout N, nohup, setsid.
        boolean changed = true;
        while (changed) {
            changed = false;
            if (seg.startsWith("(")) {
                seg = seg.substring(1).trim();
                changed = true;
            }
            String low = seg.toLowerCase(Locale.ROOT);
            for (String wrap : new String[] {"sudo ",
                    "nohup ", "setsid ", "exec "}) {
                if (low.startsWith(wrap)) {
                    if (wrap.startsWith("nohup")
                            || wrap.startsWith("setsid")) {
                        background = true;
                    }
                    seg = seg.substring(wrap.length()).trim();
                    changed = true;
                    low = seg.toLowerCase(Locale.ROOT);
                }
            }
            if (low.startsWith("timeout ")) {
                String rest = seg.substring(8).trim();
                int sp = rest.indexOf(' ');
                if (sp > 0) {
                    seg = rest.substring(sp + 1).trim();
                    changed = true;
                    low = seg.toLowerCase(Locale.ROOT);
                }
            }
            int eq = seg.indexOf('=');
            int sp = seg.indexOf(' ');
            if (eq > 0 && (sp < 0 || eq < sp)
                    && seg.substring(0, eq)
                            .matches("[A-Za-z_][A-Za-z0-9_]*")) {
                seg = sp < 0 ? "" : seg.substring(sp + 1).trim();
                changed = true;
            }
        }
        if (seg.isEmpty()) return false;
        String low = seg.toLowerCase(Locale.ROOT);
        String first = low.split("\\s+")[0];
        int slash = first.lastIndexOf('/');
        if (slash >= 0) first = first.substring(slash + 1);
        for (String ok : MENTION_ONLY) {
            if (ok.equals(first)) return false;
        }
        // Checking a local server with curl/wget.
        if (("curl".equals(first) || "wget".equals(first))
                && LOCAL_HOST.matcher(low).find()) {
            return true;
        }
        // Killing/checking the Local Web server process:
        // kill 5492 ...; ls ...; socket check 8080.
        if (("kill".equals(first) || "killall".equals(first)
                || "pkill".equals(first)
                || "fuser".equals(first))
                && (localContext
                        || low.contains("8080")
                        || low.contains("http.server")
                        || low.contains("serve"))) {
            return true;
        }
        if (("nc".equals(first) || "ncat".equals(first)
                || "netcat".equals(first)
                || "socat".equals(first)
                || "ss".equals(first)
                || "netstat".equals(first)
                || "lsof".equals(first))
                && (localContext
                        || LOCAL_HOST.matcher(low).find()
                        || low.contains("8080"))) {
            return true;
        }
        // Inline interpreter local check in one segment.
        if ((first.startsWith("python")
                || "perl".equals(first)
                || "node".equals(first)
                || "ruby".equals(first)
                || "php".equals(first))
                && LOCAL_CHECK.matcher(low).find()) {
            return true;
        }
        // Checking whether a local server process runs.
        if (("pgrep".equals(first) || "pidof".equals(first)
                || "ps".equals(first))
                && (low.contains("http.server")
                        || low.contains("http-server")
                        || low.contains("live-server")
                        || low.contains("8080")
                        || low.contains("serve"))) {
            return true;
        }
        // Starting a static/local server directly.
        if (low.contains("http.server")
                && (first.startsWith("python")
                        || "perl".equals(first))) {
            return true;
        }
        if ("php".equals(first) && low.contains(" -s ")) {
            return true;
        }
        if ("http-server".equals(first)
                || "live-server".equals(first)) {
            return true;
        }
        if (("npx".equals(first) || "bunx".equals(first))
                && (low.contains(" http-server")
                        || low.contains(" live-server")
                        || low.matches(".*\\bserve\\b.*"))) {
            return true;
        }
        if ("ruby".equals(first)
                && (low.contains("httpd")
                        || low.contains("webrick"))) {
            return true;
        }
        // Background launch of a serve/server script: it
        // dies at command end, Local Web owns servers.
        if (background && SERVER_SCRIPT.matcher(low).find()) {
            return true;
        }
        return false;
    }
}
