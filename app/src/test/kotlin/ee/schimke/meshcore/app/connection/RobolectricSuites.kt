package ee.schimke.meshcore.app.connection

import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite

// Kept apart from its contents; see the note in the widget package's RobolectricSuites.kt.

val AppConnectionControllerTest by testSuite {
  robolectricTestSuite<AppConnectionControllerTestContent>(
    "API 35",
    testConfig = TestConfig.robolectric { sdk = 35 },
  )
}
