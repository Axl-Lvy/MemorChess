package proj.memorchess.axl.e2e

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import java.util.UUID
import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import proj.memorchess.axl.core.auth.AccessToken
import proj.memorchess.axl.core.data.MoveMarking
import proj.memorchess.axl.core.data.repertoire.CatalogResult
import proj.memorchess.axl.core.data.repertoire.PublishOutcome
import proj.memorchess.axl.core.data.repertoire.RepertoireCatalogClient
import proj.memorchess.axl.core.data.repertoire.RepertoireColor
import proj.memorchess.axl.core.data.repertoire.RepertoireManifest
import proj.memorchess.axl.core.data.repertoire.RepertoireMove
import proj.memorchess.axl.core.data.repertoire.RepertoirePublishClient
import proj.memorchess.axl.core.engine.GameEngine
import proj.memorchess.axl.server.startE2eServer

/** Drives composeApp's catalog and publish clients against a real local `:server`. */
class TestRepertoireCatalogE2e {

  private val repertoiresUrl = "${server.baseUrl}/v1/repertoires"
  private val publishClient = RepertoirePublishClient(httpClient, repertoiresUrl)
  private val catalogClient = RepertoireCatalogClient(httpClient, repertoiresUrl)

  @Test
  fun `a published repertoire is listed in the manifest and its moves download`() =
    runBlocking<Unit> {
      val author = server.newUserId()
      val id = UUID.randomUUID().toString()

      val published =
        publishClient.publish(
          accessToken = AccessToken(server.tokenFor(author)),
          id = id,
          title = "E2E round trip",
          description = "Published by TestRepertoireCatalogE2e",
          side = RepertoireColor.WHITE,
          moves = MOVES,
        )
      val manifest =
        catalogClient
          .fetchManifest()
          .shouldBeInstanceOf<CatalogResult.Ok<RepertoireManifest>>()
          .value
      val listed = manifest.repertoires.single { it.id == id }
      val moves =
        catalogClient
          .fetchMoves(listed.id, listed.version)
          .shouldBeInstanceOf<CatalogResult.Ok<List<RepertoireMove>>>()
          .value

      published.shouldBeInstanceOf<PublishOutcome.Published>().descriptor.version shouldBe 1
      listed.version shouldBe 1
      moves shouldBe MOVES
    }

  @Test
  fun `a publish without a valid token is refused as unauthorized`() =
    runBlocking<Unit> {
      val outcome =
        publishClient.publish(
          accessToken = AccessToken("not-a-jwt"),
          id = UUID.randomUUID().toString(),
          title = "E2E unauthorized",
          description = "Must never be stored",
          side = RepertoireColor.WHITE,
          moves = MOVES,
        )

      outcome shouldBe PublishOutcome.Unauthorized
    }

  @Test
  fun `a repertoire published through one server downloads through another`() =
    runBlocking<Unit> {
      val id = UUID.randomUUID().toString()
      publishClient
        .publish(
          accessToken = AccessToken(server.tokenFor(server.newUserId())),
          id = id,
          title = "E2E shared state",
          description = "Published on the first server",
          side = RepertoireColor.WHITE,
          moves = MOVES,
        )
        .shouldBeInstanceOf<PublishOutcome.Published>()
      val otherCatalog =
        RepertoireCatalogClient(httpClient, "${otherServer.baseUrl}/v1/repertoires")

      val listed =
        otherCatalog
          .fetchManifest()
          .shouldBeInstanceOf<CatalogResult.Ok<RepertoireManifest>>()
          .value
          .repertoires
          .single { it.id == id }
      val result = otherCatalog.fetchMoves(listed.id, listed.version)

      result shouldBe CatalogResult.Ok(MOVES)
    }

  @Test
  fun `a version that was never published is a 404`() =
    runBlocking<Unit> {
      val id = UUID.randomUUID().toString()
      publishClient
        .publish(
          accessToken = AccessToken(server.tokenFor(server.newUserId())),
          id = id,
          title = "E2E missing version",
          description = "Only version 1 exists",
          side = RepertoireColor.WHITE,
          moves = MOVES,
        )
        .shouldBeInstanceOf<PublishOutcome.Published>()

      val result = catalogClient.fetchMoves(id, 99)

      result shouldBe CatalogResult.HttpError(404)
    }

  private companion object {
    val server = startE2eServer()

    /** A second server in the same JVM, as a second end to end test class would start. */
    val otherServer = startE2eServer()

    val httpClient =
      HttpClient(CIO) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }

    val MOVES: List<RepertoireMove> =
      GameEngine().let { engine ->
        val from = engine.toPositionKey()
        engine.playSanMove("e4")
        listOf(
          RepertoireMove(from, "e4", engine.toPositionKey(), marking = MoveMarking.TO_REMEMBER),
        )
      }
  }
}
