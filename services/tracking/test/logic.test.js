import { test } from "node:test";
import assert from "node:assert/strict";
import { authorized, canMutate, mergeKnown, parseKnown, rowToDownloader, rowToShow } from "../src/logic.js";

const req = (auth) => new Request("https://x/", { headers: auth ? { authorization: auth } : {} });

test("authorized n'accepte que le bon secret en Bearer", () => {
  assert.equal(authorized(req("Bearer s3cret"), "s3cret"), true);
  assert.equal(authorized(req("Bearer autre"), "s3cret"), false);
  assert.equal(authorized(req("s3cret"), "s3cret"), false); // sans préfixe Bearer
  assert.equal(authorized(req(null), "s3cret"), false);
  assert.equal(authorized(req("Bearer s3cret"), ""), false); // secret non configuré
});

test("canMutate n'autorise que le propriétaire", () => {
  assert.equal(canMutate("plex:42", "plex:42"), true);
  assert.equal(canMutate("plex:42", "plex:99"), false);
  assert.equal(canMutate("plex:42", ""), false);
  assert.equal(canMutate("plex:42", null), false);
});

test("mergeKnown fait l'union triée sans doublon ni valeur vide", () => {
  assert.deepEqual(mergeKnown(["S01E02", "S01E01"], ["S01E02", "S01E03", ""]), ["S01E01", "S01E02", "S01E03"]);
  assert.deepEqual(mergeKnown(null, ["S02E01"]), ["S02E01"]);
  assert.deepEqual(mergeKnown([], []), []);
});

test("parseKnown tolère les données abîmées", () => {
  assert.deepEqual(parseKnown('["S01E01","S01E02"]'), ["S01E01", "S01E02"]);
  assert.deepEqual(parseKnown(null), []);
  assert.deepEqual(parseKnown("pas du json"), []);
  assert.deepEqual(parseKnown('["S01E01", 5, null]'), ["S01E01"]); // filtre les non-chaînes
});

test("rowToShow transpose une ligne D1 en objet d'API", () => {
  const show = rowToShow({
    key: "tmdb:1399",
    title: "Le Trône de Fer",
    tmdb_id: 1399,
    owner: "plex:42",
    owner_label: "Alice",
    owner_avatar: "https://plex/av.png",
    poster: "/p.jpg",
    thumb: null,
    baseline_pending: 0,
    known: '["S01E01"]',
    last_check: 1700,
    last_message: "à jour",
    added_at: 1600,
    updated_at: 1700,
  });
  assert.deepEqual(show, {
    key: "tmdb:1399",
    title: "Le Trône de Fer",
    tmdbId: 1399,
    owner: "plex:42",
    ownerLabel: "Alice",
    ownerAvatar: "https://plex/av.png",
    poster: "/p.jpg",
    thumb: null,
    baselinePending: false,
    known: ["S01E01"],
    lastCheck: 1700,
    lastMessage: "à jour",
    addedAt: 1600,
    updatedAt: 1700,
  });
});

test("rowToDownloader mappe la ligne ou renvoie null", () => {
  assert.equal(rowToDownloader(null), null);
  assert.equal(rowToDownloader(undefined), null);
  assert.deepEqual(
    rowToDownloader({ account: "plex:42", device_id: "dev-1", device_label: "Pixel", updated_at: 7 }),
    { account: "plex:42", deviceId: "dev-1", deviceLabel: "Pixel", updatedAt: 7 },
  );
  assert.deepEqual(
    rowToDownloader({ account: "plex:42", device_id: "dev-1" }),
    { account: "plex:42", deviceId: "dev-1", deviceLabel: null, updatedAt: 0 },
  );
})
