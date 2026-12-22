package proj.memorchess.axl.server.coach

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import proj.memorchess.axl.core.coach.CoachAddLinesRequest
import proj.memorchess.axl.core.coach.CoachAddLinesResponse
import proj.memorchess.axl.core.coach.CoachAddMode
import proj.memorchess.axl.core.coach.CoachAddOutcome
import proj.memorchess.axl.core.coach.CoachConflict
import proj.memorchess.axl.core.coach.CoachConflictPolicy
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.data.repertoire.RepertoirePublishLimits
import proj.memorchess.axl.core.data.repertoire.slugify
import proj.memorchess.axl.core.engine.Player
import proj.memorchess.axl.core.pgn.PgnImportException
import proj.memorchess.axl.core.pgn.PgnMovePlanner
import proj.memorchess.axl.core.pgn.PgnParseException
import proj.memorchess.axl.core.pgn.PgnParser
import proj.memorchess.axl.core.pgn.PlannedMove
import proj.memorchess.axl.core.pgn.formatMoveText
import proj.memorchess.axl.core.scheduling.CardPhase
import proj.memorchess.axl.core.sync.DeviceId
import proj.memorchess.axl.core.sync.DeviceSeq
import proj.memorchess.axl.core.sync.EdgeRepertoireTagSyncRow
import proj.memorchess.axl.core.sync.EdgeSyncRow
import proj.memorchess.axl.core.sync.NodeSyncRow
import proj.memorchess.axl.core.sync.RepertoireSyncRow
import proj.memorchess.axl.core.sync.SyncRow
import proj.memorchess.axl.server.sync.UserRows

/** Largest PGN accepted, which also bounds how deep its parse can recurse. */
internal const val MAX_COACH_PGN_LENGTH: Int = 20_000

/** The requested lines cannot be added to any state of the account. */
internal class InvalidLinesException(message: String) : Exception(message)

/**
 * Stamp of a position the server has never seen. A device may hold reviews of it that it has not
 * pushed yet, and its row must win.
 */
private val LOSES_TO_ANY_DEVICE = Instant.fromEpochSeconds(0)

/**
 * One request to add lines, already checked for everything that does not depend on the account.
 *
 * It never writes a row for a live position, so no review state is ever replaced.
 *
 * @throws InvalidLinesException the name, the PGN or one of its moves is not valid.
 */
internal class LineAddition(private val request: CoachAddLinesRequest, private val now: Instant) {

  private val repertoireId: String = slugify(request.repertoire)

  private val planned: List<PlannedMove>

  /** Stamps every row of this request. A fresh id, so a later write is always ordered by time. */
  private val origin = DeviceId.random()

  init {
    if (repertoireId.isEmpty()) {
      throw InvalidLinesException("the repertoire name needs a letter or a digit")
    }
    if (request.repertoire.length > RepertoirePublishLimits.MAX_TITLE_LENGTH) {
      throw InvalidLinesException(
        "the repertoire name exceeds ${RepertoirePublishLimits.MAX_TITLE_LENGTH} characters",
      )
    }
    planned = request.plannedMoves()
  }

  /** The rows to write for an account that holds [rows], and the answer to the request. */
  fun plan(rows: UserRows): Pair<UserRows, CoachAddLinesResponse> {
    val live = rows.repertoires.firstOrNull { it.id == repertoireId && !it.isDeleted }
    live?.let(::checkAccepts)
    val graph = StoredGraph(rows)
    val markingBefore = planned.associateWith { graph.moves[it.ends]?.marking }
    val added = planned.filter { markingBefore[it] == null }
    val promoted = planned.filter {
      it.move.marking == MoveMarking.TO_REMEMBER && markingBefore[it] == MoveMarking.TO_COUNTER
    }
    val conflicts = (added + promoted).mapNotNull { conflictOf(it, graph) }
    val outcome =
      when {
        request.mode == CoachAddMode.PREVIEW -> CoachAddOutcome.PREVIEW
        conflicts.isNotEmpty() && request.onConflict == CoachConflictPolicy.REFUSE ->
          CoachAddOutcome.REFUSED
        else -> CoachAddOutcome.SAVED
      }
    val response =
      CoachAddLinesResponse(
        outcome = outcome,
        repertoireId = repertoireId,
        added = added.map { formatMoveText(it.line) },
        promoted = promoted.map { formatMoveText(it.line) },
        alreadyKnown = planned.size - added.size - promoted.size,
        conflicts = conflicts,
      )
    val written =
      if (outcome == CoachAddOutcome.SAVED) rowsToWrite(rows, graph, promoted.toSet())
      else UserRows(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    return written to response
  }

  private fun checkAccepts(repertoire: RepertoireSyncRow) {
    if (repertoire.installedVersion != null) {
      throw InvalidLinesException(
        "'${repertoire.name}' is installed from the catalog, choose another repertoire name",
      )
    }
    val color = repertoire.color
    if (color != null && color != request.side) {
      throw InvalidLinesException("'${repertoire.name}' is a ${color.name.lowercase()} repertoire")
    }
  }

  private fun conflictOf(planned: PlannedMove, graph: StoredGraph): CoachConflict? {
    if (planned.move.marking != MoveMarking.TO_REMEMBER) return null
    val stored = graph.answersAt(planned.move.from).map { it.san }
    val requested =
      this.planned.map { it.move }.filter { it.from == planned.move.from }.map { it.move }
    val others = (stored + requested).distinct() - planned.move.move
    return if (others.isEmpty()) null else CoachConflict(formatMoveText(planned.line), others)
  }

  private fun rowsToWrite(
    rows: UserRows,
    graph: StoredGraph,
    promoted: Set<PlannedMove>,
  ): UserRows {
    val nodes = rows.nodes.associateBy { it.positionKey }
    val edges = rows.edges.associateBy { MoveEnds(it.origin, it.destination) }
    val tags =
      rows.tags
        .filter { it.repertoireId == repertoireId }
        .associateBy { MoveEnds(it.origin, it.destination) }
    val repertoire = rows.repertoires.firstOrNull { it.id == repertoireId }
    return UserRows(
      nodes =
        planned
          .flatMap { listOf(it.move.from, it.move.to) }
          .distinct()
          .filter { nodes[it]?.isDeleted != false }
          .map { newNode(it, nodes[it]) },
      edges =
        planned
          .filter { it in promoted || it.ends !in graph.holds }
          .map { hold(it, graph, edges[it.ends]) },
      settings = emptyList(),
      repertoires =
        if (repertoire?.isDeleted == false) emptyList() else listOf(newRepertoire(repertoire)),
      tags = planned.filter { tags[it.ends]?.isDeleted != false }.map { tag(it, tags[it.ends]) },
    )
  }

  private fun newNode(position: PositionKey, tombstone: NodeSyncRow?) =
    NodeSyncRow(
      positionKey = position,
      dueDate = now,
      lastReview = null,
      firstReview = null,
      stability = 0.0,
      difficulty = 0.0,
      reps = 0,
      lapses = 0,
      phase = CardPhase.NEW.name,
      step = 0,
      isDeleted = false,
      updatedAt = if (tombstone == null) LOSES_TO_ANY_DEVICE else after(tombstone),
      originDevice = origin,
      deviceSeq = FIRST_SEQ,
    )

  /** A manual hold on [planned]. A move only an installed repertoire holds keeps its marking. */
  private fun hold(planned: PlannedMove, graph: StoredGraph, previous: EdgeSyncRow?): EdgeSyncRow {
    val requested = planned.move.marking
    return EdgeSyncRow(
      origin = planned.move.from,
      destination = planned.move.to,
      move = planned.move.move,
      marking =
        if (requested == MoveMarking.TO_REMEMBER) requested
        else graph.moves[planned.ends]?.marking ?: requested,
      isDeleted = false,
      updatedAt = after(previous),
      originDevice = origin,
      deviceSeq = FIRST_SEQ,
    )
  }

  private fun tag(planned: PlannedMove, previous: EdgeRepertoireTagSyncRow?) =
    EdgeRepertoireTagSyncRow(
      origin = planned.move.from,
      destination = planned.move.to,
      repertoireId = repertoireId,
      move = planned.move.move,
      isDeleted = false,
      updatedAt = after(previous),
      originDevice = origin,
      deviceSeq = FIRST_SEQ,
    )

  private fun newRepertoire(previous: RepertoireSyncRow?) =
    RepertoireSyncRow(
      id = repertoireId,
      name = request.repertoire.trim(),
      color = request.side,
      isDeleted = false,
      updatedAt = after(previous),
      originDevice = origin,
      deviceSeq = FIRST_SEQ,
    )

  /** The time of this request, or just after [previous] when a fast clock stamped it later. */
  private fun after(previous: SyncRow?): Instant =
    if (previous == null) now else maxOf(now, previous.updatedAt + 1.milliseconds)
}

private val FIRST_SEQ = DeviceSeq(1)

private val PlannedMove.ends: MoveEnds
  get() = MoveEnds(move.from, move.to)

private fun CoachAddLinesRequest.plannedMoves(): List<PlannedMove> {
  if (pgn.length > MAX_COACH_PGN_LENGTH) {
    throw InvalidLinesException("the PGN exceeds $MAX_COACH_PGN_LENGTH characters")
  }
  val planned =
    try {
      val games = PgnParser.parse(pgn)
      if (games.any { "FEN" in it.headers }) {
        throw InvalidLinesException("the lines must begin at the start position")
      }
      PgnMovePlanner.plan(games, side.toPlayer())
    } catch (e: PgnParseException) {
      throw InvalidLinesException(e.message ?: "the PGN is malformed")
    } catch (e: PgnImportException) {
      throw InvalidLinesException(e.message ?: "the PGN has an illegal move")
    }
  if (planned.isEmpty()) throw InvalidLinesException("the PGN has no move")
  return planned
}

private fun RepertoireColor.toPlayer(): Player =
  when (this) {
    RepertoireColor.WHITE -> Player.WHITE
    RepertoireColor.BLACK -> Player.BLACK
  }
