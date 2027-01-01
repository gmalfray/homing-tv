# Construire et publier

## Construire en local

Il faut le **JDK 17** et le **SDK Android** (plateforme 37.2).

```bash
./gradlew :app:assembleDebug        # APK de debug
./gradlew :app:testDebugUnitTest    # tests
./gradlew :app:assembleRelease      # APK de release
```

Les APK sortent dans `app/build/outputs/apk/`. Sans keystore, la build release sort **non signée**
(`app-release-unsigned.apk`) : utile pour un essai, mais ni installable en mise à jour ni
distribuable.

## Le code commun et la version ordinateur

`commun/` contient le code sans Android : Plex, indexeur, Deluge, TMDb, réglages, téléchargements automatiques. Il est
compilé deux fois, dans l'app (`:app`) et dans `:desktop`, la version pour Windows, Linux et macOS. Un fichier de
`commun/` ne doit rien importer d'Android : la CI le vérifie, car `assembleDebug` compile aussi `:desktop`.

```bash
./gradlew :desktop:classes          # version ordinateur
```

## La signature

Un APK distribué doit être signé par une **clé stable** : c'est elle qui autorise les mises à jour
par-dessus une version installée. Changer de clé oblige à désinstaller d'abord.

### Créer le keystore (une fois)

```bash
mkdir -p ~/.config/homing-signing
keytool -genkeypair -v \
  -keystore ~/.config/homing-signing/homing.jks \
  -alias homing -keyalg RSA -keysize 2048 -validity 10000
```

> **À sauvegarder précieusement, hors du dépôt.** Perdre ce fichier ou son mot de passe interdit
> toute mise à jour signée de l'app déjà installée. Le `.gitignore` exclut déjà `*.jks`,
> `*.keystore` et `keystore.properties`.

### Signer en local

Copier `keystore.properties.example` en `keystore.properties` (non versionné) et renseigner le
chemin et les mots de passe. La build release le lit automatiquement :

```bash
./gradlew :app:assembleRelease
# -> app/build/outputs/apk/release/app-release.apk (signé)
```

À défaut de `keystore.properties`, la build lit aussi les variables d'environnement
`HOMING_KEYSTORE_FILE`, `HOMING_KEYSTORE_PASSWORD`, `HOMING_KEY_ALIAS`, `HOMING_KEY_PASSWORD`.

## La CI (GitHub Actions)

Quatre workflows, dans `.github/workflows/` :

- **`ci.yml`** : à chaque push sur `main` et sur chaque pull request, build debug et tests. Il
  compile du code extérieur non relu : il ne reçoit **aucun secret**. L'APK de debug n'est gardé qu'au
  lancement à la main, pendant un jour.
- **`codeql.yml`** : recherche de failles dans le code, à chaque pull request et chaque lundi. Actif
  seulement si le dépôt est public. Les alertes sont dans *Security > Code scanning*.
- **`ordinateur.yml`** : quand `desktop/` change dans une pull request, fabrique les paquets sur Linux, Windows et macOS, les
  lance et garde des captures d'écran (`desktop/paquet/essai.sh`). Lancé à la main, il garde aussi les paquets 7 jours.
- **`release.yml`** : sur un **tag `vX.Y.Z`** (ou lancement manuel), build release **signée**, puis
  création d'une **Release GitHub** avec l'APK `homing-X.Y.Z.apk` attaché, et le même
  fichier sous le nom fixe `homing.apk`, que vise l'adresse d'installation depuis la télé. Il y joint ensuite les paquets
  d'ordinateur : `homing-windows.msi`, `homing-linux.AppImage` et `homing-mac.dmg`.

Les actions sont figées par leur empreinte (`@3d3c42e...`), pour qu'une version modifiée après coup ne puisse pas
lire la clé de signature. Chaque lundi, Dependabot (`.github/dependabot.yml`) propose leurs mises à jour et celles
des bibliothèques. Kotlin a sa propre pull request : avant de l'accepter, vérifier que CodeQL
[connaît la nouvelle version](https://codeql.github.com/docs/codeql-overview/supported-languages-and-frameworks/).

La version provient du tag : le tag `v1.0.0-beta1` produit `versionName = 1.0.0-beta1`. Le `versionCode` prend le
numéro de run plus 100, qui ne fait que croître.

### Secrets à déclarer

Dans *Settings > Secrets and variables > Actions* du dépôt :

| Secret | Contenu |
|--------|---------|
| `HOMING_KEYSTORE_BASE64` | le keystore encodé : `base64 -w0 ~/.config/homing-signing/homing.jks` |
| `HOMING_KEYSTORE_PASSWORD` | mot de passe du keystore |
| `HOMING_KEY_ALIAS` | alias de la clé (`homing`) |
| `HOMING_KEY_PASSWORD` | mot de passe de la clé |
| `HOMING_TRACKING_URL` | adresse du service par défaut (sinon la build compile sans, et le téléchargement auto reste inerte) |
| `HOMING_TMDB_KEY` | clé API TMDb (v3) mise dans l'app (sinon chacun doit saisir la sienne) |

### Couper une version

```bash
git tag v1.0.0-beta1
git push origin v1.0.0-beta1
```

Le workflow `release.yml` construit, signe et publie la Release. Les appareils la proposent ensuite d'eux-mêmes
(voir [Mettre à jour](installation.md#mettre-à-jour)) : le tag doit garder la forme `vX.Y.Z`, `vX.Y.Z-betaN` ou `vX.Y.Z-rcN`, et
le `versionCode` doit toujours croître, sinon elle est refusée. Pour rejouer sans tag, lancer
*Release* manuellement depuis l'onglet Actions en indiquant la version.

Les versions `-beta` et `-rc` sont publiées comme pré-versions, que l'adresse `releases/latest` ignore. Seule exception : les
bêtas de la 1.0.0 sortent comme des versions normales, car il n'y a encore rien d'autre à installer.

## Version ordinateur

Chaque paquet se fabrique sur le système qu'il vise, avec un JDK 17 complet (Temurin de préférence).

| Système | Commande | Résultat |
|---------|----------|----------|
| Linux | `HOMING_VERSION_NAME=1.0.0 desktop/paquet/appimage.sh` | `desktop/build/paquet/homing-1.0.0-x86_64.AppImage` |
| Windows | `./gradlew :desktop:packageMsi` | `desktop/build/compose/binaries/main/msi/` |
| macOS (puce Apple) | `./gradlew :desktop:packageDmg` | `desktop/build/compose/binaries/main/dmg/` |

Le lecteur demande un Linux assez récent (glibc 2.38 : Ubuntu 24.04, Debian 13, Fedora 39 ou plus). Les paquets Windows et
macOS ne sont pas signés : le système affiche un avertissement au premier lancement.

`HOMING_DIR=/un/dossier` range les réglages et le cache ailleurs, pour un essai sans toucher à son Homing habituel.

## Un seul APK pour l'app et le launcher

Le projet produit **un seul APK** : il contient l'application (`MainActivity`) et le launcher
(`LauncherActivity`). Par conséquent, sur un téléphone, Android peut aussi proposer Homing comme
écran d'accueil, puisque le launcher déclare la catégorie `HOME`. C'est sans conséquence. Si un jour
il faut l'éviter côté téléphone, on séparerait proprement avec des *build flavors* (un variant « tv »
qui garde le launcher, un variant « phone » qui l'enlève), tout en gardant un seul code source.

## Organisation du code

| Dossier | Contenu |
|---------|---------|
| `data/plex` | Liaison du compte par code, découverte du serveur, client de l'API du serveur |
| `data/indexer` | Client et analyseur Torznab |
| `data/deluge` | Client JSON-RPC de l'interface web de Deluge |
| `data/tmdb` | Client TMDb : nouveautés, notes, bandes-annonces |
| `data/tracking` | Téléchargement auto : repérage d'épisode, filtre de langue, tâche périodique |
| `data/RemoteConfigServer.kt` | Page de réglages servie sur le réseau local |
| `ui` | Écrans Compose pensés pour la télécommande |
