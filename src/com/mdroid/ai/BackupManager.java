package com.mdroid.ai;

import android.content.Context;
import android.system.ErrnoException;
import android.system.Os;
import android.system.StructStat;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Full backup / restore as one .tar.gz file:
 *   backup.json                 metadata
 *   app/shared_prefs/*.xml      AI provider + Local Web settings
 *   app/files/ai-agent-state.json  saved agent chat
 *   rootfs/...                  the whole Ubuntu system, including
 *                               installed apps, skills, MCP config,
 *                               memory, uploads and output
 * Symlinks, hardlinks, permissions and long paths are preserved
 * (ustar + GNU longname entries), because Ubuntu needs them.
 * NOTE: the backup contains the user's API key (in ai_agent.xml).
 */
public class BackupManager {

    public interface Progress {
        void onProgress(String message, long bytesDone);
    }

    private static final int BLOCK = 512;

    // ---------------- Backup ----------------

    public static void backup(Context ctx, OutputStream rawOut,
                              Progress progress,
                              AtomicBoolean cancelled)
            throws Exception {
        GZIPOutputStream gz = new GZIPOutputStream(
                new BufferedOutputStream(rawOut, 65536), 65536) {
            { def.setLevel(1); } // fast: rootfs is big
        };
        TarWriter tar = new TarWriter(gz);
        long[] bytes = { 0 };

        JSONObject meta = new JSONObject();
        meta.put("app", "Mdroid AI");
        meta.put("package", ctx.getPackageName());
        meta.put("created", System.currentTimeMillis());
        try {
            meta.put("version", ctx.getPackageManager()
                    .getPackageInfo(ctx.getPackageName(), 0).versionName);
        } catch (Exception ignored) { }
        byte[] metaBytes = meta.toString(2)
                .getBytes(StandardCharsets.UTF_8);
        tar.writeBytes("backup.json", metaBytes, 0644);

        File dataDir = new File(ctx.getApplicationInfo().dataDir);
        File prefsDir = new File(dataDir, "shared_prefs");
        for (String name : new String[] {
                "ai_agent.xml", "local_web.xml",
                "terminal.xml" }) {
            File f = new File(prefsDir, name);
            if (f.isFile()) {
                tar.writeFile(f, "app/shared_prefs/" + name,
                        progress, bytes, cancelled);
            }
        }
        File state = new File(ctx.getFilesDir(), "ai-agent-state.json");
        if (state.isFile()) {
            tar.writeFile(state, "app/files/ai-agent-state.json",
                    progress, bytes, cancelled);
        }
        File chats = new File(ctx.getFilesDir(), "ai-chats");
        File[] chatFiles = chats.listFiles(
                (d, name) -> name.endsWith(".json"));
        if (chatFiles != null) {
            for (File chat : chatFiles) {
                tar.writeFile(chat,
                        "app/files/ai-chats/" + chat.getName(),
                        progress, bytes, cancelled);
            }
        }

        File rootfs = RootfsInstaller.rootfsDir(ctx);
        if (!rootfs.isDirectory()) {
            throw new IOException("Ubuntu is not installed yet, "
                    + "nothing to back up");
        }
        // Depth-first walk, never following symlinks.
        ArrayDeque<File> stack = new ArrayDeque<>();
        ArrayDeque<String> names = new ArrayDeque<>();
        stack.push(rootfs);
        names.push("rootfs");
        while (!stack.isEmpty()) {
            if (cancelled.get()) throw new IOException("cancelled");
            File cur = stack.pop();
            String arcName = names.pop();
            StructStat st;
            try {
                st = Os.lstat(cur.getAbsolutePath());
            } catch (ErrnoException e) {
                continue; // temp file vanished during backup
            }
            int mode = st.st_mode & 07777;
            if (android.system.OsConstants.S_ISLNK(st.st_mode)) {
                String target = Os.readlink(cur.getAbsolutePath());
                tar.writeHeader(arcName, 0, mode, st.st_mtime,
                        '2', target);
            } else if (android.system.OsConstants.S_ISDIR(st.st_mode)) {
                tar.writeHeader(arcName + "/", 0, mode, st.st_mtime,
                        '5', "");
                File[] children = cur.listFiles();
                if (children != null) {
                    Arrays.sort(children, (a, b) ->
                            b.getName().compareTo(a.getName()));
                    for (File child : children) {
                        stack.push(child);
                        names.push(arcName + "/" + child.getName());
                    }
                }
            } else if (android.system.OsConstants.S_ISREG(st.st_mode)) {
                try {
                    tar.writeFile(cur, arcName, progress, bytes,
                            cancelled);
                } catch (java.io.FileNotFoundException e) {
                    // Vanished before its header was written: skip.
                }
            }
            // Sockets/fifos/devices are skipped: proot recreates them.
        }
        tar.finish();
        gz.finish();
        gz.flush();
    }

    // ---------------- Restore ----------------

    public static String restore(Context ctx, InputStream rawIn,
                                 Progress progress,
                                 AtomicBoolean cancelled)
            throws Exception {
        try {
            return restoreInternal(ctx, rawIn, progress, cancelled);
        } catch (Exception e) {
            // Never leave a half-extracted staging copy eating
            // storage; the current Ubuntu is untouched on failure
            // (the swap only happens after full verification).
            try {
                RootfsInstaller.deleteRecursively(new File(
                        ctx.getFilesDir(),
                        "ubuntu-rootfs.restore-tmp"));
                RootfsInstaller.deleteRecursively(new File(
                        ctx.getCacheDir(), "restore-app"));
            } catch (Exception ignored) { }
            throw e;
        }
    }

    private static String restoreInternal(Context ctx,
                                 InputStream rawIn,
                                 Progress progress,
                                 AtomicBoolean cancelled)
            throws Exception {
        File filesDir = ctx.getFilesDir();
        File staging = new File(filesDir, "ubuntu-rootfs.restore-tmp");
        RootfsInstaller.deleteRecursively(staging);
        if (!staging.mkdirs()) {
            throw new IOException("could not create restore folder");
        }
        File appTmp = new File(ctx.getCacheDir(), "restore-app");
        RootfsInstaller.deleteRecursively(appTmp);
        appTmp.mkdirs();

        boolean sawRootfs = false;
        boolean sawMeta = false;
        long bytes = 0;
        List<Object[]> dirModes = new ArrayList<>();
        InputStream tarIn = new BufferedInputStream(
                new GZIPInputStream(rawIn, 65536), 65536);
        TarReader tar = new TarReader(tarIn);
        TarReader.Entry entry;
        String pendingLongName = null;
        String pendingLongLink = null;
        while ((entry = tar.next()) != null) {
            if (cancelled.get()) {
                RootfsInstaller.deleteRecursively(staging);
                throw new IOException("cancelled");
            }
            if (entry.type == 'L') {
                pendingLongName = new String(tar.readData(entry),
                        StandardCharsets.UTF_8).replace("\0", "");
                continue;
            }
            if (entry.type == 'K') {
                pendingLongLink = new String(tar.readData(entry),
                        StandardCharsets.UTF_8).replace("\0", "");
                continue;
            }
            String name = pendingLongName != null
                    ? pendingLongName : entry.name;
            String link = pendingLongLink != null
                    ? pendingLongLink : entry.linkName;
            pendingLongName = null;
            pendingLongLink = null;
            if (name.equals("backup.json")) {
                sawMeta = true;
                tar.skipData(entry);
                continue;
            }
            File dest;
            if (name.startsWith("rootfs/") || name.equals("rootfs/")) {
                sawRootfs = true;
                String rel = name.substring("rootfs".length());
                if (rel.startsWith("/")) rel = rel.substring(1);
                dest = safeJoin(staging, rel);
            } else if (name.startsWith("app/")) {
                dest = safeJoin(appTmp, name.substring(4));
            } else {
                tar.skipData(entry);
                continue;
            }
            if (dest == null) {
                tar.skipData(entry);
                continue;
            }
            bytes += entry.size;
            if (progress != null && (bytes & 0xFFFFF) < entry.size) {
                progress.onProgress("Restoring…", bytes);
            }
            switch (entry.type) {
                case '5': { // directory
                    ensureParentDirs(dest, staging, appTmp);
                    dest.mkdirs();
                    dirModes.add(new Object[] { dest, entry.mode });
                    tar.skipData(entry);
                    break;
                }
                case '2': { // symlink (guest-absolute links are
                            // correct in proot and kept as-is; a
                            // HOST path into the old app's rootfs —
                            // e.g. proot link2symlink targets from
                            // before a package rename — is rewritten
                            // to this app's rootfs, or it would
                            // dangle after migrating apps)
                    ensureParentDirs(dest, staging, appTmp);
                    deleteIfExists(dest);
                    try {
                        Os.symlink(rewriteHostLink(link, filesDir),
                                dest.getAbsolutePath());
                    } catch (ErrnoException e) {
                        throw new IOException("symlink " + name
                                + ": " + e.getMessage());
                    }
                    tar.skipData(entry);
                    break;
                }
                case '1': { // hardlink
                    ensureParentDirs(dest, staging, appTmp);
                    deleteIfExists(dest);
                    String targetRel = link.startsWith("rootfs/")
                            ? link.substring(7) : link;
                    File target = safeJoin(staging, targetRel);
                    boolean linked = false;
                    if (target != null && target.isFile()) {
                        try {
                            Os.link(target.getAbsolutePath(),
                                    dest.getAbsolutePath());
                            linked = true;
                        } catch (Exception ignored) { }
                    }
                    if (!linked && target != null && target.isFile()) {
                        copyFile(target, dest);
                    }
                    tar.skipData(entry);
                    break;
                }
                default: { // regular file
                    ensureParentDirs(dest, staging, appTmp);
                    deleteIfExists(dest);
                    try (OutputStream out = new BufferedOutputStream(
                            new FileOutputStream(dest), 65536)) {
                        tar.copyData(entry, out);
                    }
                    try {
                        Os.chmod(dest.getAbsolutePath(),
                                entry.mode & 07777);
                    } catch (Exception ignored) { }
                    if (entry.mtime > 0) {
                        dest.setLastModified(entry.mtime * 1000L);
                    }
                    break;
                }
            }
        }
        // Verify the backup is complete BEFORE touching the
        // current Ubuntu: tar end blocks must be present and the
        // gzip stream must drain cleanly (checks its CRC), so a
        // truncated or corrupted file can never replace a good
        // system with a partial one.
        try {
            if (!tar.sawEndBlock()) {
                throw new IOException("backup file is incomplete "
                        + "(no end marker) — nothing was changed");
            }
            byte[] drain = new byte[65536];
            while (tarIn.read(drain) >= 0) { }
        } catch (IOException e) {
            RootfsInstaller.deleteRecursively(staging);
            RootfsInstaller.deleteRecursively(appTmp);
            if (e.getMessage() != null
                    && e.getMessage().startsWith("backup file")) {
                throw e;
            }
            throw new IOException("backup file is corrupted ("
                    + e.getMessage() + ") — nothing was changed");
        }
        if (!sawRootfs || !sawMeta
                || !new File(staging, "etc/os-release").isFile()
                || !new File(staging, "usr/bin/bash").isFile()) {
            RootfsInstaller.deleteRecursively(staging);
            RootfsInstaller.deleteRecursively(appTmp);
            throw new IOException("this file is not a complete "
                    + "Mdroid AI backup — nothing was changed");
        }
        // Directory permissions last, deepest first.
        for (int i = dirModes.size() - 1; i >= 0; i--) {
            File d = (File) dirModes.get(i)[0];
            int mode = (Integer) dirModes.get(i)[1];
            try {
                Os.chmod(d.getAbsolutePath(), mode & 07777);
            } catch (Exception ignored) { }
        }
        if (progress != null) {
            progress.onProgress("Switching to restored Ubuntu…", bytes);
        }
        File rootfs = RootfsInstaller.rootfsDir(ctx);
        // Set the current Ubuntu aside first; only delete it once
        // the restored one is in place, and roll back on failure.
        File trash = new File(filesDir, "ubuntu-rootfs.old-tmp");
        RootfsInstaller.deleteRecursively(trash);
        boolean hadOld = rootfs.exists();
        if (hadOld && !rootfs.renameTo(trash)) {
            RootfsInstaller.deleteRecursively(staging);
            throw new IOException("could not set the current "
                    + "Ubuntu aside — nothing was changed");
        }
        if (!staging.renameTo(rootfs)) {
            if (hadOld) trash.renameTo(rootfs);
            throw new IOException("could not move restored Ubuntu "
                    + "into place — your current Ubuntu was kept");
        }
        RootfsInstaller.deleteRecursively(trash);
        // App settings + saved chat.
        File dataDir = new File(ctx.getApplicationInfo().dataDir);
        File prefsOut = new File(dataDir, "shared_prefs");
        prefsOut.mkdirs();
        for (String name : new String[] {
                "ai_agent.xml", "local_web.xml",
                "terminal.xml" }) {
            File src = new File(appTmp, "shared_prefs/" + name);
            if (src.isFile()) {
                copyFile(src, new File(prefsOut, name));
            }
        }
        File stateSrc = new File(appTmp, "files/ai-agent-state.json");
        if (stateSrc.isFile()) {
            copyFile(stateSrc,
                    new File(filesDir, "ai-agent-state.json"));
        }
        File chatsSrc = new File(appTmp, "files/ai-chats");
        File[] restoredChats = chatsSrc.listFiles(
                (d, name) -> name.endsWith(".json"));
        if (restoredChats != null && restoredChats.length > 0) {
            File chatsOut = new File(filesDir, "ai-chats");
            RootfsInstaller.deleteRecursively(chatsOut);
            chatsOut.mkdirs();
            for (File chat : restoredChats) {
                copyFile(chat, new File(chatsOut, chat.getName()));
            }
        }
        // Mark Ubuntu installed so it is not re-extracted.
        try (FileOutputStream out = new FileOutputStream(
                new File(filesDir, "ubuntu-installed.txt"))) {
            out.write("restored\n".getBytes(StandardCharsets.UTF_8));
        }
        RootfsInstaller.deleteRecursively(appTmp);
        return sawMeta ? "backup restored" : "restored (no metadata)";
    }

    /** Rewrites a symlink target that points into an app's host
     *  rootfs path (…/files/ubuntu-rootfs/…) to THIS app's
     *  rootfs. Guest paths (/usr/…, /root/…) and relative links
     *  are returned unchanged. */
    private static String rewriteHostLink(String link,
                                          File filesDir) {
        if (link == null) return link;
        String marker = "/files/ubuntu-rootfs";
        int idx = link.indexOf(marker);
        if (idx < 0) return link;
        String suffix = link.substring(idx + marker.length());
        if (!suffix.isEmpty() && !suffix.startsWith("/")) {
            return link;
        }
        return new File(filesDir, "ubuntu-rootfs")
                .getAbsolutePath() + suffix;
    }

    private static File safeJoin(File base, String rel) {
        if (rel == null || rel.isEmpty()) return base;
        String clean = rel.replace('\\', '/');
        for (String part : clean.split("/")) {
            if (part.equals("..")) return null;
        }
        return new File(base, clean);
    }

    /** Creates parent dirs, refusing to write through a symlink. */
    private static void ensureParentDirs(File dest, File staging,
                                         File appTmp)
            throws IOException {
        File parent = dest.getParentFile();
        if (parent == null) return;
        List<File> chain = new ArrayList<>();
        File cur = parent;
        while (cur != null && !cur.equals(staging)
                && !cur.equals(appTmp)
                && cur.getAbsolutePath().length()
                        > staging.getAbsolutePath().length() - 1) {
            chain.add(cur);
            cur = cur.getParentFile();
            if (cur != null && (cur.equals(staging)
                    || cur.equals(appTmp))) break;
        }
        for (int i = chain.size() - 1; i >= 0; i--) {
            File dir = chain.get(i);
            try {
                StructStat st = Os.lstat(dir.getAbsolutePath());
                if (android.system.OsConstants.S_ISLNK(st.st_mode)) {
                    throw new IOException("refusing to restore "
                            + "through symlink " + dir.getName());
                }
            } catch (ErrnoException e) {
                dir.mkdirs();
            }
        }
        parent.mkdirs();
    }

    private static void deleteIfExists(File f) throws IOException {
        try {
            StructStat st = Os.lstat(f.getAbsolutePath());
            if (android.system.OsConstants.S_ISDIR(st.st_mode)) {
                RootfsInstaller.deleteRecursively(f);
            } else {
                f.delete();
            }
        } catch (ErrnoException ignored) {
            // does not exist: fine
        }
    }

    private static void copyFile(File src, File dest) throws IOException {
        File parent = dest.getParentFile();
        if (parent != null) parent.mkdirs();
        try (InputStream in = new BufferedInputStream(
                new FileInputStream(src));
             OutputStream out = new BufferedOutputStream(
                     new FileOutputStream(dest))) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    // ---------------- Tar writer ----------------

    private static class TarWriter {
        private final OutputStream out;

        TarWriter(OutputStream out) { this.out = out; }

        void writeBytes(String name, byte[] data, int mode)
                throws IOException {
            writeHeader(name, data.length, mode,
                    System.currentTimeMillis() / 1000, '0', "");
            out.write(data);
            pad(data.length);
        }

        void writeFile(File f, String arcName, Progress progress,
                       long[] bytes, AtomicBoolean cancelled)
                throws Exception {
            StructStat st = Os.lstat(f.getAbsolutePath());
            long size = f.length();
            if (size > 077777777777L) {
                throw new IOException("file too large for the "
                        + "backup format (over 8 GB): " + arcName);
            }
            // Open before writing the header, so a file that
            // vanished can be skipped without corrupting the tar.
            try (InputStream in = new BufferedInputStream(
                    new FileInputStream(f), 65536)) {
                writeHeader(arcName, size, st.st_mode & 07777,
                        st.st_mtime, '0', "");
                byte[] buf = new byte[65536];
                long written = 0;
                // Write exactly the header size: if the file grows
                // or shrinks while backing up (a running server or
                // agent writing logs), the tar must stay valid.
                while (written < size) {
                    if (cancelled.get()) {
                        throw new IOException("cancelled");
                    }
                    int n = in.read(buf, 0, (int) Math.min(
                            buf.length, size - written));
                    if (n < 0) break; // shrank: zero-pad below
                    out.write(buf, 0, n);
                    written += n;
                    bytes[0] += n;
                    if (progress != null
                            && (bytes[0] & 0xFFFFF) < n) {
                        progress.onProgress("Backing up…", bytes[0]);
                    }
                }
                while (written < size) {
                    int chunk = (int) Math.min(65536, size - written);
                    out.write(new byte[chunk]);
                    written += chunk;
                }
                pad(size);
            }
        }

        void writeHeader(String name, long size, int mode, long mtime,
                         char type, String linkName) throws IOException {
            if (name.getBytes(StandardCharsets.UTF_8).length > 100) {
                byte[] longName = (name + "\0")
                        .getBytes(StandardCharsets.UTF_8);
                writeRawHeader("././@LongLink", longName.length,
                        0644, mtime, 'L', "");
                out.write(longName);
                pad(longName.length);
                name = name.substring(0, 100);
            }
            if (linkName != null
                    && linkName.getBytes(StandardCharsets.UTF_8).length
                            > 100) {
                byte[] longLink = (linkName + "\0")
                        .getBytes(StandardCharsets.UTF_8);
                writeRawHeader("././@LongLink", longLink.length,
                        0644, mtime, 'K', "");
                out.write(longLink);
                pad(longLink.length);
                linkName = linkName.substring(0, 100);
            }
            writeRawHeader(name, size, mode, mtime, type,
                    linkName == null ? "" : linkName);
        }

        private void writeRawHeader(String name, long size, int mode,
                                    long mtime, char type,
                                    String linkName) throws IOException {
            byte[] h = new byte[BLOCK];
            putString(h, 0, 100, name);
            putOctal(h, 100, 8, mode);
            putOctal(h, 108, 8, 0);
            putOctal(h, 116, 8, 0);
            putOctal(h, 124, 12, size);
            putOctal(h, 136, 12, mtime);
            for (int i = 148; i < 156; i++) h[i] = ' ';
            h[156] = (byte) type;
            putString(h, 157, 100, linkName);
            putString(h, 257, 6, "ustar");
            h[263] = '0';
            h[264] = '0';
            putString(h, 265, 32, "root");
            putString(h, 297, 32, "root");
            long sum = 0;
            for (byte b : h) sum += b & 0xFF;
            String chk = String.format("%06o\0 ", sum);
            byte[] chkBytes = chk.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(chkBytes, 0, h, 148,
                    Math.min(8, chkBytes.length));
            out.write(h);
        }

        private void putString(byte[] h, int off, int len, String s) {
            byte[] b = s.getBytes(StandardCharsets.UTF_8);
            System.arraycopy(b, 0, h, off, Math.min(len, b.length));
        }

        private void putOctal(byte[] h, int off, int len, long value)
                throws IOException {
            String s = String.format("%0" + (len - 1) + "o", value);
            if (s.length() > len - 1) {
                throw new IOException("value too large for the "
                        + "backup format");
            }
            byte[] b = s.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(b, 0, h, off, b.length);
            h[off + len - 1] = 0;
        }

        private void pad(long size) throws IOException {
            long rem = size % BLOCK;
            if (rem != 0) out.write(new byte[(int) (BLOCK - rem)]);
        }

        void finish() throws IOException {
            out.write(new byte[BLOCK * 2]);
            out.flush();
        }
    }

    // ---------------- Tar reader ----------------

    private static class TarReader {
        static class Entry {
            String name;
            String linkName;
            long size;
            int mode;
            long mtime;
            char type;
        }

        private final InputStream in;
        private long remaining = 0;
        private long padding = 0;
        private boolean sawEnd = false;

        boolean sawEndBlock() { return sawEnd; }

        TarReader(InputStream in) { this.in = in; }

        Entry next() throws IOException {
            skipFully(remaining + padding);
            remaining = 0;
            padding = 0;
            byte[] h = new byte[BLOCK];
            int read = readFully(h);
            if (read == 0) return null; // EOF: sawEnd stays false
            if (read < BLOCK) {
                throw new IOException("truncated backup file");
            }
            boolean empty = true;
            for (byte b : h) if (b != 0) { empty = false; break; }
            if (empty) { sawEnd = true; return null; }
            Entry e = new Entry();
            e.name = getString(h, 0, 100);
            String prefix = getString(h, 345, 155);
            if (!prefix.isEmpty()) e.name = prefix + "/" + e.name;
            e.mode = (int) getOctal(h, 100, 8);
            e.size = getOctal(h, 124, 12);
            e.mtime = getOctal(h, 136, 12);
            e.type = (char) h[156];
            if (e.type == 0) e.type = '0';
            e.linkName = getString(h, 157, 100);
            remaining = e.size;
            padding = (BLOCK - (e.size % BLOCK)) % BLOCK;
            return e;
        }

        byte[] readData(Entry e) throws IOException {
            byte[] data = new byte[(int) e.size];
            int off = 0;
            while (off < data.length) {
                int n = in.read(data, off, data.length - off);
                if (n < 0) {
                    throw new IOException("truncated backup file");
                }
                off += n;
            }
            remaining = 0;
            return data;
        }

        void copyData(Entry e, OutputStream out) throws IOException {
            byte[] buf = new byte[65536];
            long left = e.size;
            while (left > 0) {
                int n = in.read(buf, 0,
                        (int) Math.min(buf.length, left));
                if (n < 0) {
                    throw new IOException("truncated backup file");
                }
                out.write(buf, 0, n);
                left -= n;
            }
            remaining = 0;
        }

        void skipData(Entry e) throws IOException {
            skipFully(remaining);
            remaining = 0;
        }

        private void skipFully(long count) throws IOException {
            long left = count;
            byte[] buf = new byte[8192];
            while (left > 0) {
                int n = in.read(buf, 0,
                        (int) Math.min(buf.length, left));
                if (n < 0) {
                    throw new IOException("truncated backup file");
                }
                left -= n;
            }
        }

        private int readFully(byte[] buf) throws IOException {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) break;
                off += n;
            }
            return off;
        }

        private String getString(byte[] h, int off, int len) {
            int end = off;
            while (end < off + len && h[end] != 0) end++;
            return new String(h, off, end - off,
                    StandardCharsets.UTF_8);
        }

        private long getOctal(byte[] h, int off, int len) {
            long value = 0;
            for (int i = off; i < off + len; i++) {
                byte b = h[i];
                if (b == 0 || b == ' ') {
                    if (value > 0) break;
                    continue;
                }
                if (b < '0' || b > '7') break;
                value = value * 8 + (b - '0');
            }
            return value;
        }
    }
}
