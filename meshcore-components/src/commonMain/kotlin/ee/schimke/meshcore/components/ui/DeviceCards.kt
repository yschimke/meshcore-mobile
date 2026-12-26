package ee.schimke.meshcore.components.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.cd_battery
import ee.schimke.meshcore.components.generated.resources.cd_channel
import ee.schimke.meshcore.components.generated.resources.cd_public_key
import ee.schimke.meshcore.components.generated.resources.cd_radio
import ee.schimke.meshcore.components.generated.resources.cd_storage
import ee.schimke.meshcore.components.generated.resources.channel_index
import ee.schimke.meshcore.components.generated.resources.contact_type_contact
import ee.schimke.meshcore.components.generated.resources.contact_type_repeater
import ee.schimke.meshcore.components.generated.resources.contact_type_room
import ee.schimke.meshcore.components.generated.resources.contact_type_sensor
import ee.schimke.meshcore.components.generated.resources.label_device
import ee.schimke.meshcore.components.generated.resources.label_no_contacts
import ee.schimke.meshcore.components.generated.resources.preview_you
import ee.schimke.meshcore.components.generated.resources.route_direct
import ee.schimke.meshcore.components.generated.resources.route_flood
import ee.schimke.meshcore.components.generated.resources.route_hops
import ee.schimke.meshcore.components.generated.resources.unread_messages
import ee.schimke.meshcore.components.ui.icons.MeshIcons
import ee.schimke.meshcore.components.ui.theme.Dimens
import ee.schimke.meshcore.core.model.BatteryInfo
import ee.schimke.meshcore.core.model.ChannelInfo
import ee.schimke.meshcore.core.model.Contact
import ee.schimke.meshcore.core.model.ContactType
import ee.schimke.meshcore.core.model.RadioSettings
import ee.schimke.meshcore.core.model.SelfInfo
import kotlin.time.Instant
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Elevated "hero" card showing identity + radio + battery for the currently connected MeshCore
 * device. This is the one card per screen that earns extra visual weight, hence
 * `surfaceContainer` + elevation.
 *
 * Each detail defaults to null, its not-yet-reported state: with none supplied the card is the
 * placeholder shown before a device answers, which a design can place without device data.
 */
@Composable
fun DeviceSummaryCard(
  modifier: Modifier = Modifier,
  self: SelfInfo? = null,
  radio: RadioSettings? = null,
  battery: BatteryInfo? = null,
) {
  Card(
    modifier = modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
  ) {
    Column(
      modifier = Modifier.padding(16.dp).animateContentSize(),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = self?.name ?: stringResource(Res.string.label_device),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      PubkeyLine(self?.publicKey?.toHex())
      radio?.let { RadioLine(it) }
      battery?.let { BatterySection(it) }
    }
  }
}

@Composable
private fun PubkeyLine(hex: String?) {
  IconLabelRow(
    icon = MeshIcons.Fingerprint,
    contentDescription = stringResource(Res.string.cd_public_key),
  ) {
    Text(
      text = hex?.take(16) ?: "—",
      style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
fun RadioLine(radio: RadioSettings, modifier: Modifier = Modifier) {
  IconLabelRow(
    icon = MeshIcons.Wifi,
    contentDescription = stringResource(Res.string.cd_radio),
    modifier = modifier,
  ) {
    Text(
      text =
        buildString {
          val kilohertz = (radio.frequencyHz + 500) / 1000
          append(kilohertz / 1000)
          append('.')
          append((kilohertz % 1000).toString().padStart(3, '0'))
          append(" MHz · BW ")
          append(radio.bandwidthHz / 1000)
          append(" kHz · SF ")
          append(radio.spreadingFactor)
          append(" · CR ")
          append(radio.codingRate)
        },
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
    )
  }
}

@Composable
fun BatterySection(battery: BatteryInfo, modifier: Modifier = Modifier) {
  val percent = battery.estimatePercent().coerceIn(0, 100)
  val warn = percent < 30
  val tint =
    if (warn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
  val icon =
    when {
      percent >= 80 -> MeshIcons.BatteryFull
      percent >= 50 -> MeshIcons.Battery6Bar
      percent >= 25 -> MeshIcons.Battery3Bar
      else -> MeshIcons.Battery1Bar
    }
  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Icon(
        icon,
        contentDescription = stringResource(Res.string.cd_battery),
        tint = tint,
        modifier = Modifier.size(18.dp),
      )
      Text(
        text = "  $percent% · ${battery.millivolts} mV",
        style = MaterialTheme.typography.bodyMedium,
        color =
          if (warn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
      )
    }
    val animatedProgress by animateFloatAsState(targetValue = percent / 100f, label = "battery")
    LinearProgressIndicator(
      progress = { animatedProgress },
      modifier = Modifier.fillMaxWidth(),
      color = if (warn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
      trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    )
    IconLabelRow(
      icon = MeshIcons.Storage,
      contentDescription = stringResource(Res.string.cd_storage),
    ) {
      Text(
        text = "${battery.storageUsedKb} / ${battery.storageTotalKb} kB",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun IconLabelRow(
  icon: ImageVector,
  contentDescription: String,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
    Icon(
      imageVector = icon,
      contentDescription = contentDescription,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(16.dp),
    )
    // Layout spacing carries no glyphs. Resolving a font for an invisible two-space Text
    // recorded Space Grotesk even when the SVG contained only the title and key faces.
    Spacer(Modifier.width(8.dp))
    content()
  }
}

// --- Conversation rows ----------------------------------------------------

/** The latest message of a conversation, shown in its contact or channel row. */
@Immutable
data class ConversationPreview(
  val text: String,
  val timestamp: Instant,
  val isMine: Boolean = false,
  /** Who wrote it, for a channel. */
  val senderName: String? = null,
  val unreadCount: Int = 0,
)

/** The most recent conversation first; entries without messages keep their order at the end. */
internal fun <T> List<T>.newestFirst(preview: (T) -> ConversationPreview?): List<T> =
  sortedByDescending {
    preview(it)?.timestamp ?: Instant.DISTANT_PAST
  }

/** How many messages are unread. Shows at most "99+", and reads out the exact number. */
@Composable
internal fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
  val description = pluralStringResource(Res.plurals.unread_messages, count, count)
  Badge(
    modifier = modifier.clearAndSetSemantics { contentDescription = description },
    containerColor = MaterialTheme.colorScheme.primary,
    contentColor = MaterialTheme.colorScheme.onPrimary,
  ) {
    Text(if (count > 99) "99+" else count.toString())
  }
}

/**
 * Name and second line of a contact or channel row. The second line is the latest message, or
 * [summary] when there is none.
 */
@Composable
private fun RowScope.ConversationText(
  title: String,
  summary: String,
  preview: ConversationPreview?,
) {
  val unread = preview?.unreadCount ?: 0
  val secondLine =
    when {
      preview == null -> summary
      preview.isMine -> stringResource(Res.string.preview_you, preview.text)
      preview.senderName != null -> "${preview.senderName}: ${preview.text}"
      else -> preview.text
    }
  Column(
    modifier = Modifier.weight(1f).padding(start = Dimens.M),
    verticalArrangement = Arrangement.spacedBy(Dimens.XXS),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(Dimens.S),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = if (unread > 0) FontWeight.Bold else null,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (preview != null) {
        Text(
          text = formatChatTimestamp(preview.timestamp),
          style = MaterialTheme.typography.labelSmall,
          color =
            if (unread > 0) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(Dimens.S),
    ) {
      Text(
        text = secondLine.replace('\n', ' '),
        style = MaterialTheme.typography.bodySmall,
        color =
          if (unread > 0) MaterialTheme.colorScheme.onSurface
          else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (unread > 0) UnreadBadge(unread)
    }
  }
}

// --- Contacts -------------------------------------------------------------

private fun Contact.iconFor(): ImageVector =
  when (type) {
    ContactType.REPEATER -> MeshIcons.Router
    ContactType.ROOM -> MeshIcons.Groups
    ContactType.SENSOR -> MeshIcons.Sensors
    else -> MeshIcons.Person
  }

@Composable
private fun Contact.typeLabel(): String =
  when (type) {
    ContactType.REPEATER -> stringResource(Res.string.contact_type_repeater)
    ContactType.ROOM -> stringResource(Res.string.contact_type_room)
    ContactType.SENSOR -> stringResource(Res.string.contact_type_sensor)
    else -> stringResource(Res.string.contact_type_contact)
  }

/** How messages reach this contact: "Direct", "2 hops", or "Flood" when no route is known. */
@Composable
private fun Contact.routeLabel(): String =
  when {
    isFlood -> stringResource(Res.string.route_flood)
    pathLength == 0 -> stringResource(Res.string.route_direct)
    else -> pluralStringResource(Res.plurals.route_hops, pathLength, pathLength)
  }

/** One-line summary of a contact, e.g. "Repeater · 2 hops". */
@Composable fun Contact.summaryLabel(): String = typeLabel() + " · " + routeLabel()

/**
 * Row for a single contact. Uses a filled card with a leading type icon in a tinted circle so
 * contact kinds are distinguishable at a glance. [preview] adds the latest message.
 */
@Composable
fun ContactRow(
  contact: Contact,
  modifier: Modifier = Modifier,
  preview: ConversationPreview? = null,
  onClick: (() -> Unit)? = null,
) {
  val typeLabel = contact.typeLabel()
  Card(
    modifier = modifier.fillMaxWidth(),
    onClick = onClick ?: {},
    enabled = onClick != null,
    colors =
      CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.size(36.dp),
      ) {
        Row(
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = contact.iconFor(),
            contentDescription = typeLabel,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp).align(Alignment.CenterVertically),
          )
        }
      }
      ConversationText(contact.name, contact.summaryLabel(), preview)
    }
  }
}

/**
 * Scrollable list of contacts. `state` is hoisted so callers can attach a scrollbar overlay (see
 * `Modifier.verticalScrollbar` in the app module).
 */
@Composable
fun ContactList(
  contacts: List<Contact>,
  modifier: Modifier = Modifier,
  onContactClick: ((Contact) -> Unit)? = null,
  state: LazyListState = rememberLazyListState(),
) {
  LazyColumn(
    modifier = modifier.verticalScrollbar(state),
    state = state,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    // Hex rather than hashCode(): a hash collision between two keys would be a duplicate-key crash.
    items(contacts, key = { it.publicKey.toHex() }, contentType = { "contact" }) { contact ->
      ContactRow(
        contact = contact,
        onClick = onContactClick?.let { { it(contact) } },
        modifier = Modifier.animateItem(),
      )
    }
  }
}

/**
 * Inline helper shown when a list of contacts is empty. Kept here because the empty state is part
 * of the ContactList contract.
 */
@Composable
fun ContactListEmpty(modifier: Modifier = Modifier) {
  Row(
    modifier = modifier.fillMaxWidth().padding(vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.Center,
  ) {
    Icon(
      imageVector = MeshIcons.Person,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(20.dp),
    )
    Spacer(Modifier.size(8.dp))
    Text(
      text = stringResource(Res.string.label_no_contacts),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

// --- Channels ----------------------------------------------------------------

@Composable
fun ChannelRow(
  channel: ChannelInfo,
  modifier: Modifier = Modifier,
  preview: ConversationPreview? = null,
  onClick: (() -> Unit)? = null,
) {
  val channelLabel = stringResource(Res.string.channel_index, channel.index)
  Card(
    modifier = modifier.fillMaxWidth(),
    onClick = onClick ?: {},
    enabled = onClick != null,
    colors =
      CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.size(36.dp),
      ) {
        Row(
          horizontalArrangement = Arrangement.Center,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = MeshIcons.Groups,
            contentDescription = stringResource(Res.string.cd_channel),
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(20.dp).align(Alignment.CenterVertically),
          )
        }
      }
      ConversationText(channel.name.ifBlank { channelLabel }, channelLabel, preview)
    }
  }
}

@Composable
fun ChannelList(
  channels: List<ChannelInfo>,
  modifier: Modifier = Modifier,
  onChannelClick: ((ChannelInfo) -> Unit)? = null,
  state: LazyListState = rememberLazyListState(),
) {
  LazyColumn(
    modifier = modifier.verticalScrollbar(state),
    state = state,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(channels, key = { it.index }, contentType = { "channel" }) { channel ->
      ChannelRow(
        channel = channel,
        onClick = onChannelClick?.let { { it(channel) } },
        modifier = Modifier.animateItem(),
      )
    }
  }
}
