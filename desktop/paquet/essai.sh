#!/bin/bash
# Lance le paquet qui vient d'être fabriqué, attend 25 secondes, prend une capture et vérifie que Homing tourne encore.
# Prévu pour les machines de GitHub, où rien d'autre n'est ouvert.
set -uo pipefail
cd "$(dirname "$0")/../.."
mkdir -p capture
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
    *) powershell -NoProfile -Command '
        Add-Type -AssemblyName System.Windows.Forms, System.Drawing
        $z = [System.Windows.Forms.SystemInformation]::VirtualScreen
        $i = New-Object System.Drawing.Bitmap $z.Width, $z.Height
        [System.Drawing.Graphics]::FromImage($i).CopyFromScreen($z.Location, [System.Drawing.Point]::Empty, $z.Size)
        $i.Save("capture/fenetre.png")' ;;
esac

cat capture/journal.txt
if ! kill -0 "$homing" 2>/dev/null; then
    echo "Homing s'est arrêté tout seul." >&2
    exit 1
fi
kill "$homing"
