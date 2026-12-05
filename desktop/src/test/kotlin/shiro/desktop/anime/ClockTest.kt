package shiro.desktop.anime

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ClockTest {
    @Test
    fun `short times have minutes and seconds`() {
        clock(42_000) shouldBe "0:42"
        clock(725_000) shouldBe "12:05"
    }

    @Test
    fun `long times have hours`() {
        clock(3_753_000) shouldBe "1:02:33"
    }

    @Test
    fun `negative or zero is zero`() {
        clock(0) shouldBe "0:00"
        clock(-5) shouldBe "0:00"
    }
}
