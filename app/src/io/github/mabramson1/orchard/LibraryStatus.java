// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.mabramson1.orchard;

import android.content.Context;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What iOS's installer said about the library's apps. Each IPA the library hands over is
 * named BUNDLE__VERSION.ipa (LibraryDownloads), and the installer's job list (InstallJobs)
 * keeps that name with the job's stage, so the library can tell installed from failed from
 * still going, per app, and which version is really on iOS. Jobs are read newest first.
 */
final class LibraryStatus {
    /** One app's latest job, and the newest version whose job ended installed. */
    static final class Entry {
        String stage, detail, version, installed;

        boolean busy() {
            switch (stage) {
                case "queued": case "unpacking": case "waiting": case "installing": return true;
                default: return false;
            }
        }

        boolean failed() {
            switch (stage) {
                case "failed": case "invalid": case "unpack_failed": case "interrupted": return true;
                default: return false;
            }
        }
    }

    private final Map<String, Entry> byBundle = new HashMap<>();

    private LibraryStatus() {}

    /** Reads the installer's jobs for these apps (file reads only: a few small files). */
    static LibraryStatus read(Context c, List<AppSources.App> apps) {
        LibraryStatus s = new LibraryStatus();
        Device d = Device.current(c);
        if (!d.ios()) return s;
        List<InstallJobs.Job> jobs = new InstallJobs(d.home(c)).list();
        for (AppSources.App a : apps) {
            String prefix = LibraryDownloads.safe(a.bundleId) + LibraryDownloads.SEPARATOR;
            for (InstallJobs.Job j : jobs) {
                if (!j.name.startsWith(prefix) || !j.name.endsWith(".ipa")) continue;
                String version = j.name.substring(prefix.length(), j.name.length() - 4);
                Entry e = s.byBundle.get(a.bundleId);
                if (e == null) {
                    e = new Entry();
                    e.stage = j.stage;
                    e.detail = j.detail;
                    e.version = version;
                    s.byBundle.put(a.bundleId, e);
                }
                if (e.installed == null && ("installed".equals(j.stage) || "restored".equals(j.stage))) {
                    e.installed = version;
                }
            }
        }
        return s;
    }

    Entry get(String bundleId) {
        return byBundle.get(bundleId);
    }

    /**
     * The version on iOS as far as the library knows: the newest one the installer reported
     * installed, or else the one last sent (its job may be gone from the list), or null.
     * Versions in job names are made file-safe; a source's own version is compared after
     * the same cleaning (sameVersion).
     */
    String installed(Context c, String bundleId) {
        Entry e = byBundle.get(bundleId);
        if (e != null && e.installed != null) return e.installed;
        return AppSources.sentVersion(c, bundleId);
    }

    static String clean(String version) {
        return LibraryDownloads.safe(version);
    }
}
