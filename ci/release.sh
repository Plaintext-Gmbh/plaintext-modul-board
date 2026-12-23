#!/usr/bin/env bash
# ci/release.sh — Release eines Modul-Repos nach Reposilite (Karte 1599, Muster v2/release.sh).
#
# Ausloeser ist der Git-Tag (Woodpecker-Ereignis `tag`, .woodpecker/release.yml). Der Tag IST die
# Version (X.Y.Z, ohne Praefix). Darum hier kein Tag-Push und kein Push-Token: wer taggt, hat ihn schon
# gepusht. Die POM-Version wird nur im Arbeitsbaum gesetzt, nie committet (kein "Release version"-Commit,
# master bleibt auf X.Y.Z-SNAPSHOT).
#
#   ci/release.sh             Release (braucht CI_COMMIT_TAG und MAVEN_NAS_TOKEN)
#   ci/release.sh --trocken   nur pruefen und anzeigen, was veroeffentlicht wuerde
#
# Umgebung: CI_COMMIT_TAG (Woodpecker), MAVEN_NAS_TOKEN (Secret maven_nas_token, Server-Id plaintext-nas),
#           REPOSILITE_BASIS (Standard https://maven.plaintext.ch/releases)
set -euo pipefail

TROCKEN=0; [ "${1:-}" = "--trocken" ] && TROCKEN=1
cd "$(dirname "$0")/.."
BASIS="${REPOSILITE_BASIS:-https://maven.plaintext.ch/releases}"
sag() { echo "release: $*"; }
fehler() { echo "release: FEHLER: $*" >&2; exit 1; }

V="${CI_COMMIT_TAG:-}"
[[ "$V" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fehler "Tag '$V' ist keine Version X.Y.Z"

# Koordinaten aus der Wurzel-POM: groupId/artifactId nach dem <parent>-Block, Module aus <modules>.
feld() { awk -v f="$1" '/<parent>/{p=1} /<\/parent>/{p=0; next} !p && $0 ~ "<"f">" {gsub(".*<"f">|</"f">.*",""); print; exit}' pom.xml; }
GRUPPE="$(feld groupId)"; WURZEL="$(feld artifactId)"
[ "$GRUPPE" = "ch.plaintext" ] || fehler "groupId '$GRUPPE' — Module liegen unter ch.plaintext (Vorgabe des Laders)"
# Karte 1617: Artefakt = artifactId im Modul-POM, nicht der Verzeichnisname (umgezogene Module behalten
# ihr Verzeichnis plaintext-z-<x>/, heissen aber plaintext-modul-<x>).
artid() { awk '/<parent>/{p=1} /<\/parent>/{p=0; next} !p && /<artifactId>/{gsub(/.*<artifactId>|<\/artifactId>.*/,""); print; exit}' "$1/pom.xml"; }
MODULE="$(for m in $(sed -n 's#.*<module>\(.*\)</module>.*#\1#p' pom.xml); do artid "$m"; done)"
[ -n "$MODULE" ] || fehler "keine <module> in pom.xml"
GPFAD="$(echo "$GRUPPE" | tr . /)"
# Karte 2908: eine -api trägt ihre Version fest im eigenen POM (ci/vertrag-regel.groovy), alles andere die des Tags.
# Liegt sie schon in Reposilite, ist der Vertrag unverändert und wird nicht neu veröffentlicht.
feste() { awk '/<parent>/{p=1} /<\/parent>/{p=0; next} /<dependencies>|<build>/{exit} !p && /<version>/{gsub(/.*<version>|<\/version>.*/,""); print; exit}' "$1/pom.xml"; }
declare -A VON=()
for m in $(sed -n 's#.*<module>\(.*\)</module>.*#\1#p' pom.xml); do
    a="$(artid "$m")"; VON[$a]="$V"
    case "$a" in *-api) VON[$a]="$(feste "$m")"; [[ "${VON[$a]}" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fehler "$a ohne feste <version> X.Y.Z im POM (Karte 2908)" ;; esac
done
VON[$WURZEL]="$V"

code() { curl -s -o /dev/null -w '%{http_code}' --max-time 30 "$1" || true; }
NEU=""; API_NEU=0
for a in $WURZEL $MODULE; do
    v="${VON[$a]}"; c="$(code "$BASIS/$GPFAD/$a/$v/$a-$v.pom")"
    case "$a:$c" in
        *-api:200) sag "$a:$v bleibt gültig (Vertrag unverändert, der Bau prüft es), keine neue Version"; continue ;;
        *-api:404) API_NEU=1 ;;
    esac
    NEU="$NEU $a"
    case "$c" in
        200) fehler "$GRUPPE:$a:$v liegt schon in Reposilite — Versionen sind unveraenderlich, neuen Tag nehmen" ;;
        404) sag "$a:$v ist frei" ;;
        *)   fehler "Reposilite antwortet $c fuer $a — ohne Kollisionspruefung kein Release" ;;
    esac
done

if [ "$TROCKEN" = 1 ]; then
    sag "TROCKEN: wuerde $GRUPPE$(for a in $NEU; do printf ' %s:%s' "$a" "${VON[$a]}"; done) bauen und nach $BASIS deployen."
    exit 0
fi
[ -n "${MAVEN_NAS_TOKEN:-}" ] || fehler "MAVEN_NAS_TOKEN fehlt (Woodpecker-Secret maven_nas_token)"

# Zugangsdaten nur in /tmp/ci, nie im geteilten /root/.m2.
mkdir -p /tmp/ci && chmod 700 /tmp/ci
# Eigener Maven-Ordner je Release.
export MAVEN_OPTS="${MAVEN_OPTS:-} -Duser.home=/tmp/ci"
( umask 077; printf '%s\n' '<settings><servers><server><id>plaintext-nas</id><username>ci-release</username>' \
    "<password>$MAVEN_NAS_TOKEN</password></server></servers></settings>" > /tmp/ci/settings.xml )
trap 'rm -f /tmp/ci/settings.xml; git checkout -q -- pom.xml "*/pom.xml" 2>/dev/null || true' EXIT

mvn -B -q versions:set -DnewVersion="$V" -DgenerateBackupPoms=false  # ohne processAllModules: das überschriebe die feste Version der -api
mvn -B -s /tmp/ci/settings.xml clean deploy -Dmaven.build.cache.enabled=false $([ "$API_NEU" = 0 ] || echo -Dmaven.deploy.skip=false)

# Gegenprobe: jedes Artefakt mit .pom, .jar, -sources.jar (ausser der Wurzel) und .sha1 abrufbar.
for a in $NEU; do
    v="${VON[$a]}"
    endungen=".pom .pom.sha1"; [ "$a" = "$WURZEL" ] || endungen="$endungen .jar .jar.sha1 -sources.jar"
    for e in $endungen; do
        c="$(code "$BASIS/$GPFAD/$a/$v/$a-$v$e")"
        [ "$c" = 200 ] || fehler "$a-$v$e: HTTP $c nach dem Deploy"
    done
    sag "$GRUPPE:$a:$v in Reposilite ($endungen: 200)"
done
