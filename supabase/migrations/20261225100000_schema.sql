-- TUNISOUM 2027 : structure de la base.
-- `public` est le seul schéma visible par l'API. `app` contient les outils internes et reste inaccessible de l'extérieur.
create schema if not exists app;
revoke all on schema app from public;
create extension if not exists pg_trgm with schema extensions;
create extension if not exists pgcrypto with schema extensions;

-- Rien n'est ouvert par défaut : chaque droit est donné explicitement dans la migration suivante.
alter default privileges in schema public revoke all on tables from anon, authenticated;
alter default privileges in schema public revoke all on sequences from anon, authenticated;
alter default privileges in schema public revoke execute on functions from public, anon, authenticated;
alter default privileges revoke execute on functions from public;

-- --------------------------------------------------------------------------- Personnes
create table public.profiles (
  id uuid primary key references auth.users on delete cascade,
  name text not null default '' check (length(name) <= 80), shop text not null default '' check (length(shop) <= 80), about text not null default '' check (length(about) <= 600),
  governorate text not null default '', city text not null default '' check (length(city) <= 60), hours text not null default '' check (length(hours) <= 100),
  type text not null default 'INDIVIDUAL' check (type in ('INDIVIDUAL', 'PROFESSIONAL', 'COMPANY')),
  verified boolean not null default false, suspended boolean not null default false, suspended_reason text not null default '',
  created_at timestamptz not null default now(), updated_at timestamptz not null default now());

-- Séparé du profil : un numéro ne peut pas partir par erreur avec un profil public.
create table public.profile_contacts (
  user_id uuid primary key references public.profiles on delete cascade,
  phone text not null default '' check (phone = '' or phone ~ '^\+[1-9][0-9]{7,14}$'), whatsapp text not null default '' check (whatsapp = '' or whatsapp ~ '^\+[1-9][0-9]{7,14}$'),
  updated_at timestamptz not null default now());

create table public.admin_roles (
  user_id uuid primary key references public.profiles on delete cascade, role text not null check (role in ('SUPPORT', 'MODERATOR', 'ADMIN', 'SUPERADMIN')),
  granted_by uuid references public.profiles on delete set null, created_at timestamptz not null default now());
create table public.role_permissions (role text not null check (role in ('SUPPORT', 'MODERATOR', 'ADMIN')), permission text not null, primary key (role, permission));

create table public.blocks (
  user_id uuid not null default auth.uid() references public.profiles on delete cascade, blocked_id uuid not null references public.profiles on delete cascade,
  created_at timestamptz not null default now(), primary key (user_id, blocked_id), check (user_id <> blocked_id));
create index on public.blocks (blocked_id);

-- --------------------------------------------------------------------------- Références
create table public.governorates (id text primary key, name_fr text not null, name_ar text not null, name_en text not null, lat double precision not null, lon double precision not null);
create table public.delegations (id text primary key, governorate_id text not null references public.governorates, name_fr text not null, name_ar text not null, lat double precision not null, lon double precision not null);
create index on public.delegations (governorate_id);
create table public.categories (
  id text primary key check (id ~ '^[a-z0-9_]{2,30}$'), icon text not null, name_fr text not null, name_ar text not null, name_en text not null, attributes text[] not null default '{}',
  photo_guide text not null default 'default', position int not null, hidden boolean not null default false, updated_at timestamptz not null default now());
create table public.subcategories (
  category_id text not null references public.categories, id text not null check (id ~ '^[a-z0-9_]{2,30}$'), name_fr text not null, name_ar text not null, name_en text not null, attributes text[] not null default '{}',
  photo_guide text, position int not null, hidden boolean not null default false, updated_at timestamptz not null default now(), primary key (category_id, id));
-- Caractéristiques et conseils photo du catalogue, en un seul document.
create table app.catalog_extras (only_row boolean primary key default true check (only_row), attributes jsonb not null, photo_guides jsonb not null);

-- --------------------------------------------------------------------------- Annonces. Montants en millimes entiers (1 DT = 1000), jamais en virgule flottante.
create table public.listings (
  id uuid primary key, owner_id uuid not null references public.profiles on delete cascade, version bigint not null check (version > 0),
  kind text not null check (kind in ('SELL', 'WANTED', 'SERVICE', 'CONSULTATION', 'TRANSPORT_OFFER', 'TRANSPORT_REQUEST')),
  title text not null check (length(title) <= 120), description text not null default '' check (length(description) <= 3000),
  category_id text not null references public.categories, subcategory_id text, brand text not null default '', model text not null default '', reference text not null default '',
  condition text check (condition in ('NEW', 'VERY_GOOD', 'GOOD', 'REFURBISHED', 'TO_REPAIR', 'FOR_PARTS')),
  price_mode text not null check (price_mode in ('FIXED', 'NEGOTIABLE', 'QUOTE', 'FREE')), sale_mode text not null check (sale_mode in ('RETAIL', 'WHOLESALE', 'BOTH')),
  price bigint check (price > 0), old_price bigint check (old_price > 0), unit text not null check (unit in ('PIECE', 'KG', 'LITRE', 'METRE', 'CARTON', 'PALLET', 'HOUR', 'JOB')),
  quantity int check (quantity >= 0), min_quantity int not null default 1 check (min_quantity > 0),
  governorate_id text not null references public.governorates, delegation_id text references public.delegations, city text not null default '',
  delivery boolean not null default false, warranty text not null default '', defects text not null default '' check (length(defects) <= 500), attributes jsonb not null default '{}',
  seller_name text not null, search_title text not null, search_text text not null,
  paused boolean not null default false, expired boolean not null default false, expires_at timestamptz not null, removed_at timestamptz,
  moderation text not null check (moderation in ('APPROVED', 'PENDING', 'REJECTED')), moderation_note text not null default '', promoted_until timestamptz not null default '-infinity',
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(),
  foreign key (category_id, subcategory_id) references public.subcategories (category_id, id),
  check ((price is not null) = (price_mode in ('FIXED', 'NEGOTIABLE'))));
create index listings_public on public.listings (created_at desc) where removed_at is null and not paused and not expired and moderation = 'APPROVED';
create index on public.listings (owner_id);
create index on public.listings (category_id, subcategory_id);
create index on public.listings (governorate_id, delegation_id);
create index listings_moderation on public.listings (updated_at desc) where moderation <> 'APPROVED' and removed_at is null;
create index listings_expiry on public.listings (expires_at) where removed_at is null and not expired;
create index listings_search on public.listings using gin (search_text extensions.gin_trgm_ops);

-- Le numéro propre à une annonce, et l'accord de la personne pour le montrer.
create table public.listing_contacts (
  listing_id uuid primary key references public.listings on delete cascade, phone text not null default '', whatsapp text not null default '', consent boolean not null default false);
-- Prix dégressifs : à partir de `min_quantity`, chaque unité coûte `unit_price`.
create table public.listing_prices (listing_id uuid not null references public.listings on delete cascade, min_quantity int not null check (min_quantity > 1), unit_price bigint not null check (unit_price > 0), primary key (listing_id, min_quantity));
-- `path` : dossier de la photo dans le stockage, « personne/photo ».
create table public.listing_media (listing_id uuid not null references public.listings on delete cascade, position int not null, path text not null, primary key (listing_id, position), unique (listing_id, path));
create index on public.listing_media (path);
create table public.stock_movements (
  id bigint generated always as identity primary key, listing_id uuid not null references public.listings on delete cascade, delta int not null, quantity_after int, reason text not null,
  actor_id uuid references public.profiles on delete set null, created_at timestamptz not null default now());
create index on public.stock_movements (listing_id);
create table public.favorites (
  user_id uuid not null default auth.uid() references public.profiles on delete cascade, listing_id uuid not null references public.listings on delete cascade,
  price_when_added bigint, created_at timestamptz not null default now(), primary key (user_id, listing_id));
create index on public.favorites (listing_id);

-- --------------------------------------------------------------------------- Négociation
create table public.offers (
  id uuid primary key, listing_id uuid references public.listings on delete set null, listing_title text not null,
  buyer_id uuid references public.profiles on delete set null, seller_id uuid references public.profiles on delete set null,
  initial_unit bigint, status text not null check (status in ('PENDING', 'COUNTERED', 'ACCEPTED', 'REFUSED', 'EXPIRED', 'CANCELLED')),
  -- Copie de la dernière proposition, pour lire et contrôler sans relire l'historique.
  quantity int not null check (quantity between 1 and 1000000), unit_price bigint not null check (unit_price between 1 and 1000000000000), last_by text not null check (last_by in ('BUYER', 'SELLER')), rounds int not null default 1 check (rounds between 1 and 60),
  expires_at timestamptz not null, created_at timestamptz not null default now(), updated_at timestamptz not null default now(), check (buyer_id <> seller_id));
create index on public.offers (buyer_id, updated_at desc);
create index on public.offers (seller_id, updated_at desc);
create index on public.offers (listing_id);
-- Une seule négociation ouverte par acheteur et par annonce, même si deux demandes arrivent ensemble.
create unique index offers_one_open on public.offers (listing_id, buyer_id) where status in ('PENDING', 'COUNTERED');
-- Chaque geste reste écrit : propositions (`round` rempli) et réponses (`round` vide).
create table public.offer_history (
  id bigint generated always as identity primary key, offer_id uuid not null references public.offers on delete cascade, action text not null check (action in ('OFFER', 'COUNTER', 'ACCEPT', 'REFUSE', 'CANCEL', 'EXPIRE')),
  by_party text check (by_party in ('BUYER', 'SELLER')), round int, quantity int, unit_price bigint, conditions text not null default '' check (length(conditions) <= 500), created_at timestamptz not null default now(), unique (offer_id, round));

create table public.orders (
  id uuid primary key default gen_random_uuid(), offer_id uuid not null unique references public.offers, listing_id uuid references public.listings on delete set null, listing_title text not null,
  buyer_id uuid references public.profiles on delete set null, seller_id uuid references public.profiles on delete set null, quantity int not null check (quantity > 0), unit_price bigint not null check (unit_price > 0),
  status text not null check (status in ('PLACED', 'CONFIRMED', 'SHIPPED', 'RECEIVED', 'CANCELLED', 'DISPUTED')), delivery boolean not null, address text not null default '', note text not null default '',
  events jsonb not null default '[]', created_at timestamptz not null default now(), updated_at timestamptz not null default now());
create index on public.orders (buyer_id); create index on public.orders (seller_id);
create table public.reviews (
  order_id uuid not null references public.orders on delete cascade, author_id uuid not null references public.profiles on delete cascade, target_id uuid not null references public.profiles on delete cascade,
  rating int not null check (rating between 1 and 5), comment text not null default '' check (length(comment) <= 600), hidden boolean not null default false, created_at timestamptz not null default now(), primary key (order_id, author_id));
create index on public.reviews (target_id);

-- --------------------------------------------------------------------------- Messagerie
create table public.conversations (
  id uuid primary key default gen_random_uuid(), listing_id uuid references public.listings on delete set null, listing_title text not null, buyer_id uuid not null references public.profiles on delete cascade, seller_id uuid not null references public.profiles on delete cascade,
  last_seq bigint not null default 0, last_text text not null default '', last_at timestamptz not null default now(), created_at timestamptz not null default now(), unique (listing_id, buyer_id), check (buyer_id <> seller_id));
create index on public.conversations (seller_id); create index on public.conversations (buyer_id);
create table public.conversation_members (
  conversation_id uuid not null references public.conversations on delete cascade, user_id uuid not null references public.profiles on delete cascade, party text not null check (party in ('BUYER', 'SELLER')),
  read_seq bigint not null default 0, primary key (conversation_id, user_id));
create index on public.conversation_members (user_id);
create table public.messages (
  id uuid primary key, conversation_id uuid not null references public.conversations on delete cascade, seq bigint not null, sender_id uuid not null references public.profiles on delete cascade,
  body text not null check (length(body) <= 2000), media_path text, created_at timestamptz not null default now(), unique (conversation_id, seq), check (body <> '' or media_path is not null));
create index on public.messages (media_path) where media_path is not null;
create index on public.messages (sender_id);

-- --------------------------------------------------------------------------- Notifications, signalements, publicités, administration
-- Numérotées par personne : le compteur est verrouillé jusqu'à la validation, donc un appareil ne peut sauter aucun numéro.
create table public.notifications (
  user_id uuid not null references public.profiles on delete cascade, id bigint not null, type text not null check (type in ('MESSAGE', 'NEGOTIATION', 'ORDER', 'LISTING', 'ACCOUNT')), ref text not null, title text not null,
  read_at timestamptz, created_at timestamptz not null default now(), primary key (user_id, id));
create table app.notification_counters (user_id uuid primary key references public.profiles on delete cascade, last bigint not null);
create table public.reports (
  id uuid primary key default gen_random_uuid(), reporter_id uuid not null default auth.uid() references public.profiles on delete cascade, target text not null check (target in ('LISTING', 'USER')), target_id uuid not null,
  reason text not null check (reason in ('SCAM', 'FORBIDDEN', 'COUNTERFEIT', 'WRONG_PRICE', 'OFFENSIVE', 'OTHER')), details text not null default '' check (length(details) <= 1000), status text not null default 'OPEN' check (status in ('OPEN', 'CLOSED')),
  resolution text not null default '', created_at timestamptz not null default now(), handled_at timestamptz, unique (reporter_id, target, target_id));
create index on public.reports (target, target_id);
create table public.advertisements (
  id uuid primary key default gen_random_uuid(), title text not null check (length(title) between 1 and 80), body text not null default '' check (length(body) <= 200), url text not null default '' check (url = '' or (url ~ '^https://[^/\s]+' and length(url) <= 300)),
  media_path text, category_id text references public.categories, governorate_id text references public.governorates, starts_at timestamptz not null, ends_at timestamptz not null, active boolean not null default true, views int not null default 0, clicks int not null default 0,
  created_by uuid references public.profiles on delete set null, created_at timestamptz not null default now(), updated_at timestamptz not null default now(), check (ends_at > starts_at));
create table public.audit_logs (
  id bigint generated always as identity primary key, actor_id uuid references public.profiles on delete set null, actor text not null default '', action text not null, target text not null, details text not null default '', created_at timestamptz not null default now());

-- Reçu de chaque envoi d'un téléphone : le même envoi, répété après une coupure, n'est exécuté qu'une fois.
create table public.sync_queue_metadata (
  user_id uuid not null references public.profiles on delete cascade, op_key text not null check (length(op_key) <= 120), kind text not null, entity_id uuid not null, created_at timestamptz not null default now(), primary key (user_id, op_key));
create index on public.sync_queue_metadata (created_at);

-- --------------------------------------------------------------------------- Interne
create table app.settings (key text primary key, value text not null, updated_by uuid, updated_at timestamptz not null default now());
insert into app.settings (key, value) values
  ('listing_days', '60'), ('moderate_all', '0'), ('max_listings', '50'), ('announcement', ''), ('catalog_version', '0'),
  ('max_photos', '6'), ('photo_side', '1280'), ('photo_quality', '78'), ('photo_max_kb', '600'), ('video_enabled', '0'),
  -- Quotas de l'offre Supabase Free (page des tarifs lue le 25/12/2026). À changer ici si l'offre change.
  ('quota_database_mb', '500'), ('quota_storage_mb', '1024'), ('quota_mau', '50000');
-- Sel des empreintes de visiteurs, tiré au hasard dans chaque base.
create table app.salt (only_row boolean primary key default true check (only_row), value text not null default encode(extensions.gen_random_bytes(32), 'hex'));
insert into app.salt default values;
-- Non journalisées : les perdre après une panne ne coûte rien, et elles n'usent pas le disque.
create unlogged table app.rate_limits (key text not null, slot bigint not null, hits int not null, expires_at timestamptz not null, primary key (key, slot));
create table app.listing_hits (listing_id uuid not null references public.listings on delete cascade, kind text not null, viewer text not null, day date not null default current_date, primary key (listing_id, kind, viewer, day));
create table app.ad_hits (ad_id uuid not null references public.advertisements on delete cascade, kind text not null, viewer text not null, day date not null default current_date, primary key (ad_id, kind, viewer, day));
create table app.usage_history (day date primary key default current_date, database_bytes bigint not null, storage_bytes bigint not null, files int not null, mau int not null);
create table app.quota_alerts (metric text not null, level int not null, month date not null, created_at timestamptz not null default now(), primary key (metric, level, month));
