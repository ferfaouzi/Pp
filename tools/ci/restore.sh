#!/usr/bin/env bash
# Remet une sauvegarde dans un projet NEUF dont les migrations sont passées. Refuse une base qui contient déjà des comptes.
# usage : BACKUP_PASSPHRASE=… tools/ci/restore.sh sauvegarde.sql.gpg "postgresql://…"
set -euo pipefail
: "${BACKUP_PASSPHRASE:?BACKUP_PASSPHRASE manque}"; file=$1; db=$2
[ "$(psql "$db" -Atc 'select count(*) from auth.users')" = 0 ] || { echo "Cette base contient déjà des comptes : rien n'a été touché." >&2; exit 1; }
# Un espace ou un retour à la ligne collé par mégarde ne doit pas changer la phrase.
BACKUP_PASSPHRASE=$(sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' <<<"$BACKUP_PASSPHRASE")
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
gpg --batch --quiet --pinentry-mode loopback --passphrase-fd 3 -d -o "$work/data.sql" "$file" 3<<<"$BACKUP_PASSPHRASE"
# Les migrations ont déjà rempli les listes de référence : la sauvegarde les remplace. Tout passe, ou rien ne change.
{ echo "do \$\$ declare t text; begin for t in select format('%I.%I', schemaname, tablename) from pg_tables where schemaname in ('public', 'app') loop execute 'truncate ' || t || ' cascade'; end loop; end \$\$;"; cat "$work/data.sql"; } > "$work/all.sql"
PGOPTIONS="-c client_min_messages=warning" psql "$db" -v ON_ERROR_STOP=1 -q --single-transaction -f "$work/all.sql" > /dev/null
echo "Restauré : $(psql "$db" -Atc 'select (select count(*) from auth.users) || $$ comptes, $$ || (select count(*) from public.listings) || $$ annonces$$')"
