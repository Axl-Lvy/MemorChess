---
paths:
  - "server/**"
---

# Server

`server` is configured only from the environment, validated at boot: `SYNC_DB_URL`, `SYNC_DB_USER`, `SYNC_DB_PASSWORD`, `SYNC_JWT_ISSUER`, `SYNC_JWT_AUDIENCE`, `SYNC_JWKS_URL`, optional `SYNC_PORT`. No vendor is named in code.
