// Outils des essais : tout passe par l'API publique, comme un vrai téléphone. Sans dépendance.
import { execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";

export const URL_ = process.env.SUPABASE_URL ?? "http://127.0.0.1:54321";
export const KEY = process.env.SUPABASE_PUBLISHABLE_KEY;
const DB = process.env.SUPABASE_DB_URL ?? "postgresql://postgres:postgres@127.0.0.1:54322/postgres";
if (!KEY) throw new Error("SUPABASE_PUBLISHABLE_KEY manque (voir « supabase status »).");
if (!/127\.0\.0\.1|localhost/.test(URL_ + DB)) throw new Error("Ces essais créent et effacent des comptes : jamais sur la base en ligne.");
export const uuid = randomUUID;
export const sql = (q) => execFileSync("psql", [DB, "-v", "ON_ERROR_STOP=1", "-qAt", "-c", q], { encoding: "utf8" }).trim();

async function send(path, { method = "GET", token, body, headers = {} } = {}) {
  const r = await fetch(URL_ + path, { method, headers: { apikey: KEY, ...(token && { Authorization: `Bearer ${token}` }), ...(body !== undefined && !(body instanceof Uint8Array) && { "Content-Type": "application/json" }), ...headers }, body: body === undefined || body instanceof Uint8Array ? body : JSON.stringify(body) });
  const text = await r.text(); let json = null; try { json = text ? JSON.parse(text) : null; } catch { json = text; }
  return { status: r.status, json, code: json?.message ?? json?.error_code, details: json?.details };
}

export class Person {
  constructor(name = "") { this.name = name; }
  async signUp() { this.email = `t-${uuid()}@example.test`; this.password = "Essai12345"; const r = await send("/auth/v1/signup", { method: "POST", body: { email: this.email, password: this.password, data: { name: this.name } } }); if (r.status !== 200) throw new Error(JSON.stringify(r)); this.take(r); return this; }
  take(r) { this.token = r.json.access_token; this.refresh = r.json.refresh_token; this.id = r.json.user.id; }
  signIn(password = this.password) { return send("/auth/v1/token?grant_type=password", { method: "POST", body: { email: this.email, password } }); }
  renew() { return send("/auth/v1/token?grant_type=refresh_token", { method: "POST", body: { refresh_token: this.refresh } }); }
  rpc(fn, body = {}) { return send(`/rest/v1/rpc/${fn}`, { method: "POST", token: this.token, body }); }
  async ok(fn, body) { const r = await this.rpc(fn, body); if (r.status >= 300) throw new Error(`${fn} : ${r.status} ${JSON.stringify(r.json)}`); return r.json; }
  table(path, method = "GET", body, prefer = "return=representation") { return send(`/rest/v1/${path}`, { method, token: this.token, body, headers: { Prefer: prefer } }); }
  upload(bucket, name, bytes = WEBP, type = "image/webp", headers = {}) { return send(`/storage/v1/object/${bucket}/${name}`, { method: "POST", token: this.token, body: bytes, headers: { "Content-Type": type, ...headers } }); }
  read(bucket, name) { return send(`/storage/v1/object/authenticated/${bucket}/${name}`, { token: this.token }); }
  remove(bucket, names) { return send(`/storage/v1/object/${bucket}`, { method: "DELETE", token: this.token, body: { prefixes: names } }); }
  async photo(bucket = "photos") { const path = `${this.id}/${uuid()}`; for (const s of ["hd", "t"]) { const r = await this.upload(bucket, `${path}/${s}.webp`); if (r.status !== 200) throw new Error(JSON.stringify(r)); } return path; }
  listing(extra = {}) {
    return { id: uuid(), version: Date.now(), baseVersion: 0, kind: "SELL", title: "Moteur électrique triphasé 3 kW", description: "Moteur en bon état, essayé.", categoryId: "industry", subcategoryId: "", brand: "", model: "", reference: "", condition: "GOOD", priceMode: "NEGOTIABLE", saleMode: "BOTH", priceMillimes: 500000,
      tiers: [{ minQty: 5, unitMillimes: 460000 }], unit: "PIECE", quantity: 10, minQuantity: 1, governorate: "sousse", delegation: "", city: "", delivery: true, warranty: "", defects: "", attributes: {}, sellerName: this.name || "Vendeur", phone: "", whatsapp: "", showPhone: false, media: [], ...extra };
  }
  async sell(extra) { const l = this.listing(extra); await this.ok("publish_listing", l); return l; }
}
export const visitor = new Person("visiteur");
export const WEBP = Uint8Array.from(Buffer.from("UklGRhoAAABXRUJQVlA4TA0AAAAvAAAAEAcQERGIiP4HAA==", "base64"));
export async function admin(role = "SUPERADMIN") { const p = await new Person("Équipe " + role).signUp(); sql(`insert into public.admin_roles (user_id, role) values ('${p.id}', '${role}')`); return p; }
export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
