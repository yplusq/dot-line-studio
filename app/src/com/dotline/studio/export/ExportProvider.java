package com.dotline.studio.export;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Minimal zero-dependency ContentProvider exposing exported APKs and ZIPs from cache/exports/
 * to Android's package installer and share sheet.
 */
public class ExportProvider extends ContentProvider {
    public static final String AUTHORITY = "com.dotline.studio.export";

    public static Uri uriForFile(String fileName) {
        return Uri.parse("content://" + AUTHORITY + "/" + Uri.encode(fileName));
    }

    private File resolveFile(Uri uri) {
        if (getContext() == null) return null;
        String seg = uri.getLastPathSegment();
        if (seg == null || seg.contains("..") || seg.contains("/") || seg.contains("\\")) {
            return null;
        }
        File dir = new File(getContext().getCacheDir(), "exports");
        return new File(dir, seg);
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public String getType(Uri uri) {
        String seg = uri.getLastPathSegment();
        if (seg != null && seg.endsWith(".apk")) {
            return "application/vnd.android.package-archive";
        }
        if (seg != null && seg.endsWith(".zip")) {
            return "application/zip";
        }
        return "application/octet-stream";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        File f = resolveFile(uri);
        if (f == null || !f.exists()) return null;
        String[] cols = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor mc = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = f.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = f.length();
            }
        }
        mc.addRow(row);
        return mc;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = resolveFile(uri);
        if (f == null || !f.exists()) {
            throw new FileNotFoundException("File not found: " + uri);
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] sa) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] sa) { return 0; }
}
