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

# Fonctions de Windows pour les fenêtres : fermer, ou mettre devant. Windows ne laisse passer devant qu'après une touche, ici Alt.
fenetres_windows='Add-Type -Name F -Namespace W -MemberDefinition @"
[DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern IntPtr FindWindow(string c, string t);
[DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint m, IntPtr w, IntPtr l);
[DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
[DllImport("user32.dll")] public static extern void keybd_event(byte k, byte s, uint f, IntPtr x);
[DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
[DllImport("user32.dll")] public static extern void mouse_event(uint f, int x, int y, uint d, IntPtr e);
[DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
[DllImport("user32.dll")] public static extern bool GetGUIThreadInfo(uint t, byte[] i);
[DllImport("user32.dll")] public static extern uint GetWindowThreadProcessId(IntPtr h, out uint p);
[DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetClassName(IntPtr h, System.Text.StringBuilder t, int n);
[DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetWindowText(IntPtr h, System.Text.StringBuilder t, int n);
"@
'

# Réduit la console de la machine et ferme son message sur la mémoire : ils passeraient devant Homing.
degage_windows() {
    [ "${RUNNER_OS:-}" != Windows ] || powershell -NoProfile -Command "$fenetres_windows"'
        (New-Object -ComObject Shell.Application).MinimizeAll()
        $h = [W.F]::FindWindow([NullString]::Value, "System Properties")
        if ($h -ne [IntPtr]::Zero) { [void][W.F]::PostMessage($h, 0x10, [IntPtr]::Zero, [IntPtr]::Zero) }'
}

# touches_windows <titre exact de la fenêtre> <touches>
touches_windows() {
    powershell -NoProfile -Command "$fenetres_windows"'
        Add-Type -AssemblyName System.Windows.Forms
        $h = [W.F]::FindWindow([NullString]::Value, "'"$1"'")
        if ($h -eq [IntPtr]::Zero) { "Fenêtre introuvable : '"$1"'" }
        [W.F]::keybd_event(0x12, 0, 0, [IntPtr]::Zero)
        [void][W.F]::SetForegroundWindow($h)
        [W.F]::keybd_event(0x12, 0, 2, [IntPtr]::Zero)
        Start-Sleep -Milliseconds 500
        [System.Windows.Forms.SendKeys]::SendWait("'"$2"'")'
}

# Envoie les touches à la fenêtre qui a le clavier, sans rien mettre devant. Avec "clic" : après un clic au milieu de l'écran.
touches_sur_place() {
    powershell -NoProfile -Command "$fenetres_windows"'
        Add-Type -AssemblyName System.Windows.Forms
        if ("'"${2:-}"'") {
            $z = [System.Windows.Forms.SystemInformation]::PrimaryMonitorSize
            [void][W.F]::SetCursorPos($z.Width / 2, $z.Height / 2)
            [W.F]::mouse_event(2, 0, 0, 0, [IntPtr]::Zero)
            [W.F]::mouse_event(4, 0, 0, 0, [IntPtr]::Zero)
            Start-Sleep -Seconds 1
        }
        [System.Windows.Forms.SendKeys]::SendWait("'"$1"'")'
}

fenetre_devant() {
    powershell -NoProfile -Command "$fenetres_windows"'
        $t = New-Object System.Text.StringBuilder 200
        [void][W.F]::GetWindowText([W.F]::GetForegroundWindow(), $t, 200)
        "$t"' | tr -d '\r'
}

clavier() {
    powershell -NoProfile -Command "$fenetres_windows"'
        $b = New-Object byte[] 72; $b[0] = 72
        [void][W.F]::GetGUIThreadInfo(0, $b)
        foreach ($o in 8, 16) {
            $h = [IntPtr][BitConverter]::ToInt64($b, $o); $c = New-Object System.Text.StringBuilder 200; $p = 0
            [void][W.F]::GetClassName($h, $c, 200); $t = [W.F]::GetWindowThreadProcessId($h, [ref]$p)
            "ESSAI '"$1"' champ $o fenetre $h classe $c fil $t programme $p drapeaux $($b[4])"
        }'
}

# Sans tube : avec pipefail, une commande absente ferait échouer la recherche.
chromium_tourne() {
    local liste
    if [ "$(uname -s)" = Linux ]; then liste=$(ps -ef); else liste=$(tasklist //fi "IMAGENAME eq jcef_helper.exe"); fi
    [[ "$liste" == *jcef_helper* ]]
}
# Le "kill" de Git Bash tue aussi les programmes qu'il croit lancés par Homing, parfois ce script lui-même.
ferme() {
    case "$(uname -s)" in
        Linux|Darwin) kill "$homing" ;;
        *) taskkill //F //IM Homing.exe >/dev/null; taskkill //F //IM jcef_helper.exe >/dev/null 2>&1 ;;
    esac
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

if [ "${RUNNER_OS:-}" = Windows ]; then
    touches_windows Homing '{F11}'
    sleep 3
    capture_windows plein-ecran
    touches_windows Homing '{F11}'
    sleep 3
    capture_windows plein-ecran-retour
fi

cat capture/journal.txt
if ! kill -0 "$homing" 2>/dev/null; then
    echo "Homing s'est arrêté tout seul." >&2
    exit 1
fi
ferme
# Sans FUSE, l'AppImage lance l'app dans un second programme, qui garderait le verrou de Homing.
[ "$(uname -s)" = Linux ] && pkill -f appimage_extracted_

# Bande-annonce : Chromium démarre-t-il dans le paquet ? YouTube peut refuser la vidéo à un serveur de GitHub.
if [ "$(uname -s)" != Darwin ]; then
    sleep 3
    degage_windows
    export HOMING_BANDE_ANNONCE=Q0Mn9gbujFo
    if [ "$(uname -s)" = Linux ]; then APPIMAGE_EXTRACT_AND_RUN=1 paquet/*.AppImage & else "$app/Homing/Homing.exe" & fi
    homing=$!
    unset HOMING_BANDE_ANNONCE
    sleep 25
    if [ "$(uname -s)" = Linux ]; then import -window root capture/bande-annonce.png; else capture_windows bande-annonce; fi
    if ! kill -0 "$homing" 2>/dev/null || ! chromium_tourne; then
        echo "La bande-annonce ne s'ouvre pas dans Homing." >&2
        exit 1
    fi
    if [ "${RUNNER_OS:-}" = Windows ]; then
        # Un clic donne le clavier à Chromium : Échap doit quand même sortir du plein écran, puis fermer.
        clavier avant
        touches_windows Homing '{F11}'
        sleep 2
        clavier f11
        touches_sur_place '' clic
        capture_windows bande-annonce-plein-ecran
        clavier clic
        touches_sur_place '{ESC}' clic
        sleep 2
        capture_windows bande-annonce-retour
        kill -0 "$homing" 2>/dev/null || { echo "Échap a fermé Homing au lieu de quitter le plein écran." >&2; exit 1; }
        touches_sur_place '{ESC}' clic
        sleep 8
        if kill -0 "$homing" 2>/dev/null; then
            capture_windows bande-annonce-bloquee
            echo "Échap ne fait rien pendant la bande-annonce." >&2
            exit 1
        fi
    fi
    ferme
    sleep 3
fi

# Installateur Windows : accepte la licence, installe, et garde une capture de chaque écran.
if [ "${RUNNER_OS:-}" = Windows ]; then
    degage_windows
    # Sans cette variable, Git Bash prend les options pour des chemins.
    MSYS2_ARG_CONV_EXCL='*' msiexec /i "$(cygpath -aw paquet/*.msi)" '/l*v' "$(cygpath -aw capture)\\installation.txt" &
    sleep 8
    capture_windows installateur-1-licence
    if [ ! -f capture/installation.txt ]; then
        echo "L'installateur ne s'est pas ouvert, voir la capture." >&2
        exit 1
    fi
    touches_windows 'Installation de Homing' '%a'
    touches_windows 'Installation de Homing' '{ENTER}'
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
    touches_windows 'Installation de Homing' '{ENTER}'

    # Mise à jour comme depuis l'app : même script, version suivante, dossier avec espace et accents.
    GITHUB_RUN_NUMBER=$((GITHUB_RUN_NUMBER + 1)) ./gradlew :desktop:packageMsi || exit 1
    # À l'endroit où Homing la télécharge : l'installation ne doit pas effacer ce dossier sous ses propres pieds.
    maj="$LOCALAPPDATA/gmalfray/Homing/cache/été à jour"
    mkdir -p "$maj"
    cp desktop/build/compose/binaries/main/msi/*.msi "$maj/homing-suivante.msi"
    sed 's/\r*$/\r/' desktop/src/main/resources/installer.cmd > "$maj/installer.cmd"
    degage_windows
    "$LOCALAPPDATA/Homing/Homing.exe" &
    sleep 10
    pid=$(powershell -NoProfile -Command '(Get-Process Homing | Select-Object -Last 1).Id' | tr -d '\r')
    (cd "$maj" && HOMING_PID=$pid HOMING_FILE="$(cygpath -aw homing-suivante.msi)" \
        HOMING_APP="$(cygpath -w "$LOCALAPPDATA/Homing/Homing.exe")" MSYS2_ARG_CONV_EXCL='*' cmd.exe /c installer.cmd) &
    sleep 5
    powershell -NoProfile -Command 'Stop-Process -Name Homing -Force'
    voulue="0.0.$((GITHUB_RUN_NUMBER + 1))"
    for _ in $(seq 45); do
        sleep 2
        etat=$(powershell -NoProfile -Command '
            $i = New-Object -ComObject WindowsInstaller.Installer
            $codes = $i.GetType().InvokeMember("RelatedProducts", "GetProperty", $null, $i, @("{9B54881E-40C3-4429-A8AA-DA36088FA1B4}"))
            $v = @($codes | ForEach-Object { $i.GetType().InvokeMember("ProductInfo", "GetProperty", $null, $i, @([string]$_, "VersionString")) }) -join "+"
            "$v $(@(Get-Process Homing -ErrorAction SilentlyContinue).Count -gt 0)"' | tr -d '\r')
        [ "$etat" = "$voulue True" ] && break
    done
    sleep 8
    capture_windows mise-a-jour
    echo "Fenêtre devant après la mise à jour : $(fenetre_devant)"
    echo "Après la mise à jour : $etat (voulu : $voulue True)"
    [ "$etat" = "$voulue True" ] || exit 1
fi

if [ "$(uname -s)" = Darwin ]; then desktop/paquet/essai-mac.sh; fi
