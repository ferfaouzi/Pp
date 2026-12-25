# Mettre TUNISOUM en ligne pour 0 DT

Tout se fait dans un navigateur, même sur un téléphone. Comptez 30 à 45 minutes. Aucune commande à taper.
Version en tunisien : [docs/GUIDE-TN.md](docs/GUIDE-TN.md).

**Règle d'or.** Une clé secrète va directement du service vers GitHub. Ne la collez jamais dans une conversation, un fichier du dépôt, un e-mail ou une capture : ce dépôt est public.

## 1. Créer le projet Supabase

1. Ouvrez <https://supabase.com/dashboard>, inscrivez-vous et choisissez l'offre **Free**.
   La page officielle des prix n'indique pas si une carte est demandée. Si on vous en demande une, arrêtez-vous là et dites-le : ce serait un changement de conditions.
2. **New project**. Nom : `tunisoum`. Région : **West EU (Paris)** ou une autre région d'Europe.
3. **Database Password** : utilisez le bouton de génération et gardez-le dans un gestionnaire de mots de passe. Il servira à l'étape 3.
4. Attendez que le projet soit prêt.

## 2. Créer le compte Cloudflare

1. Ouvrez <https://dash.cloudflare.com>, inscrivez-vous. L'offre gratuite de Pages suffit, sans nom de domaine.
2. Notez l'**Account ID** (identifiant du compte, visible dans le tableau de bord Cloudflare).
3. Page **API Tokens** : **Create Token**, **Custom Token**, **Get started**. Nom : `tunisoum`. Permission : **Account**, **Cloudflare Pages**, **Edit**. Puis **Continue to summary** et **Create Token**. Il ne s'affiche qu'une fois : passez tout de suite à l'étape 3.

## 3. Donner les clés à GitHub

Ouvrez <https://github.com/ferfaouzi/Pp/settings/secrets/actions>.

Onglet **Variables** (valeurs publiques, elles se trouvent dans l'APK) :

| Nom | Où la trouver |
|---|---|
| `SUPABASE_URL` | Supabase, bouton **Connect** : `https://….supabase.co` |
| `SUPABASE_PUBLISHABLE_KEY` | Supabase, **Settings**, **API Keys** : commence par `sb_publishable_`. S'il n'y en a pas, créez-la sur cette page |
| `SUPABASE_PROJECT_REF` | La partie entre `https://` et `.supabase.co` |

Onglet **Secrets** (valeurs secrètes) :

| Nom | Où la trouver |
|---|---|
| `SUPABASE_ACCESS_TOKEN` | <https://supabase.com/dashboard/account/tokens>. Limitez-le au projet `tunisoum` (voir plus bas) |
| `SUPABASE_DB_PASSWORD` | Facultatif : le mot de passe de l'étape 1. Il ne sert que si le jeton n'a pas le droit d'écrire dans la base |
| `BACKUP_PASSPHRASE` | Une phrase longue inventée par vous. Gardez-la : sans elle, une sauvegarde ne s'ouvre plus |
| `CLOUDFLARE_API_TOKEN` | Étape 2 |
| `CLOUDFLARE_ACCOUNT_ID` | Étape 2 |

**Droits du jeton Supabase**, en lecture et écriture : base de données (Database), réglages d'authentification (Auth), réglages de l'API (Data API), stockage (Storage), réglages du projet (Project settings). Si l'envoi répond « permission manquante », le message nomme le droit à ajouter.

**N'utilisez nulle part** la clé `sb_secret_…` ou `service_role`. Rien dans ce projet n'en a besoin, et la construction s'arrête si elle en trouve une.

## 4. Publier

La publication part seulement de la branche `main`. Quand `develop` y a été fusionnée :

1. Ouvrez <https://github.com/ferfaouzi/Pp/actions/workflows/ci.yml>, **Run workflow**, branche `main`.
2. Attendez la fin, environ 15 minutes. GitHub refait tous les essais, sauvegarde la base si elle existe, passe les migrations, envoie le tableau de bord, puis contrôle le résultat en ligne.
3. La page de résumé donne **l'adresse réelle du tableau de bord**, le détail des contrôles et l'APK dans **Artifacts** (`TuniSoum-2027-apk`).

S'il manque une clé, rien n'est publié et le résumé nomme ce qui manque.

## 5. Devenir administrateur

1. Installez l'APK et créez votre compte dans l'application, avec votre adresse e-mail.
2. Dans Supabase, **SQL Editor**, exécutez une seule fois, avec votre adresse :
   ```sql
   select app.make_superadmin('votre-adresse@exemple.com');
   ```
   La réponse doit être « C'est fait. »
3. Connectez-vous au tableau de bord avec ce compte. Les autres rôles se donnent ensuite dans la page « Personnes ».

## 6. Vérifier à deux téléphones

Suivez la [liste des essais à la main](TESTS.md#à-faire-à-la-main). C'est la seule étape que personne ne peut faire à votre place.

## Plus tard

**Mot de passe oublié.** Sans service d'e-mail, l'application ne peut pas envoyer de code. L'envoi fourni par Supabase est limité à 2 e-mails par heure et aux membres de votre équipe. Créez un compte chez un fournisseur SMTP qui a une offre gratuite, vérifiez ses conditions, remplissez **Authentication**, **Emails**, **SMTP Settings** dans Supabase, puis ajoutez la variable GitHub `SMTP_READY` = `1` et relancez la publication : le modèle d'e-mail avec le code est alors envoyé. En attendant, une personne qui oublie son mot de passe doit créer un autre compte.

**Confirmer les adresses.** Une fois le SMTP prêt, mettez `enable_confirmations` à `true` dans `supabase/config.jsonc`. À faire avant une ouverture au grand public : aujourd'hui, rien ne prouve qu'une adresse appartient à la personne.

**APK signé.** Il faut le même certificat à chaque version, sinon les téléphones refusent la mise à jour. Deux possibilités : le faire construire ici une fois l'adresse connue, ou ajouter les secrets `ANDROID_KEYSTORE_BASE64` et `ANDROID_KEYSTORE_PASSWORD`. L'APK de test de GitHub change de signature à chaque construction : désinstallez l'ancien avant d'installer le nouveau.

## Sauvegarde et retour en arrière

- Une sauvegarde **chiffrée** est faite avant chaque publication et chaque lundi (`Actions`, `Sauvegarde chiffrée`), gardée 90 jours. Téléchargez-en une de temps en temps. Les **photos** n'y sont pas.
- Restaurer : créez un projet neuf, passez les migrations, puis
  `BACKUP_PASSPHRASE=… tools/ci/restore.sh fichier.sql.gpg "postgresql://…"`. Le script refuse une base qui contient déjà des comptes.
- Une migration publiée ne se modifie jamais et ne peut pas effacer de données sans une ligne d'accord écrite dans le fichier. Pour corriger, on ajoute une nouvelle migration.
- GitHub arrête les tâches programmées d'un dépôt public après 60 jours sans activité. Relancez-les alors depuis la page Actions.

## En cas de problème

| Message | Que faire |
|---|---|
| « Confirm email est actif » | Supabase, **Authentication**, fournisseur **Email**, désactivez **Confirm email** pendant le pilote |
| « permission » ou 403 pendant les migrations | Complétez les droits du jeton Supabase |
| « Project paused » ou aucune réponse | Projet en pause après une semaine calme : ouvrez-le dans Supabase et relancez-le. Les données restent |
| Le tableau de bord dit « pas encore reliée » | Les deux variables Supabase manquaient à la publication : ajoutez-les et relancez |
| L'application dit « Pas encore connecté » | Cet APK a été construit sans adresse : prenez celui de la dernière publication |

Sources : [clés Supabase](https://supabase.com/docs/guides/getting-started/api-keys), [jetons](https://supabase.com/docs/guides/platform/personal-access-tokens), [régions](https://supabase.com/docs/guides/platform/regions), [Pages et GitHub](https://developers.cloudflare.com/pages/how-to/use-direct-upload-with-continuous-integration/), [modèles d'e-mail en offre gratuite](https://supabase.com/changelog/46599-changes-to-email-template-customisation-on-free-tier).
