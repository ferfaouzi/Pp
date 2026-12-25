# TUNISOUM 2027 — السوق بين يديك

Application Android de petites annonces et de commerce pour la Tunisie : vendre, acheter, comparer, négocier, demander une consultation ou un transport. Prix en dinar tunisien. Arabe (RTL), français, anglais.

Le dépôt contient l'application Android **et** son serveur (Ktor, PostgreSQL). Sans serveur configuré, l'application fonctionne entièrement sur le téléphone et les annonces restent « En attente d'envoi ». Avec le serveur : compte par code SMS, annonces visibles par tous, messagerie, négociation, commandes, avis, signalements et page d'administration. Aucun paiement n'est encaissé.

## Compiler

JDK 17 ou plus récent, Android SDK 36.

```
./gradlew :app:assembleDebug        # APK : app/build/outputs/apk/debug/
./gradlew :domain:test              # moteur métier
./gradlew :server:test              # serveur ; demande TUNISOUM_TEST_DB
./gradlew :app:testDebugUnitTest    # base, photos, thèmes, parcours écran, sans appareil (Robolectric)
sh tools/ui_tests.sh                # les mêmes tests sur un émulateur ou un téléphone branché, avec captures
./gradlew :app:lintDebug
```

Les tests du serveur et les tests de bout en bout utilisent un vrai PostgreSQL, avec deux bases dont le nom contient `test`. **Leur contenu est effacé.**

```
export TUNISOUM_TEST_DB=jdbc:postgresql://127.0.0.1:5432/tunisoum_test
export TUNISOUM_TEST_APP_DB=jdbc:postgresql://127.0.0.1:5432/tunisoum_test_app
export TUNISOUM_TEST_DB_USER=tunisoum TUNISOUM_TEST_DB_PASSWORD=test
```

Sans ces variables, ces tests sont ignorés.

Variables d'environnement facultatives, jamais à écrire dans le dépôt :

| Variable | Effet |
| --- | --- |
| `TUNISOUM_API_URL` | Adresse HTTPS du serveur. Vide : aucun envoi. |
| `TUNISOUM_KEYSTORE`, `TUNISOUM_KEYSTORE_PASSWORD`, `TUNISOUM_KEY_ALIAS`, `TUNISOUM_KEY_PASSWORD` | Signature de l'APK Release |

## Organisation

- `domain/` : règles métier en Kotlin pur, sans Android.
- `server/` : API, base PostgreSQL, photos, page d'administration.
- `app/` : interface Compose, base Room, photos, synchronisation.
- `deploy/` : installation du serveur, sauvegarde, restauration.
- `tools/` : génération du catalogue, des annonces DEMO et des images 3D.
- `docs/` : [architecture](docs/ARCHITECTURE.md), [guide](docs/GUIDE.md), [installation du serveur](docs/DEPLOIEMENT.md), [état et tests](docs/ETAT.md), [changements](CHANGELOG.md).

Le nom TUNISOUM n'a pas fait l'objet d'une recherche de marque.
