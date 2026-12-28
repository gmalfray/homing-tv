// Listes partagées entre les comptes d'un même serveur Plex.
// Un compte n'entre dans le groupe d'un serveur que si plex.tv confirme qu'il y a accès, et il est revérifié
// chaque jour. Une liste privée ne sort jamais d'ici : on apprend seulement, titre par titre, qu'il est pris.

import { Refus, text } from "./refus.js";
import { plexProfile, plexServerOwner } from "./session.js";

const HOUR = 3_600_000;
export const SHARING = {
  titles: 1000,
  body: 256 * 1024,
  members: 100,
  /** Au-delà, l'accès au serveur Plex est revérifié. */
  verified: 24 * HOUR,
  /** Appareil pilote muet depuis ce temps : ses titres ne bloquent plus ceux des autres. */
  active: 72 * HOUR,
  /** Compte plus vu depuis ce temps : sa liste n'est plus montrée, puis elle est effacée. */
  gone: 30 * 24 * HOUR,
};

const SERVER = /^[\w-]{8,64}$/;
const KEY = /^((?:tmdb|movie):\d{1,10}|title:.{1,200})$/su;

/** Rejoint le groupe d'un serveur : Plex dit à qui est le jeton, puis si ce compte a accès au serveur. */
export async function joinServer(env, account, server, payload, fetcher, now = Date.now()) {
  checkServer(server);
  const plexToken = text(payload.plexToken, 200);
  const clientId = text(payload.clientId, 100);
  if (!/^[\w.-]+$/.test(plexToken) || !/^[\w.-]+$/.test(clientId)) throw new Refus(400, "jeton Plex manquant");
  let profile, owner;
  try {
    [profile, owner] = await Promise.all([
      plexProfile(plexToken, clientId, fetcher),
      plexServerOwner(plexToken, clientId, server, fetcher),
    ]);
  } catch {
    throw new Refus(502, "Plex ne répond pas");
  }
  if (!profile || profile.account !== account) throw new Refus(401, "compte Plex refusé");
  if (!owner) {
    await env.DB.prepare("DELETE FROM members WHERE account = ? AND server = ?").bind(account, server).run();
    throw new Refus(403, "ce compte n'a pas accès à ce serveur Plex");
  }
  // Le propriétaire, donné par Plex, fait partie du groupe : annoncer chez soi l'identifiant du serveur d'un autre
  // ne fait pas entrer dans le sien.
  const group = `${owner === "self" ? account : owner}|${server}`;
  await env.DB.prepare(
    `INSERT INTO members (account, server, grp, name, avatar, verified_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6)
     ON CONFLICT(account, server) DO UPDATE SET grp = excluded.grp, name = excluded.name, avatar = excluded.avatar,
       verified_at = excluded.verified_at`,
  ).bind(account, server, group, profile.name, profile.avatar, now).run();
  return { ok: true };
}

/**
 * Publie la liste du compte sur ce serveur. Seul l'appareil qui télécharge (`pilot`) l'y installe : c'est chez lui
 * que les titres arrivent. Les autres appareils du compte ne font que la tenir à jour.
 */
export async function publish(env, account, server, payload, now = Date.now()) {
  const me = await membership(env, account, server, now);
  const titles = JSON.stringify(cleanTitles(payload.titles, now));
  if (payload.pilot !== true) {
    if (me.active_at > 0 && me.titles !== titles) {
      await env.DB.prepare("UPDATE members SET titles = ? WHERE account = ? AND server = ?").bind(titles, account, server).run();
    }
    return view(env, account, server, now);
  }
  const target = text(payload.target, 100);
  // Les écritures sont comptées : rien n'est écrit quand rien ne change.
  if (me.titles !== titles || me.target !== target || now - me.active_at > SHARING.active / 6) {
    await env.DB.batch([
      env.DB.prepare("UPDATE members SET titles = ?, target = ?, active_at = ? WHERE account = ? AND server = ?")
        .bind(titles, target, now, account, server),
      env.DB.prepare("UPDATE members SET titles = '[]', active_at = 0 WHERE account = ? AND server <> ? AND active_at > 0")
        .bind(account, server),
    ]);
  }
  return view(env, account, server, now);
}

/** Ce que ce compte a le droit de voir : les listes partagées, et lesquels de ses titres sont pris par un autre. */
export async function view(env, account, server, now = Date.now()) {
  const me = await membership(env, account, server, now);
  const others = await otherMembers(env, me, now);
  const handled = {};
  for (const mine of me.titles === "[]" ? [] : JSON.parse(me.titles)) {
    const first = holders(others, me, mine.key, now)
      .filter((h) => h.addedAt < mine.addedAt || (h.addedAt === mine.addedAt && h.account < account))[0];
    if (first) handled[mine.key] = first.by;
  }
  return {
    hidden: await isHidden(env, account),
    others: others.filter((o) => !o.hidden && o.titles.length)
      .map((o) => ({ name: o.name, avatar: o.avatar, active: isActive(o, me, now), titles: o.titles })),
    handled,
  };
}

/** Ce titre est-il déjà en téléchargement auto chez un autre ? `by` reste vide quand sa liste est privée. */
export async function titleTaken(env, account, server, key, now = Date.now()) {
  if (!KEY.test(key)) throw new Refus(400, "clé de titre invalide");
  const me = await membership(env, account, server, now);
  const [first] = holders(await otherMembers(env, me, now), me, key, now);
  return { taken: !!first, by: first?.by ?? null };
}

/** Liste privée ou partagée, pour tout le compte. */
export async function setHidden(env, account, payload) {
  if (typeof payload.hidden !== "boolean") throw new Refus(400, "choix manquant");
  await env.DB.prepare("INSERT INTO sharing (account, hidden) VALUES (?, ?) ON CONFLICT(account) DO UPDATE SET hidden = excluded.hidden")
    .bind(account, payload.hidden ? 1 : 0).run();
  return { hidden: payload.hidden };
}

export const forgetSharing = (env, account) => [
  env.DB.prepare("DELETE FROM members WHERE account = ?").bind(account),
  env.DB.prepare("DELETE FROM sharing WHERE account = ?").bind(account),
];

export const cleanMembers = (env, now) => env.DB.prepare("DELETE FROM members WHERE verified_at < ?").bind(now - SHARING.gone).run();

function checkServer(server) {
  if (!SERVER.test(server)) throw new Refus(400, "serveur invalide");
}

async function membership(env, account, server, now) {
  checkServer(server);
  const row = await env.DB.prepare("SELECT * FROM members WHERE account = ? AND server = ?").bind(account, server).first();
  if (!row || now - row.verified_at > SHARING.verified) throw new Refus(403, "accès au serveur Plex à vérifier");
  return row;
}

const isHidden = async (env, account) =>
  (await env.DB.prepare("SELECT hidden FROM sharing WHERE account = ?").bind(account).first())?.hidden === 1;

async function otherMembers(env, me, now) {
  const { results } = await env.DB.prepare(
    `SELECT m.*, COALESCE(s.hidden, 0) AS hidden FROM members m LEFT JOIN sharing s ON s.account = m.account
     WHERE m.grp = ? AND m.account <> ? AND m.verified_at > ? ORDER BY m.name COLLATE NOCASE LIMIT ?`,
  ).bind(me.grp, me.account, now - SHARING.gone, SHARING.members).all();
  return (results || []).map((row) => ({ ...row, titles: JSON.parse(row.titles) }));
}

/**
 * Faux si l'appareil pilote de ce compte ne donne plus signe, ou s'il envoie ses titres à un autre Deluge que le
 * mien : les attendre de lui, c'est risquer de ne jamais les avoir.
 */
const isActive = (other, me, now) => now - other.active_at <= SHARING.active && (!me.target || other.target === me.target);

/** Autres comptes qui téléchargent vraiment ce titre, le plus ancien d'abord. */
function holders(others, me, key, now) {
  return others
    .filter((o) => isActive(o, me, now))
    .flatMap((o) => o.titles.filter((t) => t.key === key)
      .map((t) => ({ account: o.account, addedAt: t.addedAt, by: o.hidden ? null : o.name })))
    .sort((a, b) => a.addedAt - b.addedAt || (a.account < b.account ? -1 : 1));
}

function cleanTitles(titles, now) {
  if (!Array.isArray(titles)) throw new Refus(400, "titres manquants");
  const kept = new Map();
  for (const t of titles) {
    const title = text(t?.title, 200);
    if (kept.size >= SHARING.titles || !title || typeof t.key !== "string" || !KEY.test(t.key)) continue;
    const poster = typeof t.poster === "string" && /^\/[\w-]{1,100}\.\w{3,4}$/.test(t.poster) ? t.poster : null;
    const addedAt = Number.isSafeInteger(t.addedAt) && t.addedAt > 0 ? Math.min(t.addedAt, now) : now;
    kept.set(t.key, { key: t.key, title, poster, addedAt });
  }
  return [...kept.values()].sort((a, b) => (a.key < b.key ? -1 : 1));
}
