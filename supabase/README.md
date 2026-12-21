# Sécurisation de M3alam — guide de mise en ligne

Cette mise à jour corrige les failles suivantes :

| Avant | Après |
|---|---|
| Clé **secrète** Cloudinary écrite dans `index.html` (dépôt public) | Retirée : l'upload passe uniquement par le preset non signé |
| Mot de passe admin écrit en clair dans le code | Admin = vrai compte Supabase Auth déclaré dans la table `admins` |
| Mots de passe des comptes stockés **en clair** et envoyés à chaque visiteur | Comptes gérés par **Supabase Auth** (mots de passe chiffrés) |
| N'importe qui pouvait modifier ou supprimer artisans, avis, photos, réglages | Règles **RLS** : chacun ne modifie que ses données ; l'admin gère le reste |
| Un artisan pouvait se donner le badge « vérifié » | Seul l'admin peut changer `verified` |
| Avis, bios, noms affichés sans filtrage (injection de code possible) | Tout le contenu saisi est échappé avant affichage |

Corrections annexes : les notes des artisans s'affichent enfin dans les résultats,
le nombre de clients de l'admin vient de la base (et non plus du navigateur),
le lien Facebook est corrigé, et un lien « Mot de passe oublié ? » a été ajouté.

Les anciens comptes **continuent de fonctionner** : à leur première connexion avec
leur ancien mot de passe, ils sont automatiquement transférés vers Supabase Auth.

---

## ⚠️ Étape 0 — À faire tout de suite, avant le reste

**Révoquer la clé secrète Cloudinary**, qui est visible publiquement dans
l'historique du dépôt GitHub (la supprimer du code ne suffit pas) :

Cloudinary → *Settings* → *API Keys* → générer une nouvelle clé, puis désactiver
l'ancienne.

Profitez-en pour restreindre le preset `m3alam_unsigned`
(*Settings* → *Upload* → *Upload presets*) : formats `jpg, png, webp`,
taille max ~5 Mo, dossier `m3alam`.

---

## Étape 1 — Sauvegarde

Supabase → *Database* → *Backups* (ou exporter chaque table en CSV depuis le
*Table Editor*).

## Étape 2 — Réglages d'authentification Supabase

Supabase → *Authentication* → *URL Configuration* :

- **Site URL** : l'adresse du site (ex. `https://drfpmeknes.github.io/M3alam/`)
- **Redirect URLs** : ajouter la même adresse

Supabase → *Authentication* → *Providers* → *Email* :

- **Confirm email** activé (recommandé) : chaque nouvel inscrit reçoit un lien à
  cliquer avant de pouvoir se connecter. Le site gère les deux cas.

## Étape 3 — Migration de la base (même moment que la mise en ligne du site)

> Le nouveau site et la nouvelle base vont ensemble : l'ancien site ne fonctionne
> plus après la migration, et le nouveau site ne fonctionne pas sans elle.
> Faites les deux à quelques minutes d'intervalle.

1. Supabase → *SQL Editor* → *New query*
2. Coller tout le contenu de [`securite.sql`](./securite.sql) → **Run**
3. Le script est en une seule transaction : s'il affiche une erreur, **rien n'a
   été modifié** — envoyez-moi le message d'erreur.
4. Publier le nouveau `index.html` (fusionner la branche dans `main`).

## Étape 4 — Créer le compte administrateur

1. Supabase → *Authentication* → *Users* → *Add user* → *Create new user*
   - Email : celui de l'admin
   - Mot de passe : **nouveau** et fort (l'ancien était public)
   - Cocher *Auto Confirm User*
2. *SQL Editor* :

```sql
insert into public.admins (user_id)
select id from auth.users where email = 'admin@m3alam.ma'
on conflict do nothing;
```

## Étape 5 — Vérifications rapides

- Se connecter avec un ancien compte artisan → le tableau de bord s'ouvre.
- Se connecter en admin → l'espace admin s'ouvre.
- Se déconnecter, puis dans la console du navigateur :
  `supa.from('users').select('*').then(console.log)` → doit renvoyer une liste vide.

---

## Comment ça a été testé

Le script SQL et le site ont été testés sur une base PostgreSQL locale imitant
Supabase (rôles `anon` / `authenticated`, PostgREST 12, authentification simulée),
avec un navigateur Chromium : migration d'anciens comptes, inscription client et
artisan (avec et sans confirmation email), profil, photo, avis, tentatives de
triche (badge vérifié, modification d'une autre fiche, injection de code),
administration. Le schéma de vos tables a été **déduit du code** : si une colonne
diffère chez vous, le script s'arrêtera sans rien modifier.

## Points restant à améliorer

- La colonne `email` des artisans reste lisible publiquement (le téléphone l'est
  aussi, c'est voulu pour le contact). On pourra la masquer dans une prochaine étape.
- Le preset Cloudinary non signé permet à n'importe qui d'envoyer des images sur
  votre compte : à limiter (étape 0), ou à remplacer plus tard par Supabase Storage.
