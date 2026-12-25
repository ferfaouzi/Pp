// Petites briques d'affichage. Tout texte venu de la base passe par textContent : une annonce ne peut pas injecter de code.
import { t, lang, rtl, failure } from "./i18n.js";

export function h(tag, props = {}, ...kids) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props ?? {})) {
    if (v === undefined || v === null || v === false) continue;
    if (k.startsWith("on")) e.addEventListener(k.slice(2), v); else if (k === "class") e.className = v; else if (k === "value" || k === "checked") e[k] = v; else e.setAttribute(k, v === true ? "" : v);
  }
  e.append(...kids.flat(3).filter((x) => x !== null && x !== undefined && x !== false).map((x) => (x instanceof Node ? x : String(x)))); return e;
}
const svg = (tag, props, ...kids) => { const e = document.createElementNS("http://www.w3.org/2000/svg", tag); for (const [k, v] of Object.entries(props)) e.setAttribute(k, v); e.append(...kids); return e; };

const locale = () => (rtl() ? "ar-TN-u-nu-latn" : "fr-TN");
export const num = (n, digits = 0) => new Intl.NumberFormat(locale(), { maximumFractionDigits: digits }).format(n ?? 0);
export const money = (m) => (m === null || m === undefined ? "—" : `\u2066${new Intl.NumberFormat("fr-TN", { minimumFractionDigits: 3 }).format(m / 1000)} DT\u2069`);
export const date = (ms) => (ms ? new Intl.DateTimeFormat(locale(), { dateStyle: "medium", timeStyle: "short", hourCycle: "h23", timeZone: "Africa/Tunis" }).format(ms) : "—");
export const day = (d) => new Intl.DateTimeFormat(locale(), { day: "numeric", month: "short", timeZone: "UTC" }).format(new Date(d));
export const bytes = (b) => (b >= 1048576 ? `${num(b / 1048576, 1)} ${t("mb")}` : `${num(b / 1024)} ${t("kb")}`);

let timer;
export function toast(text) { document.querySelector(".toast")?.remove(); const e = h("div", { class: "toast", role: "status" }, text); document.body.append(e); clearTimeout(timer); timer = setTimeout(() => e.remove(), 4500); }
export const tag = (text, kind = "") => h("span", { class: `tag ${kind}` }, text);
export const empty = (text) => h("p", { class: "empty" }, text);
export const field = (label, control, cls) => h("label", { class: cls }, h("b", {}, label), control);
export const choice = (options, value, props = {}) => { const s = h("select", props, options.map(([v, text]) => h("option", { value: v }, text))); s.value = value ?? ""; return s; };

/** Une action : bouton bloqué pendant l'envoi, message seulement après la réponse du serveur. */
export async function act(button, work, done = t("done")) {
  if (button) button.disabled = true;
  try { const r = await work(); if (done) toast(done); return r ?? true; } catch (e) { toast(failure(e)); return false; } finally { if (button) button.disabled = false; }
}
/** Fenêtre avec un formulaire. `save` reçoit les champs ; la fenêtre reste ouverte si le serveur refuse. */
export function form(title, content, save, { ok = t("save"), danger = false } = {}) {
  const error = h("p", { class: "notice bad", role: "alert", hidden: true }); const submit = h("button", { class: danger ? "danger" : "main", type: "submit" }, ok);
  const f = h("form", { method: "dialog" }, h("h2", {}, title), content, error, h("div", { class: "row" }, submit, h("button", { type: "button", class: "link", onclick: () => d.close() }, t("cancel"))));
  const d = h("dialog", { "aria-label": title, onclose: () => d.remove() }, f);
  f.addEventListener("submit", async (e) => { e.preventDefault(); submit.disabled = true; error.hidden = true; try { await save(new FormData(f)); d.close(); toast(t("done")); } catch (x) { error.textContent = failure(x); error.hidden = false; } finally { submit.disabled = false; } });
  document.body.append(d); d.showModal(); return d;
}
export const askReason = (title, body, save, danger = true) => form(title, [body && h("p", { class: "soft" }, body), field(t("reason"), h("textarea", { name: "reason", rows: 3, maxlength: 300, required: true }))], (d) => save(d.get("reason").trim()), { ok: t("confirm"), danger });
export const confirm = (title, body, save, danger = true) => form(title, h("p", {}, body), save, { ok: t("confirm"), danger });

/** Jauge d'un quota : couleur, et toujours le pourcentage et l'état écrits. */
export function meter(label, used, limit, show) {
  const pct = limit > 0 ? (used * 100) / limit : 0; const level = [[95, "critical"], [90, "serious"], [75, "warn"], [50, "watch"]].find(([n]) => pct >= n)?.[1] ?? "";
  const bar = h("i"); bar.style.width = `${Math.min(pct, 100)}%`;
  return h("div", { class: "meter" }, h("div", { class: "row between" }, h("b", {}, label), h("span", {}, `${show(used)} / ${show(limit)}`)),
    h("div", { class: `track ${level}`, role: "meter", "aria-valuemin": 0, "aria-valuemax": 100, "aria-valuenow": Math.round(pct), "aria-label": label }, bar),
    h("small", {}, `${num(pct, 1)} % · ${level ? "⚠ " : "✓ "}${t(`level_${level || "ok"}`)}`));
}
/** Une seule série, un seul axe : évolution par jour, lisible aussi dans le tableau. */
export function chart(title, rows, key, show) {
  if (rows.length < 2) return h("div", { class: "card" }, h("h3", {}, title), h("p", { class: "soft" }, t("history_soon")));
  const W = 440, H = 170, L = 70, B = 26, T = 12, R = 14; const max = Math.max(...rows.map((r) => r[key]), 1) * 1.15; const x = (i) => L + (i * (W - L - R)) / (rows.length - 1); const y = (v) => H - B - (v * (H - B - T)) / max;
  const cross = svg("line", { class: "cross", y1: T, y2: H - B, visibility: "hidden" }); const dot = svg("circle", { class: "dot", r: 5 }); const tip = h("div", { class: "tip", hidden: true });
  const at = (i) => { dot.setAttribute("cx", x(i)); dot.setAttribute("cy", y(rows[i][key])); }; at(rows.length - 1);
  const picture = svg("svg", { viewBox: `0 0 ${W} ${H}`, role: "img", "aria-label": `${title} : ${show(rows.at(-1)[key])}` },
    ...[0, .5, 1].flatMap((f) => { const v = (max / 1.15) * f; const label = svg("text", { x: L - 8, y: y(v) + 4, "text-anchor": "end" }); label.textContent = show(v); return [svg("line", { class: "grid", x1: L, x2: W - R, y1: y(v), y2: y(v) }), label]; }),
    ...[0, rows.length - 1].map((i) => { const label = svg("text", { x: x(i), y: H - 6, "text-anchor": i ? "end" : "start" }); label.textContent = day(rows[i].day); return label; }),
    cross, svg("path", { class: "line", d: rows.map((r, i) => `${i ? "L" : "M"}${x(i)},${y(r[key])}`).join("") }), dot);
  picture.addEventListener("pointermove", (e) => { const b = picture.getBoundingClientRect(); const i = Math.max(0, Math.min(rows.length - 1, Math.round((((e.clientX - b.left) * W) / b.width - L) / ((W - L - R) / (rows.length - 1)))));
    at(i); cross.setAttribute("x1", x(i)); cross.setAttribute("x2", x(i)); cross.setAttribute("visibility", "visible"); tip.hidden = false; tip.textContent = `${day(rows[i].day)} · ${show(rows[i][key])}`; tip.style.left = `${Math.min(Math.max((x(i) * b.width) / W, 70), b.width - 70)}px`; tip.style.top = `${(y(rows[i][key]) * b.height) / H}px`; });
  picture.addEventListener("pointerleave", () => { at(rows.length - 1); cross.setAttribute("visibility", "hidden"); tip.hidden = true; });
  return h("div", { class: "card" }, h("h3", {}, title), h("div", { class: "chart" }, picture, tip), h("details", {}, h("summary", {}, t("as_table")), h("div", { class: "scroll" }, h("table", {}, h("tbody", {}, rows.map((r) => h("tr", {}, h("td", {}, day(r.day)), h("td", { class: "num" }, show(r[key])))))))));
}
/** Liste paginée par 50, comme la base la donne. */
export function pager(page, count, go) { return h("div", { class: "row" }, page > 0 && h("button", { onclick: () => go(page - 1) }, t("previous")), (page > 0 || count === 50) && h("span", { class: "soft" }, `${t("page")} ${num(page + 1)}`), count === 50 && h("button", { onclick: () => go(page + 1) }, t("next"))); }

/** CSV lisible par un tableur. Un texte qui commence comme une formule est neutralisé. */
export function csv(rows) {
  const cols = Object.keys(rows[0] ?? {}); const cell = (v) => { let s = v === null || v === undefined ? "" : String(v); if (typeof v === "string" && /^[=+\-@\t\r]/.test(s)) s = `'${s}`; return `"${s.replaceAll('"', '""')}"`; };
  return `\ufeff${[cols.map(cell).join(";"), ...rows.map((r) => cols.map((c) => cell(r[c])).join(";"))].join("\r\n")}`;
}
export function download(name, text) { const a = h("a", { href: URL.createObjectURL(new Blob([text], { type: "text/csv;charset=utf-8" })), download: name }); document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 10000); }
export { lang };
