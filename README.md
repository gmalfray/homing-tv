<img src="docs/img/logo.png" alt="Logo de Homing : une maison entourée de points" width="120">

# Homing

[![Développé avec Claude](https://img.shields.io/badge/D%C3%A9velopp%C3%A9_avec-Claude-D97757?style=for-the-badge&labelColor=black&logo=claude&logoColor=white)](https://claude.com/product/claude-code)

> **Homing, votre télé retrouve le chemin de la maison.**

**L'écran d'accueil de ta box Android TV, ta bibliothèque Plex et tout ce qui n'y est pas encore,
sur la même télécommande.**

Homing remplace l'accueil de la box par un launcher à la Google TV : les sorties du moment en
grand avec leur bande-annonce, la météo, tes applis favorites et ta bibliothèque en rangées. Derrière,
une application pensée pour une seedbox lit les films et séries de ton serveur Plex, et quand un
titre manque, elle le trouve sur l'indexeur C411 et lance le téléchargement dans Deluge.
Quelques minutes plus tard, il apparaît dans la bibliothèque, prêt à être regardé. Sans quitter le
canapé, sans ordinateur.

J'ai créé Homing pour mes besoins personnels, et je le partage au cas où il serait utile à d'autres.

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/launcher.jpg" alt="Le launcher Homing en écran d'accueil"></td>
    <td width="50%"><img src="docs/screenshots/menu.jpg" alt="Le menu caché de Homing, ouvert par-dessus l'accueil"></td>
  </tr>
  <tr>
    <td align="center">Le launcher, écran d'accueil de la box</td>
    <td align="center">Le menu caché, ouvert d'un double appui sur Gauche</td>
  </tr>
</table>

## En bref

- **Écran d'accueil** : un launcher qui remplace celui du constructeur, avec les sorties du moment
  et leur bande-annonce, météo, horloge, applications favorites et rangées de ta bibliothèque. Il est
  dans le même APK que l'application, et s'active depuis les Réglages (testé sur Freebox Player POP).
  Tu peux aussi garder l'accueil d'origine et ouvrir Homing comme une app.
- **Regarder** : accueil avec « Reprendre » et les ajouts récents, fiches complètes, lecture directe
  avec reprise, pistes audio et sous-titres.
- **Découvrir** : les dernières arrivées sur l'indexeur, les sorties à venir, avec notes, bandes-annonces et un repère sur
  ce que tu as déjà.
- **Récupérer** : une recherche qui fouille d'abord ta bibliothèque, puis l'indexeur. Un appui suffit
  pour envoyer la meilleure version à Deluge.
- **Garder pour plus tard** : « Ma liste » est la watchlist de ton compte Plex, la même sur tous tes
  appareils, avec sa rangée sur l'accueil.
- **Téléchargement auto** : active-le sur une série ou un film à venir, Homing récupère seul les nouveaux
  épisodes et le film en version française.

## Visite guidée

### Le launcher

Le même APK fournit un écran d'accueil complet pour la box, qui remplace celui du constructeur.
En haut, le titre sélectionné s'affiche en grand, puis sa bande-annonce démarre en fond. Dans la barre du
haut : les applications installées, un raccourci vers le Play Store, la météo, la recherche, les réglages
et l'heure. Tes applications favorites (Homing, Netflix, YouTube...) se lancent d'un appui et se
réordonnent à la télécommande. Viennent ensuite les rangées, dont « Continuer à regarder », « Ma liste »,
« C'est de saison » (des films de Noël en décembre, par exemple), « Ma sélection » (des films et des
séries selon tes thèmes préférés), les ajouts récents de ta bibliothèque et
« Au cinéma en ce moment ».

Un double appui rapide sur **Gauche** ouvre le menu caché, avec les bibliothèques et tous les écrans de
Homing. « Organiser l'accueil », dans la roue dentée, règle l'ordre des rangées, celles à afficher et
celles qui lancent leur bande-annonce toutes seules.

Tour complet dans [Le launcher](docs/launcher.md), activation dans
[Mettre Homing en écran d'accueil](docs/launcher-freebox.md).

![Launcher Homing en écran d'accueil](docs/screenshots/launcher.jpg)

### L'application

Sur la télé, l'application ouvre le même accueil que le launcher, sans les applications de l'appareil.
Sur un téléphone ou une tablette, elle garde une interface tactile, avec les mêmes bibliothèques, fiches
et téléchargements. Détails dans [L'application](docs/app.md).

### Bibliothèque

Une grille d'affiches chargée au fil du défilement, avec des tris (A à Z, récents, mieux notés,
année, récemment vus) et des filtres par genre ou par état vu. Les filtres restent en place quand
on revient d'une fiche.

![Bibliothèque de films](docs/screenshots/bibliotheque.jpg)

### Fiche

Titre, année, durée, genres, classification d'âge et notes IMDb, Rotten Tomatoes et TMDb. Le
résumé, la réalisation, la distribution (chaque visage ouvre la filmographie de l'acteur), et pour
une série les saisons et les épisodes. Les boutons lancent la lecture, la bande-annonce, marquent
comme vu ou ajoutent le titre à « Ma liste », qui est la watchlist du compte Plex.

![Fiche d'un film](docs/screenshots/fiche.jpg)

### Lecteur

Lecture directe du fichier avec Media3 (ExoPlayer), reprise à la dernière position, sauts de dix
secondes et choix des pistes audio et des sous-titres. Si l'appareil ne sait pas décoder le
fichier, Homing demande à Plex un flux transcodé.

L'audio français et les sous-titres français forcés sont pris d'office (*Réglages > Lecture*).
Un autre choix fait pendant un épisode est retenu pour toute la série.

Depuis le téléphone, la vidéo se diffuse aussi sur un appareil Google Cast (Chromecast, Freebox, télé Android) ou sur une télé DLNA (Samsung, LG, Sony et d'autres).

La vidéo lancée sur la télé se commande aussi depuis l'écran verrouillé du téléphone, une fois les deux reliés par un code.

![Lecteur](docs/screenshots/lecteur.jpg)

### Nouveautés

Les films et séries arrivés sur l'indexeur aujourd'hui ou dans les sept derniers jours, filtrables par année, les
derniers arrivés d'abord. Affiches et notes viennent de TMDb. Un repère signale ce qui est déjà dans ta bibliothèque.

![Nouveautés](docs/screenshots/nouveautes.jpg)

Un titre qui n'est pas chez toi ouvre une fiche avec la section « Disponible au téléchargement » :
Homing met en avant la version recommandée (langue, qualité, source, audio, codec, taille,
sources actives) et garde les autres à portée de main. « Télécharger » l'envoie à Deluge, rangée
dans le dossier des films ou des séries. La langue et la qualité recommandées se choisissent dans
*Réglages > Téléchargements* (français et 1080p par défaut).

![Fiche d'une nouveauté avec la version recommandée](docs/screenshots/telechargement.jpg)

### Sorties à venir

Un écran du menu y est consacré : les films qui arrivent au cinéma, ceux qui sortent en numérique et les
nouvelles séries des six prochains mois, classés par date. Les dates viennent de TMDb. Une petite horloge
bleue marque les titres en téléchargement auto, ici comme sur les vignettes de l'accueil.

### Recherche

Au clavier ou à la voix. Les résultats de ta bibliothèque Plex s'affichent pendant que tu tapes. Ceux de
l'indexeur arrivent juste en dessous, dans « À télécharger ». Avant de taper, un bouton ouvre la sélection de films
du moment (Noël, Saint-Valentin, Halloween et d'autres fêtes), à trier et à filtrer comme une bibliothèque.

![Recherche](docs/screenshots/recherche.jpg)

### Réglages

Les réglages sont rangés par rubriques : Accueil, Lecture, Téléchargements (dont tout ce qui touche à
l'indexeur), Comptes et services (Plex, TMDb, Deluge), Depuis un téléphone (sur la télé) et Application.

Avec plusieurs télés reliées au même compte Plex, les préférences sont communes : rangées de l'accueil, thèmes, météo,
bandes-annonces, langue, sous-titres, version recommandée. Un changement fait sur l'une suit sur les autres. Pour
qu'une télé garde les siennes, coupe « Mêmes préférences sur toutes mes télés » dans Application, sur cette télé.

Pas besoin de saisir une clé API à la télécommande. Dans « Depuis un téléphone », Homing affiche un QR code :
tu le scannes, la page de réglages s'ouvre sur ton téléphone avec le code d'appairage déjà rempli, et tu fais
le reste au clavier.

La page « État du serveur » permet de jeter un œil à Plex sans y toucher : lectures en cours, transcodage,
réglages du serveur. Avec Plex Pass, tu as aussi le processeur et la mémoire.

![Réglages](docs/screenshots/reglages.jpg)

### Décors de fête

Les 24 et 25 décembre, le logo met son bonnet, une guirlande s'allume, la neige tombe sur l'accueil et se pose sur les
vignettes. Le 31
décembre et le 1er janvier, c'est un feu d'artifice. La Saint-Valentin, Pâques, la Fête de la musique, le 14 juillet
et Halloween ont aussi le leur, et le logo sa coiffe : elle tombe sur le toit au
démarrage. L'icône de Homing la porte aussi, sur la télé et le téléphone. Tout arrive et repart selon la date de
l'appareil ; l'icône attend que Homing ne soit plus affiché pour changer.
*Réglages > Accueil > Décors de fête* les coupe.

### Et aussi

- **Téléchargement auto des sorties.** Depuis la fiche d'un film ou d'une série à venir, tu appuies sur
  « Téléchargement auto ». Dès que sa date est connue, le titre apparaît dans la rangée « Téléchargements auto à
  venir » de l'accueil. Quand la version
  française paraît, Homing lance le téléchargement. Le film quitte alors la liste ; la série, elle, y reste pour
  la suite.
- **Téléchargement auto des séries.** Même principe depuis la fiche d'une série. Toutes les six heures, ou quand tu le demandes,
  Homing cherche les nouveaux épisodes et envoie à Deluge la meilleure version française qu'il trouve : FRENCH,
  TRUEFRENCH, VFF ou MULTi. Jamais de VFQ, de VOSTFR ni de version seulement sous-titrée. Seuls les épisodes
  sortis après l'activation sont récupérés, et jamais en double. Si un téléchargement ne reçoit rien
  pendant 24 heures, Homing essaie une autre version, trois au maximum.
- **Téléchargements auto à plusieurs.** Les comptes d'un même serveur Plex voient les listes les uns des autres. Un titre
  déjà pris par quelqu'un n'est pas téléchargé deux fois : son bouton est grisé sur la fiche, « Déjà pris par Marie ».
  Ta liste peut rester privée ; les autres voient alors « Déjà pris », sans ton nom.
- **Téléchargements.** Tu peux suivre l'avancement des torrents dans Deluge, les téléchargements en cours d'abord.
  La même jauge apparaît sur la fiche du titre. Quand un téléchargement se termine, Homing demande à Plex
  d'analyser ses bibliothèques.

## Installer

1. Télécharger le dernier `homing-x.y.z.apk` sur la page
   [Releases](https://github.com/gmalfray/homing-tv/releases). Un seul APK contient l'application
   et le launcher. Android 8.0 ou plus récent.
2. L'installer sur la télé. À la télécommande, sans ordinateur : avec l'app Downloader du Play Store ou une clé USB, voir
   [Installer Homing](docs/installation.md#sur-une-télé-ou-une-box-sans-ordinateur). Ou depuis un ordinateur du même
   réseau, débogage ADB activé sur l'appareil :

   ```bash
   adb connect IP_DE_LA_BOX:5555
   adb install -r homing-x.y.z.apk
   ```

   `-r` met à jour une version existante en gardant les réglages. Sur un téléphone, il suffit
   d'ouvrir l'APK. Tous les cas sont détaillés dans [Installer Homing](docs/installation.md).
3. Au premier lancement, un assistant s'ouvre. Saisir le code affiché sur `plex.tv/link` : Homing
   trouve ensuite seul l'adresse du serveur qui répond.
4. À l'étape **Téléchargements**, facultative, scanner le QR code avec un téléphone sur le même
   réseau. La page qui s'ouvre, aussi accessible depuis les **Réglages**, permet de saisir :
   - l'adresse de l'indexeur (par défaut `https://c411.org`) et sa clé API, à générer dans le profil du
     site, rubrique Intégrations. C411 est le seul indexeur pris en charge : Homing parle Torznab, mais n'a
     été écrit et essayé qu'avec lui. Il faut y avoir son propre compte ;
   - l'adresse de l'interface web de Deluge et son mot de passe ;
   - les dossiers de la seedbox où ranger films et séries. Ils doivent correspondre aux dossiers
     surveillés par les bibliothèques Plex ;
   - une clé API TMDb (v3), déjà remplie dans les versions publiées : il n'y a rien à faire. Elle sert aux notes,
     aux Nouveautés et aux bandes-annonces. Tu peux mettre la tienne, gratuite, à créer sur `themoviedb.org`
     (Paramètres > API). Il en faut une si tu construis Homing toi-même.

Si Deluge est derrière un reverse proxy protégé par mot de passe, l'adresse accepte la forme
`https://utilisateur:motdepasse@seedbox.exemple.fr/deluge`.

Pour en faire l'écran d'accueil de la box, voir
[Mettre Homing en écran d'accueil](docs/launcher-freebox.md).

## Sécurité

- La page de réglages n'est servie que pendant que l'écran Réglages, ou l'étape Téléchargements de l'assistant, est ouvert, et demande le code
  d'appairage à six chiffres.
- Les jetons, mots de passe, clés d'API et l'adresse de Deluge sont chiffrés (AES-GCM, clé gardée
  dans le Keystore Android) avant d'être écrits dans le stockage privé de l'application.
- Le téléchargement auto passe par un service en ligne, celui de Homing par défaut. Pour s'y connecter, l'app lui
  envoie le jeton du compte Plex, qu'il vérifie auprès de Plex sans le garder. Il conserve l'identifiant du
  compte et les titres en téléchargement auto. Les autres comptes du même serveur Plex peuvent les voir, sauf si tu
  rends ta liste privée ; ceux des autres serveurs, jamais. Détails dans
  [services/tracking](services/tracking/README.md).
- Les préférences communes à tes télés, ville de la météo comprise, passent par le service par défaut. Elles sont
  rattachées à ton compte Plex et aucun autre compte ne peut les lire. Les clés et les mots de passe n'en font pas partie.
- Le HTTP non chiffré n'est accepté que vers le réseau local (adresses privées, `.local`, `.lan`,
  nom court, Freebox). Une adresse `http://` sur Internet est refusée : il faut passer en
  `https://`.

Tu as trouvé une faille ? [Signale-la en privé](SECURITY.md).

## Construire

Il faut le JDK 17 ou plus récent et le SDK Android (plateforme 37.2).

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

L'APK se trouve dans `app/build/outputs/apk/debug/`. Pour une build release signée et la publication
par GitHub Actions, voir [Construire et publier](docs/release.md).

### Organisation du code

| Dossier | Contenu |
|---------|---------|
| `data/plex` | Liaison du compte par code, découverte du serveur, client de l'API du serveur |
| `data/indexer` | Client et analyseur Torznab |
| `data/deluge` | Client JSON-RPC de l'interface web de Deluge |
| `data/tmdb` | Client TMDb : nouveautés, notes, bandes-annonces |
| `data/tracking` | Téléchargement auto : repérage d'épisode, filtre de langue, tâche périodique |
| `data/RemoteConfigServer.kt` | Page de réglages servie sur le réseau local |
| `ui` | Écrans Compose pensés pour la télécommande |

### Documentation

- [Créer ton propre service en ligne](docs/service-suivi.md) : dépasser les limites du service par défaut.
- [Installer Homing](docs/installation.md) : poser l'APK et régler l'app au premier lancement.
- [Mettre Homing en écran d'accueil](docs/launcher-freebox.md) : activer le launcher sur une Freebox
  Player POP ou une autre box Android TV, et revenir en arrière.
- [L'application](docs/app.md) et [Le launcher](docs/launcher.md) : tour des écrans.
- [Construire et publier](docs/release.md) : signature, CI GitHub Actions, couper une release.

## État du projet

Version 1.0, en bêta. Les clients réseau sont couverts par des tests qui simulent les
serveurs. L'application tourne au quotidien sur une Freebox Player POP (en écran d'accueil) et sur
un téléphone, contre un vrai serveur Plex, une instance Deluge et l'indexeur. La compatibilité
large reste à vérifier au cas par cas : navigation à la télécommande selon l'appareil, lecture
directe selon les codecs, et flux transcodé de secours.

Les captures viennent de l'émulateur Android, avec une bibliothèque, un serveur et des téléchargements d'exemple.
On y voit surtout les films libres de la [Fondation Blender](https://studio.blender.org/films/) (Sintel, Big Buck
Bunny, Caminandes...) et quelques films anciens. Affiches et fonds viennent de TMDb.

## Feuille de route

La 1.0 arrivera quand Homing marchera tous les jours sur les appareils utilisés, sans qu'il faille intervenir.
Le détail est dans les [jalons](../../milestones), avec une fiche par idée : un 👍 ou un commentaire aide à choisir.

- **Bêtas de la 1.0**, à partir de la bêta 1 : l'ouverture des chaînes réparée sur les sticks Android TV, les défauts
  signalés, et les nouvelles idées qui en valent la peine.
- **v1.0, sans date** : elle sort quand ces deux conditions sont remplies :
  - un mois complet sans plantage ni défaut gênant ;
  - une documentation à jour.

Après la 1.0, seulement si l'envie est là :

- **Plusieurs langues** : l'interface n'existe qu'en français. Il faudrait sortir les textes du code,
  puis commencer par l'anglais.
- **Télé des autres opérateurs** : ouvrir le direct et le replay ailleurs que chez Free.
- **Radarr et Sonarr**, si d'autres utilisateurs le demandent : pour ceux qui les ont déjà, le téléchargement auto des films et
  des séries passerait par leur instance au lieu de celui de Homing, sans refaire la liste.
- **Jellyfin**, en plus de Plex : parcourir et lire la bibliothèque d'un serveur Jellyfin. « Ma liste » et le partage des
  téléchargements auto, qui reposent sur le compte Plex, demanderaient le plus de travail. À avancer si Plex se ferme
  aux autres applis.

## Fait avec l'IA

Homing est développé avec l'aide de l'IA : une grande partie du code et de la documentation est écrite avec
[Claude Code](https://claude.com/product/claude-code), d'Anthropic, puis essayée sur de vrais appareils.

## Licence

Le code est sous [licence MIT](LICENSE) : tu peux le réutiliser et le modifier, en gardant la mention de son
auteur.

## Mentions

Homing est un projet indépendant, sans lien avec Plex, C411, Free ni les plateformes dont il affiche le nom ou
le logo. Il n'héberge et ne fournit aucun contenu. Ne télécharge que des contenus que tu as le droit d'obtenir.

Ce produit utilise l'API TMDB mais n'est ni approuvé ni certifié par TMDB.
Les génériques d'épisodes que Plex n'a pas repérés viennent de [TheIntroDB](https://theintrodb.org).

Les polices Bricolage Grotesque et DM Sans sont sous licence OFL (voir `OFL-BricolageGrotesque.txt` et
`OFL-DMSans.txt`).
