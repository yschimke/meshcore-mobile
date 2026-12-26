package ee.schimke.meshcore.components.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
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
