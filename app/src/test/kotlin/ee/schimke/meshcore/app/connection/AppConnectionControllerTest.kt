package ee.schimke.meshcore.app.connection

import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import ee.schimke.meshcore.core.manager.MeshCoreManager
import ee.schimke.meshcore.data.createMeshcoreDatabase
import ee.schimke.meshcore.data.repository.MeshcoreRepository
import ee.schimke.meshcore.data.repository.SavedDevice
import ee.schimke.meshcore.data.repository.SavedTransport
import ee.schimke.meshcore.session.ConnectionRequest
import ee.schimke.meshcore.session.ResolvedConnection
import ee.schimke.meshcore.session.TransportFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.robolectric.RuntimeEnvironment

internal class AppConnectionControllerTestContent :
  RobolectricTestSuiteContent({
    test("retry repeats it") {
      val factory = FailingFactory()
      val controller = controller(factory)

      controller.requestConnect(ConnectionRequest.Tcp("10.0.0.1", 5000))
      assertTrue((controller.state.value as ConnectionUiState.Failed).canRetry)
      controller.retry()

      assertEquals(List(2) { ConnectionRequest.Tcp("10.0.0.1", 5000) }, factory.requests)
    }

    test("no retry when idle") {
      val factory = FailingFactory()
      val controller = controller(factory)

      controller.requestConnect(ConnectionRequest.Tcp("10.0.0.1", 5000))
      controller.dismissError()
      controller.retry()

      assertEquals(1, factory.requests.size)
    }

    test("saved USB can't retry") {
      val controller = controller(FailingFactory())
      controller.requestReconnect(
        SavedDevice(
          id = "usb:x",
          label = "usb",
          transport = SavedTransport.Usb("Cdc", 1, 2),
          favorite = false,
          lastConnectedAtMs = 0,
        ),
      )
      assertFalse((controller.state.value as ConnectionUiState.Failed).canRetry)
    }
  })

/** Fails every request before a transport exists, as a missing radio or permission would. */
private class FailingFactory : TransportFactory {
  val requests = mutableListOf<ConnectionRequest>()

  override fun resolve(request: ConnectionRequest): ResolvedConnection {
    requests += request
    error("unreachable")
  }
}

private fun controller(factory: TransportFactory): AppConnectionController {
  val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
  return AppConnectionController(
    manager = MeshCoreManager(scope),
    // Never queried: these requests fail before a device is known.
    repository = MeshcoreRepository(createMeshcoreDatabase(RuntimeEnvironment.getApplication())),
    transportFactory = factory,
    scope = scope,
  )
}
