package proj.memorchess.axl.core.auth

import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.isSuccess
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** A provider an account can sign in with. [UNKNOWN] stands for one this app version predates. */
@Serializable(with = SignInProviderSerializer::class)
enum class SignInProvider(internal val wireName: String) {
  LICHESS("lichess"),
  GOOGLE("google"),
  GITHUB("github"),
  UNKNOWN("unknown"),
}

/** One login of the signed in account: its [provider] and the [name] it goes by there. */
data class LinkedSignIn(val provider: SignInProvider, val name: String?)

/**
 * Talks to the issuer's account linking endpoints with the caller's access token.
 *
 * @param issuer Base URL of the issuer, without a trailing slash.
 */
class AccountLinkClient(
  private val httpClient: HttpClient,
  private val issuer: String = SYNC_ISSUER,
) {

  /** A single-use ticket that links the next sign-in to the account, or `null` on any failure. */
  suspend fun createTicket(accessToken: AccessToken): LinkTicket? =
    request("link ticket") {
      val response = httpClient.post("$issuer/oauth/link") { bearerAuth(accessToken.value) }
      if (response.status.isSuccess()) LinkTicket(response.body<LinkTicketBody>().linkTicket)
      else null
    }

  /** The logins of the account, oldest first, or `null` on any failure. */
  suspend fun signIns(accessToken: AccessToken): List<LinkedSignIn>? =
    request("sign-ins") {
      val response = httpClient.get("$issuer/oauth/sign-ins") { bearerAuth(accessToken.value) }
      if (response.status.isSuccess()) {
        response.body<SignInsBody>().signIns.map { LinkedSignIn(it.provider, it.name) }
      } else {
        null
      }
    }

  private suspend fun <T> request(what: String, block: suspend () -> T?): T? =
    try {
      block().also { if (it == null) LOGGER.w { "The issuer refused the $what request" } }
    } catch (e: Exception) {
      LOGGER.w(e) { "The $what request failed" }
      null
    }
}

/**
 * Decodes a provider name this app does not know as [SignInProvider.UNKNOWN] instead of failing.
 */
internal object SignInProviderSerializer : KSerializer<SignInProvider> {

  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("proj.memorchess.axl.SignInProvider", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: SignInProvider) {
    encoder.encodeString(value.wireName)
  }

  override fun deserialize(decoder: Decoder): SignInProvider {
    val name = decoder.decodeString()
    return SignInProvider.entries.firstOrNull { it.wireName == name } ?: SignInProvider.UNKNOWN
  }
}

@Serializable private data class LinkTicketBody(@SerialName("link_ticket") val linkTicket: String)

@Serializable private data class SignInsBody(@SerialName("sign_ins") val signIns: List<SignInBody>)

@Serializable private data class SignInBody(val provider: SignInProvider, val name: String? = null)

private val LOGGER = Logger.withTag("AccountLinkClient")
