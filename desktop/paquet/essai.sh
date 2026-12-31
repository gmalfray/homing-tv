#!/bin/bash
# Lance le paquet qui vient d'être fabriqué, attend 25 secondes, prend une capture et vérifie que Homing tourne encore.
# Prévu pour les machines de GitHub, où rien d'autre n'est ouvert.
set -uo pipefail
cd "$(dirname "$0")/../.."
mkdir -p capture

capture_windows() {
    powershell -NoProfile -Command '
        Add-Type -AssemblyName System.Windows.Forms, System.Drawing
        $z = [System.Windows.Forms.SystemInformation]::VirtualScreen
        $i = New-Object System.Drawing.Bitmap $z.Width, $z.Height
        [System.Drawing.Graphics]::FromImage($i).CopyFromScreen($z.Location, [System.Drawing.Point]::Empty, $z.Size)
        $i.Save("capture/'"$1"'.png")
        $i.Save("image.jpg", [System.Drawing.Imaging.ImageFormat]::Jpeg)'
    # Aussi dans le journal, pour voir l'écran sans télécharger l'artefact.
    echo "::group::$1.jpg"
    base64 -w 1000 image.jpg
    echo "::endgroup::"
}

touches_windows() {
    powershell -NoProfile -Command '
        Add-Type -AssemblyName System.Windows.Forms
        $w = New-Object -ComObject WScript.Shell
        [void]$w.AppActivate("Homing")
        Start-Sleep -Milliseconds 500
        [System.Windows.Forms.SendKeys]::SendWait("'"$1"'")'
}
app="desktop/build/compose/binaries/main/app"

case "$(uname -s)" in
    Linux)
        export DISPLAY=:77
        Xvfb :77 -screen 0 1280x800x24 >/dev/null 2>&1 &
        sleep 2
        APPIMAGE_EXTRACT_AND_RUN=1 paquet/*.AppImage > capture/journal.txt 2>&1 & ;;
    Darwin) "$app/Homing.app/Contents/MacOS/Homing" > capture/journal.txt 2>&1 & ;;
    *) "$app/Homing/Homing.exe" > capture/journal.txt 2>&1 & ;;
esac
homing=$!
sleep 25

case "$(uname -s)" in
    Linux) import -window root capture/fenetre.png ;;
    Darwin) screencapture -x capture/fenetre.png ;;
    *) capture_windows fenetre ;;
esac

cat capture/journal.txt
if ! kill -0 "$homing" 2>/dev/null; then
    echo "Homing s'est arrêté tout seul." >&2
    exit 1
fi
kill "$homing"

# Installateur Windows : accepte la licence, installe, et garde une capture de chaque écran.
if [ "${RUNNER_OS:-}" = Windows ]; then
    # Sans cette variable, Git Bash prend les options pour des chemins.
    MSYS2_ARG_CONV_EXCL='*' msiexec /i "$(cygpath -aw paquet/*.msi)" '/l*v' "$(cygpath -aw capture)\\installation.txt" &
    sleep 8
    capture_windows installateur-1-licence
    if [ ! -f capture/installation.txt ]; then
        echo "L'installateur ne s'est pas ouvert, voir la capture." >&2
        exit 1
    fi
    touches_windows '%a'
    touches_windows '{ENTER}'
    sleep 1
    capture_windows installateur-2-en-cours
    for _ in $(seq 30); do
        [ -f "$LOCALAPPDATA/Homing/Homing.exe" ] && break
        sleep 2
    done
    sleep 10
    capture_windows installateur-3-fin
    if [ ! -f "$LOCALAPPDATA/Homing/Homing.exe" ]; then
        echo "L'installateur n'a rien installé, voir les captures." >&2
        exit 1
    fi
fi
