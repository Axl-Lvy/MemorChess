package proj.memorchess.axl.core.data.repertoire

import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import proj.memorchess.axl.core.pgn.IllegalPgnMoveException
import proj.memorchess.axl.core.pgn.PgnGame
import proj.memorchess.axl.core.pgn.PgnImportException
import proj.memorchess.axl.core.pgn.PgnImportPreview
import proj.memorchess.axl.core.pgn.PgnParseException
import proj.memorchess.axl.core.pgn.PgnParser
import proj.memorchess.axl.core.pgn.firstLine

/** Outcome of a [RepertoireCreationViewModel.create] or [RepertoireCreationViewModel.fork] call. */
sealed interface CreationState {
  /** Nothing submitted yet, or the dialog was reset for a fresh attempt. */
  data object Idle : CreationState

  /** A create or fork is running. */
  data object Working : CreationState

  /** The attempt failed with [error]; nothing was written. */
  data class Failed(val error: CreationError) : CreationState

  /** The repertoire was created (or forked) under [repertoireId]. */
  data class Done(val repertoireId: String) : CreationState
}

/** Why a create or fork attempt failed. */
sealed interface CreationError {
  /** The given name is blank, or slugifies to nothing usable as an id. */
  data object BlankName : CreationError

  /** The slugified id is already registered. */
  data object DuplicateId : CreationError

  /** The pasted PGN could not be parsed or imported; [reason] is the underlying message. */
  data class InvalidPgn(val reason: String) : CreationError
}

/** What the create dialog knows about the PGN text that the user pasted. */
sealed interface PgnCheckState {
  /** No PGN text, or only whitespace. */
  data object Empty : PgnCheckState

  /** The text is being parsed and previewed. */
  data object Checking : PgnCheckState

  /**
   * The PGN imports cleanly.
   *
   * @property games Number of games in the PGN.
   * @property preview Moves the import adds and moves the user already holds.
   * @property firstLine Mainline of the first game, from its first move.
   */
  data class Ready(val games: Int, val preview: PgnImportPreview, val firstLine: List<String>) :
    PgnCheckState

  /** The text is not valid PGN, with the position of the first error. */
  data class Unreadable(val message: String, val line: Int, val column: Int) : PgnCheckState

  /**
   * The PGN parses but game [game] has an illegal move [san] at [ply].
   *
   * @property games Number of games in the PGN.
   * @property line The moves from the start position to the illegal move, which comes last.
   */
  data class IllegalMove(
    val games: Int,
    val game: Int,
    val ply: Int,
    val san: String,
    val line: List<String>,
  ) : PgnCheckState
}

/**
 * Drives the create and fork repertoire dialogs. The repertoire is registered only after an
 * optional PGN import succeeds, so a bad paste leaves nothing behind.
 *
 * @param scope Scope tied to the dialog's lifecycle.
 */
class RepertoireCreationViewModel(
  private val existingIds: suspend () -> Set<String>,
  private val registerRepertoire:
    suspend (id: String, name: String, color: RepertoireColor?) -> Unit,
  private val importGames:
    suspend (repertoireId: String, color: RepertoireColor?, games: List<PgnGame>) -> Unit,
  private val forkRepertoire:
    suspend (sourceId: String, newId: String, newName: String, color: RepertoireColor?) -> Unit,
  private val previewGames:
    suspend (color: RepertoireColor?, games: List<PgnGame>) -> PgnImportPreview,
  private val scope: CoroutineScope,
  private val checkContext: CoroutineContext = Dispatchers.Default,
) {

  private val internalState = MutableStateFlow<CreationState>(CreationState.Idle)

  /** Current lifecycle state of the last [create] or [fork] call. */
  val state: StateFlow<CreationState> = internalState.asStateFlow()

  private val internalPgnState = MutableStateFlow<PgnCheckState>(PgnCheckState.Empty)
  private var checkJob: Job? = null

  /** What the last [checkPgn] call found out about the pasted text. */
  val pgnState: StateFlow<PgnCheckState> = internalPgnState.asStateFlow()

  /** Resets to [CreationState.Idle] and an empty PGN check, for a dialog that is reopened. */
  fun reset() {
    checkJob?.cancel()
    internalState.value = CreationState.Idle
    internalPgnState.value = PgnCheckState.Empty
  }

  /** Parses and previews [text] for a repertoire of [color]. A new call cancels the running one. */
  fun checkPgn(text: String, color: RepertoireColor?) {
    checkJob?.cancel()
    if (text.isBlank()) {
      internalPgnState.value = PgnCheckState.Empty
      return
    }
    internalPgnState.value = PgnCheckState.Checking
    checkJob = scope.launch {
      internalPgnState.value = withContext(checkContext) { runCheck(text, color) }
    }
  }

  private suspend fun runCheck(text: String, color: RepertoireColor?): PgnCheckState {
    val games =
      try {
        PgnParser.parse(text)
      } catch (e: PgnParseException) {
        return PgnCheckState.Unreadable(e.message.orEmpty(), e.line, e.column)
      }
    return try {
      PgnCheckState.Ready(
        games = games.size,
        preview = previewGames(color, games),
        firstLine = games.firstOrNull()?.firstLine().orEmpty(),
      )
    } catch (e: IllegalPgnMoveException) {
      PgnCheckState.IllegalMove(games.size, e.game, e.ply, e.san, e.line)
    }
  }

  /** Creates a repertoire named [name], optionally seeded from the pasted [pgnText]. */
  fun create(name: String, color: RepertoireColor?, pgnText: String) {
    internalState.value = CreationState.Working
    scope.launch { runCreate(name, color, pgnText) }
  }

  /** Forks [sourceId] into a new repertoire named [newName] in [color]. */
  fun fork(sourceId: String, newName: String, color: RepertoireColor?) {
    internalState.value = CreationState.Working
    scope.launch { runFork(sourceId, newName, color) }
  }

  private suspend fun runCreate(name: String, color: RepertoireColor?, pgnText: String) {
    val id = validatedSlug(name) ?: return
    val trimmedPgn = pgnText.trim()
    if (trimmedPgn.isNotEmpty()) {
      val games =
        try {
          PgnParser.parse(trimmedPgn)
        } catch (e: PgnParseException) {
          fail(e.message)
          return
        }
      try {
        importGames(id, color, games)
      } catch (e: PgnImportException) {
        fail(e.message)
        return
      }
    }
    registerRepertoire(id, name.trim(), color)
    internalState.value = CreationState.Done(id)
  }

  private suspend fun runFork(sourceId: String, newName: String, color: RepertoireColor?) {
    val id = validatedSlug(newName) ?: return
    forkRepertoire(sourceId, id, newName.trim(), color)
    internalState.value = CreationState.Done(id)
  }

  private fun fail(reason: String?) {
    internalState.value = CreationState.Failed(CreationError.InvalidPgn(reason.orEmpty()))
  }

  /** A fresh id for [name], or `null` after setting [CreationState.Failed] when it is unusable. */
  private suspend fun validatedSlug(name: String): String? {
    val trimmed = name.trim()
    val id = slugify(trimmed)
    if (id.isEmpty()) {
      internalState.value = CreationState.Failed(CreationError.BlankName)
      return null
    }
    if (id in existingIds()) {
      internalState.value = CreationState.Failed(CreationError.DuplicateId)
      return null
    }
    return id
  }
}
