// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * iOS's files, from Android's side. iOS's whole file system is in this app's storage (the
 * phone's home, root/), so files can be put in and taken out directly:
 *
 * - On My iPhone, the Files app's local storage, is the app-group container whose metadata
 *   names group.com.apple.FileProvider.LocalStorage, under
 *   /private/var/mobile/Containers/Shared/AppGroup/UUID/File Provider Storage. Its UUID is
 *   made on the system's first need of it, so it is found by reading each group's metadata.
 *   Files sent from Android go into its folder "From Android".
 * - Photos' originals and screenshots are in /private/var/mobile/Media/DCIM.
 *
 * Everything here reads or writes only below those two roots (inside()).
 */
final class IosFiles {
    static final String INBOX = "From Android";
    private static final String GROUP = "group.com.apple.FileProvider.LocalStorage";
    private static final String METADATA = ".com.apple.mobile_container_manager.metadata.plist";

    private IosFiles() {}

    static File root(Context c) {
        return new File(Device.PHONE.home(c), "root");
    }

    /** On My iPhone's folder, or null if iOS has not made it yet (it does when Files first opens). */
    static File onMyPhone(Context c) {
        File groups = new File(root(c), "private/var/mobile/Containers/Shared/AppGroup");
        File[] all = groups.listFiles();
        if (all == null) return null;
        byte[] want = GROUP.getBytes(StandardCharsets.US_ASCII);
        for (File g : all) {
            File meta = new File(g, METADATA);
            if (!meta.isFile() || meta.length() > 1 << 20) continue;
            try (InputStream in = new FileInputStream(meta)) {
                byte[] b = new byte[(int) meta.length()];
                int n = 0;
                for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
                if (contains(b, n, want)) {
                    File storage = new File(g, "File Provider Storage");
                    return storage.isDirectory() ? storage : null;
                }
            } catch (IOException ignored) { }
        }
        return null;
    }

    /** Photos' originals and screenshots, or null before iOS has any. */
    static File photos(Context c) {
        File d = new File(root(c), "private/var/mobile/Media/DCIM");
        return d.isDirectory() ? d : null;
    }

    /** Is `f` one of iOS's files that this app shows (under On My iPhone or DCIM)? */
    static boolean inside(Context c, File f) {
        try {
            String p = f.getCanonicalPath();
            for (File base : new File[] {onMyPhone(c), photos(c)}) {
                if (base == null) continue;
                String b = base.getCanonicalPath();
                if (p.equals(b) || p.startsWith(b + "/")) return true;
            }
        } catch (IOException ignored) { }
        return false;
    }

    private static boolean contains(byte[] hay, int n, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= n; i++) {
            for (int j = 0; j < needle.length; j++) if (hay[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }

    /**
     * Copies what `uri` holds into `dir` under its own name (made unique: "name 2.ext"), first
     * as a hidden part file so iOS never sees half of it. The new file, or an IOException.
     */
    static File copyIn(Context c, Uri uri, File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir.getName());
        String name = clean(displayName(c, uri));
        File out = unique(dir, name);
        File part = new File(dir, "." + out.getName() + ".part");
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             OutputStream o = new FileOutputStream(part)) {
            if (in == null) throw new IOException("nothing to read");
            byte[] buf = new byte[1 << 16];
            for (int r; (r = in.read(buf)) > 0; ) o.write(buf, 0, r);
        } catch (IOException | RuntimeException e) {
            part.delete();
            throw e instanceof IOException ? (IOException) e : new IOException(e.getMessage(), e);
        }
        if (!part.renameTo(out)) {
            part.delete();
            throw new IOException("cannot finish " + out.getName());
        }
        out.setReadable(true, false);
        return out;
    }

    static String displayName(Context c, Uri uri) {
        if ("file".equals(uri.getScheme())) return uri.getLastPathSegment();
        try (Cursor cur = c.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) return cur.getString(0);
        } catch (RuntimeException ignored) { }
        String type = c.getContentResolver().getType(uri);
        String ext = type == null ? null : MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
        return "File" + (ext != null ? "." + ext : "");
    }

    /** A name iOS and Android both take: no slashes, not hidden, not empty, not too long. */
    static String clean(String name) {
        if (name == null) name = "";
        name = name.replace('/', '_').replace('\0', '_').trim();
        while (name.startsWith(".")) name = name.substring(1);
        if (name.isEmpty()) name = "File";
        if (name.getBytes(StandardCharsets.UTF_8).length > 200) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 && name.length() - dot <= 10 ? name.substring(dot) : "";
            name = name.substring(0, Math.min(name.length(), 120 - ext.length())) + ext;
        }
        return name;
    }

    static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 2; ; i++) {
            f = new File(dir, base + " " + i + ext);
            if (!f.exists()) return f;
        }
    }

    static String mime(File f) {
        String name = f.getName();
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if ("heic".equals(ext)) return "image/heic";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        return m != null ? m : "application/octet-stream";
    }
}
