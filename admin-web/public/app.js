import { signIn, signOut, signedIn, configured, lost, email, rpc, table, photo, upload, remove, userId, Failure } from "./api.js";
import { t, lang, setLang, apply, known, failure } from "./i18n.js";
import { h, num, money, date, bytes, toast, tag, empty, field, choice, act, form, askReason, confirm, meter, chart, pager, csv, download } from "./ui.js";

const app = document.getElementById("app"); let rights = null; let counts = {}; let run = 0;
const can = (p) => rights.permissions.includes(p);
const name = (o) => o?.[lang] || o?.fr || "";
const PAGES = [["overview", "STATS", overview], ["listings", "LISTINGS_READ", listings], ["reports", "REPORTS", reports], ["users", "USERS_READ", users], ["orders", "ORDERS", orders], ["categories", "CATEGORIES", categories], ["ads", "ADS", ads], ["storage", "STATS", storage], ["settings", "SETTINGS", settings], ["roles", "ROLES", roles], ["audit", "AUDIT", audit], ["export", "EXPORT", exports_]];

// ------------------------------------------------------------------ Entrée et cadre
const brand = () => h("div", { class: "brand" }, h("img", { src: "logo.svg", alt: "" }), h("div", {}, h("b", {}, "TUNISOUM"), h("small", {}, t("admin"))));
const langButton = () => h("button", { class: "link", type: "button", onclick: () => { setLang(lang === "ar" ? "fr" : "ar"); start(); } }, t("other_lang"));

function login(message = "") {
  const error = h("p", { class: "notice bad", role: "alert", hidden: !message }, message); const submit = h("button", { class: "main", type: "submit", disabled: !configured }, t("sign_in"));
  const f = h("form", { class: "card" }, brand(), h("p", { class: "soft" }, configured ? t("login_help") : t("not_configured")),
    field(t("email"), h("input", { name: "email", type: "email", autocomplete: "username", required: true, dir: "ltr" })), field(t("password"), h("input", { name: "password", type: "password", autocomplete: "current-password", required: true, dir: "ltr" })), error, submit, langButton());
  f.addEventListener("submit", async (e) => {
    e.preventDefault(); submit.disabled = true; error.hidden = true; const d = new FormData(f);
    try { await signIn(d.get("email").trim(), d.get("password")); await start(); } catch (x) { error.textContent = failure(x); error.hidden = false; submit.disabled = false; }
  });
  app.replaceChildren(h("div", { class: "login" }, f));
}
async function start() {
  apply(); if (!signedIn()) return login();
  try { rights = await rpc("admin_rights"); } catch (e) { if (e.code === "forbidden") { await signOut(); return login(t("no_access")); } if (e.code === "offline") return app.replaceChildren(h("div", { class: "login" }, h("div", { class: "card" }, brand(), h("p", { class: "notice bad" }, failure(e)), h("button", { onclick: start }, t("refresh"))))); return login(failure(e)); }
  await show();
}
lost(() => { rights = null; login(t("e_signed_out")); });
addEventListener("hashchange", () => { if (rights) show(); });

async function show() {
  const mine = ++run; const pages = PAGES.filter(([, p]) => can(p)); const [id, query] = location.hash.slice(1).split("?"); const page = pages.find(([k]) => k === id) ?? pages[0];
  const main = document.querySelector("main") ?? h("main"); main.setAttribute("aria-busy", "true");
  if (can("STATS")) await rpc("admin_overview").then((o) => { counts = o; }).catch(() => {});
  const badge = { listings: counts.pendingListings, reports: counts.openReports, orders: counts.disputes };
  let body; try { body = page ? await page[2](new URLSearchParams(query)) : empty(t("e_forbidden")); } catch (e) { if (!(e instanceof Failure)) console.error(e); body = h("div", { class: "notice bad row between", role: "alert" }, failure(e), h("button", { onclick: show }, t("refresh"))); }
  if (mine !== run || !signedIn()) return;
  app.replaceChildren(h("div", { class: "shell" },
    h("div", { class: "side" }, brand(), h("nav", { "aria-label": t("admin") }, pages.map(([k]) => h("a", { href: `#${k}`, "aria-current": k === page?.[0] ? "page" : null }, t(k), badge[k] > 0 && h("span", { class: "count" }, num(badge[k]))))),
      h("div", { class: "who" }, h("small", {}, h("bdi", {}, rights.name || email()), h("br"), t(`role_${rights.role}`)), h("div", { class: "row" }, langButton(), h("button", { class: "link", onclick: async () => { await signOut(); rights = null; login(); } }, t("sign_out"))))),
    h("main", {}, page && h("div", { class: "row between" }, h("h1", {}, t(page[0])), h("button", { onclick: show }, t("refresh"))), body)));
  document.querySelector("nav [aria-current]")?.scrollIntoView({ block: "nearest", inline: "center" });
}
/** Change les filtres dans l'adresse : le bouton Retour du navigateur fonctionne. */
const go = (page, params = {}) => { const q = new URLSearchParams(Object.entries(params).filter(([, v]) => v !== "" && v !== null && v !== undefined && v !== 0)).toString(); const to = `#${page}${q ? `?${q}` : ""}`; if (location.hash === to) show(); else location.hash = to; };
const again = (ok) => { if (ok) show(); };
const search = (value, onSearch) => { const i = h("input", { type: "search", name: "q", value, placeholder: t("search"), "aria-label": t("search") }); const f = h("form", { class: "search" }, i); f.addEventListener("submit", (e) => { e.preventDefault(); onSearch(i.value.trim()); }); return f; };
const tabs = (options, value, pick) => h("div", { class: "tabs", role: "group" }, options.map(([v, text]) => h("button", { "aria-pressed": String(v === value), onclick: () => pick(v) }, text)));
const grid = (heads, rows) => h("div", { class: "card scroll" }, h("table", {}, h("thead", {}, h("tr", {}, heads.map((x) => h("th", {}, x)))), h("tbody", {}, rows)));

// ------------------------------------------------------------------ Vue d'ensemble, photos et quotas
const usageCard = (o) => h("div", { class: "card" }, h("h2", {}, t("quotas")), meter(t("q_database"), o.usage.database.used, o.usage.database.limit, bytes), meter(t("q_storage"), o.usage.storage.used, o.usage.storage.limit, bytes), meter(t("q_mau"), o.usage.mau.used, o.usage.mau.limit, num), h("small", {}, t("quota_note")));
const alertsCard = (o) => o.alerts.length > 0 && h("div", { class: "notice bad" }, h("b", {}, t("alerts_month")), o.alerts.map((a) => h("div", {}, `${t(`q_${a.metric}`)} : ${a.level} % · ${date(a.at)}`)));
async function overview() {
  const o = await rpc("admin_overview"); const cell = (n, label, page, params, alert) => h(can(PAGES.find(([k]) => k === page)?.[1]) ? "a" : "div", { class: alert && n > 0 ? "alert" : null, href: `#${page}${params ?? ""}` }, h("b", {}, num(n)), h("small", {}, t(label)));
  return [alertsCard(o),
    h("div", { class: "stats" }, cell(o.pendingListings, "s_pending", "listings", "?status=PENDING", true), cell(o.openReports, "s_reports", "reports", "", true), cell(o.disputes, "s_disputes", "orders", "?status=DISPUTED", true), cell(o.suspendedUsers, "s_suspended", "users")),
    h("div", { class: "stats" }, cell(o.users, "s_users", "users"), cell(o.newUsers7d, "s_new", "users"), cell(o.activeListings, "s_active", "listings", "?status=ACTIVE"), cell(o.messages, "s_messages"), cell(o.openOffers, "s_offers"), cell(o.acceptedOffers, "s_accepted"), cell(o.orders, "s_orders", "orders"), cell(o.activeAds, "s_ads", "ads")),
    h("small", {}, t("accepted_note")), usageCard(o)].flat();
}
async function storage() {
  const o = await rpc("admin_overview");
  return [alertsCard(o), usageCard(o), h("div", { class: "two" }, chart(t("h_storage"), o.history, "storage", bytes), chart(t("h_database"), o.history, "database", bytes)),
    h("div", { class: "card" }, h("h2", {}, t("orphans")), h("p", { class: "soft" }, t("orphans_body")), h("p", {}, `${num(o.orphans.files)} ${t("files")} · ${bytes(o.orphans.bytes)}`),
      can("SETTINGS") && o.orphans.files > 0 && h("div", {}, h("button", { class: "danger", onclick: () => confirm(t("clean"), t("orphans_body"), async () => {
        for (let turn = 0; turn < 20; turn++) { const list = await rpc("admin_orphans"); if (!list.length) break; for (const b of ["photos", "chat"]) { const names = list.filter((x) => x.bucket === b).map((x) => x.name); for (let i = 0; i < names.length; i += 100) await remove(b, names.slice(i, i + 100)); } }
        show(); }) }, t("clean"))))];
}

// ------------------------------------------------------------------ Annonces
async function listings(q) {
  const status = q.get("status") ?? ""; const text = q.get("q") ?? ""; const page = Number(q.get("page") ?? 0);
  const [list, places] = await Promise.all([rpc("admin_listings", { status: status || null, q: text, page }), table("governorates?select=id,name_fr,name_ar")]); const place = (id) => { const g = places.find((x) => x.id === id); return g ? g[`name_${lang}`] : id; };
  const why = (note) => note.split(",").filter(Boolean).map((x) => (known(`why_${x}`) ? t(`why_${x}`) : x)).join(" · ");
  const card = (x) => { const l = x.listing;
    const moderate = (decision, reason = "") => rpc("admin_moderate", { id: l.id, decision, note: reason });
    return h("article", { class: "card item" }, l.media.length ? h("img", { class: "photo", src: photo(l.media[0]), alt: "", loading: "lazy" }) : h("div", { class: "photo" }),
      h("div", { class: "body" }, h("div", { class: "row" }, x.moderation === "PENDING" ? tag(t("f_PENDING"), "bad") : x.moderation === "REJECTED" ? tag(t("f_REJECTED"), "bad") : x.expired ? tag(t("f_EXPIRED")) : x.paused ? tag(t("paused")) : tag(t("f_ACTIVE"), "ok"), x.promoted && tag(t("promoted")), x.reports > 0 && tag(`${num(x.reports)} ${t("s_reports")}`, "bad")),
        h("h2", {}, h("bdi", {}, l.title)), h("span", { class: "price" }, money(l.priceMillimes)), h("small", {}, h("bdi", {}, x.seller), ` · ${place(l.governorate)} · ${date(x.updatedAt)}`), x.moderationNote && h("p", { class: "notice" }, h("bdi", {}, why(x.moderationNote))),
        h("details", {}, h("summary", {}, `${t("photos_all")} (${num(l.media.length)})`), h("div", { class: "photos" }, l.media.map((m) => h("img", { src: photo(m, "hd"), alt: "", loading: "lazy" }))), h("p", {}, h("bdi", {}, l.description || "—"))),
        h("div", { class: "row" }, can("LISTINGS_MODERATE") && x.moderation !== "APPROVED" && h("button", { class: "main", onclick: async (e) => again(await act(e.target, () => moderate("APPROVED"))) }, t("approve")),
          can("LISTINGS_MODERATE") && x.moderation !== "REJECTED" && h("button", { class: "danger", onclick: () => askReason(`${t("reject")} : ${l.title}`, t("reason_reject_body"), async (r) => { await moderate("REJECTED", r); show(); }) }, t("reject")),
          can("LISTINGS_MODERATE") && x.moderation === "APPROVED" && h("button", { onclick: async (e) => again(await act(e.target, () => moderate("PENDING"))) }, t("to_review")),
          can("LISTINGS_PROMOTE") && x.moderation === "APPROVED" && h("button", { onclick: () => form(t("promote"), [h("p", { class: "soft" }, t("promote_body")), choice([7, 15, 30, 0].map((n) => [n, t(`days_${n}`)]), 7, { name: "days", "aria-label": t("promote") })], async (d) => { await rpc("admin_promote", { id: l.id, days: Number(d.get("days")) }); show(); }) }, t("promote"))))); };
  return [h("div", { class: "row between" }, tabs([["", t("all")], ...["PENDING", "ACTIVE", "REJECTED", "EXPIRED"].map((s) => [s, t(`f_${s}`)])], status, (s) => go("listings", { status: s, q: text })), search(text, (v) => go("listings", { status, q: v }))),
    list.length ? h("div", { class: "list" }, list.map(card)) : empty(t("no_listings")), pager(page, list.length, (p) => go("listings", { status, q: text, page: p }))];
}

// ------------------------------------------------------------------ Signalements, personnes, commandes
async function reports(q) {
  const page = Number(q.get("page") ?? 0); const list = await rpc("admin_reports", { page });
  return [list.length ? h("div", { class: "list" }, list.map((r) => h("article", { class: "card" }, h("div", { class: "row" }, tag(t(`r_${r.reason}`), "bad"), h("small", {}, `${t(`about_${r.target}`)} · ${date(r.createdAt)} · ${t("by")} `, h("bdi", {}, r.reporter))), h("h2", {}, h("bdi", {}, r.label || "—")), r.details && h("p", {}, h("bdi", {}, r.details)),
    h("div", { class: "row" }, r.label && h("button", { onclick: () => (r.target === "LISTING" ? go("listings", { q: r.label }) : go("users", { q: r.label })) }, t(r.target === "LISTING" ? "see_listing" : "see_user")),
      h("button", { class: "main", onclick: () => form(t("close_report"), field(t("resolution"), h("textarea", { name: "r", rows: 3, required: true, maxlength: 500 })), async (d) => { await rpc("admin_resolve", { id: r.id, resolution: d.get("r").trim() }); show(); }) }, t("close_report")))))) : empty(t("no_reports")), pager(page, list.length, (p) => go("reports", { page: p }))];
}
async function users(q) {
  const text = q.get("q") ?? ""; const page = Number(q.get("page") ?? 0); const list = await rpc("admin_users", { q: text, page }); const rank = ["USER", "SUPPORT", "MODERATOR", "ADMIN", "SUPERADMIN"]; const me = userId();
  const card = (u) => { const below = u.id !== me && rank.indexOf(u.role) < rank.indexOf(rights.role);
    return h("article", { class: "card item flat" }, h("div", { class: "body" }, h("div", { class: "row" }, h("h2", {}, h("bdi", {}, u.name || "—")), u.verified && tag(t("verified"), "ok"), u.suspended && tag(t("suspended"), "bad"), u.role !== "USER" && tag(t(`role_${u.role}`)), u.reports > 0 && tag(`${num(u.reports)} ${t("s_reports")}`, "bad")),
      h("small", {}, h("bdi", {}, u.email)), h("small", {}, `${num(u.listings)} ${t("listings")} · ${t("created")} ${date(u.createdAt)} · ${t("last_seen")} ${date(u.lastSeen)}`), u.reason && h("p", { class: "notice" }, h("bdi", {}, u.reason)),
      h("div", { class: "row" }, can("USERS_SUSPEND") && below && (u.suspended ? h("button", { class: "main", onclick: () => confirm(`${t("reactivate")} : ${u.name}`, t("reactivate_body"), async () => { await rpc("admin_suspend", { id: u.id, suspended: false }); show(); }, false) }, t("reactivate"))
          : h("button", { class: "danger", onclick: () => askReason(`${t("suspend")} : ${u.name}`, t("suspend_body"), async (r) => { await rpc("admin_suspend", { id: u.id, suspended: true, reason: r }); show(); }) }, t("suspend"))),
        can("USERS_VERIFY") && h("button", { onclick: () => confirm(`${t(u.verified ? "unverify" : "verify")} : ${u.name}`, t("verify_body"), async () => { await rpc("admin_verify", { id: u.id, verified: !u.verified }); show(); }, false) }, t(u.verified ? "unverify" : "verify")),
        can("ROLES") && below && h("button", { onclick: () => form(`${t("role")} : ${u.name}`, choice(["USER", "SUPPORT", "MODERATOR", "ADMIN"].map((r) => [r, t(`role_${r}`)]), u.role, { name: "role", "aria-label": t("role") }), async (d) => { await rpc("admin_set_role", { id: u.id, role: d.get("role") }); show(); }) }, t("role"))))); };
  return [search(text, (v) => go("users", { q: v })), list.length ? h("div", { class: "list" }, list.map(card)) : empty(t("no_users")), pager(page, list.length, (p) => go("users", { q: text, page: p }))];
}
async function orders(q) {
  const status = q.get("status") ?? ""; const page = Number(q.get("page") ?? 0); const list = await rpc("admin_orders", { status: status || null, page });
  const settle = (o, to) => h("button", { onclick: () => askReason(`${t(to === "RECEIVED" ? "settle_received" : "settle_cancelled")} : ${o.title}`, t("settle_body"), async (r) => { await rpc("admin_settle", { id: o.id, status: to, note: r }); show(); }, false) }, t(to === "RECEIVED" ? "settle_received" : "settle_cancelled"));
  return [h("small", {}, t("accepted_note")), tabs([["", t("all")], ...["DISPUTED", "PLACED", "CONFIRMED", "SHIPPED", "RECEIVED", "CANCELLED"].map((s) => [s, t(`o_${s}`)])], status, (s) => go("orders", { status: s })),
    list.length ? h("div", { class: "list" }, list.map((o) => h("article", { class: "card" }, h("div", { class: "row" }, tag(t(`o_${o.status}`), o.status === "DISPUTED" ? "bad" : o.status === "RECEIVED" ? "ok" : ""), h("small", {}, date(o.updatedAt))), h("h2", {}, h("bdi", {}, o.title)),
      h("p", {}, `${t("buyer")} : `, h("bdi", {}, o.buyer || "—"), ` · ${t("seller")} : `, h("bdi", {}, o.seller || "—"), ` · ${t("quantity")} : ${num(o.quantity)} · ${t("total")} : ${money(o.totalMillimes)}`), o.events.filter((e) => e.note).map((e) => h("p", { class: "notice" }, h("bdi", {}, e.note))), o.status === "DISPUTED" && h("div", { class: "row" }, settle(o, "RECEIVED"), settle(o, "CANCELLED"))))) : empty(t("no_orders")), pager(page, list.length, (p) => go("orders", { status, page: p }))];
}

// ------------------------------------------------------------------ Catégories, publicités
async function categories() {
  const [cat, tops, subs] = await Promise.all([rpc("catalog"), table("categories?select=id,position&order=position"), table("subcategories?select=category_id,id,position&limit=1000")]);
  const position = (id, sub) => (sub ? subs.find((s) => s.category_id === id && s.id === sub) : tops.find((c) => c.id === id))?.position ?? 999;
  const edit = (c, parent) => form(c ? `${t("edit")} : ${name(c.name)}` : t(parent ? "new_subcategory" : "new_category"), [h("div", { class: "fields" }, !c && field(t("code_id"), h("input", { name: "id", required: true, pattern: "[a-z0-9_]{2,30}", dir: "ltr" }), "wide"),
      ["fr", "ar", "en"].map((l) => field(t(`name_${l}`), h("input", { name: l, required: true, maxlength: 60, value: c?.name[l] ?? "", dir: l === "ar" ? "rtl" : "ltr" }))), field(t("position"), h("input", { name: "position", type: "number", min: 0, max: 999, value: c ? position(parent ?? c.id, parent && c.id) : 100 }))),
      h("details", {}, h("summary", {}, t("attributes")), h("div", { class: "fields" }, cat.attributes.map((a) => h("label", { class: "check" }, h("input", { type: "checkbox", name: "attributes", value: a.id, checked: c?.attributes?.includes(a.id) ?? false }), h("span", {}, name(a.name ?? a.label)))))),
      h("label", { class: "check" }, h("input", { type: "checkbox", name: "hidden", checked: c?.hidden ?? false }), h("span", {}, t("hidden")))],
    async (d) => { await rpc("admin_save_category", { id: parent ?? c?.id ?? d.get("id"), ...(parent && { subId: c?.id ?? d.get("id") }), name: { fr: d.get("fr").trim(), ar: d.get("ar").trim(), en: d.get("en").trim() }, attributes: d.getAll("attributes"), position: Number(d.get("position")), hidden: d.has("hidden") }); show(); });
  return [h("div", {}, h("button", { class: "main", onclick: () => edit(null) }, t("new_category"))), h("div", { class: "list" }, cat.categories.map((c) => h("article", { class: "card" }, h("div", { class: "row between" }, h("div", { class: "row" }, h("h2", {}, name(c.name)), c.hidden && tag(t("hidden_tag"), "bad"), h("small", {}, `${num(c.subcategories.length)} ${t("sub_count")}`)), h("button", { "aria-label": `${t("edit")} ${name(c.name)}`, onclick: () => edit(c) }, t("edit"))),
    h("details", {}, h("summary", {}, t("sub_count")), h("table", {}, h("tbody", {}, c.subcategories.map((s) => h("tr", {}, h("td", {}, name(s.name), " ", s.hidden && tag(t("hidden_tag"), "bad")), h("td", { class: "num" }, h("button", { class: "link", onclick: () => edit(s, c.id) }, t("edit"))))))), h("button", { onclick: () => edit(null, c.id) }, t("new_subcategory"))))))];
}
/** Réduit l'image dans le navigateur, comme l'application : WebP, deux tailles. */
async function shrink(file, side, quality) {
  const image = await createImageBitmap(file); const k = Math.min(1, side / Math.max(image.width, image.height)); const c = h("canvas", { width: Math.round(image.width * k), height: Math.round(image.height * k) }); c.getContext("2d").drawImage(image, 0, 0, c.width, c.height);
  const blob = await new Promise((r) => c.toBlob(r, "image/webp", quality)); if (blob?.type !== "image/webp") throw new Error("webp"); return blob;
}
async function ads() {
  const [list, places, cat] = await Promise.all([rpc("admin_ads"), table("governorates?select=id,name_fr,name_ar"), rpc("catalog")]); const now = Date.now();
  const local = (ms) => { const d = new Date(ms); return new Date(ms - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16); };
  const edit = (a) => form(a ? `${t("edit")} : ${a.title}` : t("new_ad"), [h("p", { class: "soft" }, t("ad_note")), h("div", { class: "fields" }, field(t("title"), h("input", { name: "title", required: true, maxlength: 80, value: a?.title ?? "" }), "wide"), field(t("text"), h("textarea", { name: "body", rows: 2, maxlength: 200, value: a?.body ?? "" }), "wide"), field(t("link"), h("input", { name: "url", type: "url", pattern: "https://.*", value: a?.url ?? "", dir: "ltr" }), "wide"),
      field(t("picture"), h("input", { name: "file", type: "file", accept: "image/*" }), "wide"), field(t("category"), choice([["", t("all")], ...cat.categories.map((c) => [c.id, name(c.name)])], a?.category, { name: "category" })), field(t("region"), choice([["", t("everywhere")], ...places.map((g) => [g.id, g[`name_${lang}`]])], a?.governorate, { name: "governorate" })),
      field(t("starts"), h("input", { name: "starts", type: "datetime-local", required: true, value: local(a?.startsAt ?? now) })), field(t("ends"), h("input", { name: "ends", type: "datetime-local", required: true, value: local(a?.endsAt ?? now + 30 * 86400000) })))],
    async (d) => {
      let media = a?.media ?? null; const file = d.get("file");
      if (file?.size) { media = `${userId()}/${crypto.randomUUID()}`; let parts; try { parts = [["hd", await shrink(file, 1280, .8)], ["t", await shrink(file, 480, .7)]]; } catch { throw Object.assign(new Failure("webp"), { code: "webp" }); } for (const [size, blob] of parts) await upload(`${media}/${size}.webp`, blob); }
      await rpc("admin_save_ad", { ...(a && { id: a.id }), title: d.get("title"), body: d.get("body"), url: d.get("url"), media, category: d.get("category"), governorate: d.get("governorate"), startsAt: new Date(d.get("starts")).getTime(), endsAt: new Date(d.get("ends")).getTime(), active: a?.active ?? true }); show(); });
  return [h("p", { class: "soft" }, t("ad_note")), h("div", {}, h("button", { class: "main", onclick: () => edit(null) }, t("new_ad"))),
    list.length ? h("div", { class: "list" }, list.map((a) => h("article", { class: `card item ${a.media ? "" : "flat"}` }, a.media && h("img", { class: "photo", src: photo(a.media), alt: "" }), h("div", { class: "body" }, h("div", { class: "row" }, h("h2", {}, h("bdi", {}, a.title)), !a.active ? tag(t("stopped"), "bad") : a.endsAt < now ? tag(t("over")) : a.startsAt > now ? tag(t("planned")) : tag(t("running"), "ok")), a.body && h("p", {}, h("bdi", {}, a.body)), a.url && h("small", {}, h("bdi", {}, a.url)),
      h("small", {}, `${date(a.startsAt)} → ${date(a.endsAt)} · ${num(a.views)} ${t("views")} · ${num(a.clicks)} ${t("clicks")}`), h("div", { class: "row" }, h("button", { onclick: () => edit(a) }, t("edit")), h("button", { class: a.active ? "danger" : "", onclick: async (e) => again(await act(e.target, () => rpc("admin_save_ad", { ...a, active: !a.active }))) }, t(a.active ? "stop" : "restart"))))))) : empty(t("no_ads"))];
}

// ------------------------------------------------------------------ Réglages, rôles, journal, export
async function settings() {
  const s = await rpc("admin_settings"); const groups = [["announcement", "moderate_all"], ["listing_days", "max_listings", "max_photos"], ["photo_side", "photo_quality", "photo_max_kb", "video_enabled"], ["quota_database_mb", "quota_storage_mb", "quota_mau"]]; const error = h("p", { class: "notice bad", role: "alert", hidden: true }); const save = h("button", { class: "main", type: "submit" }, t("save"));
  const control = (k) => (k === "moderate_all" || k === "video_enabled" ? h("label", { class: "check wide" }, h("input", { type: "checkbox", name: k, checked: s[k] === "1" }), h("span", {}, t(`set_${k}`))) : k === "announcement" ? field(t(`set_${k}`), h("textarea", { name: k, rows: 2, maxlength: 300, value: s[k] }), "wide") : field(t(`set_${k}`), h("input", { name: k, type: "number", required: true, min: 1, value: s[k] })));
  const f = h("form", { class: "list" }, groups.map((g) => h("div", { class: "card" }, h("div", { class: "fields" }, g.map(control)), g.includes("video_enabled") && h("small", {}, t("video_note")), g.includes("quota_mau") && h("small", {}, t("set_quota_help")))), error, h("div", {}, save));
  f.addEventListener("submit", async (e) => { e.preventDefault(); error.hidden = true; save.disabled = true; const d = new FormData(f); const next = Object.fromEntries(groups.flat().map((k) => [k, k === "moderate_all" || k === "video_enabled" ? (d.has(k) ? "1" : "0") : d.get(k).trim()]).filter(([k, v]) => v !== s[k]));
    try { if (Object.keys(next).length) await rpc("admin_save_settings", next); toast(t("done")); show(); } catch (x) { error.textContent = failure(x); error.hidden = false; save.disabled = false; } });
  return f;
}
async function roles() {
  const m = await rpc("admin_roles_matrix"); const names = ["SUPPORT", "MODERATOR", "ADMIN"]; const all = ["STATS", "LISTINGS_READ", "USERS_READ", "REPORTS", "LISTINGS_MODERATE", "USERS_SUSPEND", "LISTINGS_PROMOTE", "USERS_VERIFY", "ORDERS", "AUDIT", "EXPORT", "CATEGORIES", "ADS", "SETTINGS"]; const box = {};
  const body = all.map((p) => h("tr", {}, h("td", {}, t(`p_${p}`)), names.map((r) => { const i = h("input", { type: "checkbox", checked: m[r].includes(p), "aria-label": `${t(`role_${r}`)} : ${t(`p_${p}`)}` }); (box[r] ??= {})[p] = i; return h("td", {}, i); })));
  return [h("p", { class: "soft" }, t("roles_help")), grid(["", ...names.map((r) => t(`role_${r}`))], body), h("div", {}, h("button", { class: "main", onclick: async (e) => again(await act(e.target, async () => { for (const r of names) { const next = all.filter((p) => box[r][p].checked); if (next.length !== m[r].length || next.some((p) => !m[r].includes(p))) await rpc("admin_set_permissions", { role: r, permissions: next }); } })) }, t("save")))];
}
async function audit(q) {
  const page = Number(q.get("page") ?? 0); const list = await rpc("admin_audit", { page });
  return [list.length ? grid([t("when"), t("who"), t("what"), t("details")], list.map((a) => h("tr", {}, h("td", {}, date(a.at)), h("td", {}, h("bdi", {}, a.actor || "—")), h("td", {}, h("code", { dir: "ltr" }, a.action)), h("td", { class: "wrap" }, h("bdi", {}, a.details || a.target))))) : empty(t("no_audit")), pager(page, list.length, (p) => go("audit", { page: p }))];
}
async function exports_() {
  const save = (what) => async (e) => { await act(e.target, async () => { const rows = await rpc("admin_export", { what }); if (!rows.length) { toast(t("no_rows")); return; } download(`tunisoum-${what}-${new Date().toISOString().slice(0, 10)}.csv`, csv(rows)); }, null); };
  return h("div", { class: "card" }, h("p", {}, t("export_help")), h("div", { class: "row" }, ["users", "listings", "orders"].map((w) => h("button", { onclick: save(w) }, t(w)))));
}

start();
