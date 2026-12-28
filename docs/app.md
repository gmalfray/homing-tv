# L'application

Homing présente une bibliothèque Plex hébergée sur une seedbox, et va plus loin que la bibliothèque :
quand un titre n'y est pas, l'app interroge un indexeur et propose de lancer le téléchargement sur la
seedbox. Les mêmes écrans servent à la télécommande sur la télé et au doigt sur le téléphone ou la tablette,
qui gardent leur interface tactile à l'horizontale.

## Accueil

**Sur télé**, l'app ouvre le même accueil que [le launcher](launcher.md), avec le même ordre de rangées,
sans ce qui est propre à l'appareil (applications, Play Store, Replay et direct, lecteur en cours, réglages
d'Android). Tous les écrans ont le fond quasi noir, la sélection blanche et le
[menu caché](launcher.md#menu-caché), qui s'ouvre d'un double appui rapide sur Gauche.

**Sur téléphone**, l'accueil montre les rangées **Reprendre**, **Ma liste** et **Les plus vus**, puis les
**Ajouts récents** par bibliothèque. **Organiser l'accueil** règle leur ordre et leur visibilité. Un appui
long sur une affiche de « Reprendre » permet de la retirer de la rangée, après confirmation.
Tirer l'écran vers le bas avec le doigt recharge toutes les rangées, par exemple « Reprendre » après une
lecture sur un autre appareil.

![Accueil de l'application](img/app/accueil.png)

## Nouveautés

Films et séries arrivés récemment sur l'indexeur, les derniers d'abord, avec un filtre **Aujourd'hui / 7 jours** et un
filtre par année. Il faut donc avoir renseigné l'indexeur. Affiches et notes viennent de TMDb. Chaque fiche donne le synopsis, la note, la bande-annonce, et un bouton pour chercher le
titre sur l'indexeur. Un repère signale ce qui est déjà dans la bibliothèque.

![Onglet Nouveautés](img/app/nouveautes.png)

## Sorties à venir

Films et séries pas encore sortis, sur les six prochains mois (source TMDb), en trois rangées : **Bientôt au
cinéma**, **Bientôt en numérique** et **Nouvelles séries**. La date de sortie est sous chaque affiche, et une
horloge bleue signale les titres en téléchargement auto. Sur téléphone, c'est le volet **À venir** de
l'onglet Nouveautés.

## Ma liste

« Ma liste » est la **watchlist du compte Plex** : un titre ajouté ou retiré ici l'est aussi dans les
applis Plex et sur les autres appareils. On l'ajoute depuis sa fiche, et on le retire depuis la fiche ou
d'un appui long sur sa carte, après confirmation. Un titre déjà dans la bibliothèque ouvre sa fiche
Plex, un autre ouvre la fiche qui permet de le télécharger.

Si Plex ne répond pas, la dernière liste connue reste affichée, avec la mention « Liste non actualisée ».

## Fiche d'un titre à télécharger

Résumé, année, genres, classification d'âge et note. La section **Disponible au téléchargement**
met en avant la version **recommandée** ; les autres versions se déplient à la demande. Un film déjà dans
la bibliothèque ou sur la seedbox n'est plus recommandé : **Télécharger une autre version** ouvre la liste, où
la version déjà envoyée est signalée, et la confirmation rappelle que le film est déjà là. Une fois le
téléchargement lancé, la fiche montre sa progression sous les boutons, au-dessus du résumé. S'il se termine
pendant qu'elle est ouverte, **Dans ta biblio** apparaît dès que Plex a référencé le fichier. Le
**casting** figure en bas de page, sans jamais repousser le lien recommandé ; chaque visage ouvre
la page de l'acteur.

La version recommandée est en français et en 1080p de préférence, hors captures de cinéma. La langue
(français, VOSTFR ou toutes), la qualité (720p, 1080p, 4K) et l'accord pour les Remux se
changent dans *Réglages > Téléchargements*. Si aucune version ne correspond, la plus proche est mise en
avant. Pour une série, la saison entière passe avant les épisodes à l'unité, même si la bibliothèque en a déjà
quelques-uns. S'il ne manque qu'un épisode, c'est lui qui est recommandé. Ce réglage ne touche pas aux
téléchargements auto, qui prennent toujours le français.

![Fiche d'un film avec le casting en bas](img/app/fiche-casting.png)

## Page d'un acteur

Portrait, repères biographiques et **filmographie classée du plus récent au plus ancien**. Chaque
titre ouvre sa fiche, qui enchaîne sur la bibliothèque ou sur l'indexeur.

![Page d'un acteur](img/app/acteur.png)

## Organiser l'accueil

Chaque rangée se range avec les flèches et se montre ou se masque d'un geste. Une rangée vide ne
s'affiche pas, même cochée. **Réinitialiser l'accueil** revient à l'ordre d'origine, après confirmation.

Sur télé, l'app et le launcher partagent ce réglage, et chaque rangée a en plus un interrupteur
**Bande-annonce auto** (voir [Le launcher](launcher.md#bandes-annonces)). Le téléphone garde son propre
ordre.

![Écran « Organiser l'accueil »](img/app/organiser.png)

## Le reste

- **Lecture** : lecture directe du fichier (Media3/ExoPlayer), reprise à la dernière position,
  choix des pistes audio et des sous-titres, flux transcodé de secours si l'appareil ne sait pas
  lire le fichier.
- **Langue des vidéos** : par défaut, l'audio français dès qu'il existe et les sous-titres français forcés
  (les passages en langue étrangère). Sans piste française, les sous-titres français s'affichent en entier.
  Cela se change dans *Réglages > Lecture*. Une langue ou des sous-titres choisis pendant un
  épisode sont retenus pour toute la série, sur cet appareil seulement. Rien
  n'est modifié sur Plex, sauf quand il doit convertir la vidéo : la langue est alors enregistrée sur le
  fichier, seule façon de l'obtenir.
- **Commandes du lecteur** : Gauche et Droite sautent de 10 secondes ; maintenues, elles accélèrent. La scène
  visée se voit en même temps : dans une miniature au-dessus de la barre, préparée par le serveur Plex ou, à défaut, par
  Homing. Si le fichier ne le permet pas, la vidéo elle-même se réduit en vignette sur la télé, ou montre la scène en
  grand sur téléphone. Sur la télé, les appuis se cumulent, et la vidéo y va une seconde après le dernier, ou tout de
  suite avec OK. Retour annule l'avance et laisse la vidéo où elle était. Sur téléphone, elle reprend au relâchement. Sur un appareil peu puissant, seul le temps visé s'affiche, sauf si Plex prépare les miniatures.
  Les miniatures se coupent dans Réglages, Lecture, « Avance et retour ».
  Bas descend sur les boutons, Haut ouvre l'audio et les sous-titres. Les touches lecture, pause, avance et retour
  de la télécommande fonctionnent aussi.
- **Fin d'épisode** : la carte « Prochain épisode » vient au générique de fin quand Plex l'a repéré ou que
  le fichier a un chapitre à ce nom, et l'épisode suivant part 20 secondes plus tard. Sinon, elle se montre
  après la dernière réplique des sous-titres, pendant 30 secondes et sans décompte, puis revient à la fin du fichier, où
  l'épisode suivant part seul. Si une scène suit le générique, un bouton permet de le passer.
- **Génériques** : quand Plex ne les a pas repérés, Homing les demande à [TheIntroDB](https://theintrodb.org), une base
  remplie par les spectateurs, en lui envoyant le numéro de la série et de l'épisode. Au début, « Passer le générique »
  s'affiche ; quand les épisodes s'enchaînent, il se passe tout seul. Les relevés d'un autre montage sont ignorés.
- **Sous-titres** : police, taille, couleur et fond dans *Réglages > Lecture*. S'ils sont mal synchronisés, leur
  décalage se règle dans le menu « Audio et sous-titres » du lecteur, pour la vidéo en cours. Retardés, ils
  manquent après un saut pendant la durée du décalage.
- **Fluidité des films** (télé) : l'écran prend la fréquence de la vidéo, avec parfois un bref écran noir au début
  et à la fin. Se coupe dans *Réglages > Lecture*.
- **Plusieurs fichiers pour un titre** : quand Plex a deux versions ou plus d'un film ou d'un épisode, la fiche a un bouton
  **Version** qui montre la qualité, la taille et les langues de chacune. Le choix est retenu sur cet appareil, et suivi
  par les épisodes qui s'enchaînent.
- **Voix plus claires** et **Mode nuit** : dans le menu « Audio et sous-titres » du lecteur, retenus d'une vidéo à l'autre.
  Le premier fait ressortir les dialogues, le second baisse les passages forts et remonte les voix basses. Homing décode alors
  le son lui-même : un son 5.1 peut sortir en stéréo, et un format que l'appareil ne sait pas décoder reste inchangé.
- **Infos de lecture** : le bouton « i » du lecteur affiche dans un coin la qualité de l'image, le son, le débit, et si
  Plex envoie le fichier tel quel ou le convertit. Le même bouton, ou Retour, les cache.
- **Épisode au hasard** : sur la fiche d'une série, ce bouton lance un épisode pris au hasard, puis d'autres à sa suite, sans
  repasser ceux déjà joués. Les épisodes spéciaux n'en font pas partie.
- **« Toujours là ? »** : après 2 heures d'épisodes enchaînés sans toucher la télécommande, Homing s'arrête à la fin de
  l'épisode et demande avant de lancer le suivant. Sans réponse, la télé peut se mettre en veille. La durée se change dans
  Réglages, Lecture, « Épisodes à la suite ». Pas pendant une diffusion vers une autre télé.
- **Cache de lecture** (téléphone) : une fois la vidéo bien lancée, Homing télécharge peu à peu 5 minutes d'avance
  sur le stockage du téléphone, pour passer les coupures. La durée se choisit (2 à 20 minutes) ou se désactive dans
  *Réglages > Lecture*, « Cache de lecture ». Au plus le quart de la place libre, et 400 Mo sur une connexion payante.
  Elle s'efface en quittant la vidéo. Rien de tel quand Plex convertit la vidéo.
- **Barre de lecture** : la partie blanche montre ce qui est déjà téléchargé.
- **Petite fenêtre** (téléphone) : quitter Homing pendant la lecture la continue dans un coin de l'écran.
- **Diffusion sur une télé** (téléphone) : le bouton en haut à droite, sur l'accueil comme dans le lecteur, envoie la
  vidéo à un appareil Google Cast du même Wi-Fi (Chromecast, Freebox, télé Android). Le téléphone devient la
  télécommande : pause, avance, langue, épisode suivant. On peut parcourir Homing ou éteindre l'écran pendant ce temps,
  et arrêter la diffusion ramène la vidéo sur le téléphone, au même endroit. Un appareil Cast ne lit pas tous les
  fichiers : au besoin, le serveur Plex recopie l'image telle quelle dans un autre emballage et convertit seulement le
  son. Il ne convertit jamais l'image. Sans sous-titres pour les films en HEVC, ni quand ils sont en images (Blu-ray,
  DVD). Les télés d'autres marques
  (Samsung, LG, Sony et d'autres) marchent par DLNA, un standard à activer parfois dans leurs réglages. Elles lisent
  presque tous les fichiers tels quels ; le téléphone leur fait suivre la vidéo, il doit donc rester allumé et sur le
  Wi-Fi. AirPlay n'est pas proposé : Apple ne le permet pas depuis Android.
- **Commandes de la télé sur l'écran verrouillé** (téléphone) : une vidéo lancée dans Homing sur la télé apparaît dans le
  lecteur d'Android du téléphone, avec son image, sa barre de temps, pause, dix secondes en arrière ou en avant, épisode
  suivant et arrêt. Un autre média peut jouer en même temps sur le téléphone : Android montre les deux. À faire une
  fois : sur la télé, *Réglages > Lecture > Relier un téléphone* affiche un code, à saisir sur le téléphone dans
  *Réglages > Lecture > Relier une télé*. La télé ignore tout appareil qui n'a pas été relié, et le même écran
  permet d'en retirer un. Le téléphone cherche la télé
  seulement quand son écran s'allume, sur le Wi-Fi de la maison. Après un arrêt forcé de Homing, il faut le rouvrir.
- **Recherche** : d'abord dans Plex au fil de la frappe, puis les titres à télécharger. Les fautes
  courantes sont admises (« billy » trouve « Billie ») et les dernières recherches se relancent d'un appui.
  Avant de taper, un bouton comme « Voir la sélection de Noël » ouvre une page de films en grille, à trier (popularité,
  titre, note, année) et à filtrer par genre. Elle suit le calendrier : Noël en décembre, puis les fêtes de fin
  d'année, la Saint-Valentin, Pâques, la Fête de la musique, le 14 juillet et Halloween. Le reste du temps, pas de bouton.
- **Téléchargement auto** : le bouton du même nom sur la fiche d'une série ou d'un film à venir ; Homing récupère ensuite les nouveaux
  épisodes dans la meilleure version française. La liste est commune aux appareils ; un seul, choisi dans
  *Réglages > Téléchargements*, lance les téléchargements. L'écran montre aussi, repliées, les listes des autres
  comptes du même serveur Plex, et le bouton « Rendre ma liste privée ». Un titre déjà pris par un autre a son bouton
  grisé ; il redevient libre si cette personne le désactive.
- **Téléchargements** : avancement des torrents de Deluge. L'écran s'ouvre sur **En cours** ; **Terminés** et
  **Tous** montrent le reste. Une fin de téléchargement déclenche une
  analyse des bibliothèques Plex. Un téléchargement qui n'a rien reçu depuis 24 heures, ou que le tracker ne
  connaît plus, est signalé en rouge avec un bouton **Essayer une autre version** : Homing cherche le même
  film, épisode ou saison dans une autre version et demande confirmation avant l'envoi. L'ancienne est mise
  en pause, jamais retirée ni effacée. Pour ce que le téléchargement auto a envoyé, l'essai est automatique, avec
  trois versions au plus.
- **État du serveur** : *Réglages > Comptes et services > État du serveur* montre la version du serveur, les lectures en
  cours, le transcodage et les réglages, sans rien y modifier. Le processeur et la mémoire demandent un
  abonnement Plex Pass.
