// Scénario de la mission, joué par de vrais comptes sur un vrai Supabase : vendeur A, acheteur B.
import { test } from "node:test";
import assert from "node:assert/strict";
import { Person, visitor, admin, sql, uuid, sleep, WEBP, URL_, KEY } from "./kit.mjs";

const two = (...n) => Promise.all(n.map((x) => new Person(x).signUp()));
const code = async (p, c) => { const r = await p; assert.equal(r.code, c, JSON.stringify(r.json)); return r; };
const setting = (k, v) => sql(`update app.settings set value = '${v}' where key = '${k}'`);
const find = async (who, words, more = {}) => (await who.ok("search_listings", { terms: words.map((w) => [w]), ...more })).items.map((x) => x.listing.id);

test("A publie, B trouve, 400 DT, contre-offre 450 DT, accord : même état des deux côtés, sans aucun paiement", async () => {
  const [a, b] = await two("Vendeur A", "Acheteur B"); const l = await a.sell({ media: [await a.photo()] });
  assert.ok((await find(b, ["moteur"], { seller: a.id })).includes(l.id)); assert.ok((await find(b, ["moteurr"], { seller: a.id })).includes(l.id), "faute de frappe");
  const o = await b.ok("make_offer", { id: uuid(), listingId: l.id, quantity: 1, unitMillimes: 400000, conditions: "Je viens le chercher" });
  assert.equal((await a.ok("my_offers"))[0].offers[0].unitMillimes, 400000); await code(b.rpc("answer_offer", { id: o.id, action: "ACCEPT", confirmed: true }), "not_your_turn");
  await a.ok("answer_offer", { id: o.id, action: "COUNTER", quantity: 1, unitMillimes: 450000, seenOffers: 1 });
  await code(b.rpc("answer_offer", { id: o.id, action: "ACCEPT", confirmed: true, seenOffers: 1 }), "offer_changed"); await code(b.rpc("answer_offer", { id: o.id, action: "ACCEPT", seenOffers: 2 }), "needs_confirmation");
  await b.ok("answer_offer", { id: o.id, action: "ACCEPT", confirmed: true, seenOffers: 2 });
  // « Redémarrage » : nouvelle connexion, mêmes données.
  for (const p of [a, b]) p.take(await p.signIn());
  const [sa, sb] = [(await a.ok("my_offers"))[0], (await b.ok("my_offers"))[0]]; assert.deepEqual([sa.status, sa.offers, sa.iAm], ["ACCEPTED", sb.offers, "SELLER"]); assert.equal(sb.status, "ACCEPTED"); assert.equal(sb.offers[1].unitMillimes, 450000); assert.equal(sb.orderId, null);
  assert.equal(sql("select count(*) from information_schema.columns where table_schema = 'public' and column_name ~* 'paid|payment|card'"), "0");
});

test("deux réponses au même moment : une seule passe", async () => {
  const [a, b] = await two("A", "B"); const l = await a.sell(); const o = await b.ok("make_offer", { id: uuid(), listingId: l.id, quantity: 1, unitMillimes: 400000 });
  const r = await Promise.all([a.rpc("answer_offer", { id: o.id, action: "ACCEPT", confirmed: true, seenOffers: 1 }), a.rpc("answer_offer", { id: o.id, action: "COUNTER", quantity: 1, unitMillimes: 450000, seenOffers: 1 }), a.rpc("answer_offer", { id: o.id, action: "REFUSE", seenOffers: 1 })]);
  assert.equal(r.filter((x) => x.status === 200).length, 1); assert.equal(sql(`select count(*) from public.offer_history where offer_id = '${o.id}'`), "2");
});

test("deux modifications concurrentes d'une annonce : le conflit est signalé, rien n'est écrasé", async () => {
  const [a] = await two("A"); const l = await a.sell(); const v = l.version;
  await a.ok("publish_listing", { ...l, version: v + 10, baseVersion: v, title: "Version du premier téléphone" });
  assert.equal((await code(a.rpc("publish_listing", { ...l, version: v + 20, baseVersion: v, title: "Version du second téléphone" }), "conflict")).details, String(v + 10));
  assert.equal((await a.ok("my_listings"))[0].listing.title, "Version du premier téléphone");
  const same = { ...l, version: v + 30, baseVersion: v + 10, title: "Choix final" }; const [x, y] = await Promise.all([a.rpc("publish_listing", same), a.rpc("publish_listing", same)]);
  assert.deepEqual([x.status, y.status], [200, 200], "réponse perdue puis renvoi"); assert.equal((await a.ok("my_listings")).length, 1);
});

test("coupure : les renvois ne créent ni double offre, ni double message, ni double commande", async () => {
  const [a, b] = await two("A", "B"); const l = await a.sell(); const id = uuid(), body = { id, listingId: l.id, quantity: 2, unitMillimes: 450000 };
  await b.ok("make_offer", body); await b.ok("make_offer", body); await code(b.rpc("make_offer", { ...body, id: uuid() }), "already_negotiating");
  const c = await b.ok("open_conversation", { listingId: l.id }); const m = { id: uuid(), conversationId: c.id, body: "سلام، متوفر؟" }; await b.ok("send_message", m); await b.ok("send_message", m); assert.equal((await a.ok("conversation_messages", { id: c.id })).length, 1);
  await a.ok("answer_offer", { id, action: "ACCEPT", confirmed: true }); const o = await b.ok("place_order", { offerId: id }); assert.equal((await b.ok("place_order", { offerId: id })).id, o.id);
  await a.ok("act_order", { id: o.id, action: "CONFIRM" }); assert.equal((await a.ok("my_listings"))[0].listing.quantity, 8); await code(b.rpc("review_order", { id: o.id, rating: 5 }), "not_received");
  await b.ok("act_order", { id: o.id, action: "RECEIVE" }); await b.ok("review_order", { id: o.id, rating: 5, comment: "Sérieux" }); await code(b.rpc("review_order", { id: o.id, rating: 1 }), "already_reviewed"); assert.equal((await visitor.ok("public_user", { id: a.id })).rating, 5);
});

test("temps réel : B reçoit le signal de A, et seulement le sien", async () => {
  const [a, b, c] = await two("A", "B", "C"); const l = await a.sell(); const o = await b.ok("make_offer", { id: uuid(), listingId: l.id, quantity: 1, unitMillimes: 400000 });
  const listen = (p, uid) => new Promise((done) => {
    const ws = new WebSocket(`${URL_.replace("http", "ws")}/realtime/v1/websocket?apikey=${KEY}&vsn=1.0.0`); const got = []; let ref = 1;
    ws.onopen = () => ws.send(JSON.stringify({ topic: "realtime:n", event: "phx_join", ref: String(ref++), payload: { config: { postgres_changes: [{ event: "INSERT", schema: "public", table: "notifications", filter: `user_id=eq.${uid}` }] }, access_token: p.token } }));
    ws.onmessage = (e) => { const m = JSON.parse(e.data); if (m.event === "postgres_changes") got.push(m.payload.data.record); if (m.event === "system" && m.payload.status === "ok") done({ got, close: () => ws.close() }); };
  });
  const [mine, spy] = await Promise.all([listen(b, b.id), listen(c, b.id)]);
  await a.ok("answer_offer", { id: o.id, action: "COUNTER", quantity: 1, unitMillimes: 450000 });
  for (let i = 0; i < 50 && !mine.got.length; i++) await sleep(200); await sleep(500); mine.close(); spy.close();
  assert.equal(mine.got[0]?.type, "NEGOTIATION"); assert.equal(spy.got.length, 0); assert.equal((await b.ok("events", { since: 0 })).events.length, 1);
});

test("compte suspendu : plus d'action, plus de session, annonces masquées, puis retour possible", async () => {
  const [a, b] = await two("A", "B"); const boss = await admin(); const l = await a.sell(); await code(boss.rpc("admin_suspend", { id: a.id, suspended: true }), "reason_required"); await boss.ok("admin_suspend", { id: a.id, suspended: true, reason: "Arnaque signalée" });
  await code(a.rpc("publish_listing", a.listing()), "blocked"); await code(a.rpc("me"), "blocked"); assert.notEqual((await a.renew()).status, 200); assert.equal((await a.signIn()).code, "user_banned"); assert.deepEqual((await a.table(`profiles?id=eq.${a.id}`, "PATCH", { about: "x" })).json, []);
  assert.notEqual((await a.upload("photos", `${a.id}/${uuid()}/hd.webp`)).status, 200); assert.deepEqual(await find(b, ["moteur"], { seller: a.id }), []); await code(b.rpc("make_offer", { id: uuid(), listingId: l.id, quantity: 1, unitMillimes: 1000 }), "not_found");
  await boss.ok("admin_suspend", { id: a.id, suspended: false }); a.take(await a.signIn()); assert.equal((await a.rpc("me")).status, 200);
  assert.ok((await boss.ok("admin_audit")).some((x) => x.action === "SUSPEND" && x.target === a.id));
});

test("photos : seulement WebP, taille limitée, dans son dossier, sans remplacement ; effacées avec l'annonce", async () => {
  const [a, b] = await two("A", "B"); const path = await a.photo(), id = path.split("/")[1];
  assert.equal((await fetch(`${URL_}/storage/v1/object/public/photos/${path}/hd.webp`)).status, 200);
  assert.notEqual((await a.upload("photos", `${a.id}/${uuid()}/hd.webp`, WEBP, "text/html")).status, 200); assert.notEqual((await a.upload("photos", `${a.id}/${uuid()}/hd.webp`, new Uint8Array(700 * 1024))).status, 200);
  assert.notEqual((await b.upload("photos", `${a.id}/${uuid()}/hd.webp`)).status, 200); assert.notEqual((await a.upload("photos", `${a.id}/x.webp`)).status, 200); assert.notEqual((await a.upload("photos", `${path}/hd.webp`, WEBP, "image/webp", { "x-upsert": "true" })).status, 200); assert.notEqual((await visitor.upload("photos", `${a.id}/${uuid()}/hd.webp`)).status, 200);
  await code(b.rpc("publish_listing", b.listing({ media: [path] })), "invalid_listing"); await code(a.rpc("publish_listing", a.listing({ media: Array.from({ length: 7 }, uuid) })), "too_many_photos");
  await b.remove("photos", [`${path}/hd.webp`]); assert.equal((await fetch(`${URL_}/storage/v1/object/public/photos/${path}/t.webp`)).status, 200);
  const l = await a.sell({ media: [path] }); const files = await a.ok("delete_listing", { id: l.id }); assert.equal(files.length, 2); await a.remove("photos", files.map((f) => f.name));
  assert.equal(sql(`select count(*) from storage.objects where name like '%${id}%'`), "0"); await code(a.rpc("publish_listing", { ...l, version: Date.now() }), "removed"); assert.deepEqual(await a.ok("delete_listing", { id: l.id }), []);
});

test("photo d'une conversation : lisible par les deux personnes, par personne d'autre", async () => {
  const [a, b, c] = await two("A", "B", "C"); const l = await a.sell(); const v = await b.ok("open_conversation", { listingId: l.id }); const f = await b.photo("chat"); assert.notEqual((await a.read("chat", `${f}/hd.webp`)).status, 200);
  await b.ok("send_message", { id: uuid(), conversationId: v.id, mediaId: f }); assert.equal((await a.read("chat", `${f}/hd.webp`)).status, 200); assert.notEqual((await c.read("chat", `${f}/hd.webp`)).status, 200); assert.notEqual((await fetch(`${URL_}/storage/v1/object/public/chat/${f}/hd.webp`)).status, 200);
});

test("photos abandonnées : retrouvées par leur auteur et par l'administration, pas celles qui servent", async () => {
  const [a] = await two("A"); const lost = await a.photo(), used = await a.photo(); await a.sell({ media: [used] }); assert.deepEqual(await a.ok("my_orphans"), []); sql(`update storage.objects set created_at = now() - interval '2 hours' where owner_id = '${a.id}'`);
  assert.deepEqual((await a.ok("my_orphans")).map((x) => x.name).sort(), [`${lost}/hd.webp`, `${lost}/t.webp`]); const boss = await admin(); assert.ok((await boss.ok("admin_orphans")).some((x) => x.name.startsWith(lost)));
  await boss.remove("photos", [`${lost}/hd.webp`, `${lost}/t.webp`]); assert.deepEqual(await a.ok("my_orphans"), []);
});

test("numéro privé par défaut, donné seulement avec l'accord du vendeur et à une personne connectée", async () => {
  const [a, b] = await two("A", "B"); const l = await a.sell({ phone: "20 111 222" }); await code(b.rpc("listing_contact", { id: l.id }), "phone_private");
  assert.ok(!JSON.stringify([await b.ok("get_listing", { id: l.id }), await b.ok("search_listings", { seller: a.id }), await b.ok("public_user", { id: a.id })]).includes("20111222"));
  const m = await a.sell({ title: "Pompe avec numéro affiché", phone: "20 111 222", showPhone: true }); assert.equal((await b.ok("listing_contact", { id: m.id })).phone, "+21620111222"); assert.equal((await visitor.rpc("listing_contact", { id: m.id })).status, 401);
  await b.table("blocks", "POST", { user_id: b.id, blocked_id: a.id }); await code(b.rpc("listing_contact", { id: m.id }), "blocked_user"); await code(a.rpc("make_offer", { id: uuid(), listingId: (await b.sell()).id, quantity: 1, unitMillimes: 1 }), "blocked_user");
});

test("limites : annonces, messages, place de stockage pleine, alertes de quota", async () => {
  const [a, b] = await two("A", "B"); const boss = await admin();
  try {
    setting("max_listings", 1); const l = await a.sell(); await code(a.rpc("publish_listing", a.listing({ title: "Deuxième annonce" })), "too_many_listings"); setting("max_listings", 50);
    const c = await b.ok("open_conversation", { listingId: l.id }); const r = await Promise.all(Array.from({ length: 45 }, (_, i) => b.rpc("send_message", { id: uuid(), conversationId: c.id, body: "n" + i }))); assert.ok(r.some((x) => x.code === "too_many_requests" && x.status === 429)); assert.ok(r.filter((x) => x.status === 200).length <= 80);
    await a.photo(); setting("quota_storage_mb", 0); assert.notEqual((await a.upload("photos", `${a.id}/${uuid()}/hd.webp`)).status, 200);
    sql("delete from app.quota_alerts"); setting("quota_mau", 1); sql("select app.watch_quotas()"); assert.ok((await boss.ok("events", { since: 0 })).events.some((e) => e.ref === "quota:mau")); const n = (await boss.ok("events", { since: 0 })).events.length; sql("select app.watch_quotas()"); assert.equal((await boss.ok("events", { since: 0 })).events.length, n);
  } finally { setting("max_listings", 50); setting("quota_storage_mb", 1024); setting("quota_mau", 50000); }
});

test("effacer son compte : tout part, l'autre garde sa commande sans nom ni adresse", async () => {
  const [a, b] = await two("Vendeur A", "Acheteur B"); const l = await a.sell({ media: [await a.photo()] }); const o = await b.ok("make_offer", { id: uuid(), listingId: l.id, quantity: 1, unitMillimes: 400000, conditions: "Tel 20 999 888" }); await a.ok("answer_offer", { id: o.id, action: "ACCEPT", confirmed: true });
  const k = await b.ok("place_order", { offerId: o.id, delivery: true, address: "12 rue secrète" }); await code(b.rpc("delete_me"), "open_orders"); await a.ok("act_order", { id: k.id, action: "CONFIRM" }); await b.ok("act_order", { id: k.id, action: "RECEIVE" });
  assert.ok((await b.ok("export_me")).orders.length === 1); await b.ok("delete_me"); assert.equal((await b.rpc("me")).status, 401); assert.equal((await b.signIn()).status, 400);
  const seen = (await a.ok("my_orders"))[0]; assert.deepEqual([seen.peerName, seen.address, seen.status], ["", "", "RECEIVED"]); assert.ok(!JSON.stringify(await a.ok("my_offers")).includes("20 999 888"));
  const files = await a.ok("my_files"); await a.remove("photos", files.map((f) => f.name)); await a.ok("delete_me"); assert.equal(sql(`select count(*) from public.listings where id = '${l.id}'`), "0"); assert.equal(sql(`select count(*) from storage.objects where name like '${a.id}%'`), "0");
});

test("comptes : mot de passe trop faible refusé, jamais en clair, pas de fuite sur l'existence d'un compte", async () => {
  const [a] = await two("A"); const weak = new Person(); const r = await fetch(`${URL_}/auth/v1/signup`, { method: "POST", headers: { apikey: KEY, "Content-Type": "application/json" }, body: JSON.stringify({ email: `${uuid()}@example.test`, password: "court" }) }); assert.equal((await r.json()).error_code, "weak_password");
  weak.email = `${uuid()}@example.test`; assert.deepEqual([(await a.signIn("Mauvais123")).code, (await weak.signIn("Mauvais123")).code], ["invalid_credentials", "invalid_credentials"]);
  assert.match(sql(`select encrypted_password from auth.users where id = '${a.id}'`), /^\$2[aby]\$/); const old = a.refresh; a.take(await a.renew()); assert.notEqual(a.refresh, old);
});

test("contrôles du serveur : valeurs fausses, script, recherche avec caractères spéciaux", async () => {
  const [a] = await two("A"); for (const x of [{ title: "abc" }, { priceMillimes: -1 }, { quantity: 0 }, { minQuantity: 20 }, { governorate: "paris" }, { governorate: "sousse", delegation: "1151" }, { categoryId: "x" }, { version: Date.now() + 9e8 }, { attributes: { a: "b" } }, { tiers: [{ minQty: 5, unitMillimes: 900000 }] }, { phone: "12" }]) await code(a.rpc("publish_listing", a.listing(x)), "invalid_listing");
  await code(a.rpc("publish_listing", { id: "non" }), "bad_request"); const l = await a.sell({ title: "Lot 100% coton d'Égypte \\ \"test\" $1" });
  assert.deepEqual(await find(a, ["100"], { seller: a.id }), [l.id]); for (const q of ["%' or 1=1 --", "'; drop table x", "%s %L", "$1", "\\", "é'\""]) assert.equal((await a.rpc("search_listings", { terms: [[q]] })).status, 200, q); assert.equal((await a.rpc("search_listings", { min: "abc" })).status, 400);
});

test("recherche : tachkil, prix, rayon, ordre et pages", async () => {
  const [a] = await two("A"); const near = await a.sell({ title: "ثلّاجة بحالة جيّدة", categoryId: "appliances", priceMillimes: 300000, tiers: [] }), far = await a.sell({ title: "ثلاجة ممتازة", categoryId: "appliances", priceMillimes: 700000, tiers: [], governorate: "tataouine" });
  const s = (m) => find(visitor, ["ثلاجة"], { seller: a.id, ...m }); assert.equal((await s()).length, 2); assert.deepEqual(await s({ max: 400000 }), [near.id]); assert.deepEqual(await s({ sort: "PRICE_DESC" }), [far.id, near.id]); assert.deepEqual(await s({ lat: 35.8, lon: 10.6, km: 50 }), [near.id]); assert.deepEqual(await s({ lat: 33, lon: 10.4, sort: "DISTANCE" }), [far.id, near.id]);
  const p = await visitor.ok("search_listings", { seller: a.id, limit: 1 }); assert.equal(p.items.length, 1); assert.equal((await visitor.ok("search_listings", { seller: a.id, limit: 1, offset: p.next })).next, null);
});

test("administration : modération, catégories, publicité, réglages, export, ménage", async () => {
  const [a] = await two("A"); const boss = await admin(); const l = await a.sell({ description: "Paiement par western union" }); assert.deepEqual(await find(visitor, ["moteur"], { seller: a.id }), []);
  assert.ok((await boss.ok("admin_listings", { status: "PENDING" })).some((x) => x.listing.id === l.id)); await boss.ok("admin_moderate", { id: l.id, decision: "APPROVED" }); assert.equal((await find(visitor, ["moteur"], { seller: a.id })).length, 1); await boss.ok("admin_promote", { id: l.id, days: 7 }); assert.ok((await visitor.ok("get_listing", { id: l.id })).promoted);
  const v = (await visitor.ok("info")).catalogVersion; await boss.ok("admin_save_category", { id: "essai", name: { fr: "Essai", ar: "تجربة", en: "Trial" }, attributes: [], position: 90 }); assert.ok((await visitor.ok("catalog")).categories.some((c) => c.id === "essai")); assert.equal((await visitor.ok("info")).catalogVersion, v + 1); sql("delete from public.categories where id = 'essai'");
  const now = Date.now(); await code(boss.rpc("admin_save_ad", { title: "x", url: "javascript:alert(1)", startsAt: now - 1e6, endsAt: now + 1e6 }), "invalid"); const ad = uuid(); await boss.ok("admin_save_ad", { id: ad, title: "Publicité d'essai", url: "https://example.tn", startsAt: now - 1e6, endsAt: now + 1e6 }); assert.ok((await visitor.ok("current_ads")).some((x) => x.id === ad)); await visitor.ok("ad_click", { id: ad }); assert.equal((await boss.ok("admin_ads")).find((x) => x.id === ad).clicks, 1); sql(`delete from public.advertisements where id = '${ad}'`);
  await code(boss.rpc("admin_save_settings", { photo_quality: "5" }), "invalid"); await boss.ok("admin_save_settings", { photo_quality: "70" }); assert.equal((await visitor.ok("info")).photoQuality, 70); setting("photo_quality", 78);
  for (const w of ["users", "listings", "orders"]) assert.ok(!/@|"phone"/.test(JSON.stringify(await boss.ok("admin_export", { what: w })))); const s = await boss.ok("admin_overview"); assert.ok(s.usage.database.used > 1e6 && s.users > 0); for (const f of ["admin_users", "admin_reports", "admin_orders", "admin_roles_matrix", "admin_settings", "admin_rights"]) await boss.ok(f);
  await boss.ok("admin_set_role", { id: a.id, role: "SUPPORT" }); assert.equal((await a.ok("admin_rights")).role, "SUPPORT"); await boss.ok("admin_set_permissions", { role: "SUPPORT", permissions: ["STATS", "LISTINGS_READ", "USERS_READ", "REPORTS"] }); await code(boss.rpc("admin_set_role", { id: boss.id, role: "USER" }), "forbidden");
  sql(`update public.listings set expires_at = now() - interval '1 minute' where id = '${l.id}'`); sql("select app.maintenance()"); assert.equal((await a.ok("my_listings"))[0].expired, true);
});
