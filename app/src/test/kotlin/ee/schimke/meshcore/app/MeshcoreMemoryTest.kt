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
}
