package proj.memorchess.axl.core.data.repertoire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Catalog manifest served by `:server`. Only [schemaVersion] 2 is accepted, since a version bump
 * may change field semantics.
 */
@Serializable
data class RepertoireManifest(val schemaVersion: Int, val repertoires: List<RepertoireDescriptor>)

/**
 * One downloadable repertoire listed in the [RepertoireManifest].
 *
 * @property id Stable slug, such as `london-system-white`.
 * @property moveCount Informational only. May be zero.
 * @property downloadCount Install count across all users. Defaults to `0` so older manifests still
 *   decode. A popularity hint, not an exact count.
 */
@Serializable
data class RepertoireDescriptor(
  val id: String,
  val name: String,
  val color: RepertoireColor,
  val description: String,
  val moveCount: Int,
  val version: Int,
  val downloadCount: Int = 0,
)

/** Side a repertoire is built for. */
@Serializable
enum class RepertoireColor {
  /** The repertoire teaches lines from the white side. */
  @SerialName("white") WHITE,

  /** The repertoire teaches lines from the black side. */
  @SerialName("black") BLACK;

  companion object {

    /** The color with this [name], or `null` when this build does not know it. */
    fun fromNameOrNull(name: String): RepertoireColor? = entries.firstOrNull { it.name == name }
  }
}
