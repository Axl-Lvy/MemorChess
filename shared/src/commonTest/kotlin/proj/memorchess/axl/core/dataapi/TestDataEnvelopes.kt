package proj.memorchess.axl.core.dataapi

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.sync.SYNC_JSON

class TestDataEnvelopes {

  @Test
  fun aRequestThatDoesNotSayOtherwiseOnlyPreviewsAndRefusesConflicts() {
    val request =
      SYNC_JSON.decodeFromString<AddLinesRequest>(
        """{"repertoire":"Vienna","side":"white","pgn":"1. e4"}""",
      )

    request shouldBe
      AddLinesRequest(
        "Vienna",
        RepertoireColor.WHITE,
        "1. e4",
        AddLinesMode.PREVIEW,
        LineConflictPolicy.REFUSE,
      )
  }

  @Test
  fun modesAndPoliciesTravelInLowerCase() {
    val request =
      AddLinesRequest(
        "Vienna",
        RepertoireColor.BLACK,
        "1. e4",
        AddLinesMode.SAVE,
        LineConflictPolicy.KEEP_BOTH,
      )

    val json = SYNC_JSON.parseToJsonElement(SYNC_JSON.encodeToString(request)).jsonObject

    json.getValue("mode").jsonPrimitive.content shouldBe "save"
    json.getValue("onConflict").jsonPrimitive.content shouldBe "keep_both"
  }

  @Test
  fun outcomesTravelInLowerCase() {
    AddLinesOutcome.entries.map { SYNC_JSON.encodeToString(it) } shouldBe
      listOf("\"preview\"", "\"saved\"", "\"refused\"")
  }
}
