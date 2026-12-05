package com.buddyapps.adoff;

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
 * Minimal read-only ContentProvider for serving the downloaded update.apk to Android's package installer.
 */
public class ApkFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.buddyapps.adoff.apkprovider";
    public static final String APK_FILE_NAME = "update.apk";

    public static Uri getUpdateApkUri() {
        return Uri.parse("content://" + AUTHORITY + "/" + APK_FILE_NAME);
    }

    public static File getUpdateApkFile(android.content.Context context) {
        return new File(context.getCacheDir(), APK_FILE_NAME);
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (!("/" + APK_FILE_NAME).equals(uri.getPath()) || getContext() == null) {
            return null;
        }
        File f = getUpdateApkFile(getContext());
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = "toe3k-update.apk";
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = f.exists() ? f.length() : 0L;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        if (("/" + APK_FILE_NAME).equals(uri.getPath())) {
            return "application/vnd.android.package-archive";
        }
        return null;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!("/" + APK_FILE_NAME).equals(uri.getPath()) || getContext() == null) {
            throw new FileNotFoundException("Unknown URI: " + uri);
        }
        if (mode == null || !mode.contains("r") || mode.contains("w")) {
            throw new SecurityException("Read-only provider");
        }
        File f = getUpdateApkFile(getContext());
        if (!f.exists()) {
            throw new FileNotFoundException("APK not downloaded yet");
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
