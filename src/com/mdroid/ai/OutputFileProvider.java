package com.mdroid.ai;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Serves files the AI agent created under Ubuntu's /root (chiefly
 * /root/output/) to other apps for viewing/sharing, via content:// URIs
 * with per-intent grants. Not exported; nothing outside /root is served.
 */
public class OutputFileProvider extends ContentProvider {

    public static final String AUTHORITY =
            "com.mdroid.ai.output";

    /** content:// URI for a file under rootfs/root, or null if outside. */
    public static Uri uriFor(android.content.Context ctx, File file) {
        try {
            // v0.9: the kept Local Voice test recording
            // (files/voice/last-test.wav) is shareable too.
            File voiceFile = new File(ctx.getFilesDir(),
                    "voice/last-test.wav").getCanonicalFile();
            if (file.getCanonicalFile().equals(voiceFile)) {
                return new Uri.Builder().scheme("content")
                        .authority(AUTHORITY)
                        .appendPath("voice-test")
                        .appendPath("last-test.wav").build();
            }
            File rootHome = new File(RootfsInstaller.rootfsDir(ctx),
                    "root").getCanonicalFile();
            File canon = file.getCanonicalFile();
            String rootPath = rootHome.getPath();
            if (!canon.getPath().startsWith(rootPath + File.separator)) {
                return null;
            }
            String rel = canon.getPath().substring(rootPath.length() + 1);
            Uri.Builder b = new Uri.Builder()
                    .scheme("content").authority(AUTHORITY);
            for (String seg : rel.split(File.separator)) {
                b.appendPath(seg);
            }
            return b.build();
        } catch (Exception e) {
            return null;
        }
    }

    private File fileFor(Uri uri) throws FileNotFoundException {
        List<String> segs = uri.getPathSegments();
        if (segs.isEmpty()) throw new FileNotFoundException(uri.toString());
        if (segs.size() == 2 && "voice-test".equals(segs.get(0))
                && "last-test.wav".equals(segs.get(1))) {
            return new File(getContext().getFilesDir(),
                    "voice/last-test.wav");
        }
        File f = new File(RootfsInstaller.rootfsDir(getContext()), "root");
        for (String seg : segs) f = new File(f, seg);
        try {
            File rootHome = new File(RootfsInstaller.rootfsDir(getContext()),
                    "root").getCanonicalFile();
            File canon = f.getCanonicalFile();
            if (!canon.getPath().startsWith(
                    rootHome.getPath() + File.separator)) {
                throw new FileNotFoundException(uri.toString());
            }
            return canon;
        } catch (FileNotFoundException e) {
            throw e;
        } catch (Exception e) {
            throw new FileNotFoundException(uri.toString());
        }
    }

    public static String mimeOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String ext = name.substring(dot + 1).toLowerCase();
            String mime = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(ext);
            if (mime != null) return mime;
            if (ext.equals("md")) return "text/markdown";
            if (ext.equals("log")) return "text/plain";
        }
        return "application/octet-stream";
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        File f = fileFor(uri);
        if (!f.isFile()) throw new FileNotFoundException(uri.toString());
        int m = ParcelFileDescriptor.MODE_READ_ONLY;
        if (mode != null && mode.contains("w")) {
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            m = ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE
                    | ParcelFileDescriptor.MODE_TRUNCATE;
        }
        return ParcelFileDescriptor.open(f, m);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        MatrixCursor cursor = new MatrixCursor(new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File f = fileFor(uri);
            cursor.addRow(new Object[]{f.getName(), f.length()});
        } catch (Exception ignored) {
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        List<String> segs = uri.getPathSegments();
        return segs.isEmpty() ? "application/octet-stream"
                : mimeOf(segs.get(segs.size() - 1));
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection,
                      String[] selectionArgs) {
        return 0;
    }
}
