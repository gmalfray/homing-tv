<img src="docs/img/logo.png" alt="Logo de Homing : une maison entourée de points" width="120">

# Homing

[![Développé avec Claude](https://img.shields.io/badge/D%C3%A9velopp%C3%A9_avec-Claude-D97757?style=for-the-badge&labelColor=black&logo=claude&logoColor=white)](https://claude.com/product/claude-code)

> **Homing, votre télé retrouve le chemin de la maison.**

Homing lit ta bibliothèque Plex sur une télé Android TV, un téléphone ou un ordinateur, et peut remplacer l'écran d'accueil de
la box. Quand un film ou une série manque, il peut aussi le télécharger sur ta seedbox.

J'ai créé Homing pour mes besoins personnels, et je le partage au cas où il serait utile à d'autres.

![Le launcher Homing en écran d'accueil](docs/screenshots/launcher.jpg)

## Ce qu'il te faut

- **Obligatoire** : un appareil sous Android 8 ou plus récent, ou un ordinateur, et un compte Plex qui a accès à un serveur,
  le tien ou celui d'un proche.
- **Pour télécharger** : un compte sur l'indexeur C411, le seul pris en charge, et un serveur Deluge. Sans eux, tu regardes
  ta bibliothèque, mais rien ne se télécharge. L'écran Nouveautés, lui, demande C411.

## Démarrage rapide

[Sur la télé](#sur-la-télé), [sur un téléphone](#sur-un-téléphone) ou [sur un ordinateur](#sur-un-ordinateur).

### Sur la télé

1. Sur la télé, ouvre l'app **Downloader** (gratuite, sur le Play Store) et saisis ce code :

   ```
   6128668
   ```

2. Ouvre Homing, puis tape le code affiché sur [plex.tv/link](https://plex.tv/link).
3. Suis l'assistant. À la question « Veux-tu faire de Homing ton écran d'accueil ? », choisis :

#### Homing comme simple app

Réponds **Non**. C'est prêt : ta télé garde son écran d'accueil, et Homing s'ouvre comme les autres apps.

#### Homing comme écran d'accueil

Réponds **Oui**. Il reste un réglage d'Android, que l'assistant t'ouvre :

- **Freebox Player POP et appareils Google TV** : dans *Accessibilité*, active **Homing : touches de la télécommande**.
- **Autre box ou télé** : choisis **Homing** comme écran d'accueil.

La touche Accueil de la télécommande ouvre alors Homing. Tu peux changer d'avis dans *Réglages > Accueil* :
[plus de détails](docs/launcher-freebox.md).

### Sur un téléphone

1. Avec le navigateur du téléphone, télécharge
   [homing.apk](https://github.com/gmalfray/homing-tv/releases/latest/download/homing.apk).
2. Ouvre le fichier et accepte l'installation. La première fois, Android te demande d'autoriser ton navigateur à installer des
   applications.
3. Ouvre Homing, puis tape le code affiché sur [plex.tv/link](https://plex.tv/link). C'est prêt : le reste de l'assistant est
   facultatif.

### Sur un ordinateur

Télécharge Homing pour [Windows](https://github.com/gmalfray/homing-tv/releases/latest/download/homing-windows.msi),
[Linux](https://github.com/gmalfray/homing-tv/releases/latest/download/homing-linux.AppImage) ou
[Mac](https://github.com/gmalfray/homing-tv/releases/latest/download/homing-mac.dmg) (pas encore essayé hors des
machines de GitHub), puis ouvre-le. Windows et macOS affichent un avertissement la première fois :
[comment le passer](docs/installation.md#sur-un-ordinateur).

### Un souci ?

La télé refuse d'installer ? Autorise Downloader dans ses *Sources inconnues* :
[où trouver ce réglage](docs/installation.md#sur-une-télé-ou-une-box-sans-ordinateur). Pour installer avec un
ordinateur ou une clé USB, voir [Installer Homing](docs/installation.md).

## Ce que fait Homing

- **Écran d'accueil** : les sorties du moment avec leur bande-annonce, tes applis favorites, la météo et ta bibliothèque.
- **Lecture** : reprise, audio et sous-titres français d'office, épisode suivant, génériques passés.
- **Découverte** : dernières sorties, sorties à venir, recherche au clavier ou à la voix.
- **Téléchargement** : un appui envoie la meilleure version à Deluge, et les nouveaux épisodes arrivent tout seuls.
- **Téléphone** : la même bibliothèque au doigt, la diffusion vers une télé et les commandes sur l'écran verrouillé.
- **Ordinateur** : les écrans du téléphone à la souris et au clavier, sous Windows, Linux et macOS.

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/bibliotheque.jpg" alt="Bibliothèque de films"></td>
    <td width="50%"><img src="docs/screenshots/fiche.jpg" alt="Fiche d'un film"></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/lecteur.jpg" alt="Lecteur vidéo"></td>
    <td width="50%"><img src="docs/screenshots/nouveautes.jpg" alt="Écran Nouveautés"></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/ordinateur-bibliotheque.jpg" alt="Bibliothèque sur un ordinateur"></td>
    <td width="50%"><img src="docs/screenshots/ordinateur-lecteur.jpg" alt="Lecteur vidéo sur un ordinateur"></td>
  </tr>
</table>

## Pour aller plus loin

- [Installer Homing](docs/installation.md) : tous les appareils, les téléchargements, les mises à jour.
- [Mettre Homing en écran d'accueil](docs/launcher-freebox.md) : sur une Freebox Player POP ou une autre box, et revenir en
  arrière.
- [L'application](docs/app.md) et [Le launcher](docs/launcher.md) : le tour des écrans.
- [Créer ton propre service en ligne](docs/service-suivi.md) : dépasser les limites du service par défaut.
- [Sécurité et données](SECURITY.md) : ce qui sort de l'appareil, et comment signaler une faille.
- [Construire et publier](docs/release.md) : compiler Homing soi-même.

## État du projet

Homing est en bêta de la 1.0. Il tourne tous les jours sur une Freebox Player POP et un téléphone. Sur d'autres appareils, la
lecture et la navigation à la télécommande restent à vérifier. La version ordinateur est toute récente :
[dis-moi](../../issues/new/choose) si quelque chose ne marche pas.

La 1.0 sortira après un mois sans plantage ni défaut gênant. La suite (d'autres langues, d'autres opérateurs, Radarr et Sonarr,
Jellyfin) est dans la [feuille de route](../../milestones) : un 👍 ou un commentaire aide à choisir.

## Fait avec l'IA

Homing est développé avec l'aide de l'IA : une grande partie du code et de la documentation est écrite avec
[Claude Code](https://claude.com/product/claude-code), d'Anthropic, puis essayée sur de vrais appareils.

## Licence

Le code est sous [licence MIT](LICENSE) : tu peux le réutiliser et le modifier, en gardant la mention de son
auteur.

## Mentions

Les captures montrent une bibliothèque d'exemple, avec surtout les films libres de la
[Fondation Blender](https://studio.blender.org/films/). Affiches et fonds viennent de TMDb.

Homing est un projet indépendant, sans lien avec Plex, C411, Free ni les plateformes dont il affiche le nom ou
le logo. Il n'héberge et ne fournit aucun contenu. Ne télécharge que des contenus que tu as le droit d'obtenir.

Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.
Les génériques d'épisodes que Plex n'a pas repérés viennent de [TheIntroDB](https://theintrodb.org).

Les polices Bricolage Grotesque et DM Sans sont sous licence OFL (voir `OFL-BricolageGrotesque.txt` et
`OFL-DMSans.txt`).
