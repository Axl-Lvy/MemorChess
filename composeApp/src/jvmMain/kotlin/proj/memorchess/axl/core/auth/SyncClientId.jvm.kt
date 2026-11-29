package proj.memorchess.axl.core.auth

actual val SYNC_CLIENT_ID: String = "hgsu2itrlol8q7ey0w864"

// Shares the loopback port with the Lichess redirect. Safe because each loopback server is one-shot
// and sign-in flows never overlap.
actual val SYNC_REDIRECT_URI: String = "http://127.0.0.1:9009/callback"
