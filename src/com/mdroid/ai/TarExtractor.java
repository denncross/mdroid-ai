package com.mdroid.ai;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Minimal tar.gz extractor for the Ubuntu rootfs: ustar + pax headers,
 * GNU long names, symlinks and hardlinks (as copies/symlinks), exec bits.
 * Device nodes and ownership are skipped (proot binds /dev and fakes root).
 * Pure Java so it can be tested on a desktop JVM.
 */
public class TarExtractor {

    public interface Progress {
        void onProgress(long entries, String currentName);
    }

    public static void extractGzip(File archive, File destDir, Progress progress)
            throws IOException {
        try (InputStream in = new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(archive), 65536))) {
            extract(in, destDir, progress);
        }
    }

    public static void extract(InputStream in, File destDir, Progress progress)
            throws IOException {
        Path dest = destDir.toPath().toAbsolutePath().normalize();
        Files.createDirectories(dest);
        byte[] header = new byte[512];
        String longName = null;
        String longLink = null;
        Map<String, String> pax = new HashMap<>();
        long entries = 0;

        while (true) {
            int read = readFully(in, header);
            if (read < 512) break;
            if (isZeroBlock(header)) break;

            String name = readString(header, 0, 100);
            String prefix = readString(header, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            long size = readOctal(header, 124, 12);
            int mode = (int) readOctal(header, 100, 8);
            char type = (char) header[156];
            String linkName = readString(header, 157, 100);

            if (longName != null) { name = longName; longName = null; }
            if (longLink != null) { linkName = longLink; longLink = null; }
            if (pax.containsKey("path")) name = pax.get("path");
            if (pax.containsKey("linkpath")) linkName = pax.get("linkpath");
            if (pax.containsKey("size")) {
                try { size = Long.parseLong(pax.get("size")); } catch (NumberFormatException ignored) { }
            }
            pax.clear();

            // Special entries whose payload we consume but do not write as files.
            if (type == 'L' || type == 'K' || type == 'x' || type == 'g') {
                byte[] data = readEntryData(in, size);
                String text = new String(data, StandardCharsets.UTF_8);
                if (type == 'L') longName = stripNul(text);
                else if (type == 'K') longLink = stripNul(text);
                else if (type == 'x') pax.putAll(parsePax(text));
                continue;
            }

            String clean = name;
            while (clean.startsWith("./")) clean = clean.substring(2);
            if (clean.isEmpty() || clean.equals(".")) {
                skipEntryData(in, size);
                continue;
            }
            Path target = dest.resolve(clean).normalize();
            if (!target.startsWith(dest)) {
                skipEntryData(in, size);
                continue; // path traversal guard
            }

            entries++;
            if (progress != null && entries % 200 == 0) progress.onProgress(entries, clean);

            switch (type) {
                case '5': // directory
                    deleteIfSymlink(target);
                    Files.createDirectories(target);
                    skipEntryData(in, size);
                    break;
                case '2': // symlink
                    deleteRecursivelyIfExists(target);
                    if (target.getParent() != null) Files.createDirectories(target.getParent());
                    try {
                        Files.createSymbolicLink(target, Paths.get(linkName));
                    } catch (IOException | UnsupportedOperationException e) {
                        // Filesystem without symlinks: leave a placeholder file.
                        Files.createFile(target);
                    }
                    skipEntryData(in, size);
                    break;
                case '1': { // hardlink: copy if source exists, else symlink
                    deleteRecursivelyIfExists(target);
                    if (target.getParent() != null) Files.createDirectories(target.getParent());
                    String srcClean = linkName;
                    while (srcClean.startsWith("./")) srcClean = srcClean.substring(2);
                    Path src = dest.resolve(srcClean).normalize();
                    try {
                        if (src.startsWith(dest) && Files.isRegularFile(src)) {
                            Files.copy(src, target);
                            setMode(target, mode);
                        } else {
                            Files.createSymbolicLink(target, Paths.get(linkName));
                        }
                    } catch (IOException e) {
                        try { Files.createFile(target); } catch (IOException ignored) { }
                    }
                    skipEntryData(in, size);
                    break;
                }
                case '0': case '\0': case '7': // regular file
                    deleteIfSymlink(target);
                    if (target.getParent() != null) Files.createDirectories(target.getParent());
                    try (FileOutputStream out = new FileOutputStream(target.toFile())) {
                        copyEntryData(in, size, out);
                    }
                    setMode(target, mode);
                    break;
                default: // char/block device, fifo, etc.: skip (proot binds /dev)
                    skipEntryData(in, size);
                    break;
            }
        }
        if (progress != null) progress.onProgress(entries, "");
    }

    private static void setMode(Path target, int mode) {
        File f = target.toFile();
        f.setReadable(true, false);
        f.setWritable(true, true);
        if ((mode & 0111) != 0) f.setExecutable(true, false);
    }

    private static void deleteIfSymlink(Path p) throws IOException {
        if (Files.isSymbolicLink(p)) Files.delete(p);
    }

    private static void deleteRecursivelyIfExists(Path p) throws IOException {
        if (Files.isSymbolicLink(p) || Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) {
            Files.deleteIfExists(p);
        } else if (Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS)) {
            // Directory where a link/file belongs (rare in rootfs): remove empty only.
            try { Files.delete(p); } catch (IOException ignored) { }
        }
    }

    private static Map<String, String> parsePax(String text) {
        Map<String, String> map = new HashMap<>();
        int i = 0;
        while (i < text.length()) {
            int space = text.indexOf(' ', i);
            if (space < 0) break;
            int len;
            try { len = Integer.parseInt(text.substring(i, space)); }
            catch (NumberFormatException e) { break; }
            if (len <= 0 || i + len > text.length()) break;
            String record = text.substring(space + 1, i + len).trim();
            int eq = record.indexOf('=');
            if (eq > 0) map.put(record.substring(0, eq), record.substring(eq + 1));
            i += len;
        }
        return map;
    }

    private static String stripNul(String s) {
        int nul = s.indexOf('\0');
        return nul >= 0 ? s.substring(0, nul) : s;
    }

    private static boolean isZeroBlock(byte[] b) {
        for (byte v : b) if (v != 0) return false;
        return true;
    }

    private static String readString(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        return new String(b, off, end - off, StandardCharsets.UTF_8).trim();
    }

    private static long readOctal(byte[] b, int off, int len) {
        // GNU base-256 encoding for large values
        if ((b[off] & 0x80) != 0) {
            long v = b[off] & 0x7f;
            for (int i = 1; i < len; i++) v = (v << 8) | (b[off + i] & 0xffL);
            return v;
        }
        String s = new String(b, off, len, StandardCharsets.US_ASCII).trim();
        if (s.isEmpty()) return 0;
        try { return Long.parseLong(s, 8); }
        catch (NumberFormatException e) { return 0; }
    }

    private static int readFully(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) break;
            total += n;
        }
        return total;
    }

    private static long padded(long size) {
        return ((size + 511) / 512) * 512;
    }

    private static byte[] readEntryData(InputStream in, long size) throws IOException {
        byte[] data = new byte[(int) size];
        int total = 0;
        while (total < data.length) {
            int n = in.read(data, total, data.length - total);
            if (n < 0) break;
            total += n;
        }
        skipFully(in, padded(size) - size);
        return data;
    }

    private static void copyEntryData(InputStream in, long size, FileOutputStream out)
            throws IOException {
        byte[] buf = new byte[65536];
        long remaining = size;
        while (remaining > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
            if (n < 0) break;
            out.write(buf, 0, n);
            remaining -= n;
        }
        skipFully(in, padded(size) - size);
    }

    private static void skipEntryData(InputStream in, long size) throws IOException {
        skipFully(in, padded(size));
    }

    private static void skipFully(InputStream in, long count) throws IOException {
        byte[] buf = new byte[8192];
        long remaining = count;
        while (remaining > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
            if (n < 0) break;
            remaining -= n;
        }
    }
}
