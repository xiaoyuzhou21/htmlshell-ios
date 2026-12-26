/*
 * Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
 * Licensed under the PolyForm Noncommercial License 1.0.0.
 */
package com.mystar.htmlshell;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal content provider for camera capture uploads (1.3): the
 * system camera app needs a writable content:// URI for
 * EXTRA_OUTPUT, and the project has no AndroidX FileProvider.
 *
 * Deliberately tiny attack surface: it serves exactly two
 * directories (cache/capture/ for camera uploads, cache/sharecard/
 * read-only for share-card posters), only files whose names pass
 * isSafeCaptureName,
 * only for read/write of that single file, and is not exported
 * (access is via per-URI grants to the camera app and to our own
 * WebView). No query/insert/update/delete surface at all.
 */
public class CaptureProvider extends ContentProvider {

    public static final String AUTHORITY = "com.mystar.htmlshell.capture";

    @Override
    public boolean onCreate() {
        return true;
    }

    private File fileFor(Uri uri) {
        if (getContext() == null || uri == null) return null;
        String name = uri.getLastPathSegment();
        if (!isSafeCaptureName(name)) return null;
        // content://…/sharecard/<name>.png -> cache/sharecard/;
        // content://…/export/<name>.zip -> cache/export/ (profile
        // snapshot/data export, read-only);
        // content://…/<name> -> cache/capture/ (camera uploads).
        java.util.List<String> seg = uri.getPathSegments();
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        boolean shareCard = seg.size() == 2
                && "sharecard".equals(seg.get(0))
                && lower.endsWith(".png");
        boolean export = seg.size() == 2
                && "export".equals(seg.get(0))
                && (lower.endsWith(".zip")
                        || lower.endsWith(".stardock")
                        || lower.endsWith(".key"));
        if (seg.size() > 1 && !shareCard && !export) return null;
        File dir = new File(getContext().getCacheDir(),
                shareCard ? "sharecard" : export ? "export" : "capture");
        return new File(dir, name);
    }

    static boolean isShareCardUri(Uri uri) {
        if (uri == null) return false;
        java.util.List<String> seg = uri.getPathSegments();
        return seg.size() == 2 && "sharecard".equals(seg.get(0));
    }

    static boolean isExportUri(Uri uri) {
        if (uri == null) return false;
        java.util.List<String> seg = uri.getPathSegments();
        return seg.size() == 2 && "export".equals(seg.get(0));
    }

    /** Pure name check (unit-tested): a single generated file name,
     *  no separators, no traversal, image/video extension only. */
    static boolean isSafeCaptureName(String name) {
        if (name == null || name.isEmpty() || name.length() > 80) {
            return false;
        }
        if (name.contains("/") || name.contains("\\")
                || name.contains("..")) {
            return false;
        }
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".png") || lower.endsWith(".mp4")
                || lower.endsWith(".zip")
                || lower.endsWith(".stardock")
                || lower.endsWith(".key");
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        File file = fileFor(uri);
        if (file == null) throw new FileNotFoundException("bad uri");
        // Share-card posters and exports are read-only for others.
        if ((isShareCardUri(uri) || isExportUri(uri)) && mode != null
                && !"r".equals(mode)) {
            throw new FileNotFoundException("read only");
        }
        File parent = file.getParentFile();
        if (parent != null) {
            //noinspection ResultOfMethodCallIgnored
            parent.mkdirs();
        }
        int flags = ParcelFileDescriptor.parseMode(mode);
        return ParcelFileDescriptor.open(file, flags);
    }

    @Override
    public String getType(Uri uri) {
        String name = uri == null ? null : uri.getLastPathSegment();
        if (name == null) return null;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".zip")) return "application/zip";
        if (lower.endsWith(".stardock") || lower.endsWith(".key")) {
            return "application/octet-stream";
        }
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".mp4")) return "video/mp4";
        return "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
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
