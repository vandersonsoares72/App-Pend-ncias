package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.ViewKanban
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ViewCarousel
import androidx.compose.material.icons.rounded.ViewColumn
import androidx.compose.material.icons.rounded.ViewKanban
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.signOut
import com.example.data.GroupChatRepository
import com.example.data.GroupRepository
import com.example.data.KanbanGroup
import com.example.data.KanbanTask
import com.example.data.TaskDraft
import com.example.data.TaskRepository
import com.example.data.WorkspaceTarget
import com.example.ui.BoardSnapshot
import com.example.ui.KanbanFeedback
import com.example.ui.KanbanViewModel
import com.example.ui.TaskFilter
import com.example.ui.UiState
import com.example.ui.components.TaskEditorSheet
import com.example.ui.components.TrashBinSheet
import com.example.ui.theme.LocalKanbanColors
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

private enum class MainTab {
    BOARD,
    SCHEDULE,
    CHAT,
    TEAM
}

@Composable
fun MainKanbanScreen(
    currentUserId: String,
    userDisplayName: String?,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: KanbanViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                KanbanViewModel(
                    taskRepository = TaskRepository(db),
                    groupRepository = GroupRepository(db),
                    groupChatRepository = GroupChatRepository(db),
                    currentUserId = currentUserId,
                    currentUserEmail = userEmail
                )
            }
        }
    )

    val selectedWorkspace by viewModel.selectedWorkspace.collectAsStateWithLifecycle()
    val groups by viewModel.groups.collectAsStateWithLifecycle()
    val activeGroup by viewModel.activeGroup.collectAsStateWithLifecycle()
    val unreadChatGroups by viewModel.unreadChatGroups.collectAsStateWithLifecycle()
    val activeChatGroup by viewModel.activeChatGroup.collectAsStateWithLifecycle()
    val chatMessagesState by viewModel.chatMessagesState.collectAsStateWithLifecycle()
    val isSendingMessage by viewModel.isSendingMessage.collectAsStateWithLifecycle()
    val incomingInvites by viewModel.incomingInvites.collectAsStateWithLifecycle()
    val sentInvites by viewModel.sentInvites.collectAsStateWithLifecycle()
    val boardState by viewModel.boardState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val activeFilter by viewModel.activeFilter.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val isGroupActionBusy by viewModel.isGroupActionBusy.collectAsStateWithLifecycle()
    val taskHistoryState by viewModel.taskHistoryState.collectAsStateWithLifecycle()
    val trashedTasks by viewModel.trashedTasks.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by rememberSaveable { mutableStateOf(MainTab.BOARD) }
    var isSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var isBoardOverviewMode by rememberSaveable { mutableStateOf(false) }
    var editorDraft by remember { mutableStateOf<TaskDraft?>(null) }
    var openSheetOnHistory by remember { mutableStateOf(false) }
    var showTrashSheet by rememberSaveable { mutableStateOf(false) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var hasShownEntryUnreadDialog by rememberSaveable { mutableStateOf(false) }
    var showEntryUnreadDialog by rememberSaveable { mutableStateOf(false) }

    // Notify user upon entering the app when any group has unread messages
    LaunchedEffect(unreadChatGroups) {
        if (unreadChatGroups.isNotEmpty() && !hasShownEntryUnreadDialog && activeTab != MainTab.CHAT) {
            hasShownEntryUnreadDialog = true
            showEntryUnreadDialog = true
        }
    }

    // Back handling for secondary tabs or search mode
    BackHandler(enabled = isSearchExpanded || activeTab != MainTab.BOARD) {
        when {
            isSearchExpanded -> {
                isSearchExpanded = false
                viewModel.onSearchQueryChanged("")
            }
            activeTab != MainTab.BOARD -> {
                activeTab = MainTab.BOARD
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.feedback.collect { event ->
            val text = when (event) {
                KanbanFeedback.TaskCreated -> context.getString(R.string.msg_task_created)
                KanbanFeedback.TaskUpdated -> context.getString(R.string.msg_task_updated)
                KanbanFeedback.TaskMovedToTrash -> context.getString(R.string.msg_task_moved_to_trash)
                KanbanFeedback.TaskRestored -> context.getString(R.string.msg_task_restored)
                KanbanFeedback.TaskPermanentlyDeleted -> context.getString(R.string.msg_task_deleted_forever)
                KanbanFeedback.TrashEmptied -> context.getString(R.string.msg_trash_emptied)
                KanbanFeedback.MovedPending -> context.getString(R.string.msg_moved_pending)
                KanbanFeedback.MovedStarted -> context.getString(R.string.msg_moved_started)
                KanbanFeedback.MovedDone -> context.getString(R.string.msg_moved_done)
                KanbanFeedback.GroupCreated -> context.getString(R.string.msg_group_created)
                KanbanFeedback.GroupJoined -> context.getString(R.string.msg_group_joined)
                KanbanFeedback.GroupLeft -> context.getString(R.string.msg_group_left)
                KanbanFeedback.GroupDeleted -> context.getString(R.string.msg_group_deleted)
                KanbanFeedback.MemberRemoved -> context.getString(R.string.msg_member_removed)
                KanbanFeedback.InviteSent -> context.getString(R.string.msg_invite_sent)
                KanbanFeedback.InviteAccepted -> context.getString(R.string.msg_invite_accepted)
                KanbanFeedback.InviteDeclined -> context.getString(R.string.msg_invite_declined)
                KanbanFeedback.InviteCancelled -> context.getString(R.string.msg_invite_cancelled)
                KanbanFeedback.VoiceSent -> context.getString(R.string.msg_voice_sent)
                KanbanFeedback.MessageDeleted -> context.getString(R.string.msg_message_deleted)
                KanbanFeedback.MicPermissionDenied -> context.getString(R.string.msg_mic_permission_denied)
                is KanbanFeedback.PendingChecksBlock -> {
                    if (event.pendingCount == 1) {
                        context.getString(R.string.error_complete_pending_checks_singular)
                    } else {
                        context.getString(R.string.error_complete_pending_checks_plural, event.pendingCount)
                    }
                }
                KanbanFeedback.SaveError -> context.getString(R.string.error_save_task)
                is KanbanFeedback.CustomMessage -> event.message
            }
            snackbarHostState.showSnackbar(text)
        }
    }

    val openTaskSheet: (KanbanTask, Boolean) -> Unit = { task, showHistory ->
        // Observe real-time task audit history and record this user's access
        viewModel.observeHistoryForTask(task.id)
        viewModel.recordTaskAccess(task.id)
        openSheetOnHistory = showHistory
        editorDraft = TaskDraft(
            id = task.id,
            title = task.title,
            description = task.description,
            status = task.statusEnum(),
            priority = task.priorityEnum(),
            category = task.category,
            scheduledAtMillis = task.scheduledAt?.toDate()?.time,
            checklist = task.checklist,
            createdByName = task.createdByName,
            lastAccessedByName = task.lastAccessedByName,
            lastAccessedAt = task.lastAccessedAt
        )
    }

    val closeTaskSheet: () -> Unit = {
        editorDraft = null
        openSheetOnHistory = false
        viewModel.observeHistoryForTask(null)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 800.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (activeTab == MainTab.BOARD || activeTab == MainTab.SCHEDULE) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            openSheetOnHistory = false
                            viewModel.observeHistoryForTask(null)
                            editorDraft = TaskDraft()
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null
                            )
                        },
                        text = {
                            Text(
                                text = stringResource(R.string.fab_new_task),
                                style = MaterialTheme.typography.titleSmall
                            )
                        },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.testTag("new_task_fab")
                    )
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        NavigationBarItem(
                            selected = activeTab == MainTab.BOARD,
                            onClick = { activeTab = MainTab.BOARD },
                            icon = {
                                Icon(
                                    imageVector = if (activeTab == MainTab.BOARD) {
                                        Icons.Rounded.ViewKanban
                                    } else {
                                        Icons.Outlined.ViewKanban
                                    },
                                    contentDescription = stringResource(R.string.nav_board)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_board)) },
                            modifier = Modifier.testTag("nav_tab_board")
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.SCHEDULE,
                            onClick = { activeTab = MainTab.SCHEDULE },
                            icon = {
                                Icon(
                                    imageVector = if (activeTab == MainTab.SCHEDULE) {
                                        Icons.Rounded.CalendarMonth
                                    } else {
                                        Icons.Outlined.CalendarMonth
                                    },
                                    contentDescription = stringResource(R.string.nav_schedule)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_schedule)) },
                            modifier = Modifier.testTag("nav_tab_schedule")
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.CHAT,
                            onClick = { activeTab = MainTab.CHAT },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (unreadChatGroups.isNotEmpty()) {
                                            Badge { Text(unreadChatGroups.size.toString()) }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (activeTab == MainTab.CHAT) {
                                            Icons.Rounded.Forum
                                        } else {
                                            Icons.Outlined.Forum
                                        },
                                        contentDescription = stringResource(R.string.nav_chat)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_chat)) },
                            modifier = Modifier.testTag("nav_tab_chat")
                        )
                        NavigationBarItem(
                            selected = activeTab == MainTab.TEAM,
                            onClick = { activeTab = MainTab.TEAM },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (incomingInvites.isNotEmpty()) {
                                            Badge { Text(incomingInvites.size.toString()) }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (activeTab == MainTab.TEAM) {
                                            Icons.Rounded.Groups
                                        } else {
                                            Icons.Outlined.Groups
                                        },
                                        contentDescription = stringResource(R.string.nav_team)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_team)) },
                            modifier = Modifier.testTag("nav_tab_team")
                        )
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.height(12.dp))
                        NavigationRailItem(
                            selected = activeTab == MainTab.BOARD,
                            onClick = { activeTab = MainTab.BOARD },
                            icon = {
                                Icon(
                                    imageVector = if (activeTab == MainTab.BOARD) {
                                        Icons.Rounded.ViewKanban
                                    } else {
                                        Icons.Outlined.ViewKanban
                                    },
                                    contentDescription = stringResource(R.string.nav_board)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_board)) },
                            modifier = Modifier.testTag("nav_rail_board")
                        )
                        NavigationRailItem(
                            selected = activeTab == MainTab.SCHEDULE,
                            onClick = { activeTab = MainTab.SCHEDULE },
                            icon = {
                                Icon(
                                    imageVector = if (activeTab == MainTab.SCHEDULE) {
                                        Icons.Rounded.CalendarMonth
                                    } else {
                                        Icons.Outlined.CalendarMonth
                                    },
                                    contentDescription = stringResource(R.string.nav_schedule)
                                )
                            },
                            label = { Text(stringResource(R.string.nav_schedule)) },
                            modifier = Modifier.testTag("nav_rail_schedule")
                        )
                        NavigationRailItem(
                            selected = activeTab == MainTab.CHAT,
                            onClick = { activeTab = MainTab.CHAT },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (unreadChatGroups.isNotEmpty()) {
                                            Badge { Text(unreadChatGroups.size.toString()) }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (activeTab == MainTab.CHAT) {
                                            Icons.Rounded.Forum
                                        } else {
                                            Icons.Outlined.Forum
                                        },
                                        contentDescription = stringResource(R.string.nav_chat)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_chat)) },
                            modifier = Modifier.testTag("nav_rail_chat")
                        )
                        NavigationRailItem(
                            selected = activeTab == MainTab.TEAM,
                            onClick = { activeTab = MainTab.TEAM },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (incomingInvites.isNotEmpty()) {
                                            Badge { Text(incomingInvites.size.toString()) }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (activeTab == MainTab.TEAM) {
                                            Icons.Rounded.Groups
                                        } else {
                                            Icons.Outlined.Groups
                                        },
                                        contentDescription = stringResource(R.string.nav_team)
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.nav_team)) },
                            modifier = Modifier.testTag("nav_rail_team")
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    val currentSnapshot = (boardState as? UiState.Success)?.data
                    StudioHeader(
                        snapshot = currentSnapshot,
                        activeTab = activeTab,
                        activeGroup = activeGroup,
                        pendingInviteCount = incomingInvites.size,
                        trashedCount = trashedTasks.size,
                        showOverviewToggle = !useNavRail && activeTab == MainTab.BOARD,
                        isBoardOverviewMode = isBoardOverviewMode,
                        isSearchExpanded = isSearchExpanded,
                        searchQuery = searchQuery,
                        activeFilter = activeFilter,
                        onOpenTeamHub = { activeTab = MainTab.TEAM },
                        onOpenTrash = { showTrashSheet = true },
                        onToggleOverview = { isBoardOverviewMode = !isBoardOverviewMode },
                        onToggleSearch = {
                            isSearchExpanded = !isSearchExpanded
                            if (!isSearchExpanded) viewModel.onSearchQueryChanged("")
                        },
                        onSearchQueryChange = viewModel::onSearchQueryChanged,
                        onFilterSelected = viewModel::onFilterSelected,
                        onAccountClick = { showAccountDialog = true }
                    )

                    // Persistent Unread Messages Banner when outside the Chat tab
                    if (unreadChatGroups.isNotEmpty() && activeTab != MainTab.CHAT) {
                        UnreadMessagesBanner(
                            unreadGroups = unreadChatGroups,
                            onOpenUnreadChat = { group ->
                                viewModel.selectChatGroup(group.id)
                                activeTab = MainTab.CHAT
                            }
                        )
                    }

                    if (activeTab == MainTab.CHAT) {
                        GroupChatContent(
                            currentUserId = currentUserId,
                            groups = groups,
                            activeChatGroup = activeChatGroup,
                            messagesState = chatMessagesState,
                            isSending = isSendingMessage,
                            onSelectChatGroup = viewModel::selectChatGroup,
                            onMarkChatRead = viewModel::markChatRead,
                            onSendText = viewModel::sendTextMessage,
                            onSendVoice = viewModel::sendVoiceMessage,
                            onDeleteMessage = viewModel::deleteChatMessage,
                            onMicPermissionDenied = viewModel::emitMicPermissionDenied,
                            onErrorFeedback = viewModel::emitCustomFeedback,
                            onGoToTeam = { activeTab = MainTab.TEAM },
                            modifier = Modifier.weight(1f)
                        )
                    } else if (activeTab == MainTab.TEAM) {
                        TeamHubContent(
                            currentUserId = currentUserId,
                            selectedWorkspace = selectedWorkspace,
                            groups = groups,
                            activeGroup = activeGroup,
                            incomingInvites = incomingInvites,
                            sentInvites = sentInvites,
                            isBusy = isGroupActionBusy,
                            onSelectWorkspace = { target, jumpToBoard ->
                                viewModel.selectWorkspace(target)
                                if (jumpToBoard) {
                                    activeTab = MainTab.BOARD
                                }
                            },
                            onCreateGroup = { name, desc, onDone ->
                                viewModel.createGroup(name, desc) {
                                    onDone()
                                }
                            },
                            onJoinByCode = { code, onDone ->
                                viewModel.joinGroupByCode(code) {
                                    onDone()
                                    activeTab = MainTab.BOARD
                                }
                            },
                            onSendEmailInvite = viewModel::sendEmailInvite,
                            onAcceptInvite = { invite ->
                                viewModel.acceptInvite(invite)
                            },
                            onDeclineInvite = viewModel::declineInvite,
                            onCancelSentInvite = viewModel::cancelSentInvite,
                            onLeaveGroup = viewModel::leaveGroup,
                            onRemoveMember = viewModel::removeMember,
                            onDeleteGroup = viewModel::deleteGroup,
                            onOpenGroupChat = { groupId ->
                                viewModel.selectChatGroup(groupId)
                                activeTab = MainTab.CHAT
                            },
                            onCodeCopied = {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.team_code_copied)
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        when (val state = boardState) {
                            is UiState.Loading -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator()
                                }
                            }

                            is UiState.Error -> {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer,
                                        shape = RoundedCornerShape(20.dp)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ErrorOutline,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                                modifier = Modifier.size(28.dp)
                                            )
                                            Text(
                                                text = stringResource(R.string.error_load_tasks),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                            Text(
                                                text = state.message,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onErrorContainer
                                            )
                                        }
                                    }
                                }
                            }

                            is UiState.Success -> {
                                when (activeTab) {
                                    MainTab.BOARD -> {
                                        KanbanBoardContent(
                                            snapshot = state.data,
                                            isBoardOverviewMode = isBoardOverviewMode,
                                            onTaskClick = { openTaskSheet(it, false) },
                                            onHistoryClick = { openTaskSheet(it, true) },
                                            onMoveTask = viewModel::moveTask,
                                            onQuickAddForStatus = { status ->
                                                openSheetOnHistory = false
                                                viewModel.observeHistoryForTask(null)
                                                editorDraft = TaskDraft(status = status)
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    MainTab.SCHEDULE -> {
                                        ScheduleContent(
                                            tasks = state.data.filteredTasks,
                                            onTaskClick = { openTaskSheet(it, false) },
                                            onHistoryClick = { openTaskSheet(it, true) },
                                            onMoveTask = viewModel::moveTask,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    MainTab.CHAT,
                                    MainTab.TEAM -> Unit
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val activeDraft = editorDraft
    if (activeDraft != null) {
        TaskEditorSheet(
            initialDraft = activeDraft,
            isSaving = isSaving,
            onDismiss = { if (!isSaving) closeTaskSheet() },
            onSave = { updatedDraft ->
                viewModel.saveTask(updatedDraft) {
                    closeTaskSheet()
                }
            },
            onDelete = if (!activeDraft.id.isNullOrBlank()) {
                { id ->
                    viewModel.moveTaskToTrash(id) {
                        closeTaskSheet()
                    }
                }
            } else null,
            onChecklistLiveUpdate = viewModel::updateTaskChecklist,
            historyState = taskHistoryState,
            initialShowHistory = openSheetOnHistory
        )
    }

    if (showTrashSheet) {
        TrashBinSheet(
            trashedTasks = trashedTasks,
            onDismiss = { showTrashSheet = false },
            onRestoreTask = viewModel::restoreTask,
            onPermanentDeleteTask = viewModel::permanentlyDeleteTask,
            onEmptyTrash = viewModel::emptyTrash
        )
    }

    // Entry Alert Dialog when the user opens the app with unread group messages
    if (showEntryUnreadDialog && unreadChatGroups.isNotEmpty()) {
        val primaryUnread = unreadChatGroups.first()
        AlertDialog(
            onDismissRequest = { showEntryUnreadDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.MarkChatUnread,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text(
                    text = if (unreadChatGroups.size == 1) {
                        stringResource(R.string.unread_alert_title_singular)
                    } else {
                        stringResource(R.string.unread_alert_title_plural, unreadChatGroups.size)
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    unreadChatGroups.take(3).forEach { group ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = group.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val preview = group.lastMessagePreview.ifBlank {
                                    stringResource(R.string.chat_voice_message_label)
                                }
                                Text(
                                    text = "${group.lastMessageSenderName.ifBlank { "Membro" }}: $preview",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEntryUnreadDialog = false
                        viewModel.selectChatGroup(primaryUnread.id)
                        activeTab = MainTab.CHAT
                    },
                    modifier = Modifier.testTag("unread_alert_open_chat_button")
                ) {
                    Text(stringResource(R.string.unread_alert_open_chat))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showEntryUnreadDialog = false },
                    modifier = Modifier.testTag("unread_alert_later_button")
                ) {
                    Text(stringResource(R.string.unread_alert_later))
                }
            }
        )
    }

    if (showAccountDialog) {
        AlertDialog(
            onDismissRequest = { showAccountDialog = false },
            title = { Text(stringResource(R.string.account_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.account_signed_in_as),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!userDisplayName.isNullOrBlank()) {
                        Text(
                            text = userDisplayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!userEmail.isNullOrBlank()) {
                        Text(
                            text = userEmail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showAccountDialog = false
                        signOut(credentialManager = credentialManager, scope = scope)
                    },
                    modifier = Modifier.testTag("sign_out_confirm_button")
                ) {
                    Text(
                        text = stringResource(R.string.account_sign_out),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showAccountDialog = false }) {
                    Text(stringResource(R.string.account_close))
                }
            }
        )
    }
}

@Composable
private fun UnreadMessagesBanner(
    unreadGroups: List<KanbanGroup>,
    onOpenUnreadChat: (KanbanGroup) -> Unit
) {
    val firstGroup = unreadGroups.firstOrNull() ?: return
    val kanbanColors = LocalKanbanColors.current
    val headline = if (unreadGroups.size == 1) {
        stringResource(R.string.unread_banner_singular, firstGroup.name)
    } else {
        stringResource(R.string.unread_banner_plural, unreadGroups.size)
    }
    val subline = "${firstGroup.lastMessageSenderName.ifBlank { "Membro" }}: ${
        firstGroup.lastMessagePreview.ifBlank { stringResource(R.string.chat_voice_message_label) }
    }"

    Surface(
        onClick = { onOpenUnreadChat(firstGroup) },
        color = kanbanColors.startedContainer,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, kanbanColors.startedAccent.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("unread_messages_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.MarkChatUnread,
                contentDescription = null,
                tint = kanbanColors.onStartedContainer,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = kanbanColors.onStartedContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subline,
                    style = MaterialTheme.typography.bodySmall,
                    color = kanbanColors.onStartedContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(100.dp)
            ) {
                Text(
                    text = stringResource(R.string.unread_banner_action),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun StudioHeader(
    snapshot: BoardSnapshot?,
    activeTab: MainTab,
    activeGroup: KanbanGroup?,
    pendingInviteCount: Int,
    trashedCount: Int,
    showOverviewToggle: Boolean,
    isBoardOverviewMode: Boolean,
    isSearchExpanded: Boolean,
    searchQuery: String,
    activeFilter: TaskFilter,
    onOpenTeamHub: () -> Unit,
    onOpenTrash: () -> Unit,
    onToggleOverview: () -> Unit,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onFilterSelected: (TaskFilter) -> Unit,
    onAccountClick: () -> Unit
) {
    val kanbanColors = LocalKanbanColors.current
    val isTaskTab = activeTab == MainTab.BOARD || activeTab == MainTab.SCHEDULE

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 4.dp)
    ) {
        // Top Bar Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when (activeTab) {
                        MainTab.BOARD -> activeGroup?.name ?: stringResource(R.string.app_name)
                        MainTab.SCHEDULE -> stringResource(R.string.nav_schedule)
                        MainTab.CHAT -> stringResource(R.string.chat_title)
                        MainTab.TEAM -> stringResource(R.string.team_title)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isTaskTab) {
                    Spacer(Modifier.height(4.dp))
                    // Interactive Workspace Switcher Pill
                    Surface(
                        onClick = onOpenTeamHub,
                        shape = RoundedCornerShape(100.dp),
                        color = if (activeGroup != null) {
                            kanbanColors.startedContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = BorderStroke(1.dp, kanbanColors.cardBorder),
                        modifier = Modifier.testTag("workspace_switcher_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (activeGroup != null) Icons.Rounded.Groups else Icons.Rounded.Person,
                                contentDescription = stringResource(R.string.workspace_switch_desc),
                                tint = if (activeGroup != null) {
                                    kanbanColors.onStartedContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            val pillLabel = if (activeGroup != null) {
                                val count = activeGroup.memberUids.size
                                val membersStr = if (count == 1) {
                                    stringResource(R.string.workspace_member_singular)
                                } else {
                                    stringResource(R.string.workspace_members_count, count)
                                }
                                "${activeGroup.name} • $membersStr"
                            } else {
                                stringResource(R.string.workspace_personal)
                            }
                            Text(
                                text = pillLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (activeGroup != null) {
                                    kanbanColors.onStartedContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (pendingInviteCount > 0) {
                                Surface(
                                    color = kanbanColors.pendingAccent,
                                    shape = CircleShape,
                                    modifier = Modifier.size(7.dp)
                                ) {}
                            }
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = if (activeGroup != null) {
                                    kanbanColors.onStartedContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            if (showOverviewToggle) {
                IconButton(
                    onClick = onToggleOverview,
                    modifier = Modifier.testTag("toggle_board_layout_button")
                ) {
                    Icon(
                        imageVector = if (isBoardOverviewMode) {
                            Icons.Rounded.ViewCarousel
                        } else {
                            Icons.Rounded.ViewColumn
                        },
                        contentDescription = stringResource(R.string.header_layout_compact_desc),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (isTaskTab) {
                IconButton(
                    onClick = onOpenTrash,
                    modifier = Modifier.testTag("open_trash_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (trashedCount > 0) {
                                Badge { Text(trashedCount.toString()) }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.trash_open_desc),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                IconButton(
                    onClick = onToggleSearch,
                    modifier = Modifier.testTag("toggle_search_button")
                ) {
                    Icon(
                        imageVector = if (isSearchExpanded) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = stringResource(
                            if (isSearchExpanded) R.string.header_close_search_desc else R.string.header_search_desc
                        ),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Surface(
                onClick = onAccountClick,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(1.dp, kanbanColors.cardBorder),
                modifier = Modifier
                    .size(40.dp)
                    .testTag("account_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.AccountCircle,
                        contentDescription = stringResource(R.string.header_account_desc),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        if (isTaskTab) {
            // Progress Bar when tasks exist
            if (snapshot != null && snapshot.totalCount > 0) {
                val progress = snapshot.completedCount.toFloat() / snapshot.totalCount.toFloat()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = kanbanColors.doneAccent,
                        trackColor = kanbanColors.columnSurface,
                        modifier = Modifier
                            .weight(1f)
                            .height(5.dp)
                            .clip(RoundedCornerShape(100.dp))
                    )
                    Text(
                        text = stringResource(
                            R.string.header_progress_label,
                            snapshot.completedCount,
                            snapshot.totalCount
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Spacer(Modifier.height(6.dp))
            }

            // Collapsible Search Input
            AnimatedVisibility(visible = isSearchExpanded) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text(stringResource(R.string.header_search_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.header_close_search_desc)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("search_tasks_input")
                )
            }

            // Priority & Due Filter Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val filters = listOf(
                    TaskFilter.ALL to stringResource(R.string.priority_all),
                    TaskFilter.TODAY_OR_OVERDUE to stringResource(R.string.filter_overdue_today),
                    TaskFilter.HIGH to stringResource(R.string.priority_high),
                    TaskFilter.MEDIUM to stringResource(R.string.priority_medium),
                    TaskFilter.LOW to stringResource(R.string.priority_low)
                )
                filters.forEach { (filter, label) ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { onFilterSelected(filter) },
                        label = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (activeFilter == filter) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        modifier = Modifier.testTag("filter_chip_${filter.name.lowercase()}")
                    )
                }
            }
        }
    }
}
