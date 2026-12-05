package tachiyomi.presentation.core.i18n

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PluralCategoryTest {

    @Test
    fun `french treats zero and one as singular`() {
        pluralCategory("fr", 0) shouldBe "one"
        pluralCategory("fr", 1) shouldBe "one"
        pluralCategory("fr", 2) shouldBe "other"
    }

    @Test
    fun `english treats only one as singular`() {
        pluralCategory("en", 0) shouldBe "other"
        pluralCategory("en", 1) shouldBe "one"
        pluralCategory("en", 12) shouldBe "other"
    }

    @Test
    fun `russian follows the last digits`() {
        pluralCategory("ru", 21) shouldBe "one"
        pluralCategory("ru", 11) shouldBe "many"
        pluralCategory("ru", 23) shouldBe "few"
        pluralCategory("ru", 13) shouldBe "many"
        pluralCategory("ru", 25) shouldBe "many"
    }

    @Test
    fun `japanese has a single form`() {
        pluralCategory("ja", 1) shouldBe "other"
    }
}
