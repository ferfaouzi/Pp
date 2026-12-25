// Le vrai tableau de bord dans un vrai navigateur, contre un vrai Supabase local, avec les en-têtes de sécurité de production.
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFileSync, mkdirSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { createRequire } from "node:module";
import { Person, admin, sql, uuid, URL_, KEY } from "../../supabase/tests/kit.mjs";

const require = createRequire(import.meta.url); const { chromium } = require("playwright"); const dir = new URL("../dist/", import.meta.url); const shots = new URL("captures/", import.meta.url).pathname; mkdirSync(shots, { recursive: true });
let web, browser, base, boss, seller, buyer; const problems = [];
before(async () => {
  execFileSync("node", [new URL("../build.mjs", import.meta.url).pathname], { env: { ...process.env, SUPABASE_URL: URL_, SUPABASE_PUBLISHABLE_KEY: KEY } });
  const headers = Object.fromEntries(readFileSync(new URL("_headers", dir), "utf8").split("\n").slice(1).filter(Boolean).map((l) => l.trim().split(/: (.*)/s).slice(0, 2)));
  const types = { html: "text/html", js: "text/javascript", css: "text/css", svg: "image/svg+xml", woff2: "font/woff2" };
  web = createServer((q, r) => { const f = q.url === "/" ? "index.html" : q.url.slice(1).split("?")[0]; try { const b = readFileSync(new URL(f, dir)); r.writeHead(200, { ...headers, "Content-Type": types[f.split(".").pop()] ?? "text/plain" }); r.end(b); } catch { r.writeHead(404); r.end(); } }).listen(0); base = `http://127.0.0.1:${web.address().port}/`;
  browser = await chromium.launch(); boss = await admin("SUPERADMIN"); seller = await new Person("Atelier Nour").signUp(); buyer = await new Person("Sami B.").signUp();
});
after(async () => { await browser?.close(); web?.close(); });

async function open(person, { locale = "fr-FR", ...o } = {}) {
  const c = await browser.newContext({ viewport: { width: 1280, height: 900 }, locale, acceptDownloads: true, ...o }); const p = await c.newPage(); p.on("console", (m) => { if (m.type() === "error" && !/Failed to load resource/.test(m.text())) problems.push(m.text()); }); p.on("pageerror", (e) => problems.push(String(e)));
  await p.goto(base); await p.fill("[name=email]", person.email); await p.fill("[name=password]", person.password); await p.click("button[type=submit]"); return p;
}
const goTo = async (p, id) => { await p.click(`nav a[href="#${id}"]`); await p.waitForSelector(`nav a[href="#${id}"][aria-current]`); await p.waitForSelector("main:not([aria-busy=true])"); };
const item = (p, title) => p.locator("article", { hasText: title });

test("une personne sans rôle n'entre pas, un mauvais mot de passe non plus", async () => {
  const p = await open(buyer); await p.waitForSelector("text=n'a pas de rôle"); assert.equal(await p.locator("nav").count(), 0);
  const q = await open({ email: boss.email, password: "Faux12345" }); await q.waitForSelector("text=incorrect"); await q.screenshot({ path: `${shots}connexion.png` });
});

test("modération : une annonce suspecte est vue, refusée avec une raison, puis acceptée ; un texte piégé reste du texte", async () => {
  const title = `Moteur ${uuid().slice(0, 6)} <img src=x onerror=alert(1)>`; const l = seller.listing({ title, description: "Paiement à l'avance par Western Union", media: [await seller.photo()] }); await seller.ok("publish_listing", l);
  const p = await open(boss); await p.waitForSelector(".stats"); await goTo(p, "listings"); await p.click("text=À vérifier"); const card = item(p, title); await card.waitFor(); assert.match(await card.innerText(), /paiement à l'avance/); assert.equal(await p.locator("article img[src=x]").count(), 0);
  await p.screenshot({ path: `${shots}annonces.png`, fullPage: true });
  await card.locator("text=Refuser").click(); await p.fill("dialog textarea", "Demande d'argent avant livraison"); await p.click("dialog button[type=submit]"); await p.waitForFunction((x) => ![...document.querySelectorAll("article")].some((a) => a.textContent.includes(x)), title);
  assert.equal((await seller.ok("my_listings")).find((x) => x.listing.id === l.id).moderation, "REJECTED");
  await p.click("text=Refusées"); await item(p, title).locator("text=Accepter").click(); 
  // Le « C'est fait. » du refus peut être encore affiché : c'est l'état enregistré qui compte.
  let state; for (let i = 0; i < 50 && state !== "APPROVED"; i++) { await p.waitForTimeout(100); state = (await seller.ok("my_listings")).find((x) => x.listing.id === l.id).moderation; }
  assert.equal(state, "APPROVED");
});

test("signalement, suspension et retour", async () => {
  const l = await seller.sell({ title: `Vélo ${uuid().slice(0, 6)}` }); await buyer.ok("report", { target: "LISTING", targetId: l.id, reason: "SCAM", details: "Prix trop beau" });
  const p = await open(boss); await p.waitForSelector(".stats"); await goTo(p, "reports"); await item(p, l.title).locator("text=Clore").click(); await p.fill("dialog textarea", "Vendeur contacté"); await p.click("dialog button[type=submit]"); await p.waitForFunction((x) => !document.querySelector("main").textContent.includes(x), l.title);
  await goTo(p, "users"); await p.fill("[name=q]", seller.email); await p.press("[name=q]", "Enter"); await item(p, seller.email).locator("button", { hasText: "Suspendre" }).click(); await p.fill("dialog textarea", "Essai"); await p.click("dialog button[type=submit]"); await p.waitForSelector(".tag.bad >> text=Suspendu");
  assert.equal((await seller.rpc("me")).status >= 400, true); await p.screenshot({ path: `${shots}personnes.png` });
  await p.click("text=Réactiver"); await p.click("dialog button[type=submit]"); await p.waitForSelector("text=Suspendre"); assert.equal((await seller.signIn()).status, 200);
});

test("chaque page s'ouvre, en français et en arabe, sur ordinateur et sur téléphone, sans débordement", async () => {
  sql("insert into app.usage_history (day, database_bytes, storage_bytes, files, mau) select current_date - g, 30000000 + (30 - g) * 400000, (30 - g) * 9000000, (30 - g) * 90, 40 + (30 - g) from generate_series(1, 28) g on conflict do nothing");
  for (const [lang, size, extra] of [["fr", "bureau", {}], ["ar", "bureau", {}], ["ar", "mobile", { viewport: { width: 390, height: 844 } }], ["fr", "sombre", { colorScheme: "dark" }]]) {
    const p = await open(boss, { locale: lang === "ar" ? "ar-TN" : "fr-FR", ...extra }); await p.waitForSelector(".stats"); assert.equal(await p.getAttribute("html", "dir"), lang === "ar" ? "rtl" : "ltr");
    for (const id of ["overview", "listings", "reports", "users", "orders", "categories", "ads", "storage", "settings", "roles", "audit", "export"]) {
      await goTo(p, id); assert.equal(await p.locator("main [role=alert]:visible").count(), 0, id); const wide = await p.evaluate(() => document.documentElement.scrollWidth - innerWidth); assert.ok(wide <= 0, `${id} déborde de ${wide}px (${lang}, ${size})`);
      await p.screenshot({ path: `${shots}${size}-${lang}-${id}.png` });
    }
  }
});

test("catégorie, publicité avec image, réglages, droits et journal", async () => {
  const p = await open(boss); await p.waitForSelector(".stats"); const code = `essai_${uuid().slice(0, 6)}`;
  await goTo(p, "categories"); await p.click("text=Nouvelle catégorie"); await p.fill("dialog [name=id]", code); await p.fill("dialog [name=fr]", `Rubrique ${code}`); await p.fill("dialog [name=ar]", "تجربة"); await p.fill("dialog [name=en]", "Trial"); await p.click("dialog button[type=submit]"); await item(p, `Rubrique ${code}`).waitFor();
  await goTo(p, "ads"); await p.click("text=Nouvelle publicité"); await p.fill("dialog [name=title]", `Promo ${code}`); await p.fill("dialog [name=url]", "https://example.test/"); await p.setInputFiles("dialog [name=file]", { name: "a.png", mimeType: "image/png", buffer: Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==", "base64") }); await p.screenshot({ path: `${shots}publicite.png` }); await p.click("dialog button[type=submit]");
  await item(p, `Promo ${code}`).locator("img").waitFor(); assert.ok((await buyer.ok("current_ads", {})).some((a) => a.title === `Promo ${code}`));
  await item(p, `Promo ${code}`).locator("button", { hasText: "Arrêter" }).click(); await item(p, `Promo ${code}`).locator("text=Arrêtée").waitFor();
  await goTo(p, "settings"); await p.fill("[name=listing_days]", "3"); await p.click("main form button[type=submit]"); await p.waitForSelector("main [role=alert] >> text=Durée"); await p.fill("[name=listing_days]", "45"); await p.click("main form button[type=submit]"); await p.waitForSelector("text=C'est fait."); assert.equal(sql("select value from app.settings where key = 'listing_days'"), "45"); sql("update app.settings set value = '60' where key = 'listing_days'");
  await goTo(p, "audit"); assert.match(await p.locator("table").innerText(), /CATEGORY[\s\S]*|SETTINGS/);
  await goTo(p, "export"); const [file] = await Promise.all([p.waitForEvent("download"), p.click("main >> text=Annonces")]); const text = readFileSync(await file.path(), "utf8"); assert.match(text, /"id";[^\n]*"owner"/); assert.ok(!/@example\.test/.test(text));
});

test("un rôle limité ne voit que ses pages ; une session coupée ramène à la connexion", async () => {
  const help = await admin("SUPPORT"); const p = await open(help); await p.waitForSelector(".stats"); assert.deepEqual(await p.locator("nav a").evaluateAll((a) => a.map((x) => x.hash)), ["#overview", "#listings", "#reports", "#users", "#storage"]);
  await goTo(p, "users"); assert.equal(await p.locator("text=Suspendre").count(), 0);
  await p.evaluate(() => { const s = JSON.parse(sessionStorage["tunisoum-admin"]); sessionStorage["tunisoum-admin"] = JSON.stringify({ ...s, access: s.access.slice(0, -8) + "AAAAAAAA" }); }); await p.reload(); await p.waitForSelector("nav");
  sql(`delete from auth.sessions where user_id = '${help.id}'`); await p.evaluate(() => { const s = JSON.parse(sessionStorage["tunisoum-admin"]); sessionStorage["tunisoum-admin"] = JSON.stringify({ ...s, access: s.access.slice(0, -8) + "AAAAAAAA" }); }); await p.reload(); await p.waitForSelector("[name=password]");
});

test("la publication refuse une clé secrète, et aucune erreur n'est apparue dans la console", () => {
  for (const key of ["sb_secret_abc", "eyJhbGciOiJIUzI1NiJ9.e30.x"]) assert.throws(() => execFileSync("node", [new URL("../build.mjs", import.meta.url).pathname, "/tmp/refuse"], { env: { ...process.env, SUPABASE_URL: "https://a.supabase.co", SUPABASE_PUBLISHABLE_KEY: key }, stdio: "pipe" }));
  assert.deepEqual(problems, []);
});
