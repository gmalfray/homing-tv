# Recette manuelle de Homing

Plan de recette complet de l'application (écran téléphone via `MainActivity`) et du launcher TV
(`LauncherActivity`). But : parcourir chaque écran et chaque interaction pour débusquer les bugs
d'affichage, de navigation, d'état et de focus. La recette se fait sur l'émulateur, en tactile, et
pour le launcher aussi au clavier directionnel simulé.

## Règles de sécurité (à respecter absolument)

L'émulateur est branché sur un **vrai serveur Plex** et un **vrai Deluge**. La recette
est en **lecture seule**. Sont interdits :

- Lancer une vraie lecture vidéo (bouton Lire, Reprendre, ou deep link `player`) : ça remonte la
  timeline au vrai Plex et peut marquer un média comme vu.
- Marquer vu / non vu, ajouter ou retirer de « En cours » par navigation sur un vrai média.
- Lancer un vrai téléchargement ou toucher une tâche Deluge.
- Modifier puis enregistrer un réglage (serveur, token, indexeur, Deluge).
- Supprimer quoi que ce soit.

Ce qui est permis et attendu : ouvrir les écrans, naviguer, dérouler, appliquer les filtres, ouvrir les
fiches, ouvrir (sans valider) les dialogues et feuilles, épingler/déplacer des apps du launcher (réglage
local). Devant un bouton mutant (Lire, Vu,
télécharger), on vérifie qu'il s'affiche et réagit au focus, mais **on ne le valide pas**.

Les favoris du launcher sont un réglage **local** : les tester est sans risque, en remettant l'état de
départ à la fin. « Ma liste », elle, est la watchlist du **compte Plex** : ne rien y ajouter ni en retirer
sans l'accord de son propriétaire (voir §5).

## Outillage

- Appareil principal : `emulator-5554` (téléphone, portrait).
- adb : `~/Android/Sdk/platform-tools/adb`. Toujours cibler l'appareil avec `-s emulator-5554`.
- Capture : `adb -s emulator-5554 exec-out screencap -p > /tmp/.../shot.png` puis lecture de l'image.
- App téléphone : `adb -s emulator-5554 shell am start -n io.github.gmalfray.homing/.MainActivity`.
- Launcher TV : `adb -s emulator-5554 shell am start -n io.github.gmalfray.homing/.LauncherActivity`.
- App en version télé sur l'émulateur : l'app reconnaît une vraie télé, pas un écran large. Sur ce profil
  téléphone, forcer le mode dans une build debug, puis relancer l'app :
  `adb -s emulator-5554 shell settings put global homing_tv 1` (`settings delete global homing_tv` pour revenir).
- Deep links (lancer d'abord `MainActivity`, puis l'intent VIEW) :
  `adb -s emulator-5554 shell am start -a android.intent.action.VIEW -d "homing://open/..."`
  - `homing://open/home`
  - `homing://open/watchlist`, `homing://open/search`, `homing://open/discover`, `homing://open/tracking`,
    `homing://open/downloads`, `homing://open/settings`
  - `homing://open/discover/movie/27205` (Inception), `homing://open/discover/movie/693134` (Dune 2),
    `homing://open/discover/tv/1399` (Game of Thrones)
  - `homing://open/details/{ratingKey}` (récupérer un ratingKey réel en touchant un poster)
  - `homing://open/home_config`, `homing://open/home_config_launcher`
  - **Ne pas** utiliser `homing://open/player/...` (lecture réelle).
- Appui long tactile : `adb -s emulator-5554 shell input touchscreen swipe X Y X Y 800`.
- Clavier directionnel (pour le launcher) : `adb -s emulator-5554 shell input keyevent KEYCODE_DPAD_UP|DOWN|LEFT|RIGHT|CENTER|BACK`.
  Appui long OK (entrer en mode déplacement d'un favori) : `adb -s emulator-5554 shell input keyevent --longpress KEYCODE_DPAD_CENTER`.
- Taper du texte dans un champ : `adb -s emulator-5554 shell input text "dune"`.

Méthode pour chaque étape : capturer un écran, le lire, vérifier le résultat attendu, noter tout écart.
Deux ou trois captures par écran valent mieux qu'une (avant/après une action).

## 1. Démarrage et accueil

1. Forcer l'arrêt (`am force-stop io.github.gmalfray.homing`) puis ouvrir `MainActivity`.
   - Attendu : splash/ident bref, puis l'accueil se remplit. Les squelettes (blocs gris animés)
     s'affichent pendant le chargement, sans écran vide figé.
2. Accueil chargé.
   - Attendu : héros en haut, puis les rangées « Reprendre » (si présente), « Les plus vus »,
     « Ajouts récents · Films/Séries TV ». Posters nets, titres sur une ligne, pas de texte tronqué
     bizarre, pas de doublon de rangée.
3. Dérouler l'accueil jusqu'en bas.
   - Attendu : défilement fluide, images qui se chargent, pas de trou ni de chevauchement.

## 2. Barre de navigation

Parcourir chaque entrée (sur téléphone : barre du bas, loupe et roue crantée en haut, volets de Bibliothèque pour
les bibliothèques et Ma liste, volet « À venir » de Nouveautés pour les sorties) : Accueil, Recherche, Nouveautés, Sorties à venir, Téléchargements auto (« Téléch. auto » sur téléphone), Ma liste, Téléchargements, Réglages, et les bibliothèques
(Films, Séries TV, Spectacles).

- Attendu : chaque destination s'ouvre, l'onglet actif est bien marqué, le retour arrière revient à
  l'accueil sans empiler les écrans.

## 3. Recherche

1. Ouvrir Recherche, taper « dune ».
   - Attendu : résultats qui apparaissent (bibliothèque Plex et/ou TMDb), posters et titres corrects.
2. Effacer, taper une requête sans résultat (« zzzzz »).
   - Attendu : état vide propre (message), pas de spinner infini.
3. Ouvrir un résultat.
   - Attendu : la bonne fiche s'ouvre.
4. Taper « le chat chap pote », puis « billy ».
   - Attendu : « Le Chat chapeauté », puis « Billie », figurent dans les résultats.
5. Rouvrir Recherche, champ vide.
   - Attendu : rangée « Recherches récentes », la dernière en tête ; OK sur une puce la relance et le
     focus passe au micro ; « Effacer l'historique » fait disparaître la rangée.

## 4. Nouveautés (Discover)

1. Ouvrir Nouveautés.
   - Attendu : rangées de posters des derniers titres de l'indexeur, chargement progressif, squelettes au début.
2. Filtres : tri, plateforme, fenêtre temporelle, genres, années.
   - Attendu : chaque filtre recompose la liste, la puce active est surlignée en ambre, les genres
     s'affichent en français (ex. « Science-Fiction & Fantastique », pas « Sci-Fi & Fantasy »).
3. Ouvrir une fiche film (deep link `discover/movie/27205`).
   - Attendu : héros, titre, année + genres en français, note TMDb, classification, synopsis.
   - Boutons : « Bande-annonce », « Ma liste », et « Dans ta biblio » si le titre est en bibliothèque.
4. Bouton « Bande-annonce ».
   - Attendu : la bande-annonce YouTube s'ouvre dans le lecteur WebView, sans planter, et elle est en
     français, ou en anglais faute de version française nette. Sans aucune des deux, le bouton est grisé et affiche « Pas de bande-annonce ». Revenir en arrière.
5. Section casting : dérouler, ouvrir un acteur.
   - Attendu : fiche acteur, portrait et nom **sous l'horloge** (pas masqués par la barre d'état),
     filmographie en dessous.
6. Ouvrir une fiche série (`discover/tv/1399`).
   - Attendu : même structure, type « série ».

### Sorties à venir

1. Ouvrir Sorties à venir depuis le menu.
   - Attendu : trois rangées (cinéma, numérique, nouvelles séries), une date sous chaque affiche. Nouveautés
     n'a plus que « Aujourd'hui » et « 7 jours ».
2. Activer « Téléchargement auto » sur la fiche d'un titre, puis revenir.
   - Attendu : le focus revient sur son affiche, qui porte l'horloge bleue.

## 5. Ma liste (watchlist Plex)

« Ma liste » est la watchlist du **compte Plex** : ajouter ou retirer un titre ici le change aussi dans
les applis Plex et sur les autres appareils. Les étapes 2 et 6 demandent l'accord du propriétaire : n'utiliser
qu'un titre d'essai, et le retirer à la fin.

1. Ouvrir « Ma liste » (deep link `watchlist`).
   - Attendu : les mêmes titres que la watchlist dans l'appli Plex, du plus récent au plus ancien.
2. Sur une fiche Nouveautés, toucher « Ma liste » avec le titre d'essai.
   - Attendu : le bouton passe en ambre, libellé « Dans ma liste », et le titre apparaît dans l'appli Plex.
3. Rouvrir « Ma liste », toucher un titre présent sur le serveur, puis un titre absent.
   - Attendu : la fiche de la bibliothèque pour le premier, la fiche Nouveautés pour le second.
4. Sur l'accueil, vérifier la rangée « Ma liste », puis « Organiser l'accueil ».
   - Attendu : la rangée se déplace et se masque comme les autres.
5. Couper le réseau et rouvrir « Ma liste ».
   - Attendu : la dernière liste connue, avec la mention « Liste non actualisée ».
6. Nettoyage : appui long sur le titre d'essai dans « Ma liste », puis « Retirer ».
   - Attendu : une confirmation d'abord (« Annuler » et Retour ne changent rien), puis il disparaît, y compris dans l'appli Plex.

## 6. Fiche détail Plex

1. Depuis l'accueil, toucher un poster de film.
   - Attendu : héros plein cadre, logo/titre, méta (durée, âge), genres en français, synopsis.
   - Boutons : Lire / Reprendre (**ne pas valider**), Vu (**ne pas valider**), Ma liste, « ... ».
2. Toucher une série.
   - Attendu : liste des saisons, puis épisodes ; vignettes et numéros corrects.
3. Ouvrir un acteur depuis le casting.
   - Attendu : fiche acteur correcte (cf. §4.5).
4. État de chargement et erreur : ouvrir une fiche, observer le squelette avant remplissage.

## 7. Bibliothèques

1. Ouvrir une bibliothèque (Films).
   - Attendu : grille de posters, rangée de tri, rangée de filtres (« Non vus », « Tous genres »,
     puis les genres).
2. Changer le tri.
   - Attendu : la grille se réordonne.
3. Activer « Non vus », puis un genre.
   - Attendu : la grille se filtre, la puce est surlignée. Un filtre sans résultat affiche
     « Aucun résultat pour ce filtre. ».
4. Dérouler pour paginer.
   - Attendu : les pages suivantes se chargent sans doublon ni saut.

## 8. Téléchargements auto et Téléchargements

1. Ouvrir Téléchargements auto. Chaque série dit l'épisode attendu : « Prochain : S01E03, le 4 janvier », ou « Attendu : … » s'il est sorti sans être encore pris.
   - Attendu : liste des titres en téléchargement auto, vignettes, boutons. Ne pas déclencher d'action mutante.
   - Avec un second compte Plex sur le même serveur : sa liste apparaît sous « Sur le même serveur Plex », et la fiche
     d'un de ses titres montre « Déjà pris par … », grisé. S'il rend sa liste privée, elle disparaît et la fiche dit « Déjà pris ».
2. Ouvrir Téléchargements.
   - Attendu : filtre « En cours » sélectionné, même quand rien ne télécharge (« Aucun téléchargement en
     cours. »). État des tâches en lecture seule, pas d'action de téléchargement lancée.
   - Fiche d'un titre en cours de téléchargement : la même jauge que dans la liste.
   - Avec les faux serveurs, un torrent sans données depuis 24 h : ligne rouge « Rien reçu depuis… », puis
     « Essayer une autre version », confirmation, et l'ancien passe en « Remplacé ».

## 9. Réglages

1. Ouvrir Réglages.
   - Attendu : rubriques Accueil, Lecture, Téléchargements, Comptes et services, Application (et « Depuis un
     téléphone », avant Application, sur la télé). Les valeurs s'affichent.
   - Télé : viser une rubrique affiche ses réglages ; Droite y entre, Gauche revient sur la rubrique.
   - **Ne rien modifier ni enregistrer.** Vérifier que les interrupteurs prennent le focus et que les
     libellés ne sont pas tronqués.

2. Télé : « Utiliser Homing comme écran d'accueil ». **Émulateur seulement, jamais sur la Freebox.**
   - Désactivé alors qu'un autre accueil existe : la touche Accueil ouvre l'autre, l'icône Homing ouvre l'app,
     et « Accueil » dans le menu caché reste dans l'app. Réactivé : Homing est de nouveau proposé.
   - Autre accueil désactivé (`pm disable-user`) : Homing refuse, avec un message.

3. Comptes et services > « État du serveur » (lecture seule, sans risque).
   - Attendu : version et système, lectures en cours, réglages du serveur par rubrique, transcodage d'abord.
   - Sans Plex Pass : « Disponible avec un abonnement Plex Pass. » à la place du processeur et de la mémoire.
   - Télé : la télécommande parcourt les cartes, les rubriques et les réglages ; Retour ramène aux Réglages.

## 10. Robustesse transverse

1. Retour arrière répété depuis plusieurs écrans profonds.
   - Attendu : remontée propre jusqu'à l'accueil, pas de crash, pas d'écran blanc.
2. Police agrandie (bug connu côté cliente). Mettre l'échelle de police système à 1.5 puis plus :
   `adb -s emulator-5554 shell settings put system font_scale 1.5` (puis `2.0`), rouvrir les écrans
   clés (accueil, fiche détail, bibliothèque, réglages, commandes).
   - Attendu : rien d'important n'est coupé, pas de chevauchement, les lignes passent à la ligne au lieu
     d'être tronquées. **Remettre `font_scale 1.0` à la fin.**
3. Rotation (si gérée) : `adb -s emulator-5554 shell settings put system accelerometer_rotation 1` puis
   forcer paysage, observer l'accueil et une fiche. Remettre comme avant.
4. Relancer l'app après un `force-stop` depuis une fiche profonde (reprise d'état).

## 11. Launcher TV (LauncherActivity)

Ouvrir `LauncherActivity`. Le launcher se pilote au clavier directionnel ; sur l'émulateur, le tactile
marche aussi pour la plupart des cibles, et le DPAD se simule avec `input keyevent`.

1. Barre du haut : bouton du menu, onglets Accueil et Applications (Replay sur la Freebox), icône Play Store, puis
   loupe, roue dentée et horloge à droite.
   - Attendu : les onglets prennent le focus, « Accueil » est marqué actif. L'icône Play Store ouvre le Play Store ;
     elle est absente si l'appareil ne l'a pas.
2. Rangée « Applications favorites ».
   - Attendu : tuile Homing, les apps épinglées, puis la tuile « + ».
3. **Déplacer un favori** (le correctif à vérifier) :
   - Donner le focus à un favori, puis appui long OK (`input keyevent --longpress KEYCODE_DPAD_CENTER`).
   - Attendu : le bandeau passe à « Déplace l'application · OK pour valider » (ambre) **et y reste**
     (ne se referme pas tout seul).
   - Flèches gauche/droite (`KEYCODE_DPAD_LEFT/RIGHT`) : la tuile se déplace dans la rangée.
   - Un appui OK (`KEYCODE_DPAD_CENTER`) valide et sort du mode. Vérifier que l'ordre a bien changé.
4. Tuile « + » : ouvre le sélecteur d'applications à épingler. Cocher/décocher, fermer.
5. Onglet « Applications » (tiroir) :
   - Attendu : grille de toutes les apps, sous-titre « OK pour lancer, appui long pour les favoris,
     masquer, arrêter ou désinstaller ».
   - Appui long sur une tuile (`input touchscreen swipe X Y X Y 800`) : le menu de l'app s'ouvre, focus sur
     « Ouvrir ». « Ajouter aux favoris » : pastille ambre en coin et nom en ambre ; « Retirer des favoris »
     l'enlève. Vérifier que le favori apparaît / disparaît ensuite dans la rangée « Applications favorites ».
   - « Désinstaller » sur une app de test : Android demande confirmation ; après OK, la tuile disparaît du
     tiroir et le focus va à sa voisine. L'entrée est absente pour une app système.
   - « Masquer » : la tuile quitte la grille, le focus va à sa voisine, une case « Masquées (1) »
     apparaît à la fin. OK dessus montre l'app en grisé ; appui long, « Réafficher » la remet à sa place et la
     case disparaît. Relancer Homing : le choix est gardé.
   - « Forcer l'arrêt » : la page Android de l'app s'ouvre.
6. Bandeau du launcher : il suit la carte sélectionnée (nom de la rangée, logo-titre, résumé), sans saut.
7. Rangées paysage : « Continuer à regarder », « Les plus vus », « Récemment ajoutés ».
   - Attendu : cartes 16:9 avec logo/titre en surimpression, badges « à voir », barres de progression.
   - **Ne pas ouvrir le lecteur** (les cartes « Continuer » pointent sur `player`).
8. Carte « en cours de lecture » / « Activer » (accès notifications) : vérifier l'affichage, sans
   activer de permission.
9. Roue dentée > « Organiser l'accueil » : réordonner/masquer des rangées, revenir. « Réglages de Homing »
   ouvre les réglages de l'app ; un seul Retour ramène au launcher.
10. **Menu caché** : deux appuis rapides sur Gauche.
    - Attendu : le menu glisse par-dessus l'écran, focus sur « Accueil ». Droite et Retour le referment et
      le focus revient sur la carte quittée. Chaque entrée ouvre son écran, un seul Retour ramène au launcher.
    - Gauche maintenue dans une rangée : la rangée défile, le menu ne s'ouvre pas.
    - Une bande-annonce en cours s'arrête quand le menu, la roue dentée ou un autre panneau s'ouvre.
    - L'aperçu démarre sans le son. Service « Homing : touches de la télécommande » activé :
      muet allume puis coupe son son, sans couper la TV ; hors aperçu, muet coupe la TV comme d'habitude. Programme +/- n'a pas d'effet.
    - Musique en cours (Spotify) : l'aperçu ne démarre pas et la musique continue, y compris au retour de Spotify.
    - Réglages > Accueil > « Démarrer l'aperçu avec le son » : l'aperçu suivant démarre avec le son.
11. **Appui long** sur un titre de « Continuer à regarder », puis « Annuler ».
    - Attendu : le panneau reste ouvert quand on relâche OK. « Retirer » modifie le compte Plex réel : à ne
      valider que sur un titre de test.
12. Serveur Plex injoignable (données de l'app effacées, réseau coupé) : message et bouton « Réessayer ».
13. **App en mode télé** (`settings put global homing_tv 1`, build debug), ouvrir `MainActivity` :
    - Attendu : le même accueil que le launcher, sans applications, Replay, direct, lecteur ni réglages Android.
    - Ouvrir une fiche puis Retour : focus sur la carte quittée, et chaque rangée garde la sienne.
    - App laissée ouverte sur son accueil, revenir au launcher, ouvrir Téléchargements auto par le menu puis Retour : le
      launcher est toujours là, à la même place.
14. **Autres écrans en mode télé** : Bibliothèques, Nouveautés, Téléchargements auto, Ma liste, Téléchargements, Réglages.
    - Attendu : pas de colonne à gauche, fond quasi noir, sélection blanche. Double Gauche ouvre le menu,
      même sur un écran vide ; Droite rend l'élément de départ. Gauche seule reste dans l'écran.
    - Recherche : même écran que depuis la loupe du launcher.
    - Écran ouvert par le launcher : « Accueil » dans le menu ramène au launcher.

15. **Bandes-annonces** :
    - « Organiser l'accueil » : couper « Bande-annonce auto » sur une rangée. Le bandeau y garde l'image fixe,
      les autres rangées jouent toujours leur aperçu.
      Sur « En ce moment à la TV », l'interrupteur s'appelle « Aperçu auto ».
    - « En ce moment à la TV » : le direct démarre sur France 2, Arte ou BFM TV, s'arrête quand un panneau s'ouvre
      ou quand on quitte l'accueil. Sur TF1 ou M6, bande-annonce si un film ou une série passe, sinon image fixe.
    - Réglages > Accueil : changer le délai. L'aperçu suivant démarre après ce délai.
    - Fin d'une bande-annonce : la sélection passe au titre suivant, et du dernier au premier. Un titre sans
      bande-annonce garde son image 5 secondes. Un appui sur la télécommande pendant la pause annule le passage. Rien ne bouge
      quand la sélection est dans la barre du haut.
    - Réglages > Accueil : couper « Enchaîner les titres de la rangée ». « Nombre de passages de suite » apparaît.
    - « Réinitialiser l'accueil » demande confirmation, focus sur « Annuler ». Remettre les réglages de départ.
16. **Accueil imposé par l'appareil** (Freebox, avec l'accord du propriétaire) : Réglages > Accueil.
    - « Remplacer Oqee par Homing », service d'accessibilité actif : la touche Accueil ouvre Homing.
      « Revenir à Oqee » : elle ouvre Oqee.
    - Après un redémarrage, la box s'ouvre sur Free TV : c'est le comportement connu.

## Format du rapport

Pour chaque bug : écran concerné, ce qui a été fait (étapes), ce qui était attendu, ce qui s'est passé,
et une capture si possible. Classer par gravité : bloquant (crash, écran blanc, navigation cassée),
gênant (affichage faux, focus perdu, filtre sans effet), cosmétique (alignement, troncature mineure).
Lister aussi ce qui a été vérifié et qui marche, pour que la couverture soit lisible.
