-- 1.2.0. Les données de la 1.1.0 sont gardées : les offres passent du JSON à leur propre table, rien n'est effacé.

-- Lieux : remplis au démarrage depuis la liste partagée avec l'application (INS, OpenStreetMap ODbL).
CREATE TABLE governorates (id text PRIMARY KEY, name_fr text NOT NULL, name_ar text NOT NULL, name_en text NOT NULL, lat double precision NOT NULL, lon double precision NOT NULL);
CREATE TABLE delegations (id text PRIMARY KEY, governorate_id text NOT NULL REFERENCES governorates, name_fr text NOT NULL, name_ar text NOT NULL, lat double precision NOT NULL, lon double precision NOT NULL);
CREATE INDEX ON delegations (governorate_id);

-- Catalogue modifiable. Une rubrique se masque mais ne s'efface pas : ses annonces restent lisibles.
CREATE TABLE categories (id text PRIMARY KEY CHECK (id ~ '^[a-z0-9_]{2,30}$'), icon text NOT NULL, name_fr text NOT NULL, name_ar text NOT NULL, name_en text NOT NULL, attributes jsonb NOT NULL DEFAULT '[]',
  photo_guide text NOT NULL DEFAULT 'default', position int NOT NULL, hidden boolean NOT NULL DEFAULT false, updated_at bigint NOT NULL);
CREATE TABLE subcategories (category_id text NOT NULL REFERENCES categories, id text NOT NULL CHECK (id ~ '^[a-z0-9_]{2,30}$'), name_fr text NOT NULL, name_ar text NOT NULL, name_en text NOT NULL,
  attributes jsonb NOT NULL DEFAULT '[]', photo_guide text, position int NOT NULL, hidden boolean NOT NULL DEFAULT false, updated_at bigint NOT NULL, PRIMARY KEY (category_id, id));

-- Rôles et permissions.
CREATE TABLE roles (id text PRIMARY KEY, rank int NOT NULL UNIQUE);
INSERT INTO roles VALUES ('USER', 0), ('SUPPORT', 1), ('MODERATOR', 2), ('ADMIN', 3), ('SUPERADMIN', 4);
CREATE TABLE permissions (id text PRIMARY KEY, min_rank int NOT NULL);
INSERT INTO permissions VALUES ('STATS', 1), ('LISTINGS_READ', 1), ('USERS_READ', 1), ('REPORTS', 1), ('ORDERS_READ', 1), ('LISTINGS_MODERATE', 2), ('USERS_BLOCK', 2),
  ('LISTINGS_PROMOTE', 3), ('USERS_VERIFY', 3), ('ORDERS_SETTLE', 3), ('AUDIT', 3), ('EXPORT', 3), ('CATEGORIES', 3), ('ADS', 3), ('SETTINGS', 3), ('ROLES', 4);
CREATE TABLE role_permissions (role_id text NOT NULL REFERENCES roles, permission_id text NOT NULL REFERENCES permissions, PRIMARY KEY (role_id, permission_id));
INSERT INTO role_permissions SELECT r.id, p.id FROM roles r JOIN permissions p ON r.rank >= p.min_rank;
ALTER TABLE permissions DROP COLUMN min_rank;
ALTER TABLE users ADD CONSTRAINT users_role FOREIGN KEY (role) REFERENCES roles;

-- Mot de passe facultatif, gardé seulement sous forme d'empreinte Argon2id. Les comptes existants ont tous été vérifiés par SMS.
ALTER TABLE users ADD COLUMN password_hash text, ADD COLUMN phone_verified boolean NOT NULL DEFAULT true;

ALTER TABLE listings ADD COLUMN delegation text REFERENCES delegations, ADD COLUMN min_quantity int NOT NULL DEFAULT 1 CHECK (min_quantity > 0), ADD COLUMN expires_at bigint NOT NULL DEFAULT 0, ADD COLUMN expired boolean NOT NULL DEFAULT false;
UPDATE listings SET expires_at = (extract(epoch FROM now()) * 1000)::bigint + 60 * 86400000::bigint;
-- NOT VALID : les anciennes lignes sont acceptées telles quelles, toute nouvelle écriture est contrôlée.
ALTER TABLE listings ADD CONSTRAINT listings_category FOREIGN KEY (category) REFERENCES categories NOT VALID;
ALTER TABLE listings ADD CONSTRAINT listings_governorate FOREIGN KEY (governorate) REFERENCES governorates NOT VALID;
DROP INDEX listings_public;
CREATE INDEX listings_public ON listings (created_at DESC) WHERE removed_at IS NULL AND NOT paused AND NOT expired AND moderation = 'APPROVED';
CREATE INDEX ON listings (governorate, delegation);
CREATE INDEX listings_expiry ON listings (expires_at) WHERE removed_at IS NULL AND NOT expired;

-- Mouvements de stock : chaque changement garde sa raison.
CREATE TABLE inventory_movements (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), listing_id uuid NOT NULL REFERENCES listings ON DELETE CASCADE, delta int NOT NULL, quantity_after int, reason text NOT NULL, order_id uuid REFERENCES orders, actor_id uuid REFERENCES users, created_at bigint NOT NULL);
CREATE INDEX ON inventory_movements (listing_id, created_at);

-- Offres : la contrainte d'unicité empêche deux offres au même rang, même si deux requêtes arrivent ensemble.
CREATE TABLE offers (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), negotiation_id uuid NOT NULL REFERENCES negotiations ON DELETE CASCADE, position int NOT NULL, by_party text NOT NULL CHECK (by_party IN ('BUYER', 'SELLER')),
  quantity int NOT NULL CHECK (quantity > 0), unit bigint NOT NULL CHECK (unit > 0), conditions text NOT NULL, created_at bigint NOT NULL, UNIQUE (negotiation_id, position));
INSERT INTO offers (negotiation_id, position, by_party, quantity, unit, conditions, created_at)
  SELECT n.id, o.ord, o.j->>'by', (o.j->>'quantity')::int, (o.j->>'unitMillimes')::bigint, coalesce(o.j->>'conditions', ''), (o.j->>'at')::bigint FROM negotiations n, jsonb_array_elements(n.offers) WITH ORDINALITY AS o(j, ord);
ALTER TABLE negotiations DROP COLUMN offers;
CREATE TABLE offer_history (id bigserial PRIMARY KEY, negotiation_id uuid NOT NULL REFERENCES negotiations ON DELETE CASCADE, actor_id uuid REFERENCES users, action text NOT NULL, from_status text, to_status text NOT NULL, offers int NOT NULL, created_at bigint NOT NULL);
CREATE INDEX ON offer_history (negotiation_id);

CREATE TABLE favorites (user_id uuid NOT NULL REFERENCES users ON DELETE CASCADE, listing_id uuid NOT NULL REFERENCES listings ON DELETE CASCADE, price_when_added bigint, created_at bigint NOT NULL, PRIMARY KEY (user_id, listing_id));
CREATE INDEX ON favorites (listing_id);

CREATE TABLE advertisements (id uuid PRIMARY KEY, title text NOT NULL, body text NOT NULL, url text NOT NULL, media_id uuid REFERENCES media, category text REFERENCES categories, governorate text REFERENCES governorates,
  starts_at bigint NOT NULL, ends_at bigint NOT NULL, active boolean NOT NULL DEFAULT true, created_by uuid NOT NULL REFERENCES users, created_at bigint NOT NULL, updated_at bigint NOT NULL, CHECK (ends_at > starts_at));
CREATE INDEX ON advertisements (ends_at) WHERE active;
CREATE TABLE advertisement_hits (advertisement_id uuid NOT NULL REFERENCES advertisements ON DELETE CASCADE, kind text NOT NULL, viewer text NOT NULL, day int NOT NULL, PRIMARY KEY (advertisement_id, kind, viewer, day));

ALTER TABLE events RENAME TO notifications;
ALTER TABLE notifications ADD COLUMN read_at bigint;
ALTER TABLE event_counters RENAME TO notification_counters;
ALTER TABLE audit_log RENAME TO audit_logs;

CREATE TABLE settings (key text PRIMARY KEY, value text NOT NULL, updated_by uuid REFERENCES users, updated_at bigint NOT NULL);
