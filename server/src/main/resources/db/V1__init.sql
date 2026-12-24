CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE users (
  id uuid PRIMARY KEY, phone text UNIQUE, name text NOT NULL DEFAULT '', shop text NOT NULL DEFAULT '', about text NOT NULL DEFAULT '', whatsapp text NOT NULL DEFAULT '',
  governorate text NOT NULL DEFAULT '', city text NOT NULL DEFAULT '', hours text NOT NULL DEFAULT '', type text NOT NULL DEFAULT 'INDIVIDUAL', role text NOT NULL DEFAULT 'USER',
  verified boolean NOT NULL DEFAULT false, blocked boolean NOT NULL DEFAULT false, created_at bigint NOT NULL, deleted_at bigint);

CREATE TABLE otp_codes (phone text PRIMARY KEY, code_hash text NOT NULL, expires_at bigint NOT NULL, attempts int NOT NULL DEFAULT 0);
CREATE TABLE rate_limits (key text NOT NULL, slot bigint NOT NULL, hits int NOT NULL, expires_at bigint NOT NULL, PRIMARY KEY (key, slot));
CREATE INDEX ON rate_limits (expires_at);

-- Seules les empreintes des jetons sont gardées : une copie de la base ne permet pas de se connecter.
CREATE TABLE sessions (
  id uuid PRIMARY KEY, user_id uuid NOT NULL REFERENCES users ON DELETE CASCADE, access_hash text NOT NULL UNIQUE, refresh_hash text NOT NULL UNIQUE, previous_refresh_hash text,
  rotated_at bigint NOT NULL, expires_at bigint NOT NULL, refresh_expires_at bigint NOT NULL, device text NOT NULL DEFAULT '', created_at bigint NOT NULL);
CREATE INDEX ON sessions (user_id);
CREATE INDEX ON sessions (previous_refresh_hash);

CREATE TABLE media (id uuid PRIMARY KEY, owner_id uuid NOT NULL REFERENCES users, bytes bigint NOT NULL, width int NOT NULL, height int NOT NULL, created_at bigint NOT NULL);
CREATE INDEX ON media (owner_id);

-- Montants en millimes entiers (1 DT = 1000), jamais en virgule flottante.
CREATE TABLE listings (
  id uuid PRIMARY KEY, owner_id uuid NOT NULL REFERENCES users, version bigint NOT NULL, kind text NOT NULL, title text NOT NULL, category text NOT NULL, subcategory text NOT NULL,
  governorate text NOT NULL, condition text, price_mode text NOT NULL, sale_mode text NOT NULL, price bigint CHECK (price > 0), old_price bigint, quantity int CHECK (quantity >= 0),
  delivery boolean NOT NULL, warranty boolean NOT NULL, payload jsonb NOT NULL, search_title text NOT NULL, search_text text NOT NULL,
  paused boolean NOT NULL DEFAULT false, moderation text NOT NULL, moderation_note text NOT NULL DEFAULT '', promoted_until bigint NOT NULL DEFAULT 0,
  created_at bigint NOT NULL, updated_at bigint NOT NULL, removed_at bigint);
CREATE INDEX listings_public ON listings (created_at DESC) WHERE removed_at IS NULL AND NOT paused AND moderation = 'APPROVED';
CREATE INDEX ON listings (category, subcategory);
CREATE INDEX ON listings (owner_id);
CREATE INDEX listings_search ON listings USING gin (search_text gin_trgm_ops);
CREATE TABLE listing_media (listing_id uuid NOT NULL REFERENCES listings ON DELETE CASCADE, media_id uuid NOT NULL REFERENCES media, position int NOT NULL, PRIMARY KEY (listing_id, media_id));
CREATE INDEX ON listing_media (media_id);

-- Une personne compte une fois par jour. La clé est une empreinte, pas une adresse IP.
CREATE TABLE listing_hits (listing_id uuid NOT NULL REFERENCES listings ON DELETE CASCADE, kind text NOT NULL, viewer text NOT NULL, day int NOT NULL, PRIMARY KEY (listing_id, kind, viewer, day));

CREATE TABLE negotiations (
  id uuid PRIMARY KEY, listing_id uuid NOT NULL REFERENCES listings, listing_title text NOT NULL, buyer_id uuid NOT NULL REFERENCES users, seller_id uuid NOT NULL REFERENCES users,
  initial_unit bigint, offers jsonb NOT NULL, status text NOT NULL, expires_at bigint NOT NULL, created_at bigint NOT NULL, updated_at bigint NOT NULL, CHECK (buyer_id <> seller_id));
CREATE INDEX ON negotiations (buyer_id); CREATE INDEX ON negotiations (seller_id);

CREATE TABLE orders (
  id uuid PRIMARY KEY, negotiation_id uuid NOT NULL UNIQUE REFERENCES negotiations, listing_id uuid NOT NULL REFERENCES listings, listing_title text NOT NULL, buyer_id uuid NOT NULL REFERENCES users,
  seller_id uuid NOT NULL REFERENCES users, quantity int NOT NULL CHECK (quantity > 0), unit bigint NOT NULL CHECK (unit > 0), status text NOT NULL, delivery boolean NOT NULL, address text NOT NULL, note text NOT NULL,
  events jsonb NOT NULL, created_at bigint NOT NULL, updated_at bigint NOT NULL);
CREATE INDEX ON orders (buyer_id); CREATE INDEX ON orders (seller_id);
CREATE TABLE reviews (order_id uuid NOT NULL REFERENCES orders, author_id uuid NOT NULL REFERENCES users, target_id uuid NOT NULL REFERENCES users, rating int NOT NULL CHECK (rating BETWEEN 1 AND 5),
  comment text NOT NULL, hidden boolean NOT NULL DEFAULT false, created_at bigint NOT NULL, PRIMARY KEY (order_id, author_id));
CREATE INDEX ON reviews (target_id);

CREATE TABLE conversations (id uuid PRIMARY KEY, listing_id uuid NOT NULL REFERENCES listings, listing_title text NOT NULL, buyer_id uuid NOT NULL REFERENCES users, seller_id uuid NOT NULL REFERENCES users,
  buyer_read bigint NOT NULL DEFAULT 0, seller_read bigint NOT NULL DEFAULT 0, last_seq bigint NOT NULL DEFAULT 0, last_text text NOT NULL DEFAULT '', last_at bigint NOT NULL,
  UNIQUE (listing_id, buyer_id), CHECK (buyer_id <> seller_id));
CREATE INDEX ON conversations (buyer_id); CREATE INDEX ON conversations (seller_id);
CREATE TABLE messages (id uuid PRIMARY KEY, conversation_id uuid NOT NULL REFERENCES conversations ON DELETE CASCADE, seq bigint NOT NULL, sender_id uuid NOT NULL REFERENCES users, body text NOT NULL,
  media_id uuid REFERENCES media, created_at bigint NOT NULL, UNIQUE (conversation_id, seq));

CREATE TABLE events (user_id uuid NOT NULL REFERENCES users ON DELETE CASCADE, id bigint NOT NULL, type text NOT NULL, ref text NOT NULL, title text NOT NULL, created_at bigint NOT NULL, PRIMARY KEY (user_id, id));
CREATE TABLE event_counters (user_id uuid PRIMARY KEY REFERENCES users ON DELETE CASCADE, last bigint NOT NULL);

CREATE TABLE blocks (user_id uuid NOT NULL REFERENCES users ON DELETE CASCADE, blocked_id uuid NOT NULL REFERENCES users ON DELETE CASCADE, created_at bigint NOT NULL, PRIMARY KEY (user_id, blocked_id));
CREATE TABLE reports (id uuid PRIMARY KEY, reporter_id uuid NOT NULL REFERENCES users, target text NOT NULL, target_id uuid NOT NULL, reason text NOT NULL, details text NOT NULL, status text NOT NULL DEFAULT 'OPEN',
  resolution text NOT NULL DEFAULT '', created_at bigint NOT NULL, handled_at bigint, UNIQUE (reporter_id, target, target_id));
CREATE TABLE audit_log (id bigserial PRIMARY KEY, actor_id uuid NOT NULL REFERENCES users, action text NOT NULL, target text NOT NULL, details text NOT NULL, created_at bigint NOT NULL);
