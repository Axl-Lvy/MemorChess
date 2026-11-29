package proj.memorchess.axl.core.data.repertoire

import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlin.test.Test
import org.koin.core.component.inject
import proj.memorchess.axl.test_util.TestWithKoin

/** Verifies the DI graph resolves [RepertoireCatalogClient] as a singleton. */
class TestRepertoireCatalogClientWiring : TestWithKoin() {

  private val first: RepertoireCatalogClient by inject()
  private val second: RepertoireCatalogClient by inject()

  @Test
  fun repertoireCatalogClientResolvesAsASingleton() = test { first shouldBeSameInstanceAs second }
}
