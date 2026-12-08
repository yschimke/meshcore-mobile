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
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One reported window of [MemoryBudgetManager] over-budget callbacks: the first hit in a burst
 * emits immediately (`count = 1`, `windowSeconds = 0`), and subsequent hits aggregate with
 * exponential backoff so sustained pressure reports counts and peak usage without flooding
 * analytics or logcat.
 */
data class OverBudgetReport(
  val count: Int,
  val usageBytes: Long,
  val peakUsageBytes: Long,
  val budgetBytes: Long,
  val windowSeconds: Long,
) {
  val usageMb: Long
    get() = toMb(usageBytes)

  val peakUsageMb: Long
    get() = toMb(peakUsageBytes)

  val budgetMb: Long
    get() = toMb(budgetBytes)

  private fun toMb(bytes: Long): Long = if (bytes < 0L) -1L else bytes / (1024L * 1024L)
}

/**
 * Exponential-backoff aggregator for repeated over-budget callbacks (which Android may fire up to
 * once per second while over budget). Callers own threading (invoked on the dedicated budget
 * `HandlerThread`).
 */
internal class OverBudgetBackoff(
  private val initialBackoffMs: Long = DEFAULT_INITIAL_BACKOFF_MS,
  private val maxBackoffMs: Long = DEFAULT_MAX_BACKOFF_MS,
  private val resetAfterMs: Long = DEFAULT_RESET_AFTER_MS,
) {
  private var lastEmitMs: Long = UNSET
  private var lastHitMs: Long = UNSET
  private var currentBackoffMs: Long = initialBackoffMs
  private var pendingCount: Int = 0
  private var pendingPeakUsageBytes: Long = -1L
  private var lastUsageBytes: Long = -1L
  private var lastBudgetBytes: Long = -1L

  fun onHit(nowMs: Long, usageBytes: Long, budgetBytes: Long): List<OverBudgetReport> {
    if (lastEmitMs == UNSET || nowMs - lastHitMs >= resetAfterMs) {
      val reports = ArrayList<OverBudgetReport>(2)
      if (pendingCount > 0 && lastEmitMs != UNSET) {
        reports +=
          OverBudgetReport(
            count = pendingCount,
            usageBytes = lastUsageBytes,
            peakUsageBytes = pendingPeakUsageBytes,
            budgetBytes = lastBudgetBytes,
            windowSeconds = (nowMs - lastEmitMs).coerceAtLeast(0L) / 1000L,
          )
      }
      lastEmitMs = nowMs
      lastHitMs = nowMs
      currentBackoffMs = initialBackoffMs
      pendingCount = 0
      pendingPeakUsageBytes = -1L
      reports +=
        OverBudgetReport(
          count = 1,
          usageBytes = usageBytes,
          peakUsageBytes = usageBytes,
          budgetBytes = budgetBytes,
          windowSeconds = 0L,
        )
      return reports
    }

    val elapsedSinceEmit = (nowMs - lastEmitMs).coerceAtLeast(0L)
    if (elapsedSinceEmit < currentBackoffMs) {
      pendingCount++
      pendingPeakUsageBytes = maxOf(pendingPeakUsageBytes, usageBytes)
      lastUsageBytes = usageBytes
      lastBudgetBytes = budgetBytes
      lastHitMs = nowMs
      return emptyList()
    }

    val report =
      OverBudgetReport(
        count = pendingCount + 1,
        usageBytes = usageBytes,
        peakUsageBytes = maxOf(pendingPeakUsageBytes, usageBytes),
        budgetBytes = budgetBytes,
        windowSeconds = elapsedSinceEmit / 1000L,
      )
    lastEmitMs = nowMs
    lastHitMs = nowMs
    pendingCount = 0
    pendingPeakUsageBytes = -1L
    currentBackoffMs = (currentBackoffMs * 2L).coerceAtMost(maxBackoffMs)
    return listOf(report)
  }

  fun flushDelayMs(nowMs: Long): Long {
    if (pendingCount == 0 || lastEmitMs == UNSET) return 0L
    return (currentBackoffMs - (nowMs - lastEmitMs)).coerceAtLeast(0L)
  }

  fun flush(nowMs: Long): OverBudgetReport? {
    if (pendingCount == 0 || lastEmitMs == UNSET) return null
    val elapsedSinceEmit = (nowMs - lastEmitMs).coerceAtLeast(0L)
    val report =
      OverBudgetReport(
        count = pendingCount,
        usageBytes = lastUsageBytes,
        peakUsageBytes = pendingPeakUsageBytes,
        budgetBytes = lastBudgetBytes,
        windowSeconds = elapsedSinceEmit / 1000L,
      )
    lastEmitMs = nowMs
    pendingCount = 0
    pendingPeakUsageBytes = -1L
    currentBackoffMs =
      if (nowMs - lastHitMs >= resetAfterMs) initialBackoffMs
      else (currentBackoffMs * 2L).coerceAtMost(maxBackoffMs)
    return report
  }

  companion object {
    const val DEFAULT_INITIAL_BACKOFF_MS: Long = 60_000L
    const val DEFAULT_MAX_BACKOFF_MS: Long = 30L * 60_000L
    const val DEFAULT_RESET_AFTER_MS: Long = 10L * 60_000L
    private const val UNSET: Long = Long.MIN_VALUE
  }
}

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
    val handler = Handler(thread.looper)
    val backoff = OverBudgetBackoff()
    var flushScheduled = false
    val flushRunnable = Runnable {
      flushScheduled = false
      backoff.flush(SystemClock.elapsedRealtime())?.let { report ->
        logOverBudget(context, report)
      }
    }
    manager.registerProcessOverBudgetListener(thread.looper) { budgetBytes ->
      releaseMemory(onTrim)
      val usageBytes = runCatching { manager.processCurrentUsageBytes }.getOrDefault(-1L)
      val nowMs = SystemClock.elapsedRealtime()
      val reports = backoff.onHit(nowMs, usageBytes, budgetBytes)
      if (reports.isNotEmpty()) {
        if (flushScheduled) {
          handler.removeCallbacks(flushRunnable)
          flushScheduled = false
        }
        reports.forEach { report -> logOverBudget(context, report) }
      } else if (!flushScheduled) {
        val delayMs = backoff.flushDelayMs(nowMs)
        if (delayMs > 0L) {
          flushScheduled = true
          handler.postDelayed(flushRunnable, delayMs)
        }
      }
    }
  }

  private fun logOverBudget(context: Context, report: OverBudgetReport) {
    Log.w(
      TAG,
      "Process over memory budget: count=${report.count} usageMb=${report.usageMb} " +
        "peakUsageMb=${report.peakUsageMb} budgetMb=${report.budgetMb} windowS=${report.windowSeconds}",
    )
    logFirebaseEventIfAvailable(
      context,
      "memory_over_budget",
      Bundle().apply {
        putLong("count", report.count.toLong())
        putLong("usage_mb", report.usageMb)
        putLong("peak_usage_mb", report.peakUsageMb)
        putLong("budget_mb", report.budgetMb)
        putLong("window_s", report.windowSeconds)
      },
    )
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
