package proj.memorchess.axl.core.update

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable

private const val BUFFER_SIZE = 64 * 1024

/**
 * Streams the body at [url] to [write], reporting progress from 0 to 1 when the length is known.
 *
 * @throws IllegalStateException on an HTTP error or a body whose size differs from its length.
 */
internal suspend fun HttpClient.downloadApk(
  url: DownloadUrl,
  write: (ByteArray, Int) -> Unit,
  onProgress: (Float) -> Unit,
) {
  prepareGet(url.value).execute { response ->
    check(response.status.isSuccess()) { "Update download returned ${response.status}" }
    val total = response.contentLength()?.takeIf { it > 0 }
    val channel = response.bodyAsChannel()
    val buffer = ByteArray(BUFFER_SIZE)
    var received = 0L
    while (true) {
      val read = channel.readAvailable(buffer, 0, buffer.size)
      if (read == -1) break
      write(buffer, read)
      received += read
      if (total != null) onProgress((received.toFloat() / total).coerceAtMost(1f))
    }
    check(total == null || received == total) {
      "Update download ended at $received of $total bytes"
    }
  }
}
