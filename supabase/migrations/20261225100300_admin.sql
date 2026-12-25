-- Administration. Chaque fonction vérifie le droit dans la base et laisse une trace : la page Web n'a aucun pouvoir propre.
insert into public.role_permissions (role, permission)
  select r, p from (values ('SUPPORT', 1), ('MODERATOR', 2), ('ADMIN', 3)) x(r, n) join (values ('STATS', 1), ('LISTINGS_READ', 1), ('USERS_READ', 1), ('REPORTS', 1), ('LISTINGS_MODERATE', 2), ('USERS_SUSPEND', 2), ('LISTINGS_PROMOTE', 3), ('USERS_VERIFY', 3), ('ORDERS', 3), ('AUDIT', 3), ('EXPORT', 3), ('CATEGORIES', 3), ('ADS', 3), ('SETTINGS', 3)) y(p, m) on n >= m;

create function app.audit(action text, target text, details text default '') returns void language sql security definer set search_path = '' as $$
  insert into public.audit_logs (actor_id, actor, action, target, details) values (auth.uid(), app.name_of(auth.uid()), $1, $2, left(coalesce($3, ''), 500)) $$;

-- Premier administrateur : à lancer une seule fois dans l'éditeur SQL de Supabase. L'API ne peut pas l'appeler.
create function app.make_superadmin(email text) returns text language plpgsql security definer set search_path = '' as $$
declare u uuid;
begin
  select id into u from auth.users a where lower(a.email) = lower(trim($1)); if u is null then return 'Aucun compte avec cet e-mail : créez-le d''abord dans l''application.'; end if;
  insert into public.admin_roles (user_id, role) values (u, 'SUPERADMIN') on conflict (user_id) do update set role = 'SUPERADMIN';
  insert into public.audit_logs (action, target, details) values ('SUPERADMIN', u::text, 'éditeur SQL'); return 'C''est fait.';
end $$;

-- Un administrateur n'agit ni sur lui-même, ni sur un rôle égal ou supérieur au sien.
create function app.check_target(t uuid) returns void language plpgsql stable security definer set search_path = '' as $$
begin
  if not exists (select 1 from public.profiles where id = t) then perform app.fail(404, 'not_found'); end if;
  if t = auth.uid() or app.rank(app.role_of(t)) >= app.rank(app.role_of(auth.uid())) then perform app.fail(403, 'forbidden'); end if;
end $$;

create function public.admin_rights() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare r text := app.role_of(app.caller());
begin
  if r = 'USER' then perform app.fail(403, 'forbidden'); end if;
  return jsonb_build_object('role', r, 'name', app.name_of(auth.uid()), 'permissions', case when r = 'SUPERADMIN' then (select jsonb_agg(distinct permission) || '["ROLES"]' from public.role_permissions) else (select coalesce(jsonb_agg(permission), '[]') from public.role_permissions where role = r) end);
end $$;

-- --------------------------------------------------------------------------- Quotas gratuits
create function app.usage() returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('database', jsonb_build_object('used', pg_database_size(current_database()), 'limit', app.setting('quota_database_mb')::bigint * 1048576),
    'storage', jsonb_build_object('used', app.storage_bytes(), 'limit', app.setting('quota_storage_mb')::bigint * 1048576),
    'mau', jsonb_build_object('used', (select count(distinct user_id) from auth.sessions where coalesce(refreshed_at at time zone 'utc', updated_at, created_at) >= date_trunc('month', now())), 'limit', app.setting('quota_mau')::bigint)) $$;
-- Relevé quotidien, et alerte aux administrateurs à 50, 75, 90 et 95 %, une fois par mois et par palier.
create function app.watch_quotas() returns void language plpgsql security definer set search_path = '' as $$
declare u jsonb := app.usage(); k text; pct numeric; lv int; a uuid;
begin
  insert into app.usage_history (database_bytes, storage_bytes, files, mau) values ((u #>> '{database,used}')::bigint, (u #>> '{storage,used}')::bigint, (select count(*) from storage.objects where bucket_id in ('photos', 'chat')), (u #>> '{mau,used}')::int)
    on conflict (day) do update set database_bytes = excluded.database_bytes, storage_bytes = excluded.storage_bytes, files = excluded.files, mau = excluded.mau;
  for k in select jsonb_object_keys(u) loop
    pct := (u #>> array[k, 'used'])::numeric * 100 / greatest((u #>> array[k, 'limit'])::numeric, 1);
    select max(x) into lv from unnest(array[50, 75, 90, 95]) x where pct >= x; continue when lv is null;
    insert into app.quota_alerts (metric, level, month) values (k, lv, date_trunc('month', now())) on conflict do nothing;
    if found then for a in select user_id from public.admin_roles where role in ('ADMIN', 'SUPERADMIN') loop perform app.emit(a, 'ACCOUNT', 'quota:' || k, 'Quota ' || k || ' : ' || lv || ' %'); end loop; end if;
  end loop;
end $$;
create function app.maintenance() returns void language plpgsql security definer set search_path = '' as $$
declare r record;
begin
  for r in update public.listings set expired = true, updated_at = now() where id in (select id from public.listings where removed_at is null and not expired and expires_at < now() limit 500 for update skip locked) returning owner_id, id, title loop perform app.emit(r.owner_id, 'LISTING', r.id::text, r.title); end loop;
  for r in update public.offers set status = 'EXPIRED', updated_at = now() where id in (select id from public.offers where status in ('PENDING', 'COUNTERED') and expires_at < now() limit 500 for update skip locked) returning * loop
    insert into public.offer_history (offer_id, action) values (r.id, 'EXPIRE'); perform app.emit(r.buyer_id, 'NEGOTIATION', r.id::text, r.listing_title); perform app.emit(r.seller_id, 'NEGOTIATION', r.id::text, r.listing_title); end loop;
  -- Ce qui ne sert plus prend de la place sur l'offre gratuite.
  delete from app.rate_limits where expires_at < now(); delete from app.listing_hits where day < current_date - 90; delete from app.ad_hits where day < current_date - 90;
  delete from public.notifications where created_at < now() - interval '60 days'; delete from public.sync_queue_metadata where created_at < now() - interval '30 days';
  delete from public.listings where removed_at < now() - interval '90 days'; delete from app.quota_alerts where month < date_trunc('month', now()) - interval '3 months';
  perform app.watch_quotas();
end $$;

create function public.admin_overview() returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
  perform app.need('STATS');
  return jsonb_build_object('users', (select count(*) from public.profiles), 'newUsers7d', (select count(*) from public.profiles where created_at > now() - interval '7 days'), 'suspendedUsers', (select count(*) from public.profiles where suspended),
    'activeListings', (select count(*) from public.listings l where app.is_public(l)), 'pendingListings', (select count(*) from public.listings where moderation = 'PENDING' and removed_at is null), 'expiredListings', (select count(*) from public.listings where expired and removed_at is null),
    'openReports', (select count(*) from public.reports where status = 'OPEN'), 'offers', (select count(*) from public.offers), 'openOffers', (select count(*) from public.offers where status in ('PENDING', 'COUNTERED') and expires_at > now()), 'acceptedOffers', (select count(*) from public.offers where status = 'ACCEPTED'),
    'orders', (select count(*) from public.orders), 'disputes', (select count(*) from public.orders where status = 'DISPUTED'), 'messages', (select count(*) from public.messages), 'activeAds', (select count(*) from public.advertisements where active and now() between starts_at and ends_at),
    'usage', app.usage(), 'files', (select count(*) from storage.objects where bucket_id in ('photos', 'chat')), 'orphans', (select jsonb_build_object('files', count(*), 'bytes', coalesce(sum(bytes), 0)) from app.orphans(null)),
    'history', (select coalesce(jsonb_agg(jsonb_build_object('day', day, 'database', database_bytes, 'storage', storage_bytes, 'mau', mau) order by day), '[]') from app.usage_history where day > current_date - 30),
    'alerts', (select coalesce(jsonb_agg(jsonb_build_object('metric', metric, 'level', level, 'at', app.ms(created_at)) order by created_at desc), '[]') from app.quota_alerts where month = date_trunc('month', now())));
end $$;

-- --------------------------------------------------------------------------- Annonces, personnes, signalements, commandes
create function public.admin_listings(status text default null, q text default '', page int default 0) returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
  perform app.need('LISTINGS_READ');
  return (select coalesce(jsonb_agg(app.listing_json(l) || jsonb_build_object('moderationNote', l.moderation_note, 'seller', app.name_of(l.owner_id), 'reports', (select count(*) from public.reports r where r.target = 'LISTING' and r.target_id = l.id and r.status = 'OPEN')) order by l.updated_at desc), '[]')
    from (select * from public.listings where removed_at is null and case $1 when 'EXPIRED' then expired when 'ACTIVE' then moderation = 'APPROVED' and not paused and not expired else $1 is null or moderation = $1 end and ($2 = '' or search_text like '%' || app.norm($2) || '%') order by updated_at desc limit 50 offset greatest($3, 0) * 50) l);
end $$;
create function public.admin_moderate(id uuid, decision text, note text default '') returns void language plpgsql security definer set search_path = '' as $$
declare l public.listings;
begin
  perform app.need('LISTINGS_MODERATE'); if $2 not in ('APPROVED', 'PENDING', 'REJECTED') then perform app.fail(422, 'invalid'); end if; if $2 = 'REJECTED' and trim($3) = '' then perform app.fail(422, 'reason_required'); end if;
  update public.listings x set moderation = $2, moderation_note = left(trim($3), 300), updated_at = now() where x.id = $1 and removed_at is null returning * into l; if l.id is null then perform app.fail(404, 'not_found'); end if;
  perform app.emit(l.owner_id, 'LISTING', l.id::text, l.title); perform app.audit('MODERATE_' || $2, l.id::text, l.title || ' | ' || $3);
end $$;
-- Mise en avant accordée par l'administration : aucun paiement n'est encaissé ni supposé ici.
create function public.admin_promote(id uuid, days int) returns void language plpgsql security definer set search_path = '' as $$
begin
  perform app.need('LISTINGS_PROMOTE'); if $2 not in (0, 7, 15, 30) then perform app.fail(422, 'invalid', 'days'); end if;
  update public.listings x set promoted_until = case when $2 = 0 then '-infinity' else now() + make_interval(days => $2) end where x.id = $1 and removed_at is null; if not found then perform app.fail(404, 'not_found'); end if; perform app.audit('PROMOTE_' || $2, $1::text);
end $$;

create function public.admin_users(q text default '', page int default 0) returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
  perform app.need('USERS_READ');
  return (select coalesce(jsonb_agg(jsonb_build_object('id', p.id, 'email', a.email, 'name', app.display_name(p), 'role', app.role_of(p.id), 'type', p.type, 'verified', p.verified, 'suspended', p.suspended, 'reason', p.suspended_reason, 'createdAt', app.ms(p.created_at), 'lastSeen', app.ms(a.last_sign_in_at),
      'listings', (select count(*) from public.listings l where l.owner_id = p.id and removed_at is null), 'reports', (select count(*) from public.reports r where r.status = 'OPEN' and (r.target_id = p.id or r.target_id in (select l.id from public.listings l where l.owner_id = p.id)))) order by p.created_at desc), '[]')
    from (select x.* from public.profiles x join auth.users y on y.id = x.id where $1 = '' or strpos(lower(x.name || ' ' || x.shop || ' ' || coalesce(y.email, '')), lower($1)) > 0 order by x.created_at desc limit 50 offset greatest($2, 0) * 50) p join auth.users a on a.id = p.id);
end $$;
create function public.admin_suspend(id uuid, suspended boolean, reason text default '') returns void language plpgsql security definer set search_path = '' as $$
begin
  perform app.need('USERS_SUSPEND'); perform app.check_target($1); if $2 and trim($3) = '' then perform app.fail(422, 'reason_required'); end if;
  update public.profiles p set suspended = $2, suspended_reason = case when $2 then left(trim($3), 300) else '' end where p.id = $1;
  -- Plus de nouvelle connexion, et les sessions ouvertes sont fermées. Un jeton encore valable ne sert à rien : chaque fonction vérifie la suspension.
  update auth.users a set banned_until = case when $2 then now() + interval '100 years' end where a.id = $1; if $2 then delete from auth.sessions where user_id = $1; end if;
  perform app.audit(case when $2 then 'SUSPEND' else 'REACTIVATE' end, $1::text, $3);
end $$;
create function public.admin_verify(id uuid, verified boolean) returns void language plpgsql security definer set search_path = '' as $$
begin perform app.need('USERS_VERIFY'); update public.profiles p set verified = $2 where p.id = $1; if not found then perform app.fail(404, 'not_found'); end if; perform app.emit($1, 'ACCOUNT', $1::text, 'TUNISOUM'); perform app.audit(case when $2 then 'VERIFY' else 'UNVERIFY' end, $1::text); end $$;
create function public.admin_set_role(id uuid, role text) returns void language plpgsql security definer set search_path = '' as $$
begin
  perform app.need('ROLES'); perform app.check_target($1); if $2 not in ('USER', 'SUPPORT', 'MODERATOR', 'ADMIN') then perform app.fail(422, 'invalid', 'role'); end if;
  if $2 = 'USER' then delete from public.admin_roles where user_id = $1; else insert into public.admin_roles values ($1, $2, auth.uid()) on conflict (user_id) do update set role = excluded.role, granted_by = excluded.granted_by; end if;
  perform app.audit('ROLE_' || $2, $1::text, app.name_of($1));
end $$;
create function public.admin_roles_matrix() returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin perform app.need('ROLES'); return (select jsonb_object_agg(r, (select coalesce(jsonb_agg(permission), '[]') from public.role_permissions p where p.role = r)) from unnest(array['SUPPORT', 'MODERATOR', 'ADMIN']) r); end $$;
create function public.admin_set_permissions(role text, permissions text[]) returns void language plpgsql security definer set search_path = '' as $$
begin
  perform app.need('ROLES'); if $1 not in ('SUPPORT', 'MODERATOR', 'ADMIN') or not $2 <@ array['STATS','LISTINGS_READ','USERS_READ','REPORTS','LISTINGS_MODERATE','USERS_SUSPEND','LISTINGS_PROMOTE','USERS_VERIFY','ORDERS','AUDIT','EXPORT','CATEGORIES','ADS','SETTINGS'] then perform app.fail(422, 'invalid'); end if;
  delete from public.role_permissions p where p.role = $1; insert into public.role_permissions select $1, x from (select distinct unnest($2) x) y; perform app.audit('PERMISSIONS', $1, array_to_string($2, ','));
end $$;

create function public.admin_reports(page int default 0) returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
  perform app.need('REPORTS');
  return (select coalesce(jsonb_agg(jsonb_build_object('id', r.id, 'target', r.target, 'targetId', r.target_id, 'label', coalesce(case when r.target = 'LISTING' then (select title from public.listings where id = r.target_id) else app.name_of(r.target_id) end, ''), 'reason', r.reason, 'details', r.details, 'reporter', app.name_of(r.reporter_id), 'createdAt', app.ms(r.created_at)) order by r.created_at), '[]')
    from (select * from public.reports where status = 'OPEN' order by created_at limit 50 offset greatest($1, 0) * 50) r);
end $$;
create function public.admin_resolve(id uuid, resolution text) returns void language plpgsql security definer set search_path = '' as $$
begin
  perform app.need('REPORTS'); if trim($2) = '' then perform app.fail(422, 'reason_required'); end if;
  update public.reports r set status = 'CLOSED', resolution = left(trim($2), 500), handled_at = now() where r.id = $1 and status = 'OPEN'; if not found then perform app.fail(404, 'not_found'); end if; perform app.audit('REPORT_CLOSED', $1::text, $2);
end $$;
create function public.admin_orders(status text default null, page int default 0) returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
  perform app.need('ORDERS');
  return (select coalesce(jsonb_agg(jsonb_build_object('id', o.id, 'title', o.listing_title, 'quantity', o.quantity, 'totalMillimes', o.unit_price * o.quantity, 'status', o.status, 'buyer', app.name_of(o.buyer_id), 'seller', app.name_of(o.seller_id), 'events', o.events, 'updatedAt', app.ms(o.updated_at)) order by o.updated_at desc), '[]')
    from (select * from public.orders x where $1 is null or x.status = $1 order by updated_at desc limit 50 offset greatest($2, 0) * 50) o);
end $$;
create function public.admin_settle(id uuid, status text, note text) returns void language plpgsql security definer set search_path = '' as $$
declare o public.orders;
begin
  perform app.need('ORDERS'); if $2 not in ('RECEIVED', 'CANCELLED') then perform app.fail(422, 'invalid', 'status'); end if; if trim($3) = '' then perform app.fail(422, 'reason_required'); end if;
  update public.orders x set status = $2, events = events || app.order_event('SETTLED_' || $2, null, left(trim($3), 500)), updated_at = now() where x.id = $1 and x.status = 'DISPUTED' returning * into o; if o.id is null then perform app.fail(404, 'not_found'); end if;
  if $2 = 'CANCELLED' then perform app.move_stock(o.listing_id, o.quantity, 'ORDER_CANCELLED', auth.uid()); end if;
  perform app.emit(o.buyer_id, 'ORDER', o.id::text, o.listing_title); perform app.emit(o.seller_id, 'ORDER', o.id::text, o.listing_title); perform app.audit('DISPUTE_' || $2, $1::text, $3);
end $$;
create function public.admin_audit(page int default 0) returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin perform app.need('AUDIT'); return (select coalesce(jsonb_agg(jsonb_build_object('actor', actor, 'action', action, 'target', target, 'details', details, 'at', app.ms(created_at)) order by id desc), '[]') from (select * from public.audit_logs order by id desc limit 50 offset greatest($1, 0) * 50) a); end $$;

-- --------------------------------------------------------------------------- Catalogue, publicités, réglages
create function public.admin_save_category(jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare i text := $1 ->> 'id'; s text := nullif($1 ->> 'subId', ''); f text := trim($1 #>> '{name,fr}'); a text := trim($1 #>> '{name,ar}'); e text := trim($1 #>> '{name,en}'); at text[]; po int := coalesce(($1 ->> 'position')::int, 999); h boolean := coalesce(($1 ->> 'hidden')::boolean, false);
begin
  perform app.need('CATEGORIES'); select coalesce(array_agg(x), '{}') into at from jsonb_array_elements_text(coalesce($1 -> 'attributes', '[]')) x;
  if coalesce(s, i) !~ '^[a-z0-9_]{2,30}$' or coalesce(f, '') = '' or coalesce(a, '') = '' or coalesce(e, '') = '' or greatest(length(f), length(a), length(e)) > 60 or po not between 0 and 999 or cardinality(at) > 15
    or exists (select 1 from unnest(at) x where not exists (select 1 from app.catalog_extras c, jsonb_array_elements(c.attributes) d where d ->> 'id' = x)) then perform app.fail(422, 'invalid', 'category'); end if;
  if s is null then insert into public.categories (id, icon, name_fr, name_ar, name_en, attributes, position, hidden) values (i, coalesce(nullif($1 ->> 'icon', ''), 'misc'), f, a, e, at, po, h)
    on conflict (id) do update set icon = case when $1 ? 'icon' then excluded.icon else public.categories.icon end, name_fr = f, name_ar = a, name_en = e, attributes = case when $1 ? 'attributes' then at else public.categories.attributes end, position = po, hidden = h, updated_at = now();
  else
    if not exists (select 1 from public.categories where id = i) then perform app.fail(404, 'not_found'); end if;
    insert into public.subcategories (category_id, id, name_fr, name_ar, name_en, attributes, position, hidden) values (i, s, f, a, e, at, po, h)
      on conflict (category_id, id) do update set name_fr = f, name_ar = a, name_en = e, attributes = case when $1 ? 'attributes' then at else public.subcategories.attributes end, position = po, hidden = h, updated_at = now(); end if;
  update app.settings set value = (value::int + 1)::text, updated_at = now() where key = 'catalog_version'; perform app.audit('CATEGORY', concat_ws('/', i, s), f || case when h then ' (masquée)' else '' end);
end $$;
create function public.admin_ads() returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin perform app.need('ADS'); return (select coalesce(jsonb_agg(jsonb_build_object('id', id, 'title', title, 'body', body, 'url', url, 'media', media_path, 'category', category_id, 'governorate', governorate_id, 'startsAt', app.ms(starts_at), 'endsAt', app.ms(ends_at), 'active', active, 'views', views, 'clicks', clicks) order by created_at desc), '[]') from (select * from public.advertisements order by created_at desc limit 200) a); end $$;
create function public.admin_save_ad(jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare i uuid := coalesce(($1 ->> 'id')::uuid, gen_random_uuid());
begin
  perform app.need('ADS');
  begin
    insert into public.advertisements (id, title, body, url, media_path, category_id, governorate_id, starts_at, ends_at, active, created_by) values (i, trim($1 ->> 'title'), trim(coalesce($1 ->> 'body', '')), trim(coalesce($1 ->> 'url', '')), nullif($1 ->> 'media', ''), nullif($1 ->> 'category', ''), nullif($1 ->> 'governorate', ''),
      to_timestamp(($1 ->> 'startsAt')::bigint / 1000.0), to_timestamp(($1 ->> 'endsAt')::bigint / 1000.0), coalesce(($1 ->> 'active')::boolean, true), auth.uid())
    on conflict (id) do update set title = excluded.title, body = excluded.body, url = excluded.url, media_path = excluded.media_path, category_id = excluded.category_id, governorate_id = excluded.governorate_id, starts_at = excluded.starts_at, ends_at = excluded.ends_at, active = excluded.active, updated_at = now();
  exception when check_violation or not_null_violation or foreign_key_violation then perform app.fail(422, 'invalid', 'ad'); end;
  perform app.audit(case when coalesce(($1 ->> 'active')::boolean, true) then 'AD' else 'AD_STOPPED' end, i::text, $1 ->> 'title');
end $$;
create function public.admin_settings() returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin perform app.need('SETTINGS'); return (select jsonb_object_agg(key, value) from app.settings where key <> 'catalog_version'); end $$;
create function public.admin_save_settings(jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare k text; v text; ok boolean;
begin
  perform app.need('SETTINGS');
  for k, v in select * from jsonb_each_text($1) loop
    ok := case when k = 'announcement' then length(v) <= 300 when k in ('moderate_all', 'video_enabled') then v in ('0', '1') when v !~ '^[0-9]{1,7}$' then false when k = 'listing_days' then v::int between 7 and 365 when k = 'max_listings' then v::int between 1 and 10000 when k = 'max_photos' then v::int between 1 and 15
      when k = 'photo_side' then v::int between 640 and 2048 when k = 'photo_quality' then v::int between 40 and 95 when k = 'photo_max_kb' then v::int between 100 and 600 when k in ('quota_database_mb', 'quota_storage_mb', 'quota_mau') then v::int > 0 else false end;
    if not ok then perform app.fail(422, 'invalid', k); end if;
    update app.settings set value = trim(v), updated_by = auth.uid(), updated_at = now() where key = k;
  end loop; perform app.audit('SETTINGS', 'settings', $1::text);
end $$;
create function public.admin_orphans() returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin perform app.need('SETTINGS'); return (select coalesce(jsonb_agg(jsonb_build_object('bucket', bucket, 'name', name, 'bytes', bytes)), '[]') from (select * from app.orphans(null) limit 500) o); end $$;
-- Export : lignes simples, transformées en CSV par la page. Les numéros et les messages privés n'en font pas partie.
create function public.admin_export(what text) returns jsonb language plpgsql security definer set search_path = '' as $$
declare r jsonb;
begin
  perform app.need('EXPORT');
  if $1 = 'users' then select jsonb_agg(jsonb_build_object('id', p.id, 'name', app.display_name(p), 'type', p.type, 'role', app.role_of(p.id), 'verified', p.verified, 'suspended', p.suspended, 'governorate', p.governorate, 'created', p.created_at) order by p.created_at) into r from public.profiles p;
  elsif $1 = 'listings' then select jsonb_agg(jsonb_build_object('id', id, 'owner', owner_id, 'kind', kind, 'title', title, 'category', category_id, 'subcategory', subcategory_id, 'governorate', governorate_id, 'price_tnd', price / 1000.0, 'quantity', quantity, 'moderation', moderation, 'paused', paused, 'expired', expired, 'created', created_at) order by created_at) into r from public.listings where removed_at is null;
  elsif $1 = 'orders' then select jsonb_agg(jsonb_build_object('id', id, 'title', listing_title, 'quantity', quantity, 'unit_tnd', unit_price / 1000.0, 'total_tnd', unit_price * quantity / 1000.0, 'status', status, 'created', created_at) order by created_at) into r from public.orders;
  else perform app.fail(404, 'not_found'); end if;
  perform app.audit('EXPORT', $1); return coalesce(r, '[]');
end $$;

revoke execute on all functions in schema app from public, anon, authenticated;
grant execute on function app.active(), app.can(text), app.is_member(uuid), app.can_see_listing(uuid) to anon, authenticated;
grant execute on function app.can_upload(text), app.can_see_chat_photo(text) to authenticated;
do $$ declare f text; begin
  for f in select p.oid::regprocedure::text from pg_proc p where pronamespace = 'public'::regnamespace and proname like 'admin\_%' loop execute format('revoke execute on function %s from public, anon', f); execute format('grant execute on function %s to authenticated', f); end loop;
end $$;
