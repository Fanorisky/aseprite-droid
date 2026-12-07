// Aseprite
// Copyright (C) 2026  Igara Studio S.A.
//
// This program is distributed under the terms of
// the End-User License Agreement for Aseprite.

package org.aseprite.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.UUID;

// Grants another application read access to one explicitly shared file.
public final class AsepriteFileProvider extends ContentProvider {
    static Uri uriForFile(Context context, File file) throws IOException {
        File canonical = file.getCanonicalFile();
        if (!canonical.isFile() || !isAppFile(context, canonical))
            throw new IOException("Only files saved by Aseprite can be shared");
        String token = UUID.randomUUID().toString();
        if (!context.getSharedPreferences("shared-files", Context.MODE_PRIVATE).edit()
                .putString(token, canonical.getPath()).commit())
            throw new IOException("Cannot prepare the file for sharing");
        return new Uri.Builder().scheme("content")
            .authority(context.getPackageName() + ".files")
            .appendPath(token).appendPath(canonical.getName()).build();
    }

    private static boolean isAppFile(Context context, File file) throws IOException {
        String path = file.getCanonicalPath();
        File[] roots = {context.getFilesDir(), context.getCacheDir(),
                        context.getExternalFilesDir(null), context.getExternalCacheDir()};
        for (File root : roots) {
            if (root != null && path.startsWith(root.getCanonicalPath() + File.separator))
                return true;
        }
        return false;
    }

    private File fileForUri(Uri uri) throws FileNotFoundException {
        if (uri.getPathSegments().size() != 2)
            throw new FileNotFoundException("Unknown shared file");
        String path = getContext().getSharedPreferences("shared-files", Context.MODE_PRIVATE)
            .getString(uri.getPathSegments().get(0), null);
        if (path == null)
            throw new FileNotFoundException("The file is no longer shared");
        try {
            File file = new File(path).getCanonicalFile();
            if (!file.isFile() || !isAppFile(getContext(), file))
                throw new FileNotFoundException("The shared file is unavailable");
            return file;
        }
        catch (IOException ex) {
            throw new FileNotFoundException(ex.getMessage());
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode))
            throw new FileNotFoundException("Shared files are read-only");
        return ParcelFileDescriptor.open(fileForUri(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        try {
            File file = fileForUri(uri);
            String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
            MatrixCursor cursor = new MatrixCursor(columns, 1);
            Object[] row = new Object[columns.length];
            for (int i = 0; i < columns.length; ++i) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i]))
                    row[i] = file.getName();
                else if (OpenableColumns.SIZE.equals(columns[i]))
                    row[i] = file.length();
            }
            cursor.addRow(row);
            return cursor;
        }
        catch (FileNotFoundException ex) {
            return null;
        }
    }

    @Override
    public String getType(Uri uri) {
        try {
            return AsepriteActivity.mimeForName(fileForUri(uri).getName());
        }
        catch (FileNotFoundException ex) {
            return null;
        }
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Shared files are read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Shared files are read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Shared files are read-only");
    }
}
