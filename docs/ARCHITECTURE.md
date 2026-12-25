# Architecture et choix techniques

## Principe
Les écrans lisent toujours la base du téléphone. Le serveur la remplit et confirme les envois ; il n'est jamais supposé avoir répondu.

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
- **Annonces** : publier écrit l'annonce (`QUEUED`) et une opération `PUBLISH`, `PAUSE` ou `DELETE`. L'état passe à « en ligne » seulement après la réponse du serveur. `PUT /api/v1/listings/{id}` porte l'identifiant créé par le téléphone et une version : renvoyer la même version ne crée rien de plus.
- **Réseau ou 5xx** : nouvel essai. **Refus 4xx** : l'opération est marquée refusée, la raison est affichée, « Réessayer » la relance. **401** : attente d'une connexion au compte.
- **Messages** : même principe, l'identifiant du message vient du téléphone et l'ordre d'une conversation est gardé.
- **Offres, accords et commandes** : jamais en file. Un accord engage ; il n'est affiché qu'une fois confirmé par le serveur.
- **Réception** : attente longue `GET /events` application ouverte, `WorkManager` toutes les 15 minutes sinon. Le curseur n'avance que lorsque tout a été relu.

## Serveur
Ktor (CIO), JDBC, HikariCP, PostgreSQL. Le module `:domain` est partagé : les mêmes règles valident une annonce ou une offre des deux côtés. Ktor a remplacé FastAPI, prévu au départ, pour cette raison.
- Migrations SQL dans `server/src/main/resources/db`.
- Codes SMS et jetons enregistrés sous forme d'empreinte ; jeton d'accès court, jeton de renouvellement à usage unique.
- Le numéro d'un vendeur n'est donné qu'à un compte connecté, avec une limite par jour.
- Photos : JPEG vérifiées et ré-encodées ; une photo inutilisée est effacée.
- Limites par adresse, par numéro et par compte. Annonces douteuses mises en vérification.
- Rôles : `USER`, `SUPPORT`, `MODERATOR`, `ADMIN`, `SUPERADMIN`. Chaque action d'administration est gardée dans l'historique.

## Photos
Import : lecture réduite en mémoire, rotation EXIF, conversion sRGB, trois JPEG (2048, 1200 et 400 px). Le ré-encodage supprime les métadonnées, dont le GPS. L'alerte de flou est un conseil, jamais un blocage.

## Hypothèses prises
- Android 8.0 (API 26) au minimum.
- Recherche serveur par pages, gardées dans la base locale ; pas de Paging 3.
- Un seul module `:app` organisé par paquets plutôt que vingt modules Gradle : plus rapide à compiler à ce stade.
- Les images DEMO sont des rendus 3D de produits fictifs.
- Taux de change : accès libre d'ExchangeRate-API, qui impose la mention affichée dans le convertisseur.

## Ajouter une source de prix
Implémenter `PriceSource` et l'ajouter à la liste `external` de `PriceRadarRepository`. N'ajouter qu'une API officielle, un flux partenaire ou une source dont les conditions autorisent l'usage.
