# Changements

## 1.2.0 — 25 décembre 2026
- L'application utilise Supabase (offre gratuite) à la place du serveur Ktor, qui reste dans `server/`.
- **Changement de compte** : e-mail et mot de passe au lieu du numéro et du SMS. Le téléphone devient facultatif et caché par défaut.
- Tableau de bord Web en français et en arabe : modération, personnes, signalements, litiges, catégories, publicités, quotas, réglages, rôles, journal, export.
- Nouveau : délégations, « Autour de moi », filtre en stock, quantité minimum, expiration et remise en ligne, favoris qui suivent le compte, page des notifications, choix en cas de modification sur deux téléphones, alerte de doublon, annonces vues récemment.
- Photos envoyées en WebP, 1 280 px, avec miniature. Alertes à 50, 75, 90 et 95 % des quotas gratuits.
- Correction : après une longue coupure, un message en attente pouvait partir avec plusieurs minutes de retard.
- GitHub : contrôle des secrets, des migrations et des bibliothèques, essais des règles d'accès, publication depuis `main` seulement, sauvegarde chiffrée hebdomadaire.
- Dépôt réorganisé : `android/`, `supabase/`, `admin-web/`, `server/`, `tools/`, `docs/`.

## 1.1.0 — 25 décembre 2026
- Serveur : comptes par code SMS, annonces, photos, messagerie, négociation, commandes, avis, signalements, blocage, administration.
- Application reliée au serveur. Les annonces lues restent disponibles hors connexion ; ce qui est écrit hors connexion part au retour du réseau, sans doublon.
- Modifier une annonce en ligne garde un brouillon séparé jusqu'à la validation.
- Un refus du serveur est expliqué et peut être renvoyé après correction.
- Notifications des messages, offres et commandes : immédiates application ouverte, toutes les 15 minutes environ application fermée.
- Export et suppression du compte. Jetons chiffrés par Android Keystore.
- Les données de la version 1.0.0 sont reprises.
- Corrections : sous-catégorie comptée dans les filtres, photos temporaires effacées, réseau sans Internet détecté, texte latin bien ordonné en arabe.

## 1.0.0 — 24 décembre 2026
Première version, phase 1.
- Accueil, 21 domaines et 149 sous-catégories, recherche tolérante aux fautes, filtres, quatre affichages.
- Fiche produit avec galerie, plein écran et zoom ; tarifs selon la quantité.
- Publication guidée avec brouillon automatique, PHOTO PRO et ANNONCE PRO.
- Radar des prix entre annonces et prix importés, comparateur de quatre produits.
- Négociation suivie sur le téléphone, envoi par WhatsApp, SMS ou partage.
- Consultation, transport, convertisseur, calculateurs, favoris.
- Dix thèmes, trois langues.
