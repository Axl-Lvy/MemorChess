-- The personal key of an account's external coach, stored as its SHA-256. An account has at most
-- one: creating a key replaces the previous one.
CREATE TABLE coach_key (
  user_id text PRIMARY KEY,
  key_hash bytea NOT NULL UNIQUE,
  created_at timestamptz NOT NULL
);
