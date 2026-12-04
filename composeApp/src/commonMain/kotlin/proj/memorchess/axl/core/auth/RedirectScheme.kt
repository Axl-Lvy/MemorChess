package proj.memorchess.axl.core.auth

private const val BASE_PACKAGE = "proj.memorchess.axl"

private const val BASE_SCHEME = "app.memorchess"

/**
 * OAuth redirect URI of the Android app installed as [packageName], so the debug, benchmark and
 * release apps each receive their own redirects.
 *
 * @throws IllegalArgumentException when [packageName] is not a MemorChess package.
 */
internal fun redirectUriFor(packageName: String): String {
  require(packageName == BASE_PACKAGE || packageName.startsWith("$BASE_PACKAGE.")) {
    "Not a MemorChess package: $packageName"
  }
  return BASE_SCHEME + packageName.removePrefix(BASE_PACKAGE) + "://oauth"
}
