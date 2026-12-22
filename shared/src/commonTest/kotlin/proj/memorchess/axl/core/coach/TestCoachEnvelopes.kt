package proj.memorchess.axl.core.coach

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.sync.SYNC_JSON

class TestCoachEnvelopes {

  @Test
  fun aRequestThatDoesNotSayOtherwiseOnlyPreviewsAndRefusesConflicts() {
    val request =
      SYNC_JSON.decodeFromString<CoachAddLinesRequest>(
        """{"repertoire":"Vienna","side":"white","pgn":"1. e4"}""",
      )

    request shouldBe
      CoachAddLinesRequest(
        "Vienna",
        RepertoireColor.WHITE,
        "1. e4",
        CoachAddMode.PREVIEW,
        CoachConflictPolicy.REFUSE,
      )
  }

  @Test
  fun modesAndPoliciesTravelInLowerCase() {
    val request =
      CoachAddLinesRequest(
        "Vienna",
        RepertoireColor.BLACK,
        "1. e4",
        CoachAddMode.SAVE,
        CoachConflictPolicy.KEEP_BOTH,
      )

    val json = SYNC_JSON.parseToJsonElement(SYNC_JSON.encodeToString(request)).jsonObject

    json.getValue("mode").jsonPrimitive.content shouldBe "save"
    json.getValue("onConflict").jsonPrimitive.content shouldBe "keep_both"
  }

  @Test
  fun outcomesTravelInLowerCase() {
    CoachAddOutcome.entries.map { SYNC_JSON.encodeToString(it) } shouldBe
      listOf("\"preview\"", "\"saved\"", "\"refused\"")
  }
}
