// Accès à Supabase avec la seule clé publique. Tous les droits sont vérifiés dans la base : cette page n'en a aucun.
import { SUPABASE_URL, SUPABASE_KEY } from "./config.js";

export class Failure extends Error { constructor(code, details = "", status = 0) { super(code); this.code = code; this.details = details; this.status = status; } }
const STORE = "tunisoum-admin";
// Gardée pour cet onglet seulement : fermer l'onglet ferme la session sur cet ordinateur.
let session = JSON.parse(sessionStorage.getItem(STORE) ?? "null"); let renewing = null; let onLost = () => {};
const keep = (s) => { session = s; if (s) sessionStorage.setItem(STORE, JSON.stringify(s)); else sessionStorage.removeItem(STORE); };
export const signedIn = () => session !== null;
export const lost = (f) => { onLost = f; };
export const configured = SUPABASE_URL !== "" && SUPABASE_KEY.startsWith("sb_publishable_");

async function http(path, { method = "GET", body, token, type } = {}) {
  let r;
  try {
    r = await fetch(SUPABASE_URL + path, { method, cache: "no-store", headers: { apikey: SUPABASE_KEY, ...(token && { Authorization: `Bearer ${token}` }), ...(body !== undefined && { "Content-Type": type ?? "application/json" }) }, body: body === undefined || type ? body : JSON.stringify(body) });
  } catch { throw new Failure("offline"); }
  const text = await r.text(); let json = null; try { json = text ? JSON.parse(text) : null; } catch { /* réponse illisible : traitée comme une panne */ }
  if (r.ok) return json;
  throw new Failure(json?.code?.startsWith?.("PT") ? json.message : json?.error_code ?? "server", json?.details ?? "", r.status);
}
const take = (t) => keep({ access: t.access_token, refresh: t.refresh_token, email: t.user?.email ?? session?.email ?? "" });
export const email = () => session?.email ?? "";
export async function signIn(mail, password) { take(await http("/auth/v1/token?grant_type=password", { method: "POST", body: { email: mail, password } })); }
export async function signOut() { const s = session; keep(null); if (s) await http("/auth/v1/logout?scope=local", { method: "POST", token: s.access }).catch(() => {}); }

/** Un seul renouvellement à la fois : le jeton de renouvellement ne sert qu'une fois. */
function renew() {
  renewing ??= http("/auth/v1/token?grant_type=refresh_token", { method: "POST", body: { refresh_token: session.refresh } }).then(take).finally(() => { renewing = null; });
  return renewing;
}
async function call(path, options = {}) {
  if (!session) throw new Failure("signed_out", "", 401);
  const used = session.access;
  try { return await http(path, { ...options, token: used }); } catch (e) {
    if (e.status !== 401) throw e;
    try { if (session && session.access === used) await renew(); return await http(path, { ...options, token: session?.access }); } catch (x) {
      if (x.code === "offline") throw x;
      keep(null); onLost(); throw new Failure("signed_out", "", 401);
    }
  }
}
export const rpc = (name, body = {}) => call(`/rest/v1/rpc/${name}`, { method: "POST", body });
export const table = (path) => call(`/rest/v1/${path}`);
export const photo = (path, size = "t") => `${SUPABASE_URL}/storage/v1/object/public/photos/${path}/${size}.webp`;
export const upload = (path, blob) => call(`/storage/v1/object/photos/${path}`, { method: "POST", body: blob, type: "image/webp" });
export const remove = (bucket, prefixes) => call(`/storage/v1/object/${bucket}`, { method: "DELETE", body: { prefixes } });
export const userId = () => JSON.parse(atob(session.access.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))).sub;
