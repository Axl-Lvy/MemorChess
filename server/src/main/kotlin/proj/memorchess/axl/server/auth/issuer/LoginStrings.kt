package proj.memorchess.axl.server.auth.issuer

/** A language of the sign-in pages. */
internal enum class LoginLocale(val htmlLang: String, val strings: LoginStrings) {
  EN(
    "en",
    LoginStrings(
      title = "Sign in",
      lead = "Sync your openings.",
      continueWith = "Continue with",
      explorerNote = "Also unlocks the explorer",
      errorTitle = "Link expired",
      errorLead = "Start again from the app.",
      mergeTitle = "Merge accounts?",
      mergeBody =
        "This {provider} login, {login}, already has its own account: {positions} positions, " +
          "{moves} moves, {repertoires} repertoires. Merge it into {target}?",
      mergeOverCap = "Together, the two accounts are over the limit. Nothing was merged.",
      mergeConfirm = "Merge into my account",
      mergeCancel = "Cancel",
    ),
  ),
  FR(
    "fr",
    LoginStrings(
      title = "Connexion",
      lead = "Synchronisez vos ouvertures.",
      continueWith = "Continuer avec",
      explorerNote = "Débloque aussi l'explorateur",
      errorTitle = "Lien expiré",
      errorLead = "Recommencez depuis l'application.",
      mergeTitle = "Fusionner les comptes ?",
      mergeBody =
        "Cette connexion {provider}, {login}, a déjà son propre compte : {positions} positions, " +
          "{moves} coups, {repertoires} répertoires. La fusionner dans {target} ?",
      mergeOverCap = "Ensemble, les deux comptes dépassent la limite. Rien n'a été fusionné.",
      mergeConfirm = "Fusionner dans mon compte",
      mergeCancel = "Annuler",
    ),
  );

  companion object {
    /**
     * The supported language the `Accept-Language` [header] weighs highest, or [EN] when it names
     * none or cannot be read.
     */
    fun fromAcceptLanguage(header: String?): LoginLocale =
      header
        .orEmpty()
        .split(',')
        .mapNotNull(::parseRange)
        .filter { it.second > 0.0 }
        .sortedByDescending { it.second }
        .firstNotNullOfOrNull { (tag, _) -> entries.find { it.htmlLang == tag } } ?: EN

    /** The primary language subtag and the weight of one range, or `null` when it is malformed. */
    private fun parseRange(range: String): Pair<String, Double>? {
      val parts = range.split(';').map { it.trim() }
      val tag = parts.first().substringBefore('-').lowercase()
      if (tag.isEmpty() || !tag.all { it in 'a'..'z' }) return null
      val weightPart = parts.drop(1).find { it.startsWith("q=") }
      val weight = weightPart?.let { it.removePrefix("q=").toDoubleOrNull() ?: return null } ?: 1.0
      return tag to weight
    }
  }
}

/**
 * The copy of the sign-in pages in one language.
 *
 * @property mergeBody The confirm page question, with `{provider}`, `{login}`, `{positions}`,
 *   `{moves}`, `{repertoires}` and `{target}` filled in.
 */
internal data class LoginStrings(
  val title: String,
  val lead: String,
  val continueWith: String,
  val explorerNote: String,
  val errorTitle: String,
  val errorLead: String,
  val mergeTitle: String,
  val mergeBody: String,
  val mergeOverCap: String,
  val mergeConfirm: String,
  val mergeCancel: String,
)
