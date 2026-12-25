// Réglages envoyés au projet en ligne : les mêmes qu'en local, moins ce que l'offre gratuite refuse.
// Depuis juin 2026, Supabase ne laisse plus changer les modèles d'e-mail d'un projet gratuit sans serveur d'e-mail (SMTP) à soi.
import { cpSync, readFileSync, writeFileSync } from "node:fs";
const out = process.argv[2]; if (!out) { console.error("usage : node tools/ci/deploy_config.mjs dossier"); process.exit(1); }
const config = JSON.parse(readFileSync("supabase/config.jsonc", "utf8").replace(/^\s*\/\/.*$/gm, ""));
cpSync("supabase/templates", `${out}/supabase/templates`, { recursive: true }); cpSync("supabase/migrations", `${out}/supabase/migrations`, { recursive: true });
delete config.auth.site_url; delete config.auth.additional_redirect_urls; if (process.env.SMTP_READY !== "1") delete config.auth.email.template;
writeFileSync(`${out}/supabase/config.jsonc`, JSON.stringify({ $schema: config.$schema, project_id: config.project_id, api: { enabled: true, schemas: config.api.schemas, extra_search_path: config.api.extra_search_path, max_rows: config.api.max_rows }, storage: { enabled: true, file_size_limit: config.storage.file_size_limit }, auth: config.auth }, null, 2));
