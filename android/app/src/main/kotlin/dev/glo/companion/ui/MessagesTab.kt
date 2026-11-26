package dev.glo.companion.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.glo.companion.R
import dev.glo.companion.net.SmsMessage
import dev.glo.companion.net.SmsText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesTab(viewModel: MessagesViewModel, snackbar: SnackbarHostState) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    MessagesContent(state, viewModel, snackbar)
}

/** Stateless, so it can be previewed and screenshot-tested. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesContent(state: MessagesUiState, viewModel: MessagesActions, snackbar: SnackbarHostState) {    var composeTo by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<Set<String>?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { viewModel.ensureLoaded() }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeNotice()
        }
    }
    BackHandler(enabled = state.selecting) { viewModel.setSelecting(false) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (state.selecting) {
                SelectionBar(
                    count = state.selected.size,
                    enabled = !state.working,
                    onClose = { viewModel.setSelecting(false) },
                    onSelectAll = viewModel::selectAll,
                    onMarkRead = { viewModel.markRead(state.selected) },
                    onDelete = { confirmDelete = state.selected },
                )
            }
            if (state.working || (state.loading && !state.loaded)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            state.error?.let { ErrorBanner(it, onDismiss = viewModel::dismissError) }

            PullToRefreshBox(
                isRefreshing = state.loading && state.loaded,
                onRefresh = viewModel::refresh,
                modifier = Modifier.weight(1f),
            ) {
                if (state.loaded && state.messages.isEmpty()) {
                    EmptyInbox()
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 96.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(state.messages, key = { it.id }) { message ->
                            MessageRow(
                                message = message,
                                selecting = state.selecting,
                                selected = message.id in state.selected,
                                expanded = expanded == message.id,
                                busy = state.working,
                                onClick = {
                                    if (state.selecting) {
                                        viewModel.toggle(message.id)
                                    } else {
                                        expanded = if (expanded == message.id) null else message.id
                                    }
                                },
                                onLongClick = { viewModel.toggle(message.id) },
                                onReply = { composeTo = message.number },
                                onMarkRead = { viewModel.markRead(listOf(message.id)) },
                                onDelete = { confirmDelete = setOf(message.id) },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }

        if (!state.selecting) {
            ExtendedFloatingActionButton(
                onClick = { composeTo = "" },
                icon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
                text = { Text(stringResource(R.string.sms_new)) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
    }

    confirmDelete?.let { ids ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            title = { Text(pluralDelete(ids.size)) },
            text = { Text(stringResource(R.string.sms_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.delete(ids)
                        confirmDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.sms_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    composeTo?.let { to ->
        ComposeSheet(
            initialNumber = to,
            sending = state.sending,
            error = state.error,
            onDismiss = { if (!state.sending) composeTo = null },
            onSend = { number, text -> viewModel.send(number, text) { composeTo = null } },
        )
    }
}

@Composable
private fun pluralDelete(count: Int): String =
    if (count == 1) stringResource(R.string.sms_delete_one) else stringResource(R.string.sms_delete_many, count)

@Composable
private fun SelectionBar(
    count: Int,
    enabled: Boolean,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.action_cancel))
            }
            Text(
                stringResource(R.string.sms_selected, count),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onSelectAll, enabled = enabled) {
                Icon(Icons.Outlined.SelectAll, contentDescription = stringResource(R.string.sms_select_all))
            }
            IconButton(onClick = onMarkRead, enabled = enabled && count > 0) {
                Icon(Icons.Outlined.DoneAll, contentDescription = stringResource(R.string.sms_mark_read))
            }
            IconButton(onClick = onDelete, enabled = enabled && count > 0) {
                Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.sms_delete))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    message: SmsMessage,
    selecting: Boolean,
    selected: Boolean,
    expanded: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onReply: () -> Unit,
    onMarkRead: () -> Unit,
    onDelete: () -> Unit,
) {
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
    else MaterialTheme.colorScheme.surface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .animateContentSize(),
        verticalAlignment = Alignment.Top,
    ) {
        if (selecting) {
            Checkbox(checked = selected, onCheckedChange = { onClick() }, modifier = Modifier.size(40.dp))
        } else {
            Avatar(message)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (message.outgoing) stringResource(R.string.sms_to, message.number) else message.number,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (message.unread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = message.date,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (message.unread) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (message.unread) {
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                }
            }
            Spacer(Modifier.size(2.dp))
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (message.unread) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (expanded && !selecting) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                    TextButton(onClick = onReply, enabled = !busy) {
                        Icon(Icons.AutoMirrored.Outlined.Reply, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.sms_reply))
                    }
                    if (message.unread) {
                        TextButton(onClick = onMarkRead, enabled = !busy) {
                            Icon(Icons.Outlined.MarkEmailRead, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.sms_mark_read))
                        }
                    }
                    TextButton(
                        onClick = onDelete,
                        enabled = !busy,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.sms_delete))
                    }
                }
            }
        }
    }
}

@Composable
private fun Avatar(message: SmsMessage) {
    val initial = message.number.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
    val (bg, fg) = if (message.outgoing) {
        MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(40.dp).background(bg, CircleShape),
    ) {
        if (message.outgoing) {
            Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        } else {
            Text(initial, style = MaterialTheme.typography.titleMedium, color = fg)
        }
    }
}

@Composable
private fun EmptyInbox() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Outlined.Inbox,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.size(12.dp))
        Text(stringResource(R.string.sms_empty), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.sms_empty_detail),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ComposeSheet(
    initialNumber: String,
    sending: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSend: (String, String) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !sending })
    var number by rememberSaveable { mutableStateOf(initialNumber) }
    var text by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.sms_new), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = number,
                onValueChange = { number = it },
                label = { Text(stringResource(R.string.sms_number)) },
                singleLine = true,
                enabled = !sending,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            val (parts, perPart) = SmsText.smsParts(text)
            val unicode = text.isNotEmpty() && !SmsText.isGsm7(text)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.sms_message)) },
                minLines = 3,
                maxLines = 8,
                enabled = !sending,
                supportingText = {
                    // Cost is decided by the encoding, and one foreign
                    // character halves the room per part, so say so.
                    Text(
                        buildString {
                            append(stringResource(R.string.sms_counter, text.length, parts, perPart))
                            if (unicode) append(" · ").append(stringResource(R.string.sms_unicode))
                        },
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (error != null && !sending) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                stringResource(R.string.sms_cost_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { onSend(number, text) },
                enabled = !sending && number.isNotBlank() && text.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (sending) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.sms_sending))
                } else {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.sms_send))
                }
            }
        }
    }
}
