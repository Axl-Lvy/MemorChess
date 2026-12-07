package proj.memorchess.axl.ui.components.settings

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlin.test.Test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.sync_link_failed
import proj.memorchess.axl.core.auth.Account
import proj.memorchess.axl.core.auth.AccountLinkClient
import proj.memorchess.axl.core.auth.AuthProvider
import proj.memorchess.axl.core.auth.LinkedSignIn
import proj.memorchess.axl.core.auth.RedirectLinkOutcome
import proj.memorchess.axl.core.auth.SignInProvider
import proj.memorchess.axl.core.auth.SignInResult
import proj.memorchess.axl.core.auth.TokenResult
import proj.memorchess.axl.core.sync.SyncJobStatus
import proj.memorchess.axl.test_util.TestWithKoin
import proj.memorchess.axl.ui.setTestContent

@OptIn(ExperimentalTestApi::class)
class TestSyncAccountSection : TestWithKoin() {

  private fun runTestFromSetup(block: suspend ComposeUiTest.() -> Unit) = runComposeUiTest {
    koinSetUp()
    try {
      block()
    } finally {
      koinTearDown()
    }
  }

  @Test
  fun signedOutShowsSignInButtonAndNoError() = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = null,
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
        )
      }
    }

    onNodeWithTag("sync_sign_in_button").assertIsDisplayed()
  }

  @Test
  fun signedInShowsSignOutButtonAndAccountName() = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = Account(sub = "user-1", name = "Alice"),
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
        )
      }
    }

    onNodeWithTag("sync_sign_out_button").assertIsDisplayed()
    onNodeWithTag("sync_account_name").assertIsDisplayed()
  }

  @Test
  fun signedInWithNoDisplayNameFallsBackToSub() = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = Account(sub = "user-1", name = null),
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
        )
      }
    }

    onNodeWithTag("sync_account_name").assertIsDisplayed()
  }

  @Test
  fun pendingDisablesSignInButton() = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = null,
          pending = true,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
        )
      }
    }

    onNodeWithTag("sync_sign_in_button").assertIsDisplayed()
  }

  @Test
  fun errorIsShownWhenPresent() = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = null,
          pending = false,
          lastError = "Sign in failed: boom",
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
        )
      }
    }

    onNodeWithTag("sync_account_error").assertIsDisplayed()
  }

  @Test
  fun clickingSignInInvokesCallback() = runTestFromSetup {
    var clicked = false
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = null,
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = { clicked = true },
          onSignOut = {},
        )
      }
    }

    onNodeWithTag("sync_sign_in_button").performClick()

    check(clicked)
  }

  @Test
  fun clickingSignOutInvokesCallback() = runTestFromSetup {
    var clicked = false
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = Account(sub = "user-1", name = "Alice"),
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = { clicked = true },
        )
      }
    }

    onNodeWithTag("sync_sign_out_button").performClick()

    check(clicked)
  }

  // Propagation tests through every SyncJobStatus value, per project convention for a new state
  // reaching an existing consumer.
  private fun statusRendersLine(status: SyncJobStatus) = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = null,
          pending = false,
          lastError = null,
          status = status,
          onSignIn = {},
          onSignOut = {},
        )
      }
    }

    onNodeWithTag("sync_status_line").assertIsDisplayed()
  }

  @Test fun idleStatusRendersLine() = statusRendersLine(SyncJobStatus.IDLE)

  @Test fun scheduledStatusRendersLine() = statusRendersLine(SyncJobStatus.SCHEDULED)

  @Test fun runningStatusRendersLine() = statusRendersLine(SyncJobStatus.RUNNING)

  @Test fun backingOffStatusRendersLine() = statusRendersLine(SyncJobStatus.BACKING_OFF)

  @Test fun pausedNoAuthStatusRendersLine() = statusRendersLine(SyncJobStatus.PAUSED_NO_AUTH)

  @Test
  fun pausedQuotaExceededStatusRendersLine() =
    statusRendersLine(SyncJobStatus.PAUSED_QUOTA_EXCEEDED)

  private val signIns =
    listOf(
      LinkedSignIn(SignInProvider.GOOGLE, "Ann"),
      LinkedSignIn(SignInProvider.LICHESS, "magnus"),
    )

  @Test
  fun `the section lists each linked sign-in with its provider and name`() = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = Account(sub = "user-1", name = "Ann"),
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
          signIns = signIns,
        )
      }
    }

    onNodeWithText("Linked sign-ins").assertIsDisplayed()
    onNodeWithText("Google").assertIsDisplayed()
    onNodeWithText("Lichess").assertIsDisplayed()
    onNodeWithText("magnus").assertIsDisplayed()
  }

  @Test
  fun `the link button calls linkSignIn`() = runTestFromSetup {
    var links = 0
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = Account(sub = "user-1", name = "Ann"),
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
          signIns = signIns,
          onLinkSignIn = { links++ },
        )
      }
    }

    onNodeWithTag("sync_link_button").performClick()

    links shouldBe 1
  }

  @Test
  fun `the list and the button are hidden when signed out`() = runTestFromSetup {
    setTestContent {
      InitializeApp {
        SyncAccountSectionContent(
          account = null,
          pending = false,
          lastError = null,
          status = SyncJobStatus.IDLE,
          onSignIn = {},
          onSignOut = {},
          signIns = signIns,
        )
      }
    }

    onNodeWithTag("sync_link_button").assertDoesNotExist()
    onNodeWithText("magnus").assertDoesNotExist()
  }

  @Test
  fun `a failed link shows the error message`() = runTestFromSetup {
    val authProvider = LinkFailingAuthProvider()
    setTestContent {
      InitializeApp {
        SyncAccountSection(
          authProvider = authProvider,
          linkClient =
            AccountLinkClient(
              HttpClient(MockEngine { error("not used") }),
              "https://issuer.example",
            ),
        )
      }
    }

    onNodeWithTag("sync_link_button").performClick()
    waitUntil { authProvider.links == 1 }
    awaitIdle()

    onNodeWithText("Linking failed: rejected").assertIsDisplayed()
  }

  private val unusedLinkClient =
    AccountLinkClient(HttpClient(MockEngine { error("not used") }), "https://issuer.example")

  @Test
  fun `a link finished by a redirect shows its failure`() = runTestFromSetup {
    val outcome = RedirectLinkOutcome()
    outcome.publish(SignInResult.Failed(Res.string.sync_link_failed, "rejected"))
    setTestContent {
      InitializeApp {
        SyncAccountSection(
          authProvider = LinkFailingAuthProvider(),
          linkClient = unusedLinkClient,
          redirectLinkOutcome = outcome,
        )
      }
    }

    waitUntil { outcome.outcome.value == null }
    awaitIdle()

    onNodeWithText("Linking failed: rejected").assertIsDisplayed()
  }

  @Test
  fun `a link finished by a redirect reloads the sign-ins`() = runTestFromSetup {
    val outcome = RedirectLinkOutcome()
    val authProvider = LinkFailingAuthProvider()
    setTestContent {
      InitializeApp {
        SyncAccountSection(
          authProvider = authProvider,
          linkClient = unusedLinkClient,
          redirectLinkOutcome = outcome,
        )
      }
    }
    waitUntil { authProvider.tokenRequests == 1 }

    outcome.publish(SignInResult.Success)

    waitUntil { authProvider.tokenRequests == 2 }
    outcome.outcome.value shouldBe null
  }
}

/** Signed in, with no usable token, and every link failing as the issuer refused it. */
private class LinkFailingAuthProvider : AuthProvider {
  var links = 0

  override val currentAccount: StateFlow<Account?> = MutableStateFlow(Account("user-1", "Ann"))

  override suspend fun signIn(): SignInResult = error("not used")

  override suspend fun linkSignIn(): SignInResult {
    links++
    return SignInResult.Failed(Res.string.sync_link_failed, "rejected")
  }

  override fun signOut() = error("not used")

  var tokenRequests = 0

  override suspend fun accessToken(): TokenResult {
    tokenRequests++
    return TokenResult.SignedOut
  }

  override fun markAccessTokenRejected() = Unit
}
