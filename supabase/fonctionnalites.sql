-- ════════════════════════════════════════════════════════════════════
--  M3alam — Nouvelles fonctionnalités
--
--  À exécuter APRÈS securite.sql, dans Supabase : SQL Editor → New query
--  → coller → Run. Relançable sans danger. Tout ou rien (transaction).
--
--   1. Demandes de devis (table quotes)
--   2. Vues des profils artisans (table artisan_views)
--   3. Statistiques de visites du site (table site_visits)
--   4. Chiffres publics de la page d'accueil (fonction public_stats)
-- ════════════════════════════════════════════════════════════════════

begin;

-- ─────────────────────────────────────────────
-- 1. DEMANDES DE DEVIS
-- ─────────────────────────────────────────────
create table if not exists public.quotes (
  id             uuid primary key default gen_random_uuid(),
  artisan_id     text not null references public.artisans(id) on delete cascade,
  client_user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  client_name    text not null default '',
  client_phone   text not null default '',
  city           text not null default '',
  description    text not null,
  preferred_date text not null default '',
  status         text not null default 'nouveau'
                 check (status in ('nouveau','vu','accepte','refuse','termine','annule')),
  artisan_reply  text not null default '',
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  constraint quotes_lengths check (
    char_length(description) between 10 and 2000
    and char_length(client_name) <= 120 and char_length(client_phone) <= 40
    and char_length(city) <= 80 and char_length(preferred_date) <= 80
    and char_length(artisan_reply) <= 1000)
);
create index if not exists quotes_artisan_idx on public.quotes (artisan_id, created_at desc);
create index if not exists quotes_client_idx  on public.quotes (client_user_id, created_at desc);
alter table public.quotes enable row level security;

create or replace function public.is_artisan_owner(p_artisan_id text)
returns boolean language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.artisans where id = p_artisan_id and user_id = auth.uid());
$$;
grant execute on function public.is_artisan_owner(text) to anon, authenticated;

-- Qui peut changer quoi : l'artisan répond (statut + réponse),
-- le client peut seulement annuler. Anti-spam : 10 demandes / heure.
create or replace function public.quotes_guard()
returns trigger language plpgsql set search_path = public as $$
begin
  if current_user not in ('anon', 'authenticated') or public.is_admin() then
    new.updated_at := now();
    return new;
  end if;
  if tg_op = 'INSERT' then
    new.client_user_id := auth.uid();
    new.status := 'nouveau';
    new.artisan_reply := '';
    new.created_at := now();
    if (select count(*) from public.quotes
        where client_user_id = auth.uid() and created_at > now() - interval '1 hour') >= 10 then
      raise exception 'Trop de demandes, réessayez plus tard';
    end if;
  else
    if public.is_artisan_owner(old.artisan_id) then
      -- l'artisan ne modifie que le statut et sa réponse
      new.id := old.id; new.artisan_id := old.artisan_id; new.client_user_id := old.client_user_id;
      new.client_name := old.client_name; new.client_phone := old.client_phone; new.city := old.city;
      new.description := old.description; new.preferred_date := old.preferred_date;
      new.created_at := old.created_at;
      if new.status = 'annule' then new.status := old.status; end if;
    else
      -- le client peut seulement annuler sa demande
      new := old;
      new.status := 'annule';
    end if;
  end if;
  new.updated_at := now();
  return new;
end $$;

drop trigger if exists quotes_guard on public.quotes;
create trigger quotes_guard before insert or update on public.quotes
  for each row execute function public.quotes_guard();

do $$
declare p record;
begin
  for p in select policyname, tablename from pg_policies
           where schemaname = 'public' and tablename in ('quotes','artisan_views','site_visits')
  loop
    execute format('drop policy %I on public.%I', p.policyname, p.tablename);
  end loop;
end $$;

create policy quotes_insert_client on public.quotes
  for insert with check (
    auth.uid() is not null
    and client_user_id = auth.uid()
    and not public.is_artisan_owner(artisan_id));
create policy quotes_select_parties on public.quotes
  for select using (client_user_id = auth.uid() or public.is_artisan_owner(artisan_id) or public.is_admin());
create policy quotes_update_parties on public.quotes
  for update using (client_user_id = auth.uid() or public.is_artisan_owner(artisan_id) or public.is_admin())
  with check (client_user_id = auth.uid() or public.is_artisan_owner(artisan_id) or public.is_admin());
create policy quotes_delete_admin on public.quotes
  for delete using (public.is_admin());

-- ─────────────────────────────────────────────
-- 2. VUES DES PROFILS ARTISANS
-- ─────────────────────────────────────────────
create table if not exists public.artisan_views (
  artisan_id text primary key references public.artisans(id) on delete cascade,
  views      bigint not null default 0
);
alter table public.artisan_views enable row level security;
create policy artisan_views_select_all on public.artisan_views for select using (true);

create or replace function public.track_profile_view(p_artisan_id text)
returns void language plpgsql volatile security definer set search_path = public as $$
begin
  -- l'artisan qui consulte sa propre fiche ne compte pas
  if public.is_artisan_owner(p_artisan_id) then return; end if;
  if not exists (select 1 from public.artisans where id = p_artisan_id) then return; end if;
  insert into public.artisan_views (artisan_id, views) values (p_artisan_id, 1)
  on conflict (artisan_id) do update set views = public.artisan_views.views + 1;
end $$;
revoke all on function public.track_profile_view(text) from public;
grant execute on function public.track_profile_view(text) to anon, authenticated;

-- ─────────────────────────────────────────────
-- 3. VISITES DU SITE
-- ─────────────────────────────────────────────
create table if not exists public.site_visits (
  day      date primary key,
  visits   bigint not null default 0,   -- pages d'accueil / recherche affichées
  visitors bigint not null default 0    -- sessions de navigation (≈ visiteurs)
);
alter table public.site_visits enable row level security;
create policy site_visits_select_admin on public.site_visits for select using (public.is_admin());
create policy site_visits_delete_admin on public.site_visits for delete using (public.is_admin());

create or replace function public.track_visit(p_new_visitor boolean)
returns void language sql volatile security definer set search_path = public as $$
  insert into public.site_visits (day, visits, visitors)
  values (current_date, 1, case when p_new_visitor then 1 else 0 end)
  on conflict (day) do update set
    visits   = public.site_visits.visits + 1,
    visitors = public.site_visits.visitors + case when p_new_visitor then 1 else 0 end;
$$;
revoke all on function public.track_visit(boolean) from public;
grant execute on function public.track_visit(boolean) to anon, authenticated;

-- ─────────────────────────────────────────────
-- 4. CHIFFRES PUBLICS (page d'accueil) — uniquement des totaux
-- ─────────────────────────────────────────────
create or replace function public.public_stats()
returns jsonb language sql stable security definer set search_path = public as $$
  select jsonb_build_object(
    'artisans',  (select count(*) from public.artisans),
    'verified',  (select count(*) from public.artisans where verified),
    'cities',    (select count(distinct lower(trim(city))) from public.artisans where coalesce(trim(city),'') <> ''),
    'clients',   (select count(*) from public.users),
    'reviews',   (select count(*) from public.reviews),
    'rating',    (select round(avg(rating)::numeric, 1) from public.reviews),
    'quotes',    (select count(*) from public.quotes)
  );
$$;
revoke all on function public.public_stats() from public;
grant execute on function public.public_stats() to anon, authenticated;

commit;
