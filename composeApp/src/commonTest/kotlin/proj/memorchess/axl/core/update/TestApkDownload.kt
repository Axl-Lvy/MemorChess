package proj.memorchess.axl.core.update

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlinx.coroutines.test.runTest

class TestApkDownload {

  private val written = mutableListOf<Byte>()
  private val progress = mutableListOf<Float>()

  @Test
  fun aBodyWithoutLengthIsWrittenWithoutProgress() = runTest {
    download(client(ByteArray(3) { it.toByte() }, contentLength = null))

    written shouldBe listOf<Byte>(0, 1, 2)
    progress shouldBe emptyList()
  }

  @Test
  fun anEmptyBodyWithZeroLengthWritesNothing() = runTest {
    download(client(ByteArray(0), contentLength = 0))

    written shouldBe emptyList()
    progress shouldBe emptyList()
  }

  @Test
  fun aOneByteBodyEndsAtFullProgress() = runTest {
    download(client(byteArrayOf(7), contentLength = 1))

    written shouldBe listOf<Byte>(7)
    progress shouldBe listOf(1f)
  }

  @Test
  fun aBodyOneByteShortOfItsLengthFails() = runTest {
    shouldThrow<IllegalStateException> { download(client(ByteArray(9), contentLength = 10)) }
  }

  @Test
  fun aBodyOneByteOverItsLengthFails() = runTest {
    shouldThrow<IllegalStateException> { download(client(ByteArray(11), contentLength = 10)) }
  }

  @Test
  fun aLargeBodyIsWrittenWholeWithRisingProgress() = runTest {
    val body = ByteArray(5 * 1024 * 1024) { (it % 251).toByte() }

    download(client(body, contentLength = body.size.toLong()))

    written.size shouldBe body.size
    written.toByteArray().contentEquals(body) shouldBe true
    progress.last() shouldBe 1f
    progress.zipWithNext().all { (a, b) -> a <= b } shouldBe true
  }

  @Test
  fun anHttpErrorFails() = runTest {
    shouldThrow<IllegalStateException> {
      download(client(ByteArray(0), contentLength = 0, status = HttpStatusCode.NotFound))
    }
  }

  private suspend fun download(client: HttpClient) {
    client.downloadApk(
      DownloadUrl("https://example.org/a.apk"),
      write = { buffer, count -> repeat(count) { written += buffer[it] } },
      onProgress = { progress += it },
    )
  }

  private fun client(
    body: ByteArray,
    contentLength: Long?,
    status: HttpStatusCode = HttpStatusCode.OK,
  ) =
    HttpClient(
      MockEngine { _ ->
        respond(
          content = ByteReadChannel(body),
          status = status,
          headers =
            if (contentLength == null) headersOf()
            else headersOf(HttpHeaders.ContentLength, contentLength.toString()),
        )
      },
    )
}
