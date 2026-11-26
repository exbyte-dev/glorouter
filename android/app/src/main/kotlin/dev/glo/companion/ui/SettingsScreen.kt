package dev.glo.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.glo.companion.R
import dev.glo.companion.data.RouterSettings
import dev.glo.companion.data.ThemeChoice
import dev.glo.companion.net.HostValidation

/**
 * Where the router address, password and (behind Advanced) username are
 * entered. Doubles as first-run setup and later editing, since the fields and
 * the validation are identical either way.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: RouterSettings,
    showPreferences: Boolean,
    onSave: (host: String, username: String, password: String) -> Unit,
    onPollSecondsChange: (Int) -> Unit,
    onThemeChange: (ThemeChoice) -> Unit,
    onBack: (() -> Unit)?,
    /** Null once the app is set up for real — only offered during first setup. */
    onTryDemo: (() -> Unit)? = null,
) {
    // In demo mode the saved fields still hold whatever was there before (or
    // the defaults), which is what someone leaving demo wants to edit.
    var host by rememberSaveable(settings.host) { mutableStateOf(settings.host) }
    var username by rememberSaveable(settings.username) { mutableStateOf(settings.username) }
    var password by remember(settings.password) { mutableStateOf(settings.password) }
    var showAdvanced by rememberSaveable { mutableStateOf(settings.username != RouterSettings.DEFAULT_USERNAME) }
    var passwordVisible by remember { mutableStateOf(false) }
    var attemptedSave by remember { mutableStateOf(false) }

    val normalizedHost = HostValidation.normalize(host)
    val hostError = if (attemptedSave) HostValidation.reasonInvalid(normalizedHost) else null
    val passwordError = if (attemptedSave && password.isEmpty()) {
        stringResource(R.string.setup_password_required)
    } else {
        null
    }
    val firstRun = onBack == null

    Scaffold(
        topBar = {
            if (!firstRun) {
                TopAppBar(
                    title = { Text(stringResource(R.string.settings_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack!!) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = stringResource(R.string.settings_back),
                            )
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (firstRun) {
                Spacer(Modifier.height(24.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        Icons.Outlined.Router,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineSmall)
                Text(
                    text = stringResource(R.string.setup_intro, stringResource(R.string.device_name)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                SettingsHeading(stringResource(R.string.settings_router))
            }

            OutlinedTextField(
                value = host,
                onValueChange = { host = it },
                label = { Text(stringResource(R.string.setup_host_label)) },
                leadingIcon = { Icon(Icons.Outlined.Router, contentDescription = null) },
                supportingText = { Text(hostError ?: stringResource(R.string.setup_host_hint)) },
                isError = hostError != null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.setup_password_label)) },
                leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                supportingText = { Text(passwordError ?: stringResource(R.string.setup_password_hint)) },
                isError = passwordError != null,
                singleLine = true,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = stringResource(
                                if (passwordVisible) R.string.setup_hide_password else R.string.setup_show_password,
                            ),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            // The device allows five wrong passwords before a timed lockout, so
            // say so where the password is typed rather than after it bites.
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.lockout_warning), style = MaterialTheme.typography.bodySmall)
                }
            }

            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Text(stringResource(R.string.setup_advanced))
                Spacer(Modifier.width(4.dp))
                Icon(if (showAdvanced) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
            }
            if (showAdvanced) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.setup_username_label)) },
                    supportingText = { Text(stringResource(R.string.setup_username_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Button(
                onClick = {
                    attemptedSave = true
                    if (HostValidation.isValid(normalizedHost) && password.isNotEmpty()) {
                        onSave(normalizedHost, username, password)
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(stringResource(R.string.setup_save))
            }

            // Offered only during first setup, so the app can be evaluated —
            // and reviewed for the Play Store — without the hardware.
            if (onTryDemo != null) {
                Text(
                    text = stringResource(R.string.demo_explain),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onTryDemo, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Outlined.Science, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.demo_try))
                }
            }

            if (showPreferences) {
                SettingsHeading(stringResource(R.string.settings_display))
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyMedium)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    val choices = ThemeChoice.entries
                    choices.forEachIndexed { index, choice ->
                        SegmentedButton(
                            selected = settings.theme == choice,
                            onClick = { onThemeChange(choice) },
                            shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                        ) {
                            Text(
                                stringResource(
                                    when (choice) {
                                        ThemeChoice.SYSTEM -> R.string.theme_system
                                        ThemeChoice.LIGHT -> R.string.theme_light
                                        ThemeChoice.DARK -> R.string.theme_dark
                                    },
                                ),
                            )
                        }
                    }
                }

                Text(stringResource(R.string.settings_refresh_rate), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RouterSettings.POLL_CHOICES.forEach { seconds ->
                        FilterChip(
                            selected = settings.pollSeconds == seconds,
                            onClick = { onPollSecondsChange(seconds) },
                            label = { Text(stringResource(R.string.settings_seconds, seconds)) },
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.settings_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SettingsHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )
}
