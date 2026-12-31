#!/bin/bash
# Fabrique homing-<version>-x86_64.AppImage : un seul fichier à lancer, sans installation.
# Demande mksquashfs (paquet squashfs-tools) et un JDK 17 complet. Un JDK Temurin vise plus de systèmes
# que celui d'une distribution récente.
# Usage : HOMING_VERSION_NAME=1.0.0 desktop/paquet/appimage.sh [dossier de sortie]
set -euo pipefail
cd "$(dirname "$0")/../.."

VERSION="${HOMING_VERSION_NAME:-0.1.0}"
SORTIE="$(realpath -m "${1:-desktop/build/paquet}")"
TRAVAIL="desktop/build/appimage"

# Petit programme placé en tête d'une AppImage. Version et empreinte fixées : un fichier changé est refusé.
RUNTIME_VERSION=20251108
RUNTIME_SHA256=2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d
RUNTIME="$TRAVAIL/runtime-$RUNTIME_VERSION"

./gradlew ${HOMING_GRADLE_ARGS:-} :desktop:createDistributable

mkdir -p "$TRAVAIL" "$SORTIE"
[ -f "$RUNTIME" ] || curl -fsSL -o "$RUNTIME" \
    "https://github.com/AppImage/type2-runtime/releases/download/$RUNTIME_VERSION/runtime-x86_64"
echo "$RUNTIME_SHA256  $RUNTIME" | sha256sum -c --quiet

APPDIR="$TRAVAIL/Homing.AppDir"
rm -rf "$APPDIR"
cp -r desktop/build/compose/binaries/main/app/Homing "$APPDIR"
# Gradle retire ce droit en copiant les fichiers, et Chromium arrête toute l'app s'il ne peut pas lancer son programme.
chmod +x "$APPDIR/lib/app/resources/chromium/jcef_helper"
cp desktop/paquet/homing.desktop desktop/paquet/homing.png "$APPDIR/"
ln -s homing.png "$APPDIR/.DirIcon"
ln -s bin/Homing "$APPDIR/AppRun"

FICHIER="$SORTIE/homing-$VERSION-x86_64.AppImage"
mksquashfs "$APPDIR" "$TRAVAIL/contenu.squashfs" -noappend -root-owned -comp zstd -quiet -no-progress
cat "$RUNTIME" "$TRAVAIL/contenu.squashfs" > "$FICHIER"
rm "$TRAVAIL/contenu.squashfs"
chmod +x "$FICHIER"
echo "$FICHIER"
