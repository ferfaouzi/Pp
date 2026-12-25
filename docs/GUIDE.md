# Guide

## Utilisateur
1. **Première ouverture** : choisissez la langue et le thème. Les deux se changent ensuite dans Mon espace, puis Paramètres.
2. **Chercher** : tapez un mot dans Explorer, même avec une petite faute. Les filtres sont à droite de la barre. Quatre affichages : grille, liste, grandes photos, tableau professionnel.
3. **Voir un produit** : touchez la photo pour le plein écran, puis pincez ou touchez deux fois pour zoomer.
4. **Se connecter** : Mon espace, « Se connecter », numéro de téléphone, code reçu par SMS. On peut regarder les annonces sans compte.
5. **Publier** : jusqu'à neuf étapes. Le brouillon s'enregistre tout seul. Sans réseau, l'annonce part au retour de la connexion. « En vérification » veut dire qu'un modérateur la regarde avant sa mise en ligne.
6. **Écrire au vendeur** : « Contacter », puis « Envoyer dans TUNISOUM ». « Afficher le numéro » permet aussi l'appel, WhatsApp ou SMS.
7. **Négocier et commander** : « Négocier », quantité, prix, envoyer. L'autre personne accepte, refuse ou propose un autre prix. Après un accord, l'acheteur passe la commande ; le vendeur confirme puis expédie ; l'acheteur confirme la réception et donne un avis. TUNISOUM n'encaisse rien.
8. **Problème** : signaler une annonce ou une personne, bloquer, ou ouvrir un litige depuis la commande.
9. **Mes données** : Paramètres, « Télécharger mes données » ou « Supprimer mon compte ».
10. **Sans serveur ou avec une annonce DEMO**, la négociation est un carnet personnel : vous notez vous-même la réponse reçue.
11. **Masquer les exemples** : Paramètres, « Afficher les annonces DEMO ».

## Administrateur
- **Page d'administration** : `https://votre-domaine/admin`, avec un numéro inscrit dans `ADMIN_PHONES`. Vue générale, annonces à vérifier, comptes, signalements, litiges, historique, exports CSV pour Excel.
- **Annonces à vérifier** : paiement à l'avance (`ADVANCE_PAYMENT`), lien externe, produit interdit, numéro dans le texte ou plusieurs signalements. Un refus demande une raison, montrée au vendeur.
- **Rôles** : le support consulte et traite les signalements ; un modérateur accepte, refuse et bloque ; un administrateur vérifie les vendeurs, tranche les litiges, met une annonce en avant et exporte ; l'administrateur principal donne les rôles.
- **Catégories** : modifiez les tables de `tools/build_catalog.py`, lancez le script, recompilez. Aucun code Android à toucher. Le serveur utilise le même fichier : reconstruisez-le aussi.
- **Prix externes** : Radar des prix, « Importer un CSV ». Colonnes :

  `source,title,brand,model,reference,condition,price,currency,delivery_fee,warranty,url,collected_at,attributes`

  Obligatoires : `source`, `title`, `price`, `currency`, `collected_at` (AAAA-MM-JJ). `condition` : `NEW`, `VERY_GOOD`, `GOOD`, `REFURBISHED`, `TO_REPAIR` ou `FOR_PARTS`. `attributes` : `storage=1 To;ram=16 Go`. Les liens doivent être en `https://`. Une ligne incorrecte est refusée et son numéro affiché.
- **GitHub Actions** : `.github/workflows/android.yml` lance tests, lint et APK et tests du serveur à chaque envoi sur `main` et `develop`.
