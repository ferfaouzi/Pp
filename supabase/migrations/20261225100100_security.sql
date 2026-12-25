-- Outils communs, droits et règles par ligne (RLS).

create function app.fail(status int, code text, details text default null) returns void language plpgsql set search_path = '' as $$
begin
  -- « PTxxx » : l'API répond avec ce statut HTTP et ce code, que l'application traduit en phrase.
  raise exception using errcode = 'PT' || status, message = code, detail = coalesce(details, '');
end $$;
create function app.ms(t timestamptz) returns bigint language sql immutable set search_path = '' as $$ select (extract(epoch from t) * 1000)::bigint $$;
create function app.setting(k text) returns text language sql stable security definer set search_path = '' as $$ select value from app.settings where key = k $$;

-- Vrai pour un compte qui existe et n'est pas suspendu, même si son jeton est encore valable.
create function app.active() returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.profiles where id = auth.uid() and not suspended) $$;
create function app.caller() returns uuid language plpgsql stable security definer set search_path = '' as $$
declare s boolean;
begin
  select suspended into s from public.profiles where id = auth.uid();
  if s is null then perform app.fail(401, 'unauthorized'); end if;
  if s then perform app.fail(403, 'blocked'); end if;
  return auth.uid();
end $$;
create function app.role_of(u uuid) returns text language sql stable security definer set search_path = '' as $$ select coalesce((select role from public.admin_roles where user_id = u), 'USER') $$;
create function app.rank(r text) returns int language sql immutable set search_path = '' as $$ select coalesce(array_position(array['SUPPORT', 'MODERATOR', 'ADMIN', 'SUPERADMIN'], r), 0) $$;
create function app.can(p text) returns boolean language sql stable security definer set search_path = '' as $$
  select app.active() and exists (select 1 from public.admin_roles r where r.user_id = auth.uid() and (r.role = 'SUPERADMIN' or exists (select 1 from public.role_permissions x where x.role = r.role and x.permission = p))) $$;
create function app.need(p text) returns uuid language plpgsql stable security definer set search_path = '' as $$
begin perform app.caller(); if not app.can(p) then perform app.fail(403, 'forbidden'); end if; return auth.uid(); end $$;
create function app.is_member(c uuid) returns boolean language sql stable security definer set search_path = '' as $$ select exists (select 1 from public.conversation_members where conversation_id = c and user_id = auth.uid()) $$;
create function app.are_blocked(a uuid, b uuid) returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.blocks where (user_id = a and blocked_id = b) or (user_id = b and blocked_id = a)) $$;
create function app.is_public(l public.listings) returns boolean language sql stable security definer set search_path = '' as $$
  select l.removed_at is null and not l.paused and not l.expired and l.expires_at > now() and l.moderation = 'APPROVED' and exists (select 1 from public.profiles p where p.id = l.owner_id and not p.suspended) $$;
create function app.can_see_listing(i uuid) returns boolean language sql stable security definer set search_path = '' as $$
  select exists (select 1 from public.listings l where l.id = i and (app.is_public(l) or (l.owner_id = auth.uid() and l.removed_at is null))) or app.can('LISTINGS_READ') $$;

-- Adresse du visiteur vue par le premier relais, réduite à une empreinte qui change chaque jour.
create function app.visitor() returns text language sql stable security definer set search_path = '' as $$
  select left(encode(extensions.hmac(coalesce(auth.uid()::text, h ->> 'cf-connecting-ip', trim(split_part(coalesce(h ->> 'x-forwarded-for', ''), ',', 1))) || current_date::text, (select value from app.salt), 'sha256'), 'hex'), 24)
  from (select nullif(current_setting('request.headers', true), '')::json as h) x $$;
create function app.check_limit(k text, max_hits int, seconds int) returns void language plpgsql security definer set search_path = '' as $$
declare s bigint := floor(extract(epoch from now()) / seconds); n int;
begin
  insert into app.rate_limits values (k, s, 1, now() + make_interval(secs => seconds * 2)) on conflict (key, slot) do update set hits = app.rate_limits.hits + 1 returning hits into n;
  if n > max_hits then perform app.fail(429, 'too_many_requests'); end if;
end $$;

-- Même normalisation que l'application : sans accents ni tachkil, أإآ→ا, ة→ه, ى→ي, chiffres latins.
create function app.norm(s text) returns text language sql immutable parallel safe set search_path = '' as $$
  select trim(regexp_replace(translate(regexp_replace(normalize(lower(coalesce(s, '')), NFD), '[\u0300-\u036f\u0610-\u061a\u064b-\u065f\u0670\u06d6-\u06dc\u06df-\u06e4\u06e7\u06e8\u06ea-\u06ed]', '', 'g'),
    'ٱةىـ٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹', 'اهي 01234567890123456789'), '[^[:alnum:]]+', ' ', 'g')) $$;
create function app.phone(s text) returns text language plpgsql immutable set search_path = '' as $$
declare v text := regexp_replace(translate(coalesce(s, ''), '٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹', '01234567890123456789'), '[\s().-]', '', 'g');
begin
  if v = '' then return ''; end if; v := regexp_replace(v, '^00', '+');
  if v ~ '^[234579][0-9]{7}$' then return '+216' || v; elsif v ~ '^216[234579][0-9]{7}$' then return '+' || v;
  elsif v ~ '^\+216' then return case when v ~ '^\+216[234579][0-9]{7}$' then v end; elsif v ~ '^\+[1-9][0-9]{7,14}$' then return v; end if;
  return null;
end $$;

-- --------------------------------------------------------------------------- Compte
create function app.on_signup() returns trigger language plpgsql security definer set search_path = '' as $$
begin
  insert into public.profiles (id, name) values (new.id, left(trim(coalesce(new.raw_user_meta_data ->> 'name', '')), 80));
  insert into public.profile_contacts (user_id) values (new.id);
  return new;
end $$;
create trigger tunisoum_signup after insert on auth.users for each row execute function app.on_signup();

-- --------------------------------------------------------------------------- RLS : activée partout, y compris sur les tables que l'API n'ouvre pas.
do $$ declare t record; begin
  for t in select schemaname, tablename from pg_tables where schemaname in ('public', 'app') loop
    execute format('alter table %I.%I enable row level security', t.schemaname, t.tablename);
    execute format('revoke all on %I.%I from public, anon, authenticated', t.schemaname, t.tablename);
  end loop;
end $$;
-- Les règles appellent ces outils ; ils ne disent rien de plus que ce que la personne a le droit de savoir.
grant usage on schema app to anon, authenticated;
revoke execute on all functions in schema app from public, anon, authenticated;
grant execute on function app.active(), app.can(text), app.is_member(uuid), app.can_see_listing(uuid) to anon, authenticated;

-- Lecture ouverte à tous : références et publicités en cours.
grant select on public.governorates, public.delegations, public.categories, public.subcategories to anon, authenticated;
create policy "lecture" on public.governorates for select using (true);
create policy "lecture" on public.delegations for select using (true);
create policy "lecture" on public.categories for select using (true);
create policy "lecture" on public.subcategories for select using (true);
grant select (id, title, body, url, media_path, category_id, governorate_id, starts_at, ends_at) on public.advertisements to anon, authenticated;
create policy "publicités en cours" on public.advertisements for select using (active and now() between starts_at and ends_at);

-- Annonces : lecture seulement. Toute écriture passe par publish_listing, qui contrôle chaque champ.
grant select on public.listings, public.listing_prices, public.listing_media to anon, authenticated;
create policy "annonces visibles" on public.listings for select using ((select app.can('LISTINGS_READ')) or app.can_see_listing(id));
create policy "prix des annonces visibles" on public.listing_prices for select using (app.can_see_listing(listing_id));
create policy "photos des annonces visibles" on public.listing_media for select using (app.can_see_listing(listing_id));
-- Le numéro : seulement son auteur. Les autres passent par listing_contact, qui vérifie l'accord et compte les demandes.
grant select on public.listing_contacts, public.stock_movements to authenticated;
create policy "son numéro" on public.listing_contacts for select to authenticated using (exists (select 1 from public.listings l where l.id = listing_id and l.owner_id = (select auth.uid())));
create policy "son stock" on public.stock_movements for select to authenticated using (exists (select 1 from public.listings l where l.id = listing_id and l.owner_id = (select auth.uid())));

-- Profil : chacun lit et modifie le sien. « Vérifié » et « suspendu » ne sont pas modifiables : la colonne n'est pas ouverte.
grant select on public.profiles, public.profile_contacts to authenticated;
grant update (name, shop, about, governorate, city, hours, type) on public.profiles to authenticated;
grant update (phone, whatsapp) on public.profile_contacts to authenticated;
create policy "son profil" on public.profiles for select to authenticated using (id = (select auth.uid()) or (select app.can('USERS_READ')));
create policy "modifier son profil" on public.profiles for update to authenticated using (id = (select auth.uid()) and (select app.active())) with check (id = (select auth.uid()));
create policy "ses numéros" on public.profile_contacts for select to authenticated using (user_id = (select auth.uid()));
create policy "modifier ses numéros" on public.profile_contacts for update to authenticated using (user_id = (select auth.uid()) and (select app.active())) with check (user_id = (select auth.uid()));

-- Favoris et blocages : chacun gère les siens.
grant select, insert, delete on public.favorites, public.blocks to authenticated;
create policy "ses favoris" on public.favorites for select to authenticated using (user_id = (select auth.uid()));
create policy "ajouter un favori" on public.favorites for insert to authenticated with check (user_id = (select auth.uid()) and (select app.active()) and app.can_see_listing(listing_id));
create policy "retirer un favori" on public.favorites for delete to authenticated using (user_id = (select auth.uid()));
create policy "ses blocages" on public.blocks for select to authenticated using (user_id = (select auth.uid()));
create policy "bloquer" on public.blocks for insert to authenticated with check (user_id = (select auth.uid()) and (select app.active()));
create policy "débloquer" on public.blocks for delete to authenticated using (user_id = (select auth.uid()));

-- Échanges privés : seulement les deux personnes concernées. L'administration ne lit pas les messages.
grant select on public.offers, public.offer_history, public.orders, public.conversations, public.conversation_members, public.messages, public.notifications, public.reports, public.sync_queue_metadata, public.admin_roles to authenticated;
create policy "ses offres" on public.offers for select to authenticated using ((select auth.uid()) in (buyer_id, seller_id) and (select app.active()));
create policy "historique de ses offres" on public.offer_history for select to authenticated using (exists (select 1 from public.offers o where o.id = offer_id));
create policy "ses commandes" on public.orders for select to authenticated using ((select auth.uid()) in (buyer_id, seller_id) and (select app.active()));
create policy "ses conversations" on public.conversations for select to authenticated using ((select auth.uid()) in (buyer_id, seller_id) and (select app.active()));
create policy "membres de ses conversations" on public.conversation_members for select to authenticated using ((select app.active()) and app.is_member(conversation_id));
create policy "messages de ses conversations" on public.messages for select to authenticated using ((select app.active()) and app.is_member(conversation_id));
create policy "ses notifications" on public.notifications for select to authenticated using (user_id = (select auth.uid()));
create policy "ses signalements" on public.reports for select to authenticated using (reporter_id = (select auth.uid()));
create policy "ses envois" on public.sync_queue_metadata for select to authenticated using (user_id = (select auth.uid()));
create policy "son rôle" on public.admin_roles for select to authenticated using (user_id = (select auth.uid()));

-- Administration.
grant select on public.audit_logs, public.role_permissions to authenticated;
create policy "journal" on public.audit_logs for select to authenticated using ((select app.can('AUDIT')));
create policy "droits des rôles" on public.role_permissions for select to authenticated using ((select app.can('ROLES')));

-- --------------------------------------------------------------------------- Photos
-- « photos » : annonces et publicités, lisibles par tous. « chat » : seulement les deux personnes de la conversation.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types) values
  ('photos', 'photos', true, 614400, array['image/webp']), ('chat', 'chat', false, 614400, array['image/webp'])
  on conflict (id) do update set public = excluded.public, file_size_limit = excluded.file_size_limit, allowed_mime_types = excluded.allowed_mime_types;

create function app.storage_bytes() returns bigint language sql stable security definer set search_path = '' as $$ select coalesce(sum((metadata ->> 'size')::bigint), 0)::bigint from storage.objects where bucket_id in ('photos', 'chat') $$;
-- Le nom doit être « personne/photo/taille.webp », dans son propre dossier, sans dépasser ni sa part ni celle du projet.
create function app.can_upload(n text) returns boolean language plpgsql stable security definer set search_path = '' as $$
begin
  if n !~ ('^' || auth.uid() || '/[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}/(hd|t)\.webp$') or not app.active() then return false; end if;
  if (select count(*) from storage.objects where bucket_id in ('photos', 'chat') and owner_id = auth.uid()::text) >= 1000 then return false; end if;
  return app.storage_bytes() < app.setting('quota_storage_mb')::bigint * 1048576 * 98 / 100;
end $$;
create function app.can_see_chat_photo(n text) returns boolean language sql stable security definer set search_path = '' as $$
  select app.active() and exists (select 1 from public.messages m join public.conversation_members c on c.conversation_id = m.conversation_id and c.user_id = auth.uid() where m.media_path = regexp_replace(n, '/[^/]+$', '')) $$;
grant execute on function app.can_upload(text), app.can_see_chat_photo(text) to authenticated;
create policy "envoyer ses photos" on storage.objects for insert to authenticated with check (bucket_id in ('photos', 'chat') and app.can_upload(name));
create policy "voir ses photos" on storage.objects for select to authenticated using (bucket_id in ('photos', 'chat') and ((storage.foldername(name))[1] = (select auth.uid())::text or (bucket_id = 'chat' and app.can_see_chat_photo(name)) or (bucket_id = 'photos' and (select app.can('SETTINGS')))));
-- Pas de règle de modification : une photo envoyée ne peut pas être remplacée après la modération.
create policy "effacer ses photos" on storage.objects for delete to authenticated using (bucket_id in ('photos', 'chat') and ((storage.foldername(name))[1] = (select auth.uid())::text or (select app.can('SETTINGS'))));
