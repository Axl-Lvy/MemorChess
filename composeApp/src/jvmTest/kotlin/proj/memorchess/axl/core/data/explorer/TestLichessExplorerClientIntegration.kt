package proj.memorchess.axl.core.data.explorer

import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import proj.memorchess.axl.core.auth.LichessToken
import proj.memorchess.axl.core.engine.Fen

/**
 * Live test against the Lichess explorer. Skips as a no-op without `LICHESS_API_TOKEN`, since the
 * endpoint requires a token.
 */
class TestLichessExplorerClientIntegration {

  private fun buildClient(token: String): LichessExplorerClient =
    LichessExplorerClient(
      httpClient =
        HttpClient { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
      tokenProvider = { token?.let(::LichessToken) },
    )

  /** Smoke checks the live Lichess Opening Explorer masters endpoint with a real token. */
  @Test
  fun fetchStartingPositionFromLichessMastersEndpoint() = runTest {
    val token =
      System.getenv("LICHESS_API_TOKEN")?.trim()?.takeIf { it.isNotBlank() }
        ?: run {
          println("Skipping live Lichess test: LICHESS_API_TOKEN not set")
          return@runTest
        }
    val client = buildClient(token)
    // After 1.e4: the response carries opening metadata so we can assert both the move list and
    // the opening name. The bare starting position does not have a parent opening.
    val afterE4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"

    val result = client.fetch(ExplorerSource.MASTERS, Fen(afterE4))

    val ok =
      withClue("Lichess returned non Ok result: $result (token length=${token.length})") {
        result.shouldBeInstanceOf<ExplorerResult.Ok>()
      }
    ok.response.moves.shouldNotBeEmpty()
    ok.response.opening?.eco shouldBe "B00"
  }
}
