package proj.memorchess.axl.server.auth.users

import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.db.PostgresTestDb
import proj.memorchess.axl.server.db.inTransaction

/** Verifies the parts of [UserStore] that account linking uses. */
class TestUserStoreLinking {

  private var now = Instant.parse("2026-12-07T10:00:00Z")

  private val store = UserStore(PostgresTestDb.dataSource()) { now }

  private val run = UUID.randomUUID().toString()

  private fun email(local: String) = Email.parse("$local-$run@x.org")!!

  private fun identity(
    provider: UpstreamProvider,
    upstreamId: String,
    email: UpstreamEmail? = null,
    name: String? = null,
  ) = UpstreamIdentity(provider, UpstreamUserId("$upstreamId-$run"), email, name)

  private suspend fun <T> transaction(block: (java.sql.Connection) -> T): T =
    PostgresTestDb.dataSource().inTransaction(Dispatchers.IO, block)

  @Test
  fun `ownerOf returns null for a new login`() = runTest {
    store.ownerOf(identity(UpstreamProvider.LICHESS, "new")).shouldBeNull()
  }

  @Test
  fun `ownerOf returns the account of a known login`() = runTest {
    val login = identity(UpstreamProvider.GOOGLE, "known")
    val user = store.resolve(login)

    store.ownerOf(login) shouldBe user
  }

  @Test
  fun `attachIdentity adds a login with another email to the account`() = runTest {
    val user =
      store.resolve(identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(email("ann"))))
    val lichess = identity(UpstreamProvider.LICHESS, "l", UpstreamEmail.Verified(email("other")))

    transaction { store.attachIdentity(it, lichess, user) }

    store.resolve(lichess) shouldBe user
  }

  @Test
  fun `attachIdentity moves a login that another account owns`() = runTest {
    val target = store.resolve(identity(UpstreamProvider.GOOGLE, "g"))
    val lichess = identity(UpstreamProvider.LICHESS, "l")
    store.resolve(lichess)

    transaction { store.attachIdentity(it, lichess, target) }

    store.ownerOf(lichess) shouldBe target
  }

  @Test
  fun `retireInto moves every login and marks the source merged`() = runTest {
    val target = store.resolve(identity(UpstreamProvider.GOOGLE, "g"))
    val lichess = identity(UpstreamProvider.LICHESS, "l")
    val github = identity(UpstreamProvider.GITHUB, "h")
    val source = store.resolve(lichess)
    transaction { store.attachIdentity(it, github, source) }

    transaction { store.retireInto(it, source, target) }

    store.ownerOf(lichess) shouldBe target
    store.ownerOf(github) shouldBe target
    store.isActive(source) shouldBe false
  }

  @Test
  fun `isActive is false only for a merged account`() = runTest {
    val target = store.resolve(identity(UpstreamProvider.GOOGLE, "g"))
    val source = store.resolve(identity(UpstreamProvider.LICHESS, "l"))
    store.isActive(source) shouldBe true

    transaction { store.retireInto(it, source, target) }

    store.isActive(source) shouldBe false
    store.isActive(target) shouldBe true
  }

  @Test
  fun `isActive is true for a subject that is not a uuid`() = runTest {
    store.isActive(UserId("google|42")) shouldBe true
  }

  @Test
  fun `isActive is true for a uuid with no account`() = runTest {
    store.isActive(UserId(UUID.randomUUID().toString())) shouldBe true
  }

  @Test
  fun `signIns lists each login with its name or else its email`() = runTest {
    val user =
      store.resolve(
        identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(email("ann")), name = null),
      )
    now += 1.minutes
    transaction {
      store.attachIdentity(it, identity(UpstreamProvider.LICHESS, "l", null, "Magnus"), user)
    }

    store.signIns(user) shouldContainExactly
      listOf(
        LinkedSignIn(UpstreamProvider.GOOGLE, email("ann").value),
        LinkedSignIn(UpstreamProvider.LICHESS, "Magnus"),
      )
  }

  @Test
  fun `a sign-in with a moved login resolves to the target`() = runTest {
    val target = store.resolve(identity(UpstreamProvider.GOOGLE, "g"))
    val lichess = identity(UpstreamProvider.LICHESS, "l")
    val source = store.resolve(lichess)

    transaction { store.retireInto(it, source, target) }

    store.resolve(lichess) shouldBe target
  }
}
