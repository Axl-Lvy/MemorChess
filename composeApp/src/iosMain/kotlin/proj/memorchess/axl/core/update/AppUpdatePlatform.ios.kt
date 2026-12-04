package proj.memorchess.axl.core.update

import io.ktor.client.HttpClient

@Suppress("UNUSED_PARAMETER")
actual fun getPlatformSpecificAppUpdatePlatform(httpClient: HttpClient): AppUpdatePlatform =
  NoAppUpdatePlatform
