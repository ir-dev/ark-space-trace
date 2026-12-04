#!/usr/bin/env bash
# Optional cross-check against the Kotlin original. Runs the Kotlin ingestion job (in the Android project,
# tools/catalog-ingestion) and the C# port (ark-catalog) on the same sample CSVs, and compares what they write:
# manifest.json, the .json.gz payload, and the unpacked payload JSON. No network: both read local files only.
#
# The server does not need this to build, test or run: `dotnet test` already compares the port with the
# Kotlin job's frozen output (tests/.../Fixtures/kotlin-demo). Run this when the Kotlin job changes.
#
#   ANDROID_APP=/path/to/android-app catalog-server/tools/compare-with-kotlin.sh
#   catalog-server/tools/compare-with-kotlin.sh             # finds ../android-app beside catalog-server/
#   INPUT=/path/to/csvs ...                                 # other CSVs (default: catalog-server/sample-input)
#   KEEP=1 ...                                              # keep the output folders for inspection
#
# Exit 0 when the outputs are byte-identical (or, without the system's classic zlib, identical apart from the
# compressed bytes and the three manifest fields derived from them). Exit 1 on any other difference, 2 when
# the Android project cannot be found.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER="$(cd "$HERE/.." && pwd)"
SAMPLE="$SERVER/sample-input/celestrak-2026-12-02T1640Z"
FIXTURE="$SERVER/tests/ArkSpaceTrace.Catalog.Tests/Fixtures/kotlin-demo"
ANDROID="${ANDROID_APP:-$SERVER/../android-app}"
if [[ ! -f "$ANDROID/tools/catalog-ingestion/build.gradle.kts" ]]; then
  echo "The Kotlin ingestion job was not found in $ANDROID." >&2
  echo "Set ANDROID_APP to the Android project's folder (the one with gradlew and tools/catalog-ingestion)." >&2
  exit 2
fi
ANDROID="$(cd "$ANDROID" && pwd)"
INPUT="${INPUT:-$SAMPLE}"
KOTLIN="$ANDROID/tools/catalog-ingestion/build/install/catalog-ingestion/bin/catalog-ingestion"
CLI_PROJECT="$SERVER/src/ArkSpaceTrace.Catalog.Cli/ArkSpaceTrace.Catalog.Cli.csproj"
CLI_DLL="$SERVER/src/ArkSpaceTrace.Catalog.Cli/bin/Release/net10.0/ark-catalog.dll"

WORK="$(mktemp -d "${TMPDIR:-/tmp}/ark-compare.XXXXXX")"
if [[ "${KEEP:-0}" != 1 ]]; then trap 'rm -rf "$WORK"' EXIT; fi

if [[ ! -x "$KOTLIN" ]]; then
  echo "== Kotlin job not installed; building it (gradle installDist)"
  (cd "$ANDROID" && ./gradlew -q :tools:catalog-ingestion:installDist)
fi
echo "== Building the C# CLI"
dotnet build "$CLI_PROJECT" -c Release -warnaserror -nologo -v q >/dev/null

FAILED=0

# compare NAME -- ARGS...: builds with both tools using ARGS, then compares the two output folders.
compare() {
  local name="$1"; shift; shift
  local kt="$WORK/$name/kotlin" cs="$WORK/$name/csharp"
  mkdir -p "$kt" "$cs"
  "$KOTLIN" build --input "$INPUT" --out "$kt" "$@" >"$WORK/$name/kotlin.log"
  dotnet "$CLI_DLL" build --input "$INPUT" --out "$cs" "$@" >"$WORK/$name/csharp.log"
  local gzip_impl; gzip_impl="$(grep '^gzip:' "$WORK/$name/csharp.log" | sed 's/^gzip: //')"

  local kt_gz cs_gz
  kt_gz="$(cd "$kt" && ls catalog-*.json.gz)"
  cs_gz="$(cd "$cs" && ls catalog-*.json.gz)"
  gunzip -c "$kt/$kt_gz" >"$WORK/$name/kotlin.json"
  gunzip -c "$cs/$cs_gz" >"$WORK/$name/csharp.json"

  echo "== $name ($*)"
  echo "   kotlin: $kt_gz  $(wc -c <"$kt/$kt_gz" | tr -d ' ') bytes, manifest $(wc -c <"$kt/manifest.json" | tr -d ' ') bytes"
  echo "   csharp: $cs_gz  $(wc -c <"$cs/$cs_gz" | tr -d ' ') bytes, manifest $(wc -c <"$cs/manifest.json" | tr -d ' ') bytes"
  echo "   C# gzip: $gzip_impl"

  local json_same=0 manifest_same=0 gz_same=0
  cmp -s "$WORK/$name/kotlin.json" "$WORK/$name/csharp.json" && json_same=1
  cmp -s "$kt/manifest.json" "$cs/manifest.json" && manifest_same=1
  [[ "$kt_gz" == "$cs_gz" ]] && cmp -s "$kt/$kt_gz" "$cs/$cs_gz" && gz_same=1

  if (( json_same && manifest_same && gz_same )); then
    echo "   IDENTICAL: manifest.json, $kt_gz and the unpacked JSON are byte for byte the same"
    return
  fi
  if (( json_same )); then
    local blank='s/"(path|sha256|compressedBytes)": [^,]+/"\1": _/'
    if diff -q <(sed -E "$blank" "$kt/manifest.json") <(sed -E "$blank" "$cs/manifest.json") >/dev/null; then
      echo "   SAME CONTENT: the unpacked JSON is identical; only the compressed bytes differ (C# gzip: $gzip_impl),"
      echo "   and with them the manifest's path, sha256 and compressedBytes. The app accepts either."
      return
    fi
  else
    echo "   DIFFERENT: unpacked payload JSON"
    cmp "$WORK/$name/kotlin.json" "$WORK/$name/csharp.json" || true
  fi
  echo "   DIFFERENT: manifest.json"
  diff "$kt/manifest.json" "$cs/manifest.json" || true
  FAILED=1
}

compare demo -- --kind demo --id demo-20261202T1640Z --generated-at 2026-12-02T16:45:00Z --retrieved-at 2026-12-02T16:40:00Z
compare production -- --kind production --generated-at 2026-12-03T06:00:00Z --retrieved-at 2026-12-03T05:58:00Z

# The frozen fixture the tests use, and the two copies of the sample CSVs, must still be what the Kotlin job has.
if [[ "$INPUT" == "$SAMPLE" ]]; then
  if diff -rq "$WORK/demo/kotlin" "$FIXTURE" -x README.md >/dev/null; then
    echo "== tests/.../Fixtures/kotlin-demo: identical to the Kotlin job's demo output"
  else
    echo "== tests/.../Fixtures/kotlin-demo: differs from the Kotlin job's demo output; copy the new output there"
    diff -rq "$WORK/demo/kotlin" "$FIXTURE" -x README.md || true
    FAILED=1
  fi
fi
ANDROID_SAMPLE="$ANDROID/tools/catalog-ingestion/sample-input/celestrak-2026-12-02T1640Z"
if [[ -d "$ANDROID_SAMPLE" ]]; then
  if diff -rq "$ANDROID_SAMPLE" "$SAMPLE" -x SOURCE.md >/dev/null; then
    echo "== sample-input: the same CSVs as the Android project's copy"
  else
    echo "== sample-input: differs from the Android project's copy ($ANDROID_SAMPLE)"
    diff -rq "$ANDROID_SAMPLE" "$SAMPLE" -x SOURCE.md || true
    FAILED=1
  fi
fi

[[ "${KEEP:-0}" == 1 ]] && echo "== outputs kept in $WORK"
exit "$FAILED"
