#!/bin/sh
# Builds the Google Play release the way docs/release.md describes, checks it, and keeps the result:
#
#     tools/release.sh
#     ARK_SPACE_TRACE_VERSION_CODE=2 ARK_SPACE_TRACE_VERSION_NAME=1.0.0 tools/release.sh
#
#   dist/<version>-<code>/ark-space-trace-<version>.aab   what is uploaded to Google Play
#   dist/<version>-<code>/ark-space-trace-<version>.apk   the same code as one file, for trying on a phone
#   dist/<version>-<code>/mapping.txt                     turns a crash report back into real names (also inside the .aab)
#   dist/<version>-<code>/SHA256SUMS
#
# It refuses to produce an unsigned build: signing must be set up first (docs/release.md, "Before the
# first upload"). Without the two variables the build keeps app/build.gradle.kts's defaults (code 1,
# 0.1.0). Google Play takes each versionCode once: every upload needs a higher one.
set -e
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/$(ls "$SDK/build-tools" | sort -V | tail -1)"
PKG=$(sed -n 's/^ark\.applicationId=//p' gradle.properties | tr -d '[:space:]')
CODE=$(printf '%s' "${ARK_SPACE_TRACE_VERSION_CODE:-1}" | tr -d '[:space:]')
VERSION=$(printf '%s' "${ARK_SPACE_TRACE_VERSION_NAME:-0.1.0}" | tr -d '[:space:]')
case "$CODE" in ''|*[!0-9]*) echo "ARK_SPACE_TRACE_VERSION_CODE must be a whole number: '$CODE'" >&2; exit 1;; esac
# -PrequireSigning: Gradle stops at once when it cannot find the upload key (app/build.gradle.kts).
ARGS="-PrequireSigning -Park.versionCode=$CODE -Park.versionName=$VERSION"
OUT="dist/$VERSION-$CODE"

echo "== ARK Space Trace $VERSION ($CODE), $PKG: checks"
./gradlew -q $ARGS :app:lintRelease :app:testDebugUnitTest \
  :orbit-core:test :catalog:test :pose:test :sky:test :learning:test

echo "== build"
./gradlew -q $ARGS :app:bundleRelease :app:assembleRelease :app:packageReleaseUniversalApk
AAB=app/build/outputs/bundle/release/app-release.aab
APK=app/build/outputs/apk/release/app-release.apk
UNIVERSAL=app/build/outputs/apk_from_bundle/release/app-release-universal.apk
MAPPING=app/build/outputs/mapping/release/mapping.txt

echo "== verify"
"$BT/apksigner" verify "$APK" || { echo "The APK is not signed." >&2; exit 1; }
jarsigner -verify "$AAB" | grep -q "jar verified" || { echo "The bundle is not signed." >&2; exit 1; }
# The bundle opens the way Google Play opens it: bundletool turned it into $UNIVERSAL above.
"$BT/apksigner" verify "$UNIVERSAL" || { echo "The APK made from the bundle does not verify." >&2; exit 1; }
"$BT/zipalign" -c -P 16 4 "$APK" || { echo "The APK is not aligned for 16 KB pages." >&2; exit 1; }
BADGING=$("$BT/aapt2" dump badging "$APK")
GOT_PKG=$(printf '%s\n' "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
GOT_CODE=$(printf '%s\n' "$BADGING" | sed -n "s/^package: .* versionCode='\([0-9]*\)'.*/\1/p")
GOT_NAME=$(printf '%s\n' "$BADGING" | sed -n "s/^package: .* versionName='\([^']*\)'.*/\1/p")
TARGET=$(printf '%s\n' "$BADGING" | sed -n "s/^targetSdkVersion:'\([0-9]*\)'.*/\1/p")
[ "$GOT_PKG" = "$PKG" ] || { echo "The APK's package is '$GOT_PKG', not $PKG." >&2; exit 1; }
case "$GOT_PKG" in com.example.*) echo "Google Play refuses com.example.* packages." >&2; exit 1;; esac
[ "$GOT_CODE" = "$CODE" ] || { echo "The APK's versionCode is '$GOT_CODE', not $CODE." >&2; exit 1; }
[ "$GOT_NAME" = "$VERSION" ] || { echo "The APK's versionName is '$GOT_NAME', not $VERSION." >&2; exit 1; }
# Google Play requires API 36 for new apps and updates since 2026-08-31.
[ "${TARGET:-0}" -ge 36 ] || { echo "targetSdk is $TARGET; Google Play requires 36 or higher." >&2; exit 1; }

# The permission list, exactly. The app is for children (Families policy): one more stops here, so that
# a library can never add location, an advertising id or a foreground service unseen.
# The three from AndroidManifest.xml, WorkManager's two, and androidx.core's own receiver guard.
WANT=$(mktemp); GOT=$(mktemp)
sort > "$WANT" <<EOF
android.permission.ACCESS_NETWORK_STATE
android.permission.CAMERA
android.permission.INTERNET
android.permission.RECEIVE_BOOT_COMPLETED
android.permission.WAKE_LOCK
$PKG.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
EOF
"$BT/aapt2" dump permissions "$APK" | sed -n "s/^uses-permission: name='\([^']*\)'.*/\1/p" | sort > "$GOT"
if ! cmp -s "$WANT" "$GOT"; then
  echo "The build's permissions are not the expected ones (< expected, > in the build):" >&2
  diff "$WANT" "$GOT" >&2; rm -f "$WANT" "$GOT"; exit 1
fi
rm -f "$WANT" "$GOT"

# 16 KB pages: every native library's LOAD segments must be aligned to 16 KB (Google Play checks this).
LIBS=$(mktemp -d)
unzip -q -o "$APK" 'lib/*' -d "$LIBS" 2>/dev/null || true
python3 -I - "$LIBS" <<'EOF' || { rm -rf "$LIBS"; echo "A native library is not aligned for 16 KB pages." >&2; exit 1; }
import pathlib, struct, sys
bad = []
for p in sorted(pathlib.Path(sys.argv[1]).rglob("*.so")):
    b = p.read_bytes()
    wide = b[4] == 2
    phoff = struct.unpack_from("<Q" if wide else "<I", b, 0x20 if wide else 0x1C)[0]
    size, count = struct.unpack_from("<HH", b, 0x36 if wide else 0x2A)
    for i in range(count):
        o = phoff + i * size
        if struct.unpack_from("<I", b, o)[0] == 1:
            align = struct.unpack_from("<Q", b, o + 48)[0] if wide else struct.unpack_from("<I", b, o + 28)[0]
            if align < 16384:
                bad.append(f"{p.relative_to(sys.argv[1])}: {align:#x}")
print("\n".join(bad), file=sys.stderr)
sys.exit(1 if bad else 0)
EOF
rm -rf "$LIBS"

mkdir -p "$OUT"
NAME="ark-space-trace-$VERSION"
rm -f "$OUT"/*
cp "$AAB" "$OUT/$NAME.aab"
cp "$APK" "$OUT/$NAME.apk"
cp "$MAPPING" "$OUT/mapping.txt"
(cd "$OUT" && shasum -a 256 "$NAME.aab" "$NAME.apk" mapping.txt > SHA256SUMS)
echo "== done: $OUT"
ls -l "$OUT" | awk 'NR > 1 { print "   " $5, $9 }'
echo "   signed by: $("$BT/apksigner" verify --print-certs "$APK" | sed -n 's/^Signer #1 certificate DN: //p')"
echo "   upload key SHA-256: $("$BT/apksigner" verify --print-certs "$APK" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')"
echo "   upload: $OUT/$NAME.aab"
echo "   try it on a phone: adb install -r $OUT/$NAME.apk"
