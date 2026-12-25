# Sécurité

État au 25 décembre 2026, version 1.2.0. Preuves : [TESTS.md](TESTS.md). Aucun audit extérieur n'a été fait.

## Signaler une faille

N'ouvrez pas de ticket public avec les détails. Utilisez **Security**, **Report a vulnerability** sur la page GitHub du dépôt, si le propriétaire l'a activé (**Settings**, **Advanced Security**, **Private vulnerability reporting**).

## Ce qui est protégé, et comment

| Risque | Protection | Essayé |
|---|---|---|
| Lire les données d'autrui | RLS sur toutes les tables. Négociations, messages, commandes : seulement les deux personnes concernées | Oui |
| Écrire à la place d'un autre | Aucune écriture directe sur les tables sensibles. Tout passe par des fonctions SQL qui vérifient l'identité, l'état et les limites | Oui |
| Deviner un identifiant | La fonction répond « introuvable », comme si rien n'existait | Oui |
| Se donner un rôle | Rôles dans une table fermée. Le premier administrateur se crée seulement dans l'éditeur SQL de Supabase | Oui |
| Numéro de téléphone | Facultatif, caché par défaut. Donné à une personne connectée si le vendeur l'a permis, 40 par jour au plus | Oui |
| Adresse e-mail | Jamais envoyée aux autres personnes | Oui |
| Mot de passe | Géré par Supabase Auth, haché. 8 caractères au moins, lettres et chiffres | Oui |
| Session volée | Jeton d'accès d'une heure, renouvellement à usage unique, chiffré sur le téléphone par Android Keystore | En partie |
| Compte suspendu | Sessions coupées, connexion refusée, annonces masquées, chaque fonction refuse | Oui |
| Spam | Limites par compte ou par visiteur : 40 messages par minute, 60 nouvelles négociations, 100 enregistrements d'annonce et 20 signalements par jour, 50 annonces actives | Oui |
| Photos | WebP déclaré seulement, 600 Ko, dans son dossier, sans remplacement. Photos de conversation privées. Position GPS retirée au ré-encodage | Oui |
| Deux réponses en même temps | Verrou en base : une seule passe | Oui |
| Page d'administration | Aucun `innerHTML`, politique de contenu stricte, session dans l'onglet seulement. Les droits sont vérifiés par la base, pas par la page | Oui |
| Clé secrète publiée | Contrôle de tous les fichiers du dépôt à chaque envoi. L'application et la page refusent une clé autre que `sb_publishable_` | Oui |
| Bibliothèque vulnérable | 215 bibliothèques comparées à la base OSV à chaque envoi | Oui, 0 faille connue le 25/12/2026 |
| Migration destructrice | Refusée sans accord écrit dans le fichier ; sauvegarde chiffrée avant chaque publication | Oui |
| Départ d'une personne | Export et suppression du compte dans l'application. Les commandes restent chez l'autre personne, sans nom ni adresse | Oui |

La clé `sb_publishable_…` est faite pour être publique : elle se lit dans n'importe quel APK. Ce sont les règles de la base qui protègent les données.

## Risques qui restent

1. **Adresses e-mail non confirmées pendant le pilote.** On peut s'inscrire avec l'adresse d'un autre. Ne considérez aucune personne comme vérifiée. À corriger avant une ouverture large : SMTP puis confirmation obligatoire.
2. **Mot de passe oublié indisponible** sans SMTP. Un administrateur ne doit jamais accepter de changer un mot de passe sur simple message.
3. **Contenu des photos.** Supabase contrôle le type déclaré, pas le contenu réel du fichier. Un fichier déguisé peut être envoyé ; il est servi comme une image et l'application ne fait que l'afficher.
4. **Photos des annonces publiques.** Toute personne qui a l'adresse d'une photo peut la voir, y compris celle d'une annonce en pause ou refusée, jusqu'à son effacement.
5. **Limites par adresse Internet.** Beaucoup de téléphones partagent la même adresse chez les opérateurs mobiles : des visiteurs sans compte peuvent se gêner. À l'inverse, un attaquant qui change d'adresse passe à travers.
6. **Pas de double authentification** pour les administrateurs. Donnez peu de rôles, avec un mot de passe long et unique.
7. **Fichiers de GitHub Actions.** Le dépôt est public, donc les APK et les sauvegardes sont téléchargeables. Les sauvegardes sont chiffrées ; leur protection dépend de `BACKUP_PASSPHRASE`. Prenez une phrase longue et unique.
8. **Fraude entre personnes.** TUNISOUM n'encaisse rien et ne garantit aucune vente. Les annonces suspectes sont mises en attente, mais un escroc patient peut passer.
9. **Loi.** Aucune déclaration n'a été faite auprès de l'INPDP (protection des données en Tunisie) et les données sont en Europe. À voir avec un juriste avant l'ouverture au public.
10. **Non fait :** test d'intrusion externe, essai de charge.

## Règles de travail

- Aucun secret dans le dépôt. Les clés vont dans GitHub, **Settings**, **Secrets and variables**, **Actions**.
- Aucune clé `service_role` ou `sb_secret_` dans l'application, la page ou les workflows.
- **Un secret a fuité ?** Révoquez-le d'abord dans le service (Supabase, Cloudflare), puis remplacez-le dans GitHub. L'effacer du dépôt ne suffit pas.
- Si la clé de signature Android est perdue, les téléphones ne peuvent plus mettre l'application à jour. Gardez-en deux copies hors ligne.
