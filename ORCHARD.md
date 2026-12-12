# Orchard

Orchard is a personal fork of [iDroid](https://github.com/tiann/iDroid) (GPL-3.0-or-later).
It has its own name, icon and Android package (`io.github.mabramson1.orchard`), as iDroid's
[TRADEMARKS.md](TRADEMARKS.md) asks of a changed version. It installs beside iDroid, not
over it, and keeps its own iOS system: the first run downloads the firmware from Apple's
servers again (about 11 GB), the same way iDroid does.

## What it adds

- **App Library** (Settings → App Library, or long-press the icon). Lets you browse apps from
  AltStore-format sources that developers publish (UTM and Provenance are added by default; you
  can add your own). Tap to download and install. Apps with a newer version than the one you
  installed from here are listed first, with an "Update all" button. You can also install an
  IPA from a direct link. Downloads go through Android's DownloadManager, so they keep running
  with the library closed; if the library is closed when a download finishes, a notification
  installs it when tapped. Apps must be unencrypted IPAs: copies from Apple's App Store are
  FairPlay-encrypted and do not run in iDroid or Orchard.
- **App Library, round 2.** App icons. Install status comes from iOS's own installer, so a row
  shows installed, installing or failed and why, and updates compare against what is really on
  iOS. When a source lists a SHA-256 for a version, the download is checked against it, and a file
  that fails is deleted. A daily background check posts one notification when apps you installed
  have new versions (it can be turned off in the library).
- **Files between Android and iOS.** "Send to iOS" is in Android's share sheet: anything
  shared lands in iOS's Files app under On My iPhone › From Android. **iOS Files** (Settings, or
  long-press the icon) browses On My iPhone and iOS's photos and screenshots from Android. Any
  file can be shared to an Android app or saved to Downloads › iOS, and + copies files in.
  Everything stays within those two folders (IosFiles, IosFileProvider).
- **Keep iOS running** (Speed, opt-in). A foreground service with a notification, so Android
  neither freezes nor kills iOS when you switch apps. Coming back is instant, and iOS's sound
  keeps playing while you're away. "Shut down iOS" in the notification powers it off.
- **From inside iOS.** The quick-actions panel has App Library and Speed buttons.
- **Speed** (Settings → Speed). Shows whether iOS is drawing on the GPU or the CPU, which
  driver it uses, frames per second, heat and battery saver. Settings: drawing quality (2× or
  3×), a frame-rate cap (60/90/120 Hz or the screen's own rate), and an opt-in to try Mesa
  Turnip on Adreno GPUs. There is a "Restart iOS now" row to apply them, plus tips for the phone.
- **Speed readout.** An optional pill over iOS showing frames per second, GPU or CPU, and heat.
- **Driver choice sticks.** Turning Turnip off puts the phone's own driver first again, even if
  Turnip was the last driver that worked.
- **Upstream watch.** About shows the iDroid release Orchard is built on, and says so when
  iDroid has released a newer one.
- **Galaxy S24 Ultra profile.** On first start on an SM-S928* phone, iOS draws at 2× unless you
  chose otherwise. Much of iOS's drawing here is done on the CPU (RenderBox and Core Graphics
  rasterize in software), so 2× costs about 4/9 of what 3× does.
- **Its own releases.** `.github/workflows/orchard-apk.yml` builds the APK on a plain Linux
  runner, and the app's update check (`UpdateCheck.REPO`) looks at this fork's releases.

## How it is built

The Android app (`app/`: Java, resources, manifest) and its display library (`app/jni/display.c`)
are built from this source. Everything else comes unchanged from the upstream release APK
named in `orchard/UPSTREAM_TAG`, which is checked against `orchard/UPSTREAM_SHA256`. That covers
ikernel, the GPU host and library, Turnip, fwprep, the iOS-side daemons and the Metal bundles,
which need a Mac with Xcode to build. `app/` therefore has to stay on the same upstream release
as the APK it takes them from.

```sh
ANDROID_HOME=… ANDROID_NDK=… UPSTREAM_APK=iDroid-v0.6.apk scripts/build-orchard-apk.sh
```

Releases: push a tag `v0.6.N`. The workflow signs with the `ORCHARD_KEYSTORE` (base64 of a
PKCS12 keystore) and `ORCHARD_KS_PASS` repository secrets, so each release installs over the last.

## Following upstream

When iDroid releases a new version:

1. Merge its tag into the `orchard` branch.
2. Rename again anything new under `dev.idroid.panel`.
3. Update `orchard/UPSTREAM_TAG` and `orchard/UPSTREAM_SHA256`.
4. Tag `vX.Y.1`.

Upstream's own workflows were removed here: they need Apple build machines and upstream's secrets.
