package proj.memorchess.axl.core.data

/**
 * The packed layout of a [PositionKey]: an occupancy bitboard plus one 4 bit code per occupied
 * square, from a1 to h8.
 *
 * Codes 0 to 11 are the pieces `PpNnBbRrQqKk`. Code 12 is a pawn that can be taken en passant, 13
 * and 14 are a white and a black rook that keeps its castling right, and 15 is the black king when
 * black is to move. A key holds the codes in two words: `pieces0` has code bytes 0 to 7 and
 * `pieces1` code bytes 8 to 15, each big-endian. Byte `i` holds code `2i` in its low nibble and code
 * `2i + 1` in its high nibble. Unused nibbles are zero. Every key satisfies the invariants
 * [fromCodes] checks.
 */
internal object PackedPosition {

  /** The bytes of [key]: the occupancy, big-endian, then the used code bytes. */
  fun toBytes(key: PositionKey): ByteArray {
    val bytes = ByteArray(OCCUPANCY_BYTES + codeBytes(key.occupancy.countOneBits()))
    for (i in bytes.indices) bytes[i] = key.byteAt(i)
    return bytes
  }

  /** The cropped FEN of [key]: board, side to move, castling rights, and en passant square. */
  fun toFen(key: PositionKey): String {
    val codes = key.codes()
    return buildString {
      for (rank in 7 downTo 0) {
        appendRank(codes, rank)
        if (rank > 0) append('/')
      }
      append(if (BLACK_KING_TO_MOVE in codes) " b " else " w ")
      val castling = buildString {
        if (codes[H1] == CASTLING_WHITE_ROOK) append('K')
        if (codes[A1] == CASTLING_WHITE_ROOK) append('Q')
        if (codes[H8] == CASTLING_BLACK_ROOK) append('k')
        if (codes[A8] == CASTLING_BLACK_ROOK) append('q')
      }
      append(castling.ifEmpty { "-" })
      val pawn = codes.indexOf(EN_PASSANT_PAWN)
      if (pawn >= 0) {
        val target = if (pawn < RANK_5) pawn - 8 else pawn + 8
        append(' ').append('a' + target % 8).append(target / 8 + 1)
      }
    }
  }

  /** The code on each square, or [EMPTY] when it holds no piece. */
  private fun PositionKey.codes(): IntArray {
    val codes = IntArray(64) { EMPTY }
    var nibble = 0
    for (square in 0 until 64) {
      if (occupancy and (1L shl square) != 0L) codes[square] = codeAt(nibble++)
    }
    return codes
  }

  private fun PositionKey.codeAt(nibble: Int): Int {
    val byte = byteAt(OCCUPANCY_BYTES + nibble / 2).toInt()
    return (if (nibble % 2 == 0) byte else byte shr 4) and 0x0F
  }

  private fun PositionKey.byteAt(index: Int): Byte {
    val word =
      when {
        index < OCCUPANCY_BYTES -> occupancy
        index < 2 * OCCUPANCY_BYTES -> pieces0
        else -> pieces1
      }
    return (word ushr (56 - 8 * (index % OCCUPANCY_BYTES))).toByte()
  }

  private fun StringBuilder.appendRank(codes: IntArray, rank: Int) {
    var empty = 0
    for (file in 0 until 8) {
      val square = rank * 8 + file
      val code = codes[square]
      if (code == EMPTY) {
        empty++
        continue
      }
      if (empty > 0) append(empty)
      empty = 0
      append(pieceChar(square, code))
    }
    if (empty > 0) append(empty)
  }

  private fun pieceChar(square: Int, code: Int): Char =
    when (code) {
      EN_PASSANT_PAWN -> if (square < RANK_5) 'P' else 'p'
      CASTLING_WHITE_ROOK -> 'R'
      CASTLING_BLACK_ROOK -> 'r'
      BLACK_KING_TO_MOVE -> 'k'
      else -> PIECE_CHARS[code]
    }


    /** The position [fen] describes, full or cropped, or `null` when it is not a valid position. */
    fun parseFen(fen: String): PositionKey? {
      val fields = fen.split(' ').filter { it.isNotEmpty() }
      if (fields.size !in 3..6) return null
      if (fields.drop(4).any { field -> field.any { it !in '0'..'9' } }) return null
      val codes = parseBoard(fields[0]) ?: return null
      val blackToMove =
        when (fields[1]) {
          "w" -> false
          "b" -> true
          else -> return null
        }
      if (!applyCastling(codes, fields[2])) return null
      if (fields.size >= 4 && !applyEnPassant(codes, fields[3], blackToMove)) return null
      if (blackToMove) {
        val king = codes.indexOf(BLACK_KING)
        if (king < 0) return null
        codes[king] = BLACK_KING_TO_MOVE
      }
      return fromCodes(codes)
    }

    /** The position these bytes hold, or `null` when they break a layout or chess invariant. */
    fun fromBytes(bytes: ByteArray): PositionKey? {
      if (bytes.size < OCCUPANCY_BYTES) return null
      var occupancy = 0L
      for (i in 0 until OCCUPANCY_BYTES) occupancy = (occupancy shl 8) or (bytes[i].toLong() and 0xFF)
      val count = occupancy.countOneBits()
      if (count > MAX_PIECES || bytes.size != OCCUPANCY_BYTES + codeBytes(count)) return null
      if (count % 2 == 1 && bytes.last().toInt() and 0xF0 != 0) return null
      val codes = IntArray(64) { EMPTY }
      var nibble = 0
      for (square in 0 until 64) {
        if (occupancy and (1L shl square) == 0L) continue
        val byte = bytes[OCCUPANCY_BYTES + nibble / 2].toInt()
        codes[square] = (if (nibble % 2 == 0) byte else byte shr 4) and 0x0F
        nibble++
      }
      return fromCodes(codes)
    }

    /**
     * Packs [codes], one per square, or returns `null` when they break an invariant. Each side has
     * exactly one king, the board holds at most 32 pieces, a castling rook stands on its corner, and
     * at most one en passant pawn stands on its rank next to a pawn that can take it.
     */
    private fun fromCodes(codes: IntArray): PositionKey? {
      var count = 0
      var whiteKings = 0
      var blackKings = 0
      var enPassantPawns = 0
      for (square in 0 until 64) {
        when (codes[square]) {
          EMPTY -> continue
          WHITE_KING -> whiteKings++
          BLACK_KING,
          BLACK_KING_TO_MOVE -> blackKings++
          CASTLING_WHITE_ROOK -> if (square != A1 && square != H1) return null
          CASTLING_BLACK_ROOK -> if (square != A8 && square != H8) return null
          EN_PASSANT_PAWN -> enPassantPawns++
        }
        count++
      }
      if (count > MAX_PIECES || whiteKings != 1 || blackKings != 1 || enPassantPawns > 1) return null
      val pawn = codes.indexOf(EN_PASSANT_PAWN)
      if (pawn >= 0 && !isTakeable(codes, pawn, BLACK_KING_TO_MOVE in codes)) return null
      return pack(codes)
    }

    /** Whether an en passant pawn on [pawn] stands on its rank next to a pawn that can take it. */
    private fun isTakeable(codes: IntArray, pawn: Int, blackToMove: Boolean): Boolean {
      val rankStart = if (blackToMove) RANK_4 else RANK_5
      if (pawn !in rankStart until rankStart + 8) return false
      val taker = if (blackToMove) BLACK_PAWN else WHITE_PAWN
      val file = pawn % 8
      return (file > 0 && codes[pawn - 1] == taker) || (file < 7 && codes[pawn + 1] == taker)
    }

    private fun pack(codes: IntArray): PositionKey {
      var occupancy = 0L
      val words = LongArray(2)
      var nibble = 0
      for (square in 0 until 64) {
        val code = codes[square]
        if (code == EMPTY) continue
        occupancy = occupancy or (1L shl square)
        val byte = nibble / 2
        val shift = 56 - 8 * (byte % OCCUPANCY_BYTES) + 4 * (nibble % 2)
        words[byte / OCCUPANCY_BYTES] = words[byte / OCCUPANCY_BYTES] or (code.toLong() shl shift)
        nibble++
      }
      return PositionKey(occupancy, words[0], words[1])
    }

    private fun parseBoard(board: String): IntArray? {
      val ranks = board.split('/')
      if (ranks.size != 8) return null
      val codes = IntArray(64) { EMPTY }
      for ((index, rank) in ranks.withIndex()) {
        val rankStart = (7 - index) * 8
        var file = 0
        for (c in rank) {
          if (c in '1'..'8') {
            file += c - '0'
          } else {
            val code = PIECE_CHARS.indexOf(c)
            if (code < 0 || file > 7) return null
            codes[rankStart + file] = code
            file++
          }
        }
        if (file != 8) return null
      }
      return codes
    }

    /** Marks the rook of each right in [castling], dropping a right whose rook is not there. */
    private fun applyCastling(codes: IntArray, castling: String): Boolean {
      if (castling == "-") return true
      if (castling.isEmpty() || castling.toSet().size != castling.length) return false
      for (right in castling) {
        val (square, rook, marked) =
          when (right) {
            'K' -> Triple(H1, WHITE_ROOK, CASTLING_WHITE_ROOK)
            'Q' -> Triple(A1, WHITE_ROOK, CASTLING_WHITE_ROOK)
            'k' -> Triple(H8, BLACK_ROOK, CASTLING_BLACK_ROOK)
            'q' -> Triple(A8, BLACK_ROOK, CASTLING_BLACK_ROOK)
            else -> return false
          }
        if (codes[square] == rook) codes[square] = marked
      }
      return true
    }

    /** Marks the pushed pawn of [target] when a pawn can take it, dropping the square otherwise. */
    private fun applyEnPassant(codes: IntArray, target: String, blackToMove: Boolean): Boolean {
      if (target == "-") return true
      if (target.length != 2 || target[0] !in 'a'..'h' || target[1] !in '1'..'8') return false
      val file = target[0] - 'a'
      val expectedRank = if (blackToMove) '3' else '6'
      if (target[1] != expectedRank) return true
      val pawn = if (blackToMove) RANK_4 + file else RANK_5 + file
      val pushed = if (blackToMove) WHITE_PAWN else BLACK_PAWN
      if (codes[pawn] != pushed) return true
      codes[pawn] = EN_PASSANT_PAWN
      if (!isTakeable(codes, pawn, blackToMove)) codes[pawn] = pushed
      return true
    }

    private fun codeBytes(count: Int): Int = (count + 1) / 2

    private const val OCCUPANCY_BYTES = 8
    private const val MAX_PIECES = 32
    private const val EMPTY = -1
    private const val PIECE_CHARS = "PpNnBbRrQqKk"
    private const val WHITE_PAWN = 0
    private const val BLACK_PAWN = 1
    private const val WHITE_ROOK = 6
    private const val BLACK_ROOK = 7
    private const val WHITE_KING = 10
    private const val BLACK_KING = 11
    private const val EN_PASSANT_PAWN = 12
    private const val CASTLING_WHITE_ROOK = 13
    private const val CASTLING_BLACK_ROOK = 14
    private const val BLACK_KING_TO_MOVE = 15
    private const val A1 = 0
    private const val H1 = 7
    private const val A8 = 56
    private const val H8 = 63
    private const val RANK_4 = 24
    private const val RANK_5 = 32
}
