# Guide

## Utilisateur
1. **Première ouverture** : choisissez la langue et le thème. Les deux se changent ensuite dans Mon espace, puis Paramètres.
2. **Chercher** : tapez un mot dans Explorer, même avec une petite faute. Les filtres sont à droite de la barre. Quatre affichages : grille, liste, grandes photos, tableau professionnel.
3. **Voir un produit** : touchez la photo pour le plein écran, puis pincez ou touchez deux fois pour zoomer.
4. **Négocier** : « Négocier », quantité, prix, enregistrer. Envoyez ensuite l'offre par WhatsApp, SMS ou une autre application, et notez la réponse reçue.
5. **Publier** : jusqu'à neuf étapes. Le brouillon s'enregistre tout seul. L'annonce reste sur votre téléphone tant que le serveur n'est pas en service ; vous pouvez la partager tout de suite.
6. **Masquer les exemples** : Paramètres, « Afficher les annonces DEMO ».

## Administrateur
- **Catégories** : modifiez les tables de `tools/build_catalog.py`, lancez le script, recompilez. Aucun code Android à toucher. L'administration à distance viendra avec le serveur.
- **Prix externes** : Radar des prix, « Importer un CSV ». Colonnes :

  `source,title,brand,model,reference,condition,price,currency,delivery_fee,warranty,url,collected_at,attributes`

  Obligatoires : `source`, `title`, `price`, `currency`, `collected_at` (AAAA-MM-JJ). `condition` : `NEW`, `VERY_GOOD`, `GOOD`, `REFURBISHED`, `TO_REPAIR` ou `FOR_PARTS`. `attributes` : `storage=1 To;ram=16 Go`. Les liens doivent être en `https://`. Une ligne incorrecte est refusée et son numéro affiché.
- **GitHub Actions** : `.github/workflows/android.yml` lance tests, lint et APK à chaque envoi sur `main`.
