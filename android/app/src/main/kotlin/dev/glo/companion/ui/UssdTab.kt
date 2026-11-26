package dev.glo.companion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.glo.companion.R
import dev.glo.companion.data.UssdCode

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UssdTab(viewModel: UssdViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val codes by viewModel.codes.collectAsStateWithLifecycle()
    UssdContent(state, codes, viewModel)
}

/** Stateless, so it can be previewed and screenshot-tested. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UssdContent(state: UssdUiState, codes: List<UssdCode>, viewModel: UssdActions) {    var input by rememberSaveable { mutableStateOf("") }
    var managing by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(state.turns.size) {
        if (state.turns.isNotEmpty()) listState.animateScrollToItem(state.turns.size - 1)
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        // Saved codes, one tap to dial, as the web dashboard's chip row.
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.ussd_saved),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (codes.isNotEmpty()) {
                    TextButton(onClick = { managing = !managing }) {
                        Text(stringResource(if (managing) R.string.action_done else R.string.ussd_manage))
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                codes.forEach { code ->
                    if (managing) {
                        InputChip(
                            selected = false,
                            onClick = { viewModel.removeCode(code.label) },
                            label = { Text(code.label) },
                            trailingIcon = {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.ussd_remove, code.label),
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    } else {
                        AssistChip(
                            onClick = { viewModel.send(code.code) },
                            enabled = !state.busy,
                            label = { Text("${code.label}  ·  ${code.code}") },
                        )
                    }
                }
                AssistChip(
                    onClick = { adding = true },
                    label = { Text(stringResource(R.string.ussd_add)) },
                    leadingIcon = { Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }

        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.size(4.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.turns.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        Icons.Outlined.Dialpad,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(stringResource(R.string.ussd_empty), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.ussd_empty_detail),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.turns) { turn -> Bubble(turn) }
                    if (state.busy) {
                        item {
                            Text(
                                stringResource(R.string.ussd_waiting),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                if (state.awaitingReply) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.ussd_reply_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::cancel, enabled = !state.busy) {
                            Text(stringResource(R.string.ussd_end))
                        }
                    }
                } else if (state.turns.isNotEmpty() && !state.busy) {
                    Row {
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = viewModel::clear) { Text(stringResource(R.string.ussd_clear)) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val submit = {
                        if (state.awaitingReply) viewModel.reply(input) else viewModel.send(input)
                        input = ""
                    }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = {
                            Text(stringResource(if (state.awaitingReply) R.string.ussd_reply_placeholder else R.string.ussd_code_placeholder))
                        },
                        singleLine = true,
                        enabled = !state.busy,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { if (input.isNotBlank()) submit() }),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.size(8.dp))
                    FilledIconButton(
                        onClick = submit,
                        enabled = !state.busy && input.isNotBlank(),
                        modifier = Modifier.size(52.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = stringResource(R.string.ussd_send))
                    }
                }
            }
        }
    }

    if (adding) {
        AddCodeDialog(
            initialCode = input.takeIf { it.startsWith("*") }.orEmpty(),
            existing = codes,
            onDismiss = { adding = false },
            onSave = { label, code ->
                viewModel.saveCode(label, code)
                adding = false
            },
        )
    }
}

@Composable
private fun Bubble(turn: UssdTurn) {
    val outgoing = turn.outgoing
    val (bg, fg) = when {
        turn.isError -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        outgoing -> MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurface
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (outgoing) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(
            color = bg,
            contentColor = fg,
            shape = RoundedCornerShape(
                topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (outgoing) 18.dp else 4.dp,
                bottomEnd = if (outgoing) 4.dp else 18.dp,
            ),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            // Selectable: balances and voucher codes get copied out of here.
            SelectionContainer {
                Text(
                    turn.text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun AddCodeDialog(
    initialCode: String,
    existing: List<UssdCode>,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    var code by remember { mutableStateOf(initialCode) }
    val replaces = existing.any { it.label.equals(label.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
        title = { Text(stringResource(R.string.ussd_add_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringResource(R.string.ussd_label)) },
                    singleLine = true,
                    supportingText = if (replaces) ({ Text(stringResource(R.string.ussd_replaces)) }) else null,
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text(stringResource(R.string.ussd_code)) },
                    placeholder = { Text(stringResource(R.string.ussd_code_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(label, code) }, enabled = label.isNotBlank() && code.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
