package proj.memorchess.axl.ui.components.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import memorchess.composeapp.generated.resources.Res
import memorchess.composeapp.generated.resources.sync_connected
import memorchess.composeapp.generated.resources.sync_disconnect
import memorchess.composeapp.generated.resources.sync_link_another
import memorchess.composeapp.generated.resources.sync_linked_sign_ins
import memorchess.composeapp.generated.resources.sync_linking
import memorchess.composeapp.generated.resources.sync_not_signed_in
import memorchess.composeapp.generated.resources.sync_provider_other
import memorchess.composeapp.generated.resources.sync_sign_in
import memorchess.composeapp.generated.resources.sync_sign_in_cancelled
import memorchess.composeapp.generated.resources.sync_sign_in_prompt
import memorchess.composeapp.generated.resources.sync_signing_in
import memorchess.composeapp.generated.resources.sync_status_backing_off
import memorchess.composeapp.generated.resources.sync_status_idle
import memorchess.composeapp.generated.resources.sync_status_paused_no_auth
import memorchess.composeapp.generated.resources.sync_status_paused_quota_exceeded
import memorchess.composeapp.generated.resources.sync_status_syncing
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import proj.memorchess.axl.core.auth.Account
import proj.memorchess.axl.core.auth.AccountLinkClient
import proj.memorchess.axl.core.auth.AuthProvider
import proj.memorchess.axl.core.auth.LinkedSignIn
import proj.memorchess.axl.core.auth.RedirectLinkOutcome
import proj.memorchess.axl.core.auth.SignInProvider
import proj.memorchess.axl.core.auth.SignInResult
import proj.memorchess.axl.core.auth.TokenResult
import proj.memorchess.axl.core.sync.SyncEngine
import proj.memorchess.axl.core.sync.SyncJobStatus
import proj.memorchess.axl.ui.components.buttons.KineticButton
import proj.memorchess.axl.ui.components.buttons.KineticButtonStyle
import proj.memorchess.axl.ui.theme.LocalKineticPalette
import proj.memorchess.axl.ui.theme.LocalKineticTypography

/** Holds a sign-in error as a [StringResource] plus an optional format argument. */
private data class SyncSignInError(val res: StringResource, val arg: String?)

/**
 * Sync account row: sign in or out, the identity, the current sync status, and the logins linked to
 * the account with a button to link another.
 */
@Composable
fun SyncAccountSection(
  authProvider: AuthProvider = koinInject(),
  syncEngine: SyncEngine = koinInject(),
  linkClient: AccountLinkClient = koinInject(),
  redirectLinkOutcome: RedirectLinkOutcome = koinInject(),
) {
  val account by authProvider.currentAccount.collectAsState()
  val status by syncEngine.status.collectAsState()
  val scope = rememberCoroutineScope()
  var pending by remember { mutableStateOf(false) }
  var linking by remember { mutableStateOf(false) }
  var lastError by remember { mutableStateOf<SyncSignInError?>(null) }
  var signIns by remember { mutableStateOf(emptyList<LinkedSignIn>()) }
  var linkedCount by remember { mutableIntStateOf(0) }
  val redirectResult by redirectLinkOutcome.outcome.collectAsState()
  LaunchedEffect(redirectResult) {
    when (val result = redirectResult ?: return@LaunchedEffect) {
      SignInResult.Success -> linkedCount++
      SignInResult.Cancelled -> lastError = SyncSignInError(Res.string.sync_sign_in_cancelled, null)
      is SignInResult.Failed -> lastError = SyncSignInError(result.message, result.arg)
    }
    redirectLinkOutcome.consume()
  }
  LaunchedEffect(account?.sub, linkedCount) {
    signIns =
      if (account == null) emptyList()
      else
        (authProvider.accessToken() as? TokenResult.Ok)?.let { linkClient.signIns(it.accessToken) }
          ?: signIns
  }
  val lastErrorText: String? = lastError?.let { err ->
    if (err.arg != null) stringResource(err.res, err.arg) else stringResource(err.res)
  }

  SyncAccountSectionContent(
    account = account,
    pending = pending,
    lastError = lastErrorText,
    status = status,
    onSignIn = {
      pending = true
      lastError = null
      scope.launch {
        when (val result = authProvider.signIn()) {
          SignInResult.Success -> syncEngine.syncNow()
          SignInResult.Cancelled ->
            lastError = SyncSignInError(Res.string.sync_sign_in_cancelled, null)
          is SignInResult.Failed -> lastError = SyncSignInError(result.message, result.arg)
        }
        pending = false
      }
    },
    onSignOut = {
      authProvider.signOut()
      lastError = null
    },
    signIns = signIns,
    linking = linking,
    onLinkSignIn = {
      linking = true
      lastError = null
      scope.launch {
        when (val result = authProvider.linkSignIn()) {
          SignInResult.Success -> {
            linkedCount++
            syncEngine.syncNow()
          }
          SignInResult.Cancelled ->
            lastError = SyncSignInError(Res.string.sync_sign_in_cancelled, null)
          is SignInResult.Failed -> lastError = SyncSignInError(result.message, result.arg)
        }
        linking = false
      }
    },
  )
}

/**
 * Stateless variant for previews and tests.
 *
 * @param signIns The logins of the account, listed only while signed in.
 * @param linking Whether a link is running, which disables the link button.
 */
@Composable
internal fun SyncAccountSectionContent(
  account: Account?,
  pending: Boolean,
  lastError: String?,
  status: SyncJobStatus,
  onSignIn: () -> Unit,
  onSignOut: () -> Unit,
  signIns: List<LinkedSignIn> = emptyList(),
  linking: Boolean = false,
  onLinkSignIn: () -> Unit = {},
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val signedIn = account != null

  Column(
    modifier = Modifier.fillMaxWidth().testTag("sync_account_section"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      SyncAvatar(initial = avatarInitial(account))
      SyncAccountIdentity(account = account, signedIn = signedIn, modifier = Modifier.weight(1f))
      SyncAccountAction(
        signedIn = signedIn,
        pending = pending,
        onSignIn = onSignIn,
        onSignOut = onSignOut,
      )
    }

    Text(
      text = stringResource(status.toStringResource()),
      style = typography.labelSm.copy(color = palette.ink3),
      modifier = Modifier.testTag("sync_status_line"),
    )

    if (signedIn) {
      LinkedSignIns(signIns = signIns, linking = linking, onLinkSignIn = onLinkSignIn)
    }

    if (lastError != null) {
      Text(
        text = lastError,
        style = typography.bodySm.copy(color = palette.destructive),
        modifier = Modifier.testTag("sync_account_error"),
      )
    }
  }
}

/** Display string for a [SyncJobStatus]. Keep this `when` exhaustive. */
private fun SyncJobStatus.toStringResource(): StringResource =
  when (this) {
    SyncJobStatus.IDLE -> Res.string.sync_status_idle
    SyncJobStatus.SCHEDULED,
    SyncJobStatus.RUNNING -> Res.string.sync_status_syncing
    SyncJobStatus.BACKING_OFF -> Res.string.sync_status_backing_off
    SyncJobStatus.PAUSED_NO_AUTH -> Res.string.sync_status_paused_no_auth
    SyncJobStatus.PAUSED_QUOTA_EXCEEDED -> Res.string.sync_status_paused_quota_exceeded
  }

/** The account's display name, falling back to [Account.sub] when no name was decoded. */
private fun displayName(account: Account): String = account.name ?: account.sub

/** First letter of the display name uppercased, or "?" when signed out. */
private fun avatarInitial(account: Account?): String =
  account?.let(::displayName)?.firstOrNull()?.uppercaseChar()?.toString() ?: "?"

/** Account name and status lines shown between the avatar and the action button. */
@Composable
private fun SyncAccountIdentity(
  account: Account?,
  signedIn: Boolean,
  modifier: Modifier = Modifier,
) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  Column(modifier = modifier) {
    Text(
      text = account?.let(::displayName) ?: stringResource(Res.string.sync_not_signed_in),
      style = typography.display.copy(color = palette.ink, fontSize = 16.sp),
      modifier = if (signedIn) Modifier.testTag("sync_account_name") else Modifier,
    )
    Text(
      text =
        if (signedIn) {
          stringResource(Res.string.sync_connected)
        } else {
          stringResource(Res.string.sync_sign_in_prompt)
        },
      style = typography.labelSm.copy(color = palette.ink3),
    )
  }
}

/** Sign-in / sign-out button, switching on [signedIn]. */
@Composable
private fun SyncAccountAction(
  signedIn: Boolean,
  pending: Boolean,
  onSignIn: () -> Unit,
  onSignOut: () -> Unit,
) {
  if (signedIn) {
    KineticButton(
      onClick = onSignOut,
      style = KineticButtonStyle.DangerOutline,
      modifier = Modifier.testTag("sync_sign_out_button"),
    ) {
      Text(text = stringResource(Res.string.sync_disconnect))
    }
  } else {
    KineticButton(
      onClick = onSignIn,
      enabled = !pending,
      style = KineticButtonStyle.Default,
      modifier = Modifier.testTag("sync_sign_in_button"),
    ) {
      Text(
        text =
          if (pending) stringResource(Res.string.sync_signing_in)
          else stringResource(Res.string.sync_sign_in),
      )
    }
  }
}

/** The logins of the account, one row each, and the button that links another. */
@Composable
private fun LinkedSignIns(signIns: List<LinkedSignIn>, linking: Boolean, onLinkSignIn: () -> Unit) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  Column(
    modifier = Modifier.fillMaxWidth().testTag("sync_linked_sign_ins"),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(
      text = stringResource(Res.string.sync_linked_sign_ins),
      style = typography.labelSm.copy(color = palette.ink3),
    )
    signIns.forEach { signIn ->
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = signIn.provider.label(),
          style = typography.bodySm.copy(color = palette.ink, fontWeight = FontWeight.Bold),
        )
        signIn.name?.let {
          Text(text = it, style = typography.bodySm.copy(color = palette.ink2))
        }
      }
    }
    KineticButton(
      onClick = onLinkSignIn,
      enabled = !linking,
      style = KineticButtonStyle.Default,
      modifier = Modifier.testTag("sync_link_button"),
    ) {
      Text(
        text =
          if (linking) stringResource(Res.string.sync_linking)
          else stringResource(Res.string.sync_link_another),
      )
    }
  }
}

/** The brand name of a provider, which no language translates. */
@Composable
private fun SignInProvider.label(): String =
  when (this) {
    SignInProvider.LICHESS -> "Lichess"
    SignInProvider.GOOGLE -> "Google"
    SignInProvider.GITHUB -> "GitHub"
    SignInProvider.UNKNOWN -> stringResource(Res.string.sync_provider_other)
  }

/** Avatar showing the account's initial. */
@Composable
private fun SyncAvatar(initial: String) {
  val palette = LocalKineticPalette.current
  val typography = LocalKineticTypography.current
  val avatarShape = RoundedCornerShape(8.dp)
  Box(
    modifier =
      Modifier.size(56.dp)
        .clip(avatarShape)
        .background(color = palette.streak, shape = avatarShape)
        .border(width = 1.dp, color = palette.lineBright, shape = avatarShape),
    contentAlignment = Alignment.Center,
  ) {
    Text(text = initial, style = typography.brand.copy(color = palette.bg, fontSize = 22.sp))
  }
}
