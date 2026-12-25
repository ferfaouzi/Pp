// Prépare le dossier publié : copie public/, écrit config.js avec la clé PUBLIQUE et les en-têtes de sécurité. Aucune dépendance.
import { cpSync, existsSync, rmSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const here = (p) => fileURLToPath(new URL(p, import.meta.url));
const url = (process.env.SUPABASE_URL ?? "").trim().replace(/\/+$/, ""); const key = (process.env.SUPABASE_PUBLISHABLE_KEY ?? "").trim(); const local = /^http:\/\/(127\.0\.0\.1|localhost)(:\d+)?$/.test(url);
const stop = (m) => { console.error(m); process.exit(1); };
if (!url && !key) { if (process.env.REQUIRE_CONFIG === "1") stop("SUPABASE_URL et SUPABASE_PUBLISHABLE_KEY sont obligatoires pour publier."); console.warn("Sans SUPABASE_URL ni SUPABASE_PUBLISHABLE_KEY : la page s'ouvrira mais dira qu'elle n'est pas reliée."); }
else {
  if (!local && !/^https:\/\/[a-z0-9.-]+$/.test(url)) stop("SUPABASE_URL doit ressembler à https://votre-projet.supabase.co");
  if (local && process.env.REQUIRE_CONFIG === "1") stop("Une adresse locale ne peut pas être publiée.");
  if (!/^sb_publishable_[A-Za-z0-9_-]+$/.test(key)) stop("SUPABASE_PUBLISHABLE_KEY doit commencer par sb_publishable_. Une clé secrète ne doit jamais arriver ici.");
}
const out = process.argv[2] ?? here("dist"); if (existsSync(out)) rmSync(out, { recursive: true }); cpSync(here("public"), out, { recursive: true });
writeFileSync(`${out}/config.js`, `export const SUPABASE_URL = ${JSON.stringify(url)};\nexport const SUPABASE_KEY = ${JSON.stringify(key)};\n`);
const policy = ["default-src 'none'", "script-src 'self'", "style-src 'self'", "font-src 'self'", `img-src 'self' ${url}`.trim(), `connect-src ${url || "'none'"}`, "base-uri 'none'", "form-action 'none'", "frame-ancestors 'none'"].join("; ");
writeFileSync(`${out}/_headers`, `/*\n  Content-Security-Policy: ${policy}\n  Strict-Transport-Security: max-age=31536000\n  X-Content-Type-Options: nosniff\n  X-Frame-Options: DENY\n  Referrer-Policy: no-referrer\n  Permissions-Policy: camera=(), microphone=(), geolocation=(), payment=()\n  Cross-Origin-Opener-Policy: same-origin\n  X-Robots-Tag: noindex\n  Cache-Control: no-cache\n`);
console.log(`Tableau de bord prêt dans ${out}`);
