package com.mdroid.ai;

import android.content.Context;
import android.system.Os;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;

/**
 * Installs the Ubuntu 24.04 rootfs (arm64) that is bundled inside this APK
 * (assets/ubuntu-rootfs.tar.gz) into the app's private storage, where the
 * bundled proot binary runs it. No Termux, no download.
 */
public class RootfsInstaller {

    public static final String ROOTFS_ASSET = "ubuntu-rootfs.tar.gz";
    public static final String ROOTFS_SHA256 =
            "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2";
    public static final long ROOTFS_SIZE = 29936675L;

    public interface Progress {
        void onStatus(String message);
        void onCopyProgress(long done, long total);
    }

    public static File rootfsDir(Context ctx) {
        return new File(ctx.getFilesDir(), "ubuntu-rootfs");
    }

    public static boolean isInstalled(Context ctx) {
        File marker = new File(ctx.getFilesDir(), "ubuntu-installed.txt");
        File bash = new File(rootfsDir(ctx), "bin/bash");
        return marker.isFile() && bash.isFile();
    }

    // Synchronized: two terminal tabs (or Restart during the
    // first-run extraction) must not extract into the same
    // staging dir at once. The second caller waits, then sees
    // Ubuntu already installed and returns. Explicit reinstall
    // deletes the marker first, so it still runs.
    public static synchronized void install(Context ctx,
            Progress progress) throws Exception {
        if (isInstalled(ctx)) return;
        File archive = new File(ctx.getCacheDir(), "ubuntu-base-arm64.tar.gz");
        if (!archive.isFile() || archive.length() != ROOTFS_SIZE
                || !sha256(archive).equals(ROOTFS_SHA256)) {
            copyFromAssets(ctx, archive, progress);
        }
        progress.onStatus("Verifying bundled rootfs (SHA-256)...");
        String digest = sha256(archive);
        if (!digest.equals(ROOTFS_SHA256)) {
            archive.delete();
            throw new IOException("Checksum mismatch. Please try again.");
        }

        File staging = new File(ctx.getFilesDir(), "ubuntu-rootfs.tmp");
        deleteRecursively(staging);
        progress.onStatus("Extracting Ubuntu rootfs (about 110 MB)...");
        TarExtractor.extractGzip(archive, staging,
                (entries, name) -> progress.onStatus("Extracting... " + entries + " files"));

        configure(staging);

        File dest = rootfsDir(ctx);
        deleteRecursively(dest);
        if (!staging.renameTo(dest)) {
            throw new IOException("Could not move rootfs into place.");
        }
        writeFile(new File(ctx.getFilesDir(), "ubuntu-installed.txt"),
                "ubuntu-base-24.04.5-arm64\n");
        archive.delete();
        progress.onStatus("Ubuntu installed.");
    }

    /**
     * Runs before every Ubuntu launch (so existing installs benefit too,
     * not just fresh extractions). Best-effort: never blocks the launch.
     *
     * Android gives the app supplementary group IDs (e.g. 3003, 9997,
     * the app's own gid) that Ubuntu's /etc/group has no names for, which
     * made bash print "groups: cannot find name for group ID ..." on
     * startup. Naming those GIDs in /etc/group silences the warnings.
     * Also ensures the promised root@ubuntu prompt once, via a marker
     * line the user can edit afterwards.
     */
    public static void prepareForLaunch(File rootfs) {
        try {
            File groupFile = new File(rootfs, "etc/group");
            String existing = groupFile.isFile()
                    ? new String(Files.readAllBytes(groupFile.toPath()),
                            StandardCharsets.UTF_8)
                    : "";
            Set<Integer> known = new HashSet<>();
            for (String line : existing.split("\n")) {
                String[] fields = line.split(":");
                if (fields.length >= 3) {
                    try {
                        known.add(Integer.parseInt(fields[2].trim()));
                    } catch (NumberFormatException ignored) { }
                }
            }
            Set<Integer> wanted = new HashSet<>();
            wanted.add(Os.getgid());
            // Supplementary groups from /proc/self/status (Os has no getgroups).
            try {
                for (String line : Files.readAllLines(
                        new File("/proc/self/status").toPath())) {
                    if (line.startsWith("Groups:")) {
                        for (String g : line.substring(7).trim().split("\\s+")) {
                            try { wanted.add(Integer.parseInt(g)); }
                            catch (NumberFormatException ignored) { }
                        }
                    }
                }
            } catch (Exception ignored) { }
            wanted.add(3003); wanted.add(9997);
            StringBuilder additions = new StringBuilder();
            for (int gid : wanted) {
                if (gid > 0 && !known.contains(gid)) {
                    additions.append("android").append(gid)
                            .append(":x:").append(gid).append(":\n");
                }
            }
            if (additions.length() > 0) {
                StringBuilder updated = new StringBuilder(existing);
                if (updated.length() > 0
                        && updated.charAt(updated.length() - 1) != '\n') {
                    updated.append('\n');
                }
                updated.append(additions);
                writeFile(groupFile, updated.toString());
            }
        } catch (Exception ignored) {
            // Cosmetic fix only; Ubuntu still launches without it.
        }
        try {
            File bashrc = new File(rootfs, "root/.bashrc");
            String existing = bashrc.isFile()
                    ? new String(Files.readAllBytes(bashrc.toPath()),
                            StandardCharsets.UTF_8)
                    : "";
            if (!existing.contains("# ubuntu-terminal prompt")) {
                StringBuilder updated = new StringBuilder(existing);
                if (updated.length() > 0
                        && updated.charAt(updated.length() - 1) != '\n') {
                    updated.append('\n');
                }
                updated.append("# ubuntu-terminal prompt\n")
                        .append("export PS1='\\[\\e[1;32m\\]root@ubuntu\\[\\e[0m\\]:\\[\\e[1;34m\\]\\w\\[\\e[0m\\]\\$ '\n")
                        .append("alias ll='ls -la'\n");
                writeFile(bashrc, updated.toString());
            }
        } catch (Exception ignored) {
            // Prompt polish only; never block the launch.
        }
    }

    private static void copyFromAssets(Context ctx, File archive, Progress progress)
            throws IOException {
        progress.onStatus("Copying Ubuntu rootfs from inside the APK (29 MB)...");
        try (InputStream in = new BufferedInputStream(
                     ctx.getAssets().open(ROOTFS_ASSET), 65536);
             OutputStream out = new FileOutputStream(archive)) {
            byte[] buf = new byte[65536];
            long done = 0;
            int n;
            long lastReport = 0;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                done += n;
                if (done - lastReport > 512 * 1024) {
                    lastReport = done;
                    progress.onCopyProgress(done, ROOTFS_SIZE);
                }
            }
            progress.onCopyProgress(done, ROOTFS_SIZE);
        }
    }

    private static void configure(File rootfs) throws IOException {
        writeFile(new File(rootfs, "etc/resolv.conf"),
                "nameserver 8.8.8.8\nnameserver 1.1.1.1\n");
        writeFile(new File(rootfs, "etc/hosts"),
                "127.0.0.1 localhost\n::1 localhost ip6-localhost\n");
        writeFile(new File(rootfs, "etc/hostname"), "ubuntu\n");
        // apt in proot: avoid sandbox user / seccomp issues on Android.
        File aptConfDir = new File(rootfs, "etc/apt/apt.conf.d");
        aptConfDir.mkdirs();
        writeFile(new File(aptConfDir, "99proot"),
                "APT::Sandbox::User \"root\";\n"
                + "Acquire::http::Pipeline-Depth \"0\";\n");
        String[] dirs = {"tmp", "dev/shm", "run", "root", "home", "proc", "sys", "dev/pts"};
        for (String d : dirs) {
            File dir = new File(rootfs, d);
            dir.mkdirs();
            dir.setReadable(true, false);
            dir.setWritable(true, false);
            dir.setExecutable(true, false);
        }
        File bashrc = new File(rootfs, "root/.bashrc");
        if (!bashrc.isFile()) {
            writeFile(bashrc,
                    "export PS1='\\[\\e[1;32m\\]root@ubuntu\\[\\e[0m\\]:\\[\\e[1;34m\\]\\w\\[\\e[0m\\]\\$ '\n"
                    + "alias ll='ls -la'\n");
        }
    }

    private static void writeFile(File f, String content) throws IOException {
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) >= 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    static void deleteRecursively(File f) throws IOException {
        if (!f.exists() && !Files.isSymbolicLink(f.toPath())) return;
        if (Files.isSymbolicLink(f.toPath()) || f.isFile()) {
            Files.deleteIfExists(f.toPath());
            return;
        }
        File[] children = f.listFiles();
        if (children != null) for (File c : children) deleteRecursively(c);
        Files.deleteIfExists(f.toPath());
    }
}
