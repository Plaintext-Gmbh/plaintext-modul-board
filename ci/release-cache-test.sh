#!/usr/bin/env bash
# Prüft, dass das Release seinen eigenen Maven-Ordner benutzt. mvn und curl sind Attrappen, nichts geht ins Netz.
set -euo pipefail
cd "$(dirname "$0")/.."
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir -p "$T/bin"; cp -r . "$T/repo"  # ohne git, das fehlt im Maven-Image
printf '#!/bin/sh\necho "${MAVEN_OPTS:-} $*" >> "$LOG"\n' > "$T/bin/mvn"
# Vor dem Deploy ist jede Version frei (404), danach abrufbar (200).
printf '#!/bin/sh\ngrep -q deploy "$LOG" && printf 200 || printf 404\n' > "$T/bin/curl"
chmod +x "$T/bin/"*; : > "$T/log"
PATH="$T/bin:$PATH" LOG="$T/log" MAVEN_OPTS="" CI_COMMIT_TAG=9.9.9 MAVEN_NAS_TOKEN=attrappe bash "$T/repo/ci/release.sh" >/dev/null
grep -q deploy "$T/log" || { echo "FEHLER: kein Deploy aufgerufen" >&2; exit 1; }
if grep -v -- '-Duser.home=/tmp/ci' "$T/log"; then echo "FEHLER: mvn läuft ohne den eigenen Ordner" >&2; exit 1; fi
echo "release-cache-test: ok ($(wc -l < "$T/log") mvn-Aufrufe mit eigenem Ordner)"
