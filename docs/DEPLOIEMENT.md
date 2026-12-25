# Installer le serveur

## Ce qu'il faut
- Un serveur Linux avec Docker, 2 Go de mémoire.
- Un nom de domaine qui pointe vers lui, ports 80 et 443 ouverts. Le certificat HTTPS est obtenu tout seul.
- Une passerelle SMS. Le serveur envoie `POST {"to": "+216…", "text": "…"}` en HTTPS avec `Authorization: Bearer <jeton>` et attend une réponse 2xx. Si votre fournisseur a un autre format, adaptez `HttpSmsSender` dans `server/…/Accounts.kt`. **Sans passerelle, personne ne peut se connecter.**

## Mise en service
```
git clone https://github.com/ferfaouzi/Pp.git && cd Pp
cp deploy/env.example deploy/.env       # puis remplir ; ne jamais publier ce fichier
docker compose -f deploy/compose.yml --env-file deploy/.env up -d --build
curl https://votre-domaine/health       # répond « ok »
```
Les mises à jour de la base se font seules au démarrage.

Construisez ensuite l'application avec cette adresse : `TUNISOUM_API_URL=https://votre-domaine ./gradlew :app:assembleRelease`, avec les variables de signature. L'adresse n'est pas un secret.

## Sauvegarde
`deploy/backup.sh DOSSIER` enregistre la base et les photos, vérifie le fichier, puis efface les sauvegardes de plus de 14 jours. Lancez-le chaque nuit et copiez le dossier **hors du serveur**. Il faut `pg_dump` 16 et l'accès à la base ; avec Docker :
```
docker run --rm --network deploy_default -v deploy_media:/media-store:ro -v /srv/sauvegardes:/out -v "$PWD/deploy:/d:ro" \
  -e TUNISOUM_PG="postgresql://tunisoum:MOT_DE_PASSE@db/tunisoum" -e TUNISOUM_MEDIA_DIR=/media-store postgres:16 sh /d/backup.sh /out
```
`deploy/restore.sh FICHIER.dump` remet une sauvegarde. Il refuse une base ou un dossier de photos qui n'est pas vide.

## Retour à la version précédente
Faites une sauvegarde avant chaque mise à jour. Pour revenir : ancienne version du code, base et dossier de photos vides, puis restauration.

## Essai sur son ordinateur
Avec PostgreSQL local : `TUNISOUM_DB_URL`, `TUNISOUM_DB_USER`, `TUNISOUM_DB_PASSWORD`, `TUNISOUM_SECRET` (32 caractères), `TUNISOUM_DEV_CODES=1`, puis `./gradlew :server:run`. Les codes s'écrivent dans le journal ; jamais en production. Dans l'APK de test : Paramètres, « Serveur de test », `http://adresse-de-l-ordinateur:8080`.
