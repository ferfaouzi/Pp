# Essais

Dernier passage : 25 décembre 2026, version 1.2.0. « Exécuté » veut dire lancé réellement, avec le résultat donné. Les essais automatiques passent sur un Supabase local ; sur le service en ligne, il y a le contrôle de mise en ligne et les essais du propriétaire, plus bas.

## Exécutés

L'APK de l'émulateur différait de celui livré sur trois points : adresse locale en HTTP, clé de signature d'essai et HTTP autorisé.

| Ensemble | Résultat | Où |
|---|---|---|
| Règles d'accès de la base (`supabase/tests/1-rls`) | 11 sur 11 | Machine de développement et GitHub Actions |
| Scénario à plusieurs personnes (`supabase/tests/2-scenario`) | 16 sur 16 | Les deux |
| Tableau de bord dans Chromium, en français et en arabe (`admin-web/test`) | 7 sur 7 | Les deux |
| Sauvegarde chiffrée de la base en ligne | Faite, 20 Ko, pas encore restaurée | GitHub Actions |
| Sauvegarde chiffrée, remise à zéro, restauration, comparaison | Réussi | Les deux |
| Application avec plusieurs téléphones simulés et un vrai Supabase local (`EndToEndTest`) | 16 sur 16 | Les deux |
| Écrans, données, photos, thèmes, reprise des versions 1 et 2 | 49 sur 49 | Les deux |
| Règles métier (`:domain`) | 32 sur 32 | Les deux |
| Ancien serveur Ktor | 41 sur 41 | Développement et GitHub |
| Contrôle de mise en ligne (`check_online.mjs`) | 28 sur 28 | Service en ligne, depuis GitHub Actions |
| Bibliothèques comparées à OSV | 215, aucune faille connue | GitHub Actions |
| APK minifié (R8) relié au Supabase local, émulateur Android 9 : inscription, recherche, 400 DT, contre-offre à 450 DT reçue en direct, accord, fermeture, relecture hors connexion | Réussi | Développement |
| Analyse statique Android | 0 erreur, 36 avertissements | Les deux |

Le résultat à jour est toujours sur la [page Actions](https://github.com/ferfaouzi/Pp/actions/workflows/ci.yml).

## Le scénario demandé

| Étape | Essai |
|---|---|
| A et B s'inscrivent, A publie un moteur électrique avec photos, B le trouve | `2-scenario`, `EndToEndTest`, `MarketScreensTest` |
| B propose 400 DT, A répond 450 DT, B accepte, même état des deux côtés | Les trois |
| Fermer et rouvrir l'application : tout est encore là | `missionScenario400Then450ThenAgreementSurvivesARestart` |
| Couper puis rétablir le réseau, réponse perdue, sans doublon | `lostAnswersNeverCreateDuplicates`, `chatWorksOfflineInOrderAndCanBeBlocked` |
| Deux modifications en même temps | `theSameListingChangedOnTwoPhonesAsksWhichVersionToKeep`, `2-scenario` |
| Accès non autorisé | `1-rls` |
| Compte suspendu | `aSuspendedAccountCanNoLongerActAndItsListingsDisappear` |
| Place pleine et alertes de quota | `2-scenario`, avec un quota abaissé pour l'essai |
| Photos : envoi, refus, effacement | `2-scenario` |
| Suppression et confidentialité | `exportAndErasureWork`, `1-rls` |

## Confirmé par le propriétaire sur le service en ligne

25 décembre 2026, version 1.2.0, vrais téléphones :

- Compte créé, annonce publiée avec photo en 4G, visible dans le tableau de bord, mise en avant visible dans l'application (captures reçues).
- Essai entre deux téléphones déclaré réussi. Le détail des étapes n'a pas été noté : la liste ci-dessous reste à cocher point par point.

## À faire à la main

À cocher un par un, avec deux téléphones et deux connexions différentes (Wi-Fi et 4G).

- [ ] Installer l'APK sur un vrai téléphone et créer deux comptes.
- [ ] A publie avec trois photos prises par l'appareil. B voit l'annonce depuis un autre réseau.
- [ ] B propose 400 DT, A répond 450 DT, B accepte. Les deux écrans disent « accord », aucun ne dit « payé ».
- [ ] Mettre B en mode avion, écrire un message, revenir en ligne : il part une seule fois.
- [ ] Fermer l'application, attendre 15 à 30 minutes : la notification arrive. Certaines marques bloquent le travail en arrière-plan ; notez la marque.
- [ ] « Autour de moi » avec la localisation activée, puis refusée.
- [ ] Un message contenant un champ de texte dans une fenêtre (contre-offre, litige) avec le clavier à l'écran.
- [ ] L'application en arabe et avec de grands caractères.
- [ ] Le convertisseur affiche un taux avec sa date. Le service de taux n'a jamais pu être appelé depuis la machine de développement.
- [ ] Le tableau de bord sur son adresse réelle, avec votre compte.
- [ ] Télécharger une sauvegarde GitHub et vérifier qu'elle s'ouvre avec votre phrase.
- [ ] Mot de passe oublié, une fois le SMTP réglé.

## Pas couverts

Essai de charge, test d'intrusion externe, mesure de batterie, tablettes physiques.
