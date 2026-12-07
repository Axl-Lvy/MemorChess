---
paths:
  - "server/**"
---

# Server

`server` is configured only from the environment, validated at boot: `SYNC_DB_URL`, `SYNC_DB_USER`, `SYNC_DB_PASSWORD`, `SYNC_JWT_ISSUER`, `SYNC_JWT_AUDIENCE`, `SYNC_SIGNING_KEY_FILE`, optional `SYNC_SIGNING_KEY_PREVIOUS_FILE` and `SYNC_PORT`. No vendor is named in code.
