package ee.schimke.meshcore.app.widget

import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite

// Registered here rather than beside its contents: Robolectric loads a suite's contents again in
// its
// sandbox, and a `testSuite` property in the same file would be registered a second time.

// The capture runs on any SDK: only RemoteViews.DrawInstructions needs a widget-hosting one.
val DeviceInfoWidgetTest by testSuite {
  robolectricTestSuite<DeviceInfoWidgetTestContent>(
    "API 35",
    testConfig = TestConfig.robolectric { sdk = 35 },
  )
}
