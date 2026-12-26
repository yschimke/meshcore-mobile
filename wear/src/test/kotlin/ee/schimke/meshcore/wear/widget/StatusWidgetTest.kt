@file:Suppress("RestrictedApi", "RestrictedApiAndroidX")

package ee.schimke.meshcore.wear.widget

import android.app.Application
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import ee.schimke.composeai.rcplayer.edit.RcTargetProfiles
import ee.schimke.composeai.rcplayer.edit.validateFor
import ee.schimke.composeai.rcplayer.protocol.RcDocumentCodec
import ee.schimke.composeai.rcplayer.protocol.RcWireLimits
import ee.schimke.composeai.rcwidget.RcWearHost
import ee.schimke.composeai.rcwidget.creation.androidx.RcWearBackground
import ee.schimke.composeai.rcwidget.wear.RcWearWidgetTaps
import ee.schimke.composeai.rcwidget.wear.RcWearWidgetTemplate
import ee.schimke.meshcore.wear.data.PreviewWearClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.robolectric.RuntimeEnvironment

internal class StatusWidgetTestContent :
  RobolectricTestSuiteContent({

    /** The widget is generated from its template, not its fallback capture, on every host. */
    testSuite("the template fits every host") {
      val template = testFixture {
        RcWearWidgetTemplate.capture(context, background = RcWearBackground(StatusWidgetSurface)) {
          StatusWidgetContent(
            "node-ridge",
            connected = true,
            batteryPercent = 81,
            contactCount = 3,
            framed = true,
          )
        }
      }
      for (host in RcWearHost.All) {
        test(host.name) {
          assertNotNull(
            host.toString(),
            RcWearWidgetTemplate.instantiate(context, template(), params(host)),
          )
        }
      }
    }

    testSuite("every host gets a playable widget that opens the app") {
      for (host in RcWearHost.All) {
        test(host.name) {
          val params = params(host)
          val content =
            StatusWidget(PreviewWearClient)
              .provideWidgetData(context, params)
              .captureRawContent(context, params, false)
          val document = RcDocumentCodec.decode(content.rcDocument, RcWireLimits())
          assertEquals(
            host.toString(),
            emptyList<Any>(),
            document.validateFor(RcTargetProfiles.WEAR_WIDGETS),
          )
          assertNotNull(
            host.toString(),
            content.extras
              .getBundle(RcWearWidgetTaps.PENDING_INTENTS)
              ?.get(RcWearWidgetTaps.OPEN_APP_INDEX.toString()),
          )
        }
      }
    }
  })

private val context: Application
  get() = RuntimeEnvironment.getApplication()

private fun params(host: RcWearHost): WearWidgetParams {
  val frame = host.large
  return WearWidgetParams(
    WidgetInstanceId("widgets", 1),
    frame.type.glanceType,
    frame.widthDp,
    frame.heightDp,
    frame.horizontalPaddingDp,
    frame.verticalPaddingDp,
    frame.cornerRadiusDp,
  )
}
