package proj.memorchess.axl.core.update

import io.ktor.client.HttpClient

actual fun getPlatformSpecificAppUpdatePlatform(httpClient: HttpClient): AppUpdatePlatform =
  NoAppUpdatePlatform
