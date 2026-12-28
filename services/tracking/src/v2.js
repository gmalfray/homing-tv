// Service de suivi ouvert à tous les utilisateurs de Homing.
// Le compte vient toujours de la session signée, jamais de la requête : personne ne peut modifier les séries d'un
// autre, ni les lire hors du partage entre comptes d'un même serveur Plex (sharing.js). Des plafonds bornent ce que chacun, et tous ensemble, peuvent consommer.

import { mergeKnown, parseKnown, rowToDownloader, rowToShow } from "./logic.js";
import { admits, prepareTables, signingKey } from "./setup.js";
import { createSession, plexAccount, sessionAccount, usableSecret } from "./session.js";
import { Refus, text } from "./refus.js";
import { SHARING, cleanMembers, forgetSharing, joinServer, publish, setHidden, titleTaken, view } from "./sharing.js";
import { MAX_TEXT, cachedTranslation, translateOne } from "./translate.js";

export const LIMITS = {
  body: 64 * 1024,
  known: 3000,
  texts: 20,
  preferences: 16 * 1024,
};

const number = (value, fallback) => (/^\d{1,9}$/.test(value ?? "") ? Number(value) : fallback);

/** Plafonds réglables dans wrangler.toml, pour qui héberge son propre service. */
export const quotas = (env) => ({
  shows: number(env.MAX_SHOWS, 50),
  /** Caractères traduits par compte et par jour (hors cache). */
  accountChars: number(env.MAX_CHARS_ACCOUNT, 40_000),
  /** Caractères traduits par jour, tous comptes confondus. */
  totalChars: number(env.MAX_CHARS_TOTAL, 250_000),
});

// 250 000 caractères font environ 2 700 neurones (17 par avis de 1 600 caractères, mesuré avec Gemma 4), sur les
// 10 000 offerts chaque jour par Workers AI.

const json = (data, status = 200) =>
  new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json", "cache-control": "no-store" } });

export async function handleV2(request, env, path, fetcher = fetch) {
  try {
    await prepareTables(env);
    const secret = await signingKey(env);
    if (!usableSecret(secret)) throw new Refus(503, "service non configuré");
    if (path === "/session" && request.method === "POST") return await openSession(request, env, secret, fetcher);

    const header = request.headers.get("authorization") || "";
    const account = header.startsWith("Bearer ") ? await sessionAccount(secret, header.slice(7)) : null;
    if (!account) throw new Refus(401, "session absente ou expirée");
    await throttle(env.ACCOUNT_LIMIT, account);

    if (path === "/translate" && request.method === "POST") return await translate(env, account, await body(request));
    if (path === "/shows" && request.method === "GET") return await listShows(env, account);
    if (path === "/downloader") {
      if (request.method === "GET") return await getDownloader(env, account);
      if (request.method === "PUT") return await setDownloader(env, account, await body(request));
      if (request.method === "DELETE") return await clearDownloader(env, account, await body(request));
    }
    if (path === "/service") {
      if (request.method === "GET") return json({ url: await personalService(env, account) });
      if (request.method === "PUT") return await setPersonalService(env, account, await body(request));
    }
    if (path === "/preferences") {
      if (request.method === "GET") return await getPreferences(env, account);
      if (request.method === "PUT") return await setPreferences(env, account, await body(request, LIMITS.preferences));
    }
    if (path === "/account" && request.method === "DELETE") return await deleteAccount(env, account);

    if (path === "/sharing" && request.method === "PUT") return json(await setHidden(env, account, await body(request)));
    const shared = path.match(/^\/shared\/([^/]+)(?:\/(join|titles\/([^/]+)))?$/);
    if (shared) {
      const [, server, action, key] = shared;
      if (action === "join" && request.method === "POST") return json(await joinServer(env, account, server, await body(request), fetcher));
      if (!action && request.method === "PUT") return json(await publish(env, account, server, await body(request, SHARING.body)));
      if (!action && request.method === "GET") return json(await view(env, account, server));
      if (key && request.method === "GET") return json(await titleTaken(env, account, server, showKey(key)));
    }

    const match = path.match(/^\/shows\/([^/]+)(\/state)?$/);
    if (match) {
      const key = showKey(match[1]);
      if (match[2] && request.method === "POST") return await updateState(env, account, key, await body(request));
      if (!match[2] && request.method === "PUT") return await upsertShow(env, account, key, await body(request));
      if (!match[2] && request.method === "DELETE") return await deleteShow(env, account, key);
    }
    throw new Refus(404, "route inconnue");
  } catch (e) {
    if (e instanceof Refus) return json({ error: e.message }, e.status);
    // Le détail reste dans les journaux du Worker : ici l'appelant est un inconnu.
    console.error(e?.message || e);
    return json({ error: "erreur serveur" }, 500);
  }
}

async function throttle(limiter, key) {
  if (!limiter) return;
  const { success } = await limiter.limit({ key });
  if (!success) throw new Refus(429, "trop de demandes, réessaie dans une minute");
}

async function body(request, max = LIMITS.body) {
  if (Number(request.headers.get("content-length")) > max) throw new Refus(413, "demande trop longue");
  const raw = await request.text();
  if (raw.length > max) throw new Refus(413, "demande trop longue");
  let value;
  try {
    value = JSON.parse(raw);
  } catch {
    throw new Refus(400, "corps JSON invalide");
  }
  if (!value || typeof value !== "object" || Array.isArray(value)) throw new Refus(400, "corps JSON invalide");
  return value;
}

const time = (value) => (Number.isFinite(value) && value > 0 ? Math.floor(value) : 0);

function showKey(raw) {
  let key = "";
  try {
    key = decodeURIComponent(raw);
  } catch {}
  if (!/^((?:tmdb|movie):\d{1,10}|title:.{1,200})$/su.test(key)) throw new Refus(400, "clé de série invalide");
  return key;
}

async function openSession(request, env, secret, fetcher) {
  await throttle(env.LOGIN_LIMIT, request.headers.get("cf-connecting-ip") || "inconnue");
  const payload = await body(request);
  const plexToken = text(payload.plexToken, 200);
  const clientId = text(payload.clientId, 100);
  // Uniquement des caractères sans risque dans un en-tête HTTP.
  if (!/^[\w.-]+$/.test(plexToken) || !/^[\w.-]+$/.test(clientId)) throw new Refus(400, "jeton Plex manquant");
  let account;
  try {
    account = await plexAccount(plexToken, clientId, fetcher);
  } catch {
    throw new Refus(502, "Plex ne répond pas");
  }
  if (!account) throw new Refus(401, "compte Plex refusé");
  if (!(await admits(env, account))) throw new Refus(403, "ce service appartient à un autre compte Plex");
  return json({ account, ...(await createSession(secret, account)) });
}

const getRow = (env, account, key) =>
  env.DB.prepare("SELECT * FROM shows WHERE owner = ? AND key = ?").bind(account, key).first();

async function listShows(env, account) {
  const { results } = await env.DB.prepare("SELECT * FROM shows WHERE owner = ? ORDER BY title COLLATE NOCASE").bind(account).all();
  return json({ shows: (results || []).map(rowToShow) });
}

async function upsertShow(env, account, key, payload) {
  const title = text(payload.title, 200);
  if (!title) throw new Refus(400, "titre manquant");
  const now = Date.now();
  const max = quotas(env).shows;
  const tmdbId = Number.isSafeInteger(payload.tmdbId) ? payload.tmdbId : null;
  // Le nombre de séries est vérifié dans la même requête : deux ajouts simultanés ne passent pas le plafond.
  const row = await env.DB.prepare(
    `INSERT INTO shows (owner, key, title, tmdb_id, poster, thumb, added_at, updated_at)
     SELECT ?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7
     WHERE EXISTS (SELECT 1 FROM shows WHERE owner = ?1 AND key = ?2)
        OR (SELECT COUNT(*) FROM shows WHERE owner = ?1) < ?8
     ON CONFLICT(owner, key) DO UPDATE SET title = excluded.title,
       tmdb_id = COALESCE(excluded.tmdb_id, tmdb_id), poster = COALESCE(excluded.poster, poster),
       thumb = COALESCE(excluded.thumb, thumb), updated_at = excluded.updated_at
     RETURNING *`,
  )
    .bind(account, key, title, tmdbId, text(payload.poster, 300) || null, text(payload.thumb, 300) || null, now, max)
    .first();
  if (!row) throw new Refus(409, `pas plus de ${max} titres suivis`);
  return json({ show: rowToShow(row) });
}

async function updateState(env, account, key, payload) {
  const existing = await getRow(env, account, key);
  if (!existing) throw new Refus(404, "série inconnue");
  const incoming = (Array.isArray(payload.known) ? payload.known : []).filter((e) => /^S\d{1,4}E\d{1,5}$/.test(e));
  const known = mergeKnown(parseKnown(existing.known), incoming);
  if (known.length > LIMITS.known) throw new Refus(409, "trop d'épisodes pour cette série");
  const row = await env.DB.prepare(
    `UPDATE shows SET known = ?, baseline_pending = ?, last_check = ?, last_message = ?, updated_at = ?
     WHERE owner = ? AND key = ? RETURNING *`,
  )
    .bind(
      JSON.stringify(known),
      payload.baselinePending === undefined ? existing.baseline_pending : payload.baselinePending ? 1 : 0,
      payload.lastCheck === undefined ? existing.last_check : time(payload.lastCheck),
      payload.message === undefined ? existing.last_message : text(payload.message, 500),
      Date.now(),
      account,
      key,
    )
    .first();
  if (!row) throw new Refus(404, "série inconnue");
  return json({ show: rowToShow(row) });
}

async function deleteShow(env, account, key) {
  await env.DB.prepare("DELETE FROM shows WHERE owner = ? AND key = ?").bind(account, key).run();
  return json({ ok: true });
}

const downloaderRow = (env, account) => env.DB.prepare("SELECT * FROM downloaders WHERE account = ?").bind(account).first();

async function getDownloader(env, account) {
  return json({ downloader: rowToDownloader(await downloaderRow(env, account)) });
}

async function setDownloader(env, account, payload) {
  const deviceId = text(payload.deviceId, 100);
  if (!deviceId) throw new Refus(400, "appareil manquant");
  const deviceLabel = text(payload.deviceLabel, 100) || null;
  await env.DB.prepare(
    `INSERT INTO downloaders (account, device_id, device_label, updated_at) VALUES (?, ?, ?, ?)
     ON CONFLICT(account) DO UPDATE SET device_id = excluded.device_id, device_label = excluded.device_label, updated_at = excluded.updated_at
     WHERE device_id <> excluded.device_id OR device_label IS NOT excluded.device_label`,
  )
    .bind(account, deviceId, deviceLabel, Date.now())
    .run();
  return getDownloader(env, account);
}

async function clearDownloader(env, account, payload) {
  await env.DB.prepare("DELETE FROM downloaders WHERE account = ? AND device_id = ?").bind(account, text(payload.deviceId, 100)).run();
  return json({ ok: true });
}

const personalService = async (env, account) =>
  (await env.DB.prepare("SELECT url FROM services WHERE account = ?").bind(account).first())?.url ?? null;

/** Adresse du service personnel de ce compte, retrouvée par ses autres appareils. Vide : service commun. */
async function setPersonalService(env, account, payload) {
  const url = text(payload.url, 300);
  if (url && !(url.startsWith("https://") && URL.canParse(url))) throw new Refus(400, "adresse invalide");
  await (url
    ? env.DB.prepare("INSERT INTO services (account, url) VALUES (?, ?) ON CONFLICT(account) DO UPDATE SET url = excluded.url").bind(account, url)
    : env.DB.prepare("DELETE FROM services WHERE account = ?").bind(account)
  ).run();
  return json({ url: url || null });
}

async function getPreferences(env, account) {
  const row = await env.DB.prepare("SELECT value, rev FROM preferences WHERE account = ?").bind(account).first();
  return json(row ? { value: JSON.parse(row.value), rev: row.rev } : { value: {}, rev: 0 });
}

/** Préférences communes aux télés du compte. `rev` est la version lue : dépassée, une autre télé a écrit entre-temps. */
async function setPreferences(env, account, { value, rev }) {
  if (!value || typeof value !== "object" || Array.isArray(value)) throw new Refus(400, "préférences invalides");
  if (!Number.isSafeInteger(rev) || rev < 0) throw new Refus(400, "version invalide");
  const text = JSON.stringify(value);
  const row = await (rev === 0
    ? env.DB.prepare("INSERT INTO preferences (account, value, rev, updated_at) VALUES (?, ?, 1, ?) ON CONFLICT(account) DO NOTHING RETURNING rev")
        .bind(account, text, Date.now())
    : env.DB.prepare("UPDATE preferences SET value = ?, rev = rev + 1, updated_at = ? WHERE account = ? AND rev = ? RETURNING rev")
        .bind(text, Date.now(), account, rev)
  ).first();
  if (!row) throw new Refus(409, "préférences changées par une autre télé");
  return json({ rev: row.rev });
}

/** Efface tout ce que le service garde sur ce compte. */
async function deleteAccount(env, account) {
  await env.DB.batch([
    env.DB.prepare("DELETE FROM shows WHERE owner = ?").bind(account),
    env.DB.prepare("DELETE FROM downloaders WHERE account = ?").bind(account),
    env.DB.prepare("DELETE FROM services WHERE account = ?").bind(account),
    env.DB.prepare("DELETE FROM preferences WHERE account = ?").bind(account),
    env.DB.prepare("DELETE FROM usage WHERE scope = ?").bind(account),
    ...forgetSharing(env, account),
  ]);
  return json({ ok: true });
}

/** Traduit ce qui tient dans les plafonds ; le reste est rendu dans sa langue d'origine. */
async function translate(env, account, payload) {
  const texts = (Array.isArray(payload.texts) ? payload.texts : []).slice(0, LIMITS.texts)
    .map((t) => (typeof t === "string" ? t : ""));
  const translations = [];
  // Réservés un par un, puis traduits ensemble : dès qu'un plafond est atteint, les suivants ne consomment plus rien.
  let open = true;
  for (const original of texts) {
    const input = original.slice(0, MAX_TEXT);
    if (!input.trim()) {
      translations.push(original);
      continue;
    }
    const cached = await cachedTranslation(env, input);
    if (cached) {
      translations.push(cached);
      continue;
    }
    open = open && (await reserve(env, account, input.length));
    translations.push(open ? translateOne(env, input) : original);
  }
  return json({ translations: await Promise.all(translations) });
}

/** Compte `chars` avant de les traduire. Faux si le plafond du compte ou le plafond commun serait dépassé. */
async function reserve(env, account, chars) {
  const day = new Date().toISOString().slice(0, 10);
  const { accountChars, totalChars } = quotas(env);
  return (await take(env, day, account, chars, accountChars)) && (await take(env, day, "*", chars, totalChars));
}

async function take(env, day, scope, chars, max) {
  const row = await env.DB.prepare(
    `INSERT INTO usage (day, scope, chars) VALUES (?1, ?2, ?3)
     ON CONFLICT(day, scope) DO UPDATE SET chars = chars + excluded.chars WHERE chars + excluded.chars <= ?4
     RETURNING chars`,
  )
    .bind(day, scope, chars, max)
    .first();
  return !!row;
}

/** Ménage quotidien (déclencheur cron) : compteurs des jours passés, listes partagées des comptes disparus. */
export async function cleanUp(env, now = new Date()) {
  await prepareTables(env);
  await env.DB.prepare("DELETE FROM usage WHERE day < ?").bind(now.toISOString().slice(0, 10)).run();
  await cleanMembers(env, now.getTime());
}
