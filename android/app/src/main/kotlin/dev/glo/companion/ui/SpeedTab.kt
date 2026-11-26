package dev.glo.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.glo.companion.R
import dev.glo.companion.data.SpeedPhase

@Composable
fun SpeedTab(viewModel: SpeedViewModel, demoMode: Boolean) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SpeedContent(state, viewModel.targetHost, demoMode, viewModel)
}

/** Stateless, so it can be previewed and screenshot-tested. */
@Composable
fun SpeedContent(state: SpeedUiState, targetHost: String, demoMode: Boolean, viewModel: SpeedActions) {
    val result = state.result

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val downLive = state.phase == SpeedPhase.DOWNLOAD
        MetricCard(
            icon = Icons.Outlined.ArrowDownward,
            label = stringResource(R.string.speed_download),
            value = (if (downLive) state.live else null) ?: result.downMbps,
            unit = stringResource(R.string.unit_mbps),
            active = downLive,
            large = true,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard(
                icon = Icons.Outlined.ArrowUpward,
                label = stringResource(R.string.speed_upload),
                value = result.upMbps,
                unit = stringResource(R.string.unit_mbps),
                active = state.phase == SpeedPhase.UPLOAD,
                modifier = Modifier.weight(1f),
            )
            MetricCard(
                icon = Icons.Outlined.Timer,
                label = stringResource(R.string.speed_ping),
                value = result.pingMs?.toDouble(),
                unit = stringResource(R.string.unit_ms),
                active = state.phase == SpeedPhase.PING,
                whole = true,
                modifier = Modifier.weight(1f),
            )
        }

        state.error?.let { ErrorBanner(it) }

        if (state.running) {
            Text(
                stringResource(
                    when (state.phase) {
                        SpeedPhase.PING, null -> R.string.speed_measuring_ping
                        SpeedPhase.DOWNLOAD -> R.string.speed_measuring_down
                        SpeedPhase.UPLOAD -> R.string.speed_measuring_up
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            OutlinedButton(onClick = viewModel::stop, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Outlined.Stop, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.speed_stop))
            }
        } else {
            Button(onClick = viewModel::run, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (state.finishedAtMs == null) R.string.speed_run else R.string.speed_run_again))
            }
        }

        Text(
            text = state.finishedAtMs?.let { stringResource(R.string.speed_last_run, formatTime(it)) }
                ?: stringResource(R.string.speed_not_run),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )

        SectionCard(title = stringResource(R.string.speed_about)) {
            Text(
                text = if (demoMode) stringResource(R.string.speed_demo_note)
                else stringResource(R.string.speed_note, targetHost),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MetricCard(
    icon: ImageVector,
    label: String,
    value: Double?,
    unit: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    whole: Boolean = false,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(if (large) 20.dp else 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.size(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value?.let { if (whole) it.toInt().toString() else "%.1f".format(it) } ?: "—",
                    style = if (large) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    unit,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = if (large) 8.dp else 4.dp),
                )
            }
            if (active) {
                Spacer(Modifier.size(8.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}
