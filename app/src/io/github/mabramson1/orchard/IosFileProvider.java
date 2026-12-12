// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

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
 * iOS's files (IosFiles: On My iPhone and Photos' DCIM) to an app they are shared with from
 * IosFilesActivity: read-only, only to an app the share's intent grants, never anything
 * outside those two folders. Not exported.
 *
 * content://AUTHORITY/f/PATH, PATH being the file's path under iOS's root.
 */
public final class IosFileProvider extends ContentProvider {
    static final String AUTHORITY = "io.github.mabramson1.orchard.iosfiles";

    static Uri uri(android.content.Context c, File f) {
        String root = IosFiles.root(c).getAbsolutePath();
        String rel = f.getAbsolutePath().substring(root.length() + 1);
        Uri.Builder b = new Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("f");
        for (String part : rel.split("/")) b.appendPath(part);
        return b.build();
    }

    private File file(Uri uri) throws FileNotFoundException {
        java.util.List<String> parts = uri.getPathSegments();
        if (parts.size() < 2 || !"f".equals(parts.get(0))) throw new FileNotFoundException(String.valueOf(uri));
        File f = IosFiles.root(getContext());
        for (int i = 1; i < parts.size(); i++) {
            String p = parts.get(i);
            if (p.isEmpty() || p.equals(".") || p.equals("..") || p.contains("/")) throw new FileNotFoundException(String.valueOf(uri));
            f = new File(f, p);
        }
        if (!f.isFile() || !IosFiles.inside(getContext(), f)) throw new FileNotFoundException(String.valueOf(uri));
        return f;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        try {
            return IosFiles.mime(file(uri));
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("read-only: " + uri);
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        File f;
        try {
            f = file(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] cols = projection != null ? projection : new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        c.addRow(row);
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
