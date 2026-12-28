import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { DatabaseSync } from "node:sqlite";
import worker from "../src/index.js";
import { createSession, sessionAccount } from "../src/session.js";
import { LIMITS, cleanUp, handleV2, quotas } from "../src/v2.js";

const QUOTAS = quotas({});
const SECRET = "x".repeat(40);
const sql = (name) => readFileSync(new URL(`../${name}`, import.meta.url), "utf8");

/** D1 imité par SQLite en mémoire, avec le vrai schéma. */
function database() {
  const db = new DatabaseSync(":memory:");
  db.exec(sql("schema.sql")); // ancien service ; les tables du nouveau se créent seules
  const prepare = (query, args = []) => ({
    bind: (...values) => prepare(query, values),
    first: async () => db.prepare(query).get(...args) ?? null,
    all: async () => ({ results: db.prepare(query).all(...args) }),
    run: async () => db.prepare(query).run(...args),
  });
  return { raw: db, prepare, batch: (list) => Promise.all(list.map((s) => s.run())) };
}

const reply = (content, finish_reason = "stop") => ({ choices: [{ message: { content }, finish_reason }] });

function environment(extra = {}) {
  const calls = { ai: 0 };
  return {
    calls,
    SESSION_SECRET: SECRET,
    DB: database(),
    AI: { run: async (_m, { messages }) => (calls.ai++, reply(`fr:${messages.at(-1).content}`)) },
    ...extra,
  };
}

const plex = async (_url, { headers }) =>
  headers["x-plex-token"] === "bon" ? Response.json({ id: 42 }) : new Response("", { status: 401 });

async function call(env, account, method, path, payload, now) {
  const headers = {};
  if (account) headers.authorization = `Bearer ${(await createSession(SECRET, account, now)).token}`;
  const response = await handleV2(
    new Request(`https://x/v2${path}`, { method, headers, body: payload === undefined ? undefined : JSON.stringify(payload) }),
    env, path, plex,
  );
  return { status: response.status, data: await response.json() };
}

test("la session vient du compte vérifié par Plex", async () => {
  const env = environment();
  const ok = await call(env, null, "POST", "/session", { plexToken: "bon", clientId: "tv-1", account: "plex:7" });
  assert.equal(ok.status, 200);
  assert.equal(ok.data.account, "plex:42");
  assert.equal(await sessionAccount(SECRET, ok.data.token), "plex:42");
  assert.equal((await call(env, null, "POST", "/session", { plexToken: "faux", clientId: "tv-1" })).status, 401);
  assert.equal((await call(env, null, "POST", "/session", { plexToken: "a\nb", clientId: "tv-1" })).status, 400);
});

test("un jeton falsifié, expiré ou signé autrement est refusé", async () => {
  const { token } = await createSession(SECRET, "plex:42");
  const [, signature] = token.split(".");
  const forged = btoa(JSON.stringify({ a: "plex:7", e: Date.now() + 1e9 })).replace(/=+$/, "");
  assert.equal(await sessionAccount(SECRET, `${forged}.${signature}`), null);
  assert.equal(await sessionAccount("y".repeat(40), token), null);
  assert.equal(await sessionAccount(SECRET, token, Date.now() + 31 * 86_400_000), null);
  assert.equal(await sessionAccount(SECRET, "nimporte"), null);
  assert.equal((await call(environment(), null, "GET", "/shows")).status, 401);
});

test("sans secret de signature, le service reste fermé", async () => {
  assert.equal((await call(environment({ SESSION_SECRET: "" }), "plex:42", "GET", "/shows")).status, 503);
});

test("chaque compte ne voit et ne touche que ses séries", async () => {
  const env = environment();
  await call(env, "plex:1", "PUT", "/shows/tmdb:9", { title: "Dark", tmdbId: 9 });
  // Même série, et un `account` glissé dans la demande : sans effet sur l'autre compte.
  await call(env, "plex:2", "PUT", "/shows/tmdb:9", { title: "Autre", account: "plex:1", claim: true });
  await call(env, "plex:2", "POST", "/shows/tmdb:9/state", { known: ["S01E01"], account: "plex:1" });
  await call(env, "plex:2", "DELETE", "/shows/tmdb:9");
  const mine = (await call(env, "plex:1", "GET", "/shows")).data.shows;
  assert.equal(mine.length, 1);
  assert.equal(mine[0].title, "Dark");
  assert.equal(mine[0].owner, "plex:1");
  assert.deepEqual(mine[0].known, []);
  assert.deepEqual((await call(env, "plex:2", "GET", "/shows")).data.shows, []);
  assert.equal((await call(env, "plex:2", "POST", "/shows/tmdb:9/state", {})).status, 404);
});

test("l'état fusionne les épisodes et ignore ce qui n'en est pas un", async () => {
  const env = environment();
  await call(env, "plex:1", "PUT", "/shows/title:the%20americans", { title: "The Americans" });
  await call(env, "plex:1", "POST", "/shows/title:the%20americans/state", { known: ["S01E02"], baselinePending: false });
  const { data } = await call(env, "plex:1", "POST", "/shows/title:the%20americans/state", { known: ["S01E01", "<x>", 5], message: "ok" });
  assert.deepEqual(data.show.known, ["S01E01", "S01E02"]);
  assert.equal(data.show.baselinePending, false);
  assert.equal(data.show.lastMessage, "ok");
});

test("le nombre de séries est plafonné, mais une série suivie reste modifiable", async () => {
  const env = environment();
  for (let i = 0; i < QUOTAS.shows; i++) await call(env, "plex:1", "PUT", `/shows/tmdb:${i}`, { title: `S${i}` });
  assert.equal((await call(env, "plex:1", "PUT", "/shows/tmdb:9999", { title: "Trop" })).status, 409);
  assert.equal((await call(env, "plex:1", "PUT", "/shows/tmdb:3", { title: "Renommée" })).data.show.title, "Renommée");
  assert.equal((await call(env, "plex:2", "PUT", "/shows/tmdb:9999", { title: "Autre compte" })).status, 200);
});

test("les demandes abîmées sont refusées", async () => {
  const env = environment();
  assert.equal((await call(env, "plex:1", "PUT", "/shows/autre:1", { title: "x" })).status, 400);
  assert.equal((await call(env, "plex:1", "PUT", "/shows/%E0%A4%A", { title: "x" })).status, 400);
  assert.equal((await call(env, "plex:1", "PUT", "/shows/tmdb:1", {})).status, 400);
  assert.equal((await call(env, "plex:1", "PUT", "/shows/tmdb:1", { title: "x".repeat(LIMITS.body) })).status, 413);
});

test("les freins répondent 429", async () => {
  const closed = { limit: async () => ({ success: false }) };
  assert.equal((await call(environment({ ACCOUNT_LIMIT: closed }), "plex:1", "GET", "/shows")).status, 429);
  assert.equal((await call(environment({ LOGIN_LIMIT: closed }), null, "POST", "/session", { plexToken: "bon", clientId: "a" })).status, 429);
});

test("la traduction s'arrête au plafond du compte, puis au plafond commun", async () => {
  const env = environment();
  const review = (i) => `${i} `.padEnd(1600, "a");
  const perAccount = Math.floor(QUOTAS.accountChars / 1600);
  const texts = Array.from({ length: perAccount + 5 }, (_, i) => review(i));
  const out = [];
  for (let i = 0; i < texts.length; i += 20) out.push(...(await call(env, "plex:1", "POST", "/translate", { texts: texts.slice(i, i + 20) })).data.translations);
  assert.equal(out.length, texts.length);
  assert.equal(out.filter((t, i) => t !== texts[i]).length, perAccount);
  // Un texte déjà traduit reste servi par le cache, sans rien consommer.
  const before = env.calls.ai;
  assert.notEqual((await call(env, "plex:1", "POST", "/translate", { texts: [texts[0]] })).data.translations[0], texts[0]);
  assert.equal(env.calls.ai, before);
  // Plafond commun atteint : un autre compte reçoit l'original.
  env.DB.raw.exec(`UPDATE usage SET chars = ${QUOTAS.totalChars} WHERE scope = '*'`);
  assert.deepEqual((await call(env, "plex:2", "POST", "/translate", { texts: ["hello"] })).data.translations, ["hello"]);
  assert.equal(env.calls.ai, before);
});

test("l'appareil pilote est propre à chaque compte", async () => {
  const env = environment();
  await call(env, "plex:1", "PUT", "/downloader", { deviceId: "tv", deviceLabel: "Freebox" });
  await call(env, "plex:2", "DELETE", "/downloader", { deviceId: "tv", account: "plex:1" });
  assert.equal((await call(env, "plex:1", "GET", "/downloader")).data.downloader.deviceId, "tv");
  assert.equal((await call(env, "plex:2", "GET", "/downloader")).data.downloader, null);
});

test("un compte peut tout effacer, sans toucher aux autres", async () => {
  const env = environment();
  for (const a of ["plex:1", "plex:2"]) await call(env, a, "PUT", "/shows/tmdb:1", { title: "x" });
  await call(env, "plex:1", "DELETE", "/account");
  assert.equal((await call(env, "plex:1", "GET", "/shows")).data.shows.length, 0);
  assert.equal((await call(env, "plex:2", "GET", "/shows")).data.shows.length, 1);
});

test("la reprise garde les séries et les épisodes de l'ancien service", async () => {
  const env = environment();
  env.DB.raw.exec(`INSERT INTO tracked_shows (key, title, owner, known, baseline_pending) VALUES ('tmdb:1', 'A', 'plex:1', '["S01E01"]', 0)`);
  await call(env, "plex:1", "GET", "/shows");
  env.DB.raw.exec(sql("migration-v2.sql"));
  const { shows } = (await call(env, "plex:1", "GET", "/shows")).data;
  assert.deepEqual(shows[0].known, ["S01E01"]);
  assert.equal(shows[0].baselinePending, false);
});

test("le ménage efface les compteurs des jours passés", async () => {
  const env = environment();
  await cleanUp(env);
  env.DB.raw.exec("INSERT INTO usage VALUES ('2020-01-01', '*', 5), ('2999-01-01', '*', 6)");
  await cleanUp(env);
  assert.equal(env.DB.raw.prepare("SELECT COUNT(*) n FROM usage").get().n, 1);
});

test("l'ancien service se ferme quand son secret est retiré", async () => {
  const env = environment();
  const old = (secret) => worker.fetch(new Request("https://x/shows", { headers: { authorization: "Bearer s" } }), { ...env, HOMING_TRACKING_SECRET: secret });
  assert.equal((await old("s")).status, 200);
  assert.equal((await old(undefined)).status, 401);
  assert.equal((await worker.fetch(new Request("https://x/v2/shows"), env)).status, 401);
});

/** Appel complet avec un jeton obtenu par /session, comme le fait l'app. */
async function login(env, id) {
  const fetcher = async () => Response.json({ id });
  const r = await handleV2(new Request("https://x/", { method: "POST", body: JSON.stringify({ plexToken: "t", clientId: "c" }) }), env, "/session", fetcher);
  return { status: r.status, token: (await r.json()).token };
}

test("un service personnel appartient au premier compte, sans clé à fournir", async () => {
  const env = environment({ SESSION_SECRET: undefined, ACCESS: "first", MAX_SHOWS: "1" });
  const first = await login(env, 42);
  assert.equal(first.status, 200);
  assert.equal((await login(env, 7)).status, 403);
  assert.equal((await login(env, 42)).status, 200);
  const put = (n) => handleV2(new Request("https://x/", { method: "PUT", headers: { authorization: `Bearer ${first.token}` }, body: '{"title":"a"}' }), env, `/shows/tmdb:${n}`);
  assert.equal((await put(1)).status, 200);
  assert.equal((await put(2)).status, 409);
  assert.match(await (await worker.fetch(new Request("https://moi.test/"), env)).text(), /https:\/\/moi\.test/);
  assert.equal((await worker.fetch(new Request("https://x/"), environment())).status, 401);
});

test("l'adresse du service personnel suit le compte, pas les autres", async () => {
  const env = environment();
  await call(env, "plex:1", "PUT", "/service", { url: "https://moi.workers.dev" });
  assert.equal((await call(env, "plex:1", "GET", "/service")).data.url, "https://moi.workers.dev");
  assert.equal((await call(env, "plex:2", "GET", "/service")).data.url, null);
  assert.equal((await call(env, "plex:1", "PUT", "/service", { url: "http://moi.test" })).status, 400);
  await call(env, "plex:1", "PUT", "/service", { url: "" });
  assert.equal((await call(env, "plex:1", "GET", "/service")).data.url, null);
  assert.deepEqual(quotas({ MAX_SHOWS: "abc" }), QUOTAS);
});

test("une traduction en échec rend l'original sans le garder en cache", async () => {
  const env = environment();
  const ai = env.AI;
  env.AI = { run: async () => { throw new Error("quota"); } };
  const translate = async () => (await call(env, "plex:1", "POST", "/translate", { texts: ["hello"] })).data.translations;
  assert.deepEqual(await translate(), ["hello"]);
  env.AI = { run: async () => reply("fr:hel", "length") };
  assert.deepEqual(await translate(), ["hello"]);
  env.AI = ai;
  assert.deepEqual(await translate(), ["fr:hello"]);
});

test("un film se suit comme une série, et compte dans le même plafond", async () => {
  const env = environment({ MAX_SHOWS: "2" });
  assert.equal((await call(env, "plex:1", "PUT", "/shows/movie%3A7", { title: "Film", tmdbId: 7 })).status, 200);
  assert.equal((await call(env, "plex:1", "PUT", "/shows/tmdb%3A7", { title: "Série", tmdbId: 7 })).status, 200);
  assert.equal((await call(env, "plex:1", "PUT", "/shows/movie%3A8", { title: "Autre" })).status, 409);
  const { data } = await call(env, "plex:1", "POST", "/shows/movie%3A7/state", { known: ["S00E01"], message: "En téléchargement" });
  assert.deepEqual(data.show.known, ["S00E01"]);
  assert.equal((await call(env, "plex:1", "DELETE", "/shows/movie%3A7")).status, 200);
  assert.equal((await call(env, "plex:1", "PUT", "/shows/film%3A9", { title: "Film" })).status, 400);
});

test("les préférences sont communes aux télés d'un compte, et invisibles des autres", async () => {
  const env = environment();
  assert.deepEqual((await call(env, "plex:1", "GET", "/preferences")).data, { value: {}, rev: 0 });
  assert.equal((await call(env, "plex:1", "PUT", "/preferences", { value: { themes: [16] }, rev: 0 })).data.rev, 1);
  assert.deepEqual((await call(env, "plex:1", "GET", "/preferences")).data, { value: { themes: [16] }, rev: 1 });
  assert.deepEqual((await call(env, "plex:2", "GET", "/preferences")).data, { value: {}, rev: 0 });
  assert.equal((await call(env, null, "GET", "/preferences")).status, 401);
});

test("une télé en retard n'écrase pas les préférences d'une autre", async () => {
  const env = environment();
  await call(env, "plex:1", "PUT", "/preferences", { value: { a: 1 }, rev: 0 });
  assert.equal((await call(env, "plex:1", "PUT", "/preferences", { value: { a: 2 }, rev: 0 })).status, 409);
  assert.equal((await call(env, "plex:1", "PUT", "/preferences", { value: { a: 3 }, rev: 1 })).data.rev, 2);
  assert.equal((await call(env, "plex:1", "PUT", "/preferences", { value: { a: 4 }, rev: 1 })).status, 409);
  assert.deepEqual((await call(env, "plex:1", "GET", "/preferences")).data, { value: { a: 3 }, rev: 2 });
});

test("les préférences sont bornées, et effacées avec le compte", async () => {
  const env = environment();
  for (const bad of [{ value: [], rev: 0 }, { value: {}, rev: -1 }, { value: {} }, { rev: 0 }]) {
    assert.equal((await call(env, "plex:1", "PUT", "/preferences", bad)).status, 400);
  }
  assert.equal((await call(env, "plex:1", "PUT", "/preferences", { value: { a: "x".repeat(LIMITS.preferences) }, rev: 0 })).status, 413);
  await call(env, "plex:1", "PUT", "/preferences", { value: { a: 1 }, rev: 0 });
  await call(env, "plex:1", "DELETE", "/account");
  assert.equal((await call(env, "plex:1", "GET", "/preferences")).data.rev, 0);
});
