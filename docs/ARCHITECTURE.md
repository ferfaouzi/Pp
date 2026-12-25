# Architecture et choix techniques

## Principe
Les écrans lisent toujours la base du téléphone. Le serveur la remplit et confirme les envois ; il n'est jamais supposé avoir répondu.

```
Compose (ui/) → ViewModel → Repositories (data/) → Room, DataStore, fichiers
                                   ↓                    ↓
                              :domain (règles pures)   Supabase (HTTPS)
                                                        Auth · fonctions SQL · RLS · Storage · Realtime
admin-web/ (statique, Cloudflare Pages) ───────────────→ mêmes fonctions, droits vérifiés en base
```

## Règles du domaine
- **Argent** : `Long` en millimes, calculs intermédiaires en `BigDecimal`. Un dépassement lève une erreur au lieu de donner un total faux.
- **Devises** : `RateTable` contient les taux publiés, leur date et leur source. Un taux manquant donne `null`, affiché « indisponible ».
- **Price Radar** : `ProductMatcher` classe chaque offre (identique, probable, proche, non comparable) et liste les différences. Seules les offres identiques ou probables entrent dans le minimum, la médiane et le maximum. Neuf et occasion, ou 8 Go et 16 Go, ne sont jamais « identiques ».
- **Négociation** : machine à états. On ne répond pas à sa propre offre, l'acceptation demande une confirmation, une offre expire après 7 jours.
- **DEMO** : le drapeau `isDemo` suit la donnée partout. Une annonce réelle n'est jamais comparée à un prix DEMO.

## Synchronisation
- **Annonces** : publier écrit l'annonce (`QUEUED`) et une opération `PUBLISH`, `PAUSE` ou `DELETE`. L'état passe à « en ligne » seulement après la réponse du serveur. L'identifiant vient du téléphone : renvoyer la même version ne crée rien de plus. `baseVersion` dit de quelle version on part ; si elle a changé en ligne, le serveur répond `conflict` et la personne choisit.
- **Réseau ou 5xx** : nouvel essai. **Refus 4xx** : l'opération est marquée refusée, la raison est affichée, « Réessayer » la relance. **401** : attente d'une connexion au compte.
- **Messages** : même principe, l'identifiant du message vient du téléphone et l'ordre d'une conversation est gardé.
- **Offres, accords et commandes** : jamais en file. Un accord engage ; il n'est affiché qu'une fois confirmé par le serveur.
- **Réception** : signal temps réel application ouverte, avec relecture toutes les 5 minutes ; toutes les 30 secondes si le temps réel manque ; `WorkManager` toutes les 15 minutes environ sinon. Le curseur n'avance que lorsque tout a été relu.

## Base Supabase
- **Fonctions plutôt qu'écritures directes.** Une négociation ou une commande touche plusieurs lignes et suit un ordre : une fonction SQL verrouille, vérifie et écrit en une fois. L'application n'a aucun droit d'écriture sur ces tables.
- **RLS partout quand même.** Si une fonction ou un réglage se trompe, la lecture directe reste fermée.
- **Schéma `app`** : réglages, limites, sel, fonctions internes. Il n'est pas ouvert par l'API.
- **Migrations** dans `supabase/migrations`, jamais modifiées après publication. `tools/ci/check_migrations.sh` refuse ce qui efface des données sans accord écrit.
- **Tâches** `pg_cron` : expiration, ménage, relevé des quotas.
- Limites et erreurs : [API.md](API.md). Protections et risques : [SECURITY.md](../SECURITY.md).

## Pourquoi Supabase et plus Ktor
Le budget est de 0 DT. Un serveur Ktor demande une machine allumée en permanence et une base à entretenir. Supabase Free donne la base, les comptes, les fichiers et le temps réel. Les règles déjà écrites en Kotlin restent dans `:domain` pour l'écran, et la base les revérifie en SQL. Le serveur Ktor reste dans `server/`, essayé à chaque envoi, comme porte de sortie : tout est du PostgreSQL standard.

## Photos
Import : lecture réduite en mémoire, rotation EXIF, conversion sRGB, trois JPEG (2048, 1200 et 400 px). Le ré-encodage supprime les métadonnées, dont le GPS. L'alerte de flou est un conseil, jamais un blocage. Pour l'envoi, deux copies WebP : 1 280 px (600 Ko au plus) et une miniature.

## Hypothèses prises
- Android 8.0 (API 26) au minimum.
- Recherche serveur par pages, gardées dans la base locale ; pas de Paging 3.
- Un seul module `:app` organisé par paquets plutôt que vingt modules Gradle : plus rapide à compiler à ce stade.
- Les images DEMO sont des rendus 3D de produits fictifs.
- Délégations et positions : © les contributeurs d'OpenStreetMap, ODbL. La position d'une personne est arrondie à environ 1 km et n'est pas enregistrée.
- Taux de change : accès libre d'ExchangeRate-API, qui impose la mention affichée dans le convertisseur.

## Ajouter une source de prix
Implémenter `PriceSource` et l'ajouter à la liste `external` de `PriceRadarRepository`. N'ajouter qu'une API officielle, un flux partenaire ou une source dont les conditions autorisent l'usage.
