#!/bin/bash
# Compila o APK do Um! Mentiroso (v1.0) sem Gradle: javac + aapt2 + d8 + apksigner.
#
# Pré-requisitos:
#   - JDK 17 (variável JAVA_HOME a apontar para ele, ou javac/java no PATH)
#   - Android SDK com build-tools 34.0.0 e platform android-34
#     (variável ANDROID_HOME, ou ANDROID_SDK_ROOT, a apontar para o SDK)
#   - Python 3 com Pillow (pip install Pillow), para gerar o ícone
#
# O APK final (assinado com chave de debug gerada localmente) fica em
# build/um-mentiroso.apk, ao lado deste script.
set -euo pipefail

APP="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT="$APP/build"

if [ -n "${JAVA_HOME:-}" ]; then
  JAVAC="$JAVA_HOME/bin/javac"
  JAVA="$JAVA_HOME/bin/java"
  KEYTOOL="$JAVA_HOME/bin/keytool"
else
  JAVAC="$(command -v javac || true)"
  JAVA="$(command -v java || true)"
  KEYTOOL="$(command -v keytool || true)"
  if [ -z "$JAVAC" ] || [ -z "$JAVA" ]; then
    echo "Erro: define JAVA_HOME (JDK 17) ou põe javac/java no PATH." >&2
    exit 1
  fi
fi

ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$ANDROID_HOME" ]; then
  echo "Erro: define ANDROID_HOME (ou ANDROID_SDK_ROOT) para o Android SDK." >&2
  exit 1
fi
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
if [ ! -f "$ANDROID_JAR" ] || [ ! -x "$BT/aapt2" ]; then
  echo "Erro: faltam build-tools 34.0.0 e/ou platform android-34 em $ANDROID_HOME." >&2
  exit 1
fi

mkdir -p "$OUT"

# 0. Testes do motor de regras na JVM (falha o build se falharem)
mkdir -p "$OUT/test-classes"
"$JAVAC" -encoding UTF-8 -d "$OUT/test-classes" \
  "$APP/src/pt/marcio/ummentiroso/Card.java" \
  "$APP/src/pt/marcio/ummentiroso/GameEngine.java" \
  "$APP/test/pt/marcio/ummentiroso/TestMain.java"
"$JAVA" -cp "$OUT/test-classes" pt.marcio.ummentiroso.TestMain

rm -rf "$OUT/classes" "$OUT/dex"
mkdir -p "$OUT/classes" "$OUT/dex"

# 1. Ícone (gera os PNG em res/mipmap-* e assets/, não versionados)
python3 "$APP/make_icon.py"

# 2. Recursos
"$BT/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" \
  --min-sdk-version 24 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name 1.0 \
  "$OUT/res.zip"

# 3. Java -> dex
find "$APP/src" -name '*.java' > "$OUT/sources.txt"
"$JAVAC" -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$ANDROID_JAR" \
  -d "$OUT/classes" \
  @"$OUT/sources.txt"
(cd "$OUT/classes" && find . -name '*.class' | sed 's|^\./||') > "$OUT/classes.txt"
CLASS_FILES=()
while IFS= read -r f; do CLASS_FILES+=("$OUT/classes/$f"); done < "$OUT/classes.txt"
"$BT/d8" --lib "$ANDROID_JAR" --min-api 24 \
  --output "$OUT/dex" \
  "${CLASS_FILES[@]}"
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT/dex" && zip -q "$OUT/with-dex.apk" classes.dex)

# 4. Alinhar e assinar (debug, instalável)
"$BT/zipalign" -f 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"
if [ ! -f "$APP/debug.keystore" ]; then
  "$KEYTOOL" -genkeypair -v \
    -keystore "$APP/debug.keystore" \
    -storepass android -keypass android \
    -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=PT"
fi
"$BT/apksigner" sign \
  --ks "$APP/debug.keystore" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "$OUT/um-mentiroso.apk" \
  "$OUT/aligned.apk"

echo "APK built: $OUT/um-mentiroso.apk"
