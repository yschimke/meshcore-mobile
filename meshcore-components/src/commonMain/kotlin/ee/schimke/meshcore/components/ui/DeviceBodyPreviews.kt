package ee.schimke.meshcore.components.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.warning_cached_data
import ee.schimke.meshcore.components.ui.theme.MeshcoreTheme
import ee.schimke.meshcore.core.model.BatteryInfo
import ee.schimke.meshcore.core.model.ChannelInfo
import ee.schimke.meshcore.core.model.Contact
import ee.schimke.meshcore.core.model.ContactType
import ee.schimke.meshcore.core.model.PublicKey
import ee.schimke.meshcore.core.model.RadioSettings
import ee.schimke.meshcore.core.model.SelfInfo
import kotlin.time.Instant
import kotlinx.io.bytestring.ByteString
import org.jetbrains.compose.resources.stringResource

// Design-parity preview subjects for the Device screen, on the CMP desktop
// render path. The other Device previews (status views, extra DeviceBody states)
// stay in :app for the Android preview baseline.

internal fun previewPubKey(fill: Byte): PublicKey =
  PublicKey.fromBytes(ByteString(*ByteArray(32) { fill }))

internal fun previewContact(
  name: String,
  pathLen: Int,
  fill: Byte,
  type: ContactType = ContactType.CHAT,
): Contact =
  Contact(
    publicKey = previewPubKey(fill),
    type = type,
    flags = 0,
    pathLength = pathLen,
    path = ByteString(),
    name = name,
    advertTimestamp = Instant.fromEpochSeconds(1_700_000_000),
    latitude = 0.0,
    longitude = 0.0,
    lastModified = Instant.fromEpochSeconds(1_700_000_000),
  )

internal fun previewSelf(name: String = "node-peak") =
  SelfInfo(
    advertType = 1,
    txPowerDbm = 14,
    maxPowerDbm = 22,
    publicKey = previewPubKey(0xAB.toByte()),
    latitude = 53.0,
    longitude = -1.5,
    multiAcks = 0,
    advertLocationPolicy = 0,
    telemetryFlags = 0,
    manualAddContacts = 0,
    radio = RadioSettings(869_525_000, 125_000, 10, 5),
    name = name,
  )

/**
 * Design-parity subject for the Device screen (light).
 *
 * Checked against its design reference `design/DeviceScreen.light.html` via design-parity, rendered
 * on the CMP desktop target. The rendered reference | candidate | diff is published to the
 * [`design-parity/main`](https://github.com/yschimke/meshcore-mobile-out/tree/design-parity/main)
 * branch (regenerated on every push to main); see `docs/design-parity.md`.
 */
@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  uiMode = 0x20,
  name = "Dark",
)
@Composable
fun DeviceBodyPreview() {
  val alice = previewContact("alice", -1, 0x11)
  val room = previewContact("common-room", 0, 0x33, ContactType.ROOM)
  MeshcoreTheme {
    DeviceBody(
      self = previewSelf(),
      battery = BatteryInfo(3980, 512, 4096),
      radio = RadioSettings(869_525_000, 125_000, 10, 5),
      contacts =
        listOf(
          alice,
          previewContact("bob-repeater", 2, 0x22, ContactType.REPEATER),
          room,
          previewContact("soil-sensor-1", 3, 0x44, ContactType.SENSOR),
        ),
      channels =
        listOf(
          ChannelInfo(0, "General", ByteString()),
          ChannelInfo(1, "Emergency", ByteString()),
          ChannelInfo(2, COMMANDS_CHANNEL_NAME, ByteString()),
        ),
      lastMessage =
        LastMessageInfo.Dm(
          contactKeyHex = "112233445566778899aabbcc",
          contactName = "alice",
          text = "hey — are you on tonight?",
          snr = 6,
        ),
      onDisconnect = {},
    )
  }
}

/**
 * Design-parity subject for the Device screen (dark).
 *
 * `uiMode = NIGHT_YES` makes the candidate carry `theme: dark`, so it pairs with the dark reference
 * `design/DeviceScreen.dark.html`. See `docs/design-parity.md`.
 */
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  uiMode = 0x20, // Configuration.UI_MODE_NIGHT_YES
  name = "Device — dark",
)
@Composable
fun DeviceBodyDarkPreview() {
  MeshcoreTheme(darkTheme = true) {
    DeviceBody(
      self = previewSelf(),
      battery = BatteryInfo(3980, 512, 4096),
      radio = RadioSettings(869_525_000, 125_000, 10, 5),
      contacts =
        listOf(
          previewContact("alice", -1, 0x11),
          previewContact("bob-repeater", 2, 0x22, ContactType.REPEATER),
          previewContact("common-room", 0, 0x33, ContactType.ROOM),
        ),
      lastMessage =
        LastMessageInfo.Dm(
          contactKeyHex = "112233445566778899aabbcc",
          contactName = "alice",
          text = "hey — are you on tonight?",
          snr = 6,
        ),
      onDisconnect = {},
    )
  }
}

@Composable
private fun cachedDevicePreview(dark: Boolean = isSystemInDarkTheme()) {
  val alice = previewContact("alice", -1, 0x11)
  MeshcoreTheme(darkTheme = dark) {
    DeviceBody(
      self = previewSelf(),
      battery = BatteryInfo(3980, 512, 4096),
      radio = RadioSettings(869_525_000, 125_000, 10, 5),
      contacts =
        listOf(
          alice,
          previewContact("bob-repeater", 2, 0x22, ContactType.REPEATER),
          previewContact("common-room", 0, 0x33, ContactType.ROOM),
        ),
      channels = listOf(ChannelInfo(0, "General", ByteString())),
      warnings = listOf(stringResource(Res.string.warning_cached_data)),
      onDisconnect = {},
    )
  }
}

/**
 * Design-parity subject for the **cached** (offline) Device screen — the `CachedDeviceScreen`
 * state: `DeviceBody` carrying the "Cached data" warning banner. Reference
 * `design/CachedDevice.light.html`. See `docs/design-parity.md`.
 */
@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  uiMode = 0x20,
  name = "Dark",
)
@Composable
fun CachedDeviceBodyPreview() = cachedDevicePreview()

/** Cached Device screen, dark. Reference `design/CachedDevice.dark.html`. */
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  uiMode = 0x20,
  name = "Cached device — dark",
)
@Composable
fun CachedDeviceBodyDarkPreview() = cachedDevicePreview(dark = true)

/**
 * German (`de`) locale variant of [CachedDeviceBodyPreview] — the `catalog.spec.json`
 * `Device/Cached` `props:{locale:"de"}` variant. `DeviceBody`'s section headers (Channels /
 * Contacts / Rooms → Kanäle / Kontakte / Räume) and empty/warning copy come from
 * `stringResource(...)`, so this renders them in German via a `localeTag` override — which requires
 * the desktop render-engine locale fix (compose-preview plugin ≥ 0.17.1). Contact/channel names
 * stay literal.
 */
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  locale = "de",
  name = "Cached device — German",
)
@Composable
fun CachedDeviceBodyGermanPreview() = cachedDevicePreview()

/**
 * Japanese (`ja`) locale variant of [CachedDeviceBodyPreview] — the section headers and warning
 * copy come from `stringResource(...)`, so a `localeTag` override renders them in Japanese.
 * MeshCore's branded faces (Orbitron / Space Grotesk) are Latin-only, so this exercises the bundled
 * **Noto** CJK fallback appended to those families (see `MeshcoreFonts.desktop.kt`): the Kana/Han
 * resolve within the app's own typography instead of rendering tofu.
 */
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  locale = "ja",
  name = "Cached device — Japanese",
)
@Composable
fun CachedDeviceBodyJapanesePreview() = cachedDevicePreview()

/**
 * Arabic (`ar`) locale variant of [CachedDeviceBodyPreview] — exercises the bundled **Noto Sans
 * Arabic** fallback (glyph shaping) and right-to-left layout for the localized copy.
 * Contact/channel names stay literal.
 */
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  locale = "ar",
  name = "Cached device — Arabic",
)
@Composable
fun CachedDeviceBodyArabicPreview() = cachedDevicePreview()

@Composable
private fun DeviceBodyConversations(search: String? = null) {
  fun at(minutes: Long) = Instant.fromEpochSeconds(1_700_000_000 + minutes * 60)
  MeshcoreTheme {
    DeviceBody(
      self = previewSelf(),
      battery = BatteryInfo(3980, 512, 4096),
      radio = RadioSettings(869_525_000, 125_000, 10, 5),
      contacts =
        listOf(
          previewContact("alice", -1, 0x11),
          previewContact("charlie", 1, 0x22),
          previewContact("dana", 2, 0x33),
          previewContact("common-room", 0, 0x44, ContactType.ROOM),
        ),
      channels =
        listOf(ChannelInfo(0, "Public", ByteString()), ChannelInfo(1, "Emergency", ByteString())),
      contactPreviews =
        mapOf(
          previewPubKey(0x22).toHex() to
            ConversationPreview("hey — are you on tonight?", at(30), unreadCount = 2),
          previewPubKey(0x33).toHex() to
            ConversationPreview("Reached the summit, heading down", at(12), isMine = true),
        ),
      channelPreviews =
        mapOf(
          1 to
            ConversationPreview(
              "weather check in 5",
              at(20),
              senderName = "eve-hq",
              unreadCount = 120,
            ),
        ),
      search = search,
      onSearchChange = {},
      onDisconnect = {},
      onAppSettingsClick = {},
    )
  }
}

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Light")
@Preview(
  showBackground = true,
  showSystemUi = true,
  device = Devices.PIXEL_7,
  uiMode = 0x20,
  name = "Dark",
)
@Composable
fun DeviceBodyConversationsPreview() = DeviceBodyConversations()

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "Search")
@Composable
fun DeviceBodySearchPreview() = DeviceBodyConversations(search = "e")

@Preview(showBackground = true, showSystemUi = true, device = Devices.PIXEL_7, name = "No match")
@Composable
fun DeviceBodySearchEmptyPreview() = DeviceBodyConversations(search = "zulu")
