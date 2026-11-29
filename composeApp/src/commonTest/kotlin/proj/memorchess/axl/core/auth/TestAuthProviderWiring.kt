package proj.memorchess.axl.core.auth

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import org.koin.core.component.inject
import proj.memorchess.axl.test_util.TestWithKoin

/** Checks that the DI graph resolves an [AuthProvider] with no stored session. */
class TestAuthProviderWiring : TestWithKoin() {

  private val authProvider: AuthProvider by inject()

  @Test
  fun authProviderResolvesWithNoStoredSession() = test {
    authProvider.currentAccount.value shouldBe null
  }
}
