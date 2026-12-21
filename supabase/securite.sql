-- ════════════════════════════════════════════════════════════════════
--  M3alam — Migration de sécurité Supabase
--
--  À exécuter UNE FOIS dans Supabase : SQL Editor → New query → coller → Run.
--  Le script peut être relancé sans danger (il est idempotent).
--
--  Ce qu'il fait :
--   1. Crée la table `admins` et la fonction `is_admin()`.
--   2. Relie chaque artisan / client à un compte Supabase Auth (`user_id`).
--   3. Retire les mots de passe en clair des tables publiques : ils sont
--      chiffrés (bcrypt) dans un schéma privé, le temps que chaque ancien
--      compte se reconnecte une fois et soit migré vers Supabase Auth.
--   4. Active les règles RLS : chacun ne peut modifier que ses propres
--      données ; seul l'admin peut vérifier, supprimer, modifier les réglages.
--   5. Ajoute des contrôles (format des identifiants, URLs d'images, notes).
--
--  Après l'exécution : voir la section « ÉTAPE FINALE » tout en bas
--  pour déclarer le compte administrateur.
-- ════════════════════════════════════════════════════════════════════

-- Tout le script s'exécute en une seule transaction : en cas d'erreur, rien n'est modifié.
begin;

create extension if not exists pgcrypto with schema extensions;

-- ─────────────────────────────────────────────
-- 1. ADMINISTRATEURS
-- ─────────────────────────────────────────────
create table if not exists public.admins (
  user_id uuid primary key references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);
alter table public.admins enable row level security;

create or replace function public.is_admin()
returns boolean
language sql stable security definer
set search_path = public
as $$
  select exists (select 1 from public.admins where user_id = auth.uid());
$$;

-- ─────────────────────────────────────────────
-- 2. LIEN AVEC SUPABASE AUTH
-- ─────────────────────────────────────────────
-- Colonnes utilisées par le site mais absentes de certaines bases
alter table public.artisans add column if not exists avatar_url text default '';
alter table public.artisans add column if not exists created_at timestamptz not null default now();
alter table public.artisans add column if not exists user_id uuid unique references auth.users(id) on delete set null;
alter table public.users    add column if not exists user_id uuid unique references auth.users(id) on delete set null;
alter table public.reviews  add column if not exists user_id uuid references auth.users(id) on delete set null;

-- ─────────────────────────────────────────────
-- 3. MOTS DE PASSE : sortie des tables publiques
-- ─────────────────────────────────────────────
-- Le schéma `private` n'est pas exposé par l'API REST de Supabase.
create schema if not exists private;
revoke all on schema private from public, anon, authenticated;

create table if not exists private.legacy_passwords (
  email      text primary key,      -- en minuscules
  kind       text not null check (kind in ('artisan','user')),
  account_id text not null,
  pwd_hash   text not null          -- bcrypt, jamais en clair
);

do $$
begin
  -- Artisans (prioritaires si un même email existe dans les deux tables)
  if exists (select 1 from information_schema.columns
             where table_schema='public' and table_name='artisans' and column_name='password') then
    insert into private.legacy_passwords (email, kind, account_id, pwd_hash)
    select lower(trim(email)), 'artisan', id, extensions.crypt(password, extensions.gen_salt('bf'))
    from public.artisans
    where email is not null and trim(email) <> '' and password is not null and password <> ''
    on conflict (email) do nothing;
    alter table public.artisans drop column password;
  end if;

  if exists (select 1 from information_schema.columns
             where table_schema='public' and table_name='users' and column_name='password') then
    insert into private.legacy_passwords (email, kind, account_id, pwd_hash)
    select lower(trim(email)), 'user', id, extensions.crypt(password, extensions.gen_salt('bf'))
    from public.users
    where email is not null and trim(email) <> '' and password is not null and password <> ''
    on conflict (email) do nothing;
    alter table public.users drop column password;
  end if;
end $$;

-- Vérifie un ancien mot de passe (avant migration vers Supabase Auth).
create or replace function public.legacy_check(p_email text, p_password text)
returns boolean
language plpgsql stable security definer
set search_path = public, extensions
as $$
declare v_hash text;
begin
  select pwd_hash into v_hash from private.legacy_passwords where email = lower(trim(p_email));
  if v_hash is null then return false; end if;
  return v_hash = extensions.crypt(p_password, v_hash);
end $$;

-- Rattache l'ancien profil au compte Supabase Auth connecté, puis efface
-- l'ancien mot de passe. Appelée par le site juste après chaque connexion.
create or replace function public.claim_legacy_account(p_password text)
returns jsonb
language plpgsql volatile security definer
set search_path = public, extensions
as $$
declare
  v_email text;
  r private.legacy_passwords%rowtype;
begin
  if auth.uid() is null then
    return jsonb_build_object('claimed', false);
  end if;
  select lower(email) into v_email from auth.users where id = auth.uid();
  select * into r from private.legacy_passwords where email = v_email;
  if not found or r.pwd_hash <> extensions.crypt(p_password, r.pwd_hash) then
    return jsonb_build_object('claimed', false);
  end if;
  if r.kind = 'artisan' then
    update public.artisans set user_id = auth.uid() where id = r.account_id and user_id is null;
  else
    update public.users    set user_id = auth.uid() where id = r.account_id and user_id is null;
  end if;
  delete from private.legacy_passwords where email = v_email;
  return jsonb_build_object('claimed', true, 'kind', r.kind);
end $$;

revoke all on function public.legacy_check(text, text)        from public;
revoke all on function public.claim_legacy_account(text)      from public, anon;
grant execute on function public.legacy_check(text, text)     to anon, authenticated;
grant execute on function public.claim_legacy_account(text)   to authenticated;
grant execute on function public.is_admin()                   to anon, authenticated;

-- ─────────────────────────────────────────────
-- 4. CONTRÔLES DE DONNÉES
--    (NOT VALID : ne bloque pas les lignes existantes, seulement les nouvelles)
-- ─────────────────────────────────────────────
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'artisans_id_format') then
    alter table public.artisans add constraint artisans_id_format
      check (id ~ '^[A-Za-z0-9_-]{1,64}$') not valid;
  end if;
  if not exists (select 1 from pg_constraint where conname = 'artisans_avatar_url_https') then
    alter table public.artisans add constraint artisans_avatar_url_https
      check (avatar_url is null or avatar_url = '' or avatar_url ~ '^https://res\.cloudinary\.com/') not valid;
  end if;
  if not exists (select 1 from pg_constraint where conname = 'photos_url_https') then
    alter table public.photos add constraint photos_url_https
      check (data_url is null or data_url = '' or data_url ~ '^https://res\.cloudinary\.com/') not valid;
  end if;
  if not exists (select 1 from pg_constraint where conname = 'reviews_rating_range') then
    alter table public.reviews add constraint reviews_rating_range
      check (rating between 1 and 5) not valid;
  end if;
end $$;

-- Un artisan ne peut pas se donner lui-même le badge « vérifié »,
-- ni changer le propriétaire ou l'identifiant de sa fiche.
create or replace function public.protect_artisan_columns()
returns trigger
language plpgsql
set search_path = public
as $$
begin
  -- Les fonctions internes (claim_legacy_account) et l'admin ne sont pas limités.
  if current_user not in ('anon', 'authenticated') or public.is_admin() then
    return new;
  end if;
  if tg_op = 'INSERT' then
    new.verified := false;
  else
    new.verified := old.verified;
    new.user_id  := old.user_id;
    new.id       := old.id;
  end if;
  return new;
end $$;

drop trigger if exists protect_artisan_columns on public.artisans;
create trigger protect_artisan_columns
  before insert or update on public.artisans
  for each row execute function public.protect_artisan_columns();

-- ─────────────────────────────────────────────
-- 5. RÈGLES D'ACCÈS (RLS)
-- ─────────────────────────────────────────────
alter table public.artisans enable row level security;
alter table public.users    enable row level security;
alter table public.reviews  enable row level security;
alter table public.photos   enable row level security;
alter table public.settings enable row level security;

-- On repart de zéro : suppression des anciennes règles éventuelles.
do $$
declare p record;
begin
  for p in select policyname, tablename from pg_policies
           where schemaname = 'public'
             and tablename in ('artisans','users','reviews','photos','settings','admins')
  loop
    execute format('drop policy %I on public.%I', p.policyname, p.tablename);
  end loop;
end $$;

-- admins : chacun peut seulement savoir s'il est lui-même admin.
create policy admins_select_self on public.admins
  for select using (user_id = auth.uid());

-- artisans : fiches publiques ; modification par le propriétaire ou l'admin.
create policy artisans_select_all on public.artisans
  for select using (true);
create policy artisans_insert_own on public.artisans
  for insert with check (user_id = auth.uid() or public.is_admin());
create policy artisans_update_own on public.artisans
  for update using (user_id = auth.uid() or public.is_admin())
  with check (user_id = auth.uid() or public.is_admin());
create policy artisans_delete_admin on public.artisans
  for delete using (public.is_admin());

-- users (clients) : données privées, visibles par la personne et l'admin.
create policy users_select_own on public.users
  for select using (user_id = auth.uid() or public.is_admin());
create policy users_insert_own on public.users
  for insert with check (user_id = auth.uid());
create policy users_update_own on public.users
  for update using (user_id = auth.uid()) with check (user_id = auth.uid());
create policy users_delete_admin on public.users
  for delete using (public.is_admin());

-- reviews : lecture publique ; un avis signé par un compte connecté,
-- impossible de noter sa propre fiche ; suppression par l'auteur ou l'admin.
create policy reviews_select_all on public.reviews
  for select using (true);
create policy reviews_insert_auth on public.reviews
  for insert with check (
    auth.uid() is not null
    and user_id = auth.uid()
    and not exists (select 1 from public.artisans a
                    where a.id = artisan_id and a.user_id = auth.uid())
  );
create policy reviews_delete_own_or_admin on public.reviews
  for delete using (user_id = auth.uid() or public.is_admin());

-- photos : lecture publique ; gestion par l'artisan propriétaire ou l'admin.
create policy photos_select_all on public.photos
  for select using (true);
create policy photos_insert_own on public.photos
  for insert with check (
    public.is_admin()
    or exists (select 1 from public.artisans a where a.id = artisan_id and a.user_id = auth.uid())
  );
create policy photos_update_own on public.photos
  for update using (
    public.is_admin()
    or exists (select 1 from public.artisans a where a.id = artisan_id and a.user_id = auth.uid())
  ) with check (
    public.is_admin()
    or exists (select 1 from public.artisans a where a.id = artisan_id and a.user_id = auth.uid())
  );
create policy photos_delete_own on public.photos
  for delete using (
    public.is_admin()
    or exists (select 1 from public.artisans a where a.id = artisan_id and a.user_id = auth.uid())
  );

-- settings (villes, métiers, pubs, textes) : lecture publique, écriture admin.
create policy settings_select_all on public.settings
  for select using (true);
create policy settings_insert_admin on public.settings
  for insert with check (public.is_admin());
create policy settings_update_admin on public.settings
  for update using (public.is_admin()) with check (public.is_admin());
create policy settings_delete_admin on public.settings
  for delete using (public.is_admin());

commit;

-- ════════════════════════════════════════════════════════════════════
--  ÉTAPE FINALE — déclarer l'administrateur
--
--  1. Supabase → Authentication → Users → « Add user » → « Create new user »
--     avec l'email admin et un NOUVEAU mot de passe fort (cochez
--     « Auto Confirm User »).
--  2. Exécutez ensuite cette ligne en remplaçant l'email :
--
--  insert into public.admins (user_id)
--  select id from auth.users where email = 'admin@m3alam.ma'
--  on conflict do nothing;
-- ════════════════════════════════════════════════════════════════════
