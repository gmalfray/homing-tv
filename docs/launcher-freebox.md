# Mettre Homing en écran d'accueil

Homing contient un launcher qui peut remplacer l'écran d'accueil de l'appareil. L'app et le launcher
sont dans le **même APK** : une fois Homing installé ([Installer Homing](installation.md)), tout se règle
dans *Réglages > Accueil*.

![Panneau « Écran d'accueil » des Réglages](img/launcher/ecran-accueil.png)

*Sur une box classique. Sur la Freebox, un bouton « Remplacer Oqee par Homing » prend la place de
l'interrupteur.*

| Appareil | Comment faire |
|----------|---------------|
| Freebox Player POP | [Remplacer Oqee par Homing](#freebox-player-pop), depuis la télé |
| Appareil Google TV | Même méthode que la Freebox : *Réglages > Accueil*, remplacer l'accueil d'origine, puis activer le service d'accessibilité |
| Autre box ou télé Android TV | [Choisir Homing dans Android](#box-android-tv-classique) |
| Garder l'accueil d'origine | [Homing en app seule](#homing-en-app-seule) |

## Freebox Player POP

Le Player POP s'ouvre sur **Oqee**, une app système qu'Android fait passer avant Homing, même si Homing
est choisi. Homing prend sa place grâce à un service d'accessibilité, à activer une fois. Oqee reste
installé et activé, et aucun ordinateur n'est nécessaire.

1. Dans Homing, ouvrir *Réglages > Accueil* et choisir **Remplacer Oqee par Homing**.
2. Si le panneau indique qu'il reste une étape, choisir **Ouvrir les réglages d'Android**, puis aller dans
   *Préférences relatives à l'appareil > Accessibilité*.
3. Activer **Homing : touches de la télécommande**.

La touche **Accueil** ouvre alors Homing.

Elle quitte aussi l'économiseur d'écran. Dans le launcher, elle ferme la fenêtre ouverte ; sans fenêtre,
elle ramène à la première rangée. Après une mise à jour de Homing, le launcher se rouvre tout seul en
quelques secondes, sauf si une autre app était à l'écran et lisait une musique ou une vidéo.

> **Après un redémarrage**, la box s'ouvre sur Free TV, pas sur Homing. Appuyer sur Accueil pour le
> retrouver.

Ce service retient la touche Accueil et, pendant un aperçu, la touche muet. D'Oqee, il ne lit que le nom
de l'écran affiché, jamais son contenu.

### Revenir à Oqee

*Réglages > Accueil > **Revenir à Oqee***. Couper le service d'accessibilité a le même effet sur
la touche Accueil.

### Avec un ordinateur

C'était la seule méthode avant l'arrivée du bouton : désactiver complètement l'accueil Oqee. Elle reste
utile si le service d'accessibilité ne convient pas. Activer le **débogage ADB** dans les options
développeur du Player, puis :

```bash
adb connect IP_DU_PLAYER:5555      # IP du Player, à relever dans ses réglages réseau
adb -s IP_DU_PLAYER:5555 shell pm disable-user --user 0 net.oqee.launcher
```

> Désactiver **`net.oqee.launcher`** (l'écran d'accueil), surtout pas `net.oqee.androidtv`
> (l'application de TV en direct et de replay), qui continue de servir.

Oqee reste désactivé après un redémarrage. Pour le réactiver, par exemple avant de passer à la méthode
sans ordinateur :

```bash
adb -s IP_DU_PLAYER:5555 shell pm enable net.oqee.launcher
```

## Box Android TV classique

Sur la plupart des box et télés Android TV, pas besoin de désactiver quoi que ce soit : le système
propose un **sélecteur d'accueil**. Quatre méthodes, de la plus simple à la plus directe :

- **Depuis Homing** : *Réglages > Accueil > Choisir l'écran d'accueil*, qui ouvre le réglage
  d'Android.
- **Par les réglages d'Android** : *Paramètres > Applications > Applications par défaut > Écran d'accueil*,
  puis choisir **Homing**.
- **Par le bouton Accueil** : appuyer sur Accueil ; si plusieurs launchers sont installés, Android
  demande lequel utiliser et propose « Toujours ».
- **En ligne de commande** :

  ```bash
  adb shell cmd package set-home-activity io.github.gmalfray.homing/.LauncherActivity
  ```

Pour revenir à l'accueil d'origine, refaire *Applications par défaut > Écran d'accueil* et
sélectionner le launcher du constructeur.

> La commande `set-home-activity` fonctionne sur la plupart des appareils mais **pas sur la Freebox
> POP**, où Oqee est prioritaire, ni là où l'accueil de Google TV l'est (vu sur un stick Xiaomi). Le panneau « Écran
> d'accueil » le détecte et propose alors de le remplacer, comme sur la Freebox.

## Homing en app seule

Pour garder l'écran d'accueil d'origine, désactiver *Réglages > Accueil > **Utiliser Homing comme
écran d'accueil***. La touche Accueil ouvre l'autre écran d'accueil, et Homing s'ouvre par son icône. Sur
la Freebox avec Oqee activé, ce réglage est remplacé par les boutons décrits plus haut.

Homing refuse de se désactiver si l'appareil n'a aucun autre écran d'accueil actif. Si l'autre disparaît
plus tard, Homing redevient disponible à son prochain démarrage.

## Carte de lecture en cours (Spotify, YouTube Music…)

Le launcher peut afficher une carte « en cours de lecture » qui pilote la musique du système, et une
cloche pour les notifications. Les deux ont besoin d'un accès aux notifications, à accorder une fois :
sur l'accueil, carte **« Contrôler la musique depuis l'accueil » > Activer**, ce qui ouvre les réglages
Android où cocher **Homing**.

La **Freebox Player POP** n'a pas cet écran de réglage : la carte d'activation ne s'y affiche pas. L'accès se donne
depuis un ordinateur (`disallow_listener` pour le retirer) :

```bash
adb -s IP_DU_PLAYER:5555 shell cmd notification allow_listener \
  io.github.gmalfray.homing/io.github.gmalfray.homing.data.media.HomingNotificationListener
```

## Touche muet pendant l'aperçu

Sur l'accueil, la bande-annonce démarre après 2,5 s sur un titre, sans le son, puis la sélection passe au titre suivant (délai,
son et enchaînement réglables dans *Réglages > Accueil*). La touche **muet**
l'allume et le coupe, une fois le service d'accessibilité **Homing : touches de la télécommande**
activé. C'est le même service que pour [remplacer Oqee](#freebox-player-pop). Sans lui, un double appui
sur Haut mène au bouton qui allume le son.

L'activer dans les paramètres de l'appareil, menu **Accessibilité**. Sur la **Freebox Player POP** :
*Paramètres > Préférences relatives à l'appareil > Accessibilité*.

Depuis un ordinateur, regarder d'abord ce qui est déjà actif, car la deuxième commande remplace toute la
liste (séparer plusieurs services par `:`) :

```bash
adb -s IP_DU_PLAYER:5555 shell settings get secure enabled_accessibility_services
adb -s IP_DU_PLAYER:5555 shell settings put secure enabled_accessibility_services \
  io.github.gmalfray.homing/io.github.gmalfray.homing.data.media.RemoteKeysService
adb -s IP_DU_PLAYER:5555 shell settings put secure accessibility_enabled 1
```

## Vérifier

- Le bouton Accueil ouvre Homing.
- *Réglages > Accueil* indique « Homing est l'écran d'accueil de ta télé ».
- La rangée des applications favorites s'affiche ; un appui long sur une tuile ouvre son menu.
- Un double appui rapide sur Gauche ouvre le menu caché.
- La roue dentée > **Organiser l'accueil** ouvre le réglage d'ordre et de masquage des rangées.
