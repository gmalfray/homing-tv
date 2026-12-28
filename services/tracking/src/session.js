// Sessions du service ouvert : un jeton signé (HMAC-SHA-256) qui porte le compte Plex vérifié et une date
// de fin. Rien n'est gardé côté serveur, et le jeton Plex n'est ni stocké ni journalisé.

export const SESSION_DAYS = 30;

const encoder = new TextEncoder();

const toB64 = (bytes) =>
  btoa(String.fromCharCode(...new Uint8Array(bytes))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

const fromB64 = (text) => Uint8Array.from(atob(text.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));

const hmacKey = (secret) =>
  crypto.subtle.importKey("raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]);

/** Vrai si le secret de signature est assez long pour ne pas se deviner. */
export const usableSecret = (secret) => typeof secret === "string" && secret.length >= 32;

export async function createSession(secret, account, now = Date.now()) {
  const expiresAt = now + SESSION_DAYS * 86_400_000;
  const payload = toB64(encoder.encode(JSON.stringify({ a: account, e: expiresAt })));
  const signature = await crypto.subtle.sign("HMAC", await hmacKey(secret), encoder.encode(payload));
  return { token: `${payload}.${toB64(signature)}`, expiresAt };
}

/** Compte porté par le jeton, ou null s'il est abîmé, falsifié ou expiré. */
export async function sessionAccount(secret, token, now = Date.now()) {
  try {
    const [payload, signature, extra] = (token || "").split(".");
    if (!payload || !signature || extra !== undefined) return null;
    // `verify` compare en temps constant.
    const ok = await crypto.subtle.verify("HMAC", await hmacKey(secret), fromB64(signature), encoder.encode(payload));
    if (!ok) return null;
    const { a, e } = JSON.parse(new TextDecoder().decode(fromB64(payload)));
    return typeof a === "string" && a && typeof e === "number" && e > now ? a : null;
  } catch {
    return null;
  }
}

/** Lecture sur plex.tv avec ce jeton. Null si Plex le refuse. */
async function plexGet(path, token, clientId, fetcher) {
  const response = await fetcher(`https://plex.tv/api/v2/${path}`, {
    headers: {
      accept: "application/json",
      "x-plex-token": token,
      "x-plex-client-identifier": clientId,
      "x-plex-product": "Homing",
    },
  });
  if (response.status === 401 || response.status === 403 || response.status === 422) return null;
  if (!response.ok) throw new Error(`plex.tv ${response.status}`);
  return response.json();
}

const accountOf = (id) => (Number.isSafeInteger(id) && id > 0 ? `plex:${id}` : null);

/** Demande à Plex à qui appartient ce jeton. Null si Plex le refuse. */
export async function plexAccount(token, clientId, fetcher = fetch) {
  return accountOf((await plexGet("user", token, clientId, fetcher))?.id);
}

/** Compte, nom affichable et avatar, tels que Plex les donne. */
export async function plexProfile(token, clientId, fetcher = fetch) {
  const user = await plexGet("user", token, clientId, fetcher);
  const account = accountOf(user?.id);
  if (!account) return null;
  const name = [user.title, user.username].find((n) => typeof n === "string" && n.trim())?.trim().slice(0, 60) ?? "Un autre compte";
  const avatar = typeof user.thumb === "string" && user.thumb.startsWith("https://") ? user.thumb.slice(0, 300) : null;
  return { account, name, avatar };
}

/**
 * Propriétaire de ce serveur Plex vu par ce jeton : "self", "plex:<id>", ou null si le compte n'y a pas accès (ou si
 * Plex ne dit pas à qui il est).
 */
export async function plexServerOwner(token, clientId, server, fetcher = fetch) {
  const resources = await plexGet("resources?includeHttps=1", token, clientId, fetcher);
  const found = (Array.isArray(resources) ? resources : [])
    .find((r) => r?.clientIdentifier === server && String(r.provides ?? "").split(",").includes("server"));
  if (!found) return null;
  return found.owned === true ? "self" : accountOf(Number(found.ownerId));
}
