package proj.memorchess.axl.server.auth.users

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.server.db.PostgresTestDb

class TestUserStore {

  private var now = Instant.parse("2026-12-07T10:00:00Z")

  private val store = UserStore(PostgresTestDb.dataSource()) { now }

  /** A unique token per test, so tests sharing the database never see each other's logins. */
  private val run = UUID.randomUUID().toString()

  private fun email(local: String) = Email.parse("$local-$run@x.org")!!

  private fun identity(
    provider: UpstreamProvider,
    upstreamId: String,
    email: UpstreamEmail? = null,
    name: String? = null,
  ) = UpstreamIdentity(provider, UpstreamUserId("$upstreamId-$run"), email, name)

  @Test
  fun `first login creates a user whose id is a UUID`() = runTest {
    val userId = store.resolve(identity(UpstreamProvider.GOOGLE, "g1"))

    UUID.fromString(userId.value).toString() shouldBe userId.value
  }

  @Test
  fun `same provider and upstream id returns the same user`() = runTest {
    val first = store.resolve(identity(UpstreamProvider.GITHUB, "h1"))

    val second = store.resolve(identity(UpstreamProvider.GITHUB, "h1"))

    second shouldBe first
  }

  @Test
  fun `same upstream id on another provider is another user`() = runTest {
    val google = store.resolve(identity(UpstreamProvider.GOOGLE, "same"))

    val github = store.resolve(identity(UpstreamProvider.GITHUB, "same"))

    github shouldNotBe google
  }

  @Test
  fun `google then github with the same verified email is one user`() = runTest {
    val ann = email("ann")
    val google = store.resolve(identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(ann)))

    val github = store.resolve(identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Verified(ann)))

    github shouldBe google
  }

  @Test
  fun `email match ignores case`() = runTest {
    val google =
      store.resolve(
        identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(email("Ann.Case"))),
      )

    val github =
      store.resolve(
        identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Verified(email("ann.case"))),
      )

    github shouldBe google
  }

  @Test
  fun `unverified new email never links`() = runTest {
    val bob = email("bob")
    val google = store.resolve(identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(bob)))

    val github =
      store.resolve(identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Unverified(bob)))

    github shouldNotBe google
  }

  @Test
  fun `verified new email never links to an unverified stored email`() = runTest {
    val cat = email("cat")
    val google =
      store.resolve(identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Unverified(cat)))

    val github = store.resolve(identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Verified(cat)))

    github shouldNotBe google
  }

  @Test
  fun `lichess email links like the others`() = runTest {
    val dan = email("dan")
    val github = store.resolve(identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Verified(dan)))

    val lichess =
      store.resolve(identity(UpstreamProvider.LICHESS, "l", UpstreamEmail.Verified(dan)))

    lichess shouldBe github
  }

  @Test
  fun `null email creates a separate user`() = runTest {
    val first = store.resolve(identity(UpstreamProvider.LICHESS, "l1"))

    val second = store.resolve(identity(UpstreamProvider.LICHESS, "l2"))

    second shouldNotBe first
  }

  @Test
  fun `two users with the same verified email - the new identity attaches to the oldest`() =
    runTest {
      val eve = email("eve")
      val older = store.resolve(identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(eve)))
      now += 1.minutes
      val newer =
        store.resolve(identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Unverified(eve)))
      now += 1.minutes
      // The upstream now reports the email as verified, so two users hold the same verified email.
      store.resolve(identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Verified(eve)))

      val lichess =
        store.resolve(identity(UpstreamProvider.LICHESS, "l", UpstreamEmail.Verified(eve)))

      newer shouldNotBe older
      lichess shouldBe older
    }

  @Test
  fun `relogin updates the stored email`() = runTest {
    val old = email("old")
    val new = email("new")
    val google = store.resolve(identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(old)))
    store.resolve(identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(new)))

    val github = store.resolve(identity(UpstreamProvider.GITHUB, "h", UpstreamEmail.Verified(new)))

    github shouldBe google
  }

  @Test
  fun `displayName returns the name of the identity used and follows a relogin`() = runTest {
    val fay = email("fay")
    val userId =
      store.resolve(
        identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(fay), name = "Fay G"),
      )
    store.resolve(
      identity(UpstreamProvider.LICHESS, "l", UpstreamEmail.Verified(fay), name = "fay_chess"),
    )
    store.resolve(
      identity(UpstreamProvider.GOOGLE, "g", UpstreamEmail.Verified(fay), name = "Fay Renamed"),
    )

    store.displayName(userId, UpstreamProvider.LICHESS) shouldBe "fay_chess"
    store.displayName(userId, UpstreamProvider.GOOGLE) shouldBe "Fay Renamed"
    store.displayName(userId, UpstreamProvider.GITHUB) shouldBe null
  }

  @Test
  fun `parse lowercases and trims`() {
    Email.parse("  Ann@Example.ORG ")!!.value shouldBe "ann@example.org"
  }

  @Test
  fun `parse rejects blank and missing at`() {
    Email.parse("") shouldBe null
    Email.parse("   ") shouldBe null
    Email.parse("ann.example.org") shouldBe null
  }

  @Test
  fun `email never appears in toString`() {
    Email.parse("ann@example.org").toString() shouldBe "Email(redacted)"
  }

  @Test
  fun `provider wire names round trip`() {
    for (provider in UpstreamProvider.entries) {
      UpstreamProvider.fromWireName(provider.wireName) shouldBe provider
    }
    UpstreamProvider.fromWireName("unknown") shouldBe null
  }
}
