package proj.memorchess.axl.server.coach

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.test.Test
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.core.coach.CoachKey
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.db.inTransaction
import proj.memorchess.axl.server.sync.SyncStore

class TestCoachKeyStore {

  private var now = COACH_NOW
  private val keys = CoachKeyStore(PostgresTestDb.dataSource(), clock = { now })
  private val sync = SyncStore(PostgresTestDb.dataSource())

  @Test
  fun `a created key is well formed and opens its own account`() = runTest {
    val user = PostgresTestDb.newUserId()
    keys.create(PostgresTestDb.newUserId())

    val created = keys.create(user)

    CoachKey.parseOrNull(created.key.value) shouldBe created.key
    keys.ownerOf(created.key) shouldBe user
    keys.createdAt(user) shouldBe COACH_NOW
  }

  @Test
  fun `a new key replaces the previous one`() = runTest {
    val user = PostgresTestDb.newUserId()
    val first = keys.create(user)
    now = COACH_NOW + 1.days

    val second = keys.create(user)

    second.key shouldNotBe first.key
    keys.ownerOf(first.key) shouldBe null
    keys.ownerOf(second.key) shouldBe user
    keys.createdAt(user) shouldBe COACH_NOW + 1.days
  }

  @Test
  fun `a revoked key opens nothing and leaves other accounts alone`() = runTest {
    val user = PostgresTestDb.newUserId()
    val other = PostgresTestDb.newUserId()
    val revoked = keys.create(user)
    val kept = keys.create(other)

    keys.revoke(user)
    keys.revoke(user)

    keys.ownerOf(revoked.key) shouldBe null
    keys.createdAt(user) shouldBe null
    keys.ownerOf(kept.key) shouldBe other
  }

  @Test
  fun `the key itself is not stored`() = runTest {
    val user = PostgresTestDb.newUserId()
    val created = keys.create(user)

    val stored =
      PostgresTestDb.dataSource().inTransaction(Dispatchers.IO) { connection ->
        connection.prepareStatement("SELECT key_hash FROM coach_key WHERE user_id = ?").use {
          it.setString(1, user.value)
          it.executeQuery().use { rows ->
            rows.next()
            rows.getBytes(1)
          }
        }
      }

    stored.size shouldBe 32
    stored.decodeToString().contains(created.key.value) shouldBe false
  }

  @Test
  fun `deleting an account deletes its key`() = runTest {
    val user = PostgresTestDb.newUserId()
    val created = keys.create(user)

    sync.deleteUser(user)

    keys.ownerOf(created.key) shouldBe null
  }

  @Test
  fun `merging an account deletes its key and keeps the one of the target`() = runTest {
    val source = PostgresTestDb.newUserId()
    val target = PostgresTestDb.newUserId()
    val sourceKey = keys.create(source)
    val targetKey = keys.create(target)

    PostgresTestDb.dataSource().inTransaction(Dispatchers.IO) { sync.mergeInto(it, source, target) }

    keys.ownerOf(sourceKey.key) shouldBe null
    keys.ownerOf(targetKey.key) shouldBe target
  }
}
