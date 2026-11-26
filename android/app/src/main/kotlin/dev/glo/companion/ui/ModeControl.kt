package dev.glo.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.glo.companion.R
import dev.glo.companion.data.NetModeState
import dev.glo.companion.net.NetworkMode

/**
 * The mode switcher: one segment per BearerPreference the device accepts,
 * with the web dashboard's short labels so all five fit across a phone.
 *
 * Every segment is disabled while a change is in flight. The device applies
 * the change by re-attaching to the network, so a second request sent
 * underneath the first would race the read-back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeControl(
    mode: NetModeState?,
    changingMode: NetworkMode?,
    onSelect: (NetworkMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            val modes = NetworkMode.entries
            modes.forEachIndexed { index, candidate ->
                SegmentedButton(
                    selected = mode?.configured == candidate,
                    onClick = { if (mode?.configured != candidate) onSelect(candidate) },
                    enabled = changingMode == null,
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                    // No checkmark: it would crowd five segments on a phone.
                    // The fill already says which one is selected.
                    icon = {
                        if (changingMode == candidate) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        }
                    },
                    modifier = Modifier.semantics { contentDescription = candidate.label },
                ) {
                    Text(
                        candidate.shortLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.mode_change_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
