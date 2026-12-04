package proj.memorchess.axl.ui.pages.navigation

import androidx.navigation.NavType
import androidx.savedstate.SavedState
import androidx.savedstate.read
import androidx.savedstate.write
import proj.memorchess.axl.core.data.PositionKey

/** Route argument type for a [PositionKey], written as [PositionKey.toBase64]. */
internal object PositionKeyNavType : NavType<PositionKey?>(isNullableAllowed = true) {

  override val name: String = "PositionKey"

  override fun put(bundle: SavedState, key: String, value: PositionKey?) {
    bundle.write { if (value == null) putNull(key) else putString(key, value.toBase64()) }
  }

  override fun get(bundle: SavedState, key: String): PositionKey? =
    bundle.read { if (isNull(key)) null else getStringOrNull(key) }?.let(::parseValue)

  /** The key [value] holds, or `null` when it holds no valid key. */
  override fun parseValue(value: String): PositionKey? =
    if (value == NULL_VALUE) null else PositionKey.fromBase64OrNull(value)

  override fun serializeAsValue(value: PositionKey?): String = value?.toBase64() ?: NULL_VALUE

  private const val NULL_VALUE = "null"
}
