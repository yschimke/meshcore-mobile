package ee.schimke.meshcore.app

import androidx.navigation3.runtime.NavKey
import de.infix.testBalloon.framework.core.testSuite
import org.junit.Assert.assertEquals

val MeshcoreRoutesTest by testSuite {
  testSuite("showHome leaves only the home screen") {
    for ((name, stack) in
      listOf<Pair<String, List<NavKey>>>(
        "empty" to emptyList(),
        "already home" to listOf(ScannerRoute),
        "other home" to listOf(DeviceRoute),
        "conversation open" to listOf(DeviceRoute, ChannelRoute(1)),
        "home on top" to listOf(DeviceRoute, ScannerRoute),
      )) {
      test(name) {
        val backStack = stack.toMutableList()
        backStack.showHome(ScannerRoute)
        assertEquals(listOf<NavKey>(ScannerRoute), backStack)
      }
    }
  }

  testSuite("needsConnection") {
    for ((route, expected) in
      listOf<Pair<NavKey, Boolean>>(
        DeviceRoute to true,
        ContactRoute("11") to true,
        ChannelRoute(1) to true,
        CommandsRoute(1) to true,
        DeviceSettingsRoute(1) to true,
        ScannerRoute to false,
        CachedDeviceRoute("ble:aa") to false,
        AppSettingsRoute to false,
        LicensesRoute to false,
      )) {
      test("$route") { assertEquals(expected, route.needsConnection) }
    }
  }
}
