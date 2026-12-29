#!/usr/bin/env bash
# Builds the ScratchDeck APK without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:?Set JAVA_HOME to JDK 17}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"
AAPT2="$BT/aapt2"
D8="$BT/d8"
ZIPALIGN="$BT/zipalign"
APKSIGNER="$BT/apksigner"
JAVAC="$JAVA_HOME/bin/javac"
KEYTOOL="$JAVA_HOME/bin/keytool"

SRC="$ROOT/app/src/main"
OUT="$ROOT/build"
DIST="$ROOT/dist"
NAME="ScratchDeck"
umask 077
KS="$OUT/local.p12"

mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"
rm -rf "$OUT/gen"/* "$OUT/classes"/* "$OUT/dex"/*

# 1. compile resources
"$AAPT2" compile --dir "$SRC/res" -o "$OUT/res.zip"

# 2. link resources + manifest, emit R.java
"$AAPT2" link \
  -o "$OUT/base.apk" \
  -I "$PLATFORM" \
  --manifest "$SRC/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  "$OUT/res.zip"
echo "[1/5] resources linked"

# 3. compile java
mapfile -d '' sources < <(find "$SRC/java" "$OUT/gen" -name '*.java' -print0)
"$JAVAC" --release 8 -encoding UTF-8 -Xlint:-options -cp "$PLATFORM" -d "$OUT/classes" "${sources[@]}"
echo "[2/5] java compiled (${#sources[@]} files)"

# 4. dex
mapfile -d '' classes < <(find "$OUT/classes" -name '*.class' -print0)
"$D8" --release --min-api 26 --lib "$PLATFORM" --output "$OUT/dex" "${classes[@]}"
echo "[3/5] dexed"

# 5. package: base.apk (resources.arsc stored uncompressed, 4-byte aligned) + classes.dex
python3 - "$OUT/base.apk" "$OUT/dex/classes.dex" "$OUT/unaligned.apk" <<'PY'
import sys, zipfile
base, dex, out = sys.argv[1:4]
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, "w") as zout:
    for info in zin.infolist():
        data = zin.read(info.filename)
        # resources.arsc must be STORED for targetSdk >= 30; align extra field to 4 bytes
        if info.filename == "resources.arsc":
            zi = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            zi.compress_type = zipfile.ZIP_STORED
            zi.external_attr = info.external_attr
            zout.writestr(zi, data)
        else:
            zout.writestr(info, data, compress_type=info.compress_type)
    zout.write(dex, "classes.dex", compress_type=zipfile.ZIP_DEFLATED)
PY
"$ZIPALIGN" -f -p 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"

# Local test identity. CI uses a fresh runner for each build.
if [[ ! -f "$KS" ]]; then
  python3 -c 'import secrets; print(secrets.token_hex(24))' > "$OUT/local.pass"
  "$KEYTOOL" -genkeypair -keystore "$KS" -storetype PKCS12 -storepass:file "$OUT/local.pass" \
    -alias scratchdeck -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=ScratchDeck Preview"
fi
"$APKSIGNER" sign --ks "$KS" --ks-pass "file:$OUT/local.pass" --ks-key-alias scratchdeck \
  --out "$DIST/$NAME.apk" "$OUT/aligned.apk"
"$APKSIGNER" verify --verbose --print-certs "$DIST/$NAME.apk"
echo "[4/5] signature verified"
"$ZIPALIGN" -c -p 4 "$DIST/$NAME.apk"
echo "[5/5] $DIST/$NAME.apk"
