# Architecture et choix techniques

## Principe
Le téléphone est la source de vérité de l'utilisateur. Le serveur, quand il existera, confirme ; il ne sera jamais supposé avoir répondu.

```
Compose (ui/) → ViewModel → Repositories (data/) → Room, DataStore, fichiers, Retrofit
                                   ↓
                              :domain (règles pures)
```

## Règles du domaine
- **Argent** : `Long` en millimes, calculs intermédiaires en `BigDecimal`. Un dépassement lève une erreur au lieu de donner un total faux.
- **Devises** : `RateTable` contient les taux publiés, leur date et leur source. Un taux manquant donne `null`, affiché « indisponible ».
- **Price Radar** : `ProductMatcher` classe chaque offre (identique, probable, proche, non comparable) et liste les différences. Seules les offres identiques ou probables entrent dans le minimum, la médiane et le maximum. Neuf et occasion, ou 8 Go et 16 Go, ne sont jamais « identiques ».
- **Négociation** : machine à états. On ne répond pas à sa propre offre, l'acceptation demande une confirmation, une offre expire après 7 jours.
- **DEMO** : le drapeau `isDemo` suit la donnée partout. Une annonce réelle n'est jamais comparée à un prix DEMO.

## Synchronisation
Publier écrit l'annonce (`QUEUED`) et une opération avec une clé d'idempotence `id:version`. `SyncWorker` envoie, puis passe à `SYNCED` seulement après une réponse 2xx ou 409. Erreurs 5xx et réseau : nouvel essai espacé. Refus 4xx : l'opération est gardée et n'est plus renvoyée.

Contrat attendu : `PUT /api/v1/listings/{id}` avec l'en-tête `Idempotency-Key`. Le numéro de téléphone n'est pas envoyé tant que l'authentification n'existe pas.

## Photos
Import : lecture réduite en mémoire, rotation EXIF, conversion sRGB, trois JPEG (2048, 1200 et 400 px). Le ré-encodage supprime les métadonnées, dont le GPS. L'alerte de flou est un conseil, jamais un blocage.

## Hypothèses prises
- Android 8.0 (API 26) au minimum.
- Pas de Paging 3 : les données sont locales et peu nombreuses. À ajouter avec la recherche serveur.
- Un seul module `:app` organisé par paquets plutôt que vingt modules Gradle : plus rapide à compiler à ce stade.
- Les images DEMO sont des rendus 3D de produits fictifs.
- Taux de change : accès libre d'ExchangeRate-API, qui impose la mention affichée dans le convertisseur.

## Ajouter une source de prix
Implémenter `PriceSource` et l'ajouter à la liste `external` de `PriceRadarRepository`. N'ajouter qu'une API officielle, un flux partenaire ou une source dont les conditions autorisent l'usage.

## Phase 2 prévue
FastAPI, PostgreSQL (montants en `BIGINT` millimes), stockage S3, comptes avec OTP. Les entités Room correspondent aux futures tables `listings`, `listing_media`, `price_tiers`, `negotiations`, `exchange_rates`, `external_price_records` et `sync_operations`.
