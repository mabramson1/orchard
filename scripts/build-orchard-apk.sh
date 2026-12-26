#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later

# Builds Orchard (this fork) into build/apk/orchard.apk on Linux, with no Mac.
#
# The parts of the app that only a Mac with Xcode can build (ikernel, the GPU host and its
# libraries, the Mesa drivers and hooks, fwprep, the iOS-side daemons and bundles) come
# unchanged from the upstream iDroid APK named by UPSTREAM_APK. What this fork changes is the
# Android app (app/: Java, resources, manifest) and the display library (app/jni/display.c and
# video.c, whose JNI names carry the Java package), and those are built here.
#
# The Java side must match the native side, so the upstream APK must be the build of the
# upstream commit this branch is on: orchard/UPSTREAM names it (line 1 the release tag, line 2
# the commit, line 3 the APK's SHA-256), and the APK's assets/revision.txt must say the same.
#
# Environment: ANDROID_HOME (build-tools, platforms/android-36), ANDROID_NDK, UPSTREAM_APK,
# optional VERSION_NAME / VERSION_CODE, KEYSTORE / KS_PASS / KEY_ALIAS / KEY_PASS.
set -e
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:?ANDROID_HOME}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
JAR="$SDK/platforms/android-37.0/android.jar"  # what upstream compiles against (scripts/build-apk.sh)
NDK="${ANDROID_NDK:?ANDROID_NDK}"
UP="$(realpath "${UPSTREAM_APK:?UPSTREAM_APK: the upstream iDroid APK}")"
O=build/apk

COMMIT=$(sed -n 2p orchard/UPSTREAM)
WANT_SHA=$(sed -n 3p orchard/UPSTREAM)
GOT_SHA=$(sha256sum "$UP" | cut -d' ' -f1)
[ "$GOT_SHA" = "$WANT_SHA" ] || { echo "build-orchard-apk.sh: $UP is not the APK orchard/UPSTREAM names ($GOT_SHA)" >&2; exit 1; }
REV=$(unzip -p "$UP" assets/revision.txt | tr -d '\r\n')
[ "$REV" = "$COMMIT" ] || { echo "build-orchard-apk.sh: the APK was built from $REV, not $COMMIT" >&2; exit 1; }
if git rev-parse -q --verify "$COMMIT^{commit}" >/dev/null 2>&1; then
  git merge-base --is-ancestor "$COMMIT" HEAD || { echo "build-orchard-apk.sh: this branch is not on $COMMIT" >&2; exit 1; }
fi

: "${VERSION_NAME:=$(git describe --tags --match 'orchard-*' --dirty 2>/dev/null | sed 's/^orchard-//')}"
: "${VERSION_NAME:=0.0-unknown}"
: "${VERSION_CODE:=$(git rev-list --count HEAD 2>/dev/null || echo 1)}"

rm -rf "$O" && mkdir -p "$O/classes" "$O/hidden-classes" "$O/dex" "$O/gen" "$O/up"
"$BT/aapt2" compile --dir app/res -o "$O/res.zip"
# Debuggable like upstream's build: run-as needs it, and it is what upstream tests.
"$BT/aapt2" link --debug-mode -o "$O/base.apk" -I "$JAR" --manifest app/AndroidManifest.xml --java "$O/gen" \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" "$O/res.zip"
if [ -d app/hidden-api ]; then
  javac --release 8 -Xlint:-options -nowarn -cp "$JAR" -d "$O/hidden-classes" $(find app/hidden-api -name '*.java')
fi
CP="$JAR:$O/hidden-classes"
for rj in app/libs/runtime/*.jar; do [ -f "$rj" ] && CP="$CP:$rj"; done
javac --release 8 -Xlint:-options -nowarn -cp "$CP" -d "$O/classes" $(find app/src "$O/gen" -name '*.java')
find "$O/classes" -name '*.class' > "$O/dex-args.txt"
for rj in app/libs/runtime/*.jar; do [ -f "$rj" ] && printf '%s\n' "$rj" >> "$O/dex-args.txt"; done
"$BT/d8" --lib "$JAR" --min-api 26 --output "$O/dex" "@$O/dex-args.txt"
(cd "$O/dex" && zip -q -j ../base.apk classes.dex)

# The upstream native libraries and assets, except the library this fork builds itself.
(cd "$O/up" && unzip -q "$UP" 'lib/*' 'assets/*')
CC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
"$CC" -O2 -Wall -Wextra -shared -fPIC -o "$O/up/lib/arm64-v8a/libidroidpanel.so" app/jni/display.c app/jni/video.c \
  -landroid -lnativewindow -llog -ldl
(cd "$O/up" && zip -q -r ../base.apk lib assets)  # compressed, as upstream packs them (extractNativeLibs)

"$BT/zipalign" -f -p 4 "$O/base.apk" "$O/aligned.apk"
KS="${KEYSTORE:-build/orchard.keystore}"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass "${KS_PASS:-android}" -keypass "${KEY_PASS:-android}" \
  -alias "${KEY_ALIAS:-orchard}" -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Orchard" >/dev/null 2>&1
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:${KS_PASS:-android}" --key-pass "pass:${KEY_PASS:-android}" \
  --ks-key-alias "${KEY_ALIAS:-orchard}" --out "$O/orchard.apk" "$O/aligned.apk"
"$BT/apksigner" verify "$O/orchard.apk"
ls -l "$O/orchard.apk"
echo "build-orchard-apk.sh: version $VERSION_NAME ($VERSION_CODE), upstream $COMMIT"
