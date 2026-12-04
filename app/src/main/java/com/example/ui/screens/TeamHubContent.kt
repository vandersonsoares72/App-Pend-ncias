package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.MailOutline
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GroupInvite
import com.example.data.KanbanGroup
import com.example.data.WorkspaceTarget
import com.example.ui.theme.LocalKanbanColors

@Composable
fun TeamHubContent(
    currentUserId: String,
    selectedWorkspace: WorkspaceTarget,
    groups: List<KanbanGroup>,
    activeGroup: KanbanGroup?,
    incomingInvites: List<GroupInvite>,
    sentInvites: List<GroupInvite>,
    isBusy: Boolean,
    onSelectWorkspace: (WorkspaceTarget, Boolean) -> Unit,
    onCreateGroup: (name: String, description: String, onSuccess: () -> Unit) -> Unit,
    onJoinByCode: (code: String, onSuccess: () -> Unit) -> Unit,
    onSendEmailInvite: (group: KanbanGroup, email: String, onSuccess: () -> Unit) -> Unit,
    onAcceptInvite: (GroupInvite) -> Unit,
    onDeclineInvite: (String) -> Unit,
    onCancelSentInvite: (String) -> Unit,
    onLeaveGroup: (KanbanGroup) -> Unit,
    onRemoveMember: (KanbanGroup, String) -> Unit,
    onDeleteGroup: (KanbanGroup) -> Unit,
    onOpenGroupChat: (String) -> Unit,
    onCodeCopied: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val kanbanColors = LocalKanbanColors.current

    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var inviteEmailInput by remember(activeGroup?.id) { mutableStateOf("") }
    var confirmLeaveGroup by remember { mutableStateOf<KanbanGroup?>(null) }
    var confirmDeleteGroup by remember { mutableStateOf<KanbanGroup?>(null) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Quick Team Actions: Create Group & Join by Code
            item(key = "team_quick_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { showCreateDialog = true },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("create_group_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GroupAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.team_create_group),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }

                    FilledTonalButton(
                        onClick = { showJoinDialog = true },
                        enabled = !isBusy,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = kanbanColors.startedContainer,
                            contentColor = kanbanColors.onStartedContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("join_group_code_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.team_join_code),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }

            // Incoming Invites Banner Section
            if (incomingInvites.isNotEmpty()) {
                item(key = "header_incoming_invites") {
                    SectionLabel(
                        title = stringResource(R.string.team_pending_invites_section),
                        count = incomingInvites.size,
                        highlight = true
                    )
                }

                items(items = incomingInvites, key = { "incoming_${it.id}" }) { invite ->
                    Surface(
                        color = kanbanColors.pendingContainer,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, kanbanColors.pendingAccent.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("incoming_invite_card_${invite.id}")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = kanbanColors.pendingAccent.copy(alpha = 0.2f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.MailOutline,
                                            contentDescription = null,
                                            tint = kanbanColors.onPendingContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = invite.groupName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = kanbanColors.onPendingContainer
                                    )
                                    Text(
                                        text = stringResource(R.string.team_invited_by, invite.invitedByName),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = kanbanColors.onPendingContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onDeclineInvite(invite.id) },
                                    enabled = !isBusy,
                                    border = BorderStroke(1.dp, kanbanColors.onPendingContainer.copy(alpha = 0.35f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("decline_invite_${invite.id}")
                                ) {
                                    Text(
                                        text = stringResource(R.string.team_decline_invite),
                                        color = kanbanColors.onPendingContainer
                                    )
                                }

                                Button(
                                    onClick = { onAcceptInvite(invite) },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("accept_invite_${invite.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.team_accept_invite))
                                }
                            }
                        }
                    }
                }
            }

            // Workspaces List (Personal + All Joined Groups)
            item(key = "header_workspaces") {
                SectionLabel(
                    title = stringResource(R.string.team_workspaces_section),
                    count = groups.size + 1
                )
            }

            item(key = "workspace_personal") {
                val isSelected = selectedWorkspace is WorkspaceTarget.Personal
                WorkspaceRowCard(
                    title = stringResource(R.string.workspace_personal),
                    subtitle = stringResource(R.string.workspace_personal_subtitle),
                    isGroup = false,
                    isSelected = isSelected,
                    onClick = { onSelectWorkspace(WorkspaceTarget.Personal, true) },
                    modifier = Modifier.testTag("workspace_personal_card")
                )
            }

            items(items = groups, key = { "group_${it.id}" }) { group ->
                val isSelected = (selectedWorkspace as? WorkspaceTarget.Group)?.groupId == group.id
                val memberCount = group.memberUids.size
                val membersText = if (memberCount == 1) {
                    stringResource(R.string.workspace_member_singular)
                } else {
                    stringResource(R.string.workspace_members_count, memberCount)
                }
                val subtitle = if (group.description.isNotBlank()) {
                    "$membersText • ${group.description}"
                } else {
                    membersText
                }
                val hasUnreadChat = group.hasUnreadMessagesFor(currentUserId)
                WorkspaceRowCard(
                    title = group.name,
                    subtitle = subtitle,
                    isGroup = true,
                    isSelected = isSelected,
                    hasUnreadBadge = hasUnreadChat,
                    onClick = { onSelectWorkspace(WorkspaceTarget.Group(group.id), false) },
                    modifier = Modifier.testTag("workspace_group_card_${group.id}")
                )
            }

            if (groups.isEmpty()) {
                item(key = "empty_groups_hint") {
                    Surface(
                        color = kanbanColors.columnSurface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, kanbanColors.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.team_empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            // Active Group Collaboration & Invites Panel
            if (activeGroup != null) {
                item(key = "header_active_group") {
                    SectionLabel(
                        title = stringResource(R.string.team_active_group_section),
                        count = null
                    )
                }

                item(key = "active_group_panel_${activeGroup.id}") {
                    val isOwner = activeGroup.ownerId == currentUserId
                    val members = remember(activeGroup) { activeGroup.membersList() }

                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(22.dp),
                        border = BorderStroke(1.dp, kanbanColors.cardBorder),
                        shadowElevation = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            // Group Title + Open Board shortcut
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = activeGroup.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (activeGroup.description.isNotBlank()) {
                                        Text(
                                            text = activeGroup.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val activeHasUnread = activeGroup.hasUnreadMessagesFor(currentUserId)
                                    OutlinedButton(
                                        onClick = { onOpenGroupChat(activeGroup.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("open_group_chat_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Forum,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text(stringResource(R.string.chat_open_shortcut))
                                        if (activeHasUnread) {
                                            Spacer(Modifier.width(5.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(kanbanColors.pendingAccent)
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            onSelectWorkspace(WorkspaceTarget.Group(activeGroup.id), true)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        modifier = Modifier.testTag("open_group_board_button")
                                    ) {
                                        Text(stringResource(R.string.nav_board))
                                    }
                                }
                            }

                            // Invite Code + Native Share Sheet
                            Surface(
                                color = kanbanColors.columnSurface,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, kanbanColors.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.team_invite_code_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = activeGroup.inviteCode,
                                            style = MaterialTheme.typography.headlineSmall.copy(
                                                fontFamily = MaterialTheme.typography.labelMedium.fontFamily
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.testTag("group_invite_code_text")
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            OutlinedButton(
                                                onClick = {
                                                    clipboard.setText(AnnotatedString(activeGroup.inviteCode))
                                                    onCodeCopied()
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                modifier = Modifier.testTag("copy_invite_code_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ContentCopy,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Spacer(Modifier.width(5.dp))
                                                Text(
                                                    text = stringResource(R.string.team_copy_code),
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                            Button(
                                                onClick = {
                                                    val message = context.getString(
                                                        R.string.team_share_message,
                                                        activeGroup.name,
                                                        activeGroup.inviteCode
                                                    )
                                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_SUBJECT, activeGroup.name)
                                                        putExtra(Intent.EXTRA_TEXT, message)
                                                    }
                                                    val chooser = Intent.createChooser(
                                                        sendIntent,
                                                        context.getString(R.string.team_share_chooser_title)
                                                    )
                                                    context.startActivity(chooser)
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                                modifier = Modifier.testTag("share_invite_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Share,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                                Spacer(Modifier.width(5.dp))
                                                Text(
                                                    text = stringResource(R.string.team_share_invite),
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Direct Invite by Google Email
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.team_invite_by_email_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = inviteEmailInput,
                                        onValueChange = { if (it.length <= 120) inviteEmailInput = it },
                                        placeholder = { Text(stringResource(R.string.team_invite_email_placeholder)) },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("invite_email_input")
                                    )
                                    Button(
                                        onClick = {
                                            onSendEmailInvite(activeGroup, inviteEmailInput) {
                                                inviteEmailInput = ""
                                            }
                                        },
                                        enabled = !isBusy && inviteEmailInput.isNotBlank(),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .height(54.dp)
                                            .testTag("send_email_invite_button")
                                    ) {
                                        if (isBusy) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Send,
                                                contentDescription = stringResource(R.string.team_invite_send_btn),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Sent Pending Invites
                            if (sentInvites.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = stringResource(R.string.team_sent_invites_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    sentInvites.forEach { inv ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.MailOutline,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = inv.invitedEmail,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                IconButton(
                                                    onClick = { onCancelSentInvite(inv.id) },
                                                    modifier = Modifier
                                                        .size(32.dp)
                                                        .testTag("cancel_invite_${inv.id}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = stringResource(R.string.team_cancel_invite_desc),
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = kanbanColors.cardBorder)

                            // Group Members List
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.team_members_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                members.forEach { member ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = member.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = member.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (member.isOwner) {
                                                    Surface(
                                                        color = kanbanColors.doneContainer,
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = stringResource(R.string.team_owner_badge),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = kanbanColors.onDoneContainer,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                            if (member.email.isNotBlank()) {
                                                Text(
                                                    text = member.email,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (isOwner && !member.isOwner) {
                                            IconButton(
                                                onClick = { onRemoveMember(activeGroup, member.uid) },
                                                modifier = Modifier.testTag("remove_member_${member.uid}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PersonRemove,
                                                    contentDescription = stringResource(R.string.team_remove_member_desc),
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = kanbanColors.cardBorder)

                            // Leave or Delete Group
                            if (isOwner) {
                                TextButton(
                                    onClick = { confirmDeleteGroup = activeGroup },
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .testTag("delete_group_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.team_delete_group),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = { confirmLeaveGroup = activeGroup },
                                    modifier = Modifier
                                        .align(Alignment.End)
                                        .testTag("leave_group_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ExitToApp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.team_leave_group),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialog: Create Group
    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!isBusy) showCreateDialog = false },
            title = { Text(stringResource(R.string.dialog_create_group_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { if (it.length <= 60) name = it },
                        label = { Text(stringResource(R.string.dialog_group_name_label)) },
                        placeholder = { Text(stringResource(R.string.dialog_group_name_placeholder)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_group_name_input")
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { if (it.length <= 200) desc = it },
                        label = { Text(stringResource(R.string.dialog_group_desc_label)) },
                        placeholder = { Text(stringResource(R.string.dialog_group_desc_placeholder)) },
                        minLines = 2,
                        maxLines = 3,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("create_group_desc_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateGroup(name, desc) {
                            showCreateDialog = false
                        }
                    },
                    enabled = !isBusy && name.trim().isNotEmpty(),
                    modifier = Modifier.testTag("confirm_create_group_button")
                ) {
                    Text(stringResource(R.string.dialog_create_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreateDialog = false },
                    enabled = !isBusy
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Dialog: Join Group by Invite Code
    if (showJoinDialog) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { if (!isBusy) showJoinDialog = false },
            title = { Text(stringResource(R.string.dialog_join_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.dialog_join_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { input ->
                            val clean = input.uppercase().filter { it.isLetterOrDigit() }.take(8)
                            code = clean
                        },
                        label = { Text(stringResource(R.string.dialog_join_code_label)) },
                        placeholder = { Text(stringResource(R.string.dialog_join_code_placeholder)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("join_group_code_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onJoinByCode(code) {
                            showJoinDialog = false
                        }
                    },
                    enabled = !isBusy && code.length == 8,
                    modifier = Modifier.testTag("confirm_join_group_button")
                ) {
                    Text(stringResource(R.string.dialog_join_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showJoinDialog = false },
                    enabled = !isBusy
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Confirm Leave Group
    val leaveTarget = confirmLeaveGroup
    if (leaveTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmLeaveGroup = null },
            title = { Text(stringResource(R.string.team_confirm_leave_title)) },
            text = { Text(stringResource(R.string.team_confirm_leave_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeaveGroup = null
                        onLeaveGroup(leaveTarget)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.team_leave_group),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeaveGroup = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Confirm Delete Group
    val deleteTarget = confirmDeleteGroup
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteGroup = null },
            title = { Text(stringResource(R.string.team_confirm_delete_title)) },
            text = { Text(stringResource(R.string.team_confirm_delete_body, deleteTarget.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteGroup = null
                        onDeleteGroup(deleteTarget)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.team_delete_group),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteGroup = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun WorkspaceRowCard(
    title: String,
    subtitle: String,
    isGroup: Boolean,
    isSelected: Boolean,
    hasUnreadBadge: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val kanbanColors = LocalKanbanColors.current
    Surface(
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else kanbanColors.cardBorder
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = if (isGroup) kanbanColors.startedContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isGroup) Icons.Rounded.Groups else Icons.Rounded.Person,
                        contentDescription = null,
                        tint = if (isGroup) kanbanColors.onStartedContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hasUnreadBadge) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(kanbanColors.pendingAccent)
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(100.dp)
                ) {
                    Text(
                        text = stringResource(R.string.team_active_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(
    title: String,
    count: Int?,
    highlight: Boolean = false
) {
    val kanbanColors = LocalKanbanColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Surface(
                color = if (highlight) kanbanColors.pendingContainer else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (highlight) kanbanColors.onPendingContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }
    }
}
