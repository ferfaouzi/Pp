# AUDIT : TUNISOUM 1.1.0 face à la mission « Internet gratuit »

Audit du 25 décembre 2026, avant la version 1.2.0. Il porte sur le code de `develop` et a été fait par lecture du code, du schéma et des essais. Les résultats d'exécution sont dans [TESTS.md](TESTS.md), l'état après correction dans [docs/ETAT.md](docs/ETAT.md). L'audit précédent (serveur Ktor) est conservé à la suite.

## A. Ce qui est gardé, ce qui change

| Partie | Constat | Décision |
|---|---|---|
| Android (Compose, Room, Hilt, WorkManager) | Réel et testé : 5 onglets, publication, négociation, messages, commandes, FR/AR/EN | Gardé. Seule la couche réseau change |
| Règles métier `:domain` | Pures, testées, partagées | Gardées. La base applique les mêmes contrôles en SQL |
| File d'envoi hors ligne | Une écriture reste « en attente » jusqu'à la réponse du serveur | Gardée |
| Serveur Ktor | 41 essais réussis, jamais hébergé. Il exige une machine allumée en permanence | Gardé dans `/server`, plus utilisé par l'application |
| Hébergement | Aucun. L'application publiée ne pouvait joindre personne | Supabase Free, PostgreSQL et RLS |
| Connexion | Code par SMS, donc une passerelle payante | E-mail et mot de passe |
| Administration | Page servie par Ktor | Page statique, Cloudflare Pages Free |

## B. Défauts trouvés et corrections

| N° | Gravité | Défaut | Correction |
|---|---|---|---|
| E1 | Bloquante | Aucun serveur accessible par Internet : deux téléphones ne partagent rien | Backend Supabase, essais à plusieurs comptes |
| E2 | Bloquante | Pas de compte sans SMS | E-mail et mot de passe |
| E3 | Haute | Deux téléphones du même compte : la modification la plus ancienne est perdue en silence | Version de base envoyée, refus `conflict`, la personne choisit |
| E4 | Haute | Le numéro du vendeur est donné à toute personne connectée | Privé par défaut, montré avec l'accord du vendeur pour chaque annonce |
| E5 | Moyenne | Photos JPEG jusqu'à 2 048 px : environ 5 fois trop lourdes pour 1 Go de stockage | WebP, 1 280 px, 600 Ko au plus, réglable |
| E6 | Moyenne | Annonces sans fin, doublons, favoris sur un seul téléphone, catégories figées (D3, D4, D6, D7) | Dans la base et l'application |
| E7 | Moyenne | Aucune surveillance des quotas gratuits | Relevé quotidien, alertes à 50, 75, 90 et 95 % |
| E8 | Moyenne | Pas de liste de notifications, pas d'historique des annonces vues | Écrans ajoutés |

## C. Obstacles et limites connus avant de commencer

- **Pas d'e-mail automatique au début.** L'envoi inclus dans Supabase est limité à 2 e-mails par heure, vers les membres de l'équipe seulement. Le pilote fonctionne sans confirmation d'adresse ; « mot de passe oublié » demande un service SMTP (offres gratuites possibles).
- **Mise en pause.** Un projet gratuit sans activité pendant une semaine est mis en pause. Il se relance à la main, les données restent.
- **Pas de sauvegarde automatique** dans l'offre gratuite : un script et une procédure sont fournis.
- **Le trafic sortant (5 Go par mois) ne se lit pas depuis la base.** Il se consulte dans le tableau de bord de Supabase ; l'application ne l'invente pas.
- **Déploiement.** L'environnement où ce code est écrit ne peut pas joindre Supabase ni Cloudflare. Le déploiement se fait par GitHub Actions, avec les secrets saisis par le propriétaire.
- **Jamais essayé sur un vrai téléphone** à ce jour.

---

# Audit précédent : TUNISOUM 1.1.0 face à la mission « 2027 Premium »

Audit du 25 décembre 2026, fait sur la branche `develop` (commit `ee01606`), par lecture du code, du schéma SQL et des tests.
« Réel » veut dire : le code existe, il est relié de l'écran à la base, et un test ou un essai l'exerce. Les résultats d'exécution sont dans [TESTS.md](TESTS.md) ; l'état après correction est dans [docs/ETAT.md](docs/ETAT.md).

**Décision du 25/12/2026.** La mission nomme Python, FastAPI, SQLAlchemy et Alembic. Le propriétaire du projet a choisi de garder le serveur Kotlin (Ktor) et de le compléter. Les équivalents sont : Ktor pour FastAPI, JDBC à paramètres liés pour SQLAlchemy, migrations SQL numérotées avec empreinte pour Alembic, `kotlinx.serialization` et validation du domaine pour Pydantic.

## 1. Technique

| Sujet | Constat |
|---|---|
| Gradle | 3 modules : `:domain` (règles pures), `:app` (Android), `:server`. Kotlin 2.2.21, AGP 8.13.2, versions fixées dans `gradle/libs.versions.toml` |
| Manifest | 3 permissions (Internet, état du réseau, notifications). HTTP en clair refusé, une seule activité exportée, destinations des notifications filtrées |
| Architecture | L'écran lit toujours Room ; le réseau remplit Room. Écritures dans une file, sauf offres et commandes qui exigent le serveur |
| Secrets | Aucun dans l'APK ni dans le dépôt ; contrôle automatique dans GitHub Actions |
| Données DEMO | Marquées DEMO à l'écran, sans numéro de téléphone, jamais envoyées au serveur, jamais comparées à de vrais prix |

## 2. Défauts trouvés dans le code existant

| N° | Gravité | Défaut | Où |
|---|---|---|---|
| D1 | Haute | Une modification faite hors ligne sur un téléphone, plus ancienne que celle d'un autre téléphone du même compte, est ignorée par le serveur qui répond pourtant « reçue ». Dans l'ordre inverse, elle écrase l'autre sans prévenir | `Listings.put` |
| D2 | Haute | Sans passerelle SMS, personne ne peut créer de compte ni se connecter, administrateur compris | `Accounts.requestCode` |
| D3 | Moyenne | Une annonce ne périme jamais : le marché se remplit d'articles déjà vendus | schéma `listings` |
| D4 | Moyenne | Aucune détection d'annonce publiée deux fois, ni sur le téléphone ni sur le serveur | `Listings.put` |
| D5 | Moyenne | Deux appareils d'un même compte peuvent répondre à une offre différente de celle affichée | `Trade.answer` |
| D6 | Moyenne | Les favoris restent sur un seul téléphone | `ListingRepository.toggleFavorite` |
| D7 | Moyenne | Les catégories ne se modifient qu'en reconstruisant l'application | `catalog.json` |
| D8 | Faible | Listes d'administration limitées à 200 lignes, sans page suivante | `Admin.kt` |
| D9 | Faible | Journal du serveur en texte libre, sans durée ni identifiant de requête | `logback.xml` |

Aucun plantage reproductible n'a été trouvé pendant cet audit. Cela ne vaut pas essai sur un vrai téléphone, qui n'a jamais eu lieu.

## 3. Phase par phase

Légende : ✅ réel · 🟡 partiel · ❌ absent

### Phase 1, backend
✅ REST, PostgreSQL, Docker et Compose, variables d'environnement, tests, santé, erreurs, filtres, limites partagées en base, comptes, profils, annonces, services, stock, prix, messagerie, négociation, photos, modération.
🟡 Pagination (absente de l'administration), journaux, statistiques, notifications (relève par attente longue).
❌ WebSocket, description OpenAPI, favoris côté serveur, publicités, catégories modifiables, vidéos côté serveur.

### Phase 2, base de données
✅ UUID, horodatages, clés étrangères, contraintes, index, migrations contrôlées par empreinte.
🟡 `offers` en JSON dans la négociation, `product_media` = `listing_media`, `notifications` = `events`, `sync_queue` sur le téléphone.
❌ `roles`, `permissions`, `categories`, `subcategories`, `offer_history`, `inventory`, `favorites`, `advertisements`, `governorates`, `delegations`, `product_variants`.
❌ Argon2id : aucun mot de passe n'existait, la connexion se faisait seulement par code SMS.

### Phase 3, négociation
✅ Prix initial, proposition, contre-proposition, accepter, refuser, annuler, expirer, historique, tour de parole contrôlé, verrou SQL, texte clair sur l'absence de paiement.
🟡 Modification simultanée (D5), temps réel.

### Phase 4, hors ligne et en ligne
✅ Room, cache, brouillons, favoris locaux, file d'attente, WorkManager avec reprise exponentielle, envois sans doublon, messages en attente, indicateur de réseau, aucune réussite affichée sans réponse du serveur.
❌ Détection et résolution des conflits (D1), historique des annonces vues.

### Phase 5, catégories
✅ 21 domaines, 149 sous-catégories en 3 langues, gros et détail, prix dégressifs, stock, unité, neuf et occasion.
🟡 Outillage, pièces automobiles, abonnements numériques légaux.
❌ Quantité minimale, modification depuis l'administration (D7).

### Phase 6, recherche
✅ Arabe et français, accents, fautes simples, filtres, tri par pertinence, prix et date.
❌ Délégation, dialecte tunisien, disponibilité, distance, doublons (D4), suggestions au-delà des titres.

### Phase 7, sécurité
✅ HTTPS obligatoire dans l'application, renouvellement des jetons avec détection du vol, rôles, contrôle du propriétaire, requêtes paramétrées, photos décodées puis réécrites, limites, signalement, blocage, numéro caché, journal, export et suppression du compte, sauvegarde et restauration.
🟡 Jeton d'accès opaque d'une heure au lieu d'un JWT court.
❌ Argon2id.

### Phase 8, administration
✅ Page Web : utilisateurs, suspension, annonces, modération, signalements, litiges, journal, exports.
❌ Catégories, publicités, réglages, permissions, annonces expirées, pagination.

### Phase 9, interface
✅ Arabe de droite à gauche, français, anglais, thèmes clairs et sombres, états vides et erreurs, indicateur de réseau.
🟡 Dialecte tunisien, présent dans quelques textes seulement.

### Phase 10, déploiement
✅ Docker, HTTPS par Caddy, GitHub Actions, APK de test et APK signé, sauvegarde, `env.example` sans secret.
🟡 Un seul environnement décrit, pas d'analyse des dépendances.
❌ Serveur public : aucun hébergement ni nom de domaine n'a été fourni, rien n'est donc déployé.

## 4. Ce que le code ne peut pas résoudre seul

Hébergement et nom de domaine, passerelle SMS, compte Firebase pour les notifications immédiates application fermée, prestataire de paiement, essai sur un vrai téléphone, vérification de la marque TUNISOUM.
