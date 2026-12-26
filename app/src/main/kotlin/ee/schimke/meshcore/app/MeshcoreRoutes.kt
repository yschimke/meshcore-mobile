package ee.schimke.meshcore.app

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Makes [route] the only screen. The scanner and the device screen are both "home", with and
 * without a connection, so Back leaves the app from either rather than going from one to the other.
 */
internal fun MutableList<NavKey>.showHome(route: NavKey) {
  if (isEmpty()) add(route) else if (first() != route) set(0, route)
  while (size > 1) removeAt(lastIndex)
}

/** Whether this screen has nothing to show until a radio is connected. */
internal val NavKey.needsConnection: Boolean
  get() =
    when (this) {
      is DeviceRoute,
      is ContactRoute,
      is ChannelRoute,
      is CommandsRoute,
      is DeviceSettingsRoute -> true
      else -> false
    }

@Serializable internal data object ScannerRoute : NavKey

@Serializable internal data object DeviceRoute : NavKey

@Serializable internal data class ContactRoute(val publicKeyHex: String) : NavKey

@Serializable internal data class ChannelRoute(val channelIndex: Int) : NavKey

@Serializable internal data class CommandsRoute(val channelIndex: Int) : NavKey

@Serializable internal data class DeviceSettingsRoute(val channelIndex: Int) : NavKey

@Serializable internal data class CachedDeviceRoute(val deviceId: String) : NavKey

@Serializable internal data object LicensesRoute : NavKey

@Serializable internal data object AppSettingsRoute : NavKey
