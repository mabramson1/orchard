# Orchard

Orchard is a personal fork of [iDroid](https://github.com/tiann/iDroid) (GPL-3.0-or-later).
It has its own name, icon and Android package (`io.github.mabramson1.orchard`), as iDroid's
[TRADEMARKS.md](TRADEMARKS.md) asks of a changed version. It installs beside iDroid, not over
it.

## What it is built on

The `orchard-beta` branch is upstream's `main` at the commit named in `orchard/UPSTREAM`
(35c6edf, 26 December 2026: every merged upstream change since v0.12.0, including #4766, which
iAuth's sign-out needs), plus the changes below. Everything upstream does is here, including
keeping iOS running in the background, the performance overlay, Send to iOS and the iOS files
provider, the refresh-rate and GPU-driver settings, Auto display sizing, Sileo and tweak
injection. Orchard's own versions of those (on the old `orchard` branch, based on v0.6) were
dropped in favour of upstream's.

## What it adds

- **App Library** (Settings, quick actions inside iOS, or long-press the icon). Browses apps from
  AltStore-format sources that developers publish (UTM and Provenance by default; you can add
  your own), with icons, search, one-tap download and install through Android's DownloadManager
  and the IPA installer, and install from a link. Install status (installed, installing, failed
  and why) comes from iOS's installer jobs. A version is checked against its SHA-256 when the
  source lists one. A daily background check lists updates for apps installed from here. Apps
  must be unencrypted IPAs: App Store copies are FairPlay-encrypted.
- **Upstream watch.** About shows the iDroid release Orchard is built on, and says when iDroid
  has released a newer one.
- **Its own name, icon and boot picture.** The update check points at this fork's releases.

## How it is built

The Android app (`app/`) and its display library (`app/jni/display.c`, `video.c`) are built from
this source. Everything else comes unchanged from the upstream APK that `orchard/UPSTREAM` names:
line 1 is its release tag, line 2 its commit and line 3 its SHA-256. The build script checks the
APK's hash and that its `assets/revision.txt` is that commit, so the Java code always matches the
native code.

```sh
ANDROID_HOME=… ANDROID_NDK=… UPSTREAM_APK=iDroid-beta.apk scripts/build-orchard-apk.sh
```

Android platform 37.0, build-tools 36.1, NDK r29. Releases: tag `orchard-X.Y.Z`. The workflow
signs with the `ORCHARD_KEYSTORE` and `ORCHARD_KS_PASS` secrets. Upstream's `beta` APK is
replaced at every upstream change, so CI's download fails its hash check once upstream moves on.
That's by design: rebase, update `orchard/UPSTREAM`, rebuild.

## Following upstream

1. Start from upstream's new commit or release.
2. Rename `dev.idroid.panel` to `io.github.mabramson1.orchard` (paths, sources, JNI names in
   `app/jni`), and rename user-facing "iDroid" to "Orchard" except "iDroid Assistant", "iDroid
   Clip" and "iDroid Apple Auth".
3. Put back the files and edits listed above.
4. Update `orchard/UPSTREAM`.

Upstream's own workflows are removed here: they need Apple build machines and upstream's secrets.
