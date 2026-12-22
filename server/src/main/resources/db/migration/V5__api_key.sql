-- The personal key of an account for the data API, stored as its SHA-256. An account has at most
-- one: creating a key replaces the previous one.
CREATE TABLE api_key (
  user_id text PRIMARY KEY,
  key_hash bytea NOT NULL UNIQUE,
  created_at timestamptz NOT NULL
);
