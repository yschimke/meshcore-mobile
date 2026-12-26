package ee.schimke.meshcore.components.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import de.infix.testBalloon.framework.core.testSuite
import ee.schimke.meshcore.components.ui.theme.SectionStates
import ee.schimke.meshcore.core.model.ChannelInfo
import ee.schimke.meshcore.core.model.ContactType
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.io.bytestring.ByteString

@OptIn(ExperimentalTestApi::class)
val DeviceBodyTest by testSuite {
  test("rows put the most recent conversation first and keep the rest in order") {
    runComposeUiTest {
      setDevice()
      // alice has no messages; bob's are older than carol's.
      assertInOrder("carol", "bob", "alice")
      onNodeWithText("You: on my way").assertExists()
      onNodeWithText("eve: hi all").assertExists()
      onNodeWithContentDescription("3 unread messages").assertExists()
    }
  }

  test("a collapsed section shows how many messages it hides") {
    runComposeUiTest {
      setDevice(SectionStates(contactsExpanded = false))
      onNodeWithText("carol").assertDoesNotExist()
      onNodeWithContentDescription("3 unread messages").assertExists()
    }
  }

  testSuite("search") {
    for ((query, found) in
      listOf(
        "CAR" to setOf("carol"),
        " ali " to setOf("alice"),
        "gen" to setOf("General"),
        // The start of bob's public key.
        "2222" to setOf("bob"),
        "b" to setOf("bob", "hub"),
      )) {
      test("finds '$query'") {
        runComposeUiTest {
          // Collapsed sections must not hide a match.
          setDevice(SectionStates(contactsExpanded = false, channelsExpanded = false))
          onNodeWithContentDescription("Search contacts and channels").performClick()
          onNode(hasSetTextAction()).performTextInput(query)
          for (name in listOf("alice", "bob", "carol", "hub", "General")) {
            val node = onNodeWithText(name)
            if (name in found) node.assertExists() else node.assertDoesNotExist()
          }
        }
      }
    }

    test("says when nothing matches, and closing it brings everything back") {
      runComposeUiTest {
        setDevice()
        onNodeWithContentDescription("Search contacts and channels").performClick()
        onNode(hasSetTextAction()).performTextInput("zulu")
        onNodeWithText("No matches for “zulu”").assertIsDisplayed()
        onNodeWithContentDescription("Back").performClick()
        onNodeWithText("alice").assertExists()
      }
    }
  }

  test("disconnect is a plain button when it is the only action") {
    runComposeUiTest {
      var disconnects = 0
      setContent {
        MaterialTheme {
          DeviceBody(
            self = previewSelf(),
            battery = null,
            radio = null,
            contacts = emptyList(),
            onSettingsClick = null,
            onDisconnect = { disconnects++ },
          )
        }
      }
      onNodeWithContentDescription("Disconnect").performClick()
      runOnIdle { assertEquals(1, disconnects) }
    }
  }
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.setDevice(sections: SectionStates = SectionStates()) {
  val bob = previewContact("bob", 0, 0x22)
  val carol = previewContact("carol", 0, 0x33)
  var search by mutableStateOf<String?>(null)
  setContent {
    MaterialTheme {
      DeviceBody(
        self = previewSelf("radio"),
        battery = null,
        radio = null,
        contacts =
          listOf(
            previewContact("alice", 0, 0x11),
            bob,
            carol,
            previewContact("hub", 0, 0x44, ContactType.REPEATER),
          ),
        channels = listOf(ChannelInfo(0, "General", ByteString())),
        sectionStates = sections,
        contactPreviews =
          mapOf(
            bob.publicKey.toHex() to
              ConversationPreview("on my way", Instant.fromEpochSeconds(1_000), isMine = true),
            carol.publicKey.toHex() to
              ConversationPreview("hello", Instant.fromEpochSeconds(2_000), unreadCount = 3),
          ),
        channelPreviews =
          mapOf(
            0 to ConversationPreview("hi all", Instant.fromEpochSeconds(1_500), senderName = "eve"),
          ),
        search = search,
        onSearchChange = { search = it },
        onDisconnect = {},
      )
    }
  }
}

@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.assertInOrder(vararg texts: String) {
  val tops = texts.map { onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
  assertTrue(tops.zipWithNext().all { (a, b) -> a < b }, "expected $texts top to bottom: $tops")
}
