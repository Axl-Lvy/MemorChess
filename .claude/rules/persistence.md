---
paths:
  - "composeApp/src/*/kotlin/proj/memorchess/axl/core/data/**"
  - "server/src/main/kotlin/proj/memorchess/axl/server/{db,sync,repertoire}/**"
---

# Persistence

Room entities, the server's JDBC rows, and IndexedDB `external interface : JsAny` fields stay primitive; convert to domain types in the mappers, as `MoveEntity` does for `PositionKey`. SQL never hard-codes an enum's name as a string literal.

A schema change updates `docs/database.md` in the same PR.
