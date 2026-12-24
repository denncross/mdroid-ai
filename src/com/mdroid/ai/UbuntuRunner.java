package com.mdroid.ai;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Builds a process that runs one bash command inside the bundled Ubuntu
 * through proot. Shared by the AI agents and the Local Web server so both
 * launch Ubuntu with exactly the same environment.
 */
final class UbuntuRunner {

    private UbuntuRunner() { }

    static ProcessBuilder processBuilder(Context ctx, String command) {
        File rootfs = RootfsInstaller.rootfsDir(ctx);
        RootfsInstaller.prepareForLaunch(rootfs);
        File tmp = new File(ctx.getFilesDir(), "tmp");
        tmp.mkdirs();
        File shm = new File(ctx.getFilesDir(), "shm");
        shm.mkdirs();
        // Guest /tmp must exist (TMPDIR=/tmp inside Ubuntu).
        new File(rootfs, "tmp").mkdirs();

        List<String> cmd = new ArrayList<>();
        cmd.add(nativeLib(ctx, "libproot.so"));
        cmd.add("--kill-on-exit");
        cmd.add("--link2symlink");
        cmd.add("--sysvipc");
        cmd.add("-0");
        cmd.add("-r");
        cmd.add(rootfs.getAbsolutePath());
        cmd.add("-b");
        cmd.add("/dev");
        cmd.add("-b");
        cmd.add("/proc");
        cmd.add("-b");
        cmd.add("/sys");
        cmd.add("-b");
        cmd.add(shm.getAbsolutePath() + ":/dev/shm");
        cmd.add("-w");
        cmd.add("/root");
        cmd.add("/bin/bash");
        cmd.add("-lc");
        cmd.add(command);

        ProcessBuilder pb = new ProcessBuilder(cmd);
        Map<String, String> env = pb.environment();
        env.clear();
        env.put("HOME", "/root");
        env.put("USER", "root");
        env.put("LOGNAME", "root");
        env.put("PATH",
                "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
        env.put("TERM", "xterm-256color");
        env.put("LANG", "C.UTF-8");
        env.put("LC_ALL", "C.UTF-8");
        env.put("PROOT_NO_SECCOMP", "1");
        env.put("PROOT_TMP_DIR", tmp.getAbsolutePath());
        env.put("TMPDIR", "/tmp");
        env.put("PROOT_LOADER", nativeLib(ctx, "libproot-loader.so"));
        env.put("DEBIAN_FRONTEND", "noninteractive");
        return pb;
    }

    private static String nativeLib(Context ctx, String name) {
        return new File(ctx.getApplicationInfo().nativeLibraryDir, name)
                .getAbsolutePath();
    }
}
