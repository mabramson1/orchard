// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;
import android.content.SharedPreferences;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Orchard's automatic clipboard sync (Settings › Apps and files › Clipboard): its setting, and
 * what it remembers so as not to send a text back where it came from. It keeps no text: only
 * a digest of the last text synced either way, and the time of the Android clip last looked
 * at (ClipDescription.getTimestamp), so an unchanged clipboard is not even read.
 * GuestClipboard does the moving.
 */
final class ClipboardSync {
    private static final String PREFS = "orchard-clipboard", ON = "auto", LAST = "last", SEEN = "seen";

    private ClipboardSync() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean(ON, false);
    }

    static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean(ON, on).apply();
    }

    /** A text has gone one way or the other: it is the one both sides now hold. */
    static void sent(Context c, String text) {
        prefs(c).edit().putString(LAST, digest(text)).apply();
    }

    static boolean isLast(Context c, String text) {
        return digest(text).equals(prefs(c).getString(LAST, ""));
    }

    /** Is the Android clip with this timestamp one not looked at yet? */
    static boolean newOnAndroid(Context c, long timestamp) {
        return timestamp != prefs(c).getLong(SEEN, Long.MIN_VALUE);
    }

    static void seenOnAndroid(Context c, long timestamp) {
        prefs(c).edit().putLong(SEEN, timestamp).apply();
    }

    private static String digest(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 12; i++) hex.append(String.format(java.util.Locale.ROOT, "%02x", d[i]));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(text.hashCode());
        }
    }
}
