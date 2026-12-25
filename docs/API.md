# API

L'application et le tableau de bord parlent directement à Supabase. Il n'y a pas de serveur à gérer.

- **Adresse** : `https://<projet>.supabase.co`
- **En-têtes** : `apikey: sb_publishable_…` et, une fois connecté, `Authorization: Bearer <jeton>`
- **Fonction** : `POST /rest/v1/rpc/<nom>` avec un corps JSON
- **Montants** : entiers en millimes. `400000` = 400 DT.
- **Identifiants** : UUID créés par le téléphone. Renvoyer la même demande ne crée rien de plus.
- **Un seul argument JSON** : les fonctions marquées ◆ prennent le corps entier comme objet. Les autres prennent des arguments nommés.

```
curl -X POST "$SUPABASE_URL/rest/v1/rpc/search_listings" \
  -H "apikey: $SUPABASE_PUBLISHABLE_KEY" -H "Content-Type: application/json" \
  -d '{"terms":[["moteur"]],"governorate":"sfax","max":500000}'
```

## Comptes (Supabase Auth)

| Demande | Corps |
|---|---|
| `POST /auth/v1/signup` | `email`, `password`, `data: {name}` |
| `POST /auth/v1/token?grant_type=password` | `email`, `password` |
| `POST /auth/v1/token?grant_type=refresh_token` | `refresh_token` |
| `POST /auth/v1/recover`, puis `/auth/v1/verify` | Demande un SMTP |
| `PUT /auth/v1/user` | nouveau `password` |
| `POST /auth/v1/logout?scope=global` | déconnecte tous les téléphones |

## Sans compte

| Fonction | Arguments |
|---|---|
| `info` | aucun. Réglages publics : durée, nombre et taille des photos, message d'accueil |
| `catalog` | aucun. Catégories, gouvernorats, délégations |
| `search_listings` ◆ | `terms` (liste de listes de mots équivalents), `category`, `subcategory`, `governorate`, `delegation`, `lat`, `lon`, `km`, `min`, `max`, `condition` (`NEW`, `USED`), `wholesale`, `negotiable`, `free`, `delivery`, `warranty`, `promo`, `stock`, `kinds`, `seller`, `sort` (`RELEVANCE`, `NEWEST`, `PRICE_ASC`, `PRICE_DESC`, `DISTANCE`), `limit` (50 au plus), `offset`. Réponse : `items`, `next` |
| `get_listing` | `id` |
| `public_user`, `user_reviews` | `id` |
| `current_ads`, `ad_click` | `category`, `governorate` ; `id` |

## Avec un compte

| Fonction | Arguments |
|---|---|
| `me`, `save_me` ◆ | `name`, `type`, `shop`, `about`, `hours`, `governorate`, `city`, `phone`, `whatsapp` |
| `export_me`, `my_files`, `delete_me` | aucun. Effacer les fichiers avant le compte |
| `publish_listing` ◆ | l'annonce entière, `version`, `baseVersion`, `media` (identifiants des photos), `tiers` (prix par quantité), `showPhone` |
| `pause_listing`, `delete_listing` | `id`, `paused` ; `id` |
| `my_listings`, `my_stats`, `my_favorites`, `my_orphans` | aucun |
| `listing_contact` | `id`. Numéro du vendeur s'il l'a permis |
| `make_offer` ◆ | `id`, `listingId`, `quantity`, `unitMillimes`, `conditions` |
| `answer_offer` ◆ | `id`, `action` (`COUNTER`, `ACCEPT`, `REFUSE`, `CANCEL`), `quantity`, `unitMillimes`, `seenOffers`, `confirmed` (obligatoire pour accepter) |
| `my_offers` | aucun |
| `place_order` ◆ | `offerId`, `delivery`, `address`, `note` |
| `act_order` ◆ | `id`, `action` (`CONFIRM`, `SHIP`, `RECEIVE`, `CANCEL`, `DISPUTE`), `note` |
| `my_orders`, `review_order` ◆ | aucun ; `id`, `rating`, `comment` |
| `open_conversation` ◆ | `listingId` |
| `send_message` ◆ | `id`, `conversationId`, `body`, `mediaId` |
| `my_conversations`, `conversation_messages`, `read_conversation` | aucun ; `id`, `after` ; `id`, `seq` |
| `report` ◆ | `target`, `targetId`, `reason`, `details` |
| `events`, `my_notifications`, `read_notifications` | `since` ; `before` ; `upto` |

**Accepter une offre n'est pas payer.** Aucun champ de l'API ne parle de paiement réalisé.

Favoris et blocages s'écrivent directement : `POST` ou `DELETE` sur `/rest/v1/favorites` et `/rest/v1/blocks`. Les règles d'accès limitent chacun à ses lignes.

## Photos

`POST /storage/v1/object/photos/<personne>/<photo>/hd.webp` et `t.webp` (miniature), type `image/webp`, 600 Ko au plus. Lecture publique : `/storage/v1/object/public/photos/…`. Les photos de conversation vont dans `chat`, privé, avec le même chemin.

## Temps réel

Abonnement aux ajouts de la table `notifications` (`/realtime/v1/websocket`, avec le jeton). Les règles d'accès limitent chacun à ses propres lignes. À chaque signal, l'application appelle `events`, qui reste la source de vérité.

## Administration

Chaque fonction vérifie un droit en base.

| Droit | Fonctions |
|---|---|
| connecté | `admin_rights` |
| `STATS` | `admin_overview` |
| `LISTINGS_READ`, `LISTINGS_MODERATE`, `LISTINGS_PROMOTE` | `admin_listings`, `admin_moderate`, `admin_promote` |
| `USERS_READ`, `USERS_SUSPEND`, `USERS_VERIFY` | `admin_users`, `admin_suspend`, `admin_verify` |
| `REPORTS` | `admin_reports`, `admin_resolve` |
| `ORDERS` | `admin_orders`, `admin_settle` |
| `CATEGORIES`, `ADS`, `SETTINGS` | `admin_save_category`, `admin_ads`, `admin_save_ad`, `admin_settings`, `admin_save_settings`, `admin_orphans` |
| `EXPORT`, `AUDIT`, `ROLES` | `admin_export`, `admin_audit`, `admin_set_role`, `admin_roles_matrix`, `admin_set_permissions` |

## Erreurs

Le statut HTTP est celui de la colonne, `message` contient le code, `details` un complément.

| Statut | Codes |
|---|---|
| 400 | `bad_request` |
| 401 | `unauthorized` |
| 403 | `blocked` (compte suspendu), `blocked_user`, `forbidden`, `not_owner`, `buyer_only`, `phone_private` |
| 404, 410 | `not_found`, `removed` |
| 409 | `conflict` (détail : version en ligne), `offer_changed`, `not_your_turn`, `needs_confirmation`, `closed`, `already_negotiating`, `own_listing`, `below_minimum`, `not_enough_stock`, `not_accepted`, `not_allowed`, `not_received`, `already_reviewed`, `open_orders`, `last_admin`, `too_many`, `too_many_listings`, `too_many_offers` |
| 422 | `invalid`, `invalid_listing`, `invalid_offer`, `invalid_phone`, `reason_required`, `too_many_photos` |
| 429 | `too_many_requests` |
