@file:OptIn(ExperimentalWasmJsInterop::class)

package proj.memorchess.axl.core.data

import com.juul.indexeddb.Database
import com.juul.indexeddb.KeyPath
import com.juul.indexeddb.VersionChangeTransaction
import com.juul.indexeddb.openDatabase
import kotlin.js.ExperimentalWasmJsInterop
import kotlinx.coroutines.CompletableDeferred

/**
 * Process-wide IndexedDB singleton holding the `nodes`, `moves` and `explorerCache` stores. Obtain
 * it with [getIndexedDb]. A schema change bumps [DB_VERSION], which drops and rebuilds every store.
 */
internal object IndexedDbInstance {

  private val deferred = CompletableDeferred<Database>()
  private var initialized = false

  suspend fun get(): Database {
    if (!initialized) {
      initialized = true
      val database = openDatabase(DB_NAME, DB_VERSION) { db, _, _ -> recreate(db) }
      deferred.complete(database)
    }
    return deferred.await()
  }

  /**
   * Drops every store and rebuilds it from the current schema, discarding existing rows. The
   * deletes are guarded because a fresh install has no prior stores.
   */
  private fun VersionChangeTransaction.recreate(database: Database) {
    listOf(
        NODES_STORE,
        MOVES_STORE,
        EXPLORER_CACHE_STORE,
        // The single outbox store that the pending stores replaced; older installs still have it.
        "outbox",
        *PENDING_STORES,
        DAILY_ACTIVITY_STORE,
        REPERTOIRES_STORE,
        TAGS_STORE,
        MANUAL_HOLDS_STORE,
        NODE_REPERTOIRE_TRAINABLE_STORE,
      )
      .forEach { store -> runCatching { database.deleteObjectStore(store) } }

    val nodesStore = database.createObjectStore(NODES_STORE, KeyPath("positionKey"))
    nodesStore.createIndex("isDeleted", KeyPath("isDeleted"), unique = false)
    nodesStore.createIndex("updatedAt", KeyPath("updatedAt"), unique = false)
    nodesStore.createIndex("dueDate", KeyPath("dueDate"), unique = false)
    nodesStore.createIndex("firstReview", KeyPath("firstReview"), unique = false)
    nodesStore.createIndex("lastReview", KeyPath("lastReview"), unique = false)
    nodesStore.createIndex(
      "good_phase_due",
      KeyPath("hasGoodOutgoing", "phase", "dueDate"),
      unique = false,
    )
    nodesStore.createIndex(
      "good_phase_due_depth_created",
      KeyPath("hasGoodOutgoing", "phase", "dueDate", "depth", "createdAt"),
      unique = false,
    )

    val movesStore = database.createObjectStore(MOVES_STORE, KeyPath("origin", "destination"))
    movesStore.createIndex("origin", KeyPath("origin"), unique = false)
    movesStore.createIndex("destination", KeyPath("destination"), unique = false)
    movesStore.createIndex("isDeleted", KeyPath("isDeleted"), unique = false)
    movesStore.createIndex("updatedAt", KeyPath("updatedAt"), unique = false)

    database.createObjectStore(EXPLORER_CACHE_STORE, KeyPath("key"))

    database.createObjectStore(PENDING_NODES_STORE, KeyPath("positionKey"))
    database.createObjectStore(PENDING_MOVES_STORE, KeyPath("origin", "destination"))
    database.createObjectStore(PENDING_REPERTOIRES_STORE, KeyPath("id"))
    database.createObjectStore(PENDING_TAGS_STORE, KeyPath("origin", "destination", "repertoireId"))
    database.createObjectStore(PENDING_SETTINGS_STORE, KeyPath("settingKey"))

    database.createObjectStore(DAILY_ACTIVITY_STORE, KeyPath("date"))

    val repertoiresStore = database.createObjectStore(REPERTOIRES_STORE, KeyPath("id"))
    repertoiresStore.createIndex("isDeleted", KeyPath("isDeleted"), unique = false)

    val tagsStore =
      database.createObjectStore(TAGS_STORE, KeyPath("origin", "destination", "repertoireId"))
    tagsStore.createIndex("origin_destination", KeyPath("origin", "destination"), unique = false)
    tagsStore.createIndex("origin", KeyPath("origin"), unique = false)
    tagsStore.createIndex("destination", KeyPath("destination"), unique = false)
    tagsStore.createIndex("isDeleted", KeyPath("isDeleted"), unique = false)
    tagsStore.createIndex("repertoireId", KeyPath("repertoireId"), unique = false)

    val holdsStore =
      database.createObjectStore(MANUAL_HOLDS_STORE, KeyPath("origin", "destination"))
    holdsStore.createIndex("origin", KeyPath("origin"), unique = false)
    holdsStore.createIndex("destination", KeyPath("destination"), unique = false)

    val trainableStore =
      database.createObjectStore(
        NODE_REPERTOIRE_TRAINABLE_STORE,
        KeyPath("positionKey", "repertoireId"),
      )
    // A single-field index finds a position's rows without a range scan.
    trainableStore.createIndex("positionKey", KeyPath("positionKey"), unique = false)
    trainableStore.createIndex(
      "repertoireId_lastReview",
      KeyPath("repertoireId", "lastReview"),
      unique = false,
    )
  }
}

internal suspend fun getIndexedDb(): Database = IndexedDbInstance.get()
