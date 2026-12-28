import { authorized, canMutate, mergeKnown, parseKnown, rowToDownloader, rowToShow } from "./logic.js";
import { translateOne } from "./translate.js";
import { welcome } from "./page.js";
import { isPersonal } from "./setup.js";
import { cleanUp, handleV2 } from "./v2.js";

// État central des séries suivies par Homing (Worker + D1).
// Liste commune à tous les appareils ; chaque série a un propriétaire (compte Plex) qui est le seul
// autorisé à faire évoluer son état de téléchargement (ligne de base, épisodes récupérés).
// Modèle de confiance : un secret partagé authentifie les appareils, tous personnels ; le compte Plex
// voyage dans la requête et n'est pas revérifié côté serveur.

const json = (data, status = 200) =>
  new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json" } });

export default {
  async scheduled(_event, env) {
    await cleanUp(env);
  },

  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";

    if (path === "/health") return json({ ok: true });

    if (path === "/" && isPersonal(env)) return welcome(url.origin);

    // Service ouvert à tous : une session par compte Plex, chacun ne voit que ses séries.
    if (path.startsWith("/v2/")) return handleV2(request, env, path.slice(3));

    // Ancien service à secret partagé, le temps de mettre à jour les appareils. Retirer le secret du
    // Worker le ferme : `authorized` refuse tout quand il est absent.

    if (!authorized(request, env.HOMING_TRACKING_SECRET)) {
      return json({ error: "non autorisé" }, 401);
    }

    try {
      if (path === "/translate" && request.method === "POST") return await translate(env, await body(request));

      if (path === "/shows" && request.method === "GET") return await listShows(env);

      if (path === "/downloader") {
        if (request.method === "GET") return await getDownloader(env, url.searchParams.get("account"));
        if (request.method === "PUT") return await setDownloader(env, await body(request));
        if (request.method === "DELETE") return await clearDownloader(env, await body(request));
      }

      const match = path.match(/^\/shows\/([^/]+)(\/state)?$/);
      if (match) {
        const key = decodeURIComponent(match[1]);
        const isState = match[2] === "/state";
        if (isState && request.method === "POST") return await updateState(env, key, await body(request));
        if (!isState && request.method === "PUT") return await upsertShow(env, key, await body(request));
        if (!isState && request.method === "DELETE") return await deleteShow(env, key, await body(request));
      }
      return json({ error: "route inconnue" }, 404);
    } catch (e) {
      if (e instanceof BadRequest) return json({ error: e.message }, 400);
      // Le détail reste dans les journaux du Worker.
      console.error(e?.message || e);
      return json({ error: "erreur serveur" }, 500);
    }
  },
};

class BadRequest extends Error {}

async function body(request) {
  try {
    return await request.json();
  } catch {
    throw new BadRequest("corps JSON invalide");
  }
}

function requireAccount(payload) {
  const account = (payload?.account || "").toString().trim();
  if (!account) throw new BadRequest("compte manquant");
  return account;
}

// Traduction EN→FR de textes (critiques TMDb) via Workers AI (voir translate.js).
// Cache D1 best-effort : si la table `translations` n'existe pas, on traduit sans cacher.
async function translate(env, payload) {
  const texts = Array.isArray(payload?.texts) ? payload.texts : [];
  // Traductions en parallèle : les avis d'une fiche partent ensemble plutôt qu'en série, le premier
  // chargement ne cumule plus les latences. Le cache D1 rend les suivantes immédiates.
  const out = await Promise.all(
    texts.slice(0, 20).map((raw) => translateOne(env, (raw ?? "").toString())),
  );
  return json({ translations: out });
}

async function listShows(env) {
  const { results } = await env.DB.prepare(
    "SELECT * FROM tracked_shows ORDER BY title COLLATE NOCASE",
  ).all();
  return json({ shows: (results || []).map(rowToShow) });
}

async function getRow(env, key) {
  return await env.DB.prepare("SELECT * FROM tracked_shows WHERE key = ?").bind(key).first();
}

// Suivre une série, ou rafraîchir ses métadonnées. Le propriétaire est fixé à la création ; une
// requête avec `claim: true` le réattribue au compte appelant (changer d'appareil responsable).
async function upsertShow(env, key, payload) {
  const account = requireAccount(payload);
  const title = (payload.title || "").toString().trim();
  if (!title) throw new BadRequest("titre manquant");
  const now = Date.now();
  const existing = await getRow(env, key);

  const ownerLabel = payload.ownerLabel ?? null;
  const ownerAvatar = payload.ownerAvatar ?? null;

  if (!existing) {
    await env.DB.prepare(
      `INSERT INTO tracked_shows (key, title, tmdb_id, owner, owner_label, owner_avatar, poster, thumb, baseline_pending, known, last_check, last_message, added_at, updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, '[]', 0, '', ?, ?)`,
    )
      .bind(key, title, payload.tmdbId ?? null, account, ownerLabel, ownerAvatar, payload.poster ?? null, payload.thumb ?? null, now, now)
      .run();
    return json({ show: rowToShow(await getRow(env, key)) }, 201);
  }

  // On ne réécrit l'identité du propriétaire (libellé, avatar) qu'à la création ou lors d'un claim.
  const claimed = payload.claim === true;
  const owner = claimed ? account : existing.owner;
  await env.DB.prepare(
    `UPDATE tracked_shows SET title = ?, tmdb_id = ?, owner = ?, owner_label = ?, owner_avatar = ?, poster = ?, thumb = ?, updated_at = ? WHERE key = ?`,
  )
    .bind(
      title,
      payload.tmdbId ?? existing.tmdb_id ?? null,
      owner,
      claimed ? ownerLabel : existing.owner_label ?? null,
      claimed ? ownerAvatar : existing.owner_avatar ?? null,
      payload.poster ?? existing.poster ?? null,
      payload.thumb ?? existing.thumb ?? null,
      now,
      key,
    )
    .run();
  return json({ show: rowToShow(await getRow(env, key)) });
}

// Mettre à jour l'état de téléchargement (ligne de base, épisodes récupérés) : réservé au propriétaire.
async function updateState(env, key, payload) {
  const account = requireAccount(payload);
  const existing = await getRow(env, key);
  if (!existing) throw new BadRequest("série inconnue");
  if (!canMutate(existing.owner, account)) return json({ error: "pas le propriétaire" }, 403);

  const known = mergeKnown(parseKnown(existing.known), payload.known || []);
  const baseline = payload.baselinePending === undefined ? existing.baseline_pending : payload.baselinePending ? 1 : 0;
  const lastCheck = payload.lastCheck === undefined ? existing.last_check : Number(payload.lastCheck) || 0;
  const message = payload.message === undefined ? existing.last_message : (payload.message || "").toString();

  await env.DB.prepare(
    `UPDATE tracked_shows SET known = ?, baseline_pending = ?, last_check = ?, last_message = ?, updated_at = ? WHERE key = ?`,
  )
    .bind(JSON.stringify(known), baseline, lastCheck, message, Date.now(), key)
    .run();
  return json({ show: rowToShow(await getRow(env, key)) });
}

// Appareil téléchargeur du compte : qui lance les téléchargements automatiques.
async function getDownloader(env, accountRaw) {
  const account = (accountRaw || "").toString().trim();
  if (!account) throw new BadRequest("compte manquant");
  const row = await env.DB.prepare("SELECT * FROM downloaders WHERE account = ?").bind(account).first();
  return json({ downloader: rowToDownloader(row) });
}

// Cet appareil devient le téléchargeur du compte (un seul à la fois, dernier arrivé l'emporte).
async function setDownloader(env, payload) {
  const account = requireAccount(payload);
  const deviceId = (payload.deviceId || "").toString().trim();
  if (!deviceId) throw new BadRequest("appareil manquant");
  await env.DB.prepare(
    `INSERT INTO downloaders (account, device_id, device_label, updated_at) VALUES (?, ?, ?, ?)
     ON CONFLICT(account) DO UPDATE SET device_id = excluded.device_id, device_label = excluded.device_label, updated_at = excluded.updated_at`,
  )
    .bind(account, deviceId, payload.deviceLabel ?? null, Date.now())
    .run();
  const row = await env.DB.prepare("SELECT * FROM downloaders WHERE account = ?").bind(account).first();
  return json({ downloader: rowToDownloader(row) });
}

// Ne retire l'enregistrement que si c'est bien cet appareil (un autre a pu prendre le relais).
async function clearDownloader(env, payload) {
  const account = requireAccount(payload);
  const deviceId = (payload.deviceId || "").toString().trim();
  const row = await env.DB.prepare("SELECT * FROM downloaders WHERE account = ?").bind(account).first();
  if (row && (!deviceId || row.device_id === deviceId)) {
    await env.DB.prepare("DELETE FROM downloaders WHERE account = ?").bind(account).run();
  }
  return json({ ok: true });
}

// Ne plus suivre : réservé au propriétaire (on ne retire pas la série d'un autre compte).
async function deleteShow(env, key, payload) {
  const account = requireAccount(payload);
  const existing = await getRow(env, key);
  if (!existing) return json({ ok: true });
  if (!canMutate(existing.owner, account)) return json({ error: "pas le propriétaire" }, 403);
  await env.DB.prepare("DELETE FROM tracked_shows WHERE key = ?").bind(key).run();
  return json({ ok: true });
}
