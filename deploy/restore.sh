#!/bin/sh
# Remet une sauvegarde dans une base VIDE. Usage : restore.sh tunisoum-DATE.dump   (le fichier .media.tgz est pris à côté)
set -eu
dump=${1:?fichier .dump}; media=${dump%.dump}.media.tgz; test -f "$media"
n=$(psql "${TUNISOUM_PG:?}" -Atc "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public'")
test "$n" = 0 || { echo "La base n'est pas vide : rien n'a été modifié." >&2; exit 1; }
mkdir -p "${TUNISOUM_MEDIA_DIR:?}"
test -z "$(ls -A "$TUNISOUM_MEDIA_DIR")" || { echo "Le dossier des photos n'est pas vide : rien n'a été modifié." >&2; exit 1; }
pg_restore --no-owner --exit-on-error --single-transaction --dbname="$TUNISOUM_PG" "$dump"; tar -xzf "$media" -C "$TUNISOUM_MEDIA_DIR"
echo "Restauré."
