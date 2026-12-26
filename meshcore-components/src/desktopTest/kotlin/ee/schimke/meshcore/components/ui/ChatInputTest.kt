package ee.schimke.meshcore.components.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import de.infix.testBalloon.framework.core.testSuite
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
val ChatInputTest by testSuite {
  test("holding enter submits only on release") {
    runComposeUiTest {
      var sends = 0
      setContent { MaterialTheme { ChatInput("hello", {}, { sends++ }) } }
      onNode(hasSetTextAction()).performClick().performKeyInput {
        keyDown(Key.Enter)
        advanceEventTime(1000)
      }
      runOnIdle { assertEquals(0, sends) }
      onNode(hasSetTextAction()).performKeyInput { keyUp(Key.Enter) }
      runOnIdle { assertEquals(1, sends) }
    }
  }

  test("modified enter does not submit") {
    runComposeUiTest {
      var sends = 0
      setContent { MaterialTheme { ChatInput("hello", {}, { sends++ }) } }
      onNode(hasSetTextAction()).performClick().performKeyInput {
        keyDown(Key.ShiftLeft)
        pressKey(Key.Enter)
        keyUp(Key.ShiftLeft)
      }
      runOnIdle { assertEquals(0, sends) }
    }
  }

  test("blank message does not submit") {
    runComposeUiTest {
      var sends = 0
      setContent { MaterialTheme { ChatInput("   ", {}, { sends++ }) } }
      onNode(hasSetTextAction()).performClick().performKeyInput { pressKey(Key.Enter) }
      runOnIdle { assertEquals(0, sends) }
    }
  }

  testSuite("message length limit") {
    // Two bytes per letter in UTF-8: the radio's limit is on bytes, not characters.
    for ((name, text, expected) in
      listOf(
        Triple("ascii at limit", "a".repeat(160), 1),
        Triple("ascii over limit", "a".repeat(161), 0),
        Triple("two-byte at limit", "é".repeat(80), 1),
        Triple("two-byte over limit", "é".repeat(81), 0),
        Triple("trimmed to limit", "a".repeat(160) + "  ", 1),
      )) {
      test(name) {
        runComposeUiTest {
          var sends = 0
          setContent { MaterialTheme { ChatInput(text, {}, { sends++ }) } }
          onNode(hasSetTextAction()).performClick().performKeyInput { pressKey(Key.Enter) }
          runOnIdle { assertEquals(expected, sends) }
        }
      }
    }
  }

  test("counter appears only near the limit") {
    runComposeUiTest {
      var text by mutableStateOf("a".repeat(119))
      setContent { MaterialTheme { ChatInput(text, {}, {}) } }
      onNodeWithText("119/160").assertDoesNotExist()
      text = "a".repeat(120)
      onNodeWithText("120/160").assertExists()
    }
  }

  testSuite("releasing a modifier before enter does not submit") {
    for ((name, modifier) in
      listOf(
        "shift" to Key.ShiftLeft,
        "ctrl" to Key.CtrlLeft,
        "alt" to Key.AltLeft,
        "meta" to Key.MetaLeft,
      )) {
      test(name) {
        runComposeUiTest {
          var sends = 0
          setContent { MaterialTheme { ChatInput("hello", {}, { sends++ }) } }
          onNode(hasSetTextAction()).performClick().performKeyInput {
            keyDown(modifier)
            keyDown(Key.Enter)
            keyUp(modifier)
            keyUp(Key.Enter)
          }
          runOnIdle { assertEquals(0, sends) }
          onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }
          runOnIdle { assertEquals(1, sends) }
        }
      }
    }
  }
}
