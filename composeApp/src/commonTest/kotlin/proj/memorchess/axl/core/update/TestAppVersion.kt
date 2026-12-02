package proj.memorchess.axl.core.update

import io.kotest.matchers.shouldBe
import kotlin.test.Test

class TestAppVersion {

  @Test
  fun parsesATag() {
    AppVersion.parse("v0.1.14").toString() shouldBe "0.1.14"
  }

  @Test
  fun parsesAVersionName() {
    AppVersion.parse("0.1.0").toString() shouldBe "0.1.0"
  }

  @Test
  fun rejectsADebugName() {
    AppVersion.parse("0.1.0-debug") shouldBe null
  }

  @Test
  fun rejectsADevName() {
    AppVersion.parse("0.1.0-dev") shouldBe null
  }

  @Test
  fun rejectsTwoParts() {
    AppVersion.parse("0.1") shouldBe null
  }

  @Test
  fun rejectsEmpty() {
    AppVersion.parse("") shouldBe null
  }

  @Test
  fun rejectsNegative() {
    AppVersion.parse("0.-1.2") shouldBe null
  }

  @Test
  fun rejectsOverflow() {
    AppVersion.parse("0.1.99999999999") shouldBe null
  }

  @Test
  fun rejectsOverflowInMajor() {
    AppVersion.parse("99999999999.1.2") shouldBe null
  }

  @Test
  fun rejectsOverflowInMinor() {
    AppVersion.parse("0.99999999999.2") shouldBe null
  }

  @Test
  fun comparesNumerically() {
    (AppVersion.parse("0.1.10")!! > AppVersion.parse("0.1.9")!!) shouldBe true
    (AppVersion.parse("0.2.0")!! > AppVersion.parse("0.1.99")!!) shouldBe true
    (AppVersion.parse("1.0.0")!! > AppVersion.parse("0.99.99")!!) shouldBe true
    AppVersion.parse("0.1.3")!!.compareTo(AppVersion.parse("v0.1.3")!!) shouldBe 0
  }
}
