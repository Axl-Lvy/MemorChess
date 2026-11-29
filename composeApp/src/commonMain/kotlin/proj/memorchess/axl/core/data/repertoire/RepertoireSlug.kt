package proj.memorchess.axl.core.data.repertoire

/** Turns [name] into a repertoire id: lowercase, with runs of other characters as hyphens. */
internal fun slugify(name: String): String =
  name.lowercase().trim().replace(Regex("[^a-z0-9]+"), "-").trim('-')
