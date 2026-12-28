// Mise en place du service : les tables se créent seules, à la première demande. Rien à lancer à la main.
//   shows        séries suivies, par compte Plex vérifié ("plex:42") ; clé "tmdb:<id>" ou "title:<titre>"
//   usage        caractères traduits par jour et par compte, "*" pour le total
//   translations cache des avis traduits
//   downloaders  appareil pilote de chaque compte
//   services     adresse du service personnel de chaque compte, pour que ses autres appareils le retrouvent
//   members      comptes de chaque serveur Plex, vérifiés par plex.tv, et la liste que chacun y publie
//   sharing      comptes dont la liste est privée
//   preferences  préférences communes aux télés de chaque compte, et leur numéro de version
//   config       clé de signature et propriétaire d'un service personnel

const TABLES = [
  `CREATE TABLE IF NOT EXISTS shows (
  owner            TEXT NOT NULL,
  key              TEXT NOT NULL,
  title            TEXT NOT NULL,
  tmdb_id          INTEGER,
  poster           TEXT,
  thumb            TEXT,
  baseline_pending INTEGER NOT NULL DEFAULT 1,
  known            TEXT NOT NULL DEFAULT '[]',
  last_check       INTEGER NOT NULL DEFAULT 0,
  last_message     TEXT NOT NULL DEFAULT '',
  added_at         INTEGER NOT NULL DEFAULT 0,
  updated_at       INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (owner, key)
)`,
  `CREATE TABLE IF NOT EXISTS usage (
  day   TEXT NOT NULL,
  scope TEXT NOT NULL,
  chars INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, scope)
)`,
  `CREATE TABLE IF NOT EXISTS translations (
  hash       TEXT PRIMARY KEY,
  fr         TEXT NOT NULL,
  updated_at INTEGER NOT NULL DEFAULT 0
)`,
  `CREATE TABLE IF NOT EXISTS downloaders (
  account      TEXT PRIMARY KEY,
  device_id    TEXT NOT NULL,
  device_label TEXT,
  updated_at   INTEGER NOT NULL DEFAULT 0
)`,
  `CREATE TABLE IF NOT EXISTS services (
  account TEXT PRIMARY KEY,
  url     TEXT NOT NULL
)`,
  `CREATE TABLE IF NOT EXISTS members (
  account     TEXT NOT NULL,
  server      TEXT NOT NULL,
  grp         TEXT NOT NULL,
  name        TEXT NOT NULL,
  avatar      TEXT,
  target      TEXT NOT NULL DEFAULT '',
  titles      TEXT NOT NULL DEFAULT '[]',
  active_at   INTEGER NOT NULL DEFAULT 0,
  verified_at INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (account, server)
)`,
  `CREATE INDEX IF NOT EXISTS members_grp ON members (grp)`,
  `CREATE TABLE IF NOT EXISTS sharing (
  account TEXT PRIMARY KEY,
  hidden  INTEGER NOT NULL DEFAULT 0
)`,
  `CREATE TABLE IF NOT EXISTS preferences (
  account    TEXT PRIMARY KEY,
  value      TEXT NOT NULL,
  rev        INTEGER NOT NULL,
  updated_at INTEGER NOT NULL DEFAULT 0
)`,
  `CREATE TABLE IF NOT EXISTS config (
  name  TEXT PRIMARY KEY,
  value TEXT NOT NULL
)`,
];

const ready = new WeakSet();

export async function prepareTables(env) {
  if (ready.has(env.DB)) return;
  await env.DB.batch(TABLES.map((sql) => env.DB.prepare(sql)));
  ready.add(env.DB);
}

/** Service personnel : il appartient au premier compte Plex qui s'y connecte, et à lui seul. */
export const isPersonal = (env) => env.ACCESS === "first";

const setting = async (env, name) => (await env.DB.prepare("SELECT value FROM config WHERE name = ?").bind(name).first())?.value ?? null;

/** Enregistre `value` si rien ne l'est encore, et rend la valeur retenue : deux demandes simultanées s'accordent. */
async function settle(env, name, value) {
  await env.DB.prepare("INSERT OR IGNORE INTO config (name, value) VALUES (?, ?)").bind(name, value).run();
  return setting(env, name);
}

/** Clé de signature : le secret du Worker, ou pour un service personnel, une clé tirée au hasard et gardée en base. */
export async function signingKey(env) {
  if (env.SESSION_SECRET || !isPersonal(env)) return env.SESSION_SECRET;
  return (await setting(env, "session_key")) ??
    settle(env, "session_key", [...crypto.getRandomValues(new Uint8Array(32))].map((b) => b.toString(16).padStart(2, "0")).join(""));
}

/** Vrai si ce compte peut se connecter. Sur un service personnel, le premier venu en devient propriétaire. */
export async function admits(env, account) {
  return !isPersonal(env) || (await settle(env, "owner", account)) === account;
}
