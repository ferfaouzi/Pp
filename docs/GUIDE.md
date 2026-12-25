# Guide

[النسخة بالتونسي](GUIDE-TN.md) · Mise en ligne : [DEPLOYMENT.md](../DEPLOYMENT.md)

## Dans l'application

1. **Créer un compte.** Mon espace, « Se connecter », « Créer un compte » : nom, e-mail, mot de passe. C'est gratuit. On peut regarder les annonces sans compte.
2. **Chercher.** Tapez un mot dans Explorer, même avec une petite faute. Filtres : gouvernorat, délégation, prix, état, gros, en stock, « Autour de moi ».
3. **Publier.** Suivez les étapes. Le brouillon s'enregistre seul. Sans réseau, l'annonce reste « En attente d'envoi » et part au retour de la connexion. « En vérification » : un modérateur la regarde d'abord.
4. **Vendre en gros.** Choisissez « Vente en gros », puis donnez un prix par quantité et une quantité minimum.
5. **Votre numéro.** Il est facultatif et caché. Activez « Montrer mon numéro » si vous voulez être appelé ; seules les personnes connectées le verront.
6. **Écrire.** « Contacter » ouvre une conversation avec le vendeur, avec photos si besoin.
7. **Négocier.** « Négocier », quantité et prix. L'autre personne accepte, refuse ou propose un autre prix. Une offre sans réponse expire après 7 jours.
8. **Après l'accord.** L'acheteur passe la commande, le vendeur confirme puis expédie, l'acheteur confirme la réception et donne un avis. **Un accord n'est pas un paiement** : TUNISOUM n'encaisse rien.
9. **Un problème ?** Signalez l'annonce ou la personne, bloquez-la, ou ouvrez un litige depuis la commande.
10. **Annonce expirée.** Après 60 jours elle se retire. « Remettre en ligne » la relance.
11. **Deux téléphones.** Si la même annonce a changé des deux côtés, l'application demande quelle version garder.
12. **Vos données.** Paramètres : télécharger ou supprimer votre compte. Terminez d'abord les commandes en cours.

**Conseils.** Voyez l'objet avant de payer. N'envoyez jamais d'acompte à une personne inconnue, ni mot de passe, ni code.

## Dans le tableau de bord

L'adresse est donnée par GitHub après la publication. Connectez-vous avec votre compte de l'application. Il faut un rôle.

| Page | À quoi elle sert |
|---|---|
| Vue d'ensemble | Personnes, annonces, signalements, place utilisée |
| Annonces | Accepter, refuser avec une raison, mettre en avant |
| Signalements | Lire et classer |
| Personnes | Chercher, suspendre, vérifier, donner un rôle |
| Commandes | Trancher un litige. Aucun argent ne passe ici |
| Catégories | Ajouter, renommer, masquer |
| Publicités | Texte, image, dates, gouvernorat. Nombre de vues et de clics |
| Photos et quotas | Place restante, photos abandonnées |
| Réglages | Durée, nombre et taille des photos, message d'accueil |
| Rôles, Journal, Export | Droits de chaque rôle, historique, fichiers CSV |

**Rôles.** `SUPPORT` lit et traite les signalements. `MODERATOR` accepte, refuse et suspend. `ADMIN` gère le reste. `SUPERADMIN` donne les rôles.

**Chaque jour, cinq minutes.** Annonces à vérifier, signalements, puis la place restante. Une alerte arrive dans l'application à 50, 75, 90 et 95 %.

**Chaque mois.** Page Usage de Supabase pour le trafic, et téléchargement d'une sauvegarde.

## Importer des prix extérieurs

Radar des prix, « Importer un CSV ». Colonnes :

`source,title,brand,model,reference,condition,price,currency,delivery_fee,warranty,url,collected_at,attributes`

Obligatoires : `source`, `title`, `price`, `currency`, `collected_at` (AAAA-MM-JJ). `condition` : `NEW`, `VERY_GOOD`, `GOOD`, `REFURBISHED`, `TO_REPAIR` ou `FOR_PARTS`. Une ligne incorrecte est refusée et son numéro affiché.
