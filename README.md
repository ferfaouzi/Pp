# TUNISOUM 2027 — السوق بين يديك

Application Android de petites annonces et de commerce pour la Tunisie : vendre en détail ou en gros, chercher, comparer, négocier, commander. Prix en dinar tunisien. Arabe (de droite à gauche), français, anglais.

Les données sont partagées entre les téléphones par **Supabase** (offre gratuite) et l'administration se fait depuis une **page Web** (Cloudflare Pages, offre gratuite). Budget visé : 0 DT par mois tant que l'usage reste sous les [quotas gratuits](FREE_TIER_LIMITS.md).

**TUNISOUM n'encaisse aucun paiement.** Une offre acceptée est un accord entre deux personnes, pas un paiement.

> **État.** En ligne depuis le 25 décembre 2026, pour un pilote. Tableau de bord : <https://tunisoum-admin.pages.dev>. Essai entre deux vrais téléphones confirmé ; il reste une [liste de vérifications](TESTS.md#à-faire-à-la-main). Chaque envoi sur `main` republie après tous les contrôles.

## Le dépôt

| Dossier | Contenu |
|---|---|
| [`android/`](android) | Application (`app`) et règles métier en Kotlin pur (`domain`) |
| [`supabase/`](supabase) | Migrations SQL, règles d'accès, réglages, essais |
| [`admin-web/`](admin-web) | Tableau de bord statique, français et arabe, sans dépendance |
| [`tools/`](tools) | Catalogue, délégations, images DEMO ; `tools/ci` : contrôles, sauvegarde, restauration |
| [`server/`](server) | Ancien serveur Ktor, gardé et testé, plus utilisé par l'application |
| [`.github/workflows/`](.github/workflows) | Vérification à chaque envoi, APK, publication depuis `main`, sauvegarde |

## Documents

[Audit](AUDIT.md) · [Mise en ligne](DEPLOYMENT.md) · [Guide en français](docs/GUIDE.md) · [دليل بالتونسي](docs/GUIDE-TN.md) · [Sécurité](SECURITY.md) · [Essais](TESTS.md) · [Quotas gratuits](FREE_TIER_LIMITS.md) · [API](docs/API.md) · [Architecture](docs/ARCHITECTURE.md) · [État](docs/ETAT.md) · [Changements](CHANGELOG.md)

## Compiler et essayer

Il faut JDK 21, Android SDK 36, Node 22 et Docker.

```
npm install -g supabase@3.8.0
supabase start                                   # base locale, migrations comprises
supabase status -o env                           # donne PUBLISHABLE_KEY (locale)
export SUPABASE_PUBLISHABLE_KEY=sb_publishable_…

node --test supabase/tests/1-rls.test.mjs supabase/tests/2-scenario.test.mjs
(cd admin-web && npm ci && npm test)             # npx playwright install chromium la première fois

cd android
export TUNISOUM_TEST_SUPABASE_KEY=$SUPABASE_PUBLISHABLE_KEY
./gradlew :domain:test :app:testDebugUnitTest :app:lintDebug
./gradlew :app:assembleDebug                     # app/build/outputs/apk/debug/
```

Les essais effacent tous les comptes de la base **locale**. Ils refusent une adresse en ligne. Sans `TUNISOUM_TEST_SUPABASE_KEY`, les essais à plusieurs téléphones sont ignorés, pas réussis.

L'APK de test possède un réglage « Serveur de test » (Paramètres) : adresse et clé publique. L'APK signé n'accepte que l'adresse HTTPS donnée à la compilation par `SUPABASE_URL` et `SUPABASE_PUBLISHABLE_KEY` ([modèle](.env.example)).

## Données et droits

- Délégations et positions : © les contributeurs d'OpenStreetMap, licence ODbL. La mention doit rester visible.
- Police IBM Plex Sans Arabic, licence OFL ([texte](docs/LICENCE-IBM-Plex-OFL.txt)).
- Annonces DEMO : produits fictifs, images de synthèse, jamais envoyées au serveur ni comparées à de vrais prix.
- Le nom TUNISOUM n'a pas fait l'objet d'une recherche de marque.
