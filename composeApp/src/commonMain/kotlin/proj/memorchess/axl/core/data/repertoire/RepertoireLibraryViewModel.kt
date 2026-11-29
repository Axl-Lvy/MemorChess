package proj.memorchess.axl.core.data.repertoire

import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import proj.memorchess.axl.core.data.DataRepertoire
import proj.memorchess.axl.core.data.RepertoireMasterySnapshot
import proj.memorchess.axl.core.pgn.PgnImportPreview
import proj.memorchess.axl.core.pgn.PgnImportSummary

/**
 * ViewModel of the repertoire library page: catalog list, per repertoire install and preview state,
 * and the user's own repertoires.
 *
 * Reentrancy: [refresh] is ignored while a load is in flight, and [install] is ignored while a
 * fetch or import of the same repertoire runs. Guards flip state before launching, so double taps
 * coalesce.
 *
 * @param reloadManifest Fetches the catalog manifest from the network, bypassing the cache.
 * @param fetchMoves May never call its progress callback, see [RepertoireCatalogClient.fetchMoves].
 * @param importMoves Any exception it throws becomes [InstallError.ImportFailed] and the repertoire
 *   is not registered as installed.
 * @param reportInstall Must never throw.
 * @param loadRepertoire The synced registry row of the id, or `null`. A row with an installed
 *   version is an installed repertoire; one without is the user's own.
 * @param scope Scope tied to the screen's lifecycle.
 */
class RepertoireLibraryViewModel(
  private val loadManifest: suspend () -> CachedManifestResult,
  private val reloadManifest: suspend () -> CachedManifestResult = loadManifest,
  private val fetchMoves:
    suspend (
      descriptor: RepertoireDescriptor,
      onProgress: (Float) -> Unit,
    ) -> CatalogResult<List<RepertoireMove>>,
  private val importMoves:
    suspend (
      descriptor: RepertoireDescriptor,
      moves: List<RepertoireMove>,
      onProgress: (Float) -> Unit,
    ) -> PgnImportSummary,
  private val previewMoves:
    suspend (descriptor: RepertoireDescriptor, moves: List<RepertoireMove>) -> PgnImportPreview,
  private val reportInstall: suspend (id: String) -> Unit,
  private val loadRepertoire: suspend (id: String) -> DataRepertoire?,
  private val registerInstall: suspend (descriptor: RepertoireDescriptor) -> Unit,
  private val loadAuthoredIds: () -> Set<String>,
  private val loadMyRepertoires: suspend () -> List<DataRepertoire>,
  private val loadMasterySnapshots: suspend () -> Map<String, RepertoireMasterySnapshot>,
  private val previewUninstall: suspend (id: String) -> Int,
  private val uninstallRepertoire: suspend (id: String) -> Unit,
  private val scope: CoroutineScope,
) {

  private val internalCatalogState =
    MutableStateFlow<LibraryCatalogState>(LibraryCatalogState.Loading)
  private val internalInstallStates =
    MutableStateFlow<Map<String, RepertoireInstallState>>(emptyMap())
  private val internalPreviewStates =
    MutableStateFlow<Map<String, RepertoirePreviewState>>(emptyMap())
  private val internalMyRepertoires = MutableStateFlow<List<DataRepertoire>>(emptyList())
  private val internalMasterySnapshots =
    MutableStateFlow<Map<String, RepertoireMasterySnapshot>>(emptyMap())
  private val internalUninstallPreviews = MutableStateFlow<Map<String, Int>>(emptyMap())
  private val uninstallsInFlight = mutableSetOf<String>()
  private var loadInFlight = false

  /** Current state of the catalog list. */
  val catalogState: StateFlow<LibraryCatalogState> = internalCatalogState.asStateFlow()

  /** Install state of each catalog repertoire, keyed by id. A missing key means not installed. */
  val installStates: StateFlow<Map<String, RepertoireInstallState>> =
    internalInstallStates.asStateFlow()

  /** Overlap previews keyed by id. A missing key means none was requested. */
  val previewStates: StateFlow<Map<String, RepertoirePreviewState>> =
    internalPreviewStates.asStateFlow()

  /** Moves each uninstall would delete, keyed by id. A missing key means not computed yet. */
  val uninstallPreviews: StateFlow<Map<String, Int>> = internalUninstallPreviews.asStateFlow()

  /** The user's own registered repertoires, for the "My Repertoires" list. */
  val myRepertoires: StateFlow<List<DataRepertoire>> = internalMyRepertoires.asStateFlow()

  /** Mastery snapshot of every registered repertoire, keyed by repertoire id. */
  val masterySnapshots: StateFlow<Map<String, RepertoireMasterySnapshot>> =
    internalMasterySnapshots.asStateFlow()

  init {
    refresh()
    refreshMyRepertoires()
  }

  /** Reloads [myRepertoires] and [masterySnapshots]. */
  fun refreshMyRepertoires() {
    scope.launch { internalMyRepertoires.value = loadMyRepertoires() }
    refreshMasterySnapshots()
  }

  private fun refreshMasterySnapshots() {
    scope.launch { internalMasterySnapshots.value = loadMasterySnapshots() }
  }

  /** Reloads the catalog manifest. Ignored while a load is already in flight. */
  fun refresh() {
    startLoad(loadManifest)
  }

  /** Refetches the catalog from the network and reloads [myRepertoires]. */
  fun forceRefresh() {
    if (startLoad(reloadManifest)) {
      refreshMyRepertoires()
    }
  }

  /** Returns `false` without doing anything when a load is already in flight. */
  private fun startLoad(load: suspend () -> CachedManifestResult): Boolean {
    if (loadInFlight) {
      return false
    }
    loadInFlight = true
    internalCatalogState.value = LibraryCatalogState.Loading
    scope.launch {
      try {
        runLoad(load)
      } finally {
        loadInFlight = false
      }
    }
    return true
  }

  /**
   * Installs [descriptor] and registers it on success. Fails with [InstallError.IdTaken] when one
   * of the user's own repertoires uses the id. Ignored for an authored repertoire. Reinstalling an
   * installed repertoire is allowed and restores moves the user has since removed.
   */
  fun install(descriptor: RepertoireDescriptor) {
    if (descriptor.id in uninstallsInFlight) return
    when (internalInstallStates.value[descriptor.id]) {
      is RepertoireInstallState.Fetching,
      is RepertoireInstallState.Importing,
      is RepertoireInstallState.Authored -> return
      is RepertoireInstallState.Installed,
      is RepertoireInstallState.Failed,
      is RepertoireInstallState.NotInstalled,
      null -> Unit
    }
    setInstallState(descriptor.id, RepertoireInstallState.Fetching(0f))
    scope.launch { runInstall(descriptor) }
  }

  /**
   * Computes the overlap of [descriptor] with the user's graph, publishing it on [previewStates].
   * Ignored while one is loading; otherwise it recomputes, since the graph may have changed.
   */
  fun requestPreview(descriptor: RepertoireDescriptor) {
    if (internalPreviewStates.value[descriptor.id] is RepertoirePreviewState.Loading) {
      return
    }
    setPreviewState(descriptor.id, RepertoirePreviewState.Loading)
    scope.launch { runPreview(descriptor) }
  }

  /** Computes how many moves uninstalling the installed repertoire [id] would delete. */
  fun requestUninstallPreview(id: String) {
    internalUninstallPreviews.value -= id
    scope.launch { internalUninstallPreviews.value += id to previewUninstall(id) }
  }

  /**
   * Uninstalls the repertoire [id]. Ignored for an authored repertoire and while an install or
   * uninstall of it runs. A failed uninstall leaves it installed.
   */
  fun uninstall(id: String) {
    when (internalInstallStates.value[id]) {
      is RepertoireInstallState.Fetching,
      is RepertoireInstallState.Importing,
      is RepertoireInstallState.Authored -> return
      is RepertoireInstallState.Installed,
      is RepertoireInstallState.Failed,
      is RepertoireInstallState.NotInstalled,
      null -> Unit
    }
    if (!uninstallsInFlight.add(id)) return
    scope.launch {
      try {
        uninstallRepertoire(id)
        setInstallState(id, RepertoireInstallState.NotInstalled)
        internalPreviewStates.value -= id
        internalUninstallPreviews.value -= id
        refreshMyRepertoires()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        LOGGER.w(e) { "Uninstall of repertoire $id failed" }
      } finally {
        uninstallsInFlight -= id
      }
    }
  }

  private suspend fun runLoad(load: suspend () -> CachedManifestResult) {
    internalCatalogState.value =
      when (val result = load()) {
        is CachedManifestResult.Fresh -> loaded(result.manifest, isStale = false)
        is CachedManifestResult.Stale -> loaded(result.manifest, isStale = true)
        is CachedManifestResult.NetworkError -> LibraryCatalogState.NetworkError(result.message)
        is CachedManifestResult.HttpError -> LibraryCatalogState.HttpError(result.status)
        is CachedManifestResult.MalformedManifest ->
          LibraryCatalogState.MalformedManifest(result.message)
      }
  }

  /** Builds the loaded state and seeds [installStates] from the session and persisted installs. */
  private suspend fun loaded(
    manifest: RepertoireManifest,
    isStale: Boolean,
  ): LibraryCatalogState.Loaded {
    val previous = internalInstallStates.value
    val authoredIds = loadAuthoredIds()
    internalInstallStates.value =
      manifest.repertoires.associate { descriptor ->
        val prior = previous[descriptor.id]
        descriptor.id to
          when {
            descriptor.id in authoredIds -> RepertoireInstallState.Authored
            prior != null &&
              prior !is RepertoireInstallState.NotInstalled &&
              prior !is RepertoireInstallState.Authored -> prior
            else ->
              when (val version = loadRepertoire(descriptor.id)?.installedVersion) {
                null -> RepertoireInstallState.NotInstalled
                else ->
                  RepertoireInstallState.Installed(
                    summary = null,
                    isOutdated = version < descriptor.version,
                  )
              }
          }
      }
    return LibraryCatalogState.Loaded(manifest.repertoires, isStale)
  }

  private suspend fun runInstall(descriptor: RepertoireDescriptor) {
    val registered = loadRepertoire(descriptor.id)
    if (registered != null && registered.installedVersion == null) {
      fail(descriptor.id, InstallError.IdTaken)
      return
    }
    val moves =
      fetchRepertoire(
        descriptor,
        onProgress = { setInstallState(descriptor.id, RepertoireInstallState.Fetching(it)) },
      ) {
        fail(descriptor.id, it)
      } ?: return
    setInstallState(descriptor.id, RepertoireInstallState.Importing(0f))
    // A reinstall of an already installed repertoire is never counted as a second install of it.
    val isFirstInstall = registered == null
    val summary =
      try {
        val importSummary =
          importMoves(descriptor, moves) {
            setInstallState(descriptor.id, RepertoireInstallState.Importing(it))
          }
        registerInstall(descriptor)
        importSummary
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        LOGGER.w(e) { "Import of repertoire ${descriptor.id} failed" }
        fail(descriptor.id, InstallError.ImportFailed(e.message ?: "Import failed"))
        return
      }
    // Publish Installed before the network call in reportInstall, so the bar never waits on it.
    setInstallState(descriptor.id, RepertoireInstallState.Installed(summary))
    refreshMasterySnapshots()
    if (isFirstInstall) {
      reportInstall(descriptor.id)
    }
  }

  private suspend fun runPreview(descriptor: RepertoireDescriptor) {
    val moves =
      fetchRepertoire(descriptor) {
        setPreviewState(descriptor.id, RepertoirePreviewState.Failed(it))
      } ?: return
    val preview =
      try {
        previewMoves(descriptor, moves)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        LOGGER.w(e) { "Preview of repertoire ${descriptor.id} failed" }
        setPreviewState(
          descriptor.id,
          RepertoirePreviewState.Failed(InstallError.ImportFailed(e.message ?: "Preview failed")),
        )
        return
      }
    setPreviewState(descriptor.id, RepertoirePreviewState.Ready(preview))
  }

  /** Downloads the moves of [descriptor], reporting failures through [onError]. */
  private suspend fun fetchRepertoire(
    descriptor: RepertoireDescriptor,
    onProgress: (Float) -> Unit = {},
    onError: (InstallError) -> Unit,
  ): List<RepertoireMove>? {
    val error =
      when (val result = fetchMoves(descriptor, onProgress)) {
        is CatalogResult.Ok -> return result.value
        is CatalogResult.NetworkError -> InstallError.Network(result.message)
        is CatalogResult.HttpError -> InstallError.Http(result.status)
        is CatalogResult.MalformedRepertoire -> InstallError.MalformedRepertoire(result.message)
        // A moves fetch never reports a malformed manifest; mapped for exhaustiveness.
        is CatalogResult.MalformedManifest -> InstallError.MalformedRepertoire(result.message)
      }
    onError(error)
    return null
  }

  private fun fail(id: String, error: InstallError) {
    setInstallState(id, RepertoireInstallState.Failed(error))
  }

  private fun setInstallState(id: String, state: RepertoireInstallState) {
    internalInstallStates.value = internalInstallStates.value + (id to state)
  }

  private fun setPreviewState(id: String, state: RepertoirePreviewState) {
    internalPreviewStates.value = internalPreviewStates.value + (id to state)
  }
}

/** State of the catalog list. Consumed by Compose. */
sealed class LibraryCatalogState {

  /** The manifest is being loaded. */
  data object Loading : LibraryCatalogState()

  /**
   * The manifest is available. [isStale] is `true` when the network refresh failed and the list
   * comes from a cached manifest past its TTL. [repertoires] may be empty.
   */
  data class Loaded(val repertoires: List<RepertoireDescriptor>, val isStale: Boolean) :
    LibraryCatalogState()

  /** The request failed before an HTTP status was obtained and no cached manifest exists. */
  data class NetworkError(val message: String) : LibraryCatalogState()

  /** The server answered with a non success HTTP [status] and no cached manifest exists. */
  data class HttpError(val status: Int) : LibraryCatalogState()

  /** The downloaded manifest is invalid and no cached manifest exists. */
  data class MalformedManifest(val message: String) : LibraryCatalogState()
}

/** Install lifecycle of one catalog repertoire. Consumed by Compose. */
sealed class RepertoireInstallState {

  /** The repertoire is not installed and no install is running. */
  data object NotInstalled : RepertoireInstallState()

  /** The PGN file is being downloaded. [fraction] is the download's `0f`..`1f` byte progress. */
  data class Fetching(val fraction: Float) : RepertoireInstallState()

  /** The downloaded games are being merged into the graph; [fraction] is the progress. */
  data class Importing(val fraction: Float) : RepertoireInstallState()

  /**
   * The repertoire is installed. [summary] is `null` when the flag was restored from persistence.
   * [isOutdated] is `true` when the catalog lists a newer version.
   */
  data class Installed(val summary: PgnImportSummary?, val isOutdated: Boolean = false) :
    RepertoireInstallState()

  /** The last install attempt failed with [error]. The install may be retried. */
  data class Failed(val error: InstallError) : RepertoireInstallState()

  /** The user published this repertoire from one of their own, so there is nothing to install. */
  data object Authored : RepertoireInstallState()
}

/** On demand overlap of one catalog repertoire against the user's graph. Consumed by Compose. */
sealed class RepertoirePreviewState {

  /** The overlap is being computed (PGN download plus comparison). */
  data object Loading : RepertoirePreviewState()

  /** The overlap was computed: [preview] holds the repertoire size and the moves in common. */
  data class Ready(val preview: PgnImportPreview) : RepertoirePreviewState()

  /** The overlap could not be computed because of [error]. The install button stays usable. */
  data class Failed(val error: InstallError) : RepertoirePreviewState()
}

/** Reason an install attempt failed. */
sealed class InstallError {

  /** The download failed before an HTTP status was obtained. */
  data class Network(val message: String) : InstallError()

  /** The server answered the download with a non success HTTP [status]. */
  data class Http(val status: Int) : InstallError()

  /** The repertoire was downloaded but does not decode or contains no moves. */
  data class MalformedRepertoire(val message: String) : InstallError()

  /** The repertoire decoded but could not be merged into the opening graph. Nothing was written. */
  data class ImportFailed(val message: String) : InstallError()

  /** One of the user's own repertoires already uses the catalog id. Nothing was written. */
  data object IdTaken : InstallError()
}

private val LOGGER = Logger.withTag("RepertoireLibraryViewModel")
