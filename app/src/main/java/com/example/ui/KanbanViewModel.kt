package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.GroupChatRepository
import com.example.data.GroupInvite
import com.example.data.GroupMessage
import com.example.data.GroupRepository
import com.example.data.KanbanGroup
import com.example.data.KanbanTask
import com.example.data.TaskCheckItem
import com.example.data.TaskDraft
import com.example.data.TaskHistoryEntry
import com.example.data.TaskPriority
import com.example.data.TaskRepository
import com.example.data.TaskStatus
import com.example.data.WorkspaceTarget
import com.example.ui.util.ScheduleBucket
import com.example.ui.util.classifyScheduleBucket
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class TaskFilter {
    ALL,
    HIGH,
    MEDIUM,
    LOW,
    TODAY_OR_OVERDUE
}

sealed interface KanbanFeedback {
    data object TaskCreated : KanbanFeedback
    data object TaskUpdated : KanbanFeedback
    data object TaskMovedToTrash : KanbanFeedback
    data object TaskRestored : KanbanFeedback
    data object TaskPermanentlyDeleted : KanbanFeedback
    data object TrashEmptied : KanbanFeedback
    data object MovedPending : KanbanFeedback
    data object MovedStarted : KanbanFeedback
    data object MovedDone : KanbanFeedback
    data object GroupCreated : KanbanFeedback
    data object GroupJoined : KanbanFeedback
    data object GroupLeft : KanbanFeedback
    data object GroupDeleted : KanbanFeedback
    data object MemberRemoved : KanbanFeedback
    data object InviteSent : KanbanFeedback
    data object InviteAccepted : KanbanFeedback
    data object InviteDeclined : KanbanFeedback
    data object InviteCancelled : KanbanFeedback
    data object VoiceSent : KanbanFeedback
    data object MessageDeleted : KanbanFeedback
    data object MicPermissionDenied : KanbanFeedback
    data class PendingChecksBlock(val pendingCount: Int) : KanbanFeedback
    data object SaveError : KanbanFeedback
    data class CustomMessage(val message: String) : KanbanFeedback
}

data class BoardSnapshot(
    val allTasks: List<KanbanTask>,
    val filteredTasks: List<KanbanTask>,
    val pendingTasks: List<KanbanTask>,
    val startedTasks: List<KanbanTask>,
    val doneTasks: List<KanbanTask>,
    val overdueCount: Int,
    val totalCount: Int,
    val completedCount: Int
)

@OptIn(ExperimentalCoroutinesApi::class)
class KanbanViewModel(
    private val taskRepository: TaskRepository,
    private val groupRepository: GroupRepository,
    private val groupChatRepository: GroupChatRepository,
    private val currentUserId: String,
    private val currentUserEmail: String?
) : ViewModel() {

    private val _selectedWorkspace = MutableStateFlow<WorkspaceTarget>(WorkspaceTarget.Personal)
    val selectedWorkspace: StateFlow<WorkspaceTarget> = _selectedWorkspace.asStateFlow()

    private val _selectedChatGroupId = MutableStateFlow<String?>(null)

    private val _observedHistoryTaskId = MutableStateFlow<String?>(null)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeFilter = MutableStateFlow(TaskFilter.ALL)
    val activeFilter: StateFlow<TaskFilter> = _activeFilter.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _isGroupActionBusy = MutableStateFlow(false)
    val isGroupActionBusy: StateFlow<Boolean> = _isGroupActionBusy.asStateFlow()

    private val _isSendingMessage = MutableStateFlow(false)
    val isSendingMessage: StateFlow<Boolean> = _isSendingMessage.asStateFlow()

    private val _feedback = MutableSharedFlow<KanbanFeedback>(extraBufferCapacity = 8)
    val feedback: SharedFlow<KanbanFeedback> = _feedback.asSharedFlow()

    val groups: StateFlow<List<KanbanGroup>> = groupRepository.observeUserGroups(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing user groups", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val incomingInvites: StateFlow<List<GroupInvite>> =
        groupRepository.observeIncomingInvites(currentUserEmail)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing incoming invites", firestoreError ?: error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList()
            )

    val activeGroup: StateFlow<KanbanGroup?> = combine(
        _selectedWorkspace,
        groups
    ) { target, groupList ->
        when (target) {
            is WorkspaceTarget.Personal -> null
            is WorkspaceTarget.Group -> groupList.firstOrNull { it.id == target.groupId }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null
    )

    val unreadChatGroups: StateFlow<List<KanbanGroup>> = groups
        .map { list ->
            list.filter { it.hasUnreadMessagesFor(currentUserId) }
                .sortedByDescending { it.lastMessageAt?.seconds ?: 0L }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val activeChatGroup: StateFlow<KanbanGroup?> = combine(
        _selectedChatGroupId,
        activeGroup,
        groups
    ) { explicitId, workspaceGroup, groupList ->
        groupList.firstOrNull { it.id == explicitId }
            ?: workspaceGroup
            ?: groupList.firstOrNull { it.hasUnreadMessagesFor(currentUserId) }
            ?: groupList.firstOrNull()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = null
    )

    val chatMessagesState: StateFlow<UiState<List<GroupMessage>>> = activeChatGroup
        .map { it?.id }
        .distinctUntilChanged()
        .flatMapLatest { groupId ->
            if (groupId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                groupChatRepository.observeMessages(groupId, currentUserId)
                    .map<List<GroupMessage>, UiState<List<GroupMessage>>> { messages ->
                        UiState.Success(messages)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing group chat messages", rootError)
                        emit(UiState.Error(rootError.message ?: "Erro ao carregar mensagens"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val sentInvites: StateFlow<List<GroupInvite>> = _selectedWorkspace
        .flatMapLatest { target ->
            when (target) {
                is WorkspaceTarget.Personal -> flowOf(emptyList())
                is WorkspaceTarget.Group -> groupRepository.observeSentInvitesForGroup(
                    userId = currentUserId,
                    groupId = target.groupId
                )
            }
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing sent invites", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    private val rawTasksState: StateFlow<UiState<List<KanbanTask>>> =
        _selectedWorkspace
            .flatMapLatest { workspace ->
                taskRepository.observeTasks(workspace, currentUserId)
                    .map<List<KanbanTask>, UiState<List<KanbanTask>>> { tasks ->
                        UiState.Success(tasks)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing Kanban tasks", rootError)
                        emit(UiState.Error(rootError.message ?: "Erro ao carregar tarefas"))
                    }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val taskHistoryState: StateFlow<UiState<List<TaskHistoryEntry>>> = combine(
        _selectedWorkspace,
        _observedHistoryTaskId
    ) { workspace, taskId -> workspace to taskId }
        .flatMapLatest { (workspace, taskId) ->
            if (taskId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                taskRepository.observeTaskHistory(workspace, currentUserId, taskId)
                    .map<List<TaskHistoryEntry>, UiState<List<TaskHistoryEntry>>> { entries ->
                        UiState.Success(entries)
                    }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing task history", rootError)
                        emit(UiState.Error(rootError.message ?: "Erro ao carregar histórico"))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val trashedTasks: StateFlow<List<KanbanTask>> = rawTasksState
        .map { state ->
            when (state) {
                is UiState.Success -> state.data
                    .filter { it.deleted }
                    .sortedByDescending { (it.deletedAt ?: it.updatedAt ?: Timestamp(0, 0)).seconds }
                else -> emptyList()
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val boardState: StateFlow<UiState<BoardSnapshot>> = combine(
        rawTasksState,
        _searchQuery,
        _activeFilter
    ) { state, query, filter ->
        when (state) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> UiState.Error(state.message)
            is UiState.Success -> {
                val now = System.currentTimeMillis()
                val all = state.data.filter { !it.deleted }
                val trimmedQuery = query.trim().lowercase()

                val filtered = all.filter { task ->
                    val matchesSearch = trimmedQuery.isEmpty() ||
                        task.title.lowercase().contains(trimmedQuery) ||
                        task.description.lowercase().contains(trimmedQuery) ||
                        task.category.lowercase().contains(trimmedQuery) ||
                        task.lastAccessedByName.lowercase().contains(trimmedQuery) ||
                        task.checklist.any { it.title.lowercase().contains(trimmedQuery) }

                    val matchesFilter = when (filter) {
                        TaskFilter.ALL -> true
                        TaskFilter.HIGH -> task.priorityEnum() == TaskPriority.ALTA
                        TaskFilter.MEDIUM -> task.priorityEnum() == TaskPriority.MEDIA
                        TaskFilter.LOW -> task.priorityEnum() == TaskPriority.BAIXA
                        TaskFilter.TODAY_OR_OVERDUE -> {
                            val bucket = classifyScheduleBucket(task, now)
                            bucket == ScheduleBucket.OVERDUE || bucket == ScheduleBucket.TODAY
                        }
                    }

                    matchesSearch && matchesFilter
                }

                val comparator = compareBy<KanbanTask>(
                    { it.priorityEnum().sortWeight },
                    { it.scheduledAt?.toDate()?.time ?: Long.MAX_VALUE },
                    { -(it.updatedAt ?: it.createdAt ?: Timestamp(0, 0)).seconds }
                )

                val pending = filtered
                    .filter { it.statusEnum() == TaskStatus.PENDENTE }
                    .sortedWith(comparator)
                val started = filtered
                    .filter { it.statusEnum() == TaskStatus.INICIADO }
                    .sortedWith(comparator)
                val done = filtered
                    .filter { it.statusEnum() == TaskStatus.CONCLUIDO }
                    .sortedByDescending { (it.updatedAt ?: it.createdAt ?: Timestamp(0, 0)).seconds }

                val overdueCount = all.count {
                    classifyScheduleBucket(it, now) == ScheduleBucket.OVERDUE
                }

                UiState.Success(
                    BoardSnapshot(
                        allTasks = all,
                        filteredTasks = filtered,
                        pendingTasks = pending,
                        startedTasks = started,
                        doneTasks = done,
                        overdueCount = overdueCount,
                        totalCount = all.size,
                        completedCount = all.count { it.statusEnum() == TaskStatus.CONCLUIDO }
                    )
                )
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = UiState.Loading
    )

    fun selectWorkspace(target: WorkspaceTarget) {
        _observedHistoryTaskId.value = null
        _selectedWorkspace.value = target
    }

    fun observeHistoryForTask(taskId: String?) {
        _observedHistoryTaskId.value = taskId
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun onFilterSelected(filter: TaskFilter) {
        _activeFilter.value = filter
    }

    fun recordTaskAccess(taskId: String) {
        if (taskId.isBlank()) return
        val workspace = _selectedWorkspace.value
        viewModelScope.launch {
            taskRepository.recordTaskAccess(workspace, currentUserId, taskId)
        }
    }

    fun saveTask(draft: TaskDraft, onSuccess: () -> Unit = {}) {
        if (_isSaving.value) return
        val pendingChecks = draft.checklist.count { !it.done }
        if (draft.status == TaskStatus.CONCLUIDO && pendingChecks > 0) {
            _feedback.tryEmit(KanbanFeedback.PendingChecksBlock(pendingChecks))
            return
        }
        val workspace = _selectedWorkspace.value
        val previousTask = if (!draft.id.isNullOrBlank()) {
            (rawTasksState.value as? UiState.Success)?.data?.firstOrNull { it.id == draft.id }
        } else null
        viewModelScope.launch {
            _isSaving.value = true
            val result = if (draft.id.isNullOrBlank()) {
                taskRepository.createTask(workspace, currentUserId, draft)
            } else {
                taskRepository.updateTask(workspace, currentUserId, draft.id, draft, previousTask)
            }
            _isSaving.value = false
            if (result.isSuccess) {
                _feedback.tryEmit(
                    if (draft.id.isNullOrBlank()) KanbanFeedback.TaskCreated
                    else KanbanFeedback.TaskUpdated
                )
                onSuccess()
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun moveTask(taskId: String, newStatus: TaskStatus) {
        val workspace = _selectedWorkspace.value
        val existingTask = (rawTasksState.value as? UiState.Success)
            ?.data
            ?.firstOrNull { it.id == taskId }
        if (newStatus == TaskStatus.CONCLUIDO && existingTask != null && existingTask.checklistPending() > 0) {
            _feedback.tryEmit(KanbanFeedback.PendingChecksBlock(existingTask.checklistPending()))
            return
        }
        val previousStatus = existingTask?.statusEnum()
        viewModelScope.launch {
            val result = taskRepository.moveTaskStatus(
                workspace = workspace,
                userId = currentUserId,
                taskId = taskId,
                previousStatus = previousStatus,
                newStatus = newStatus
            )
            if (result.isSuccess) {
                val event = when (newStatus) {
                    TaskStatus.PENDENTE -> KanbanFeedback.MovedPending
                    TaskStatus.INICIADO -> KanbanFeedback.MovedStarted
                    TaskStatus.CONCLUIDO -> KanbanFeedback.MovedDone
                }
                _feedback.tryEmit(event)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun updateTaskChecklist(
        taskId: String,
        updatedChecklist: List<TaskCheckItem>,
        historyDetail: String
    ) {
        if (taskId.isBlank()) return
        val workspace = _selectedWorkspace.value
        viewModelScope.launch {
            val result = taskRepository.updateChecklist(
                workspace = workspace,
                userId = currentUserId,
                taskId = taskId,
                checklist = updatedChecklist,
                historyDetail = historyDetail
            )
            if (result.isFailure) {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun moveTaskToTrash(taskId: String, onSuccess: () -> Unit = {}) {
        val workspace = _selectedWorkspace.value
        viewModelScope.launch {
            _isSaving.value = true
            val result = taskRepository.moveTaskToTrash(workspace, currentUserId, taskId)
            _isSaving.value = false
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.TaskMovedToTrash)
                onSuccess()
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun restoreTask(taskId: String) {
        val workspace = _selectedWorkspace.value
        viewModelScope.launch {
            val result = taskRepository.restoreTaskFromTrash(workspace, currentUserId, taskId)
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.TaskRestored)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun permanentlyDeleteTask(taskId: String) {
        val workspace = _selectedWorkspace.value
        viewModelScope.launch {
            val result = taskRepository.permanentlyDeleteTask(workspace, currentUserId, taskId)
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.TaskPermanentlyDeleted)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun emptyTrash() {
        val workspace = _selectedWorkspace.value
        val ids = trashedTasks.value.map { it.id }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val result = taskRepository.emptyTrash(workspace, currentUserId, ids)
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.TrashEmptied)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun createGroup(name: String, description: String, onSuccess: () -> Unit = {}) {
        if (_isGroupActionBusy.value) return
        viewModelScope.launch {
            _isGroupActionBusy.value = true
            val result = groupRepository.createGroup(currentUserId, name, description)
            _isGroupActionBusy.value = false
            result.onSuccess { newGroupId ->
                _selectedWorkspace.value = WorkspaceTarget.Group(newGroupId)
                _feedback.tryEmit(KanbanFeedback.GroupCreated)
                onSuccess()
            }.onFailure { err ->
                _feedback.tryEmit(
                    KanbanFeedback.CustomMessage(err.message ?: "Não foi possível criar o grupo.")
                )
            }
        }
    }

    fun joinGroupByCode(code: String, onSuccess: () -> Unit = {}) {
        if (_isGroupActionBusy.value) return
        viewModelScope.launch {
            _isGroupActionBusy.value = true
            val result = groupRepository.joinGroupByCode(currentUserId, code)
            _isGroupActionBusy.value = false
            result.onSuccess { joinedGroupId ->
                _selectedWorkspace.value = WorkspaceTarget.Group(joinedGroupId)
                _feedback.tryEmit(KanbanFeedback.GroupJoined)
                onSuccess()
            }.onFailure { err ->
                _feedback.tryEmit(
                    KanbanFeedback.CustomMessage(err.message ?: "Código de convite inválido.")
                )
            }
        }
    }

    fun sendEmailInvite(group: KanbanGroup, email: String, onSuccess: () -> Unit = {}) {
        if (_isGroupActionBusy.value) return
        viewModelScope.launch {
            _isGroupActionBusy.value = true
            val result = groupRepository.sendEmailInvite(currentUserId, group, email)
            _isGroupActionBusy.value = false
            result.onSuccess {
                _feedback.tryEmit(KanbanFeedback.InviteSent)
                onSuccess()
            }.onFailure { err ->
                _feedback.tryEmit(
                    KanbanFeedback.CustomMessage(err.message ?: "Não foi possível enviar o convite.")
                )
            }
        }
    }

    fun acceptInvite(invite: GroupInvite) {
        if (_isGroupActionBusy.value) return
        viewModelScope.launch {
            _isGroupActionBusy.value = true
            val result = groupRepository.acceptInvite(currentUserId, invite)
            _isGroupActionBusy.value = false
            result.onSuccess { joinedGroupId ->
                _selectedWorkspace.value = WorkspaceTarget.Group(joinedGroupId)
                _feedback.tryEmit(KanbanFeedback.InviteAccepted)
            }.onFailure { err ->
                _feedback.tryEmit(
                    KanbanFeedback.CustomMessage(err.message ?: "Não foi possível aceitar o convite.")
                )
            }
        }
    }

    fun declineInvite(inviteId: String) {
        viewModelScope.launch {
            val result = groupRepository.declineInvite(inviteId)
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.InviteDeclined)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun cancelSentInvite(inviteId: String) {
        viewModelScope.launch {
            val result = groupRepository.cancelSentInvite(inviteId)
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.InviteCancelled)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun leaveGroup(group: KanbanGroup) {
        if (_isGroupActionBusy.value) return
        viewModelScope.launch {
            _isGroupActionBusy.value = true
            val result = groupRepository.leaveGroup(currentUserId, group)
            _isGroupActionBusy.value = false
            if (result.isSuccess) {
                if ((_selectedWorkspace.value as? WorkspaceTarget.Group)?.groupId == group.id) {
                    _selectedWorkspace.value = WorkspaceTarget.Personal
                }
                if (_selectedChatGroupId.value == group.id) {
                    _selectedChatGroupId.value = null
                }
                _feedback.tryEmit(KanbanFeedback.GroupLeft)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun removeMember(group: KanbanGroup, targetUid: String) {
        viewModelScope.launch {
            val result = groupRepository.removeMember(currentUserId, group, targetUid)
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.MemberRemoved)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun deleteGroup(group: KanbanGroup) {
        if (_isGroupActionBusy.value) return
        viewModelScope.launch {
            _isGroupActionBusy.value = true
            val result = groupRepository.deleteGroup(currentUserId, group)
            _isGroupActionBusy.value = false
            if (result.isSuccess) {
                if ((_selectedWorkspace.value as? WorkspaceTarget.Group)?.groupId == group.id) {
                    _selectedWorkspace.value = WorkspaceTarget.Personal
                }
                if (_selectedChatGroupId.value == group.id) {
                    _selectedChatGroupId.value = null
                }
                _feedback.tryEmit(KanbanFeedback.GroupDeleted)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun selectChatGroup(groupId: String) {
        if (groupId.isNotBlank()) {
            _selectedChatGroupId.value = groupId
        }
    }

    fun markChatRead(groupId: String) {
        if (groupId.isBlank()) return
        val group = groups.value.firstOrNull { it.id == groupId } ?: return
        if (!group.hasUnreadMessagesFor(currentUserId)) return
        viewModelScope.launch {
            groupChatRepository.markGroupChatRead(groupId, currentUserId)
        }
    }

    fun sendTextMessage(groupId: String, text: String, onSuccess: () -> Unit = {}) {
        if (_isSendingMessage.value || groupId.isBlank()) return
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _isSendingMessage.value = true
            val result = groupChatRepository.sendTextMessage(groupId, currentUserId, trimmed)
            _isSendingMessage.value = false
            result.onSuccess {
                onSuccess()
            }.onFailure { err ->
                _feedback.tryEmit(
                    KanbanFeedback.CustomMessage(err.message ?: "Não foi possível enviar a mensagem.")
                )
            }
        }
    }

    fun sendVoiceMessage(
        groupId: String,
        audioBase64: String,
        durationSec: Int,
        onSuccess: () -> Unit = {}
    ) {
        if (_isSendingMessage.value || groupId.isBlank()) return
        viewModelScope.launch {
            _isSendingMessage.value = true
            val result = groupChatRepository.sendVoiceMessage(
                groupId = groupId,
                userId = currentUserId,
                audioBase64 = audioBase64,
                durationSec = durationSec
            )
            _isSendingMessage.value = false
            result.onSuccess {
                _feedback.tryEmit(KanbanFeedback.VoiceSent)
                onSuccess()
            }.onFailure { err ->
                _feedback.tryEmit(
                    KanbanFeedback.CustomMessage(err.message ?: "Não foi possível enviar o áudio.")
                )
            }
        }
    }

    fun deleteChatMessage(groupId: String, messageId: String) {
        if (groupId.isBlank() || messageId.isBlank()) return
        viewModelScope.launch {
            val result = groupChatRepository.deleteMessage(groupId, currentUserId, messageId)
            if (result.isSuccess) {
                _feedback.tryEmit(KanbanFeedback.MessageDeleted)
            } else {
                _feedback.tryEmit(KanbanFeedback.SaveError)
            }
        }
    }

    fun emitMicPermissionDenied() {
        _feedback.tryEmit(KanbanFeedback.MicPermissionDenied)
    }

    fun emitCustomFeedback(message: String) {
        if (message.isNotBlank()) {
            _feedback.tryEmit(KanbanFeedback.CustomMessage(message))
        }
    }

    private companion object {
        const val TAG = "KanbanVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
