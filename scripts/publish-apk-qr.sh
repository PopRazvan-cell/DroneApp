#!/usr/bin/env bash
# Construiește APK-ul debug cu cheia DJI reală, îl urcă în DroneWeb și generează
# un cod QR pentru instalare directă pe telefon.
# Utilizare: scripts/publish-apk-qr.sh [--use-existing]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

# În acest mediu, Docker vede workspace-ul ca /opt/DroneApp și SDK-ul ca
# /opt/android-sdk, chiar dacă shell-ul rulează în /projects/...; permitem
# suprascrierea prin variabile de mediu dacă se schimbă mediul.
DOCKER_ROOT="${DRONEAPP_DOCKER_ROOT:-}"
if [ -z "$DOCKER_ROOT" ]; then
    DOCKER_ROOT="$ROOT"
    if ! docker run --rm --entrypoint sh -v "$DOCKER_ROOT":/check:ro alpine:3.20 -c 'test -f /check/gradlew' >/dev/null 2>&1; then
        DOCKER_ROOT="/opt/DroneApp"
    fi
    if ! docker run --rm --entrypoint sh -v "$DOCKER_ROOT":/check:ro alpine:3.20 -c 'test -f /check/gradlew' >/dev/null 2>&1; then
        echo "Nu găsesc workspace-ul în Docker; setează DRONEAPP_DOCKER_ROOT." >&2
        exit 1
    fi
fi
DOCKER_SDK="${DRONEAPP_DOCKER_SDK:-/opt/android-sdk}"

VERSION_NAME="$(sed -n 's/^[[:space:]]*versionName[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' app/build.gradle.kts | head -n 1)"
if [ -z "$VERSION_NAME" ]; then
    echo "Nu am putut citi versionName din app/build.gradle.kts" >&2
    exit 1
fi

if [ "${1:-}" != "--use-existing" ]; then
    if [ ! -f local.properties ] || ! grep -q '^DJI_APP_KEY=.' local.properties; then
        echo "local.properties lipsește sau nu conține DJI_APP_KEY" >&2
        exit 1
    fi
    docker run --rm --user root \
        -v "$DOCKER_ROOT":/work \
        -v "$DOCKER_SDK":/opt/android-sdk:ro \
        -v "$DOCKER_SDK":/android-sdk:ro \
        -v droneapp-gradle:/gradle \
        -w /work \
        -e GRADLE_USER_HOME=/gradle \
        -e ANDROID_HOME=/android-sdk \
        -e ANDROID_SDK_ROOT=/android-sdk \
        gradle:8.7-jdk17 ./gradlew :app:assembleDebug --no-daemon --console=plain
fi

APK="$ROOT/app/build/outputs/apk/debug/app-debug.apk"
if [ ! -f "$APK" ]; then
    echo "APK-ul lipsește: $APK" >&2
    exit 1
fi

if docker image inspect droneapp-tools >/dev/null 2>&1; then
    APK_KEY="$(docker run --rm --entrypoint sh \
        -v "$DOCKER_ROOT":/work:ro \
        -v "$DOCKER_SDK":/sdk:ro \
        droneapp-tools -c '/sdk/build-tools/34.0.0/aapt dump xmltree /work/app/build/outputs/apk/debug/app-debug.apk AndroidManifest.xml | grep -A1 "com.dji.sdk.API_KEY" | sed -n "s/.*android:value([^)]*)=\"\([^\"]*\)\".*/\1/p" | head -n 1')"
    LOCAL_KEY="$(sed -n 's/^DJI_APP_KEY=//p' local.properties | tr -d '\r' | tail -n 1)"
    if [ -z "$APK_KEY" ] || [ "$APK_KEY" != "$LOCAL_KEY" ] || [ "$APK_KEY" = "test-dummy-key" ]; then
        echo "Cheia DJI din APK nu corespunde cu local.properties; publicarea a fost oprită." >&2
        exit 1
    fi
fi

# Nume fixe pentru fișiere: aplicația și APK-ul nu își schimbă numele între versiuni.
# Query-ul ?v=... doar evită cache-ul browserului; fișierul descărcat rămâne droneapp.apk.
APK_NAME="droneapp.apk"
QR_NAME="droneapp-qr.png"
APK_URL="https://agridrone.binarysquad.club/downloads/${APK_NAME}?v=${VERSION_NAME}"
QR_URL="https://agridrone.binarysquad.club/downloads/${QR_NAME}?v=${VERSION_NAME}"
QR_TMP="/tmp/opencode/${QR_NAME}"

mkdir -p /tmp/opencode
uv run --quiet --with 'qrcode[pil]' python - "$APK_URL" "$QR_TMP" <<'PY'
import sys
import qrcode

url, out_path = sys.argv[1], sys.argv[2]
qr = qrcode.QRCode(
    version=None,
    error_correction=qrcode.constants.ERROR_CORRECT_M,
    box_size=12,
    border=4,
)
qr.add_data(url)
qr.make(fit=True)
img = qr.make_image(fill_color="black", back_color="white")
img.save(out_path)
PY

docker cp "$APK" "droneweb-web-1:/tmp/${APK_NAME}"
docker cp "$QR_TMP" "droneweb-web-1:/tmp/${QR_NAME}"
docker cp "$ROOT/app/src/main/assets/map_style.json" "droneweb-web-1:/tmp/map_style.json"
docker exec --user root \
    -e APK_NAME="$APK_NAME" \
    -e QR_NAME="$QR_NAME" \
    droneweb-web-1 sh -c '
        set -eu
        mkdir -p /usr/share/nginx/html/downloads
        find /usr/share/nginx/html/downloads -maxdepth 1 -type f \
            \( -name "droneapp*.apk" -o -name "droneapp*-qr.png" \) \
            ! -name "$APK_NAME" ! -name "$QR_NAME" -delete
        mv "/tmp/$APK_NAME" "/usr/share/nginx/html/downloads/$APK_NAME"
        mv "/tmp/$QR_NAME" "/usr/share/nginx/html/downloads/$QR_NAME"
        mv /tmp/map_style.json /usr/share/nginx/html/map_style.json
        chown nginx:nginx \
            "/usr/share/nginx/html/downloads/$APK_NAME" \
            "/usr/share/nginx/html/downloads/$QR_NAME" \
            /usr/share/nginx/html/map_style.json
        chmod 644 \
            "/usr/share/nginx/html/downloads/$APK_NAME" \
            "/usr/share/nginx/html/downloads/$QR_NAME" \
            /usr/share/nginx/html/map_style.json
        ls -lh /usr/share/nginx/html/downloads/ /usr/share/nginx/html/map_style.json
    '

curl -fsSIL -m 20 "$APK_URL" >/dev/null
curl -fsSIL -m 20 "$QR_URL" >/dev/null
curl -fsSIL -m 20 "https://agridrone.binarysquad.club/map_style.json" >/dev/null

echo
echo "Versiune: $VERSION_NAME"
echo "APK:      $APK_URL"
echo "QR:       $QR_URL"
echo "Markdown: ![Cod QR DroneApp ${VERSION_NAME}](${QR_URL})"
