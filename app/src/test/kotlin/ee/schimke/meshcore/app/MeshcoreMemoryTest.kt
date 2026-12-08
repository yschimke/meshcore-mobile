package ee.schimke.meshcore.app

import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshcoreMemoryTest {
  @Test
  fun shouldTrimMemoryRespondsToRunningLowCriticalUiHiddenAndBackground() {
    assertFalse(MeshcoreMemory.shouldTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
    assertTrue(MeshcoreMemory.shouldTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
    assertTrue(MeshcoreMemory.shouldTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
    assertTrue(MeshcoreMemory.shouldTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
    assertTrue(MeshcoreMemory.shouldTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
    assertTrue(MeshcoreMemory.shouldTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
  }

  @Test
  fun classifiesMemoryAndAnomalyExitReasons() {
    assertEquals(
      "memory_limiter",
      MeshcoreMemory.classifyExitReason(MeshcoreMemory.REASON_MEMORY_LIMITER, null),
    )
    assertEquals(
      "anomaly",
      MeshcoreMemory.classifyExitReason(MeshcoreMemory.REASON_ANOMALY, "thread leak"),
    )
    assertEquals(
      "low_memory",
      MeshcoreMemory.classifyExitReason(ApplicationExitInfo.REASON_LOW_MEMORY, null),
    )
    assertEquals(
      "excessive_resource_usage",
      MeshcoreMemory.classifyExitReason(ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, null),
    )
    assertEquals(
      "memory_limiter_legacy",
      MeshcoreMemory.classifyExitReason(
        ApplicationExitInfo.REASON_OTHER,
        "MemoryLimiter:AnonSwap",
      ),
    )
    assertNull(MeshcoreMemory.classifyExitReason(ApplicationExitInfo.REASON_EXIT_SELF, null))
    assertNull(
      MeshcoreMemory.classifyExitReason(ApplicationExitInfo.REASON_OTHER, "package update"),
    )
  }

  @Test
  fun overBudgetBackoffEmitsFirstImmediatelyThenBacksOffWithWindowCountsAndResets() {
    val mb = 1024L * 1024L
    val backoff =
      OverBudgetBackoff(
        initialBackoffMs = 60_000L,
        maxBackoffMs = 240_000L,
        resetAfterMs = 600_000L,
      )

    val first = backoff.onHit(nowMs = 1_000L, usageBytes = 100 * mb, budgetBytes = 96 * mb)
    assertEquals(
      OverBudgetReport(
        count = 1,
        usageBytes = 100 * mb,
        peakUsageBytes = 100 * mb,
        budgetBytes = 96 * mb,
        windowSeconds = 0L,
      ),
      first,
    )
    assertEquals(0L, backoff.flushDelayMs(1_000L))

    assertNull(backoff.onHit(nowMs = 11_000L, usageBytes = 110 * mb, budgetBytes = 96 * mb))
    assertEquals(50_000L, backoff.flushDelayMs(11_000L))
    assertNull(backoff.onHit(nowMs = 25_000L, usageBytes = 125 * mb, budgetBytes = 96 * mb))
    assertNull(backoff.onHit(nowMs = 40_000L, usageBytes = 105 * mb, budgetBytes = 96 * mb))

    val flushed = backoff.flush(nowMs = 61_000L)
    assertEquals(
      OverBudgetReport(
        count = 3,
        usageBytes = 105 * mb,
        peakUsageBytes = 125 * mb,
        budgetBytes = 96 * mb,
        windowSeconds = 60L,
      ),
      flushed,
    )
    assertNull(backoff.flush(nowMs = 61_000L))

    assertNull(backoff.onHit(nowMs = 101_000L, usageBytes = 112 * mb, budgetBytes = 96 * mb))
    assertEquals(80_000L, backoff.flushDelayMs(101_000L))

    val nextWindow = backoff.onHit(nowMs = 181_000L, usageBytes = 120 * mb, budgetBytes = 96 * mb)
    assertEquals(2, nextWindow?.count)
    assertEquals(120L, nextWindow?.windowSeconds)

    assertNull(backoff.onHit(nowMs = 200_000L, usageBytes = 115 * mb, budgetBytes = 96 * mb))
    assertEquals(1, backoff.flush(nowMs = 421_000L)?.count)

    val fresh = backoff.onHit(nowMs = 1_100_000L, usageBytes = 102 * mb, budgetBytes = 96 * mb)
    assertEquals(1, fresh?.count)
    assertEquals(0L, fresh?.windowSeconds)
  }
}
