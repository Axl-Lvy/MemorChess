-- Account linking: a signed-in user attaches another upstream login to their account, and an
-- account that already owns that login is merged into theirs.

-- The account this one was merged into. A merged account keeps its row so that its old tokens can
-- be refused, and owns no login, no synced row and no refresh token.
ALTER TABLE app_user ADD COLUMN merged_into uuid REFERENCES app_user(id);

-- The account a sign-in links to, when the authorize request carried a link ticket.
ALTER TABLE oauth_pending_login ADD COLUMN link_user_id uuid REFERENCES app_user(id);

-- A single-use link ticket, stored as its SHA-256. The app gets one with its access token and
-- passes it to the authorize request.
CREATE TABLE oauth_link_ticket (
  ticket_hash bytea PRIMARY KEY,
  user_id uuid NOT NULL REFERENCES app_user(id),
  created_at timestamptz NOT NULL
);

-- What a link will do once the app redeems its code: attach the upstream login to target_user_id
-- and, when source_user_id is set, merge that account first. confirm_hash is the SHA-256 of the
-- secret the confirm page posts back. A link with a source needs confirmed before it completes.
CREATE TABLE oauth_pending_link (
  id uuid PRIMARY KEY,
  confirm_hash bytea NOT NULL UNIQUE,
  client_id text NOT NULL,
  redirect_uri text NOT NULL,
  code_challenge text NOT NULL,
  client_state text NOT NULL,
  target_user_id uuid NOT NULL REFERENCES app_user(id),
  source_user_id uuid REFERENCES app_user(id),
  provider text NOT NULL,
  upstream_id text NOT NULL,
  email text,
  email_verified boolean NOT NULL,
  display_name text,
  shared_upstream_token text,
  confirmed boolean NOT NULL,
  created_at timestamptz NOT NULL
);

-- The link an authorization code completes when it is redeemed.
ALTER TABLE oauth_authorization_code
  ADD COLUMN pending_link_id uuid REFERENCES oauth_pending_link(id) ON DELETE CASCADE;
