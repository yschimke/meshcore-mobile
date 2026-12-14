package ee.schimke.meshcore.core.client

import kotlin.test.Test
import kotlin.test.assertEquals

class AppendCappedTest {
  @Test
  fun appendsUnderTheCap() {
    assertEquals(listOf(1, 2, 3), listOf(1, 2).appendCapped(3, max = 3))
  }

  @Test
  fun dropsTheOldestAtTheCap() {
    assertEquals(listOf(2, 3, 4), listOf(1, 2, 3).appendCapped(4, max = 3))
  }

  @Test
  fun trimsAListThatIsAlreadyOverTheCap() {
    assertEquals(listOf(4, 5, 6), listOf(1, 2, 3, 4, 5).appendCapped(6, max = 3))
  }

  @Test
  fun capsAtAThousandByDefault() {
    var list = emptyList<Int>()
    repeat(MAX_RECEIVED_MESSAGES_PER_CONVERSATION + 5) { list = list.appendCapped(it) }
    assertEquals(MAX_RECEIVED_MESSAGES_PER_CONVERSATION, list.size)
    assertEquals(5, list.first())
    assertEquals(MAX_RECEIVED_MESSAGES_PER_CONVERSATION + 4, list.last())
  }
}
