package proj.memorchess.axl.core.data

import io.kotest.matchers.shouldBe
import kotlin.test.Test
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import proj.memorchess.axl.core.sync.SYNC_JSON

internal class TestMoveMarkingSerializers {

  @Serializable
  private data class HoldHolder(
    @SerialName("isGood")
    @Serializable(with = MoveMarkingAsBooleanSerializer::class)
    val marking: MoveMarking,
  )

  @Serializable
  private data class TagHolder(
    @SerialName("isGood")
    @Serializable(with = TagMarkingAsBooleanSerializer::class)
    val marking: TagMarking = TagMarking.MembershipOnly,
  )

  @Test
  fun toRememberEncodesAsTrue() {
    val json = SYNC_JSON.encodeToString(HoldHolder(MoveMarking.TO_REMEMBER))

    json shouldBe """{"isGood":true}"""
    SYNC_JSON.decodeFromString<HoldHolder>(json).marking shouldBe MoveMarking.TO_REMEMBER
  }

  @Test
  fun toCounterEncodesAsFalse() {
    val json = SYNC_JSON.encodeToString(HoldHolder(MoveMarking.TO_COUNTER))

    json shouldBe """{"isGood":false}"""
    SYNC_JSON.decodeFromString<HoldHolder>(json).marking shouldBe MoveMarking.TO_COUNTER
  }

  @Test
  fun tagMarkingsEncodeAsBooleans() {
    val encoded =
      listOf(MoveMarking.TO_REMEMBER, MoveMarking.TO_COUNTER, TagMarking.MembershipOnly).map {
        SYNC_JSON.encodeToString(TagHolder(it))
      }

    encoded shouldBe listOf("""{"isGood":true}""", """{"isGood":false}""", """{"isGood":null}""")
  }

  @Test
  fun tagMarkingsRoundTrip() {
    val markings =
      listOf(MoveMarking.TO_REMEMBER, MoveMarking.TO_COUNTER, TagMarking.MembershipOnly)

    val decoded = markings.map {
      SYNC_JSON.decodeFromString<TagHolder>(SYNC_JSON.encodeToString(TagHolder(it))).marking
    }

    decoded shouldBe markings
  }

  @Test
  fun nullTagMarkingDecodesAsMembershipOnly() {
    val decoded = SYNC_JSON.decodeFromString<TagHolder>("""{"isGood":null}""")

    decoded.marking shouldBe TagMarking.MembershipOnly
  }

  @Test
  fun missingTagMarkingDecodesAsMembershipOnly() {
    val decoded = SYNC_JSON.decodeFromString<TagHolder>("{}")

    decoded.marking shouldBe TagMarking.MembershipOnly
  }

  @Test
  fun whenOverEdgeMarkingIsExhaustive() {
    val markings: List<EdgeMarking> =
      listOf(MoveMarking.TO_REMEMBER, MoveMarking.TO_COUNTER, EdgeMarking.Unclassified)

    val names = markings.map {
      when (it) {
        MoveMarking.TO_REMEMBER -> "remember"
        MoveMarking.TO_COUNTER -> "counter"
        EdgeMarking.Unclassified -> "unclassified"
      }
    }

    names shouldBe listOf("remember", "counter", "unclassified")
  }
}
