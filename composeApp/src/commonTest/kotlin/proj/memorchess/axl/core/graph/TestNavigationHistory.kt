package proj.memorchess.axl.core.graph

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import proj.memorchess.axl.core.data.PositionKey
import proj.memorchess.axl.testpositions.TestPositions.AFTER_D4_D5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5_NF3
import proj.memorchess.axl.testpositions.TestPositions.START

class TestNavigationHistory {

  private val instant = Instant.parse("2026-01-01T00:00:00Z")
  private val startPos = START
  private val posA = AFTER_E4
  private val posB = AFTER_E4_E5
  private val moveToA =
    Edge(
      from = startPos,
      move = "e4",
      to = posA,
      isGood = true,
      createdAt = instant,
      updatedAt = instant,
      holdStamp = null,
    )
  private val moveToB =
    Edge(
      from = posA,
      move = "e5",
      to = posB,
      isGood = true,
      createdAt = instant,
      updatedAt = instant,
      holdStamp = null,
    )

  @Test
  fun pushThenBackReturnsOriginalPosition() {
    val nav = NavigationHistory(startPos)
    nav.push(moveToA, posA)
    val result = nav.back()
    assertNotNull(result)
    assertEquals(startPos, nav.current)
  }

  @Test
  fun backOnEmptyReturnsNull() {
    val nav = NavigationHistory(startPos)
    assertNull(nav.back())
    assertEquals(startPos, nav.current)
  }

  @Test
  fun pushThenBackThenForwardReturnsPushedPosition() {
    val nav = NavigationHistory(startPos)
    nav.push(moveToA, posA)
    nav.back()
    val result = nav.forward()
    assertNotNull(result)
    assertEquals(moveToA, result.first)
    assertEquals(posA, result.second)
    assertEquals(posA, nav.current)
  }

  @Test
  fun forwardOnEmptyReturnsNull() {
    val nav = NavigationHistory(startPos)
    assertNull(nav.forward())
  }

  @Test
  fun pushClearsForwardStack() {
    val nav = NavigationHistory(startPos)
    nav.push(moveToA, posA)
    nav.back()
    // Push a different move — should clear forward stack
    val posC = AFTER_E4_E5_NF3
    val moveToC =
      Edge(
        from = startPos,
        move = "d4",
        to = posC,
        isGood = true,
        createdAt = instant,
        updatedAt = instant,
        holdStamp = null,
      )
    nav.push(moveToC, posC)
    assertNull(nav.forward())
  }

  @Test
  fun resetClearsBothStacks() {
    val nav = NavigationHistory(startPos)
    nav.push(moveToA, posA)
    nav.push(moveToB, posB)
    nav.back()
    val newStart = AFTER_D4_D5
    nav.reset(newStart)
    assertEquals(newStart, nav.current)
    assertNull(nav.back())
    assertNull(nav.forward())
    assertNull(nav.arrivedVia)
  }

  @Test
  fun depthTracksBackStackSize() {
    val nav = NavigationHistory(startPos)
    assertEquals(0, nav.depth)
    nav.push(moveToA, posA)
    assertEquals(1, nav.depth)
    nav.push(moveToB, posB)
    assertEquals(2, nav.depth)
    nav.back()
    assertEquals(1, nav.depth)
  }

  @Test
  fun arrivedViaUpdatedCorrectly() {
    val nav = NavigationHistory(startPos)
    assertNull(nav.arrivedVia)
    nav.push(moveToA, posA)
    assertEquals(moveToA, nav.arrivedVia)
    nav.push(moveToB, posB)
    assertEquals(moveToB, nav.arrivedVia)
    nav.back()
    assertEquals(moveToA, nav.arrivedVia)
    nav.back()
    assertNull(nav.arrivedVia)
  }

  @Test
  fun backToRootThenForwardToEndRestoresLine() {
    val nav = NavigationHistory(startPos)
    nav.push(moveToA, posA)
    nav.push(moveToB, posB)

    val wentBack = nav.backToRoot()

    assertTrue(wentBack)
    assertEquals(startPos, nav.current)
    assertEquals(0, nav.depth)
    assertNull(nav.arrivedVia)

    val wentForward = nav.forwardToEnd()

    assertTrue(wentForward)
    assertEquals(posB, nav.current)
    assertEquals(2, nav.depth)
    assertEquals(moveToB, nav.arrivedVia)
  }

  @Test
  fun backToRootAtRootReturnsFalse() {
    val nav = NavigationHistory(startPos)

    val moved = nav.backToRoot()

    assertFalse(moved)
    assertEquals(startPos, nav.current)
  }

  @Test
  fun forwardToEndWithoutForwardHistoryReturnsFalse() {
    val nav = NavigationHistory(startPos)
    nav.push(moveToA, posA)

    val moved = nav.forwardToEnd()

    assertFalse(moved)
    assertEquals(posA, nav.current)
  }

  @Test
  fun getBackPathReturnsCorrectPath() {
    val nav = NavigationHistory(startPos)
    nav.push(moveToA, posA)
    nav.push(moveToB, posB)
    val path = nav.getBackPath()
    assertEquals(2, path.size)
    assertEquals(startPos to moveToA, path[0])
    assertEquals(posA to moveToB, path[1])
  }
}
