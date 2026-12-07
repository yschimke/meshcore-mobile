package ee.schimke.meshcore.app

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.MemoryBudgetManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Bundle
import android.os.HandlerThread
import android.util.Log
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Responds to system memory pressure ([ComponentCallbacks2.onTrimMemory], including Android 18's
 * app-scoped [ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW] and
 * [ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL] soft-limit signals, plus Android 17 QPR2's
 * [MemoryBudgetManager] over-budget listener) and logs memory-related historical process exits on
 * startup.
 *
 * Important while `MeshcoreConnectionService` (`connectedDevice` foreground service) keeps the main
 * process elevated without visible UI.
 */
object MeshcoreMemory {
  private const val TAG = "MeshcoreMemory"
  private const val PREFS_NAME = "meshcore_exit_diagnostics"
  private const val KEY_LAST_TIMESTAMP = "last_reported_timestamp"
  private const val MAX_EXITS = 5

  // Stable integer values from Android 17 QPR2 (SDK 37.2) ApplicationExitInfo.
  const val REASON_MEMORY_LIMITER: Int = 17
  const val REASON_ANOMALY: Int = 18

  private val installed = AtomicBoolean()

  fun install(application: Application, onTrim: () -> Unit = {}) {
    if (!installed.compareAndSet(false, true)) return
    val app = application.applicationContext

    app.registerComponentCallbacks(
      object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) {
          if (shouldTrimMemory(level)) {
            releaseMemory(onTrim)
          }
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {
          releaseMemory(onTrim)
        }
      },
    )

    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
        Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.CINNAMON_BUN_2
    ) {
      val _ = runCatching { installMemoryBudgetListener(app, onTrim) }
    }
  }

  @RequiresApi(Build.VERSION_CODES_FULL.CINNAMON_BUN_2)
  private fun installMemoryBudgetListener(context: Context, onTrim: () -> Unit) {
    val manager = context.getSystemService(MemoryBudgetManager::class.java) ?: return
    val thread = HandlerThread("MeshcoreMemoryBudget").apply { start() }
    manager.registerProcessOverBudgetListener(thread.looper) { budgetBytes ->
      val usageBytes = runCatching { manager.processCurrentUsageBytes }.getOrDefault(-1L)
      Log.w(TAG, "Process over memory budget: usage=${usageBytes}B budget=${budgetBytes}B")
      releaseMemory(onTrim)
    }
  }

  private fun releaseMemory(onTrim: () -> Unit) {
    val _ = runCatching { SQLiteDatabase.releaseMemory() }
    val _ = runCatching(onTrim)
  }

  @Suppress("DEPRECATION")
  fun shouldTrimMemory(level: Int): Boolean =
    level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
      level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
      level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL

  /**
   * Reads [ActivityManager.getHistoricalProcessExitReasons] on a background thread and logs each
   * previously unseen memory- or anomaly-related termination once.
   */
  fun reportRecentMemoryExits(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val am = context.getSystemService(ActivityManager::class.java) ?: return
    val exits =
      runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS) }
        .getOrNull() ?: return
    if (exits.isEmpty()) return

    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val lastReported = prefs.getLong(KEY_LAST_TIMESTAMP, 0L)
    var newest = lastReported

    exits.asReversed().forEach { info ->
      val ts = info.timestamp
      if (ts <= lastReported) return@forEach
      if (ts > newest) newest = ts
      val kind = classifyExitReason(info.reason, info.description) ?: return@forEach
      Log.w(
        TAG,
        "Previous process exit: reason=$kind pssKb=${info.pss} rssKb=${info.rss} " +
          "importance=${info.importance} status=${info.status}",
      )
      logFirebaseEventIfAvailable(
        context,
        "process_exit_memory",
        Bundle().apply {
          putString("reason", kind)
          putLong("pss_kb", info.pss)
          putLong("rss_kb", info.rss)
          putLong("importance", info.importance.toLong())
          putLong("status", info.status.toLong())
        },
      )
    }

    if (newest > lastReported) {
      prefs.edit().putLong(KEY_LAST_TIMESTAMP, newest).apply()
    }
  }

  private fun logFirebaseEventIfAvailable(context: Context, name: String, params: Bundle) {
    // Firebase is compiled only into release builds with google-services.json; reflect so local
    // and PR builds stay free of Firebase class references.
    val _ = runCatching {
      val appClass = Class.forName("com.google.firebase.FirebaseApp")
      val apps = appClass.getMethod("getApps", Context::class.java).invoke(null, context) as List<*>
      if (apps.isEmpty()) return
      val analyticsClass = Class.forName("com.google.firebase.analytics.FirebaseAnalytics")
      val analytics =
        analyticsClass.getMethod("getInstance", Context::class.java).invoke(null, context)
      analyticsClass
        .getMethod("logEvent", String::class.java, Bundle::class.java)
        .invoke(analytics, name, params)
    }
  }

  fun classifyExitReason(reason: Int, description: String?): String? =
    when (reason) {
      REASON_MEMORY_LIMITER -> "memory_limiter"
      REASON_ANOMALY -> "anomaly"
      ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
      ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive_resource_usage"
      ApplicationExitInfo.REASON_OTHER ->
        if (description?.contains("MemoryLimiter", ignoreCase = true) == true) {
          "memory_limiter_legacy"
        } else {
          null
        }
      else -> null
    }
}
