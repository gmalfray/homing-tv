import { test } from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { createSession } from "../src/session.js";
import { SHARING } from "../src/sharing.js";
import { cleanUp, handleV2 } from "../src/v2.js";

const SECRET = "x".repeat(40);
const SERVER = "a1b2c3d4e5f6";
const DELUGE = "deluge-commun";

function environment() {
  const db = new DatabaseSync(":memory:");
  const prepare = (query, args = []) => ({
    bind: (...values) => prepare(query, values),
    first: async () => db.prepare(query).get(...args) ?? null,
    all: async () => ({ results: db.prepare(query).all(...args) }),
    run: async () => db.prepare(query).run(...args),
  });
  return { raw: db, SESSION_SECRET: SECRET, DB: { prepare, batch: (list) => Promise.all(list.map((s) => s.run())) } };
}

const box = (id, more) => ({ clientIdentifier: id, provides: "server", ...more });

/** plex.tv imité : le jeton est « t<numéro du compte> ». Le serveur est à 1, partagé avec 2 et 3. */
const plex = (access = {
  1: [box(SERVER, { owned: true })],
  2: [box(SERVER, { owned: false, ownerId: 1 })],
  3: [box(SERVER, { owned: false, ownerId: 1 })],
  9: [box("autre-serveur", { owned: true })],
}) => async (url, { headers }) => {
  const id = Number(headers["x-plex-token"].slice(1));
  if (url.endsWith("/user")) return Response.json({ id, title: ["", "Alice", "Bruno", "Chloé"][id] ?? `Compte ${id}`, thumb: "https://plex.tv/a.png" });
  return Response.json(access[id] ?? []);
};

async function call(env, id, method, path, payload, fetcher = plex()) {
  const { token } = await createSession(SECRET, `plex:${id}`);
  const request = new Request(`https://x/v2${path}`, {
    method, headers: { authorization: `Bearer ${token}` }, body: payload === undefined ? undefined : JSON.stringify(payload),
  });
  const response = await handleV2(request, env, path, fetcher);
  return { status: response.status, data: await response.json() };
}

const join = (env, id, server = SERVER, fetcher) =>
  call(env, id, "POST", `/shared/${server}/join`, { plexToken: `t${id}`, clientId: "c" }, fetcher);
const publish = (env, id, titles, more = {}) =>
  call(env, id, "PUT", `/shared/${SERVER}`, { titles, pilot: true, target: DELUGE, ...more });
const see = async (env, id) => (await call(env, id, "GET", `/shared/${SERVER}`)).data;
const taken = async (env, id, key) => (await call(env, id, "GET", `/shared/${SERVER}/titles/${encodeURIComponent(key)}`)).data;
const dark = (addedAt = 100) => ({ key: "tmdb:9", title: "Dark", poster: "/dark.jpg", addedAt });

async function household() {
  const env = environment();
  for (const id of [1, 2, 3]) assert.equal((await join(env, id)).status, 200);
  return env;
}

test("les comptes du même serveur voient les listes partagées", async () => {
  const env = await household();
  await publish(env, 2, [dark()]);
  assert.deepEqual((await see(env, 1)).others, [{ name: "Bruno", avatar: "https://plex.tv/a.png", active: true, titles: [dark()] }]);
  assert.deepEqual((await see(env, 2)).others, []);
  assert.deepEqual(await taken(env, 1, "tmdb:9"), { taken: true, by: "Bruno" });
  assert.deepEqual(await taken(env, 1, "movie:9"), { taken: false, by: null });
  assert.deepEqual(await taken(env, 2, "tmdb:9"), { taken: false, by: null });
});

test("un compte d'un autre serveur ne voit rien et ne peut pas entrer", async () => {
  const env = await household();
  await publish(env, 2, [dark()]);
  assert.equal((await join(env, 9)).status, 403);
  assert.equal((await call(env, 9, "GET", `/shared/${SERVER}`)).status, 403);
  assert.equal((await call(env, 9, "GET", `/shared/${SERVER}/titles/tmdb%3A9`)).status, 403);
  assert.equal((await call(env, 9, "PUT", `/shared/${SERVER}`, { titles: [] })).status, 403);
  // Le jeton Plex d'un autre compte ne sert à rien.
  assert.equal((await call(env, 9, "POST", `/shared/${SERVER}/join`, { plexToken: "t1", clientId: "c" })).status, 401);
});

test("se déclarer propriétaire d'un serveur du même identifiant ne fait pas entrer dans le groupe", async () => {
  const env = await household();
  await publish(env, 2, [dark()]);
  const forged = plex({ 9: [box(SERVER, { owned: true })] });
  assert.equal((await join(env, 9, SERVER, forged)).status, 200);
  assert.deepEqual((await see(env, 9)).others, []);
  assert.equal((await taken(env, 9, "tmdb:9")).taken, false);
  // Propriétaire inconnu : refusé.
  assert.equal((await join(env, 9, SERVER, plex({ 9: [box(SERVER, { owned: false })] }))).status, 403);
});

test("une liste privée dit seulement que le titre est pris, sans nom", async () => {
  const env = await household();
  await publish(env, 2, [dark(), { key: "movie:7", title: "Secret", addedAt: 5 }]);
  assert.equal((await call(env, 2, "PUT", "/sharing", { hidden: true })).status, 200);
  await publish(env, 1, [dark(200)]);
  const seen = await see(env, 1);
  assert.deepEqual(seen, { hidden: false, others: [], handled: { "tmdb:9": null } });
  assert.ok(!JSON.stringify(seen).includes("Bruno"));
  assert.deepEqual(await taken(env, 1, "movie:7"), { taken: true, by: null });
  assert.equal((await see(env, 2)).hidden, true);
  await call(env, 2, "PUT", "/sharing", { hidden: false });
  assert.equal((await taken(env, 1, "movie:7")).by, "Bruno");
  assert.equal((await call(env, 2, "PUT", "/sharing", {})).status, 400);
});

test("un titre présent dans deux listes revient au premier, puis au suivant quand il est retiré", async () => {
  const env = await household();
  await publish(env, 1, [dark(200)]);
  await publish(env, 2, [dark(100)]);
  assert.deepEqual((await see(env, 1)).handled, { "tmdb:9": "Bruno" });
  assert.deepEqual((await see(env, 2)).handled, {});
  await publish(env, 2, [], { pilot: false });
  assert.deepEqual((await see(env, 1)).handled, {});
  assert.equal((await taken(env, 3, "tmdb:9")).by, "Alice");
});

test("à date égale, un seul des deux s'en charge", async () => {
  const env = await household();
  for (const id of [1, 2]) await publish(env, id, [dark(100)]);
  assert.deepEqual([(await see(env, 1)).handled, (await see(env, 2)).handled], [{}, { "tmdb:9": "Alice" }]);
});

test("un appareil muet ou un autre Deluge ne bloque pas le titre", async () => {
  const env = await household();
  await publish(env, 1, []);
  await publish(env, 2, [dark()], { target: "autre-deluge" });
  assert.equal((await taken(env, 1, "tmdb:9")).taken, false);
  await publish(env, 2, [dark()]);
  assert.equal((await taken(env, 1, "tmdb:9")).taken, true);
  env.raw.prepare("UPDATE members SET active_at = ? WHERE account = 'plex:2'").run(Date.now() - SHARING.active - 1);
  assert.equal((await taken(env, 1, "tmdb:9")).taken, false);
  // Sa liste reste visible.
  assert.deepEqual((await see(env, 1)).others.map((o) => o.active), [false]);
});

test("un appareil qui ne télécharge pas ne publie pas à la place du pilote", async () => {
  const env = await household();
  await publish(env, 2, [dark()], { pilot: false });
  assert.deepEqual((await see(env, 1)).others, []);
});

test("le pilote passé sur un autre serveur quitte la liste du premier", async () => {
  const env = await household();
  await publish(env, 2, [dark()]);
  const both = plex({ 2: [box(SERVER, { owned: false, ownerId: 1 }), box("second-serveur", { owned: true })] });
  await join(env, 2, "second-serveur", both);
  await call(env, 2, "PUT", "/shared/second-serveur", { titles: [dark()], pilot: true, target: DELUGE });
  assert.deepEqual((await see(env, 1)).others, []);
});

test("l'accès est revérifié chaque jour, et perdu s'il a été retiré sur Plex", async () => {
  const env = await household();
  await publish(env, 2, [dark()]);
  env.raw.prepare("UPDATE members SET verified_at = ? WHERE account = 'plex:2'").run(Date.now() - SHARING.verified - 1);
  assert.equal((await call(env, 2, "GET", `/shared/${SERVER}`)).status, 403);
  assert.equal((await join(env, 2, SERVER, plex({}))).status, 403);
  assert.deepEqual((await see(env, 1)).others, []);
});

test("les données abîmées sont écartées", async () => {
  const env = await household();
  await publish(env, 2, [null, { key: "x", title: "y" }, { key: "tmdb:1" }, { key: "tmdb:2", title: "Bon", poster: "@evil.test/a.jpg", addedAt: 9e15 }]);
  const [{ titles }] = (await see(env, 1)).others;
  assert.equal(titles.length, 1);
  assert.equal(titles[0].poster, null);
  assert.ok(titles[0].addedAt <= Date.now());
  assert.equal((await publish(env, 2, "x")).status, 400);
  assert.equal((await call(env, 2, "GET", "/shared/a%20b")).status, 400);
});

test("effacer son compte retire sa liste, et le ménage oublie les absents", async () => {
  const env = await household();
  for (const id of [2, 3]) await publish(env, id, [dark()]);
  await call(env, 2, "DELETE", "/account");
  assert.deepEqual((await see(env, 1)).others.map((o) => o.name), ["Chloé"]);
  await cleanUp(env, new Date(Date.now() + SHARING.gone + 1000));
  assert.equal(env.raw.prepare("SELECT COUNT(*) n FROM members").get().n, 0);
});

test("Plex en panne n'est pas pris pour un refus", async () => {
  const env = await household();
  await publish(env, 2, [dark()]);
  assert.equal((await join(env, 2, SERVER, async () => new Response("", { status: 500 }))).status, 502);
  assert.equal((await see(env, 1)).others.length, 1);
});
