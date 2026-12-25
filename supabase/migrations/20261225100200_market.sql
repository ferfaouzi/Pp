-- Fonctions de la place de marché. Chacune vérifie qui appelle, contrôle les données et écrit tout ou rien.
-- Les réponses suivent exactement les modèles partagés de l'application (domain/Api.kt).

create function app.display_name(p public.profiles) returns text language sql immutable set search_path = '' as $$ select coalesce(nullif(trim(p.shop), ''), p.name, '') $$;
create function app.name_of(u uuid) returns text language sql stable security definer set search_path = '' as $$ select coalesce((select app.display_name(p) from public.profiles p where id = u), '') $$;

create function app.emit(u uuid, kind text, ref text, title text) returns void language plpgsql security definer set search_path = '' as $$
declare n bigint;
begin
  if u is null then return; end if;
  insert into app.notification_counters values (u, 1) on conflict (user_id) do update set last = app.notification_counters.last + 1 returning last into n;
  insert into public.notifications (user_id, id, type, ref, title) values (u, n, kind, ref, left(title, 160));
end $$;

-- --------------------------------------------------------------------------- Compte
create function public.me() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller(); r jsonb;
begin
  select jsonb_build_object('id', p.id, 'phone', c.phone, 'email', a.email, 'emailVerified', a.email_confirmed_at is not null, 'role', app.role_of(u), 'verified', p.verified, 'createdAt', app.ms(p.created_at), 'phoneVerified', false, 'hasPassword', true,
    'profile', jsonb_build_object('name', p.name, 'shop', p.shop, 'about', p.about, 'whatsapp', c.whatsapp, 'governorate', p.governorate, 'city', p.city, 'hours', p.hours, 'type', p.type)) into r
  from public.profiles p join public.profile_contacts c on c.user_id = p.id join auth.users a on a.id = p.id where p.id = u;
  return r;
end $$;

create function public.save_me(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); wa text := app.phone($1 ->> 'whatsapp'); ph text := app.phone($1 ->> 'phone');
begin
  if wa is null or ph is null then perform app.fail(422, 'invalid_phone'); end if;
  if coalesce($1 ->> 'governorate', '') <> '' and not exists (select 1 from public.governorates where id = $1 ->> 'governorate') then perform app.fail(422, 'invalid', 'governorate'); end if;
  if length(trim($1 ->> 'name')) > 80 or length(trim($1 ->> 'shop')) > 80 or length($1 ->> 'about') > 600 or length($1 ->> 'city') > 60 or length($1 ->> 'hours') > 100 or coalesce($1 ->> 'type', 'INDIVIDUAL') not in ('INDIVIDUAL', 'PROFESSIONAL', 'COMPANY') then perform app.fail(422, 'invalid', 'profile'); end if;
  update public.profiles set name = trim(coalesce($1 ->> 'name', '')), shop = trim(coalesce($1 ->> 'shop', '')), about = trim(coalesce($1 ->> 'about', '')), governorate = coalesce($1 ->> 'governorate', ''), city = trim(coalesce($1 ->> 'city', '')),
    hours = trim(coalesce($1 ->> 'hours', '')), type = coalesce($1 ->> 'type', 'INDIVIDUAL'), updated_at = now() where id = u;
  update public.profile_contacts set whatsapp = wa, phone = case when $1 ? 'phone' then ph else phone end, updated_at = now() where user_id = u;
  return public.me();
end $$;

create function public.export_me() returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller();
begin
  perform app.check_limit('export:' || u, 5, 86400);
  return jsonb_build_object('account', public.me(),
    'listings', (select coalesce(jsonb_agg(to_jsonb(l) - 'search_text' - 'search_title'), '[]') from public.listings l where owner_id = u),
    'messages_sent', (select coalesce(jsonb_agg(jsonb_build_object('conversation', conversation_id, 'body', body, 'at', created_at) order by created_at), '[]') from public.messages where sender_id = u),
    'offers', (select coalesce(jsonb_agg(jsonb_build_object('listing', o.listing_title, 'by', h.by_party, 'action', h.action, 'quantity', h.quantity, 'unit_price', h.unit_price, 'conditions', h.conditions, 'at', h.created_at) order by h.id), '[]') from public.offers o join public.offer_history h on h.offer_id = o.id where u in (o.buyer_id, o.seller_id)),
    'orders', (select coalesce(jsonb_agg(to_jsonb(o) - 'buyer_id' - 'seller_id'), '[]') from public.orders o where u in (buyer_id, seller_id)),
    'favorites', (select coalesce(jsonb_agg(to_jsonb(f)), '[]') from public.favorites f where user_id = u), 'reviews_written', (select coalesce(jsonb_agg(to_jsonb(r)), '[]') from public.reviews r where author_id = u));
end $$;

-- Efface le compte. L'autre personne garde l'historique de ses commandes, sans nom ni adresse. Le téléphone efface d'abord les photos (my_files).
create function public.delete_me() returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller();
begin
  if exists (select 1 from public.orders where u in (buyer_id, seller_id) and status in ('PLACED', 'CONFIRMED', 'SHIPPED', 'DISPUTED')) then perform app.fail(409, 'open_orders'); end if;
  if app.role_of(u) = 'SUPERADMIN' and (select count(*) from public.admin_roles where role = 'SUPERADMIN') = 1 then perform app.fail(409, 'last_admin'); end if;
  update public.offers set status = 'CANCELLED', updated_at = now() where u in (buyer_id, seller_id) and status in ('PENDING', 'COUNTERED');
  update public.offer_history h set conditions = '' from public.offers o where o.id = h.offer_id and ((o.buyer_id = u and h.by_party = 'BUYER') or (o.seller_id = u and h.by_party = 'SELLER'));
  update public.orders set address = '', note = '' where buyer_id = u;
  update public.audit_logs set actor = '' where actor_id = u;
  delete from auth.users where id = u;
end $$;
create function public.my_files() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (select coalesce(jsonb_agg(jsonb_build_object('bucket', bucket_id, 'name', name)), '[]') from storage.objects where bucket_id in ('photos', 'chat') and owner_id = u::text); end $$;

create function public.public_user(id uuid) returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare r jsonb;
begin
  select jsonb_build_object('id', p.id, 'name', app.display_name(p), 'about', p.about, 'governorate', p.governorate, 'city', p.city, 'hours', p.hours, 'type', p.type, 'verified', p.verified, 'memberSince', app.ms(p.created_at),
    'listings', (select count(*) from public.listings l where l.owner_id = p.id and app.is_public(l)), 'rating', (select round(avg(rating), 1) from public.reviews where target_id = p.id and not hidden),
    'reviews', (select count(*) from public.reviews where target_id = p.id and not hidden), 'phoneVerified', false) into r from public.profiles p where p.id = $1 and not p.suspended;
  if r is null then perform app.fail(404, 'not_found'); end if; return r;
end $$;
create function public.user_reviews(id uuid) returns jsonb language sql stable security definer set search_path = '' as $$
  select coalesce(jsonb_agg(jsonb_build_object('author', app.name_of(r.author_id), 'rating', r.rating, 'comment', r.comment, 'at', app.ms(r.created_at)) order by r.created_at desc), '[]')
  from (select * from public.reviews where target_id = $1 and not hidden order by created_at desc limit 100) r $$;

-- --------------------------------------------------------------------------- Catalogue et réglages publics
create function public.catalog() returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('version', 100000 + app.setting('catalog_version')::int, 'attributes', x.attributes, 'photoGuides', x.photo_guides, 'categories', (
    select jsonb_agg(jsonb_build_object('id', c.id, 'icon', c.icon, 'name', jsonb_build_object('fr', c.name_fr, 'ar', c.name_ar, 'en', c.name_en), 'attributes', c.attributes, 'photoGuide', c.photo_guide, 'hidden', c.hidden, 'subcategories', (
      select coalesce(jsonb_agg(jsonb_build_object('id', s.id, 'name', jsonb_build_object('fr', s.name_fr, 'ar', s.name_ar, 'en', s.name_en), 'attributes', s.attributes, 'photoGuide', s.photo_guide, 'hidden', s.hidden) order by s.position, s.id), '[]') from public.subcategories s where s.category_id = c.id)) order by c.position, c.id)
    from public.categories c)) from app.catalog_extras x $$;
create function public.info() returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('listingDays', app.setting('listing_days')::int, 'announcement', app.setting('announcement'), 'catalogVersion', 100000 + app.setting('catalog_version')::int, 'maxPhotos', app.setting('max_photos')::int,
    'photoSide', app.setting('photo_side')::int, 'photoQuality', app.setting('photo_quality')::int, 'photoMaxKb', app.setting('photo_max_kb')::int, 'video', app.setting('video_enabled') = '1') $$;

-- --------------------------------------------------------------------------- Annonces
create function app.listing_json(l public.listings, owner boolean default false) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('listing', jsonb_build_object('id', l.id, 'kind', l.kind, 'title', l.title, 'description', l.description, 'categoryId', l.category_id, 'subcategoryId', coalesce(l.subcategory_id, ''), 'brand', l.brand, 'model', l.model, 'reference', l.reference,
      'condition', l.condition, 'priceMode', l.price_mode, 'saleMode', l.sale_mode, 'priceMillimes', l.price, 'oldPriceMillimes', l.old_price, 'unit', l.unit, 'quantity', l.quantity, 'governorate', l.governorate_id, 'city', l.city, 'delivery', l.delivery,
      'warranty', l.warranty, 'defects', l.defects, 'attributes', l.attributes, 'version', l.version, 'sellerName', l.seller_name, 'delegation', coalesce(l.delegation_id, ''), 'minQuantity', l.min_quantity,
      'tiers', (select coalesce(jsonb_agg(jsonb_build_object('minQty', t.min_quantity, 'unitMillimes', t.unit_price) order by t.min_quantity), '[]') from public.listing_prices t where t.listing_id = l.id),
      'media', (select coalesce(jsonb_agg(m.path order by m.position), '[]') from public.listing_media m where m.listing_id = l.id))
      || case when owner then (select jsonb_build_object('phone', c.phone, 'whatsapp', c.whatsapp, 'showPhone', c.consent) from public.listing_contacts c where c.listing_id = l.id) else '{}'::jsonb end,
    'sellerId', l.owner_id, 'sellerVerified', (select verified from public.profiles where id = l.owner_id), 'moderation', l.moderation, 'moderationNote', case when owner then l.moderation_note else '' end, 'paused', l.paused, 'promoted', l.promoted_until > now(),
    'createdAt', app.ms(l.created_at), 'updatedAt', app.ms(l.updated_at), 'expiresAt', app.ms(l.expires_at), 'expired', l.expired or l.expires_at <= now()) $$;

-- Signaux simples et explicables : l'annonce n'est pas rejetée, une personne la vérifie. Mêmes listes que domain/Orders.kt.
create function app.risks(title text, description text) returns text[] language plpgsql immutable set search_path = '' as $$
declare raw text := title || E'\n' || description; t text := ' ' || app.norm(raw) || ' '; r text[] := '{}';
begin
  if exists (select 1 from unnest(array['western union','moneygram','avance obligatoire','payer d avance','paiement a l avance','mandat cash','envoyez l argent','تسبقه قبل','ابعث الفلوس','حول الفلوس','pay in advance','send money']) w where t like '% ' || w || ' %') then r := r || 'ADVANCE_PAYMENT'::text; end if;
  if exists (select 1 from unnest(array['iptv 12 mois','abonnement iptv','iptv premium','cracke','crackee','crack','sharing','cardsharing','fausse carte','اشتراك iptv','faux billet','faux billets','faux diplome','faux diplomes']) w where t like '% ' || w || ' %') then r := r || 'PIRACY'::text; end if;
  if raw ~* 'https?://|www\.|bit\.ly|t\.me/' then r := r || 'OUTSIDE_LINK'::text; end if;
  if raw ~ '(?<![0-9])(\+?216[ .-]?)?[234579][0-9]([ .-]?[0-9]{3}){2}(?![0-9])' then r := r || 'PHONE_IN_TEXT'::text; end if;
  return r;
end $$;

create function public.publish_listing(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  p jsonb := $1; u uuid := app.caller(); i uuid; v bigint; base bigint; o public.listings; n public.listings; bad text[] := '{}'; priced boolean; media text[]; ph text; wa text; reasons text[]; prev jsonb; t jsonb; lq int := 1; lp bigint; paths text[];
  max_price constant bigint := 1000000000000;
begin
  begin
    i := (p ->> 'id')::uuid; v := (p ->> 'version')::bigint; base := coalesce((p ->> 'baseVersion')::bigint, 0);
    n.kind := p ->> 'kind'; n.title := trim(coalesce(p ->> 'title', '')); n.description := trim(coalesce(p ->> 'description', '')); n.category_id := coalesce(p ->> 'categoryId', ''); n.subcategory_id := nullif(p ->> 'subcategoryId', '');
    n.brand := trim(coalesce(p ->> 'brand', '')); n.model := trim(coalesce(p ->> 'model', '')); n.reference := trim(coalesce(p ->> 'reference', '')); n.condition := p ->> 'condition'; n.price_mode := p ->> 'priceMode'; n.sale_mode := p ->> 'saleMode';
    n.price := (p ->> 'priceMillimes')::bigint; n.old_price := (p ->> 'oldPriceMillimes')::bigint; n.unit := p ->> 'unit'; n.quantity := (p ->> 'quantity')::int; n.min_quantity := coalesce((p ->> 'minQuantity')::int, 1);
    n.governorate_id := coalesce(p ->> 'governorate', ''); n.delegation_id := nullif(p ->> 'delegation', ''); n.city := trim(coalesce(p ->> 'city', '')); n.delivery := coalesce((p ->> 'delivery')::boolean, false);
    n.warranty := trim(coalesce(p ->> 'warranty', '')); n.defects := trim(coalesce(p ->> 'defects', '')); n.attributes := coalesce(p -> 'attributes', '{}'); n.seller_name := trim(coalesce(p ->> 'sellerName', ''));
    select coalesce(array_agg(x order by o1), '{}') into media from jsonb_array_elements_text(coalesce(p -> 'media', '[]')) with ordinality m(x, o1);
  exception when others then perform app.fail(400, 'bad_request');
  end;
  if i is null or v is null or n.kind is null or n.price_mode is null or n.sale_mode is null or n.unit is null then perform app.fail(400, 'bad_request'); end if;
  priced := n.price_mode in ('FIXED', 'NEGOTIABLE'); if not priced then n.price := null; n.old_price := null; end if;
  ph := app.phone(p ->> 'phone'); wa := app.phone(p ->> 'whatsapp');

  if length(n.title) < 5 then bad := bad || 'TITLE_TOO_SHORT'::text; end if;
  if length(n.title) > 120 then bad := bad || 'title'::text; end if;
  if length(n.description) > 3000 then bad := bad || 'description'::text; end if;
  if greatest(length(n.brand), length(n.model), length(n.reference), length(n.city), length(n.warranty), length(n.seller_name)) > 100 or length(n.defects) > 500 then bad := bad || 'length'::text; end if;
  if n.kind not in ('SELL', 'WANTED', 'SERVICE', 'CONSULTATION', 'TRANSPORT_OFFER', 'TRANSPORT_REQUEST') or n.price_mode not in ('FIXED', 'NEGOTIABLE', 'QUOTE', 'FREE') or n.sale_mode not in ('RETAIL', 'WHOLESALE', 'BOTH')
    or n.unit not in ('PIECE', 'KG', 'LITRE', 'METRE', 'CARTON', 'PALLET', 'HOUR', 'JOB') or n.condition not in ('NEW', 'VERY_GOOD', 'GOOD', 'REFURBISHED', 'TO_REPAIR', 'FOR_PARTS') then bad := bad || 'value'::text; end if;
  if priced and coalesce(n.price, 0) not between 1 and max_price then bad := bad || 'PRICE_MISSING'::text; end if;
  if n.old_price is not null and (n.old_price <= coalesce(n.price, 0) or n.old_price > max_price) then bad := bad || 'OLD_PRICE_INVALID'::text; end if;
  if n.quantity is not null and n.quantity not between 1 and 999999 then bad := bad || 'QUANTITY_INVALID'::text; end if;
  if n.min_quantity < 1 or n.min_quantity > n.quantity then bad := bad || 'MIN_QUANTITY_INVALID'::text; end if;
  if n.seller_name = '' then bad := bad || 'NAME_MISSING'::text; end if;
  if ph is null or wa is null then bad := bad || 'PHONE_INVALID'::text; end if;
  if not exists (select 1 from public.governorates where id = n.governorate_id) then bad := bad || 'LOCATION_MISSING'::text; end if;
  if n.delegation_id is not null and not exists (select 1 from public.delegations where id = n.delegation_id and governorate_id = n.governorate_id) then bad := bad || 'delegation'::text; end if;
  if not exists (select 1 from public.categories where id = n.category_id) or (n.subcategory_id is not null and not exists (select 1 from public.subcategories where category_id = n.category_id and id = n.subcategory_id)) then bad := bad || 'CATEGORY_MISSING'::text; end if;
  if v <= 0 or v > app.ms(now()) + 86400000 then bad := bad || 'version'::text; end if;
  if jsonb_typeof(n.attributes) <> 'object' or (select count(*) from jsonb_object_keys(n.attributes)) > 30
    or exists (select 1 from jsonb_each(n.attributes) a where jsonb_typeof(a.value) <> 'string' or length(a.value #>> '{}') > 100 or not exists (select 1 from app.catalog_extras x, jsonb_array_elements(x.attributes) d where d ->> 'id' = a.key)) then bad := bad || 'attributes'::text; end if;
  if cardinality(media) > app.setting('max_photos')::int then perform app.fail(422, 'too_many_photos', app.setting('max_photos')); end if;
  if cardinality(media) <> (select count(distinct x) from unnest(media) x) then bad := bad || 'media'::text; end if;
  if priced and n.sale_mode <> 'RETAIL' and jsonb_array_length(coalesce(p -> 'tiers', '[]')) > 0 then
    if jsonb_array_length(p -> 'tiers') > 6 then bad := bad || 'TIERS_INVALID'::text; else
      lp := n.price;
      for t in select x from jsonb_array_elements(p -> 'tiers') x loop
        if coalesce((t ->> 'minQty')::int, 0) <= lq or coalesce((t ->> 'unitMillimes')::bigint, 0) not between 1 and lp - 1 then bad := bad || 'TIERS_INVALID'::text; exit; end if;
        lq := (t ->> 'minQty')::int; lp := (t ->> 'unitMillimes')::bigint;
      end loop; end if;
  end if;
  if cardinality(bad) > 0 then perform app.fail(422, 'invalid_listing', array_to_string(bad, ',')); end if;
  perform app.check_limit('listing:' || u, 100, 86400);

  -- Un seul envoi à la fois par personne : les limites et la recherche de doublons ne se contournent pas en parallèle.
  perform 1 from public.profiles where id = u for update;
  select * into o from public.listings where id = i for update;
  if o.id is not null and o.owner_id <> u then perform app.fail(403, 'not_owner'); end if;
  if o.removed_at is not null then perform app.fail(410, 'removed'); end if;
  -- Écrite sur un autre appareil entre-temps : la personne choisit, rien n'est écrasé en silence.
  if o.id is not null and v <> o.version and (v < o.version or (base <> 0 and base <> o.version)) then perform app.fail(409, 'conflict', o.version::text); end if;
  -- Même version reçue une deuxième fois : rien à refaire, la réponse perdue est renvoyée.
  if o.id is not null and v = o.version then return app.listing_json(o, true); end if;
  if o.id is null then
    if exists (select 1 from public.categories where id = n.category_id and hidden) or exists (select 1 from public.subcategories where category_id = n.category_id and id = n.subcategory_id and hidden) then perform app.fail(422, 'invalid_listing', 'CATEGORY_MISSING'); end if;
    if (select count(*) from public.listings where owner_id = u and removed_at is null and not expired) >= app.setting('max_listings')::int then perform app.fail(409, 'too_many_listings', app.setting('max_listings')); end if;
  end if;
  if exists (select 1 from unnest(media) x where x !~ ('^' || u || '/[0-9a-f-]{36}$') or not exists (select 1 from storage.objects s where s.bucket_id = 'photos' and s.name = x || '/hd.webp') or not exists (select 1 from storage.objects s where s.bucket_id = 'photos' and s.name = x || '/t.webp')) then
    perform app.fail(422, 'invalid_listing', 'media'); end if;

  n.search_title := app.norm(n.title);
  select app.norm(concat_ws(' ', n.title, n.brand, n.model, n.reference, c.name_fr, c.name_ar, c.name_en, s.name_fr, s.name_ar, s.name_en, n.description, n.city, d.name_fr, d.name_ar, (select string_agg(value, ' ') from jsonb_each_text(n.attributes)))) into n.search_text
    from public.categories c left join public.subcategories s on s.category_id = c.id and s.id = n.subcategory_id left join public.delegations d on d.id = n.delegation_id where c.id = n.category_id;
  reasons := app.risks(n.title, n.description);
  if exists (select 1 from public.listings l where owner_id = u and id <> i and removed_at is null and not expired and not paused and kind = n.kind and category_id = n.category_id and search_title = n.search_title and price is not distinct from n.price and governorate_id = n.governorate_id) then reasons := reasons || 'DUPLICATE'::text; end if;
  if app.setting('moderate_all') = '1' and app.rank(app.role_of(u)) < 2 then reasons := reasons || 'ALL'::text; end if;
  if o.moderation = 'PENDING' and o.moderation_note = 'reported' then reasons := array['reported']; end if;
  n.moderation := case when cardinality(reasons) > 0 or o.moderation = 'REJECTED' then 'PENDING' else 'APPROVED' end; n.moderation_note := array_to_string(reasons, ',');

  insert into public.listings (id, owner_id, version, kind, title, description, category_id, subcategory_id, brand, model, reference, condition, price_mode, sale_mode, price, old_price, unit, quantity, min_quantity, governorate_id, delegation_id, city, delivery, warranty, defects, attributes, seller_name, search_title, search_text, expires_at, moderation, moderation_note)
  values (i, u, v, n.kind, n.title, n.description, n.category_id, n.subcategory_id, n.brand, n.model, n.reference, n.condition, n.price_mode, n.sale_mode, n.price, n.old_price, n.unit, n.quantity, n.min_quantity, n.governorate_id, n.delegation_id, n.city, n.delivery, n.warranty, n.defects, n.attributes, n.seller_name, n.search_title, n.search_text,
    now() + make_interval(days => app.setting('listing_days')::int), n.moderation, n.moderation_note)
  on conflict (id) do update set version = excluded.version, kind = excluded.kind, title = excluded.title, description = excluded.description, category_id = excluded.category_id, subcategory_id = excluded.subcategory_id, brand = excluded.brand, model = excluded.model, reference = excluded.reference, condition = excluded.condition,
    price_mode = excluded.price_mode, sale_mode = excluded.sale_mode, price = excluded.price, old_price = excluded.old_price, unit = excluded.unit, quantity = excluded.quantity, min_quantity = excluded.min_quantity, governorate_id = excluded.governorate_id, delegation_id = excluded.delegation_id, city = excluded.city, delivery = excluded.delivery,
    warranty = excluded.warranty, defects = excluded.defects, attributes = excluded.attributes, seller_name = excluded.seller_name, search_title = excluded.search_title, search_text = excluded.search_text, expires_at = excluded.expires_at, moderation = excluded.moderation, moderation_note = excluded.moderation_note, paused = false, expired = false, updated_at = now()
  returning * into n;
  insert into public.listing_contacts values (i, ph, wa, coalesce((p ->> 'showPhone')::boolean, false) and (ph <> '' or wa <> '')) on conflict (listing_id) do update set phone = excluded.phone, whatsapp = excluded.whatsapp, consent = excluded.consent;
  delete from public.listing_prices where listing_id = i;
  if priced and n.sale_mode <> 'RETAIL' then insert into public.listing_prices select i, (x ->> 'minQty')::int, (x ->> 'unitMillimes')::bigint from jsonb_array_elements(coalesce(p -> 'tiers', '[]')) x; end if;
  delete from public.listing_media where listing_id = i; insert into public.listing_media select i, ord, x from unnest(media) with ordinality m(x, ord);
  if coalesce(n.quantity, 0) <> coalesce(o.quantity, 0) then insert into public.stock_movements (listing_id, delta, quantity_after, reason, actor_id) values (i, coalesce(n.quantity, 0) - coalesce(o.quantity, 0), n.quantity, case when o.id is null then 'PUBLISH' else 'EDIT' end, u); end if;
  insert into public.sync_queue_metadata values (u, i || ':' || v, 'PUBLISH', i) on conflict do nothing;
  return app.listing_json(n, true);
end $$;

-- Renvoie les fichiers que le téléphone doit effacer. Déjà supprimée ou jamais arrivée : le résultat voulu est atteint.
create function public.delete_listing(id uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); w uuid; f jsonb;
begin
  select owner_id into w from public.listings l where l.id = $1 for update;
  if w is null then return '[]'; elsif w <> u then perform app.fail(403, 'not_owner'); end if;
  select coalesce(jsonb_agg(jsonb_build_object('bucket', 'photos', 'name', s.name)), '[]') into f from public.listing_media m join storage.objects s on s.bucket_id = 'photos' and s.name in (m.path || '/hd.webp', m.path || '/t.webp') where m.listing_id = $1;
  update public.listings l set removed_at = coalesce(removed_at, now()), updated_at = now() where l.id = $1;
  delete from public.listing_media where listing_id = $1; update public.listing_contacts set phone = '', whatsapp = '', consent = false where listing_id = $1;
  insert into public.sync_queue_metadata values (u, $1 || ':DELETE', 'DELETE', $1) on conflict do nothing;
  return f;
end $$;
create function public.pause_listing(id uuid, paused boolean) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller();
begin
  update public.listings l set paused = $2, updated_at = now() where l.id = $1 and l.owner_id = u and l.removed_at is null;
  if not found then perform app.fail(404, 'not_found'); end if;
end $$;
create function public.my_listings() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (select coalesce(jsonb_agg(app.listing_json(l, true) order by l.updated_at desc), '[]') from public.listings l where owner_id = u and removed_at is null); end $$;
create function public.my_stats() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (select coalesce(jsonb_agg(jsonb_build_object('listingId', l.id, 'views', (select count(*) from app.listing_hits h where h.listing_id = l.id and kind = 'VIEW'), 'contacts', (select count(*) from app.listing_hits h where h.listing_id = l.id and kind = 'CONTACT'),
  'negotiations', (select count(*) from public.offers o where o.listing_id = l.id))), '[]') from public.listings l where owner_id = u and removed_at is null); end $$;

create function public.get_listing(id uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare l public.listings; mine boolean;
begin
  perform app.check_limit('get:' || app.visitor(), 600, 60);
  select * into l from public.listings x where x.id = $1 and removed_at is null; mine := l.owner_id = auth.uid();
  if l.id is null or not (app.is_public(l) or coalesce(mine, false) or app.can('LISTINGS_READ')) then perform app.fail(404, 'not_found'); end if;
  if app.is_public(l) and not coalesce(mine, false) then insert into app.listing_hits values (l.id, 'VIEW', app.visitor()) on conflict do nothing; end if;
  return app.listing_json(l, coalesce(mine, false));
end $$;

-- Le numéro n'est donné qu'à une personne connectée, si le vendeur l'a accepté pour cette annonce, 40 fois par jour au plus.
create function public.listing_contact(id uuid) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); l public.listings; c public.listing_contacts;
begin
  select * into l from public.listings x where x.id = $1; if l.id is null or not app.is_public(l) then perform app.fail(404, 'not_found'); end if;
  if app.are_blocked(u, l.owner_id) then perform app.fail(403, 'blocked_user'); end if;
  select * into c from public.listing_contacts where listing_id = $1;
  if not c.consent and l.owner_id <> u then perform app.fail(403, 'phone_private'); end if;
  perform app.check_limit('contact:' || u, 40, 86400);
  if l.owner_id <> u then insert into app.listing_hits values ($1, 'CONTACT', app.visitor()) on conflict do nothing; end if;
  return jsonb_build_object('phone', c.phone, 'whatsapp', c.whatsapp);
end $$;

create function app.km(lat1 double precision, lon1 double precision, lat2 double precision, lon2 double precision) returns double precision language sql immutable parallel safe set search_path = '' as $$
  select 12742 * asin(sqrt(least(1, power(sin(radians(lat2 - lat1) / 2), 2) + cos(radians(lat1)) * cos(radians(lat2)) * power(sin(radians(lon2 - lon1) / 2), 2)))) $$;

-- `terms` : pour chaque mot cherché, le mot et ses synonymes (dialecte compris), préparés par l'application.
create function public.search_listings(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare
  f jsonb := $1; lim int := least(greatest(coalesce((f ->> 'limit')::int, 24), 1), 50); off int := least(greatest(coalesce((f ->> 'offset')::int, 0), 0), 2000); s text := coalesce(f ->> 'sort', 'RELEVANCE');
  la double precision := (f ->> 'lat')::double precision; lo double precision := (f ->> 'lon')::double precision; km int := (f ->> 'km')::int; q text := ''; w text[]; words text[]; cond text := ''; r jsonb; found_n int;
begin
  perform app.check_limit('search:' || app.visitor(), 240, 60);
  for words in select array(select distinct x from (select app.norm(jsonb_array_elements_text(t)) x) y where x <> '' limit 12) from (select t from jsonb_array_elements(coalesce(f -> 'terms', '[]')) with ordinality e(t, n) order by n limit 8) z loop
    if cardinality(words) = 0 then continue; end if;
    cond := cond || format(' and ((l.search_text like any (%L::text[])) or exists (select 1 from unnest(%L::text[]) x where length(x) >= 4 and x !~ ''[0-9]'' and extensions.word_similarity(x, l.search_text) >= 0.5))',
      array(select case when length(x) >= 4 and x !~ '[0-9]' then '%' || x || '%' else '% ' || x || '%' end from unnest(words) x) || array(select x || '%' from unnest(words) x), array[app.norm((select e.t ->> 0 from jsonb_array_elements(f -> 'terms') with ordinality e(t, n) where app.norm(e.t ->> 0) = any (words) order by n limit 1))]);
  end loop;
  select string_agg(app.norm(t ->> 0), ' ') into q from jsonb_array_elements(coalesce(f -> 'terms', '[]')) t;
  execute format($q$
    with hits as (
      select l, row_number() over (order by %s l.created_at desc, l.id) as rn
      from public.listings l join public.governorates g on g.id = l.governorate_id left join public.delegations d on d.id = l.delegation_id
      where l.removed_at is null and not l.paused and not l.expired and l.moderation = 'APPROVED' and l.expires_at > now() and exists (select 1 from public.profiles p where p.id = l.owner_id and not p.suspended)
        and ($1 ->> 'seller' is null or l.owner_id = ($1 ->> 'seller')::uuid)
        and (jsonb_array_length(coalesce($1 -> 'kinds', '[]')) = 0 or $1 -> 'kinds' ? l.kind)
        and ($1 ->> 'category' is null or l.category_id = $1 ->> 'category') and ($1 ->> 'subcategory' is null or l.subcategory_id = $1 ->> 'subcategory')
        and ($1 ->> 'governorate' is null or l.governorate_id = $1 ->> 'governorate') and ($1 ->> 'delegation' is null or l.delegation_id = $1 ->> 'delegation')
        and ($1 ->> 'min' is null or case when l.price_mode = 'FREE' then 0 else l.price end >= ($1 ->> 'min')::bigint) and ($1 ->> 'max' is null or case when l.price_mode = 'FREE' then 0 else l.price end <= ($1 ->> 'max')::bigint)
        and case $1 ->> 'condition' when 'NEW' then l.condition = 'NEW' when 'USED' then l.condition <> 'NEW' else true end
        and (not coalesce(($1 ->> 'wholesale')::boolean, false) or l.sale_mode <> 'RETAIL') and (not coalesce(($1 ->> 'free')::boolean, false) or l.price_mode = 'FREE') and (not coalesce(($1 ->> 'negotiable')::boolean, false) or l.price_mode = 'NEGOTIABLE')
        and (not coalesce(($1 ->> 'delivery')::boolean, false) or l.delivery) and (not coalesce(($1 ->> 'warranty')::boolean, false) or l.warranty <> '') and (not coalesce(($1 ->> 'promo')::boolean, false) or l.old_price is not null) and (not coalesce(($1 ->> 'stock')::boolean, false) or coalesce(l.quantity, 1) > 0)
        and ($5::int is null or $3 is null or app.km($3, $4, coalesce(d.lat, g.lat), coalesce(d.lon, g.lon)) <= $5) %s
      order by rn limit $6 offset $7)
    select coalesce(jsonb_agg(app.listing_json(h.l) order by h.rn) filter (where h.rn <= $7 + $6 - 1), '[]'), count(*) from hits h $q$,
    case s when 'PRICE_ASC' then 'case when l.price_mode = ''FREE'' then 0 else l.price end asc nulls last,' when 'PRICE_DESC' then 'case when l.price_mode = ''FREE'' then 0 else l.price end desc nulls last,'
      when 'DISTANCE' then case when la is null then '' else 'app.km($3, $4, coalesce(d.lat, g.lat), coalesce(d.lon, g.lon)) asc nulls last,' end when 'NEWEST' then '' else '(l.promoted_until > now()) desc,' || case when coalesce(q, '') = '' then '' else 'extensions.word_similarity($2, l.search_title) desc,' end end, cond)
    into r, found_n using f, q, la, lo, km, lim + 1, off;
  return jsonb_build_object('items', r, 'next', case when found_n > lim then off + lim end);
exception when invalid_text_representation or numeric_value_out_of_range or invalid_parameter_value then perform app.fail(400, 'bad_request'); return null;
end $$;

create function public.my_favorites() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return jsonb_build_object('items', (select coalesce(jsonb_agg(jsonb_build_object('listingId', listing_id, 'priceWhenAdded', price_when_added, 'addedAt', app.ms(created_at))), '[]') from (select * from public.favorites where user_id = u order by created_at desc limit 500) f),
  'listings', (select coalesce(jsonb_agg(app.listing_json(l)), '[]') from public.favorites f join public.listings l on l.id = f.listing_id where f.user_id = u and app.is_public(l))); end $$;
create function app.limit_favorites() returns trigger language plpgsql security definer set search_path = '' as $$
begin if (select count(*) from public.favorites where user_id = new.user_id) >= 500 then perform app.fail(409, 'too_many'); end if; return new; end $$;
create trigger limit_favorites before insert on public.favorites for each row execute function app.limit_favorites();

create function public.report(jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); t uuid;
begin
  begin t := ($1 ->> 'targetId')::uuid; exception when others then perform app.fail(400, 'bad_request'); end;
  if length($1 ->> 'details') > 1000 or $1 ->> 'target' not in ('LISTING', 'USER') or $1 ->> 'reason' not in ('SCAM', 'FORBIDDEN', 'COUNTERFEIT', 'WRONG_PRICE', 'OFFENSIVE', 'OTHER') then perform app.fail(422, 'invalid'); end if;
  if not (case when $1 ->> 'target' = 'LISTING' then exists (select 1 from public.listings where id = t) else exists (select 1 from public.profiles where id = t) end) then perform app.fail(404, 'not_found'); end if;
  perform app.check_limit('report:' || u, 20, 86400);
  insert into public.reports (reporter_id, target, target_id, reason, details) values (u, $1 ->> 'target', t, $1 ->> 'reason', trim(coalesce($1 ->> 'details', ''))) on conflict (reporter_id, target, target_id) do update set reason = excluded.reason, details = excluded.details;
  -- Trois personnes différentes : l'annonce est masquée jusqu'à la vérification.
  if $1 ->> 'target' = 'LISTING' and (select count(*) from public.reports where target = 'LISTING' and target_id = t and status = 'OPEN') >= 3 then
    update public.listings set moderation = 'PENDING', moderation_note = 'reported', updated_at = now() where id = t and moderation = 'APPROVED'; end if;
end $$;

create function public.current_ads(category text default null, governorate text default null) returns jsonb language plpgsql security definer set search_path = '' as $$
declare r jsonb; x uuid;
begin
  select coalesce(jsonb_agg(jsonb_build_object('id', a.id, 'title', a.title, 'body', a.body, 'url', a.url, 'mediaId', a.media_path, 'category', coalesce(a.category_id, ''), 'governorate', coalesce(a.governorate_id, ''))), '[]') into r from (
    select * from public.advertisements a where active and now() between starts_at and ends_at and (category_id is null or category_id = $1) and (governorate_id is null or governorate_id = $2) order by created_at desc limit 3) a;
  for x in select (e ->> 'id')::uuid from jsonb_array_elements(r) e loop
    insert into app.ad_hits values (x, 'VIEW', app.visitor()) on conflict do nothing; if found then update public.advertisements set views = views + 1 where id = x; end if; end loop;
  return r;
end $$;
create function public.ad_click(id uuid) returns void language plpgsql security definer set search_path = '' as $$
begin
  if not exists (select 1 from public.advertisements a where a.id = $1) then return; end if;
  insert into app.ad_hits values ($1, 'CLICK', app.visitor()) on conflict do nothing; if found then update public.advertisements a set clicks = clicks + 1 where a.id = $1; end if;
end $$;

-- --------------------------------------------------------------------------- Négociation
create function app.offer_json(o public.offers) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', o.id, 'listingId', coalesce(o.listing_id::text, ''), 'listingTitle', o.listing_title, 'initialUnitMillimes', o.initial_unit,
    'offers', (select jsonb_agg(jsonb_build_object('by', by_party, 'quantity', quantity, 'unitMillimes', unit_price, 'conditions', conditions, 'at', app.ms(created_at)) order by round) from public.offer_history h where h.offer_id = o.id and round is not null),
    'status', case when o.status in ('PENDING', 'COUNTERED') and o.expires_at <= now() then 'EXPIRED' else o.status end, 'expiresAt', app.ms(o.expires_at), 'updatedAt', app.ms(o.updated_at), 'iAm', case when o.buyer_id = auth.uid() then 'BUYER' else 'SELLER' end,
    'peerId', coalesce((case when o.buyer_id = auth.uid() then o.seller_id else o.buyer_id end)::text, ''), 'peerName', app.name_of(case when o.buyer_id = auth.uid() then o.seller_id else o.buyer_id end), 'orderId', (select id from public.orders x where x.offer_id = o.id)) $$;

create function app.open_listing(i uuid, u uuid) returns public.listings language plpgsql stable security definer set search_path = '' as $$
declare l public.listings;
begin
  select * into l from public.listings where id = i; if l.id is null or not app.is_public(l) then perform app.fail(404, 'not_found'); end if;
  if l.owner_id = u then perform app.fail(409, 'own_listing'); end if;
  if app.are_blocked(u, l.owner_id) then perform app.fail(403, 'blocked_user'); end if;
  return l;
end $$;

create function public.make_offer(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); i uuid; li uuid; q int; p bigint; c text := trim(coalesce($1 ->> 'conditions', '')); l public.listings; o public.offers; initial bigint;
begin
  begin i := ($1 ->> 'id')::uuid; li := ($1 ->> 'listingId')::uuid; q := ($1 ->> 'quantity')::int; p := ($1 ->> 'unitMillimes')::bigint; exception when others then perform app.fail(422, 'invalid_offer'); end;
  if i is null or li is null then perform app.fail(400, 'bad_request'); end if;
  if coalesce(q, 0) not between 1 and 1000000 or coalesce(p, 0) not between 1 and 1000000000000 or length(c) > 500 then perform app.fail(422, 'invalid_offer'); end if;
  -- Même demande envoyée deux fois (réponse perdue) : la première est renvoyée.
  select * into o from public.offers where id = i; if o.id is not null then if o.buyer_id is distinct from u then perform app.fail(404, 'not_found'); end if; return app.offer_json(o); end if;
  l := app.open_listing(li, u); perform app.check_limit('offer:' || u, 60, 86400);
  if q < l.min_quantity then perform app.fail(409, 'below_minimum', l.min_quantity::text); end if;
  update public.offers set status = 'EXPIRED' where listing_id = li and buyer_id = u and status in ('PENDING', 'COUNTERED') and expires_at <= now();
  select coalesce((select unit_price from public.listing_prices where listing_id = li and min_quantity <= q order by min_quantity desc limit 1), l.price) into initial;
  begin
    insert into public.offers (id, listing_id, listing_title, buyer_id, seller_id, initial_unit, status, quantity, unit_price, last_by, expires_at) values (i, li, l.title, u, l.owner_id, initial, 'PENDING', q, p, 'BUYER', now() + interval '7 days') returning * into o;
  exception when unique_violation then perform app.fail(409, 'already_negotiating'); end;
  insert into public.offer_history (offer_id, action, by_party, round, quantity, unit_price, conditions) values (i, 'OFFER', 'BUYER', 1, q, p, c);
  perform app.emit(l.owner_id, 'NEGOTIATION', i::text, l.title);
  return app.offer_json(o);
end $$;

-- `action` : COUNTER, ACCEPT, REFUSE, CANCEL. Une offre acceptée est un accord de principe : aucun paiement n'a lieu.
create function public.answer_offer(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); i uuid; a text := $1 ->> 'action'; q int; p bigint; seen int; c text := trim(coalesce($1 ->> 'conditions', '')); o public.offers; me text;
begin
  begin i := ($1 ->> 'id')::uuid; q := ($1 ->> 'quantity')::int; p := ($1 ->> 'unitMillimes')::bigint; seen := ($1 ->> 'seenOffers')::int; exception when others then perform app.fail(422, 'invalid_offer'); end;
  if a is null or a not in ('COUNTER', 'ACCEPT', 'REFUSE', 'CANCEL') then perform app.fail(400, 'bad_request'); end if;
  perform app.check_limit('offer:' || u, 300, 86400);
  -- Le verrou fait passer deux réponses simultanées l'une après l'autre ; la seconde relit l'état laissé par la première.
  select * into o from public.offers where id = i and u in (buyer_id, seller_id) for update;
  if o.id is null then perform app.fail(404, 'not_found'); end if;
  me := case when o.buyer_id = u then 'BUYER' else 'SELLER' end;
  if a in ('COUNTER', 'ACCEPT') and app.are_blocked(o.buyer_id, o.seller_id) then perform app.fail(403, 'blocked_user'); end if;
  if seen is not null and seen <> o.rounds then perform app.fail(409, 'offer_changed'); end if;
  if o.status not in ('PENDING', 'COUNTERED') or o.expires_at <= now() then perform app.fail(409, 'closed'); end if;
  if a <> 'CANCEL' and o.last_by = me then perform app.fail(409, 'not_your_turn'); end if;
  if a = 'ACCEPT' and not coalesce(($1 ->> 'confirmed')::boolean, false) then perform app.fail(409, 'needs_confirmation'); end if;
  if a = 'COUNTER' then
    if coalesce(q, 0) not between 1 and 1000000 or coalesce(p, 0) not between 1 and 1000000000000 or length(c) > 500 then perform app.fail(422, 'invalid_offer'); end if;
    if o.rounds >= 60 then perform app.fail(409, 'too_many_offers'); end if;
    update public.offers set status = 'COUNTERED', quantity = q, unit_price = p, last_by = me, rounds = rounds + 1, expires_at = now() + interval '7 days', updated_at = now() where id = i returning * into o;
    insert into public.offer_history (offer_id, action, by_party, round, quantity, unit_price, conditions) values (i, 'COUNTER', me, o.rounds, q, p, c);
  else
    update public.offers set status = case a when 'ACCEPT' then 'ACCEPTED' when 'REFUSE' then 'REFUSED' else 'CANCELLED' end, updated_at = now() where id = i returning * into o;
    insert into public.offer_history (offer_id, action, by_party) values (i, a, me);
  end if;
  perform app.emit(case when me = 'BUYER' then o.seller_id else o.buyer_id end, 'NEGOTIATION', i::text, o.listing_title);
  return app.offer_json(o);
end $$;
create function public.my_offers() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (select coalesce(jsonb_agg(app.offer_json(o) order by o.updated_at desc), '[]') from (select * from public.offers where u in (buyer_id, seller_id) order by updated_at desc limit 200) o); end $$;

-- --------------------------------------------------------------------------- Commandes : nées d'un accord, elles n'engagent le vendeur qu'après sa confirmation.
create function app.order_json(o public.orders) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', o.id, 'negotiationId', o.offer_id, 'listingId', coalesce(o.listing_id::text, ''), 'listingTitle', o.listing_title, 'quantity', o.quantity, 'unitMillimes', o.unit_price, 'totalMillimes', o.unit_price * o.quantity, 'status', o.status, 'delivery', o.delivery, 'address', o.address, 'note', o.note,
    'iAm', case when o.buyer_id = auth.uid() then 'BUYER' else 'SELLER' end, 'peerId', coalesce((case when o.buyer_id = auth.uid() then o.seller_id else o.buyer_id end)::text, ''), 'peerName', app.name_of(case when o.buyer_id = auth.uid() then o.seller_id else o.buyer_id end),
    'events', o.events, 'reviewed', exists (select 1 from public.reviews r where r.order_id = o.id and r.author_id = auth.uid()), 'createdAt', app.ms(o.created_at), 'updatedAt', app.ms(o.updated_at)) $$;
create function app.order_event(a text, by_party text, note text) returns jsonb language sql stable set search_path = '' as $$ select jsonb_build_array(jsonb_build_object('action', a, 'by', by_party, 'note', note, 'at', app.ms(now()))) $$;

create function public.place_order(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); f public.offers; o public.orders; d boolean := coalesce(($1 ->> 'delivery')::boolean, false); ad text := trim(coalesce($1 ->> 'address', '')); nt text := trim(coalesce($1 ->> 'note', ''));
begin
  if (d and length(ad) < 5) or length(ad) > 300 or length(nt) > 500 then perform app.fail(422, 'invalid', 'address'); end if;
  select * into f from public.offers where id = ($1 ->> 'offerId')::uuid and u in (buyer_id, seller_id) for update;
  if f.id is null then perform app.fail(404, 'not_found'); elsif f.buyer_id <> u then perform app.fail(403, 'buyer_only'); elsif f.status <> 'ACCEPTED' then perform app.fail(409, 'not_accepted'); end if;
  select * into o from public.orders where offer_id = f.id;
  if o.id is null then
    insert into public.orders (offer_id, listing_id, listing_title, buyer_id, seller_id, quantity, unit_price, status, delivery, address, note, events) values (f.id, f.listing_id, f.listing_title, f.buyer_id, f.seller_id, f.quantity, f.unit_price, 'PLACED', d, ad, nt, app.order_event('PLACED', 'BUYER', '')) returning * into o;
    perform app.emit(f.seller_id, 'ORDER', o.id::text, o.listing_title);
  end if;
  return app.order_json(o);
end $$;

create function app.move_stock(l uuid, delta int, reason text, u uuid) returns void language plpgsql security definer set search_path = '' as $$
declare q int;
begin
  select quantity into q from public.listings where id = l for update; if q is null then return; end if;
  if q + delta < 0 then perform app.fail(409, 'not_enough_stock'); end if;
  update public.listings set quantity = q + delta, updated_at = now() where id = l;
  insert into public.stock_movements (listing_id, delta, quantity_after, reason, actor_id) values (l, $2, q + $2, $3, u);
end $$;
create function public.act_order(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); o public.orders; a text := $1 ->> 'action'; nt text := trim(coalesce($1 ->> 'note', '')); me text; nx text;
begin
  if length(nt) > 500 then perform app.fail(422, 'invalid', 'note'); end if; if a = 'DISPUTE' and nt = '' then perform app.fail(422, 'reason_required'); end if;
  select * into o from public.orders where id = ($1 ->> 'id')::uuid and u in (buyer_id, seller_id) for update; if o.id is null then perform app.fail(404, 'not_found'); end if;
  me := case when o.buyer_id = u then 'BUYER' else 'SELLER' end;
  nx := case when a = 'CONFIRM' and o.status = 'PLACED' and me = 'SELLER' then 'CONFIRMED' when a = 'SHIP' and o.status = 'CONFIRMED' and me = 'SELLER' then 'SHIPPED' when a = 'RECEIVE' and o.status in ('CONFIRMED', 'SHIPPED') and me = 'BUYER' then 'RECEIVED'
    when a = 'CANCEL' and o.status in ('PLACED', 'CONFIRMED') then 'CANCELLED' when a = 'DISPUTE' and o.status in ('CONFIRMED', 'SHIPPED') then 'DISPUTED' end;
  if nx is null then perform app.fail(409, 'not_allowed'); end if;
  if a = 'CONFIRM' then perform app.move_stock(o.listing_id, -o.quantity, 'ORDER', u); elsif a = 'CANCEL' and o.status = 'CONFIRMED' then perform app.move_stock(o.listing_id, o.quantity, 'ORDER_CANCELLED', u); end if;
  update public.orders set status = nx, events = events || app.order_event(a, me, nt), updated_at = now() where id = o.id returning * into o;
  perform app.emit(case when me = 'BUYER' then o.seller_id else o.buyer_id end, 'ORDER', o.id::text, o.listing_title);
  return app.order_json(o);
end $$;
create function public.my_orders() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (select coalesce(jsonb_agg(app.order_json(o) order by o.updated_at desc), '[]') from (select * from public.orders where u in (buyer_id, seller_id) order by updated_at desc limit 200) o); end $$;
create function public.review_order(jsonb) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); o public.orders; n int := ($1 ->> 'rating')::int; peer uuid;
begin
  if coalesce(n, 0) not between 1 and 5 or length($1 ->> 'comment') > 600 then perform app.fail(422, 'invalid', 'rating'); end if;
  select * into o from public.orders where id = ($1 ->> 'id')::uuid and u in (buyer_id, seller_id); if o.id is null then perform app.fail(404, 'not_found'); end if;
  if o.status <> 'RECEIVED' then perform app.fail(409, 'not_received'); end if; peer := case when o.buyer_id = u then o.seller_id else o.buyer_id end; if peer is null then perform app.fail(404, 'not_found'); end if;
  insert into public.reviews (order_id, author_id, target_id, rating, comment) values (o.id, u, peer, n, trim(coalesce($1 ->> 'comment', ''))) on conflict do nothing; if not found then perform app.fail(409, 'already_reviewed'); end if;
end $$;

-- --------------------------------------------------------------------------- Messagerie
create function app.conversation_json(c public.conversations) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', c.id, 'listingId', coalesce(c.listing_id::text, ''), 'listingTitle', c.listing_title, 'peerId', x.peer, 'peerName', app.name_of(x.peer), 'lastMessage', c.last_text, 'lastAt', app.ms(c.last_at), 'blocked', app.are_blocked(c.buyer_id, c.seller_id),
    'unread', (select count(*) from public.messages m join public.conversation_members v on v.conversation_id = c.id and v.user_id = auth.uid() where m.conversation_id = c.id and m.sender_id <> auth.uid() and m.seq > v.read_seq))
  from (select case when c.buyer_id = auth.uid() then c.seller_id else c.buyer_id end as peer) x $$;
create function app.message_json(m public.messages) returns jsonb language sql stable security definer set search_path = '' as $$
  select jsonb_build_object('id', m.id, 'seq', m.seq, 'conversationId', m.conversation_id, 'mine', m.sender_id = auth.uid(), 'body', m.body, 'mediaId', m.media_path, 'at', app.ms(m.created_at)) $$;

create function public.my_conversations() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (select coalesce(jsonb_agg(app.conversation_json(c) order by c.last_at desc), '[]') from (select * from public.conversations where u in (buyer_id, seller_id) and last_seq > 0 order by last_at desc limit 200) c); end $$;
create function public.open_conversation(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); i uuid := ($1 ->> 'listingId')::uuid; c public.conversations; l public.listings;
begin
  select * into c from public.conversations where listing_id = i and buyer_id = u;
  if c.id is null then
    -- Le vendeur retrouve la conversation ouverte par l'acheteur depuis ses négociations.
    l := app.open_listing(i, u); perform app.check_limit('conv:' || u, 60, 86400);
    insert into public.conversations (listing_id, listing_title, buyer_id, seller_id) values (i, l.title, u, l.owner_id) on conflict (listing_id, buyer_id) do update set listing_title = excluded.listing_title returning * into c;
    insert into public.conversation_members values (c.id, u, 'BUYER'), (c.id, l.owner_id, 'SELLER') on conflict do nothing;
  end if;
  return app.conversation_json(c);
end $$;
create function public.send_message(jsonb) returns jsonb language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller(); i uuid := ($1 ->> 'id')::uuid; ci uuid := ($1 ->> 'conversationId')::uuid; b text := trim(coalesce($1 ->> 'body', '')); f text := nullif($1 ->> 'mediaId', ''); m public.messages; c public.conversations;
begin
  if i is null or (b = '' and f is null) or length(b) > 2000 then perform app.fail(422, 'invalid', 'body'); end if;
  select * into m from public.messages where id = i;
  if m.id is not null then if m.sender_id <> u or m.conversation_id <> ci then perform app.fail(404, 'not_found'); end if; return app.message_json(m); end if;
  perform app.check_limit('msg:' || u, 40, 60);
  if f is not null and (f !~ ('^' || u || '/[0-9a-f-]{36}$') or not exists (select 1 from storage.objects s where s.bucket_id = 'chat' and s.name = f || '/hd.webp')) then perform app.fail(422, 'invalid', 'media'); end if;
  select * into c from public.conversations where id = ci and u in (buyer_id, seller_id) for update; if c.id is null then perform app.fail(404, 'not_found'); end if;
  if app.are_blocked(c.buyer_id, c.seller_id) then perform app.fail(403, 'blocked_user'); end if;
  update public.conversations set last_seq = last_seq + 1, last_text = left(b, 140), last_at = now() where id = ci returning * into c;
  insert into public.messages (id, conversation_id, seq, sender_id, body, media_path) values (i, ci, c.last_seq, u, b, f) returning * into m;
  perform app.emit(case when c.buyer_id = u then c.seller_id else c.buyer_id end, 'MESSAGE', ci::text, c.listing_title);
  return app.message_json(m);
end $$;
create function public.conversation_messages(id uuid, after bigint default 0) returns jsonb language plpgsql stable security definer set search_path = '' as $$
begin
  perform app.caller(); if not app.is_member($1) then perform app.fail(404, 'not_found'); end if;
  -- Première ouverture : les plus récents. Ensuite : la suite, dans l'ordre, sans trou.
  if $2 <= 0 then return (select coalesce(jsonb_agg(app.message_json(m) order by m.seq), '[]') from (select * from public.messages where conversation_id = $1 order by seq desc limit 200) m); end if;
  return (select coalesce(jsonb_agg(app.message_json(m) order by m.seq), '[]') from (select * from public.messages where conversation_id = $1 and seq > $2 order by seq limit 200) m);
end $$;
create function public.read_conversation(id uuid, seq bigint) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller();
begin update public.conversation_members m set read_seq = greatest(read_seq, least($2, c.last_seq)) from public.conversations c where c.id = $1 and m.conversation_id = $1 and m.user_id = u; if not found then perform app.fail(404, 'not_found'); end if; end $$;

-- --------------------------------------------------------------------------- Notifications
create function public.events(since bigint default -1) returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller(); e jsonb; m bigint;
begin
  if $1 < 0 then return jsonb_build_object('events', '[]'::jsonb, 'last', coalesce((select last from app.notification_counters where user_id = u), 0)); end if;
  select coalesce(jsonb_agg(jsonb_build_object('id', n.id, 'type', n.type, 'ref', n.ref, 'title', n.title, 'at', app.ms(n.created_at)) order by n.id), '[]'), max(n.id) into e, m from (select * from public.notifications where user_id = u and id > $1 order by id limit 200) n;
  return jsonb_build_object('events', e, 'last', coalesce(m, $1));
end $$;
create function public.my_notifications(before bigint default null) returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (with p as (select * from public.notifications where user_id = u and ($1 is null or id < $1) order by id desc limit 50)
  select jsonb_build_object('items', coalesce(jsonb_agg(jsonb_build_object('id', id, 'type', type, 'ref', ref, 'title', title, 'at', app.ms(created_at), 'read', read_at is not null) order by id desc), '[]'), 'unread', (select count(*) from public.notifications where user_id = u and read_at is null), 'next', case when count(*) = 50 then min(id) end) from p); end $$;
create function public.read_notifications(upto bigint) returns void language plpgsql security definer set search_path = '' as $$
declare u uuid := app.caller();
begin update public.notifications set read_at = now() where user_id = u and id <= $1 and read_at is null; end $$;

-- Photos envoyées puis abandonnées depuis plus d'une heure : le téléphone de leur auteur les efface.
create function app.orphans(u uuid) returns table (bucket text, name text, bytes bigint) language sql stable security definer set search_path = '' as $$
  select s.bucket_id, s.name, coalesce((s.metadata ->> 'size')::bigint, 0) from storage.objects s, lateral (select regexp_replace(s.name, '/[^/]+$', '') as path) x
  where s.bucket_id in ('photos', 'chat') and (u is null or s.owner_id = u::text) and s.created_at < now() - interval '1 hour'
    and not exists (select 1 from public.listing_media m where s.bucket_id = 'photos' and m.path = x.path) and not exists (select 1 from public.messages m where s.bucket_id = 'chat' and m.media_path = x.path) and not exists (select 1 from public.advertisements a where s.bucket_id = 'photos' and a.media_path = x.path) $$;
create function public.my_orphans() returns jsonb language plpgsql stable security definer set search_path = '' as $$
declare u uuid := app.caller();
begin return (select coalesce(jsonb_agg(jsonb_build_object('bucket', bucket, 'name', name)), '[]') from (select * from app.orphans(u) limit 200) o); end $$;

-- --------------------------------------------------------------------------- Qui peut appeler quoi
revoke execute on all functions in schema public from public, anon, authenticated;
grant execute on function public.catalog(), public.info(), public.public_user(uuid), public.user_reviews(uuid), public.get_listing(uuid), public.search_listings(jsonb), public.current_ads(text, text), public.ad_click(uuid) to anon, authenticated;
grant execute on function public.me(), public.save_me(jsonb), public.export_me(), public.delete_me(), public.my_files(), public.my_orphans(), public.publish_listing(jsonb), public.delete_listing(uuid), public.pause_listing(uuid, boolean), public.my_listings(), public.my_stats(), public.listing_contact(uuid), public.my_favorites(), public.report(jsonb),
  public.make_offer(jsonb), public.answer_offer(jsonb), public.my_offers(), public.place_order(jsonb), public.act_order(jsonb), public.my_orders(), public.review_order(jsonb), public.my_conversations(), public.open_conversation(jsonb), public.send_message(jsonb), public.conversation_messages(uuid, bigint), public.read_conversation(uuid, bigint),
  public.events(bigint), public.my_notifications(bigint), public.read_notifications(bigint) to authenticated;
revoke execute on all functions in schema app from public, anon, authenticated;
grant execute on function app.active(), app.can(text), app.is_member(uuid), app.can_see_listing(uuid) to anon, authenticated;
grant execute on function app.can_upload(text), app.can_see_chat_photo(text) to authenticated;
