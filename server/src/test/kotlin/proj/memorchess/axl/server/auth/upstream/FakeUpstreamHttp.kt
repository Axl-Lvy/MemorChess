package proj.memorchess.axl.server.auth.upstream

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.http.parseUrlEncodedParameters

/** One canned upstream answer. */
internal data class FakeResponse(val status: HttpStatusCode, val body: String)

/** A JSON answer with status 200. */
internal fun ok(json: String) = FakeResponse(HttpStatusCode.OK, json)

/**
 * An HTTP client whose upstream answers by URL (without query), recording every request. An unknown
 * URL answers 404.
 */
internal class FakeUpstreamHttp(private val routes: Map<String, FakeResponse>) {

  /** Every request sent, in order. */
  val requests = mutableListOf<HttpRequestData>()

  /** The client to hand to an upstream. */
  val client =
    HttpClient(
      MockEngine { request ->
        requests += request
        val url = request.url.toString().substringBefore('?')
        val answer = routes[url] ?: FakeResponse(HttpStatusCode.NotFound, "{}")
        respond(answer.body, answer.status, headersOf(HttpHeaders.ContentType, "application/json"))
      },
    )

  /** The form parameters of the request sent to [url]. */
  fun formSentTo(url: String): Parameters =
    requests
      .first { it.url.toString().substringBefore('?') == url }
      .body
      .let { (it as OutgoingContent.ByteArrayContent).bytes().decodeToString() }
      .parseUrlEncodedParameters()
}
