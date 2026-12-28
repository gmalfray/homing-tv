<img src="docs/img/logo.png" alt="Logo de Homing : une maison entourée de points" width="120">

# Homing

[![Développé avec Claude](https://img.shields.io/badge/D%C3%A9velopp%C3%A9_avec-Claude-D97757?style=for-the-badge&labelColor=black&logo=claude&logoColor=white)](https://claude.com/product/claude-code)

> **Homing, votre télé retrouve le chemin de la maison.**

Homing lit ta bibliothèque Plex sur une télé Android TV et peut remplacer l'écran d'accueil de la box. Quand un film ou une
série manque, il peut aussi le télécharger sur ta seedbox.

J'ai créé Homing pour mes besoins personnels, et je le partage au cas où il serait utile à d'autres.

![Le launcher Homing en écran d'accueil](docs/screenshots/launcher.jpg)

## Démarrage rapide

Il te faut une télé ou une box sous Android 8 ou plus récent, et un compte Plex.

1. **Installe.** Sur la télé, ouvre l'app **Downloader** (gratuite, sur le Play Store) et saisis :

   ```
   github.com/gmalfray/homing-tv/releases/latest/download/homing.apk
   ```

2. **Relie Plex.** Ouvre Homing, puis tape le code affiché sur [plex.tv/link](https://plex.tv/link).
3. **C'est prêt.** L'assistant te propose encore les téléchargements, la langue et l'écran d'accueil. Tout peut se régler plus
   tard.

La télé refuse d'installer ? Autorise Downloader dans ses *Sources inconnues* :
[où trouver ce réglage](docs/installation.md#sur-une-télé-ou-une-box-sans-ordinateur). Pour un téléphone, un ordinateur ou une
clé USB, voir [Installer Homing](docs/installation.md).

## Ce que fait Homing

- **Écran d'accueil** : les sorties du moment avec leur bande-annonce, tes applis favorites, la météo et ta bibliothèque.
- **Lecture** : reprise, audio et sous-titres français d'office, épisode suivant, génériques passés.
- **Découverte** : dernières sorties, sorties à venir, recherche au clavier ou à la voix.
- **Téléchargement** : un appui envoie la meilleure version à Deluge, et les nouveaux épisodes arrivent tout seuls.
- **Téléphone** : la même bibliothèque au doigt, la diffusion vers une télé et les commandes sur l'écran verrouillé.

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/bibliotheque.jpg" alt="Bibliothèque de films"></td>
    <td width="50%"><img src="docs/screenshots/fiche.jpg" alt="Fiche d'un film"></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/lecteur.jpg" alt="Lecteur vidéo"></td>
    <td width="50%"><img src="docs/screenshots/nouveautes.jpg" alt="Écran Nouveautés"></td>
  </tr>
</table>

Pour les téléchargements, il faut en plus un compte sur l'indexeur C411, le seul pris en charge, et un serveur Deluge.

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
lecture et la navigation à la télécommande restent à vérifier : [dis-moi](../../issues/new/choose) si quelque chose ne marche
pas.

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
