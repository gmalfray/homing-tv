-- État central des séries suivies par Homing.
-- La liste est commune à tous les appareils ; `owner` (compte Plex) désigne celui qui a le droit
-- de lancer les téléchargements automatiques de la série.
CREATE TABLE IF NOT EXISTS tracked_shows (
  key              TEXT PRIMARY KEY,          -- identifiant stable : "tmdb:<id>" ou "title:<titre>"
  title            TEXT NOT NULL,
  tmdb_id          INTEGER,
  owner            TEXT NOT NULL,             -- compte Plex propriétaire (seul à grabber en auto)
  owner_label      TEXT,                      -- nom affichable du propriétaire (pseudo Plex)
  owner_avatar     TEXT,                      -- URL de l'avatar Plex du propriétaire
  poster           TEXT,
  thumb            TEXT,
  baseline_pending INTEGER NOT NULL DEFAULT 1,
  known            TEXT NOT NULL DEFAULT '[]', -- tableau JSON d'épisodes connus, ex. ["S01E01","S01E02"]
  last_check       INTEGER NOT NULL DEFAULT 0,
  last_message     TEXT NOT NULL DEFAULT '',
  added_at         INTEGER NOT NULL DEFAULT 0,
  updated_at       INTEGER NOT NULL DEFAULT 0
);

-- Cache de traduction EN→FR des critiques TMDb (Workers AI). Partagé par tous les appareils.
CREATE TABLE IF NOT EXISTS translations (
  hash       TEXT PRIMARY KEY,          -- empreinte SHA-256 du texte source (tronqué)
  fr         TEXT NOT NULL,             -- traduction française
  updated_at INTEGER NOT NULL DEFAULT 0
);

-- Appareil désigné pour lancer les téléchargements automatiques, un par compte Plex.
-- Sert à nommer le responsable sur les autres appareils (« téléchargé par … »).
CREATE TABLE IF NOT EXISTS downloaders (
  account      TEXT PRIMARY KEY,          -- compte Plex
  device_id    TEXT NOT NULL,             -- identifiant stable de l'appareil (clientId)
  device_label TEXT,                      -- nom affichable (modèle de l'appareil)
  updated_at   INTEGER NOT NULL DEFAULT 0
);
