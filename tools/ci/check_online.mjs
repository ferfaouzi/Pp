// Contrôle après publication. Lecture seule et sans compte : ce que voit un inconnu, et ce qu'il ne doit pas voir. Ne crée rien.
const url = (process.env.SUPABASE_URL ?? "").replace(/\/+$/, ""); const key = process.env.SUPABASE_PUBLISHABLE_KEY ?? ""; const admin = (process.env.ADMIN_URL ?? "").replace(/\/+$/, ""); let bad = 0;
const check = async (name, f) => { try { const r = await f(); if (r === false) throw new Error("résultat inattendu"); console.log(`OK     ${name}${typeof r === "string" ? ` : ${r}` : ""}`); } catch (e) { bad++; console.log(`ÉCHEC  ${name} : ${e.message}`); } };
const get = (path, o = {}) => fetch(url + path, { signal: AbortSignal.timeout(20000), ...o, headers: { apikey: key, "Content-Type": "application/json", ...o.headers } });
const post = (fn, body = {}) => get(`/rest/v1/rpc/${fn}`, { method: "POST", body: JSON.stringify(body) });
if (!url || !key) { console.error("SUPABASE_URL et SUPABASE_PUBLISHABLE_KEY manquent."); process.exit(1); }

await check("l'API répond", async () => { const r = await get("/rest/v1/rpc/info"); const j = await r.json(); return r.ok && `photos de ${j.photoMaxKb} Ko au plus, annonces de ${j.listingDays} jours`; });
await check("les catégories sont là", async () => { const j = await (await get("/rest/v1/rpc/catalog")).json(); return j.categories.length >= 20 && `${j.categories.length} catégories`; });
await check("24 gouvernorats", async () => (await (await get("/rest/v1/governorates?select=id")).json()).length === 24);
await check("la recherche fonctionne", async () => { const r = await post("search_listings", {}); const j = await r.json(); return r.ok && `${j.total ?? j.items?.length ?? 0} annonce(s)`; });
await check("inscription par e-mail ouverte, sans confirmation pendant le pilote", async () => { const j = await (await get("/auth/v1/settings")).json(); if (j.disable_signup) throw new Error("les inscriptions sont fermées"); if (!j.mailer_autoconfirm) throw new Error("« Confirm email » est actif : personne ne pourrait s'inscrire sans serveur d'e-mail. Voir DEPLOYMENT.md"); return j.external.email; });
await check("pas d'inscription anonyme ni par SMS", async () => { const j = await (await get("/auth/v1/settings")).json(); return !j.external.anonymous_users && !j.external.phone; });
for (const t of ["profile_contacts", "listing_contacts", "messages", "conversations", "offers", "orders", "notifications", "reports", "admin_roles", "audit_logs", "favorites", "blocks"])
  await check(`un inconnu ne lit pas ${t}`, async () => { const r = await get(`/rest/v1/${t}?select=*&limit=1`); return !r.ok || (await r.json()).length === 0; });
for (const f of ["admin_overview", "admin_users", "admin_rights", "me", "my_offers"]) await check(`un inconnu n'appelle pas ${f}`, async () => !(await post(f)).ok);
await check("un inconnu n'écrit pas", async () => !(await post("publish_listing", { id: "00000000-0000-4000-8000-000000000000" })).ok);
await check("un inconnu n'envoie pas de photo", async () => !(await get("/storage/v1/object/photos/inconnu/x/hd.webp", { method: "POST", body: "x", headers: { "Content-Type": "image/webp" } })).ok);
if (admin) {
  const page = async (p) => fetch(`${admin}/${p}`, { signal: AbortSignal.timeout(20000) });
  // Une adresse Cloudflare toute neuve met parfois une à deux minutes à répondre.
  for (let i = 0; i < 12; i++) { try { if ((await page("")).ok) break; } catch {} await new Promise((r) => setTimeout(r, 10000)); }
  await check("le tableau de bord s'ouvre", async () => { const r = await page(""); return r.ok && (await r.text()).includes("TUNISOUM"); });
  await check("il est relié à ce projet, avec la seule clé publique", async () => { const s = await (await page("config.js")).text(); return s.includes(url) && s.includes("sb_publishable_") && !/sb_secret_|eyJ/.test(s); });
  await check("ses en-têtes de sécurité sont actifs", async () => { const h = (await page("")).headers; return /default-src 'none'/.test(h.get("content-security-policy") ?? "") && h.get("x-frame-options") === "DENY"; });
}
console.log(bad ? `\n${bad} contrôle(s) en échec` : "\nTout est en ordre"); process.exit(bad ? 1 : 0);
