#!/bin/bash
# Essai complet sur un Mac de GitHub, appelé par essai.sh : installation depuis l'image disque, film du faux serveur Plex,
# plein écran, mise à jour. Une capture à chaque étape, aussi dans le journal du lancement.
# Change /etc/hosts et /Applications : jamais sur un Mac qui sert à autre chose.
set -uo pipefail
cd "$(dirname "$0")/../.."
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "Réservé aux machines de GitHub." >&2; exit 1; }
outils="$PWD/desktop/paquet/essai"
travail="$(mktemp -d)"
installee="/Applications/Homing.app"
export HOMING_DIR="$travail/homing"

capture() {
    screencapture -x "capture/mac-$1.png"
    sips -s format jpeg -s formatOptions 60 -Z 1280 "capture/mac-$1.png" --out "$travail/image.jpg" >/dev/null
    echo "::group::mac-$1.jpg"
    base64 -b 1000 -i "$travail/image.jpg"
    echo "::endgroup::"
}
souris() { "$travail/souris" "$@"; }
# Position dans la fenêtre de Homing, barre de titre comprise.
fenetre() { osascript -e 'tell application "System Events" to tell process "Homing" to get {position, size} of window 1' 2>&1 | tr -d ' '; }
clic() {
    local x y reste
    IFS=, read -r x y reste <<< "$(fenetre)"
    souris clic $((x + $1)) $((y + $2))
}
# Attend la fenêtre, puis accepte la demande d'accès au réseau local si macOS la pose. Ces Mac sont lents.
ouvre() {
    "$installee/Contents/MacOS/Homing" >> capture/mac-journal.txt 2>&1 &
    homing=$!
    for n in $(seq 60); do
        [[ "$(fenetre)" == *error* ]] || break
        sleep 1
    done
    echo "Fenêtre après $n s : $(fenetre)"
    sleep 8
    capture "$1"
    if [ "$(osascript -e 'tell application "System Events" to count windows of process "UserNotificationCenter"' 2>/dev/null)" != 0 ]; then
        souris clic 575 321
        sleep 3
    fi
}
ferme() { kill "$homing" 2>/dev/null; wait "$homing" 2>/dev/null; sleep 2; }
installe() {
    rm -rf "$installee"
    local volume
    volume=$(yes | PAGER=cat hdiutil attach -nobrowse "$1" | grep -o '/Volumes/.*' | tail -1)
    cp -R "$volume/Homing.app" "$installee"
    hdiutil detach "$volume" >/dev/null
}

swiftc -O "$outils/souris.swift" -o "$travail/souris" || exit 1
sw_vers; sysctl -n machdep.cpu.brand_string; system_profiler SPDisplaysDataType SPAudioDataType; spctl --status

# 1. L'image disque, ouverte comme depuis le Finder.
open paquet/*.dmg
sleep 6
capture 1-image-disque
hdiutil detach /Volumes/Homing 2>/dev/null
installe paquet/*.dmg
codesign -dv "$installee" 2>&1 | grep -i "signature\|identifier\|flags"
spctl --assess -v "$installee"

# 2. Le fichier porte la marque d'un téléchargement : que dit macOS ?
xattr -w com.apple.quarantine "0081;$(printf %x "$(date +%s)");Safari;" "$installee"
open "$installee" &
sleep 10
capture 3-telecharge
pgrep -fl MacOS/Homing || echo "macOS n'a pas laissé Homing s'ouvrir."
# Bouton « Terminé ».
souris clic 453 335
sleep 2
pkill -f MacOS/Homing
xattr -dr com.apple.quarantine "$installee"

# 3. Un film.
command -v ffmpeg >/dev/null || HOMEBREW_NO_AUTO_UPDATE=1 brew install -q ffmpeg >/dev/null 2>&1
ffmpeg -loglevel error -f lavfi -i testsrc2=size=1920x1080:rate=24 -f lavfi -i sine=frequency=440 -t 90 \
    -c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -tag:v hvc1 -x265-params log-level=none -c:a aac "$travail/film.mkv"
ls -l "$travail/film.mkv"
python3 "$outils/faux-serveurs.py" plex "$travail/film.mkv" > capture/mac-plex.txt 2>&1 &
for v in 91 92; do
    HOMING_VERSION_NAME=1.0.0-beta$v ./gradlew -q :desktop:packageDmg || exit 1
    cp desktop/build/compose/binaries/main/dmg/*.dmg "$travail/$v.dmg"
done
installe "$travail/91.dmg"
./gradlew -q :desktop:prepareEssai --args="$HOMING_DIR http://127.0.0.1:32499" || exit 1
ouvre 4-accueil
clic 340 328
sleep 5
capture 5-fiche
clic 122 355
sleep 8
capture 6-lecture-a
sleep 3
capture 6-lecture-b
ps -Ao %cpu,rss,command | grep '[M]acOS/Homing'
souris touche 49
sleep 1
capture 7-pause
souris touche 49

# 4. Plein écran : F11, puis le raccourci du Mac.
souris touche 103
sleep 4
capture 8-f11
echo "Après F11 : $(fenetre)"
souris touche 103
sleep 4
capture 9-f11-retour
echo "Après F11 deux fois : $(fenetre)"
souris touche 3 cmd ctrl
sleep 4
capture 10-raccourci
echo "Après ctrl cmd F : $(fenetre)"
souris touche 53
sleep 4
capture 11-echap
echo "Après Échap : $(fenetre)"
ferme

# 5. Mise à jour de la bêta 91 vers la bêta 92, servie par un faux GitHub.
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj /CN=api.github.com -addext subjectAltName=DNS:api.github.com \
    -keyout "$travail/cle.pem" -out "$travail/cert.pem" 2>/dev/null
cat "$travail/cle.pem" "$travail/cert.pem" > "$travail/tls.pem"
keytool -importcert -noprompt -alias essai -file "$travail/cert.pem" -keystore "$travail/confiance.jks" -storepass essaiessai 2>/dev/null
echo "127.0.0.1 api.github.com" | sudo tee -a /etc/hosts >/dev/null
sudo python3 "$outils/faux-serveurs.py" github "$travail/92.dmg" 1.0.0-beta92 "$travail/tls.pem" > capture/mac-github.txt 2>&1 &
sleep 2
export JAVA_TOOL_OPTIONS="-Djavax.net.ssl.trustStore=$travail/confiance.jks -Djavax.net.ssl.trustStorePassword=essaiessai"
ouvre 12-mise-a-jour-prete
sleep 20
clic 995 60
sleep 3
souris molette 60
sleep 3
capture 13-reglages
clic 541 192
sleep 10
capture 14-apres-clic
# Homing se ferme et l'image de la bêta 92 s'ouvre : le reste, glisser l'app, est fait à la main.
bilan=0
if kill -0 "$homing" 2>/dev/null || [ ! -d /Volumes/Homing/Homing.app ]; then
    echo "La mise à jour n'a pas ouvert l'image disque." >&2
    bilan=1
fi
hdiutil detach /Volumes/Homing -force
installe "$HOMING_DIR"/cache/maj/*.dmg
ouvre 15-nouvelle-version
clic 995 60
sleep 3
souris molette 60
sleep 3
capture 16-numero
ferme
unset JAVA_TOOL_OPTIONS
sudo sed -i '' '/api.github.com/d' /etc/hosts
sudo pkill -f faux-serveurs.py
cat capture/mac-journal.txt capture/mac-github.txt; tail -5 capture/mac-plex.txt
exit "$bilan"
