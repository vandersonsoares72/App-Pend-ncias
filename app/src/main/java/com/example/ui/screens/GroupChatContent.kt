package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.GroupMessage
import com.example.data.GroupMessageType
import com.example.data.KanbanGroup
import com.example.ui.UiState
import com.example.ui.theme.LocalKanbanColors
import com.example.ui.util.VoicePlaybackState
import com.example.ui.util.VoicePlayerController
import com.example.ui.util.VoiceRecorderController
import com.example.ui.util.formatVoiceDuration
import com.google.firebase.Timestamp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun GroupChatContent(
    currentUserId: String,
    groups: List<KanbanGroup>,
    activeChatGroup: KanbanGroup?,
    messagesState: UiState<List<GroupMessage>>,
    isSending: Boolean,
    onSelectChatGroup: (String) -> Unit,
    onMarkChatRead: (String) -> Unit,
    onSendText: (groupId: String, text: String, onSuccess: () -> Unit) -> Unit,
    onSendVoice: (groupId: String, audioBase64: String, durationSec: Int, onSuccess: () -> Unit) -> Unit,
    onDeleteMessage: (groupId: String, messageId: String) -> Unit,
    onMicPermissionDenied: () -> Unit,
    onErrorFeedback: (String) -> Unit,
    onGoToTeam: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val kanbanColors = LocalKanbanColors.current

    val recorderController = remember(context) { VoiceRecorderController(context.applicationContext) }
    val playerController = remember(context) { VoicePlayerController(context.applicationContext) }
    val playbackState by playerController.playbackState.collectAsStateWithLifecycle()

    var draftText by rememberSaveable(activeChatGroup?.id) { mutableStateOf("") }
    var isRecording by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableIntStateOf(0) }
    val liveAmplitudes = remember { mutableStateListOf<Float>() }
    var messagePendingDelete by remember { mutableStateOf<GroupMessage?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            recorderController.release()
            playerController.release()
        }
    }

    // Stop active playback or recording when switching groups
    LaunchedEffect(activeChatGroup?.id) {
        playerController.stop()
        if (isRecording) {
            recorderController.cancelRecording()
            isRecording = false
            recordingSeconds = 0
            liveAmplitudes.clear()
        }
    }

    // Poll playback progress while audio is playing
    LaunchedEffect(playbackState.isPlaying, playbackState.messageId) {
        while (playbackState.isPlaying) {
            playerController.refreshProgress()
            delay(120L)
        }
    }

    // Poll recording elapsed time and live amplitude bars, auto-stop at 60s
    LaunchedEffect(isRecording, activeChatGroup?.id) {
        if (!isRecording) return@LaunchedEffect
        val targetGroupId = activeChatGroup?.id ?: return@LaunchedEffect
        while (isRecording) {
            val elapsed = recorderController.getElapsedSeconds()
            recordingSeconds = elapsed
            val amp = recorderController.getNormalizedAmplitude()
            liveAmplitudes.add(amp)
            if (liveAmplitudes.size > 20) {
                liveAmplitudes.removeAt(0)
            }
            if (elapsed >= VoiceRecorderController.MAX_DURATION_SEC) {
                isRecording = false
                val recorded = recorderController.stopRecording()
                recordingSeconds = 0
                liveAmplitudes.clear()
                recorded.onSuccess { voice ->
                    onSendVoice(targetGroupId, voice.base64, voice.durationSec) {}
                }.onFailure { err ->
                    onErrorFeedback(err.message ?: "Não foi possível finalizar o áudio.")
                }
                break
            }
            delay(120L)
        }
    }

    val startVoiceRecording: () -> Unit = {
        playerController.stop()
        recorderController.startRecording()
            .onSuccess {
                liveAmplitudes.clear()
                recordingSeconds = 0
                isRecording = true
            }
            .onFailure { err ->
                isRecording = false
                onErrorFeedback(err.message ?: "Não foi possível iniciar o microfone.")
            }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceRecording()
        } else {
            onMicPermissionDenied()
        }
    }

    // Auto mark current group chat as read when entering or receiving new messages
    val latestMessageId = (messagesState as? UiState.Success)?.data?.lastOrNull()?.id
    LaunchedEffect(activeChatGroup?.id, latestMessageId, activeChatGroup?.lastMessageAt) {
        val group = activeChatGroup ?: return@LaunchedEffect
        if (group.hasUnreadMessagesFor(currentUserId)) {
            onMarkChatRead(group.id)
        }
    }

    if (groups.isEmpty() || activeChatGroup == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, kanbanColors.cardBorder),
                modifier = Modifier.widthIn(max = 420.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = kanbanColors.startedContainer,
                        shape = CircleShape,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Forum,
                                contentDescription = null,
                                tint = kanbanColors.onStartedContainer,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.chat_no_groups_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.chat_no_groups_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onGoToTeam,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("chat_go_to_team_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.chat_go_to_team))
                    }
                }
            }
        }
        return
    }

    Column(
        modifier = modifier.fillMaxSize()
    ) {
        // Group Channel Selector Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            groups.forEach { group ->
                val isSelected = group.id == activeChatGroup.id
                val hasUnread = group.hasUnreadMessagesFor(currentUserId)
                Surface(
                    onClick = { onSelectChatGroup(group.id) },
                    shape = RoundedCornerShape(100.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else kanbanColors.cardBorder
                    ),
                    modifier = Modifier.testTag("chat_group_chip_${group.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Groups,
                            contentDescription = null,
                            tint = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected || hasUnread) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (hasUnread && !isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(kanbanColors.pendingAccent)
                            )
                        }
                    }
                }
            }
        }

        // Active Channel Subheader
        val memberCount = activeChatGroup.memberUids.size
        val membersLabel = if (memberCount == 1) {
            stringResource(R.string.workspace_member_singular)
        } else {
            stringResource(R.string.workspace_members_count, memberCount)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${activeChatGroup.name} • $membersLabel",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = kanbanColors.cardBorder)

        // Messages Area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            when (messagesState) {
                is UiState.Loading -> {
                    CircularProgressIndicator()
                }

                is UiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = stringResource(R.string.chat_error_load),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = messagesState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                is UiState.Success -> {
                    val messages = messagesState.data
                    if (messages.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .padding(28.dp)
                                .widthIn(max = 360.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = kanbanColors.columnSurface,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, kanbanColors.cardBorder),
                                modifier = Modifier.size(60.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Forum,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.chat_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = stringResource(R.string.chat_empty_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        val listState = rememberLazyListState()
                        LaunchedEffect(activeChatGroup.id, messages.size) {
                            if (messages.isNotEmpty()) {
                                listState.animateScrollToItem(messages.lastIndex)
                            }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 780.dp)
                                .testTag("chat_messages_list"),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(items = messages, key = { it.id }) { msg ->
                                val isMine = msg.senderUid == currentUserId
                                ChatMessageBubble(
                                    message = msg,
                                    isMine = isMine,
                                    playbackState = playbackState,
                                    onToggleVoicePlay = {
                                        playerController.togglePlay(
                                            messageId = msg.id,
                                            audioBase64 = msg.audioBase64,
                                            fallbackDurationSec = msg.durationSec
                                        ).onFailure { err ->
                                            onErrorFeedback(
                                                err.message ?: "Não foi possível reproduzir o áudio."
                                            )
                                        }
                                    },
                                    onRequestDelete = if (isMine) {
                                        { messagePendingDelete = msg }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
        }

        // Composer Bar (Text or Live Voice Recording)
        HorizontalDivider(color = kanbanColors.cardBorder)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isRecording) {
                VoiceRecordingComposerBar(
                    elapsedSeconds = recordingSeconds,
                    amplitudes = liveAmplitudes,
                    isSending = isSending,
                    onCancel = {
                        recorderController.cancelRecording()
                        isRecording = false
                        recordingSeconds = 0
                        liveAmplitudes.clear()
                    },
                    onStopAndSend = {
                        isRecording = false
                        val result = recorderController.stopRecording()
                        recordingSeconds = 0
                        liveAmplitudes.clear()
                        result.onSuccess { voice ->
                            onSendVoice(activeChatGroup.id, voice.base64, voice.durationSec) {}
                        }.onFailure { err ->
                            onErrorFeedback(err.message ?: "Não foi possível gravar o áudio.")
                        }
                    }
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { if (it.length <= 1000) draftText = it },
                        placeholder = { Text(stringResource(R.string.chat_input_placeholder)) },
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_message_input")
                    )

                    val hasText = draftText.trim().isNotEmpty()
                    if (hasText) {
                        Surface(
                            onClick = {
                                if (!isSending) {
                                    val toSend = draftText
                                    onSendText(activeChatGroup.id, toSend) {
                                        draftText = ""
                                    }
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("chat_send_text_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSending) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Send,
                                        contentDescription = stringResource(R.string.chat_send_desc),
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            onClick = {
                                if (!isSending) {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        startVoiceRecording()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                }
                            },
                            shape = CircleShape,
                            color = kanbanColors.startedContainer,
                            border = BorderStroke(1.dp, kanbanColors.startedAccent.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .size(50.dp)
                                .testTag("chat_record_voice_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isSending) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = kanbanColors.onStartedContainer,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Mic,
                                        contentDescription = stringResource(R.string.chat_record_voice_desc),
                                        tint = kanbanColors.onStartedContainer,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Confirm Delete Message Dialog
    val deleteTarget = messagePendingDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { messagePendingDelete = null },
            title = { Text(stringResource(R.string.chat_confirm_delete_title)) },
            text = { Text(stringResource(R.string.chat_confirm_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (playbackState.messageId == deleteTarget.id) {
                            playerController.stop()
                        }
                        onDeleteMessage(activeChatGroup.id, deleteTarget.id)
                        messagePendingDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_message_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { messagePendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun VoiceRecordingComposerBar(
    elapsedSeconds: Int,
    amplitudes: List<Float>,
    isSending: Boolean,
    onCancel: () -> Unit,
    onStopAndSend: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "rec_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_dot_alpha"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("voice_recording_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            onClick = onCancel,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier
                .size(48.dp)
                .testTag("cancel_voice_recording_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.chat_recording_cancel_desc),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.38f),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
            modifier = Modifier.weight(1f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .alpha(pulseAlpha)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.chat_recording_label),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = "${formatVoiceDuration(elapsedSeconds)} / 1:00",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        val barsCount = 20
                        for (i in 0 until barsCount) {
                            val amp = amplitudes.getOrNull(i) ?: 0.14f
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height((4f + amp * 14f).dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.75f))
                            )
                        }
                    }
                }
            }
        }

        Surface(
            onClick = { if (!isSending) onStopAndSend() },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .size(48.dp)
                .testTag("send_voice_recording_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Send,
                    contentDescription = stringResource(R.string.chat_recording_send_desc),
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: GroupMessage,
    isMine: Boolean,
    playbackState: VoicePlaybackState,
    onToggleVoicePlay: () -> Unit,
    onRequestDelete: (() -> Unit)?
) {
    val kanbanColors = LocalKanbanColors.current
    val bubbleShape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (isMine) 18.dp else 4.dp,
        bottomEnd = if (isMine) 4.dp else 18.dp
    )
    val containerColor = if (isMine) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (isMine) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = contentColor.copy(alpha = 0.7f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_message_item_${message.id}"),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        if (!isMine) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(kanbanColors.startedContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = message.senderName.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = kanbanColors.onStartedContainer
                )
            }
            Spacer(Modifier.width(8.dp))
        }

        Surface(
            color = containerColor,
            shape = bubbleShape,
            border = if (isMine) null else BorderStroke(1.dp, kanbanColors.cardBorder),
            tonalElevation = if (isMine) 0.dp else 1.dp,
            modifier = Modifier.widthIn(min = 120.dp, max = 310.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                // Header: Sender name + optional Delete button for own messages
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isMine) {
                            stringResource(R.string.chat_you_label)
                        } else {
                            message.senderName.ifBlank { "Membro" }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isMine) MaterialTheme.colorScheme.primary else kanbanColors.startedAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (onRequestDelete != null) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.chat_delete_message_desc),
                            tint = secondaryColor,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable(onClick = onRequestDelete)
                                .testTag("delete_chat_msg_${message.id}")
                        )
                    }
                }

                // Body: Text or Voice Player
                if (message.typeEnum() == GroupMessageType.VOICE) {
                    val isThisMessage = playbackState.messageId == message.id
                    val isPlayingThis = isThisMessage && playbackState.isPlaying
                    val totalMs = if (isThisMessage && playbackState.durationMs > 0) {
                        playbackState.durationMs
                    } else {
                        message.durationSec.coerceAtLeast(1) * 1000
                    }
                    val currentMs = if (isThisMessage) playbackState.currentPositionMs else 0
                    val progress = (currentMs.toFloat() / totalMs.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = onToggleVoicePlay,
                            shape = CircleShape,
                            color = if (isMine) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                kanbanColors.startedContainer
                            },
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("voice_play_button_${message.id}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlayingThis) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(
                                        if (isPlayingThis) R.string.chat_voice_pause_desc else R.string.chat_voice_play_desc
                                    ),
                                    tint = if (isMine) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        kanbanColors.onStartedContainer
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            // Deterministic decorative waveform bars with live playback fill
                            val waveHeights = remember(message.id) {
                                val seed = message.id.hashCode()
                                List(16) { idx ->
                                    val v = ((seed ushr (idx % 12)) + idx * 7) and 0x7
                                    (6 + v * 2).dp
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(22.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.5.dp)
                            ) {
                                waveHeights.forEachIndexed { idx, barHeight ->
                                    val barFraction = (idx + 1).toFloat() / waveHeights.size.toFloat()
                                    val isFilled = isThisMessage && barFraction <= progress
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(barHeight)
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(
                                                if (isFilled) {
                                                    if (isMine) MaterialTheme.colorScheme.primary else kanbanColors.startedAccent
                                                } else {
                                                    contentColor.copy(alpha = 0.25f)
                                                }
                                            )
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = secondaryColor,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = if (isThisMessage && currentMs > 0) {
                                            "${formatVoiceDuration(currentMs / 1000)} / ${formatVoiceDuration(message.durationSec)}"
                                        } else {
                                            formatVoiceDuration(message.durationSec)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondaryColor
                                    )
                                }
                                Text(
                                    text = formatChatTimestamp(message.createdAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secondaryColor
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor
                    )
                    Text(
                        text = formatChatTimestamp(message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryColor,
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            }
        }
    }
}

private fun formatChatTimestamp(timestamp: Timestamp?): String {
    if (timestamp == null) return ""
    val date = timestamp.toDate()
    val now = Date()
    val locale = Locale("pt", "BR")
    val dayFmt = SimpleDateFormat("yyyyMMdd", locale)
    val isSameDay = dayFmt.format(date) == dayFmt.format(now)
    val fmt = if (isSameDay) {
        SimpleDateFormat("HH:mm", locale)
    } else {
        SimpleDateFormat("dd/MM HH:mm", locale)
    }
    return fmt.format(date)
}
