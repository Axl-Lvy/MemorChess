package proj.memorchess.axl.core.update

import com.russhwolf.settings.Settings
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import proj.memorchess.axl.core.config.getInstantOrNull
import proj.memorchess.axl.core.config.putInstant

private const val LAST_CHECK_KEY = "update.lastCheck"
private const val DISMISSED_VERSION_KEY = "update.dismissedVersion"
private val CHECK_INTERVAL = 6.hours

/** The outcome of one update check. */
sealed interface UpdateCheck {
  /** This build never updates itself (debug, development, or not Android). */
  data object Unsupported : UpdateCheck

  /** An unforced check ran too soon after the last successful one; nothing was requested. */
  data object Throttled : UpdateCheck

  /** GitHub could not be read. */
  data object Failed : UpdateCheck

  /** No release is newer than the installed version. */
  data object UpToDate : UpdateCheck

  /** [release] is newer than the installed version; [showDialog] is false once it was dismissed. */
  data class Available(val release: AvailableRelease, val showDialog: Boolean) : UpdateCheck
}

/** Decides whether the latest GitHub release should be offered over the [installed] version. */
class UpdateChecker(
  private val installed: AppVersion?,
  private val client: GithubReleaseClient,
  private val settings: Settings,
  private val clock: Clock,
) {

  /** Checks GitHub for a newer release, at most once per 6 hours unless [force] is set. */
  suspend fun check(force: Boolean): UpdateCheck {
    val installed = installed ?: return UpdateCheck.Unsupported
    val now = clock.now()
    val lastCheck = settings.getInstantOrNull(LAST_CHECK_KEY)
    if (!force && lastCheck != null && now - lastCheck < CHECK_INTERVAL) {
      return UpdateCheck.Throttled
    }
    val release = client.latest() ?: return UpdateCheck.Failed
    settings.putInstant(LAST_CHECK_KEY, now)
    if (release.version <= installed) return UpdateCheck.UpToDate
    val dismissed = settings.getStringOrNull(DISMISSED_VERSION_KEY)?.let(AppVersion::parse)
    return UpdateCheck.Available(release, showDialog = release.version != dismissed)
  }

  /** Stops offering [version] in a dialog; a newer release is offered again. */
  fun dismiss(version: AppVersion) {
    settings.putString(DISMISSED_VERSION_KEY, version.toString())
  }
}
