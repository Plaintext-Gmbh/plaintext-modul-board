#!/usr/bin/env bash
# Karte 2870: traeger holt den Lader zuerst unter ch/plaintext (groupId seit root 3.152, Karte 2750), ch/plaintext/v2
# nur als Rueckfall fuer aeltere Versionen. curl, sha1sum, docker und java sind Attrappen; nichts geht ins Netz.
set -euo pipefail
cd "$(dirname "$0")/.."
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir -p "$T/bin"
V="$(sed -n '/<parent>/,/<\/parent>/s/.*<version>\([^<]*\)<\/version>.*/\1/p' pom.xml)"  # wie traeger
cat > "$T/bin/curl" <<'STUB'
#!/usr/bin/env bash
url="${@: -1}"; echo "$url" >> "$LOG"
case "$url" in *"$FEHLT"/plaintext-root-lader/*) exit 22 ;; esac
while [ $# -gt 1 ]; do [ "$1" = -o ] && [ "$2" != /dev/null ] && echo lader > "$2"; shift; done
case "$url" in *.sha1) echo 0000000000000000000000000000000000000000 ;; esac
STUB
printf '#!/bin/sh\necho "0000000000000000000000000000000000000000  $1"\n' > "$T/bin/sha1sum"
printf '#!/bin/sh\nexit 1\n' > "$T/bin/docker"; cp "$T/bin/docker" "$T/bin/java"
chmod +x "$T/bin/"*

lauf() {  # $1: Pfad, der in Reposilite fehlt; gibt den Pfad aus, aus dem lader.jar kam
    rm -rf "$T/cache" "$T/log"; mkdir -p "$T/cache/$V"; : > "$T/cache/$V/app.jar"
    PATH="$T/bin:$PATH" LOG="$T/log" FEHLT="$1" TRAEGER_ROOT=$V TRAEGER_CACHE="$T/cache" \
        TRAEGER_PORT=1 TRAEGER_DB_PORT=2 ./traeger >/dev/null 2>&1 || true
    [ -f "$T/cache/$V/lader.jar" ] || { echo "FEHLER: kein lader.jar (FEHLT=$1)" >&2; cat "$T/log" >&2; exit 1; }
    grep plaintext-root-lader "$T/log" | grep -v '\.sha1$' | tail -1
}
neu="$(lauf ch/plaintext/v2)"
[[ "$neu" == */ch/plaintext/plaintext-root-lader/$V/plaintext-root-lader-$V.jar ]] || { echo "FEHLER: neuer Pfad nicht genutzt: $neu"; exit 1; }
alt="$(lauf ch/plaintext)"
[[ "$alt" == */ch/plaintext/v2/plaintext-root-lader/$V/plaintext-root-lader-$V.jar ]] || { echo "FEHLER: kein v2-Rueckfall: $alt"; exit 1; }
echo "traeger-lader-test: ok (ch/plaintext, Rueckfall ch/plaintext/v2)"
