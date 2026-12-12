#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later

# Builds Orchard (this fork) into build/apk/orchard.apk on Linux, with no Mac.
#
# The parts of the app that only a Mac with Xcode can build (ikernel, the GPU host and its
# library, Turnip, fwprep, the iOS-side daemons, the Metal bundles, the speaker driver, the
# camera provider, Clip) are taken unchanged from the upstream iDroid release APK named by
# UPSTREAM_APK. What this fork changes is the Android app itself (app/: Java, resources,
# manifest) and the display library (app/jni/display.c, whose JNI names carry the Java
# package), and those are built here.
#
# The Java side must match the upstream native side, so the fork's app/ is kept on the
# same upstream release as UPSTREAM_TAG (.github/workflows/orchard-apk.yml downloads it).
#
# Environment: ANDROID_HOME (build-tools, platforms/android-36), ANDROID_NDK, UPSTREAM_APK,
# optional VERSION_NAME / VERSION_CODE, KEYSTORE / KS_PASS / KEY_ALIAS / KEY_PASS.
set -e
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:?ANDROID_HOME}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
JAR="$SDK/platforms/android-36/android.jar"
NDK="${ANDROID_NDK:?ANDROID_NDK}"
UP="${UPSTREAM_APK:?UPSTREAM_APK: the upstream iDroid release APK}"
O=build/apk
: "${VERSION_NAME:=$(git describe --tags --match 'v[0-9]*' --dirty 2>/dev/null | sed 's/^v//')}"
: "${VERSION_NAME:=0.0-unknown}"
: "${VERSION_CODE:=$(git rev-list --count HEAD 2>/dev/null || echo 1)}"

# The app must be the upstream release whose native parts it takes (UpstreamCheck.BASE).
BASE=$(sed -n 's/.*static final String BASE = "\([^"]*\)".*/\1/p' app/src/io/github/mabramson1/orchard/UpstreamCheck.java)
if [ -f orchard/UPSTREAM_TAG ] && [ "v$BASE" != "$(cat orchard/UPSTREAM_TAG)" ]; then
  echo "build-orchard-apk.sh: UpstreamCheck.BASE ($BASE) is not orchard/UPSTREAM_TAG ($(cat orchard/UPSTREAM_TAG))" >&2
  exit 1
fi

rm -rf "$O" && mkdir -p "$O/classes" "$O/dex" "$O/gen" "$O/up"
"$BT/aapt2" compile --dir app/res -o "$O/res.zip"
# Debuggable like upstream's build (run-as needs it, and it is what upstream tests). DEBUGGABLE=0
# makes a non-debuggable build, whose Java code ART compiles fully; untested on a device.
DEBUG_FLAG="--debug-mode"
[ "${DEBUGGABLE:-1}" = 0 ] && DEBUG_FLAG=""
"$BT/aapt2" link $DEBUG_FLAG -o "$O/base.apk" -I "$JAR" --manifest app/AndroidManifest.xml --java "$O/gen" \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" "$O/res.zip"
javac --release 8 -Xlint:-options -nowarn -cp "$JAR" -d "$O/classes" $(find app/src "$O/gen" -name '*.java')
"$BT/d8" --release --lib "$JAR" --min-api 26 --output "$O/dex" $(find "$O/classes" -name '*.class')
(cd "$O/dex" && zip -q -j ../base.apk classes.dex)

# The upstream native libraries and assets, except what this fork builds itself.
(cd "$O/up" && unzip -q "$(cd - >/dev/null; realpath "$UP")" 'lib/*' 'assets/*')
CC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
"$CC" -O2 -Wall -Wextra -shared -fPIC -o "$O/up/lib/arm64-v8a/libidroidpanel.so" app/jni/display.c \
  -landroid -lnativewindow -llog -ldl
cp LICENSE "$O/up/assets/LICENSE"
# Native libraries uncompressed (the manifest extracts them; -0 keeps the install fast).
(cd "$O/up" && zip -q -0 -r ../base.apk lib && zip -q -r ../base.apk assets)

"$BT/zipalign" -f -p 4 "$O/base.apk" "$O/aligned.apk"
KS="${KEYSTORE:-build/orchard.keystore}"
[ -f "$KS" ] || keytool -genkeypair -keystore "$KS" -storepass "${KS_PASS:-android}" -keypass "${KEY_PASS:-android}" \
  -alias "${KEY_ALIAS:-orchard}" -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Orchard" >/dev/null 2>&1
"$BT/apksigner" sign --ks "$KS" --ks-pass "pass:${KS_PASS:-android}" --key-pass "pass:${KEY_PASS:-android}" \
  --ks-key-alias "${KEY_ALIAS:-orchard}" --out "$O/orchard.apk" "$O/aligned.apk"
"$BT/apksigner" verify "$O/orchard.apk"
ls -l "$O/orchard.apk"
echo "build-orchard-apk.sh: version $VERSION_NAME ($VERSION_CODE)"
