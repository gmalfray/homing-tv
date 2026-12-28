# Créer ton propre service pour les téléchargements auto

Homing offre un service par défaut, qui garde la liste des titres en téléchargement auto et traduit les avis. Il est gratuit et
limité : 50 séries par compte Plex, et un volume de traduction par jour. Pour aller plus loin, installe le même
service sur ton compte Cloudflare. Il n'appartient qu'à toi, avec 1000 séries et plus de traduction.

L'offre gratuite de Cloudflare suffit. Une fois ses quotas du jour atteints, le service s'arrête jusqu'au
lendemain, sans facture. Ne passe pas en **Workers Paid** si tu veux garder cette garantie.

Le partage des listes entre comptes d'un même serveur Plex continue de passer par le service par défaut, où ton app
publie les titres de ta liste. Si elle est privée, les autres n'y voient que « Déjà pris » sur un titre. Les préférences communes à tes télés y restent aussi.

## Depuis un téléphone ou un ordinateur

Il faut un compte Cloudflare et un compte GitHub, gratuits tous les deux.

1. Ouvrir la page de réglages de Homing : sur la télé, Réglages > Depuis un téléphone, puis scanner le QR code.
   Sur un téléphone, Réglages, partie Téléchargements, Téléchargements auto.
2. Toucher « Créer mon service », se connecter à Cloudflare, puis valider l'installation :

   [![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/gmalfray/homing-tv/tree/main/services/tracking)

3. Ouvrir l'adresse du service, de la forme `https://homing-tracking.….workers.dev`, et toucher « Copier
   l'adresse ».
4. La coller dans « Adresse de ton service » et enregistrer.

Le service appartient au premier compte Plex qui s'y connecte : relie-le juste après l'avoir créé. Tes autres
appareils, reliés au même compte Plex, le retrouvent seuls au démarrage suivant, et y envoient leurs titres en
téléchargement auto.

Pour revenir en arrière, choisir « Revenir au service par défaut » sur la télé, ou vider le champ sur le téléphone.

## En ligne de commande

Avec [Node.js](https://nodejs.org) 22 ou plus récent, sans compte GitHub :

```bash
git clone https://github.com/gmalfray/homing-tv
cd homing-tv/services/tracking
npx wrangler login
npx wrangler deploy
```

La base, ses tables et la clé de signature se créent seules. Les plafonds se règlent dans `wrangler.toml`.
