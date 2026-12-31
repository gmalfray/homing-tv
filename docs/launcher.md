# Le launcher

Le launcher est l'écran d'accueil de l'appareil, dans l'esprit de Google TV : le titre sélectionné en
grand, une rangée d'applications favorites, puis des rangées de contenu en cartes paysage. Il vit dans le
même APK que l'application et partage ses réglages. Pour l'activer, voir
[Mettre Homing en écran d'accueil](launcher-freebox.md).

## Vue d'ensemble

En haut, le **bandeau** présente le titre sélectionné et le nom de sa rangée. En dessous viennent les
**applications favorites**, puis les rangées : Nouveautés, Continuer à regarder, Ma liste, C'est de saison, Ma
sélection de films, Ma sélection de séries, Les plus vus, ajouts récents par bibliothèque, Téléchargements auto à venir, Sorties à venir, Tendances cette semaine, Au cinéma en ce moment.
« C'est de saison » propose des films selon la date (Noël, Saint-Valentin, Halloween...) et disparaît le reste de
l'année ; « Organiser l'accueil » la nomme « Actualité » et permet de la placer même quand elle n'est pas là. « Ma sélection de films » et « Ma sélection
de séries » proposent chaque jour d'autres titres bien notés parmi les thèmes cochés dans la roue dentée ou dans
« Organiser l'accueil » (science-fiction, fantastique...) ; sans thème, elles ne s'affichent pas. « Téléchargements auto à venir » ne montre que les titres en téléchargement auto ; « Sorties à venir », les vingt films et nouvelles
séries les plus attendus, par date. Une horloge bleue, en bas à droite d'une vignette, marque un titre en téléchargement auto
qui n'est ni dans la bibliothèque ni encore à télécharger. Derrière une
Freebox s'y ajoute « En ce moment à la TV ».

![Accueil du launcher sur une télé](img/launcher/accueil.png)

La barre du haut contient, de gauche à droite :

- le bouton du **menu** ;
- **Accueil** et **Applications** (toutes les applis installées) ;
- **Replay**, si l'appli de la Freebox est là ;
- un raccourci vers le **Play Store** (icône de sac), s'il est installé ;
- la météo, la loupe, la roue dentée, le profil Google et l'horloge.

La roue dentée mène à « Organiser l'accueil », aux réglages de Homing et à ceux d'Android.

## Menu caché

Un **double appui rapide sur Gauche** ouvre le menu de n'importe où ; le bouton en haut à gauche aussi.
Il glisse par-dessus l'écran et donne toutes les bibliothèques, Recherche, Nouveautés, Sorties à venir, Téléchargements auto,
Ma liste, Téléchargements et Réglages. **Droite** ou **Retour** le referment. Garder Gauche enfoncée fait seulement
défiler la rangée. À la fermeture, on retrouve la carte de départ. Depuis un écran ouvert par le menu,
un seul Retour ramène au launcher.

![Menu caché ouvert par-dessus l'accueil](img/launcher/menu.png)

## Recherche

La recherche garde l'habillage du launcher : même fond, qui suit le titre sélectionné, et résultats en
cartes paysage, avec l'année et un repère « dans ta bibliothèque » ou « à télécharger ».

## Bandes-annonces

Quand on s'arrête sur un titre, sa bande-annonce démarre à la place de l'image, en haut à droite, sans le son. Elle est
en français si une version nette existe, sinon en anglais. S'il n'existe encore qu'un teaser, c'est lui qui passe. Elle s'arrête dès qu'on ouvre un menu ou un panneau.

Sur « En ce moment à la TV », c'est le direct de la chaîne qui démarre, par le service
[Multiposte](https://assistance.free.fr/articles/utiliser-le-service-multiposte-99) de Free : France 2, France 3,
France 5, Arte, BFM TV, CNEWS et Gulli. Free n'y diffuse pas TF1, M6, W9, TMC et TFX : on y voit la bande-annonce du
film ou de la série en cours, quand elle existe, sinon l'image du programme. Un passage de direct dure deux minutes.

- **Rangée par rangée** : dans « Organiser l'accueil », l'interrupteur **Bande-annonce auto** la coupe
  pour une rangée, qui garde alors l'image fixe. Pour les chaînes, il s'appelle **Aperçu auto**.
- **Délai et son** : *Réglages de Homing > Accueil* propose un départ après 0,5, 1, 2,5, 5 ou
  10 secondes, avec ou sans le son.
- **Enchaînement** : à la fin d'une bande-annonce, la sélection passe au titre suivant et fait le tour de la
  rangée. Un titre sans bande-annonce garde son image 5 secondes ; une saison ou un épisode joue celle
  de sa série. Elle s'arrête de retour au titre de départ, ou après une
  demi-heure sans toucher la télécommande. Un appui reprend la main à tout moment. *Réglages de Homing > Accueil*
  permet de le couper : la bande-annonce passe alors une ou plusieurs fois sur le même titre.
- **Touche muet** : elle allume et coupe le son de l'aperçu, une fois
  [le service d'accessibilité activé](launcher-freebox.md#touche-muet-pendant-laperçu).

Quand l'appareil manque de mémoire, l'aperçu attend une à cinq minutes avant de reprendre, et l'image fixe reste
affichée. Sur un appareil d'entrée de gamme, il ne joue jamais et ces interrupteurs ne s'affichent pas.

## Chargement

À l'ouverture, le launcher réaffiche aussitôt le dernier contenu connu, gardé sur l'appareil, puis le
met à jour en une seule fois quand les sources ont répondu. À la toute première ouverture, les rangées
se remplissent de haut en bas, chacune à sa place définitive. Le focus va sur la première rangée et n'en
bouge plus. Si une source est lente, les autres rangées n'attendent pas plus de trois secondes (une
seconde et demie pour une mise à jour).

Si le serveur Plex ne répond pas et qu'il n'y a rien à afficher, un message le dit, avec un bouton
**Réessayer**. Le launcher réessaie aussi de lui-même à chaque retour sur l'accueil.

## Applications favorites

- **Lancer** une appli : OK sur sa tuile.
- **Ajouter / retirer** des favoris : tuile **+** en fin de rangée, ou appui long dans l'onglet
  **Applications**.
- **Réordonner** : **appui long** sur une tuile, puis **Déplacer** (bordure ambre), **flèches
  gauche/droite** pour la déplacer, **OK** pour valider.
- **Arrêter ou désinstaller** : **appui long** sur une tuile, dans la barre des favoris ou dans l'onglet
  **Applications**. « Désinstaller » ouvre la confirmation d'Android ; il n'est pas proposé pour une appli
  livrée avec l'appareil. « Arrêter » ferme ce qui tourne en arrière-plan (jusqu'à Android 13). « Forcer
  l'arrêt » ouvre la page Android de l'appli, car seul le système peut le faire.
- **Masquer** : dans l'onglet **Applications**, **appui long** puis **Masquer**, pour cacher par exemple les
  outils de diagnostic de la box. La case **Masquées**, en fin de grille, les montre ; un appui
  long y propose **Réafficher**.

![Menu d'une application, ouvert par un appui long](img/launcher/menu-application.png)

## Naviguer entre les rangées

Haut et bas mènent à la première carte d'une rangée, ou à la dernière carte quittée si on l'a déjà
parcourue. Gauche et droite restent dans la rangée, qui défile carte par carte : on voit toujours des
cartes entières, entre les marges de l'écran. Les cartes portent le logo-titre du film ou de la série, ou
son nom en texte s'il n'en existe pas.

Un **appui long** sur un titre de « Continuer à regarder » propose de le retirer de la rangée ; la
progression de lecture est conservée. Sur un titre de « Ma liste », il propose de le retirer de la
watchlist Plex, donc de tous les appareils. Homing demande confirmation dans les deux cas.

## Organiser les rangées

« Organiser l'accueil », dans la roue dentée, règle l'ordre des rangées, celles à afficher et celles qui
lancent leur bande-annonce toutes seules. Les applications favorites restent toujours en tête. Le réglage
vaut aussi pour l'accueil de l'application sur la même télé. « Continuer à regarder » y porte le nom
« Reprendre ».

![Écran « Organiser l'accueil » sur une télé](img/launcher/organiser.png)

## En cours de lecture

Quand une appli joue de la musique (Spotify, YouTube Music…), une carte de contrôle s'affiche sous
le bandeau : titre, artiste, pochette, et les commandes précédent / lecture-pause / suivant / arrêter.

Pendant que la musique joue, l'aperçu des bandes-annonces ne démarre pas : il pourrait la mettre en pause.

Le bouton **Arrêter** masque la carte ; elle ne revient que si l'application se remet réellement à
jouer. L'accès aux notifications se donne une fois, via la carte « Contrôler la musique depuis
l'accueil ». La Freebox Player POP n'a pas cet écran : voir
[la commande à lancer depuis un ordinateur](launcher-freebox.md#carte-de-lecture-en-cours-spotify-youtube-music).

## Notifications

Une **cloche** apparaît dans la barre du haut dès qu'il y a une notification (mise à jour, alerte de compte,
message d'une application), avec leur nombre. Elle ouvre la liste : OK pour ouvrir, appui long pour effacer.
La liste est aussi dans l'engrenage, *Notifications*. La musique et les services qui tournent en permanence
n'y sont pas. Elle utilise le même accès aux notifications que la carte de lecture.
