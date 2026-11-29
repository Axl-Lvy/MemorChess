package proj.memorchess.axl.core.data.explorer

// A browser owns the User-Agent: Chrome drops an override, and Firefox's fails CORS preflight.
// Sending none avoids both.
internal actual fun explorerUserAgent(): String? = null
