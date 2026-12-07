package proj.memorchess.axl.server.auth.issuer

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import java.util.UUID
import kotlin.test.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import proj.memorchess.axl.server.auth.UserId
import proj.memorchess.axl.server.auth.upstream.SharedUpstreamToken
import proj.memorchess.axl.server.auth.users.UpstreamIdentity
import proj.memorchess.axl.server.auth.users.UpstreamProvider
import proj.memorchess.axl.server.auth.users.UpstreamUserId
import proj.memorchess.axl.server.auth.users.UserStore
import proj.memorchess.axl.server.db.PostgresTestDb

class TestGrantStore {

  private var now = Instant.parse("2026-12-07T10:00:00Z")

  private val store = GrantStore(PostgresTestDb.dataSource()) { now }

  private val users = UserStore(PostgresTestDb.dataSource()) { now }

  private val client = ClientId("memorchess-desktop")

  private val redirect = RedirectUri("http://127.0.0.1:9009/callback")

  private val verifier = CodeVerifier("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")

  private val login =
    PendingLogin(
      clientId = client,
      redirectUri = redirect,
      codeChallenge = CodeChallenge("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"),
      clientState = ClientState("client-state"),
    )

  private suspend fun newUser(): UserId =
    users.resolve(
      UpstreamIdentity(
        UpstreamProvider.GITHUB,
        UpstreamUserId(UUID.randomUUID().toString()),
        email = null,
        displayName = null,
      ),
    )

  private suspend fun codeFor(userId: UserId) =
    store.issueCode(login, userId, UpstreamProvider.GITHUB)

  private suspend fun refreshFor(userId: UserId) =
    store.issueRefreshToken(userId, client, UpstreamProvider.GITHUB)

  private suspend fun rotated(token: IssuedRefreshToken): RotateOutcome.Rotated =
    store.rotate(token, client).shouldBeInstanceOf<RotateOutcome.Rotated>()

  @Test
  fun `code redeems once`() = runTest {
    val userId = newUser()
    val code = codeFor(userId)

    val first = store.redeemCode(code, client, redirect, verifier)
    val second = store.redeemCode(code, client, redirect, verifier)

    first shouldBe RedeemedCode(userId, UpstreamProvider.GITHUB)
    second shouldBe null
  }

  @Test
  fun `code returns the shared upstream token it was issued with`() = runTest {
    val userId = newUser()
    val code =
      store.issueCode(login, userId, UpstreamProvider.LICHESS, SharedUpstreamToken("lio_abc"))

    val redeemed = store.redeemCode(code, client, redirect, verifier)

    redeemed shouldBe RedeemedCode(userId, UpstreamProvider.LICHESS, SharedUpstreamToken("lio_abc"))
  }

  @Test
  fun `code issued without a shared token redeems with none`() = runTest {
    val code = codeFor(newUser())

    store.redeemCode(code, client, redirect, verifier)?.sharedToken shouldBe null
  }

  @Test
  fun `code redeems at 0 s, 1 s and 60 s`() = runTest {
    val userId = newUser()
    for (age in listOf(Duration.ZERO, 1.seconds, 60.seconds)) {
      val code = codeFor(userId)
      now += age

      store.redeemCode(code, client, redirect, verifier) shouldNotBe null
    }
  }

  @Test
  fun `code does not redeem at 61 s`() = runTest {
    val code = codeFor(newUser())
    now += 61.seconds

    store.redeemCode(code, client, redirect, verifier) shouldBe null
  }

  @Test
  fun `wrong verifier returns null and burns the code`() = runTest {
    val code = codeFor(newUser())

    val wrong = store.redeemCode(code, client, redirect, CodeVerifier("not-the-verifier"))
    val right = store.redeemCode(code, client, redirect, verifier)

    wrong shouldBe null
    right shouldBe null
  }

  @Test
  fun `wrong client or redirect uri returns null`() = runTest {
    val userId = newUser()

    store.redeemCode(codeFor(userId), ClientId("memorchess-web"), redirect, verifier) shouldBe null
    store.redeemCode(
      codeFor(userId),
      client,
      RedirectUri("http://127.0.0.1:9010/callback"),
      verifier,
    ) shouldBe null
  }

  @Test
  fun `unknown code returns null`() = runTest {
    store.redeemCode(AuthorizationCode("never-issued"), client, redirect, verifier) shouldBe null
  }

  @Test
  fun `pending login starts at 0 s, 1 s and 10 min`() = runTest {
    for (age in listOf(Duration.ZERO, 1.seconds, 10.minutes)) {
      val loginId = store.createPendingLogin(login)
      now += age

      store.startUpstream(loginId, UpstreamProvider.GOOGLE) shouldNotBe null
    }
  }

  @Test
  fun `pending login does not start at 10 min 1 s`() = runTest {
    val loginId = store.createPendingLogin(login)
    now += 10.minutes + 1.seconds

    store.startUpstream(loginId, UpstreamProvider.GOOGLE) shouldBe null
  }

  @Test
  fun `pending login is consumed once with the started verifier`() = runTest {
    val loginId = store.createPendingLogin(login)
    val upstreamVerifier = store.startUpstream(loginId, UpstreamProvider.GOOGLE)!!

    val first = store.consumePendingLogin(loginId, UpstreamProvider.GOOGLE)
    val second = store.consumePendingLogin(loginId, UpstreamProvider.GOOGLE)

    first shouldBe ConsumedLogin(login, upstreamVerifier)
    second shouldBe null
  }

  @Test
  fun `pending login that was never started is not consumed`() = runTest {
    val loginId = store.createPendingLogin(login)

    store.consumePendingLogin(loginId, UpstreamProvider.GOOGLE) shouldBe null
  }

  @Test
  fun `consume with another provider than started returns null`() = runTest {
    val loginId = store.createPendingLogin(login)
    store.startUpstream(loginId, UpstreamProvider.GOOGLE)

    store.consumePendingLogin(loginId, UpstreamProvider.GITHUB) shouldBe null
  }

  @Test
  fun `pending login expired at the callback is not consumed`() = runTest {
    val loginId = store.createPendingLogin(login)
    store.startUpstream(loginId, UpstreamProvider.GOOGLE)
    now += 10.minutes + 1.seconds

    store.consumePendingLogin(loginId, UpstreamProvider.GOOGLE) shouldBe null
  }

  @Test
  fun `unknown login id does not start`() = runTest {
    store.startUpstream(LoginId("never-created"), UpstreamProvider.GOOGLE) shouldBe null
  }

  @Test
  fun `rotate returns a new token for the same user and provider`() = runTest {
    val userId = newUser()
    val token = refreshFor(userId)

    val result = rotated(token)

    result.userId shouldBe userId
    result.provider shouldBe UpstreamProvider.GITHUB
    result.next shouldNotBe token
  }

  @Test
  fun `the new token rotates in turn`() = runTest {
    val first = rotated(refreshFor(newUser()))

    rotated(first.next)
  }

  @Test
  fun `old token reused at 0 s, 1 s and 30 s still rotates`() = runTest {
    for (delay in listOf(Duration.ZERO, 1.seconds, 30.seconds)) {
      val token = refreshFor(newUser())
      val first = rotated(token)
      now += delay

      val second = rotated(token)

      second.next shouldNotBe first.next
      rotated(first.next)
      rotated(second.next)
    }
  }

  @Test
  fun `old token reused at 31 s revokes the family`() = runTest {
    val token = refreshFor(newUser())
    val first = rotated(token)
    now += 31.seconds

    val reuse = store.rotate(token, client)

    reuse shouldBe RotateOutcome.Rejected
    store.rotate(first.next, client) shouldBe RotateOutcome.Rejected
  }

  @Test
  fun `idle 30 days rotates`() = runTest {
    val token = refreshFor(newUser())
    now += 30.days

    rotated(token)
  }

  @Test
  fun `idle 30 days 1 s is rejected`() = runTest {
    val token = refreshFor(newUser())
    now += 30.days + 1.seconds

    store.rotate(token, client) shouldBe RotateOutcome.Rejected
  }

  @Test
  fun `family older than 180 days is rejected even when used regularly`() = runTest {
    var token = refreshFor(newUser())
    repeat(6) {
      now += 29.days
      token = rotated(token).next
    }
    now += 6.days
    token = rotated(token).next

    now += 1.seconds

    store.rotate(token, client) shouldBe RotateOutcome.Rejected
  }

  @Test
  fun `wrong client is rejected without revoking`() = runTest {
    val token = refreshFor(newUser())

    val wrong = store.rotate(token, ClientId("memorchess-web"))

    wrong shouldBe RotateOutcome.Rejected
    rotated(token)
  }

  @Test
  fun `unknown token is rejected`() = runTest {
    store.rotate(IssuedRefreshToken("never-issued"), client) shouldBe RotateOutcome.Rejected
  }

  @Test
  fun `purgeExpired removes expired codes, pending logins and dead families`() = runTest {
    val userId = newUser()
    val code = codeFor(userId)
    val loginId = store.createPendingLogin(login)
    val refresh = refreshFor(userId)
    now += 31.days

    store.purgeExpired()
    now -= 31.days

    store.redeemCode(code, client, redirect, verifier) shouldBe null
    store.startUpstream(loginId, UpstreamProvider.GOOGLE) shouldBe null
    store.rotate(refresh, client) shouldBe RotateOutcome.Rejected
  }

  @Test
  fun `purgeExpired keeps live grants`() = runTest {
    val refresh = refreshFor(newUser())
    val loginId = store.createPendingLogin(login)

    store.purgeExpired()

    store.startUpstream(loginId, UpstreamProvider.GOOGLE) shouldNotBe null
    rotated(refresh)
  }

  @Test
  fun `secrets are 32 random bytes and never appear in toString`() = runTest {
    val code = codeFor(newUser())

    code.toString() shouldBe "AuthorizationCode(redacted)"
    refreshFor(newUser()).toString() shouldBe "IssuedRefreshToken(redacted)"
    store.createPendingLogin(login).toString() shouldBe "LoginId(redacted)"
    code.value.length shouldBe 43
  }
}
