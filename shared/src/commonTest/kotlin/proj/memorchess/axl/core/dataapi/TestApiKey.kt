package proj.memorchess.axl.core.dataapi

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlin.time.Instant
import proj.memorchess.axl.core.sync.SYNC_JSON

class TestApiKey {

  private val secret = "aZ09_-".padEnd(43, 'x')

  @Test
  fun aWellFormedKeyParses() {
    ApiKey.parseOrNull("mck_$secret") shouldBe ApiKey("mck_$secret")
  }

  @Test
  fun aKeyOfTheWrongShapeIsRefused() {
    ApiKey.parseOrNull("") shouldBe null
    ApiKey.parseOrNull(secret) shouldBe null
    ApiKey.parseOrNull("mck_") shouldBe null
    ApiKey.parseOrNull("mck_" + secret.drop(1)) shouldBe null
    ApiKey.parseOrNull("mck_${secret}x") shouldBe null
    ApiKey.parseOrNull("mck_" + secret.drop(1) + "+") shouldBe null
    ApiKey.parseOrNull("mck_$secret\n") shouldBe null
  }

  @Test
  fun aKeyNeverPrintsItself() {
    val response =
      ApiKeyCreatedResponse(ApiKey("mck_$secret"), Instant.fromEpochSeconds(1_700_000_000))

    (secret in response.toString()) shouldBe false
  }

  @Test
  fun aKeyTravelsAsItsBareValue() {
    SYNC_JSON.encodeToString(ApiKey("mck_$secret")) shouldBe "\"mck_$secret\""
  }
}
