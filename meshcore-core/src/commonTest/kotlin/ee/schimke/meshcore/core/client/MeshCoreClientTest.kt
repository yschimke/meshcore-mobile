package ee.schimke.meshcore.core.client

import de.infix.testBalloon.framework.core.testSuite
import ee.schimke.meshcore.core.model.BatteryInfo
import ee.schimke.meshcore.core.model.RadioSettings
import ee.schimke.meshcore.core.model.SelfInfo
import ee.schimke.meshcore.core.protocol.CommandCode
import ee.schimke.meshcore.core.protocol.ResponseCode
import ee.schimke.meshcore.core.test.FakeTransport
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.io.Buffer
import kotlinx.io.bytestring.ByteString
import kotlinx.io.readByteString
import kotlinx.io.writeIntLe

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
val MeshCoreClientTest by testSuite {
  test("start sends app start frame") {
    testScope.run {
      val transport = FakeTransport()
      val client =
        MeshCoreClient(transport, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

      // start() sends AppStart then waits for SelfInfo.
      // With UnconfinedTestDispatcher the pump runs eagerly,
      // so injecting a frame immediately satisfies the wait.
      val job = launch(UnconfinedTestDispatcher(testScheduler)) { client.start(timeoutMs = 2_000) }
      transport.receive(selfInfoFrame())
      job.join()

      // First sent frame should start with CommandCode.AppStart
      assertTrue(transport.sentFrames.isNotEmpty(), "expected at least one sent frame")
      assertEquals(CommandCode.AppStart.raw, transport.sentFrames[0][0])

      client.stop()
    }
  }

  test("start times out without self info") {
    testScope.run {
      val transport = FakeTransport()
      val client = MeshCoreClient(transport, backgroundScope)

      // Don't inject any response — start() should throw
      val ex = assertFailsWith<IllegalStateException> { client.start(timeoutMs = 500) }
      assertTrue(
        ex.message!!.contains("No response"),
        "expected timeout message, got: ${ex.message}",
      )

      client.stop()
    }
  }

  test("start parses self info response") {
    testScope.run {
      val transport = FakeTransport()
      val client =
        MeshCoreClient(transport, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

      assertNull(client.selfInfo.value, "selfInfo should be null before start")

      val job = launch(UnconfinedTestDispatcher(testScheduler)) { client.start(timeoutMs = 2_000) }
      transport.receive(selfInfoFrame("my-radio"))
      job.join()

      val info = client.selfInfo.value
      assertNotNull(info, "selfInfo should be populated after start")
      assertEquals("my-radio", info.name)
      assertEquals(14, info.txPowerDbm)
      assertEquals(869_525_000, info.radio.frequencyHz)

      client.stop()
    }
  }

  test("command before start throws") {
    testScope.run {
      val transport = FakeTransport()
      val client = MeshCoreClient(transport, backgroundScope)

      // getContacts() on an unstarted client must fail fast rather than
      // hang waiting for a response the device will never send.
      assertFailsWith<IllegalStateException> { client.getContacts(timeoutMs = 100) }

      // ...and nothing should have hit the wire.
      assertTrue(transport.sentFrames.isEmpty(), "no frame should be sent before start()")
    }
  }

  test("enforce lifecycle false allows command without start") {
    testScope.run {
      val transport = FakeTransport()
      val client =
        MeshCoreClient(
          transport,
          CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
          enforceLifecycle = false,
        )

      // The escape hatch lets a consumer drive the transport without a
      // handshake — getContacts should reach the wire even though the
      // pump was never started by start().
      val job =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          runCatching { client.getContacts(timeoutMs = 100) }
        }
      job.join()

      assertTrue(
        transport.sentFrames.any { it[0] == CommandCode.GetContacts.raw },
        "GetContacts frame should be sent when lifecycle enforcement is off",
      )
    }
  }

  test("start returns started handle that issues commands") {
    testScope.run {
      val transport = FakeTransport()
      val client =
        MeshCoreClient(transport, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

      var started: StartedMeshCoreClient? = null
      val job =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          started = client.start(timeoutMs = 2_000)
        }
      transport.receive(selfInfoFrame())
      job.join()

      // start() hands back a distinct StartedMeshCoreClient handle — a raw,
      // unstarted client is deliberately not assignable to this type.
      val handle = assertNotNull(started, "start() should return a started handle")
      assertTrue(transport.sentFrames.any { it[0] == CommandCode.AppStart.raw })

      // Issuing a command through the started handle no longer throws.
      val fetch =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          runCatching { handle.getContacts(timeoutMs = 100) }
        }
      fetch.join()
      assertTrue(transport.sentFrames.any { it[0] == CommandCode.GetContacts.raw })

      client.stop()
    }
  }

  test("seed from cache populates empty state flows") {
    testScope.run {
      val transport = FakeTransport()
      val client = MeshCoreClient(transport, backgroundScope)

      val cachedSelf =
        SelfInfo(
          advertType = 1,
          txPowerDbm = 10,
          maxPowerDbm = 20,
          publicKey =
            ee.schimke.meshcore.core.model.PublicKey.fromBytes(ByteString(*ByteArray(32) { 0x01 })),
          latitude = 51.0,
          longitude = -0.1,
          multiAcks = 0,
          advertLocationPolicy = 0,
          telemetryFlags = 0,
          manualAddContacts = 0,
          radio = RadioSettings(868_000_000, 125_000, 12, 5),
          name = "cached-node",
        )
      val cachedBattery = BatteryInfo(3800, 100, 4096)

      client.seedFromCache(selfInfo = cachedSelf, battery = cachedBattery)

      assertEquals("cached-node", client.selfInfo.value?.name)
      assertEquals(3800, client.battery.value?.millivolts)
      assertTrue(client.contacts.value.isEmpty(), "contacts should remain empty")
    }
  }

  test("seed from cache does not override live data") {
    testScope.run {
      val transport = FakeTransport()
      val client =
        MeshCoreClient(transport, CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

      // Start and receive live SelfInfo
      val job = launch(UnconfinedTestDispatcher(testScheduler)) { client.start(timeoutMs = 2_000) }
      transport.receive(selfInfoFrame("live-node"))
      job.join()

      // Now seed with different cached data — should NOT override
      val cached =
        SelfInfo(
          advertType = 1,
          txPowerDbm = 0,
          maxPowerDbm = 0,
          publicKey =
            ee.schimke.meshcore.core.model.PublicKey.fromBytes(ByteString(*ByteArray(32) { 0x00 })),
          latitude = 0.0,
          longitude = 0.0,
          multiAcks = 0,
          advertLocationPolicy = 0,
          telemetryFlags = 0,
          manualAddContacts = 0,
          radio = RadioSettings(0, 0, 0, 0),
          name = "stale-cached",
        )
      client.seedFromCache(selfInfo = cached)

      assertEquals("live-node", client.selfInfo.value?.name, "live data should not be overridden")

      client.stop()
    }
  }
}

/**
 * Build a minimal SelfInfo response frame:
 * [ResponseCode.SelfInfo][advType:u8][txPwr:i8][maxPwr:i8][pubkey:32][lat:i32le][lon:i32le]
 * [multiAcks:u8][advPolicy:u8][telemetry:u8][manualAdd:u8][freq:i32le][bw:i32le][sf:u8][cr:u8][name\0]
 */
private fun selfInfoFrame(name: String = "test-node"): ByteString {
  val buf = Buffer()
  buf.writeByte(ResponseCode.SelfInfo.raw) // code
  buf.writeByte(1) // advType
  buf.writeByte(14) // txPower
  buf.writeByte(22) // maxPower
  buf.write(ByteArray(32) { 0xAB.toByte() }) // public key
  buf.writeIntLe(53_000_000) // lat * 1_000_000
  buf.writeIntLe(-1_500_000) // lon * 1_000_000
  buf.writeByte(0) // multiAcks
  buf.writeByte(0) // advertLocationPolicy
  buf.writeByte(0) // telemetryFlags
  buf.writeByte(0) // manualAddContacts
  buf.writeIntLe(869_525_000) // freq Hz
  buf.writeIntLe(125_000) // bandwidth Hz
  buf.writeByte(10) // spreading factor
  buf.writeByte(5) // coding rate
  buf.write(name.encodeToByteArray())
  buf.writeByte(0) // null terminator
  return buf.readByteString()
}
