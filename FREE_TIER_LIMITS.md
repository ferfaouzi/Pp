# Quotas gratuits

Lus sur les pages officielles le **25 décembre 2026**. Ces conditions changent : vérifiez-les avant d'ouvrir au public.

## Ce que donnent les offres gratuites

| Service | Limite | Effet pour TUNISOUM |
|---|---|---|
| Supabase, base | 500 Mo | Suivie dans le tableau de bord |
| Supabase, fichiers | 1 Go | **Première limite atteinte.** Suivie |
| Supabase, trafic | 5 Go par mois, plus 5 Go servis par le cache | **Non mesurable depuis la base.** À lire dans Supabase, page Usage |
| Supabase, personnes actives | 50 000 par mois | Suivie |
| Supabase, temps réel | 200 connexions en même temps, 2 millions de messages par mois | Au-delà de 200, l'application repasse à une lecture toutes les 30 secondes |
| Supabase, pause | Après une semaine de faible activité | Relance à la main, données gardées |
| Supabase, sauvegarde | Aucune | Remplacée par la sauvegarde chiffrée de GitHub Actions |
| Supabase, e-mails | 2 par heure, vers l'équipe seulement | Pas de « mot de passe oublié » sans SMTP |
| Supabase, projets | 2 projets actifs | Un seul est utilisé |
| Cloudflare Pages | 500 constructions par mois, 20 000 fichiers | Très au-dessus du besoin |
| GitHub Actions | Gratuit pour un dépôt public avec les machines standard | Une vérification prend environ 15 minutes |
| GitHub, fichiers joints | 500 Mo | Les APK sont gardés 30 jours, les sauvegardes 90 |

Carte bancaire : Cloudflare annonce que Pages gratuit n'en demande pas. La page de prix de Supabase ne le précise pas ; ce point est à constater à l'inscription.

## Combien d'annonces avec 1 Go ?

Estimation, à remplacer par vos vraies mesures dans la page « Photos et quotas ». Une photo de 1 280 px en WebP pèse le plus souvent entre 100 et 250 Ko, et la miniature environ 20 Ko.

| Photos par annonce | Annonces environ |
|---|---|
| 3 | 1 500 à 2 800 |
| 6 (maximum réglé) | 750 à 1 400 |

Le trafic compte aussi : ouvrir une annonce avec 3 grandes photos coûte environ 0,5 Mo, donc 5 Go permettent de l'ordre de 10 000 ouvertures par mois, hors photos déjà gardées sur le téléphone.

## Ce que fait l'application pour rester dedans

- Photos converties en WebP sur le téléphone avant l'envoi : 1 280 px, qualité 78, 600 Ko au plus, 6 par annonce. Tout se règle dans « Réglages » sans refaire l'APK.
- Miniatures dans les listes et les conversations, grande photo seulement à l'ouverture, jusqu'à 120 Mo gardés sur le téléphone.
- Photos effacées avec l'annonce ; photos abandonnées retrouvées et effacées.
- Vidéos coupées.
- Recherche par pages de 24, lecture des nouveautés seulement, connexion temps réel uniquement quand l'application est ouverte.
- Vieilles notifications et traces techniques effacées toutes les heures.
- Relevé quotidien et **alerte aux administrateurs à 50, 75, 90 et 95 %** pour la base, les photos et les personnes actives. À 100 % de la place réglée, l'envoi de photos est refusé avec un message clair.

## Quand la limite approche

Dans l'ordre, sans payer : effacer les photos inutilisées, baisser à 4 photos par annonce, baisser la taille à 1 024 px, raccourcir la durée de publication. Ensuite seulement, l'offre payante de Supabase, dont le prix est à vérifier sur sa page.

**Pas de contournement.** Ce projet ne crée pas plusieurs comptes et n'envoie pas de fausses visites pour éviter la pause. La sauvegarde hebdomadaire est une vraie sauvegarde ; si elle suffit à éviter la pause, ce n'est pas son but et ce n'est pas garanti.

## Ce qui demande de l'argent, et l'alternative choisie

| Besoin | Pourquoi ce n'est pas inclus | À la place |
|---|---|---|
| Code par SMS | Chaque SMS se paie | E-mail et mot de passe |
| Notification immédiate application fermée | Demande un compte Firebase, gratuit mais non créé | Lecture toutes les 15 minutes environ |
| Google Play | Frais d'inscription | APK distribué directement |
| Nom de domaine | Payant | Adresse `.pages.dev` donnée par Cloudflare |
| Paiement en ligne | Contrat avec un prestataire | Paiement entre personnes, hors de TUNISOUM |

Sources : [prix Supabase](https://supabase.com/pricing), [pause](https://supabase.com/kb/faqs/platform/free-project-pausing), [limites des comptes](https://supabase.com/docs/guides/auth/rate-limits), [e-mails](https://supabase.com/docs/guides/auth/auth-smtp), [temps réel](https://supabase.com/docs/guides/realtime/limits), [Cloudflare Pages](https://developers.cloudflare.com/pages/platform/limits/), [GitHub Actions](https://docs.github.com/en/billing/concepts/product-billing/github-actions).
