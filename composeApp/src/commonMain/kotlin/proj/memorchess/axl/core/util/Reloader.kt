package proj.memorchess.axl.core.util

/** Something that can be reloaded and is identified by a key. */
interface Reloader {

  /** Reloads the content. */
  fun reload()

  /** The key identifying this reloader. */
  fun getKey(): Any
}
