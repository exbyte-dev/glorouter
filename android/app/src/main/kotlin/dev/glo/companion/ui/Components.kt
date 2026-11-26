package dev.glo.companion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.glo.companion.R
import dev.glo.companion.data.RouterStatus
import dev.glo.companion.data.SignalLevel
import dev.glo.companion.ui.theme.LocalDarkTheme
import dev.glo.companion.ui.theme.QualityColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    state: StatusUiState,
    host: String,
    demoMode: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val status = state.status
    // Mirrors the web header's session dot: green when signed in, amber when
    // only the open readings are available, grey before the first answer.
    val (dot, word) = when {
        demoMode -> MaterialTheme.colorScheme.tertiary to stringResource(R.string.session_demo)
        status == null -> MaterialTheme.colorScheme.outline to stringResource(R.string.session_connecting)
        status.authed -> qualityColor(SignalLevel.GOOD) to stringResource(R.string.session_signed_in)
        else -> qualityColor(SignalLevel.FAIR) to stringResource(R.string.session_open)
    }
    TopAppBar(
        title = {
            Column {
                Text(
                    stringResource(R.string.device_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(dot, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (demoMode) word else "$word · $host",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
        actions = {
            IconButton(onClick = onRefresh, enabled = !state.refreshing) {
                if (state.refreshing) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                } else {
                    Icon(Icons.Outlined.Refresh, contentDescription = stringResource(R.string.status_refresh))
                }
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Settings, contentDescription = stringResource(R.string.settings_open))
            }
        },
    )
}

@Composable
fun DemoBanner(onExit: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 4.dp),
        ) {
            Icon(
                Icons.Outlined.Science,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.demo_banner),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
            )
            TextButton(onClick = onExit) { Text(stringResource(R.string.demo_exit)) }
        }
    }
}

@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.small,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 14.dp, end = 4.dp),
        ) {
            Icon(
                Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            )
            if (onDismiss != null) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.action_dismiss),
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

/**
 * The one-line meter pinned above the Messages, USSD and Speed tabs, the
 * equivalent of the web dashboard's collapsed headbar.
 */
@Composable
fun SignalStrip(status: RouterStatus?, everLoaded: Boolean) {
    val reading = status?.reading
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (reading == null) {
                    Text(
                        text = stringResource(if (everLoaded) R.string.status_no_reading else R.string.status_checking),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    return@Row
                }
                val tint = qualityColor(reading.level)
                val word = stringResource(qualityWord(reading.level))
                SignalBars(
                    bars = reading.bars,
                    tint = tint,
                    contentDescription = stringResource(
                        R.string.status_bars_description, word, reading.bars, SignalLevel.MAX_BARS,
                    ),
                    barWidth = 5.dp,
                    shortestBar = 5.dp,
                    barStep = 4.dp,
                    gap = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
                Text(word, style = MaterialTheme.typography.titleSmall, color = tint)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (reading.metric.isDbm) stringResource(R.string.status_dbm, reading.metric.label, reading.dbm)
                    else stringResource(R.string.status_bars_of, reading.dbm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                status.networkType.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (reading != null) {
                Spacer(Modifier.size(8.dp))
                LinearProgressIndicator(
                    progress = { reading.fraction },
                    color = qualityColor(reading.level),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    drawStopIndicator = {},
                    gapSize = 0.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** A titled card, the building block of every tab. */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

fun qualityWord(level: SignalLevel): Int = when (level) {
    SignalLevel.EXCELLENT -> R.string.quality_excellent
    SignalLevel.GOOD -> R.string.quality_good
    SignalLevel.FAIR -> R.string.quality_fair
    SignalLevel.WEAK -> R.string.quality_weak
}

/** Excellent and good share a colour, as they do in the web dashboard. */
@Composable
fun qualityColor(level: SignalLevel): Color {
    val dark = LocalDarkTheme.current
    return when (level) {
        SignalLevel.EXCELLENT, SignalLevel.GOOD -> if (dark) QualityColors.GoodDark else QualityColors.Good
        SignalLevel.FAIR -> if (dark) QualityColors.FairDark else QualityColors.Fair
        SignalLevel.WEAK -> if (dark) QualityColors.PoorDark else QualityColors.Poor
    }
}
