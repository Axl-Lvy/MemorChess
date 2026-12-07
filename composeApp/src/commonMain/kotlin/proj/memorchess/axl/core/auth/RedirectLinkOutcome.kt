package proj.memorchess.axl.core.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The result of a link that a web redirect finished on app start, held until the account settings
 * show it. A native link reports its result to its caller instead.
 */
class RedirectLinkOutcome {

  private val _outcome = MutableStateFlow<SignInResult?>(null)

  /** The result not shown yet, or `null` when there is none. */
  val outcome: StateFlow<SignInResult?> = _outcome.asStateFlow()

  /** Records the result of a link the redirect finished. */
  fun publish(result: SignInResult) {
    _outcome.value = result
  }

  /** Forgets the result once it is shown. */
  fun consume() {
    _outcome.value = null
  }
}
