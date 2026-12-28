# homing-tracking

État central des séries suivies par Homing (Worker Cloudflare + D1).

L'app utilise par défaut le service de Homing ; chacun peut aussi installer le sien. Chaque compte Plex a **sa propre liste**, la même
sur tous ses appareils, que personne d'autre ne modifie. Un seul appareil par compte lance les téléchargements
automatiques. Les comptes d'un même serveur Plex voient les listes les uns des autres, sauf celles rendues privées.

## Modèle de confiance

1. L'app envoie une fois le jeton du compte Plex à `POST /v2/session`.
2. Le Worker demande à `plex.tv` à qui il appartient, puis l'oublie : il n'est ni stocké ni journalisé.
3. Il rend une session signée (HMAC-SHA-256, valable 30 jours) qui porte le compte. Toutes les autres routes
   lisent le compte dans cette session, jamais dans la demande.

L'APK ne contient aucun secret, seulement l'adresse du service. Changer `SESSION_SECRET` ferme toutes les
sessions ; les appareils en rouvrent une seuls.

Ce que le service garde : l'identifiant, le nom et l'avatar du compte Plex, l'identifiant de son serveur, les séries suivies et leurs épisodes connus, l'appareil
pilote, les préférences communes à ses télés et un compteur de traduction. `DELETE /v2/account` efface tout.

## Partage entre comptes d'un même serveur Plex

Les listes partagées passent toujours par le service par défaut, même pour qui héberge le sien : c'est le seul
endroit commun à tous. Un compte n'y voit que les autres comptes du serveur Plex choisi dans son app.

- **Preuve d'accès.** L'app envoie son jeton Plex à `/v2/shared/:serveur/join`. Le Worker demande à `plex.tv` à qui
  il est, si ce compte a accès au serveur et qui en est le propriétaire, puis l'oublie. L'accès vaut un jour ; un
  accès retiré sur Plex ferme donc la liste au plus tard le lendemain.
- **Pas d'usurpation.** Le groupe est formé du propriétaire donné par Plex et de l'identifiant du serveur. Déclarer
  chez soi un serveur du même identifiant ne fait pas entrer dans le groupe d'un autre.
- **Liste privée.** Elle ne sort jamais du service. Un autre compte du serveur apprend seulement, titre par titre,
  qu'il est déjà pris, sans savoir par qui.
- **Qui télécharge.** Un titre présent dans deux listes revient au compte qui l'a ajouté le premier. Il ne compte pas
  si son appareil pilote ne donne plus signe depuis trois jours, ou s'il utilise un autre Deluge. Le service ne
  reçoit qu'une empreinte de l'adresse de Deluge.

Une liste dont le compte n'est plus revenu depuis 30 jours est effacée.

## Préférences communes aux télés

Les télés d'un même compte partagent leurs préférences d'affichage et de lecture, toujours par le service par défaut.
Aucun autre compte ne peut les lire. L'app n'y met ni adresse, ni clé, ni mot de passe ; la ville de la météo en
fait partie. Chaque télé accorde les préférences une par une, et `rev` empêche deux télés de s'effacer l'une l'autre.

## Plafonds

| Quoi | Limite |
|------|--------|
| Connexions | 10 par minute et par adresse IP |
| Demandes | 120 par minute et par compte |
| Séries suivies | 50 par compte |
| Traduction | 40 000 caractères par jour et par compte, 250 000 au total |

Ce sont les plafonds du service par défaut ; un service personnel règle les siens dans `wrangler.toml`. Au-delà du
plafond de traduction, les avis restent dans leur langue d'origine. Les deux premières limites sont approximatives, car Cloudflare les compte site par site.

> **Éviter toute facture** : garder le compte Cloudflare en offre gratuite (**Workers Free**). Une fois les
> quotas du jour atteints, Cloudflare répond par des erreurs au lieu de facturer. En offre payante, ces
> plafonds réduisent l'usage mais ne garantissent pas une facture nulle.

## API

Toutes les routes, sauf `/health` et `/v2/session`, exigent l'en-tête `Authorization: Bearer <session>`.

| Méthode | Route | Corps | Effet |
|---------|-------|-------|-------|
| POST | `/v2/session` | `{ plexToken, clientId }` | Ouvre une session : `{ account, token, expiresAt }` |
| GET | `/v2/shows` | aucun | Séries suivies par ce compte |
| PUT | `/v2/shows/:key` | `{ title, tmdbId?, poster?, thumb? }` | Suit une série ou rafraîchit ses métadonnées |
| POST | `/v2/shows/:key/state` | `{ known?, baselinePending?, lastCheck?, message? }` | Met à jour l'état ; `known` est fusionné |
| DELETE | `/v2/shows/:key` | aucun | Ne plus suivre |
| GET, PUT, DELETE | `/v2/downloader` | `{ deviceId, deviceLabel? }` | Appareil pilote du compte |
| POST | `/v2/translate` | `{ texts }` | Traduit des avis en français, dans les plafonds |
| GET, PUT | `/v2/service` | `{ url }` | Adresse du service personnel du compte, partagée entre ses appareils |
| GET, PUT | `/v2/preferences` | `{ value, rev }` | Préférences communes aux télés du compte ; `rev` dépassé : 409 |
| POST | `/v2/shared/:serveur/join` | `{ plexToken, clientId }` | Prouve l'accès au serveur Plex, pour un jour |
| GET | `/v2/shared/:serveur` | aucun | `{ hidden, others, handled }` : listes partagées, et titres du compte pris par un autre |
| PUT | `/v2/shared/:serveur` | `{ titles, pilot, target? }` | Publie la liste du compte ; même réponse que GET |
| GET | `/v2/shared/:serveur/titles/:key` | aucun | `{ taken, by }` : ce titre est-il déjà pris ? `by` est vide pour une liste privée |
| PUT | `/v2/sharing` | `{ hidden }` | Rend la liste du compte privée, ou la partage |
| DELETE | `/v2/account` | aucun | Efface les données du compte |

`key` est l'identifiant stable côté app : `movie:<id TMDb>` pour un film, `tmdb:<id>` pour une série, sinon
`title:<titre en minuscules>`. Un film compte dans le plafond de séries ; l'app le retire une fois téléchargé.

## Déploiement

Pour créer un service personnel, suivre [le guide](../../docs/service-suivi.md) : `wrangler.toml` est fait pour
ça. Avec `ACCESS = "first"`, le service appartient au premier compte Plex qui s'y connecte, et sa clé de
signature est tirée au hasard puis gardée en base.

Le service par défaut de Homing utilise `wrangler.commun.toml`, non versionné : la même configuration sans `[vars]`,
avec le `database_id` de sa base. Sa clé de signature est un secret du Worker, sans quoi il refuse de répondre.

```bash
openssl rand -hex 32 | npx wrangler secret put SESSION_SECRET --config wrangler.commun.toml
npx wrangler deploy --config wrangler.commun.toml
```

Les tables se créent à la première demande.

### Venir de l'ancien service

Les routes sans `/v2` servent les anciennes versions de l'app, avec le secret partagé `HOMING_TRACKING_SECRET`.
Après une première demande à `/v2/shows`, lancer `migration-v2.sql` pour reprendre les séries. Une fois tous les
appareils à jour, fermer l'ancien accès :

```bash
npx wrangler secret delete HOMING_TRACKING_SECRET --config wrangler.commun.toml
```

## Tests

```bash
npm test   # node --test, logique et routes, avec D1 imité par SQLite
```
