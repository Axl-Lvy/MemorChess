package proj.memorchess.axl.core.data.repertoire

import proj.memorchess.axl.core.config.PUBLISHED_REPERTOIRES_SETTING

/**
 * Records, per local repertoire id, the public slug it was last published under. Local only, and
 * never checked against the server: a stale row only offers "Publish" instead of "Update", since a
 * second device republishing under the same slug still succeeds as a version bump.
 */
class PublishedRepertoireStore {

  /** The public slug [localId] was last published under, or `null` if never published. */
  fun publishedSlug(localId: String): String? = entries()[localId]

  /** Every public slug a local repertoire is currently recorded as published under. */
  fun publishedSlugs(): Set<String> = entries().values.toSet()

  /** Records that [localId] is now published under [slug]. */
  fun recordPublished(localId: String, slug: String) {
    require(localId.isNotBlank()) { "Repertoire id must not be blank" }
    require(SEPARATOR !in localId && PAIR_SEPARATOR !in localId) {
      "Repertoire id must not contain '$SEPARATOR' or '$PAIR_SEPARATOR': $localId"
    }
    require(SEPARATOR !in slug && PAIR_SEPARATOR !in slug) {
      "Slug must not contain '$SEPARATOR' or '$PAIR_SEPARATOR': $slug"
    }
    save(entries() + (localId to slug))
  }

  /** Clears [localId]'s recorded slug, for example after the server reports it was removed. */
  fun clearPublished(localId: String) {
    save(entries() - localId)
  }

  private fun entries(): Map<String, String> =
    PUBLISHED_REPERTOIRES_SETTING.getValue()
      .split(SEPARATOR)
      .filter { it.isNotBlank() }
      .associate { pair ->
        val (id, slug) = pair.split(PAIR_SEPARATOR, limit = 2)
        id to slug
      }

  private fun save(entries: Map<String, String>) {
    PUBLISHED_REPERTOIRES_SETTING.setValue(
      entries.entries
        .sortedBy { it.key }
        .joinToString(SEPARATOR) { "${it.key}$PAIR_SEPARATOR${it.value}" },
    )
  }

  private companion object {
    const val SEPARATOR = ","
    const val PAIR_SEPARATOR = "="
  }
}
