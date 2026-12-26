@file:OptIn(
  androidx.compose.material3.ExperimentalMaterial3Api::class,
  androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package ee.schimke.meshcore.components.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.cd_back
import ee.schimke.meshcore.components.generated.resources.cd_collapse
import ee.schimke.meshcore.components.generated.resources.cd_disconnect
import ee.schimke.meshcore.components.generated.resources.cd_dismiss
import ee.schimke.meshcore.components.generated.resources.cd_expand
import ee.schimke.meshcore.components.generated.resources.cd_more
import ee.schimke.meshcore.components.generated.resources.cd_new_message
import ee.schimke.meshcore.components.generated.resources.cd_settings
import ee.schimke.meshcore.components.generated.resources.device_loading
import ee.schimke.meshcore.components.generated.resources.empty_channels
import ee.schimke.meshcore.components.generated.resources.label_contacts
import ee.schimke.meshcore.components.generated.resources.label_device_settings
import ee.schimke.meshcore.components.generated.resources.label_rooms
import ee.schimke.meshcore.components.generated.resources.loading_contacts
import ee.schimke.meshcore.components.generated.resources.menu_commands
import ee.schimke.meshcore.components.generated.resources.search_empty
import ee.schimke.meshcore.components.generated.resources.search_hint
import ee.schimke.meshcore.components.generated.resources.section_channels
import ee.schimke.meshcore.components.generated.resources.section_contacts
import ee.schimke.meshcore.components.generated.resources.section_repeaters
import ee.schimke.meshcore.components.generated.resources.section_rooms
import ee.schimke.meshcore.components.generated.resources.section_sensors
import ee.schimke.meshcore.components.ui.icons.MeshIcons
import ee.schimke.meshcore.components.ui.theme.Dimens
import ee.schimke.meshcore.components.ui.theme.Section
import ee.schimke.meshcore.components.ui.theme.SectionStates
import ee.schimke.meshcore.core.model.BatteryInfo
import ee.schimke.meshcore.core.model.ChannelInfo
import ee.schimke.meshcore.core.model.Contact
import ee.schimke.meshcore.core.model.ContactType
import ee.schimke.meshcore.core.model.RadioSettings
import ee.schimke.meshcore.core.model.SelfInfo
import org.jetbrains.compose.resources.stringResource

const val COMMANDS_CHANNEL_NAME = "meshcore-commands"

// DeviceBody + helpers, extracted from the app so the Device screen renders on
// the CMP desktop target (design-parity). The stateful DeviceScreen/ConnectedDevice
// wrappers stay in :app.

sealed class LastMessageInfo {
  abstract val text: String
  abstract val snr: Int

  data class Dm(
    val contactKeyHex: String,
    val contactName: String?,
    override val text: String,
    override val snr: Int,
  ) : LastMessageInfo()

  data class Channel(
    val channelIndex: Int,
    val channelName: String?,
    val sender: String?,
    override val text: String,
    override val snr: Int,
  ) : LastMessageInfo()
}

/**
 * The Device screen. The top bar's menu holds "Device settings", "Commands" (only with
 * [developerMode]), the app's own "Settings" and "Disconnect"; an entry whose callback is null is
 * left out. [onBack] adds a back arrow, for a device shown without a connection.
 *
 * [contactPreviews] (by public key in hex) and [channelPreviews] (by index) add each conversation's
 * latest message and unread count to its row, and put the most recent conversations first.
 *
 * [search] is what is typed into the search field, or null while it is closed. A null
 * [onSearchChange] leaves search out.
 */
@Composable
fun DeviceBody(
  self: SelfInfo?,
  battery: BatteryInfo?,
  radio: RadioSettings?,
  contacts: List<Contact>,
  onDisconnect: (() -> Unit)?,
  modifier: Modifier = Modifier,
  contactsLoading: Boolean = false,
  contactsRefreshing: Boolean = false,
  channels: List<ChannelInfo> = emptyList(),
  sectionStates: SectionStates = SectionStates(),
  onSectionExpandedChange: (Section, Boolean) -> Unit = { _, _ -> },
  lastMessage: LastMessageInfo? = null,
  onLastMessageClick: (LastMessageInfo) -> Unit = {},
  contactPreviews: Map<String, ConversationPreview> = emptyMap(),
  channelPreviews: Map<Int, ConversationPreview> = emptyMap(),
  search: String? = null,
  onSearchChange: ((String?) -> Unit)? = null,
  onContactClick: (Contact) -> Unit = {},
  onChannelClick: (ChannelInfo) -> Unit = {},
  onCommandsClick: () -> Unit = {},
  onSettingsClick: (() -> Unit)? = {},
  onAppSettingsClick: (() -> Unit)? = null,
  onBack: (() -> Unit)? = null,
  developerMode: Boolean = false,
  warnings: List<String> = emptyList(),
  onDismissWarning: (String) -> Unit = {},
) {
  val scroll = rememberScrollState()
  val searching = search != null && onSearchChange != null
  val query = if (searching) search.trim() else ""

  Scaffold(
    modifier = modifier,
    topBar = {
      TopAppBar(
        title = {
          if (searching) {
            SearchField(search, onSearchChange)
          } else if (self != null) {
            Text(text = self.name, style = MaterialTheme.typography.titleLarge)
          } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
              CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
              Spacer(Modifier.size(Dimens.S))
              Text(
                text = stringResource(Res.string.device_loading),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        },
        navigationIcon = {
          val back = if (searching) ({ onSearchChange(null) }) else onBack
          if (back != null) {
            IconButton(onClick = back) {
              Icon(MeshIcons.ArrowBack, contentDescription = stringResource(Res.string.cd_back))
            }
          }
        },
        actions = {
          if (searching) return@TopAppBar
          if (onSearchChange != null && (contacts.isNotEmpty() || channels.isNotEmpty())) {
            IconButton(onClick = { onSearchChange("") }) {
              Icon(MeshIcons.Search, contentDescription = stringResource(Res.string.search_hint))
            }
          }
          if (onDisconnect != null || onSettingsClick != null || developerMode) {
            DeviceMenu(
              onCommandsClick = if (developerMode) onCommandsClick else null,
              onSettingsClick = onSettingsClick,
              onAppSettingsClick = onAppSettingsClick,
              onDisconnect = onDisconnect,
            )
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
          ),
      )
    },
    containerColor = MaterialTheme.colorScheme.surface,
  ) { padding ->
    Column(
      modifier =
        Modifier.padding(padding)
          .fillMaxSize()
          .verticalScrollbar(scroll)
          .verticalScroll(scroll)
          .padding(horizontal = Dimens.ScreenPadding, vertical = Dimens.S),
      verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
    ) {
      if (!searching) DeviceSummaryCard(self = self, radio = radio, battery = battery)

      warnings.forEach { warning ->
        WarningBanner(warning, onDismiss = { onDismissWarning(warning) })
      }

      if (!searching)
        lastMessage?.let { LastMessageBanner(it, onClick = { onLastMessageClick(it) }) }

      // Split contacts by type. Remembered on the list: battery/radio updates recompose this body
      // without the contacts changing, and shouldn't re-scan the whole list each time.
      val contactsByType =
        remember(contacts, contactPreviews, query) {
          contacts
            .filter { it.matches(query) }
            .newestFirst { contactPreviews[it.publicKey.toHex()] }
            .groupBy { it.type }
        }
      val chatContacts = contactsByType[ContactType.CHAT].orEmpty()
      val rooms = contactsByType[ContactType.ROOM].orEmpty()
      val repeaters = contactsByType[ContactType.REPEATER].orEmpty()
      val sensors = contactsByType[ContactType.SENSOR].orEmpty()

      // Subtle wavy progress bar while refreshing with cached data visible
      val motionScheme = MaterialTheme.motionScheme
      val sectionEnter =
        expandVertically(motionScheme.defaultSpatialSpec()) + fadeIn(motionScheme.fastEffectsSpec())
      val sectionExit =
        shrinkVertically(motionScheme.defaultSpatialSpec()) +
          fadeOut(motionScheme.fastEffectsSpec())

      AnimatedVisibility(
        visible = contactsRefreshing,
        enter = sectionEnter,
        exit = sectionExit,
      ) {
        LinearWavyProgressIndicator(
          modifier = Modifier.fillMaxWidth(),
          color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
          trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
      }

      // --- Commands channel (hidden from regular channels list) ---
      val regularChannels =
        remember(channels, channelPreviews, query) {
          channels
            .filter {
              it.name != COMMANDS_CHANNEL_NAME && it.name.contains(query, ignoreCase = true)
            }
            .newestFirst { channelPreviews[it.index] }
        }

      @Composable
      fun DeviceSection(
        section: Section,
        title: String,
        expanded: Boolean,
        unread: Int,
        content: @Composable ColumnScope.() -> Unit,
      ) {
        CollapsibleSection(
          title = title,
          // Results are always in view: a collapsed section would hide a match.
          expanded = expanded || searching,
          unread = unread,
          onToggle = if (searching) null else ({ onSectionExpandedChange(section, !expanded) }),
          enter = sectionEnter,
          exit = sectionExit,
          content = content,
        )
      }

      @Composable
      fun ContactSection(
        section: Section,
        title: String,
        expanded: Boolean,
        entries: List<Contact>,
        openable: Boolean = true,
      ) {
        DeviceSection(section, title, expanded, entries.unreadCount(contactPreviews)) {
          entries.forEach { contact ->
            ContactRow(
              contact,
              preview = contactPreviews[contact.publicKey.toHex()],
              onClick = if (openable) ({ onContactClick(contact) }) else null,
            )
          }
        }
      }

      if (regularChannels.isNotEmpty() || !searching) {
        DeviceSection(
          Section.CHANNELS,
          stringResource(Res.string.section_channels, regularChannels.size),
          sectionStates.channelsExpanded,
          unread = regularChannels.sumOf { channelPreviews[it.index]?.unreadCount ?: 0 },
        ) {
          if (regularChannels.isEmpty()) {
            Text(
              text = stringResource(Res.string.empty_channels),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(vertical = Dimens.S),
            )
          }
          regularChannels.forEach { channel ->
            ChannelRow(
              channel,
              preview = channelPreviews[channel.index],
              onClick = { onChannelClick(channel) },
            )
          }
        }
      }

      // --- Contacts (DM-able peers) ---
      if (contactsLoading) {
        DeviceSection(
          Section.CONTACTS,
          stringResource(Res.string.label_contacts),
          sectionStates.contactsExpanded,
          unread = 0,
        ) {
          LoadingPlaceholder(stringResource(Res.string.loading_contacts))
        }
      } else if (chatContacts.isEmpty() && !searching) {
        DeviceSection(
          Section.CONTACTS,
          stringResource(Res.string.section_contacts, 0),
          sectionStates.contactsExpanded,
          unread = 0,
        ) {
          ContactListEmpty()
        }
      } else if (chatContacts.isNotEmpty()) {
        ContactSection(
          Section.CONTACTS,
          stringResource(Res.string.section_contacts, chatContacts.size),
          sectionStates.contactsExpanded,
          chatContacts,
        )
      }

      if (contactsLoading || rooms.isNotEmpty()) {
        ContactSection(
          Section.ROOMS,
          if (contactsLoading) stringResource(Res.string.label_rooms)
          else stringResource(Res.string.section_rooms, rooms.size),
          sectionStates.roomsExpanded,
          rooms,
        )
      }

      if (repeaters.isNotEmpty()) {
        ContactSection(
          Section.REPEATERS,
          stringResource(Res.string.section_repeaters, repeaters.size),
          sectionStates.repeatersExpanded,
          repeaters,
        )
      }

      if (sensors.isNotEmpty()) {
        ContactSection(
          Section.SENSORS,
          stringResource(Res.string.section_sensors, sensors.size),
          sectionStates.sensorsExpanded,
          sensors,
          openable = false,
        )
      }

      if (searching && !contactsLoading && regularChannels.isEmpty() && contactsByType.isEmpty()) {
        Text(
          text = stringResource(Res.string.search_empty, query),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(vertical = Dimens.L),
        )
      }

      Spacer(Modifier.size(Dimens.L))
    }
  }
}

/** Matches on the name, or on the start of the public key as the device screen shows it. */
private fun Contact.matches(query: String): Boolean =
  name.contains(query, ignoreCase = true) || publicKey.toHex().startsWith(query, ignoreCase = true)

private fun List<Contact>.unreadCount(previews: Map<String, ConversationPreview>): Int = sumOf {
  previews[it.publicKey.toHex()]?.unreadCount ?: 0
}

@Composable
private fun SearchField(value: String, onValueChange: (String?) -> Unit) {
  val focusRequester = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  // Only for a search that is just starting: coming back to results shouldn't raise the keyboard.
  LaunchedEffect(Unit) { if (value.isEmpty()) focusRequester.requestFocus() }
  TextField(
    value = value,
    onValueChange = onValueChange,
    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
    placeholder = {
      Text(stringResource(Res.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis)
    },
    singleLine = true,
    textStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
    colors =
      TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
      ),
  )
}

/**
 * The top bar's overflow menu. Every action is labelled; a null callback leaves its entry out. When
 * "Disconnect" is the only action (desktop and web), it is a plain button instead of a menu of one.
 */
@Composable
private fun DeviceMenu(
  onCommandsClick: (() -> Unit)?,
  onSettingsClick: (() -> Unit)?,
  onAppSettingsClick: (() -> Unit)?,
  onDisconnect: (() -> Unit)?,
) {
  if (
    onDisconnect != null &&
      onCommandsClick == null &&
      onSettingsClick == null &&
      onAppSettingsClick == null
  ) {
    IconButton(onClick = onDisconnect) {
      Icon(MeshIcons.Logout, contentDescription = stringResource(Res.string.cd_disconnect))
    }
    return
  }
  var open by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { open = true }) {
      Icon(MeshIcons.MoreVert, contentDescription = stringResource(Res.string.cd_more))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      @Composable
      fun Entry(label: String, icon: ImageVector, onClick: (() -> Unit)?) {
        if (onClick == null) return
        DropdownMenuItem(
          text = { Text(label) },
          leadingIcon = { Icon(icon, contentDescription = null) },
          onClick = {
            open = false
            onClick()
          },
        )
      }
      Entry(stringResource(Res.string.label_device_settings), MeshIcons.Router, onSettingsClick)
      Entry(stringResource(Res.string.menu_commands), MeshIcons.Terminal, onCommandsClick)
      Entry(stringResource(Res.string.cd_settings), MeshIcons.Settings, onAppSettingsClick)
      Entry(stringResource(Res.string.cd_disconnect), MeshIcons.Logout, onDisconnect)
    }
  }
}

@Composable
private fun LoadingPlaceholder(text: String) {
  Box(
    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
    contentAlignment = Alignment.Center,
  ) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      LoadingIndicator(modifier = Modifier.size(36.dp))
      Spacer(Modifier.height(8.dp))
      Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/** A section header and its rows. A null [onToggle] means the section can't be collapsed. */
@Composable
private fun CollapsibleSection(
  title: String,
  expanded: Boolean,
  unread: Int,
  onToggle: (() -> Unit)?,
  enter: EnterTransition,
  exit: ExitTransition,
  content: @Composable ColumnScope.() -> Unit,
) {
  val rotation by
    animateFloatAsState(
      targetValue = if (expanded) 180f else 0f,
      animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
      label = "sectionChevron",
    )
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Dimens.S),
    modifier =
      Modifier.fillMaxWidth()
        .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
        .padding(vertical = Dimens.XS),
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(1f),
    )
    // Expanded, the rows show their own.
    if (unread > 0 && !expanded) UnreadBadge(unread)
    if (onToggle != null) {
      Icon(
        imageVector = MeshIcons.ExpandMore,
        contentDescription =
          if (expanded) stringResource(Res.string.cd_collapse)
          else stringResource(Res.string.cd_expand),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation },
      )
    }
  }
  AnimatedVisibility(visible = expanded, enter = enter, exit = exit) {
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.CardGap), content = content)
  }
}

@Composable
private fun LastMessageBanner(info: LastMessageInfo, onClick: () -> Unit) {
  val origin =
    when (info) {
      is LastMessageInfo.Dm -> info.contactName ?: info.contactKeyHex.take(12)
      is LastMessageInfo.Channel ->
        buildString {
          append("#")
          append(info.channelName ?: info.channelIndex.toString())
          info.sender?.let { append(" · $it") }
        }
    }
  OutlinedCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
      Icon(
        imageVector = MeshIcons.Message,
        contentDescription = stringResource(Res.string.cd_new_message),
        tint = MaterialTheme.colorScheme.primary,
      )
      Spacer(Modifier.size(Dimens.S))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = origin,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
        Text(
          text = info.text,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun WarningBanner(text: String, onDismiss: () -> Unit) {
  androidx.compose.material3.Surface(
    shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    color = MaterialTheme.colorScheme.tertiaryContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(start = 12.dp, end = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = MeshIcons.WarningAmber,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.size(Dimens.S))
      Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
      )
      IconButton(onClick = onDismiss) {
        Icon(
          imageVector = MeshIcons.Close,
          contentDescription = stringResource(Res.string.cd_dismiss),
          tint = MaterialTheme.colorScheme.onTertiaryContainer,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}
