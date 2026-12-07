-- The server becomes its own sign-in issuer. Every user gets a new id (`sub`), so the rows keyed by
-- the old ids can never be reached again: the owner chose to drop them. Devices keep their local
-- data and push it again after the next sign-in. Published repertoires go too, because their
-- author_id holds an old id and no author could update or remove them any more. Shared positions
-- and move edges stay.
DELETE FROM user_edge_repertoire_tag;
DELETE FROM user_repertoire;
DELETE FROM user_setting;
DELETE FROM user_edge;
DELETE FROM user_node;
DELETE FROM sync_device;
DELETE FROM sync_gc_floor;
DELETE FROM sync_erase_cutoff;
DELETE FROM repertoire_install_count;
DELETE FROM repertoire_edge;
DELETE FROM repertoire_version;

-- One row per MemorChess account. Its id is the `sub` of every token the issuer signs.
CREATE TABLE app_user (
  id uuid PRIMARY KEY,
  created_at timestamptz NOT NULL
);

-- One row per upstream login (Lichess, Google, GitHub). Logins with the same verified email share
-- a user. Emails are stored lowercase.
CREATE TABLE user_identity (
  provider text NOT NULL,
  upstream_id text NOT NULL,
  user_id uuid NOT NULL REFERENCES app_user(id),
  email text,
  email_verified boolean NOT NULL,
  display_name text,
  created_at timestamptz NOT NULL,
  PRIMARY KEY (provider, upstream_id)
);

CREATE INDEX user_identity_verified_email ON user_identity (email) WHERE email_verified;

-- A sign-in between the client's authorize request and the upstream callback. login_hash is the
-- SHA-256 of the login id, which is also the upstream `state`.
CREATE TABLE oauth_pending_login (
  login_hash bytea PRIMARY KEY,
  client_id text NOT NULL,
  redirect_uri text NOT NULL,
  code_challenge text NOT NULL,
  client_state text NOT NULL,
  provider text,
  upstream_verifier text,
  created_at timestamptz NOT NULL
);

-- A single-use authorization code, stored as its SHA-256.
CREATE TABLE oauth_authorization_code (
  code_hash bytea PRIMARY KEY,
  client_id text NOT NULL,
  redirect_uri text NOT NULL,
  code_challenge text NOT NULL,
  user_id uuid NOT NULL REFERENCES app_user(id),
  provider text NOT NULL,
  -- An upstream access token handed to the app once, with the tokens. Deleted with the code.
  shared_upstream_token text,
  created_at timestamptz NOT NULL
);

-- A refresh token, stored as its SHA-256. Each refresh adds a row to the token's family. Reuse of a
-- rotated token after the grace window revokes the whole family.
CREATE TABLE oauth_refresh_token (
  token_hash bytea PRIMARY KEY,
  family_id uuid NOT NULL,
  user_id uuid NOT NULL REFERENCES app_user(id),
  client_id text NOT NULL,
  provider text NOT NULL,
  family_created_at timestamptz NOT NULL,
  last_used_at timestamptz NOT NULL,
  rotated_at timestamptz,
  revoked_at timestamptz
);

CREATE INDEX oauth_refresh_token_family ON oauth_refresh_token (family_id);
