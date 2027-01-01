# Installer Homing

Sur Android, Homing est livré en **un seul APK** ; sur ordinateur, [un fichier par système](#sur-un-ordinateur). L'APK
contient l'application (à ouvrir comme n'importe quelle appli) et le launcher (l'écran d'accueil de l'appareil).
Installer l'APK une fois met les deux à disposition. Pour faire de Homing l'écran d'accueil, voir [Mettre Homing en
écran d'accueil](launcher-freebox.md).

## Récupérer l'APK

- **Version publiée** : page [Releases](https://github.com/gmalfray/homing-tv/releases) du dépôt,
  fichier `homing-x.y.z.apk`.
- **Toujours la dernière version** : `github.com/gmalfray/homing-tv/releases/latest/download/homing.apk`. Cette adresse ne
  change jamais et télécharge directement l'APK : celui de la dernière bêta de la 1.0, puis, une fois la 1.0 sortie,
  celui de la dernière version définitive. Dans l'app Downloader, le code `6128668` y mène.
- **Build maison** : voir [Construire et publier](release.md).

## Poser l'APK sur l'appareil

### Sur un téléphone ou une tablette

1. Avec le navigateur de l'appareil, télécharger
   [homing.apk](https://github.com/gmalfray/homing-tv/releases/latest/download/homing.apk).
2. Ouvrir le fichier et confirmer. La première fois, Android demande d'autoriser le navigateur à installer des
   applications. Ce réglage se trouve aussi dans **Paramètres > Applications > Accès spécifiques > Installer des
   applications inconnues** ; le nom des menus varie selon la marque.

### Sur un ordinateur

L'interface est celle du téléphone, à la souris et au clavier :
[les raccourcis et ce qui change](app.md#sur-ordinateur). Les trois fichiers sont joints à chaque version depuis la bêta 7.

- **Windows** 10 ou 11 : ouvrir
  [homing-windows.msi](https://github.com/gmalfray/homing-tv/releases/latest/download/homing-windows.msi). Le fichier n'a
  pas de signature payante, d'où deux avertissements possibles :
  - Edge retient le téléchargement : *…* à côté du fichier, *Conserver*, la flèche à côté de *Supprimer*, puis *Conserver quand
    même* ;
  - Windows bloque l'ouverture : *Informations complémentaires*, puis *Exécuter quand même*.
- **Linux** (Ubuntu 24.04 ou équivalent plus récent) : télécharger
  [homing-linux.AppImage](https://github.com/gmalfray/homing-tv/releases/latest/download/homing-linux.AppImage), le rendre
  exécutable dans ses propriétés, puis l'ouvrir. Homing s'ajoute alors au menu des applications. Le ranger dans un dossier où
  tu peux écrire, sinon il ne pourra pas se mettre à jour.
- **Mac** (puce Apple) : ouvrir
  [homing-mac.dmg](https://github.com/gmalfray/homing-tv/releases/latest/download/homing-mac.dmg) et glisser Homing dans
  Applications. Au premier lancement, macOS le bloque : l'autoriser dans *Réglages Système > Confidentialité et sécurité*.
  macOS demande aussi l'accès au réseau local, pour joindre un serveur Plex à la maison. Cette version n'a été essayée que sur
  les Mac de GitHub, sans carte graphique : tout s'y ouvre, mais l'image, le son et la fluidité des vidéos restent à vérifier.

Les paquets Windows et Linux contiennent Chromium, pour lire les bandes-annonces dans Homing : ils pèsent environ 300 Mo. Sous
Windows, la première bande-annonce met une trentaine de secondes à venir, les suivantes quelques secondes. Sur Mac, elles
s'ouvrent dans le navigateur, et le fichier pèse 140 Mo. Le lecteur vidéo est mpv, par
[MediaMP](https://github.com/open-ani/mediamp) ; dans le paquet Linux, il est sous licence GPL 3.

### Sur une télé ou une box, sans ordinateur

Tout se fait à la télécommande avec **Downloader** (par AFTVnews), une app gratuite du Play Store qui télécharge un
fichier à partir de son adresse.

1. Sur la télé, ouvrir le **Play Store**, chercher `Downloader` et installer **Downloader by AFTVnews**.
2. L'autoriser à installer des applications : *Paramètres > Préférences relatives à l'appareil > Sécurité et
   restrictions > Sources inconnues*, puis activer **Downloader**. C'est le chemin de la **Freebox Player POP** et de
   beaucoup de box sous Android TV. Sur un appareil Google TV, voir la note plus bas.
3. Ouvrir Downloader et saisir le code **`6128668`**. Il mène toujours à la dernière version.
   Le téléchargement démarre tout seul.
4. À la fin du téléchargement, choisir **Installer**, puis **Ouvrir**.
5. Suivre l'assistant de [premier lancement](#premier-lancement-et-réglages), puis, pour remplacer l'accueil de la
   télé, [Mettre Homing en écran d'accueil](launcher-freebox.md). Sur la Freebox aussi, cela se fait à la télécommande.

> **Sur un appareil Google TV**, « Sources inconnues » n'apparaît souvent qu'après avoir débloqué les options
> développeur : dans *Paramètres > Système > À propos*, appuyer sept fois sur **Build du système d'exploitation Android
> TV**. Downloader ouvre ensuite lui-même la page d'autorisation au moment d'installer. Les noms des menus varient selon la
> marque.

**Avec une clé USB.** Copier l'APK sur une clé en FAT32, la brancher à la télé, puis ouvrir le fichier avec un
gestionnaire de fichiers du Play Store (File Commander, X-plore...), autorisé à l'étape 2 à la place de Downloader. Il
faut un autre appareil pour préparer la clé, mais aucun réglage de débogage.

**Ce qu'on ne peut pas faire depuis la télé seule**

- **Relier Plex** demande d'ouvrir `plex.tv/link` et d'y saisir le code affiché : un téléphone, une tablette ou un
  ordinateur, n'importe où, pendant une minute.
- **Régler les téléchargements** (indexeur, Deluge, TMDb) se fait depuis le navigateur d'un autre appareil du même
  réseau. L'étape est facultative : sans elle, Homing lit la bibliothèque Plex.
- **Sur la Freebox Player POP**, la carte de lecture de la musique et la cloche des notifications demandent
  [une commande depuis un ordinateur](launcher-freebox.md#carte-de-lecture-en-cours-spotify-youtube-music). Tout le reste
  marche sans.

### Sur une télé ou une box, depuis un ordinateur (adb)

La méthode la plus pratique quand on a déjà un ordinateur sur le même réseau.

1. Sur l'appareil : activer le **débogage ADB** (souvent dans *Paramètres > Système > À propos*,
   appuyer sept fois sur le numéro de build pour débloquer les options développeur, puis activer
   « Débogage ADB » ou « Débogage réseau »).
2. Depuis l'ordinateur :

   ```bash
   adb connect IP_DE_LA_BOX:5555
   adb install -r homing-x.y.z.apk
   ```

   `-r` réinstalle par-dessus une version existante en gardant les réglages.

> Les appareils récents (Android 11+) utilisent l'**appairage sans fil** : relever l'IP et le port
> d'appairage dans *Débogage sans fil*, puis `adb pair IP:PORT` avec le code affiché, avant le
> `adb connect`.

## Premier lancement et réglages

Au premier lancement, un assistant guide la configuration. Seule la première étape est obligatoire, et il reprend
où il en était si on le quitte.

1. **Plex** : saisir le code affiché sur [plex.tv/link](https://plex.tv/link). Homing retient l'adresse du serveur
   qui répond, et demande lequel utiliser s'il y en a plusieurs.
2. **Téléchargements** : la télé affiche un QR code. Depuis un téléphone sur le même réseau, la page qui s'ouvre sert à
   renseigner :
   - l'adresse de l'**indexeur** (par défaut `https://c411.org`) et sa clé API, à générer dans le profil du site, rubrique
     Intégrations. C411 est le seul pris en charge, et il faut y avoir son propre compte ;
   - l'adresse de l'interface web de **Deluge** et son mot de passe. Derrière un reverse proxy protégé par mot de passe,
     l'adresse accepte la forme `https://utilisateur:motdepasse@seedbox.exemple.fr/deluge` ;
   - les **dossiers** de la seedbox où ranger films et séries (ils doivent correspondre aux
     dossiers surveillés par les bibliothèques Plex) ;
   - une **clé API TMDb** (v3), pour les notes, les Nouveautés et les bandes-annonces. Les versions publiées en ont
     déjà une : à remplir seulement pour utiliser la tienne (gratuite, sur `themoviedb.org`, Paramètres > API), ou avec un build maison.

   Homing teste l'indexeur et Deluge dès l'enregistrement. Sur téléphone, on saisit directement leurs adresses.
3. **Langue et qualité** : piste audio, sous-titres, et version préférée des titres à télécharger.
4. **Écran d'accueil** (télé seulement) : faire de Homing ton écran d'accueil, ou le garder comme une app, et la ville de la météo.

Tout se change ensuite dans les **Réglages**, où *Refaire la configuration* rouvre l'assistant. Un appareil déjà relié à
Plex ne le voit pas après une mise à jour.

La page de réglages n'est servie que pendant que l'écran Réglages, ou l'étape Téléchargements, est ouvert. Les jetons et
mots de passe restent dans le stockage privé de l'application.

## Mettre à jour

### Depuis Homing

Homing cherche ses nouvelles versions dans les
[Releases](https://github.com/gmalfray/homing-tv/releases) du dépôt et les télécharge, à l'ouverture puis deux
fois par jour. Quand l'une est prête, un bouton apparaît dans la barre du haut de l'accueil télé ; sur
téléphone, tout se passe dans *Réglages > Application*. **Installer** remet l'APK à Android, qui demande
de confirmer. La première fois, il faut aussi autoriser Homing à installer des applications.

- Android n'autorise pas une app ordinaire à s'installer sans confirmation. À partir d'Android 12, il peut
  s'en passer une fois Homing autorisé à installer des applications.
- Homing se ferme pendant l'installation. Il revient tout seul s'il est l'écran d'accueil ; sinon, le rouvrir.
- L'APK est contrôlé avant l'installation : empreinte publiée par GitHub, nom de l'app, version, signature.
- Une version de test (`-beta` ou `-rc`) n'est proposée qu'à un appareil qui en utilise déjà une.
- Une copie signée avec une clé d'essai (build de debug) ne peut pas se mettre à jour ainsi : passer par `adb`.
- L'interrupteur *Préparer les mises à jour* coupe la recherche et le téléchargement de fond.

Sur ordinateur, Homing cherche à chaque ouverture, puis annonce en bas de la fenêtre que la nouvelle version est prête. Dans
*Réglages > Application*, **Installer** le ferme, le remplace et le rouvre. Sur Mac, l'image disque s'ouvre et Homing se
glisse à la main dans Applications. Les réglages sont conservés.

### Depuis un ordinateur ou un fichier

Réinstaller par-dessus avec `adb install -r`, ou rouvrir le nouvel APK sur le téléphone ou, avec Downloader ou une clé
USB, sur la télé. Les
réglages et les téléchargements auto sont conservés tant que la signature de l'APK ne change pas.
