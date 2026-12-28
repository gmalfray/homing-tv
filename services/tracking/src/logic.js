// Logique pure du service de suivi, sans D1 ni réseau : c'est le cœur des décisions
// (authentification, propriété, fusion des épisodes connus), testé à part.

/** Vrai si la requête porte le secret partagé attendu. */
export function authorized(request, secret) {
  if (!secret) return false;
  const header = request.headers.get("authorization") || "";
  const token = header.startsWith("Bearer ") ? header.slice(7) : "";
  return token.length > 0 && token === secret;
}

/** Seul le compte propriétaire peut muter l'état de téléchargement d'une série. */
export function canMutate(owner, account) {
  return !!account && account === owner;
}

/** Union ordonnée des épisodes déjà connus et des nouveaux, sans doublon. */
export function mergeKnown(existing, incoming) {
  const set = new Set();
  for (const e of existing || []) if (typeof e === "string" && e) set.add(e);
  for (const e of incoming || []) if (typeof e === "string" && e) set.add(e);
  return [...set].sort();
}

/** Tableau JSON d'épisodes connus → tableau de chaînes, tolérant aux données abîmées. */
export function parseKnown(json) {
  try {
    const value = JSON.parse(json ?? "[]");
    return Array.isArray(value) ? value.filter((e) => typeof e === "string") : [];
  } catch {
    return [];
  }
}

/** Ligne D1 → appareil téléchargeur renvoyé à l'app (ou null si aucun). */
export function rowToDownloader(row) {
  if (!row) return null;
  return {
    account: row.account,
    deviceId: row.device_id,
    deviceLabel: row.device_label ?? null,
    updatedAt: row.updated_at ?? 0,
  };
}

/** Ligne D1 → objet série renvoyé à l'app. */
export function rowToShow(row) {
  return {
    key: row.key,
    title: row.title,
    tmdbId: row.tmdb_id ?? null,
    owner: row.owner,
    ownerLabel: row.owner_label ?? null,
    ownerAvatar: row.owner_avatar ?? null,
    poster: row.poster ?? null,
    thumb: row.thumb ?? null,
    baselinePending: row.baseline_pending === 1 || row.baseline_pending === true,
    known: parseKnown(row.known),
    lastCheck: row.last_check ?? 0,
    lastMessage: row.last_message ?? "",
    addedAt: row.added_at ?? 0,
    updatedAt: row.updated_at ?? 0,
  };
}
