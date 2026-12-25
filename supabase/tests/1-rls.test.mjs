// Droits par ligne : ce que chacun peut lire, créer, modifier et effacer directement dans les tables.
import { test, before } from "node:test";
import assert from "node:assert/strict";
import { Person, visitor, admin, sql, uuid } from "./kit.mjs";

let a, b, c, l, offer, conv, order;
before(async () => {
  [a, b, c] = await Promise.all(["Atelier A", "Acheteur B", "Curieux C"].map((n) => new Person(n).signUp()));
  l = await a.sell({ phone: "20 111 222", showPhone: false });
  offer = await b.ok("make_offer", { id: uuid(), listingId: l.id, quantity: 1, unitMillimes: 400000 });
  await a.ok("answer_offer", { id: offer.id, action: "ACCEPT", confirmed: true });
  order = await b.ok("place_order", { offerId: offer.id, delivery: true, address: "12 rue de Sousse" });
  conv = await b.ok("open_conversation", { listingId: l.id }); await b.ok("send_message", { id: uuid(), conversationId: conv.id, body: "Bonjour" });
  await b.ok("report", { target: "USER", targetId: a.id, reason: "OTHER", details: "essai" });
});

test("RLS est activée sur toutes les tables, et l'API n'ouvre que le schéma public", async () => {
  assert.equal(sql("select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace where n.nspname in ('public','app') and c.relkind in ('r','p') and not c.relrowsecurity"), "0");
  for (const t of ["settings", "salt", "rate_limits", "listing_hits"]) assert.equal((await b.table(t)).status, 404, t);
});

test("les fonctions ouvertes sans compte sont exactement celles prévues", () => {
  assert.equal(sql("select string_agg(p.proname, ',' order by p.proname) from pg_proc p where pronamespace = 'public'::regnamespace and has_function_privilege('anon', p.oid, 'execute')"), "ad_click,catalog,current_ads,get_listing,info,public_user,search_listings,user_reviews");
  assert.equal(sql("select string_agg(p.proname, ',' order by p.proname) from pg_proc p where pronamespace = 'app'::regnamespace and has_function_privilege('authenticated', p.oid, 'execute')"), "active,can,can_see_chat_photo,can_see_listing,can_upload,is_member");
  assert.equal(sql("select count(*) from pg_proc p where pronamespace in ('public'::regnamespace, 'app'::regnamespace) and prosecdef and not coalesce(proconfig::text like '%search_path=%', false)"), "0");
});

test("SELECT : sans compte, seulement les annonces visibles et les listes publiques", async () => {
  assert.equal((await visitor.table(`listings?id=eq.${l.id}`)).json.length, 1); assert.equal((await visitor.table("governorates")).json.length, 24);
  for (const t of ["profiles", "profile_contacts", "listing_contacts", "offers", "offer_history", "orders", "messages", "conversations", "conversation_members", "notifications", "favorites", "blocks", "reports", "audit_logs", "admin_roles", "role_permissions", "stock_movements", "reviews", "sync_queue_metadata"]) assert.ok([401, 403].includes((await visitor.table(t)).status), t);
});

test("SELECT : un tiers connecté ne voit rien des échanges, numéros, signalements et rôles des autres", async () => {
  for (const t of ["listing_contacts", "offers", "offer_history", "orders", "messages", "conversations", "conversation_members", "reports", "stock_movements", "admin_roles", "audit_logs", "role_permissions"]) { const r = await c.table(t); assert.equal(r.status, 200, t); assert.deepEqual(r.json, [], t); }
  assert.deepEqual((await c.table("profiles?select=id")).json, [{ id: c.id }]); assert.deepEqual((await c.table("profile_contacts?select=user_id")).json, [{ user_id: c.id }]);
});

test("SELECT : les deux personnes concernées voient leurs échanges ; le vendeur ne sait pas qui l'a signalé", async () => {
  for (const p of [a, b]) for (const t of ["offers", "orders", "messages", "conversations"]) assert.equal((await p.table(t)).json.length, 1, t);
  assert.equal((await b.table("offer_history")).json.length, 2); assert.equal((await a.table("reports")).json.length, 0); assert.equal((await b.table("reports")).json.length, 1);
});

test("INSERT : aucune écriture directe dans les tables sensibles", async () => {
  const rows = { listings: { id: uuid(), owner_id: c.id, title: "x" }, offers: { id: uuid(), listing_id: l.id, buyer_id: c.id, seller_id: a.id }, orders: { offer_id: offer.id }, messages: { id: uuid(), conversation_id: conv.id, sender_id: c.id, body: "x", seq: 9 }, conversation_members: { conversation_id: conv.id, user_id: c.id, party: "BUYER" },
    admin_roles: { user_id: c.id, role: "SUPERADMIN" }, role_permissions: { role: "SUPPORT", permission: "ROLES" }, notifications: { user_id: a.id, id: 99, type: "X" }, reviews: { target_id: a.id, rating: 1 }, audit_logs: { action: "x" }, categories: { id: "faux" }, advertisements: { title: "faux" }, listing_media: { listing_id: l.id, path: "x" }, profiles: { id: uuid() }, reports: { target_id: a.id } };
  for (const [t, row] of Object.entries(rows)) assert.equal((await c.table(t, "POST", row)).status, 403, t);
});

test("INSERT : favoris et blocages, seulement en son nom", async () => {
  assert.equal((await c.table("favorites", "POST", { user_id: c.id, listing_id: l.id })).status, 201); assert.equal((await c.table("favorites", "POST", { user_id: b.id, listing_id: l.id })).status, 403);
  assert.equal((await c.table("blocks", "POST", { user_id: b.id, blocked_id: a.id })).status, 403); assert.deepEqual((await b.table("favorites")).json, []);
});

test("UPDATE : son propre profil, sans pouvoir se vérifier ni lever une suspension", async () => {
  assert.equal((await c.table(`profiles?id=eq.${c.id}`, "PATCH", { about: "Bonjour" })).json[0].about, "Bonjour");
  assert.deepEqual((await c.table(`profiles?id=eq.${a.id}`, "PATCH", { about: "piraté" })).json, []);
  for (const f of [{ verified: true }, { suspended: false }, { id: a.id }]) assert.equal((await c.table(`profiles?id=eq.${c.id}`, "PATCH", f)).status, 403);
  for (const [t, f] of [["listings", { price: 1 }], ["offers", { status: "ACCEPTED" }], ["orders", { status: "RECEIVED" }], ["messages", { body: "x" }], ["categories", { hidden: true }], ["admin_roles", { role: "ADMIN" }]]) assert.equal((await a.table(`${t}?${t === "admin_roles" ? "user_id" : "id"}=not.is.null`, "PATCH", f)).status, 403, t);
});

test("DELETE : rien d'autrui, et pas d'effacement direct des annonces, messages ou journaux", async () => {
  await b.table("favorites", "POST", { user_id: b.id, listing_id: l.id }); assert.deepEqual((await c.table(`favorites?user_id=eq.${b.id}`, "DELETE")).json, []); assert.equal((await b.table("favorites")).json.length, 1);
  for (const [t, k] of [["listings", "id"], ["messages", "id"], ["offers", "id"], ["orders", "id"], ["profiles", "id"], ["audit_logs", "id"], ["reports", "id"], ["notifications", "user_id"]]) assert.equal((await a.table(`${t}?${k}=not.is.null`, "DELETE")).status, 403, t);
});

test("identifiants devinés (IDOR) : les fonctions refusent aussi", async () => {
  const refuse = async (fn, body, code) => { const r = await c.rpc(fn, body); assert.equal(r.code, code, `${fn} ${JSON.stringify(r.json)}`); };
  await refuse("answer_offer", { id: offer.id, action: "ACCEPT", confirmed: true }, "not_found"); await refuse("place_order", { offerId: offer.id }, "not_found"); await refuse("act_order", { id: order.id, action: "CANCEL" }, "not_found");
  await refuse("conversation_messages", { id: conv.id }, "not_found"); await refuse("send_message", { id: uuid(), conversationId: conv.id, body: "x" }, "not_found"); await refuse("read_conversation", { id: conv.id, seq: 1 }, "not_found");
  await refuse("delete_listing", { id: l.id }, "not_owner"); await refuse("pause_listing", { id: l.id, paused: true }, "not_found"); await refuse("publish_listing", { ...l, version: Date.now(), title: "Titre volé" }, "not_owner"); await refuse("review_order", { id: order.id, rating: 1 }, "not_found");
  for (const fn of ["me", "my_offers", "my_listings", "events"]) assert.equal((await visitor.rpc(fn)).status, 401, fn);
});

test("administration : chaque fonction est fermée sans rôle, et chaque rôle a ses limites", async () => {
  const list = sql("select string_agg(p.proname || ':' || pg_get_function_identity_arguments(p.oid), ';') from pg_proc p where pronamespace = 'public'::regnamespace and proname like 'admin\\_%'").split(";");
  const args = { uuid: uuid(), text: "x", integer: 0, boolean: true, "text[]": [] };
  assert.ok(list.length >= 20);
  for (const f of list) { const [fn, sig] = f.split(":"); const body = sig === "jsonb" || !sig ? {} : Object.fromEntries(sig.split(", ").map((x) => { const i = x.indexOf(" "); return [x.slice(0, i), args[x.slice(i + 1)]]; })); const r = await c.rpc(fn, body); assert.equal(r.code, "forbidden", `${fn} ${JSON.stringify(r.json)}`); assert.ok([401, 403].includes((await visitor.rpc(fn, body)).status), fn); }
  const [support, moderator] = await Promise.all([admin("SUPPORT"), admin("MODERATOR")]);
  assert.equal((await support.rpc("admin_reports")).status, 200); assert.equal((await support.rpc("admin_moderate", { id: l.id, decision: "REJECTED", note: "x" })).code, "forbidden");
  assert.equal((await moderator.rpc("admin_set_role", { id: c.id, role: "ADMIN" })).code, "forbidden"); assert.equal((await moderator.rpc("admin_settings")).code, "forbidden"); assert.equal((await moderator.rpc("admin_suspend", { id: moderator.id, suspended: true, reason: "x" })).code, "forbidden");
});
