# TUNISOUM 2027 — السوق بين يديك

Application Android de petites annonces et de commerce pour la Tunisie : vendre, acheter, comparer, négocier, demander une consultation ou un transport. Prix en dinar tunisien. Arabe (RTL), français, anglais.

Cette version (1.0.0, phase 1) fonctionne **entièrement sur le téléphone**. Il n'y a pas encore de serveur : une annonce publiée reste « En attente d'envoi » et n'est visible par personne d'autre.

## Compiler

JDK 17 ou plus récent, Android SDK 36.

```
./gradlew :app:assembleDebug        # APK : app/build/outputs/apk/debug/
./gradlew :domain:test              # moteur métier
./gradlew :app:testDebugUnitTest    # base, photos, thèmes, parcours écran, sans appareil (Robolectric)
sh tools/ui_tests.sh                # les mêmes tests sur un émulateur ou un téléphone branché, avec captures
./gradlew :app:lintDebug
```

Variables d'environnement facultatives, jamais à écrire dans le dépôt :

| Variable | Effet |
| --- | --- |
| `TUNISOUM_API_URL` | Adresse HTTPS du serveur. Vide : aucun envoi. |
| `TUNISOUM_KEYSTORE`, `TUNISOUM_KEYSTORE_PASSWORD`, `TUNISOUM_KEY_ALIAS`, `TUNISOUM_KEY_PASSWORD` | Signature de l'APK Release |

## Organisation

- `domain/` : règles métier en Kotlin pur, sans Android.
- `app/` : interface Compose, base Room, photos, synchronisation.
- `tools/` : génération du catalogue, des annonces DEMO et des images 3D.
- `docs/` : [architecture](docs/ARCHITECTURE.md), [guide](docs/GUIDE.md), [changements](CHANGELOG.md).

Le nom TUNISOUM n'a pas fait l'objet d'une recherche de marque.
