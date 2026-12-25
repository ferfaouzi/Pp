# État au 25 décembre 2026 (1.2.0)

**En ligne depuis le 25 décembre 2026, pour un pilote.** La base et le tableau de bord sont publiés et contrôlés de l'extérieur, sans compte. Les parcours complets sont essayés automatiquement sur un Supabase local. Le propriétaire a confirmé le 25 décembre un essai entre deux vrais téléphones sur le service en ligne.

## Fait et essayé
| Domaine | Preuve |
|---|---|
| Comptes par e-mail, profil, sessions, export, suppression | `2-scenario`, `EndToEndTest` |
| Annonces, photos, gros et détail, prix par quantité, stock, expiration et remise en ligne | `2-scenario`, `EndToEndTest` |
| Recherche, filtres, délégation, « Autour de moi » | `2-scenario`, `RepositoryTest` |
| Favoris qui suivent le compte | `EndToEndTest` |
| Messagerie avec photos, blocage, signalement, temps réel | `EndToEndTest`, `MarketScreensTest` |
| Offre, contre-offre, accord, commande, réception, avis, litige | les trois ensembles |
| Hors connexion, coupure, réponse perdue, conflit entre deux téléphones | `EndToEndTest` |
| Tableau de bord, 12 pages, français et arabe | `admin-web/test` |
| Alertes de quota, ménage des photos | `2-scenario` |
| Sauvegarde et restauration | GitHub Actions |
| Reprise des données 1.0.0 et 1.1.0 | `MigrationTest` |

## Attend une action du propriétaire
Fin de la liste d'essais à la main, SMTP pour « mot de passe oublié », Firebase pour des notifications immédiates, recherche de marque, avis juridique (INPDP).

## Pas fait
- Paiement en ligne et abonnements : il faut un contrat avec un prestataire.
- Vidéos en ligne : la base prévoit le réglage, l'envoi n'est pas écrit. Une vidéo reste sur le téléphone.
- Assistant en ligne et recherche par photo : payants.
- Messages vocaux, appels d'offres, boutiques à plusieurs vendeurs, suivi d'un transporteur.
- Application Windows. Site public pour les acheteurs : seule l'administration est sur le Web.

## Bogue connu des essais
Sous Robolectric, une fenêtre avec champ de texte ne peut pas être essayée (robolectric/robolectric#9043). À vérifier sur un vrai téléphone.
