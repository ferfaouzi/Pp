# État au 25 décembre 2026 (1.1.0)

## Fait et testé
| Domaine | Preuve |
| --- | --- |
| Compte par téléphone, profil, déconnexion partout, export, suppression | tests serveur et bout en bout |
| Publier, modifier, mettre en pause, supprimer, photos, prix de gros | tests serveur et bout en bout |
| Envoi hors connexion, coupure, réponse perdue, sans doublon | tests avec relais réseau coupé |
| Messagerie avec photos, blocage, signalement | bout en bout et parcours d'écran |
| Offre, contre-offre, accord, commande, réception, avis | parcours d'écran en français, arabe et anglais |
| Litiges, modération, rôles, exports CSV | tests serveur ; page d'administration ouverte et parcourue |
| Reprise des données 1.0.0 | test de migration |
| Installation Docker, HTTPS, sauvegarde, restauration | essai réel sur une machine de développement |

107 tests automatiques : 27 serveur, 54 application, 26 règles métier. Sur un émulateur Android 9, la version minifiée reliée au serveur a réussi connexion, annonces, photos, message et signalement.

## Pas encore fait
- Windows et Web.
- Notifications instantanées application fermée : il faut un compte Firebase.
- Paiement, abonnements, packs : il faut un contrat avec un prestataire. Le champ « sponsorisé » existe, rien n'est vendu.
- Recherche par photo et assistant en ligne : il faut une clé d'API et un budget.
- Messages vocaux, documents et vidéos en ligne ; une vidéo reste sur le téléphone.
- Appels d'offres, boutiques multi-vendeurs, négociation de plusieurs produits ensemble, suivi d'un transporteur.
- Favoris synchronisés entre appareils, export PDF, catégories modifiables depuis l'administration.
- Audit de sécurité externe, essai de charge, essai sur un vrai téléphone.

## Limites des essais
- Aucun SMS réel n'a été envoyé : la passerelle n'est pas choisie.
- Sous Robolectric, une boîte de dialogue avec champ de texte ne peut pas être testée (robolectric/robolectric#9043). Sur l'émulateur, elle fonctionne avec un clavier matériel ; avec le clavier à l'écran, l'affichage de l'émulateur s'est bloqué deux fois. À essayer sur un vrai téléphone.
- Les taux de change en ligne n'ont pas pu être appelés depuis la machine de développement.
