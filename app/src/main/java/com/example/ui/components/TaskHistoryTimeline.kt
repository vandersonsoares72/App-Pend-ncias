package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.TaskHistoryAction
import com.example.data.TaskHistoryEntry
import com.example.data.TaskStatus
import com.example.ui.UiState
import com.example.ui.theme.LocalKanbanColors
import com.example.ui.util.formatAccessTimestamp

@Composable
fun TaskHistoryTimeline(
    historyState: UiState<List<TaskHistoryEntry>>,
    modifier: Modifier = Modifier
) {
    val kanbanColors = LocalKanbanColors.current

    when (historyState) {
        is UiState.Loading -> {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        }

        is UiState.Error -> {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(16.dp),
                modifier = modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.history_error_load),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        is UiState.Success -> {
            val entries = historyState.data
            if (entries.isEmpty()) {
                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = kanbanColors.columnSurface,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.size(56.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.history_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.history_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                Column(
                    modifier = modifier
                        .fillMaxWidth()
                        .testTag("task_history_timeline"),
                    verticalArrangement = Arrangement.spacedBy(0.dp)
                ) {
                    entries.forEachIndexed { index, entry ->
                        HistoryTimelineRow(
                            entry = entry,
                            isLast = index == entries.lastIndex
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTimelineRow(
    entry: TaskHistoryEntry,
    isLast: Boolean
) {
    val kanbanColors = LocalKanbanColors.current
    val action = entry.actionEnum()
    val timestampText = remember(entry.createdAt) { formatAccessTimestamp(entry.createdAt) }

    val (icon, labelRes, accent, container, onContainer) = when (action) {
        TaskHistoryAction.CRIADA -> ActionVisuals(
            icon = Icons.Rounded.AddCircleOutline,
            labelRes = R.string.history_action_created,
            accent = kanbanColors.doneAccent,
            container = kanbanColors.doneContainer,
            onContainer = kanbanColors.onDoneContainer
        )
        TaskHistoryAction.MOVIDA -> ActionVisuals(
            icon = Icons.Rounded.SwapHoriz,
            labelRes = R.string.history_action_moved,
            accent = kanbanColors.startedAccent,
            container = kanbanColors.startedContainer,
            onContainer = kanbanColors.onStartedContainer
        )
        TaskHistoryAction.EDITADA -> ActionVisuals(
            icon = Icons.Rounded.Edit,
            labelRes = R.string.history_action_edited,
            accent = kanbanColors.pendingAccent,
            container = kanbanColors.pendingContainer,
            onContainer = kanbanColors.onPendingContainer
        )
        TaskHistoryAction.ACESSADA -> ActionVisuals(
            icon = Icons.Rounded.Visibility,
            labelRes = R.string.history_action_accessed,
            accent = MaterialTheme.colorScheme.onSurfaceVariant,
            container = MaterialTheme.colorScheme.surfaceVariant,
            onContainer = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TaskHistoryAction.CHECKLIST -> ActionVisuals(
            icon = Icons.Rounded.Checklist,
            labelRes = R.string.history_action_checklist,
            accent = kanbanColors.startedAccent,
            container = kanbanColors.startedContainer,
            onContainer = kanbanColors.onStartedContainer
        )
        TaskHistoryAction.EXCLUIDA -> ActionVisuals(
            icon = Icons.Rounded.DeleteOutline,
            labelRes = R.string.history_action_deleted,
            accent = kanbanColors.highPriority,
            container = kanbanColors.highPriorityContainer,
            onContainer = kanbanColors.highPriority
        )
        TaskHistoryAction.RESTAURADA -> ActionVisuals(
            icon = Icons.Rounded.RestoreFromTrash,
            labelRes = R.string.history_action_restored,
            accent = kanbanColors.doneAccent,
            container = kanbanColors.doneContainer,
            onContainer = kanbanColors.onDoneContainer
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .testTag("history_entry_${entry.id}")
    ) {
        // Left Timeline Spine + Action Node
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(34.dp)
        ) {
            Surface(
                color = container,
                shape = CircleShape,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (!isLast) {
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .weight(1f)
                        .background(kanbanColors.cardBorder)
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        // Right Content Card
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, kanbanColors.cardBorder),
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isLast) 4.dp else 12.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.actorName.ifBlank { "Usuário" },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        color = container,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = onContainer,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (timestampText != null) {
                        Text(
                            text = timestampText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Stage transition badges when moving or changing status
                val from = entry.fromStatusEnum()
                val to = entry.toStatusEnum()
                if (from != null && to != null && from != to) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusMiniChip(from)
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        StatusMiniChip(to)
                    }
                }

                if (entry.details.isNotBlank()) {
                    Text(
                        text = entry.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusMiniChip(status: TaskStatus) {
    val kanbanColors = LocalKanbanColors.current
    val (labelRes, container, content) = when (status) {
        TaskStatus.PENDENTE -> Triple(R.string.status_pending, kanbanColors.pendingContainer, kanbanColors.onPendingContainer)
        TaskStatus.INICIADO -> Triple(R.string.status_started, kanbanColors.startedContainer, kanbanColors.onStartedContainer)
        TaskStatus.CONCLUIDO -> Triple(R.string.status_done, kanbanColors.doneContainer, kanbanColors.onDoneContainer)
    }
    Surface(
        color = container,
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

private data class ActionVisuals(
    val icon: ImageVector,
    val labelRes: Int,
    val accent: Color,
    val container: Color,
    val onContainer: Color
)
