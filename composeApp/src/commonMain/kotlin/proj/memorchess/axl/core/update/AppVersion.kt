package proj.memorchess.axl.core.update

/** A released app version, `major.minor.build`, ordered numerically. */
@ConsistentCopyVisibility
data class AppVersion private constructor(val major: Int, val minor: Int, val build: Int) :
  Comparable<AppVersion> {

  override fun compareTo(other: AppVersion): Int =
    compareValuesBy(this, other, { it.major }, { it.minor }, { it.build })

  override fun toString(): String = "$major.$minor.$build"

  companion object {
    private val PATTERN = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""")

    /** Parses a release tag (`v0.1.4`) or version name (`0.1.4`), or returns `null`. */
    fun parse(text: String): AppVersion? {
      val groups = PATTERN.matchEntire(text)?.groupValues ?: return null
      val major = groups[1].toIntOrNull() ?: return null
      val minor = groups[2].toIntOrNull() ?: return null
      val build = groups[3].toIntOrNull() ?: return null
      return AppVersion(major, minor, build)
    }
  }
}
