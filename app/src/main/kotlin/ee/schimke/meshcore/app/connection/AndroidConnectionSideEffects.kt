package ee.schimke.meshcore.app.connection

import android.content.Context
import android.util.Log
import ee.schimke.meshcore.app.ble.DevicePresenceManager
import ee.schimke.meshcore.app.service.MeshcoreConnectionService
import ee.schimke.meshcore.app.service.MessageNotifier
import ee.schimke.meshcore.app.widget.PeriodicRefreshWorker
import ee.schimke.meshcore.core.client.MeshCoreClient
import ee.schimke.meshcore.core.model.MeshEvent
import ee.schimke.meshcore.data.repository.MeshcoreRepository
import ee.schimke.meshcore.data.repository.SavedDevice
import ee.schimke.meshcore.data.repository.SavedTransport
import ee.schimke.meshcore.data.repository.toBattery
import ee.schimke.meshcore.data.repository.toDeviceInfo
import ee.schimke.meshcore.data.repository.toRadio
import ee.schimke.meshcore.data.repository.toSelfInfo
import ee.schimke.meshcore.data.sync.MessagePersister
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val TAG = "MeshConnect"

/**
 * Android implementation of [ConnectionSideEffects]: seeds/persists Room data on connect, runs the
 * foreground service, message persister and data refresh, and wires background refresh + presence
 * observation when the favorite changes.
 */
class AndroidConnectionSideEffects(
  private val appContext: Context,
  private val repository: MeshcoreRepository,
  private val scope: CoroutineScope,
  private val notifier: MessageNotifier? = null,
  private val onWarning: (String) -> Unit = {},
) : ConnectionSideEffects {

  @Volatile private var persisterJob: Job? = null
  @Volatile private var fetchJob: Job? = null
  @Volatile private var syncJob: Job? = null
  @Volatile private var notifierJob: Job? = null

  override suspend fun onConnected(
    deviceId: String,
    label: String,
    savedTransport: SavedTransport,
    client: MeshCoreClient,
  ) {
    // Seed the live client from Room so the UI shows cached data immediately.
    try {
      val state = repository.getDeviceState(deviceId)
      val contacts = repository.getContacts(deviceId)
      val channels = repository.getChannels(deviceId)
      client.seedFromCache(
        selfInfo = state?.toSelfInfo(),
        contacts = contacts,
        battery = state?.toBattery(),
        radio = state?.toRadio(),
        deviceInfo = state?.toDeviceInfo(),
        channels = channels,
      )
    } catch (t: Throwable) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "seedFromCache failed for $deviceId", t)
      onWarning("Cached data may be stale")
    }
    try {
      repository.upsertDevice(
        id = deviceId,
        label = client.selfInfo.value?.name ?: label,
        transport = savedTransport,
      )
    } catch (t: Throwable) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "upsertDevice failed for $deviceId", t)
    }

    MeshcoreConnectionService.start(appContext, label)

    // Persist incoming messages in the background.
    persisterJob?.cancel()
    persisterJob = scope.launch {
      val persister =
        MessagePersister(
          repository = repository,
          deviceId = deviceId,
          contactResolver = { prefix ->
            val hex = prefix.toHex()
            client.contacts.value
              .firstOrNull { it.publicKey.toHex().startsWith(hex) }
              ?.publicKey
              ?.toHex()
          },
        )
      persister.collect(client.events)
    }
    // Drain the radio's queue whenever it says messages are waiting, for as long as the
    // connection lasts: with the UI gone (backgrounded, or only the service running) nothing
    // else would, and the messages would sit on the radio unseen. Draining is serialized.
    syncJob?.cancel()
    syncJob = scope.launch {
      // Conflated: a signal during a drain queues exactly one more drain.
      val wake = Channel<Unit>(Channel.CONFLATED)
      launch {
        for (signal in wake) {
          try {
            client.syncMessages()
          } catch (t: Throwable) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "syncMessages after MessagesWaiting failed", t)
          }
        }
      }
      client.events.collect { event -> if (event is MeshEvent.MessagesWaiting) wake.trySend(Unit) }
    }
    notifierJob?.cancel()
    notifierJob = notifier?.let { n -> scope.launch { n.collect(client) } }
    // Fetch fresh data and persist to Room.
    fetchJob?.cancel()
    fetchJob = scope.launch { fetchAndPersist(deviceId, client) }
  }

  override fun onDisconnected() {
    persisterJob?.cancel()
    persisterJob = null
    fetchJob?.cancel()
    fetchJob = null
    syncJob?.cancel()
    syncJob = null
    notifierJob?.cancel()
    notifierJob = null
    MeshcoreConnectionService.stop(appContext)
  }

  override suspend fun onFavoriteChanged(old: SavedDevice?, new: SavedDevice?) {
    if (old != null) DevicePresenceManager.stopObserving(appContext, old)
    if (new != null) {
      PeriodicRefreshWorker.scheduleIfFavoriteExists(appContext)
      DevicePresenceManager.startObserving(appContext, new)
    } else {
      PeriodicRefreshWorker.cancel(appContext)
    }
  }

  private suspend fun fetchAndPersist(deviceId: String, client: MeshCoreClient) {
    val now = System.currentTimeMillis()
    Log.d(TAG, "fetchAndPersist: starting for $deviceId")

    client.selfInfo.value?.let {
      Log.d(TAG, "fetchAndPersist: persisting selfInfo name='${it.name}'")
      repository.updateSelfInfo(deviceId, it, now)
    }
    try {
      val bat = client.getBatteryAndStorage()
      Log.d(TAG, "fetchAndPersist: battery ${bat.millivolts}mV")
      repository.updateBattery(deviceId, bat, now)
    } catch (t: Throwable) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "fetchAndPersist: battery fetch failed", t)
    }
    try {
      val radio = client.getRadioSettings()
      Log.d(TAG, "fetchAndPersist: radio ${radio.frequencyHz}Hz")
      repository.updateRadio(deviceId, radio, now)
    } catch (t: Throwable) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "fetchAndPersist: radio fetch failed", t)
    }
    client.device.value?.let { repository.updateDeviceInfo(deviceId, it, now) }

    Log.d(TAG, "fetchAndPersist: fetching contacts")
    try {
      client.getContacts()
      repository.replaceContacts(deviceId, client.contacts.value, now)
    } catch (t: Throwable) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "fetchAndPersist: contacts fetch failed", t)
    }

    Log.d(TAG, "fetchAndPersist: fetching channels")
    try {
      client.getChannels()
      repository.replaceChannels(deviceId, client.channels.value, now)
    } catch (t: Throwable) {
      currentCoroutineContext().ensureActive()
      Log.w(TAG, "fetchAndPersist: channels fetch failed", t)
    }
    Log.d(TAG, "fetchAndPersist: done")
  }
}
