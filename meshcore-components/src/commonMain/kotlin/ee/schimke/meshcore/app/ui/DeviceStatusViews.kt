@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ee.schimke.meshcore.app.ui

import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ee.schimke.meshcore.app.ui.theme.Dimens
import ee.schimke.meshcore.components.generated.resources.Res
import ee.schimke.meshcore.components.generated.resources.btn_back_to_scanner
import ee.schimke.meshcore.components.generated.resources.btn_cancel
import ee.schimke.meshcore.components.generated.resources.btn_try_again
import ee.schimke.meshcore.components.generated.resources.cd_back
import ee.schimke.meshcore.components.generated.resources.cd_collapse
import ee.schimke.meshcore.components.generated.resources.cd_expand
import ee.schimke.meshcore.components.generated.resources.label_details
import ee.schimke.meshcore.components.generated.resources.status_connecting
import ee.schimke.meshcore.components.generated.resources.status_connecting_to
import ee.schimke.meshcore.components.generated.resources.status_connection_failed
import ee.schimke.meshcore.components.generated.resources.status_retry_in
import ee.schimke.meshcore.components.generated.resources.status_unknown_error
import ee.schimke.meshcore.components.generated.resources.status_waiting_radio
import ee.schimke.meshcore.components.ui.icons.MeshIcons
import org.jetbrains.compose.resources.stringResource

// --- Connecting / Failed status view ----------------------------------------

sealed class DeviceConnectStatus {
  /**
   * [startedAtMs] is a wall-clock timestamp (System.currentTimeMillis). The connecting card
   * animates its own progress against the current time — it does NOT need periodic elapsed updates
   * from the caller. [deviceLabel] names the radio being connected to. With [waitingToRetry] the
   * countdown runs to the next automatic attempt rather than to this attempt's timeout.
   */
  data class Connecting(
    val startedAtMs: Long,
    val timeoutMs: Long,
    val deviceLabel: String? = null,
    val waitingToRetry: Boolean = false,
  ) : DeviceConnectStatus()

  data class Failed(val cause: Throwable) : DeviceConnectStatus()
}

/**
 * Full-screen status view shown when the device screen is visible but we don't yet have a live
 * client — either because the transport is still connecting or because it failed. The failure
 * variant surfaces the exception message and, when [onRetry] is non-null, a "Try again" button. The
 * stack trace is one tap away under "Details".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceStatusView(
  title: String,
  status: DeviceConnectStatus,
  onCancel: () -> Unit,
  modifier: Modifier = Modifier,
  onRetry: (() -> Unit)? = null,
  nowMs: () -> Long = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
) {
  Scaffold(
    modifier = modifier,
    topBar = {
      TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = {
          IconButton(onClick = onCancel) {
            Icon(
              Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(Res.string.cd_back),
            )
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
          ),
      )
    },
    containerColor = MaterialTheme.colorScheme.surface,
  ) { padding ->
    val motionScheme = MaterialTheme.motionScheme
    androidx.compose.animation.AnimatedContent(
      targetState = status,
      transitionSpec = {
        androidx.compose.animation.fadeIn(motionScheme.fastEffectsSpec()) togetherWith
          androidx.compose.animation.fadeOut(motionScheme.fastEffectsSpec())
      },
      contentKey = { it::class },
      label = "deviceConnectStatus",
      modifier = Modifier.padding(padding).fillMaxSize().padding(Dimens.ScreenPadding),
    ) { targetStatus ->
      Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(Dimens.CardGap),
      ) {
        when (targetStatus) {
          is DeviceConnectStatus.Connecting ->
            ConnectingCard(
              status = targetStatus,
              onCancel = onCancel,
              nowMs = nowMs,
            )
          is DeviceConnectStatus.Failed ->
            FailureCard(cause = targetStatus.cause, onRetry = onRetry, onBack = onCancel)
        }
      }
    }
  }
}

@Composable
private fun ConnectingCard(
  status: DeviceConnectStatus.Connecting,
  onCancel: () -> Unit,
  nowMs: () -> Long,
) {
  val startedAtMs = status.startedAtMs
  val timeoutMs = status.timeoutMs
  // Drive the progress bar from inside the composable itself using
  // withFrameMillis — the caller only has to provide the wall-clock
  // start time. In preview mode the produceState coroutine returns
  // immediately so the bar freezes at its initial value and the
  // renderer can settle. The caller-supplied [nowMs] also lets
  // previews pin the clock so the rendered PNG is deterministic.
  val inPreview = androidx.compose.ui.platform.LocalInspectionMode.current
  val elapsedMs by
    androidx.compose.runtime.produceState(
      initialValue = (nowMs() - startedAtMs).coerceAtLeast(0L),
      startedAtMs,
    ) {
      if (inPreview) return@produceState
      while (true) {
        androidx.compose.runtime.withFrameMillis {
          value = (nowMs() - startedAtMs).coerceAtLeast(0L)
        }
      }
    }
  val progress = (elapsedMs.toFloat() / timeoutMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
  val remainingS = ((timeoutMs - elapsedMs).coerceAtLeast(0) / 1000).toInt()
  androidx.compose.material3.Surface(
    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.primaryContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.Contrast,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onPrimaryContainer,
          modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.size(Dimens.M))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text =
              status.deviceLabel?.let { stringResource(Res.string.status_connecting_to, it) }
                ?: stringResource(Res.string.status_connecting),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
          Text(
            text =
              if (status.waitingToRetry) stringResource(Res.string.status_retry_in, remainingS)
              else stringResource(Res.string.status_waiting_radio, remainingS),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
      androidx.compose.material3.LinearWavyProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
      )
      OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(Res.string.btn_cancel))
      }
    }
  }
}

@Composable
private fun FailureCard(cause: Throwable, onRetry: (() -> Unit)?, onBack: () -> Unit) {
  var detailsOpen by rememberSaveable { mutableStateOf(false) }
  val scroll = rememberScrollState()
  val stack =
    remember(cause) {
      buildString {
        val messages = generateSequence<Throwable>(cause) { it.cause }.toList()
        messages.forEachIndexed { i, t ->
          if (i > 0) append("Caused by: ")
          append(t::class.simpleName ?: "Throwable")
          append(": ")
          append(t.message ?: "(no message)")
          append('\n')
        }
        append('\n')
        append(cause.stackTraceToString())
      }
    }
  androidx.compose.material3.Surface(
    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.errorContainer,
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.ErrorOutline,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(Modifier.size(Dimens.S))
        Text(
          text = stringResource(Res.string.status_connection_failed),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
      Text(
        text = cause.message ?: stringResource(Res.string.status_unknown_error),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onErrorContainer,
      )
      FlowRow(horizontalArrangement = Arrangement.spacedBy(Dimens.S)) {
        if (onRetry != null) {
          Button(onClick = onRetry) { Text(stringResource(Res.string.btn_try_again)) }
        }
        OutlinedButton(
          onClick = onBack,
          colors =
            ButtonDefaults.outlinedButtonColors(
              contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
        ) {
          Text(stringResource(Res.string.btn_back_to_scanner))
        }
      }
    }
  }
  OutlinedCard(onClick = { detailsOpen = !detailsOpen }, modifier = Modifier.fillMaxWidth()) {
    Column(modifier = Modifier.padding(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = stringResource(Res.string.label_details),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f),
        )
        Icon(
          imageVector = if (detailsOpen) MeshIcons.ExpandLess else MeshIcons.ExpandMore,
          contentDescription =
            stringResource(if (detailsOpen) Res.string.cd_collapse else Res.string.cd_expand),
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (detailsOpen) {
        Spacer(Modifier.size(Dimens.XS))
        Text(
          text = stack,
          style =
            MaterialTheme.typography.bodySmall.copy(
              fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            ),
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.fillMaxWidth().height(280.dp).verticalScroll(scroll),
        )
      }
    }
  }
}
