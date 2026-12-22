package proj.memorchess.axl.core.coach

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.sync.SYNC_JSON

class TestCoachKey {

  private val secret = "aZ09_-".padEnd(43, 'x')

  @Test
  fun aWellFormedKeyParses() {
    CoachKey.parseOrNull("mck_$secret") shouldBe CoachKey("mck_$secret")
  }

  @Test
  fun aKeyOfTheWrongShapeIsRefused() {
    CoachKey.parseOrNull("") shouldBe null
    CoachKey.parseOrNull(secret) shouldBe null
    CoachKey.parseOrNull("mck_") shouldBe null
    CoachKey.parseOrNull("mck_" + secret.drop(1)) shouldBe null
    CoachKey.parseOrNull("mck_${secret}x") shouldBe null
    CoachKey.parseOrNull("mck_" + secret.drop(1) + "+") shouldBe null
    CoachKey.parseOrNull("mck_$secret\n") shouldBe null
  }

  @Test
  fun aKeyNeverPrintsItself() {
    val response =
      CoachKeyCreatedResponse(CoachKey("mck_$secret"), Instant.fromEpochSeconds(1_700_000_000))

    (secret in response.toString()) shouldBe false
  }

  @Test
  fun aKeyTravelsAsItsBareValue() {
    SYNC_JSON.encodeToString(CoachKey("mck_$secret")) shouldBe "\"mck_$secret\""
  }
}
