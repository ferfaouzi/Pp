#!/usr/bin/env bash
# Refuse une migration déjà publiée puis modifiée, et toute instruction qui efface des données sans accord écrit dans le fichier.
# usage : tools/ci/check_migrations.sh [commit de comparaison]
set -euo pipefail; base=${1:-}; bad=0; dir=supabase/migrations
if [ -n "$base" ] && git cat-file -e "$base^{commit}" 2>/dev/null; then
  while read -r state file _; do [ "$state" = A ] || { echo "::error file=$file::Migration déjà publiée puis modifiée ($state). Écrivez une nouvelle migration."; bad=1; }; done < <(git diff --name-status "$base" HEAD -- "$dir")
fi
# Les suppressions faites à l'intérieur d'une fonction ne s'exécutent pas pendant la migration.
for f in "$dir"/*.sql; do
  grep -q '^-- PERTE DE DONNÉES ACCEPTÉE : ' "$f" && continue
  if perl -0pe 's/\$(\w*)\$.*?\$\1\$//gs; s/--[^\n]*//g' "$f" | grep -niE '\b(drop +(table|schema|column|type)|truncate|delete +from|alter +table .* drop)\b'; then echo "::error file=$f::Cette migration efface des données. Ajoutez « -- PERTE DE DONNÉES ACCEPTÉE : raison » si c'est voulu."; bad=1; fi
done
[ "$(ls $dir/*.sql | xargs -n1 basename | cut -d_ -f1 | sort | uniq -d | wc -l)" = 0 ] || { echo "::error::Deux migrations ont la même date."; bad=1; }
[ $bad = 0 ] && echo "$(ls $dir/*.sql | wc -l) migrations contrôlées"; exit $bad
