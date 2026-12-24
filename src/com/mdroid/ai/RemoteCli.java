package com.mdroid.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.system.Os;
import android.system.OsConstants;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remote CLI: a user-started, key-only SSH session into the bundled
 * Ubuntu, reached from outside through a bore TCP tunnel.
 *
 * Safety shape:
 * - sshd listens on 127.0.0.1:2222 only, public-key auth only
 *   (password login is off in the dedicated config).
 * - The tunnel exists only while the user has a session ON
 *   (foreground service + notification + auto-stop timer).
 * - Only the one public key the user pasted can log in. It is kept
 *   in its own prefs file ("remote_cli") which settings export and
 *   share-setup never read, and in a clearly marked block inside
 *   /root/.ssh/authorized_keys so other entries are preserved.
 * - sshd runs in the foreground under proot and bore runs from the
 *   app native library dir; both are owned Processes here, so Stop
 *   (and every failure path) kills both. No orphans by design, plus
 *   a /proc sweep for stale children after process death.
 */
final class RemoteCli {

    static final String PREFS = "remote_cli";
    static final String OFF = "OFF";
    static final String STARTING = "STARTING";
    static final String READY = "READY";
    static final String ERROR = "ERROR";
    static final String STOPPING = "STOPPING";

    private static final int SSH_PORT = 2222;
    private static final String BEGIN_MARK =
            "# BEGIN Mdroid AI Remote CLI";
    private static final String END_MARK =
            "# END Mdroid AI Remote CLI";
    private static final int MAX_LOG_LINES = 100;
    private static final int BORE_RETRIES = 3;

    private RemoteCli() { }

    // ---------- persisted settings ----------

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS,
                Context.MODE_PRIVATE);
    }

    static String savedKey(Context ctx) {
        return prefs(ctx).getString("public_key", "");
    }

    static String relay(Context ctx) {
        String r = prefs(ctx).getString("relay", "bore.pub");
        return r == null || r.trim().isEmpty()
                ? "bore.pub" : r.trim();
    }

    static int autoStopMinutes(Context ctx) {
        int m = prefs(ctx).getInt("auto_stop_min", 60);
        return m == 30 || m == 120 ? m : 60;
    }

    // ---------- pure validation / formatting ----------
    // Kept Android-free so the logic can be unit-checked on a host.

    private static final String[] KEY_TYPES = {
            "ssh-ed25519",
            "ecdsa-sha2-nistp256",
            "ecdsa-sha2-nistp384",
            "ecdsa-sha2-nistp521",
            "ssh-rsa" };

    /**
     * Strictly validate one OpenSSH public key line and return it
     * normalised ("type base64 [comment]"). Rejects options
     * prefixes, newlines, quotes and malformed key blobs: the
     * decoded blob must be a well-formed SSH wire structure whose
     * embedded type matches the stated type.
     */
    static String validatePublicKey(String input) {
        if (input == null) {
            throw new IllegalArgumentException("Paste a public key first.");
        }
        String s = input.trim();
        if (s.isEmpty()) {
            throw new IllegalArgumentException("Paste a public key first.");
        }
        if (s.length() > 2000 || s.indexOf('\n') >= 0
                || s.indexOf('\r') >= 0 || s.indexOf('"') >= 0
                || s.indexOf('\'') >= 0 || s.indexOf(';') >= 0
                || s.indexOf('\\') >= 0) {
            throw new IllegalArgumentException(
                    "That does not look like one public key line.");
        }
        String[] parts = s.split("\\s+", 3);
        if (parts.length < 2) {
            throw new IllegalArgumentException(
                    "Key must look like: ssh-ed25519 AAAA... [name]");
        }
        String type = parts[0];
        boolean typeOk = false;
        for (String t : KEY_TYPES) if (t.equals(type)) typeOk = true;
        if (!typeOk) {
            throw new IllegalArgumentException(
                    "Unsupported key type \"" + type + "\". Use "
                    + "ssh-ed25519, ecdsa-sha2-nistp256/384/521 "
                    + "or ssh-rsa (no options before the type).");
        }
        String body = parts[1];
        if (!body.matches("[A-Za-z0-9+/]+={0,2}")
                || body.length() % 4 != 0) {
            throw new IllegalArgumentException(
                    "The key body is not valid base64.");
        }
        byte[] blob = base64Decode(body);
        if (blob == null || !base64Encode(blob).equals(body)) {
            throw new IllegalArgumentException(
                    "The key body is not valid base64.");
        }
        checkKeyBlob(type, blob);
        String comment = parts.length > 2 ? parts[2].trim() : "";
        if (!comment.isEmpty()
                && !comment.matches("[A-Za-z0-9@._+\\- ]{1,64}")) {
            throw new IllegalArgumentException(
                    "Key comment may only use letters, numbers "
                    + "and @ . _ + - characters.");
        }
        return comment.isEmpty()
                ? type + " " + body
                : type + " " + body + " " + comment;
    }

    /** Parse the SSH wire format: string type, then key fields. */
    private static void checkKeyBlob(String type, byte[] blob) {
        int[] pos = { 0 };
        String embedded = readSshString(blob, pos);
        if (!type.equals(embedded)) {
            throw new IllegalArgumentException(
                    "Key type does not match the key body.");
        }
        if (type.equals("ssh-ed25519")) {
            byte[] key = readSshBytes(blob, pos);
            if (key.length != 32) {
                throw new IllegalArgumentException(
                        "Ed25519 key must be 32 bytes.");
            }
        } else if (type.startsWith("ecdsa-")) {
            String curve = readSshString(blob, pos);
            String want = type.substring("ecdsa-sha2-".length());
            if (!want.equals(curve)) {
                throw new IllegalArgumentException(
                        "ECDSA curve does not match the key type.");
            }
            byte[] point = readSshBytes(blob, pos);
            int wantLen = want.equals("nistp256") ? 65
                    : want.equals("nistp384") ? 97 : 133;
            if (point.length != wantLen || point[0] != 4) {
                throw new IllegalArgumentException(
                        "ECDSA public point looks malformed.");
            }
        } else if (type.equals("ssh-rsa")) {
            byte[] e = readSshBytes(blob, pos);
            byte[] n = readSshBytes(blob, pos);
            if (e.length < 1 || e.length > 16
                    || n.length < 128 || n.length > 1024) {
                throw new IllegalArgumentException(
                        "RSA key size looks malformed.");
            }
        }
        if (pos[0] != blob.length) {
            throw new IllegalArgumentException(
                    "Extra data after the key body.");
        }
    }

    private static byte[] readSshBytes(byte[] blob, int[] pos) {
        if (pos[0] + 4 > blob.length) {
            throw new IllegalArgumentException("Key body is truncated.");
        }
        long len = ((blob[pos[0]] & 0xffL) << 24)
                | ((blob[pos[0] + 1] & 0xffL) << 16)
                | ((blob[pos[0] + 2] & 0xffL) << 8)
                | (blob[pos[0] + 3] & 0xffL);
        pos[0] += 4;
        if (len > 4096 || pos[0] + len > blob.length) {
            throw new IllegalArgumentException("Key body is truncated.");
        }
        byte[] out = new byte[(int) len];
        System.arraycopy(blob, pos[0], out, 0, (int) len);
        pos[0] += (int) len;
        return out;
    }

    private static String readSshString(byte[] blob, int[] pos) {
        return new String(readSshBytes(blob, pos),
                StandardCharsets.UTF_8);
    }

    /** OpenSSH-style SHA256 fingerprint of a validated key. */
    static String fingerprint(String normalizedKey) {
        try {
            String body = normalizedKey.split("\\s+")[1];
            byte[] blob = base64Decode(body);
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(blob);
            String b64 = base64Encode(digest);
            while (b64.endsWith("=")) {
                b64 = b64.substring(0, b64.length() - 1);
            }
            return "SHA256:" + b64;
        } catch (Exception e) {
            return "";
        }
    }

    /** Relay must be a plain hostname or IPv4 address. */
    static String validateRelay(String input) {
        if (input == null) {
            throw new IllegalArgumentException("Enter a relay host.");
        }
        String s = input.trim().toLowerCase(Locale.US);
        if (s.isEmpty() || s.length() > 253
                || !s.matches("[a-z0-9]([a-z0-9\\-]*[a-z0-9])?"
                        + "(\\.[a-z0-9]([a-z0-9\\-]*[a-z0-9])?)*")) {
            throw new IllegalArgumentException(
                    "Relay must be a hostname like bore.pub "
                    + "(letters, numbers, dots, dashes only).");
        }
        String[] labels = s.split("\\.");
        for (String label : labels) {
            if (label.length() > 63) {
                throw new IllegalArgumentException(
                        "Relay hostname label is too long.");
            }
        }
        boolean allNumeric = true;
        for (String label : labels) {
            if (!label.matches("[0-9]+")) allNumeric = false;
        }
        if (allNumeric) {
            // Only accept a real dotted-quad, not e.g. "12345".
            if (labels.length != 4) {
                throw new IllegalArgumentException(
                        "Relay must be a hostname like bore.pub.");
            }
            for (String label : labels) {
                int v = Integer.parseInt(label);
                if (v > 255 || (label.length() > 1
                        && label.startsWith("0"))) {
                    throw new IllegalArgumentException(
                            "Relay IP address looks invalid.");
                }
            }
        }
        return s;
    }

    private static final Pattern BORE_LISTENING = Pattern.compile(
            "listening at ([A-Za-z0-9.\\-]+):([0-9]{1,5})\\b");

    /** Returns {host, port} from a bore log line, or null. */
    static String[] parseBoreAddress(String line) {
        if (line == null) return null;
        Matcher m = BORE_LISTENING.matcher(line);
        if (!m.find()) return null;
        int port = Integer.parseInt(m.group(2));
        if (port < 1 || port > 65535) return null;
        return new String[] { m.group(1), m.group(2) };
    }

    /**
     * Return authorized_keys content with our managed block set to
     * key (or removed when key is null). Every other line the user
     * already had is preserved exactly.
     */
    static String managedAuthorizedKeys(String existing, String key) {
        StringBuilder kept = new StringBuilder();
        if (existing != null) {
            boolean inBlock = false;
            for (String line : existing.split("\n", -1)) {
                String t = line.trim();
                if (t.equals(BEGIN_MARK)) { inBlock = true; continue; }
                if (t.equals(END_MARK)) { inBlock = false; continue; }
                if (!inBlock) kept.append(line).append('\n');
            }
        }
        String base = kept.toString();
        // Trim trailing blank lines, keep one final newline.
        int end = base.length();
        while (end > 0 && (base.charAt(end - 1) == '\n'
                || base.charAt(end - 1) == '\r'
                || base.charAt(end - 1) == ' ')) end--;
        base = base.substring(0, end);
        if (key == null) {
            return base.isEmpty() ? "" : base + "\n";
        }
        StringBuilder out = new StringBuilder();
        if (!base.isEmpty()) out.append(base).append('\n');
        out.append(BEGIN_MARK).append('\n')
                .append(key).append('\n')
                .append(END_MARK).append('\n');
        return out.toString();
    }

    /** Dedicated sshd config: loopback only, key only. */
    static String sshdConfig() {
        return "# Mdroid AI Remote CLI - managed file.\n"
                + "# Key-only SSH on loopback; the bore tunnel is\n"
                + "# the only way in, and only during a session.\n"
                + "Port " + SSH_PORT + "\n"
                + "ListenAddress 127.0.0.1\n"
                + "AddressFamily inet\n"
                + "HostKey /etc/ssh/ssh_host_ed25519_key\n"
                + "AuthorizedKeysFile /root/.ssh/authorized_keys\n"
                + "PidFile /root/.ssh/code-remote-sshd.pid\n"
                + "PermitRootLogin prohibit-password\n"
                + "PubkeyAuthentication yes\n"
                + "AuthenticationMethods publickey\n"
                + "PasswordAuthentication no\n"
                + "KbdInteractiveAuthentication no\n"
                + "ChallengeResponseAuthentication no\n"
                + "HostbasedAuthentication no\n"
                + "GSSAPIAuthentication no\n"
                + "IgnoreRhosts yes\n"
                + "PermitEmptyPasswords no\n"
                + "MaxAuthTries 3\n"
                + "MaxSessions 4\n"
                + "MaxStartups 3:30:10\n"
                + "LoginGraceTime 30\n"
                + "ClientAliveInterval 30\n"
                + "ClientAliveCountMax 3\n"
                + "X11Forwarding no\n"
                + "AllowAgentForwarding no\n"
                + "AllowTcpForwarding no\n"
                + "GatewayPorts no\n"
                + "PermitTunnel no\n"
                + "UsePAM no\n"
                + "UseDNS no\n"
                + "StrictModes no\n"
                + "LogLevel VERBOSE\n"
                + "AcceptEnv LANG LC_*\n"
                + "Subsystem sftp internal-sftp\n";
    }

    // ---------- small base64 (host-testable, no Android deps) --

    private static final char[] B64 =
            ("ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                    + "abcdefghijklmnopqrstuvwxyz0123456789+/")
                    .toCharArray();

    static String base64Encode(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xff;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xff : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xff : 0;
            sb.append(B64[b0 >> 2]);
            sb.append(B64[((b0 & 3) << 4) | (b1 >> 4)]);
            sb.append(i + 1 < data.length
                    ? B64[((b1 & 15) << 2) | (b2 >> 6)] : '=');
            sb.append(i + 2 < data.length ? B64[b2 & 63] : '=');
        }
        return sb.toString();
    }

    static byte[] base64Decode(String s) {
        if (s.length() % 4 != 0) return null;
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i += 4) {
            int[] v = new int[4];
            int pad = 0;
            for (int j = 0; j < 4; j++) {
                char c = s.charAt(i + j);
                if (c == '=') { pad++; v[j] = 0; }
                else {
                    if (pad > 0) return null;
                    int idx = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                            .indexOf(c);
                    if (idx < 0) idx = "abcdefghijklmnopqrstuvwxyz"
                            .indexOf(c) >= 0
                            ? 26 + "abcdefghijklmnopqrstuvwxyz"
                                    .indexOf(c) : -1;
                    if (idx < 0 && c >= '0' && c <= '9') {
                        idx = 52 + (c - '0');
                    }
                    if (idx < 0 && c == '+') idx = 62;
                    if (idx < 0 && c == '/') idx = 63;
                    if (idx < 0) return null;
                    v[j] = idx;
                }
            }
            if (pad > 2) return null;
            out.write((v[0] << 2) | (v[1] >> 4));
            if (pad < 2) out.write(((v[1] & 15) << 4) | (v[2] >> 2));
            if (pad < 1) out.write(((v[2] & 3) << 6) | v[3]);
        }
        return out.toByteArray();
    }

    // ---------- session state (in-memory + persisted tail) ----

    private static final Object LOCK = new Object();
    private static final ArrayDeque<String> LOG =
            new ArrayDeque<>();
    private static boolean initialised = false;
    private static boolean staleSession = false;
    private static String status = OFF;
    private static String addressHost = "";
    private static int addressPort = 0;
    private static long startedAt = 0;
    private static long expiresAt = 0;
    private static int generation = 0;
    private static Process sshdProcess;
    private static Process boreProcess;
    private static Process execProcess;
    private static final Object AUTH_LOCK = new Object();
    private static long lastLogPersist = 0;

    static void ensureInit(Context ctx) {
        synchronized (LOCK) {
            if (initialised) return;
            initialised = true;
            String savedLog = prefs(ctx).getString("log", "");
            if (savedLog != null && !savedLog.isEmpty()) {
                for (String line : savedLog.split("\n")) {
                    LOG.addLast(line);
                    while (LOG.size() > MAX_LOG_LINES) {
                        LOG.removeFirst();
                    }
                }
            }
            String savedStatus = prefs(ctx).getString("status", OFF);
            if (STARTING.equals(savedStatus)
                    || READY.equals(savedStatus)
                    || STOPPING.equals(savedStatus)) {
                // Processes cannot survive process death with us;
                // never claim ON. reconcileStale() cleans up.
                staleSession = true;
                status = OFF;
            }
        }
    }

    static String status(Context ctx) {
        ensureInit(ctx);
        synchronized (LOCK) { return status; }
    }

    static boolean isActive(Context ctx) {
        String s = status(ctx);
        return STARTING.equals(s) || READY.equals(s)
                || STOPPING.equals(s);
    }

    static String address(Context ctx) {
        ensureInit(ctx);
        synchronized (LOCK) {
            return addressPort > 0
                    ? addressHost + ":" + addressPort : "";
        }
    }

    static String connectCommand(Context ctx) {
        ensureInit(ctx);
        synchronized (LOCK) {
            return addressPort > 0
                    ? "ssh -p " + addressPort + " root@"
                            + addressHost
                    : "";
        }
    }

    static long expiresAt(Context ctx) {
        ensureInit(ctx);
        synchronized (LOCK) { return expiresAt; }
    }

    static long startedAt(Context ctx) {
        ensureInit(ctx);
        synchronized (LOCK) { return startedAt; }
    }

    static String logText(Context ctx) {
        ensureInit(ctx);
        synchronized (LOCK) {
            StringBuilder sb = new StringBuilder();
            for (String line : LOG) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
            return sb.toString();
        }
    }

    static void clearLog(Context ctx) {
        ensureInit(ctx);
        synchronized (LOCK) { LOG.clear(); }
        prefs(ctx).edit().putString("log", "").apply();
    }

    private static void log(Context ctx, String message) {
        // bore logs with ANSI colour codes even when piped;
        // strip them so the session log stays readable.
        String clean = message.replaceAll(
                "\u001B\\[[0-9;]*[A-Za-z]", "");
        String line = new SimpleDateFormat("HH:mm:ss",
                Locale.US).format(new Date()) + "  " + clean;
        boolean persist;
        synchronized (LOCK) {
            LOG.addLast(line);
            while (LOG.size() > MAX_LOG_LINES) LOG.removeFirst();
            long now = System.currentTimeMillis();
            persist = now - lastLogPersist > 1000;
            if (persist) lastLogPersist = now;
        }
        if (persist) persistState(ctx);
    }

    private static void persistState(Context ctx) {
        String s, addr, logJoined;
        long started, expires;
        synchronized (LOCK) {
            s = status;
            addr = addressPort > 0
                    ? addressHost + ":" + addressPort : "";
            started = startedAt;
            expires = expiresAt;
            StringBuilder sb = new StringBuilder();
            for (String line : LOG) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
            logJoined = sb.toString();
        }
        prefs(ctx).edit()
                .putString("status", s)
                .putString("address", addr)
                .putLong("started_at", started)
                .putLong("expires_at", expires)
                .putString("log", logJoined)
                .apply();
    }

    private static void setStatus(Context ctx, String s) {
        synchronized (LOCK) { status = s; }
        persistState(ctx);
    }

    // ---------- public start / stop ----------

    /**
     * Start a session using the saved key/relay/auto-stop.
     * Returns an error message for immediate problems, else null
     * (progress then shows in status + log).
     */
    static String startSession(Context ctx) {
        ensureInit(ctx);
        final Context app = ctx.getApplicationContext();
        final String key;
        final String relayHost;
        final int minutes;
        try {
            String saved = savedKey(app);
            if (saved == null || saved.trim().isEmpty()) {
                return "Save a public key first.";
            }
            key = validatePublicKey(saved);
            relayHost = validateRelay(relay(app));
            minutes = autoStopMinutes(app);
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        if (!RootfsInstaller.isInstalled(app)) {
            return "Ubuntu is not installed yet. Open Ubuntu "
                    + "Terminal once, then come back.";
        }
        final int gen;
        synchronized (LOCK) {
            if (STARTING.equals(status) || READY.equals(status)
                    || STOPPING.equals(status)) {
                return "A session is already "
                        + status.toLowerCase(Locale.US) + ".";
            }
            gen = ++generation;
            status = STARTING;
            addressHost = "";
            addressPort = 0;
            startedAt = System.currentTimeMillis();
            expiresAt = startedAt + minutes * 60_000L;
        }
        persistState(app);
        log(app, "Starting Remote CLI session (auto-stop "
                + minutes + " min)...");
        RemoteCliService.start(app);
        new Thread(() -> runSession(app, gen, key, relayHost),
                "remote-cli").start();
        new Thread(() -> autoStopWatch(app, gen),
                "remote-cli-autostop").start();
        return null;
    }

    static void stopSession(Context ctx, String reason) {
        ensureInit(ctx);
        final Context app = ctx.getApplicationContext();
        synchronized (LOCK) {
            if (OFF.equals(status) && sshdProcess == null
                    && boreProcess == null) {
                return;
            }
        }
        new Thread(() -> stopInternal(app, reason, true),
                "remote-cli-stop").start();
    }

    private static void autoStopWatch(Context ctx, int gen) {
        while (true) {
            try { Thread.sleep(1000); }
            catch (InterruptedException e) { return; }
            synchronized (LOCK) {
                if (gen != generation) return;
                if (OFF.equals(status) || ERROR.equals(status)
                        || STOPPING.equals(status)) return;
                if (System.currentTimeMillis() < expiresAt) {
                    continue;
                }
            }
            log(ctx, "Auto-stop time reached. Closing session.");
            Notifier.notifyRemote(ctx, "Remote CLI auto-stopped",
                    "The session time ended, so the tunnel and "
                    + "SSH were closed.");
            stopInternal(ctx, "auto-stop", true);
            return;
        }
    }

    /** Remove the saved key and its authorized_keys block. */
    static void removeKey(Context ctx, Runnable done) {
        ensureInit(ctx);
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            if (isActive(app)) {
                stopInternal(app, "key removed", true);
            }
            prefs(app).edit().remove("public_key").apply();
            if (RootfsInstaller.isInstalled(app)) {
                try {
                    synchronized (AUTH_LOCK) {
                        writeAuthorizedKeys(app, null);
                    }
                    log(app, "Authorized key removed from Ubuntu.");
                } catch (Exception e) {
                    log(app, "Key removed from settings, but "
                            + "Ubuntu cleanup failed: "
                            + e.getMessage());
                }
            }
            persistState(app);
            if (done != null) done.run();
        }, "remote-cli-remove-key").start();
    }

    /**
     * After process death a persisted ON state is a lie: clean up
     * any stale bore/sshd children and mark the session OFF.
     * Called when the Remote CLI screen opens.
     */
    static void reconcileStale(Context ctx) {
        ensureInit(ctx);
        final Context app = ctx.getApplicationContext();
        boolean stale;
        synchronized (LOCK) {
            stale = staleSession;
            staleSession = false;
        }
        if (!stale) return;
        new Thread(() -> {
            log(app, "Previous session ended when the app "
                    + "restarted. Checking for leftovers...");
            int killed = killStaleChildren(app);
            if (killed > 0) {
                log(app, "Stopped " + killed
                        + " leftover Remote CLI process(es).");
            }
            if (socketConnects()) {
                // Something still listens on 2222 but is not a
                // process we can identify as ours (it may be the
                // LAN SSH the user started). Do not kill unknown
                // processes; Starting will handle port 2222.
                log(app, "Port 2222 is still in use by something "
                        + "else (maybe LAN SSH). It was left "
                        + "alone; starting Remote CLI will stop "
                        + "it first.");
            } else {
                log(app, "Port 2222 is closed. Session is OFF.");
            }
            synchronized (LOCK) {
                status = OFF;
                addressHost = "";
                addressPort = 0;
                startedAt = 0;
                expiresAt = 0;
            }
            persistState(app);
            RemoteCliService.stop(app);
        }, "remote-cli-reconcile").start();
    }

    /** Kill own-uid processes that are clearly our children. */
    private static int killStaleChildren(Context ctx) {
        int killed = 0;
        File[] procs = new File("/proc").listFiles();
        if (procs == null) return 0;
        int self = Os.getpid();
        for (File proc : procs) {
            String name = proc.getName();
            if (!name.matches("[0-9]+")) continue;
            int pid = Integer.parseInt(name);
            if (pid == self) continue;
            try {
                byte[] raw = Files.readAllBytes(
                        new File(proc, "cmdline").toPath());
                String cmd = new String(raw,
                        StandardCharsets.UTF_8)
                        .replace('\0', ' ');
                if (cmd.contains("libbore.so")
                        || cmd.contains("code_sshd_config")) {
                    Os.kill(pid, OsConstants.SIGTERM);
                    killed++;
                }
            } catch (Exception ignored) { }
        }
        return killed;
    }

    // ---------- session worker ----------

    private static boolean genAlive(int gen) {
        synchronized (LOCK) { return gen == generation; }
    }

    private static void runSession(Context ctx, int gen,
                                   String key, String relayHost) {
        try {
            killStaleChildren(ctx);
            stopExistingPort2222(ctx);
            if (!genAlive(gen)) return;
            ensureOpenssh(ctx, gen);
            synchronized (AUTH_LOCK) {
                // Re-check under the lock so a Remove-key that
                // raced this start cannot be undone by this
                // write landing after the removal.
                if (!genAlive(gen)) return;
                writeAuthorizedKeys(ctx, key);
            }
            log(ctx, "Authorized key installed "
                    + "(" + fingerprint(key) + ").");
            writeGuestFile(ctx, "/root/.ssh/code_sshd_config",
                    sshdConfig());
            String prep = execUbuntu(ctx,
                    "mkdir -p /root/.ssh /var/run/sshd /run/sshd; "
                    + "chmod 755 /run/sshd; "
                    // sshd refuses to start without its
                    // privilege-separation user; the package
                    // normally creates it, but do not rely on
                    // postinst having run cleanly under proot.
                    + "id sshd >/dev/null 2>&1 || useradd -r "
                    + "-d /run/sshd -s /usr/sbin/nologin sshd "
                    + "2>/dev/null || adduser --system "
                    + "--no-create-home "
                    + "--shell /usr/sbin/nologin sshd; "
                    + "chmod 700 /root/.ssh; "
                    + "chmod 600 /root/.ssh/authorized_keys "
                    + "/root/.ssh/code_sshd_config; "
                    + "if [ ! -f /etc/ssh/ssh_host_ed25519_key ]; "
                    + "then ssh-keygen -t ed25519 -f "
                    + "/etc/ssh/ssh_host_ed25519_key -N '' "
                    + ">/dev/null; fi; "
                    + "/usr/sbin/sshd -t -f "
                    + "/root/.ssh/code_sshd_config "
                    + "&& echo CONFIG_OK",
                    120, null);
            if (!prep.contains("CONFIG_OK")) {
                throw new Exception("sshd config check failed: "
                        + tail(prep, 300));
            }
            log(ctx, "sshd config check passed (key only, "
                    + "127.0.0.1:" + SSH_PORT + ").");
            if (!genAlive(gen)) return;
            startSshd(ctx, gen);
            if (!genAlive(gen)) return;
            boreLoop(ctx, gen, relayHost);
        } catch (Exception e) {
            if (!genAlive(gen)) return;
            log(ctx, "ERROR: " + e.getMessage());
            LogBuffer.log("remote-cli", e.getMessage());
            failSession(ctx, gen);
        }
    }

    private static void failSession(Context ctx, int gen) {
        synchronized (LOCK) {
            if (gen != generation) return;
            generation++;
            status = ERROR;
            addressHost = "";
            addressPort = 0;
        }
        killProcesses(ctx);
        persistState(ctx);
        RemoteCliService.stop(ctx);
        Notifier.notifyRemote(ctx, "Remote CLI stopped",
                "The session hit an error and was closed. "
                + "Open Remote CLI to see the log.");
    }

    private static void stopInternal(Context ctx, String reason,
                                     boolean notifyService) {
        final int gen;
        synchronized (LOCK) {
            gen = ++generation;
            status = STOPPING;
        }
        persistState(ctx);
        log(ctx, "Stopping session (" + reason + ")...");
        killProcesses(ctx);
        // Verify the port really closed; if our sshd somehow
        // survived the process kill, kill it inside Ubuntu by
        // pidfile, then by name as a last resort.
        if (waitPortClosed(3000)) {
            log(ctx, "Port " + SSH_PORT + " closed.");
        } else {
            try {
                execUbuntu(ctx,
                        "if [ -f /root/.ssh/code-remote-sshd.pid ]; "
                        + "then kill $(cat "
                        + "/root/.ssh/code-remote-sshd.pid) "
                        + "2>/dev/null; fi; sleep 1; "
                        + "pkill -x sshd 2>/dev/null; echo done",
                        60, null);
            } catch (Exception ignored) { }
            log(ctx, waitPortClosed(3000)
                    ? "Port " + SSH_PORT + " closed."
                    : "WARNING: port " + SSH_PORT
                            + " still answers. Check SSH & Ports.");
        }
        synchronized (LOCK) {
            if (gen == generation) {
                status = OFF;
                addressHost = "";
                addressPort = 0;
                startedAt = 0;
                expiresAt = 0;
            }
        }
        log(ctx, "Session OFF.");
        persistState(ctx);
        if (notifyService) RemoteCliService.stop(ctx);
    }

    private static void killProcesses(Context ctx) {
        Process bore, sshd, exec;
        synchronized (LOCK) {
            bore = boreProcess;
            sshd = sshdProcess;
            exec = execProcess;
            boreProcess = null;
            sshdProcess = null;
            execProcess = null;
        }
        destroyAndWait(bore);
        destroyAndWait(sshd);
        // Also stop an in-flight setup command (e.g. the apt
        // install) so Stop really stops everything.
        destroyAndWait(exec);
    }

    private static void destroyAndWait(Process p) {
        if (p == null) return;
        try {
            p.destroy();
            if (!p.waitFor(3,
                    java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
            }
        } catch (Exception ignored) { }
    }

    private static void stopExistingPort2222(Context ctx)
            throws Exception {
        if (!socketConnects()) return;
        log(ctx, "Something already listens on port " + SSH_PORT
                + " (LAN SSH?). Stopping it first so a password "
                + "SSH is never exposed through the tunnel.");
        execUbuntu(ctx,
                "pkill -x sshd 2>/dev/null; "
                + "pkill -x dropbear 2>/dev/null; echo done",
                60, null);
        if (!waitPortClosed(5000)) {
            execUbuntu(ctx,
                    "pkill -9 -x sshd 2>/dev/null; "
                    + "pkill -9 -x dropbear 2>/dev/null; echo done",
                    60, null);
        }
        if (!waitPortClosed(5000)) {
            throw new Exception("Port " + SSH_PORT + " is still "
                    + "in use. Stop SSH in Settings -> SSH & "
                    + "Ports, then try again.");
        }
        log(ctx, "Old SSH on port " + SSH_PORT + " stopped.");
    }

    private static void ensureOpenssh(Context ctx, int gen)
            throws Exception {
        String check = execUbuntu(ctx,
                "if [ -x /usr/sbin/sshd ]; then echo HAVE_SSHD; "
                + "else echo NO_SSHD; fi", 60, null);
        if (check.contains("HAVE_SSHD")) {
            log(ctx, "openssh-server is installed.");
            return;
        }
        log(ctx, "openssh-server not found. Installing with apt "
                + "(first time only, can take a few minutes)...");
        String out = execUbuntu(ctx,
                "export DEBIAN_FRONTEND=noninteractive; "
                // Stop package postinst from trying to start
                // services (no systemd under proot); only add
                // the guard if the user does not already have
                // one, and remove only our own afterwards.
                + "CODE_POLICY=0; "
                + "if [ ! -e /usr/sbin/policy-rc.d ]; then "
                + "printf '#!/bin/sh\\nexit 101\\n' "
                + "> /usr/sbin/policy-rc.d; "
                + "chmod +x /usr/sbin/policy-rc.d; "
                + "CODE_POLICY=1; fi; "
                + "apt-get update && apt-get install -y "
                + "openssh-server; "
                + "if [ \"$CODE_POLICY\" = 1 ]; then "
                + "rm -f /usr/sbin/policy-rc.d; fi",
                900, line -> {
                    String t = line.trim();
                    return t.startsWith("Get:")
                            || t.startsWith("Setting up")
                            || t.startsWith("Unpacking")
                            || t.startsWith("Err")
                            || t.startsWith("E:")
                            || t.contains("openssh")
                            || t.startsWith("Reading package")
                            || t.startsWith("Building dependency");
                });
        String verify = execUbuntu(ctx,
                "if [ -x /usr/sbin/sshd ]; then echo HAVE_SSHD; "
                + "else echo NO_SSHD; fi", 60, null);
        if (!verify.contains("HAVE_SSHD")) {
            throw new Exception("openssh-server install failed. "
                    + "Check internet, or install it in Packages. "
                    + tail(out, 300));
        }
        log(ctx, "openssh-server installed.");
    }

    private static void startSshd(Context ctx, int gen)
            throws Exception {
        Process p = UbuntuRunner.processBuilder(ctx,
                "exec /usr/sbin/sshd -D -e -f "
                + "/root/.ssh/code_sshd_config")
                .redirectErrorStream(true).start();
        synchronized (LOCK) { sshdProcess = p; }
        pipeToLog(ctx, p, "sshd: ", null);
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline) {
            if (!genAlive(gen)) return;
            if (!p.isAlive()) {
                throw new Exception("sshd exited early (code "
                        + p.exitValue() + "). See log above.");
            }
            String banner = sshBanner();
            if (banner != null) {
                log(ctx, "sshd is up: " + banner);
                return;
            }
            Thread.sleep(400);
        }
        throw new Exception("sshd did not start listening on "
                + "127.0.0.1:" + SSH_PORT + " within 20s.");
    }

    private static void boreLoop(Context ctx, int gen,
                                 String relayHost) throws Exception {
        // The bundled bore is a static musl binary. Android has no
        // /etc/resolv.conf for it to read, so resolve the relay
        // with Android DNS here and pass bore a numeric address.
        String relayIp = resolveRelay(ctx, relayHost);
        int failures = 0;
        while (genAlive(gen)) {
            Process bore = null;
            try {
                File boreBin = new File(ctx.getApplicationInfo()
                        .nativeLibraryDir, "libbore.so");
                if (!boreBin.isFile()) {
                    throw new Exception("Bundled tunnel tool "
                            + "(libbore.so) is missing from the APK.");
                }
                ProcessBuilder pb = new ProcessBuilder(
                        boreBin.getAbsolutePath(), "local",
                        String.valueOf(SSH_PORT),
                        "--local-host", "127.0.0.1",
                        "--to", relayIp);
                pb.environment().put("RUST_LOG", "info");
                pb.redirectErrorStream(true);
                bore = pb.start();
                synchronized (LOCK) { boreProcess = bore; }
                final String[] found = new String[1];
                final java.util.concurrent.CountDownLatch latch =
                        new java.util.concurrent.CountDownLatch(1);
                pipeToLog(ctx, bore, "bore: ", line -> {
                    String[] parsed = parseBoreAddress(line);
                    if (parsed != null) {
                        found[0] = parsed[1];
                        latch.countDown();
                    }
                    return false;
                });
                boolean ready = latch.await(30,
                        java.util.concurrent.TimeUnit.SECONDS);
                if (!genAlive(gen)) return;
                if (!ready || found[0] == null) {
                    throw new Exception(bore.isAlive()
                            ? "tunnel did not connect within 30s"
                            : "tunnel exited (code "
                                    + bore.exitValue() + ")");
                }
                int port = Integer.parseInt(found[0]);
                synchronized (LOCK) {
                    addressHost = relayHost;
                    addressPort = port;
                    status = READY;
                }
                persistState(ctx);
                log(ctx, "READY. Tunnel address: " + relayHost
                        + ":" + port + "  Connect: ssh -p " + port
                        + " root@" + relayHost);
                RemoteCliService.update(ctx,
                        "Remote CLI ON · " + relayHost + ":" + port);
                failures = 0;
                bore.waitFor();
                if (!genAlive(gen)) return;
                log(ctx, "Tunnel connection dropped.");
            } catch (Exception e) {
                if (!genAlive(gen)) return;
                log(ctx, "Tunnel problem: " + e.getMessage());
            } finally {
                synchronized (LOCK) {
                    if (boreProcess == bore) boreProcess = null;
                }
                destroyAndWait(bore);
            }
            if (!genAlive(gen)) return;
            failures++;
            if (failures > BORE_RETRIES) {
                throw new Exception("Tunnel failed "
                        + failures + " times. Session closed so "
                        + "SSH is not left exposed. Check internet "
                        + "and relay, then Start again.");
            }
            synchronized (LOCK) {
                status = STARTING;
                addressHost = "";
                addressPort = 0;
            }
            persistState(ctx);
            RemoteCliService.update(ctx,
                    "Remote CLI reconnecting...");
            long backoff = failures == 1 ? 2000
                    : failures == 2 ? 5000 : 10000;
            log(ctx, "Retrying tunnel in " + (backoff / 1000)
                    + "s (try " + (failures + 1) + " of "
                    + (BORE_RETRIES + 1) + ")...");
            Thread.sleep(backoff);
            // Relay address may have changed; re-resolve.
            try { relayIp = resolveRelay(ctx, relayHost); }
            catch (Exception ignored) { }
        }
    }

    private static String resolveRelay(Context ctx, String relayHost)
            throws Exception {
        if (relayHost.matches("[0-9.]+")) return relayHost;
        InetAddress[] all = InetAddress.getAllByName(relayHost);
        String chosen = null;
        for (InetAddress a : all) {
            if (a instanceof Inet4Address) {
                chosen = a.getHostAddress();
                break;
            }
        }
        if (chosen == null && all.length > 0) {
            chosen = all[0].getHostAddress();
        }
        if (chosen == null) {
            throw new Exception("Could not resolve relay "
                    + relayHost + ". Check internet connection.");
        }
        log(ctx, "Relay " + relayHost + " -> " + chosen);
        return chosen;
    }

    // ---------- Ubuntu helpers ----------

    private interface LineSink {
        /** Return true to also write the line to the session log. */
        boolean accept(String line);
    }

    private static void pipeToLog(Context ctx, Process p,
                                  String prefix, LineSink extra) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (extra != null) {
                        try { extra.accept(line); }
                        catch (Exception ignored) { }
                    }
                    log(ctx, prefix + truncate(line, 300));
                }
            } catch (Exception ignored) { }
        }, "remote-cli-pipe");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Run one Ubuntu command, streaming selected lines to the log.
     * Returns the captured output tail.
     */
    private static String execUbuntu(Context ctx, String command,
                                     int timeoutSec, LineSink sink)
            throws Exception {
        Process p = UbuntuRunner.processBuilder(ctx, command)
                .redirectErrorStream(true).start();
        synchronized (LOCK) { execProcess = p; }
        StringBuilder captured = new StringBuilder();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(p.getInputStream(),
                            StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    synchronized (captured) {
                        captured.append(line).append('\n');
                        if (captured.length() > 60000) {
                            captured.delete(0,
                                    captured.length() - 60000);
                        }
                    }
                    if (sink != null && sink.accept(line)) {
                        log(ctx, truncate(line.trim(), 300));
                    }
                }
            } catch (Exception ignored) { }
        }, "remote-cli-exec");
        reader.setDaemon(true);
        reader.start();
        boolean done = p.waitFor(timeoutSec,
                java.util.concurrent.TimeUnit.SECONDS);
        synchronized (LOCK) {
            if (execProcess == p) execProcess = null;
        }
        if (!done) {
            p.destroyForcibly();
            throw new Exception("Ubuntu command timed out after "
                    + timeoutSec + "s.");
        }
        reader.join(2000);
        synchronized (captured) { return captured.toString(); }
    }

    private static void writeAuthorizedKeys(Context ctx, String key)
            throws Exception {
        File rootfs = RootfsInstaller.rootfsDir(ctx);
        File sshDir = new File(rootfs, "root/.ssh");
        File authFile = new File(sshDir, "authorized_keys");
        if (Files.isSymbolicLink(sshDir.toPath())
                || Files.isSymbolicLink(authFile.toPath())) {
            throw new Exception("/root/.ssh or authorized_keys "
                    + "is a symlink; refusing to write through it.");
        }
        String existing = "";
        if (authFile.isFile()) {
            if (authFile.length() > 1024 * 1024) {
                throw new Exception("authorized_keys is "
                        + "unexpectedly large; not touching it.");
            }
            existing = new String(Files.readAllBytes(
                    authFile.toPath()), StandardCharsets.UTF_8);
        }
        String updated = managedAuthorizedKeys(existing, key);
        writeGuestFile(ctx, "/root/.ssh/authorized_keys", updated);
    }

    /**
     * Write a small guest file through the Ubuntu runner. Content
     * travels base64-encoded inside a fixed command template, so
     * file content can never break out into the shell. The write
     * goes to a temp file in the same directory, then renames.
     */
    private static void writeGuestFile(Context ctx, String guestPath,
                                       String content)
            throws Exception {
        String b64 = base64Encode(
                content.getBytes(StandardCharsets.UTF_8));
        String dir = guestPath.substring(0,
                guestPath.lastIndexOf('/'));
        String tmp = guestPath + ".code-tmp";
        String out = execUbuntu(ctx,
                "mkdir -p " + dir + " && printf %s '" + b64
                + "' | base64 -d > " + tmp
                + " && chmod 600 " + tmp
                + " && mv " + tmp + " " + guestPath
                + " && echo WRITE_OK",
                60, null);
        if (!out.contains("WRITE_OK")) {
            throw new Exception("Could not write " + guestPath
                    + ": " + tail(out, 200));
        }
    }

    // ---------- socket probes ----------

    private static boolean socketConnects() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", SSH_PORT),
                    600);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String sshBanner() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", SSH_PORT),
                    800);
            s.setSoTimeout(1500);
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(s.getInputStream(),
                            StandardCharsets.UTF_8));
            String line = r.readLine();
            return line != null && line.startsWith("SSH-")
                    ? line.trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean waitPortClosed(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (!socketConnects()) return true;
            try { Thread.sleep(300); }
            catch (InterruptedException e) { return false; }
        }
        return !socketConnects();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    private static String tail(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max
                ? t : "..." + t.substring(t.length() - max);
    }
}
