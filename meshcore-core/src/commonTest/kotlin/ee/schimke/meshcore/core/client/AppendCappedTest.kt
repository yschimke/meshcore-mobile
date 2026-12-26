package ee.schimke.meshcore.core.client

import de.infix.testBalloon.framework.core.testSuite
import kotlin.test.assertEquals

val AppendCappedTest by testSuite {
  test("appends under the cap") {
    assertEquals(listOf(1, 2, 3), listOf(1, 2).appendCapped(3, max = 3))
  }

  test("drops the oldest at the cap") {
    assertEquals(listOf(2, 3, 4), listOf(1, 2, 3).appendCapped(4, max = 3))
  }

  test("trims a list that is already over the cap") {
    assertEquals(listOf(4, 5, 6), listOf(1, 2, 3, 4, 5).appendCapped(6, max = 3))
  }

  test("caps at a thousand by default") {
    var list = emptyList<Int>()
    repeat(MAX_RECEIVED_MESSAGES_PER_CONVERSATION + 5) { list = list.appendCapped(it) }
    assertEquals(MAX_RECEIVED_MESSAGES_PER_CONVERSATION, list.size)
    assertEquals(5, list.first())
    assertEquals(MAX_RECEIVED_MESSAGES_PER_CONVERSATION + 4, list.last())
  }
}
