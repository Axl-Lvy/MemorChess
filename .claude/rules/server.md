---
paths:
  - "server/**"
---

# Server

`server` is configured only from the environment, validated at boot: `SYNC_DB_URL`, `SYNC_DB_USER`, `SYNC_DB_PASSWORD`, `SYNC_JWT_ISSUER`, `SYNC_JWT_AUDIENCE`, `SYNC_SIGNING_KEY_FILE`, `SYNC_GOOGLE_CLIENT_ID`, `SYNC_GOOGLE_CLIENT_SECRET`, `SYNC_GITHUB_CLIENT_ID`, `SYNC_GITHUB_CLIENT_SECRET`, optional `SYNC_SIGNING_KEY_PREVIOUS_FILE`, `SYNC_PORT` and `SYNC_STATIC_DIR`. The only vendors named in code are the sign-in upstreams (Lichess, Google, GitHub), in `auth/upstream/` and their variables.
