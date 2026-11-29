package ee.schimke.meshcore.app.service

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import ee.schimke.meshcore.app.MainActivity
import ee.schimke.meshcore.app.R
import ee.schimke.meshcore.core.client.MeshCoreClient
import ee.schimke.meshcore.core.model.MeshEvent
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.SharedFlow

/**
 * Posts a notification for each direct or channel message received while no activity of the app is
 * started, so a message arriving with the app in the background (or only the connection service
 * running) is not silent. Messages read in the foreground land in the open UI instead.
 *
 * One notification per conversation (a contact or a channel), updated as more arrive.
 */
class MessageNotifier(private val context: Context) {

  private val started = AtomicInteger(0)

  init {
    (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(
      object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
          started.incrementAndGet()
        }

        override fun onActivityStopped(activity: Activity) {
          started.updateAndGet { (it - 1).coerceAtLeast(0) }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
      },
    )
  }

  /** Whether an activity of the app is on screen; messages then show in the UI instead. */
  val inForeground: Boolean
    get() = started.get() > 0

  /** Notifies for the messages [client] receives, until the collecting coroutine is cancelled. */
  suspend fun collect(client: MeshCoreClient, events: SharedFlow<MeshEvent> = client.events) {
    events.collect { event ->
      when (event) {
        is MeshEvent.DirectMessage -> {
          val prefix = event.message.senderPrefix.toHex()
          val contact =
            client.contacts.value.firstOrNull { it.publicKey.toHex().startsWith(prefix) }
          notify(
            key = "dm:${contact?.publicKey?.toHex() ?: prefix}",
            title = contact?.name?.ifBlank { null } ?: prefix.take(12),
            text = event.message.text,
          )
        }
        is MeshEvent.ChannelMessage -> {
          val idx = event.message.channelIndex
          val channel = client.channels.value.firstOrNull { it.index == idx }
          notify(
            key = "ch:$idx",
            title = channel?.name?.ifBlank { null } ?: "Channel $idx",
            text = event.message.body,
          )
        }
        else -> Unit
      }
    }
  }

  private fun notify(key: String, title: String, text: String) {
    if (inForeground) return
    if (
      context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    val nm = context.getSystemService(NotificationManager::class.java) ?: return
    ensureChannel(nm)
    val open =
      PendingIntent.getActivity(
        context,
        key.hashCode(),
        Intent(context, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_IMMUTABLE,
      )
    val notification =
      Notification.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_bluetooth_connected)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setCategory(Notification.CATEGORY_MESSAGE)
        .setContentIntent(open)
        .setAutoCancel(true)
        .setGroup(GROUP)
        .build()
    nm.notify(key, NOTIFICATION_ID, notification)
  }

  private fun ensureChannel(nm: NotificationManager) {
    if (nm.getNotificationChannel(CHANNEL_ID) != null) return
    nm.createNotificationChannel(
      NotificationChannel(CHANNEL_ID, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
        description = "Direct and channel messages received from the mesh"
      },
    )
  }

  companion object {
    const val CHANNEL_ID = "meshcore_messages"
    private const val GROUP = "ee.schimke.meshcore.messages"
    private const val NOTIFICATION_ID = 100
  }
}
