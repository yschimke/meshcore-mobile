package ee.schimke.meshcore.app

import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import de.infix.testBalloon.framework.core.testSuite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

val MeshcoreMemoryTest by testSuite {
  testSuite("should trim memory") {
    for ((level, value, trims) in
      listOf(
        Triple("running moderate", ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, false),
        Triple("running low", ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, true),
        Triple("running critical", ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, true),
        Triple("ui hidden", ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, true),
        Triple("background", ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, true),
        Triple("complete", ComponentCallbacks2.TRIM_MEMORY_COMPLETE, true),
      )) {
      test("$level: $trims") { assertEquals(trims, MeshcoreMemory.shouldTrimMemory(value)) }
    }
  }

  testSuite("exit reasons are classified") {
    for ((reason, description, expected) in
      listOf(
        Triple(MeshcoreMemory.REASON_MEMORY_LIMITER, null, "memory_limiter"),
        Triple(MeshcoreMemory.REASON_ANOMALY, "thread leak", "anomaly"),
        Triple(ApplicationExitInfo.REASON_LOW_MEMORY, null, "low_memory"),
        Triple(
          ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
          null,
          "excessive_resource_usage",
        ),
        Triple(ApplicationExitInfo.REASON_OTHER, "MemoryLimiter:AnonSwap", "memory_limiter_legacy"),
        Triple(ApplicationExitInfo.REASON_EXIT_SELF, null, null),
        Triple(ApplicationExitInfo.REASON_OTHER, "package update", null),
      )) {
      test("reason $reason, description $description: $expected") {
        assertEquals(expected, MeshcoreMemory.classifyExitReason(reason, description))
      }
    }
  }

  test("over budget backoff emits first immediately then backs off with window counts and resets") {
    val mb = 1024L * 1024L
    val backoff =
      OverBudgetBackoff(
        initialBackoffMs = 60_000L,
        maxBackoffMs = 240_000L,
        resetAfterMs = 600_000L,
      )

    val first = backoff.onHit(nowMs = 1_000L, usageBytes = 100 * mb, budgetBytes = 96 * mb)
    assertEquals(
      listOf(
        OverBudgetReport(
          scope = BudgetScope.Process,
          count = 1,
          usageBytes = 100 * mb,
          peakUsageBytes = 100 * mb,
          budgetBytes = 96 * mb,
          windowSeconds = 0L,
        ),
      ),
      first,
    )
    assertEquals(0L, backoff.flushDelayMs(1_000L))

    assertEquals(
      emptyList<OverBudgetReport>(),
      backoff.onHit(nowMs = 11_000L, usageBytes = 110 * mb, budgetBytes = 96 * mb),
    )
    assertEquals(50_000L, backoff.flushDelayMs(11_000L))
    assertEquals(
      emptyList<OverBudgetReport>(),
      backoff.onHit(nowMs = 25_000L, usageBytes = 125 * mb, budgetBytes = 96 * mb),
    )
    assertEquals(
      emptyList<OverBudgetReport>(),
      backoff.onHit(nowMs = 40_000L, usageBytes = 105 * mb, budgetBytes = 96 * mb),
    )

    val flushed = backoff.flush(nowMs = 61_000L)
    assertEquals(
      OverBudgetReport(
        scope = BudgetScope.Process,
        count = 3,
        usageBytes = 105 * mb,
        peakUsageBytes = 125 * mb,
        budgetBytes = 96 * mb,
        windowSeconds = 60L,
      ),
      flushed,
    )
    assertNull(backoff.flush(nowMs = 61_000L))

    assertEquals(
      emptyList<OverBudgetReport>(),
      backoff.onHit(nowMs = 101_000L, usageBytes = 112 * mb, budgetBytes = 96 * mb),
    )
    assertEquals(80_000L, backoff.flushDelayMs(101_000L))

    val nextWindow = backoff.onHit(nowMs = 181_000L, usageBytes = 120 * mb, budgetBytes = 96 * mb)
    assertEquals(1, nextWindow.size)
    assertEquals(2, nextWindow.single().count)
    assertEquals(120L, nextWindow.single().windowSeconds)

    assertEquals(
      emptyList<OverBudgetReport>(),
      backoff.onHit(nowMs = 200_000L, usageBytes = 115 * mb, budgetBytes = 96 * mb),
    )
    assertEquals(1, backoff.flush(nowMs = 421_000L)?.count)

    val fresh = backoff.onHit(nowMs = 1_100_000L, usageBytes = 102 * mb, budgetBytes = 96 * mb)
    assertEquals(1, fresh.size)
    assertEquals(1, fresh.single().count)
    assertEquals(0L, fresh.single().windowSeconds)
  }

  test("over budget backoff resets after quiet even with pending hits in long window") {
    val mb = 1024L * 1024L
    val backoff =
      OverBudgetBackoff(
        initialBackoffMs = 60_000L,
        maxBackoffMs = 1_800_000L,
        resetAfterMs = 600_000L,
      )

    var now = 0L
    assertEquals(1, backoff.onHit(now, 100 * mb, 96 * mb).size)
    for (windowMs in listOf(60_000L, 120_000L, 240_000L, 480_000L)) {
      now += windowMs
      assertEquals(1, backoff.onHit(now, 100 * mb, 96 * mb).size)
    }

    val emitAt = now
    assertEquals(
      emptyList<OverBudgetReport>(),
      backoff.onHit(emitAt + 5_000L, 120 * mb, 96 * mb),
    )
    assertEquals(955_000L, backoff.flushDelayMs(emitAt + 5_000L))

    val renewedAt = emitAt + 610_000L
    val reports = backoff.onHit(renewedAt, 105 * mb, 96 * mb)
    assertEquals(
      listOf(
        OverBudgetReport(
          scope = BudgetScope.Process,
          count = 1,
          usageBytes = 120 * mb,
          peakUsageBytes = 120 * mb,
          budgetBytes = 96 * mb,
          windowSeconds = 610L,
        ),
        OverBudgetReport(
          scope = BudgetScope.Process,
          count = 1,
          usageBytes = 105 * mb,
          peakUsageBytes = 105 * mb,
          budgetBytes = 96 * mb,
          windowSeconds = 0L,
        ),
      ),
      reports,
    )

    assertEquals(
      emptyList<OverBudgetReport>(),
      backoff.onHit(renewedAt + 10_000L, 110 * mb, 96 * mb),
    )
    assertEquals(50_000L, backoff.flushDelayMs(renewedAt + 10_000L))
  }

  test("over budget backoff tags reports with its scope") {
    val mb = 1024L * 1024L
    val packageBackoff = OverBudgetBackoff(BudgetScope.Package)
    val processBackoff = OverBudgetBackoff(BudgetScope.Process)

    assertEquals(
      BudgetScope.Package,
      packageBackoff.onHit(nowMs = 0L, usageBytes = 70 * mb, budgetBytes = 64 * mb).single().scope,
    )
    assertEquals(
      BudgetScope.Process,
      processBackoff.onHit(nowMs = 0L, usageBytes = 70 * mb, budgetBytes = 64 * mb).single().scope,
    )
    // Each scope backs off on its own: a package burst does not hold back the first process report.
    assertEquals(
      emptyList<OverBudgetReport>(),
      packageBackoff.onHit(nowMs = 1_000L, usageBytes = 71 * mb, budgetBytes = 64 * mb),
    )
    assertEquals(BudgetScope.Package, packageBackoff.flush(nowMs = 60_000L)?.scope)
    assertEquals("package", BudgetScope.Package.key)
    assertEquals("process", BudgetScope.Process.key)
  }

  test("over budget release gate allows one release per interval across callbacks") {
    val gate = OverBudgetReleaseGate(minIntervalMs = 30_000L)

    // The first callback releases; the once-a-second callbacks that follow do not.
    assertTrue(gate.tryRelease(nowMs = 5_000L))
    for (now in 6_000L until 35_000L step 1_000L) {
      assertFalse("released again at $now", gate.tryRelease(now))
    }
    // 30 s after the last release, the next callback releases again, and restarts the interval.
    assertTrue(gate.tryRelease(nowMs = 35_000L))
    assertFalse(gate.tryRelease(nowMs = 64_999L))
    assertTrue(gate.tryRelease(nowMs = 65_000L))
  }

  test("over budget release gate allows the first release at any clock") {
    // elapsedRealtime can be small right after boot; the first callback must still release.
    assertTrue(OverBudgetReleaseGate().tryRelease(nowMs = 0L))
    assertTrue(OverBudgetReleaseGate().tryRelease(nowMs = Long.MAX_VALUE))
  }

  test("over budget release gate defaults to thirty seconds") {
    val gate = OverBudgetReleaseGate()
    assertTrue(gate.tryRelease(nowMs = 1_000L))
    assertFalse(gate.tryRelease(nowMs = 1_000L + OverBudgetReleaseGate.DEFAULT_MIN_INTERVAL_MS - 1))
    assertTrue(gate.tryRelease(nowMs = 1_000L + OverBudgetReleaseGate.DEFAULT_MIN_INTERVAL_MS))
  }
}
