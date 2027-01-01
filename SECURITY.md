# Sécurité et données

## Signaler une faille

Ne l'écris pas dans une fiche publique. Utilise le formulaire privé de GitHub :
[Signaler une faille](https://github.com/gmalfray/homing-tv/security/advisories/new). Seul le propriétaire du dépôt la verra
jusqu'à sa correction.

Dis si possible la version de Homing, l'appareil, les étapes pour reproduire la faille et ce qu'elle permet de faire. N'y mets
ni mot de passe, ni clé d'API, ni jeton Plex.

Homing est un projet personnel : la réponse peut prendre quelques jours. Les corrections sortent dans la dernière version
seulement.

Le service en ligne des téléchargements auto est concerné aussi. Son modèle de confiance est décrit dans
[services/tracking](services/tracking/README.md#modèle-de-confiance).

## Ce que Homing fait de tes données

- La page de réglages n'est servie que pendant que l'écran Réglages, ou l'étape Téléchargements de l'assistant, est ouvert, et demande le code
  d'appairage à six chiffres.
- Les jetons, mots de passe, clés d'API et l'adresse de Deluge sont chiffrés (AES-GCM, clé gardée
  dans le Keystore Android) avant d'être écrits dans le stockage privé de l'application. Sur ordinateur, la clé est un fichier
  à part, dans ton dossier d'utilisateur : un autre programme lancé par toi pourrait le lire.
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
