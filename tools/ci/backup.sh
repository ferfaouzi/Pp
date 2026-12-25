#!/usr/bin/env bash
# Sauvegarde chiffrée des données (comptes, annonces, messages, commandes, réglages). Les photos n'y sont pas.
# usage : BACKUP_PASSPHRASE=… tools/ci/backup.sh sortie.sql.gpg [référence du projet]   (sans référence : base locale)
set -euo pipefail
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE manque : une sauvegarde contient des données personnelles et ne sort jamais en clair}"
# Un espace ou un retour à la ligne collé par mégarde ne doit pas changer la phrase.
BACKUP_PASSPHRASE=$(sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' <<<"$BACKUP_PASSPHRASE")
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
supabase db dump ${2:+--remote="$2"} --data-only --use-copy -s public,app,auth -f "$work/data.sql"
grep -q '^COPY "public"."profiles"' "$work/data.sql" || { echo "Sauvegarde incomplète : arrêt." >&2; exit 1; }
gpg --batch --yes --pinentry-mode loopback --passphrase-fd 3 --symmetric --cipher-algo AES256 -o "$1" "$work/data.sql" 3<<<"$BACKUP_PASSPHRASE"
echo "Sauvegarde chiffrée : $1 ($(du -h "$1" | cut -f1))"
