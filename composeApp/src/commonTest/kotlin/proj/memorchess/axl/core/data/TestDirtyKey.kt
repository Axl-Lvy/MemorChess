package proj.memorchess.axl.core.data

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4
import proj.memorchess.axl.testpositions.TestPositions.AFTER_E4_E5

class TestDirtyKey {

  @kotlin.test.Test
  fun `two node keys over the same position are equal`() {
    val a: DirtyKey = DirtyKey.NodeKey(AFTER_E4)
    val b: DirtyKey = DirtyKey.NodeKey(AFTER_E4)

    a shouldBe b
  }

  @kotlin.test.Test
  fun `an edge key is not equal to a node key over the same string`() {
    val edge: DirtyKey = DirtyKey.EdgeKey(AFTER_E4, AFTER_E4)
    val node: DirtyKey = DirtyKey.NodeKey(AFTER_E4)

    edge shouldNotBe node
  }

  @kotlin.test.Test
  fun `edge keys with swapped origin and destination are not equal`() {
    val a: DirtyKey = DirtyKey.EdgeKey(AFTER_E4, AFTER_E4_E5)
    val b: DirtyKey = DirtyKey.EdgeKey(AFTER_E4_E5, AFTER_E4)

    a shouldNotBe b
  }

  @kotlin.test.Test
  fun `setting keys compare by their string key`() {
    val a: DirtyKey = DirtyKey.SettingKey("appTheme")
    val b: DirtyKey = DirtyKey.SettingKey("appTheme")

    a shouldBe b
  }

  @kotlin.test.Test
  fun `setting keys with different strings are not equal`() {
    val a: DirtyKey = DirtyKey.SettingKey("appTheme")
    val b: DirtyKey = DirtyKey.SettingKey("chessBoardColor")

    a shouldNotBe b
  }
}
