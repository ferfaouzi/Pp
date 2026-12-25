#!/bin/sh
# Sauvegarde la base et les photos. Usage : backup.sh DOSSIER   (à lancer chaque nuit par cron, et à copier hors du serveur)
# Variables : TUNISOUM_PG (adresse libpq, ex. postgresql://tunisoum@localhost/tunisoum), TUNISOUM_MEDIA_DIR, KEEP_DAYS (14).
set -eu
out=${1:?dossier de sauvegarde}; stamp=$(date -u +%Y%m%dT%H%M%SZ); umask 077; mkdir -p "$out"
pg_dump --format=custom --no-owner --file="$out/tunisoum-$stamp.dump.part" "${TUNISOUM_PG:?}"
pg_restore --list "$out/tunisoum-$stamp.dump.part" >/dev/null
tar -czf "$out/tunisoum-$stamp.media.tgz.part" -C "${TUNISOUM_MEDIA_DIR:?}" .
mv "$out/tunisoum-$stamp.media.tgz.part" "$out/tunisoum-$stamp.media.tgz"; mv "$out/tunisoum-$stamp.dump.part" "$out/tunisoum-$stamp.dump"
# Les anciennes ne sont effacées qu'après une sauvegarde réussie.
find "$out" -maxdepth 1 -name 'tunisoum-*' -mtime +"${KEEP_DAYS:-14}" -delete
echo "$out/tunisoum-$stamp.dump"
