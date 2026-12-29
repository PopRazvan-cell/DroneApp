#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SPEC_DEST="$ROOT/core/data/openapi/openapi.json"
GEN_ROOT="$ROOT/core/data/src/main/kotlin"
GEN_DIR="$GEN_ROOT/ro/agridrone/core/data/api/generated"
PACKAGE="ro.agridrone.core.data.api.generated"
PACKAGE_PATH="${PACKAGE//./\/}"

GENERATOR_VERSION="${OPENAPI_GENERATOR_VERSION:-7.10.0}"
GENERATOR_CACHE="${OPENAPI_GENERATOR_CACHE:-${XDG_CACHE_HOME:-$HOME/.cache}/openapi-generator}"
GENERATOR_JAR="${OPENAPI_GENERATOR_JAR:-$GENERATOR_CACHE/openapi-generator-cli-$GENERATOR_VERSION.jar}"
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"
API_REPO_RAW_BASE="${API_REPO_RAW_BASE:-https://raw.githubusercontent.com/PopRazvan-cell/DroneAPI}"

TMP_SPEC=""
TMP_DIR="$(mktemp -d)"
cleanup() {
    rm -rf "$TMP_DIR"
    if [[ -n "$TMP_SPEC" ]]; then
        rm -f "$TMP_SPEC"
    fi
}
trap cleanup EXIT

if [[ -n "${API_REF:-}" ]]; then
    TMP_SPEC="$(mktemp)"
    SPEC_URL="${API_REPO_RAW_BASE%/}/${API_REF}/openapi/openapi.json"
    echo "Descarc openapi.json de la $SPEC_URL"
    curl -fsSL "$SPEC_URL" -o "$TMP_SPEC"
    SPEC_SOURCE="$TMP_SPEC"
    API_VERSION="$API_REF"
else
    if [[ -n "${API_SPEC:-}" ]]; then
        SPEC_SOURCE="$API_SPEC"
    elif [[ -n "${API_DIR:-}" ]]; then
        SPEC_SOURCE="$API_DIR/openapi/openapi.json"
    else
        SPEC_SOURCE=""
        for candidate in \
            "$ROOT/../DroneAPI/openapi/openapi.json" \
            "$ROOT/../agridrone-api/openapi/openapi.json" \
            "/opt/DroneAPI/openapi/openapi.json" \
            "/projects/DroneAPI/openapi/openapi.json"; do
            if [[ -f "$candidate" ]]; then
                SPEC_SOURCE="$candidate"
                break
            fi
        done
    fi

    if [[ -z "$SPEC_SOURCE" || ! -f "$SPEC_SOURCE" ]]; then
        echo "Nu găsesc openapi.json. Setează API_DIR, API_SPEC sau API_REF." >&2
        exit 1
    fi

    API_REPO_TOP="$(git -C "$(dirname "$SPEC_SOURCE")" rev-parse --show-toplevel 2>/dev/null || true)"
    if [[ -n "$API_REPO_TOP" ]]; then
        API_VERSION="local@$(git -C "$API_REPO_TOP" rev-parse --short HEAD)"
    else
        API_VERSION="local"
    fi
fi
if [[ -n "${API_VERSION_OVERRIDE:-}" ]]; then
    API_VERSION="$API_VERSION_OVERRIDE"
fi

mkdir -p "$(dirname "$SPEC_DEST")"
cp "$SPEC_SOURCE" "$SPEC_DEST"
printf '%s\n' "$API_VERSION" > "$ROOT/api-version.txt"

if [[ ! -f "$GENERATOR_JAR" ]]; then
    mkdir -p "$(dirname "$GENERATOR_JAR")"
    echo "Descarc openapi-generator-cli $GENERATOR_VERSION..."
    curl -fsSL \
        "https://repo1.maven.org/maven2/org/openapitools/openapi-generator-cli/$GENERATOR_VERSION/openapi-generator-cli-$GENERATOR_VERSION.jar" \
        -o "$GENERATOR_JAR"
fi

echo "Generez clientul Kotlin din $SPEC_DEST ($API_VERSION)..."
"$JAVA_BIN" -jar "$GENERATOR_JAR" generate \
    -i "$SPEC_DEST" \
    -g kotlin \
    -o "$TMP_DIR/generated" \
    --library jvm-retrofit2 \
    --additional-properties="serializationLibrary=kotlinx_serialization,useCoroutines=true,dateLibrary=java8,sourceFolder=src/main/kotlin,packageName=$PACKAGE,apiPackage=$PACKAGE.api,modelPackage=$PACKAGE.model,enumPropertyNaming=UPPERCASE,generateApiTests=false,generateModelTests=false,generateApiDocumentation=false,generateModelDocumentation=false" \
    >/dev/null

# OpenAPI Generator 7.10 emite @Contextual pe primitive, colecții și Any, iar
# kotlinx.serialization nu poate genera serializeare pentru acestea. Normalizăm
# determinist tipurile din modele către tipuri cu serializer built-in.
python3 - "$TMP_DIR/generated/src/main/kotlin/$PACKAGE_PATH/model" <<'PY'
import re
import sys
from pathlib import Path

model_dir = Path(sys.argv[1])
for path in sorted(model_dir.rglob("*.kt")):
    text = path.read_text(encoding="utf-8")
    text = text.replace("@Contextual ", "")
    text = re.sub(
        r'java\.math\.BigDecimal\("([-+]?[0-9]*\.?[0-9]+)"\)',
        lambda match: match.group(1) if "." in match.group(1) else f"{match.group(1)}.0",
        text,
    )
    text = text.replace("java.math.BigDecimal", "kotlin.Double")
    text = text.replace("kotlin.Any", "kotlinx.serialization.json.JsonElement")
    text = text.replace("java.util.UUID", "kotlin.String")
    text = text.replace("java.time.OffsetDateTime", "kotlin.String")
    text = text.replace("java.time.LocalDate", "kotlin.String")
    path.write_text(text, encoding="utf-8")
PY

rm -rf "$GEN_DIR"
mkdir -p "$GEN_ROOT"
cp -R "$TMP_DIR/generated/src/main/kotlin/." "$GEN_ROOT/"

echo "Gata: $GEN_DIR"
