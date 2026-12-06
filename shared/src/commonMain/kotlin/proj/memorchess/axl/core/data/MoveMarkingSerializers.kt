package proj.memorchess.axl.core.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Encodes a [MoveMarking] as the wire boolean `isGood`: `true` for [MoveMarking.TO_REMEMBER]. */
internal object MoveMarkingAsBooleanSerializer : KSerializer<MoveMarking> {

  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("proj.memorchess.axl.MoveMarking", PrimitiveKind.BOOLEAN)

  override fun serialize(encoder: Encoder, value: MoveMarking) {
    encoder.encodeBoolean(value == MoveMarking.TO_REMEMBER)
  }

  override fun deserialize(decoder: Decoder): MoveMarking =
    if (decoder.decodeBoolean()) MoveMarking.TO_REMEMBER else MoveMarking.TO_COUNTER
}

/** Encodes a [TagMarking] as the nullable wire boolean `isGood`: `null` for membership only. */
internal object TagMarkingAsBooleanSerializer : KSerializer<TagMarking> {

  override val descriptor: SerialDescriptor = Boolean.serializer().nullable.descriptor

  override fun serialize(encoder: Encoder, value: TagMarking) {
    when (value) {
      TagMarking.MembershipOnly -> encoder.encodeNull()
      is MoveMarking -> MoveMarkingAsBooleanSerializer.serialize(encoder, value)
    }
  }

  override fun deserialize(decoder: Decoder): TagMarking =
    if (decoder.decodeNotNullMark()) MoveMarkingAsBooleanSerializer.deserialize(decoder)
    else decoder.decodeNull().let { TagMarking.MembershipOnly }
}
