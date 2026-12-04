package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date

class TaskRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) {
            "User must be signed in with Google before accessing Firestore."
        }
        return uid
    }

    private fun currentUserDisplayName(): String {
        val user = auth.currentUser
        val candidate = user?.displayName?.trim()?.ifBlank { null }
            ?: user?.email?.substringBefore("@")?.trim()?.ifBlank { null }
            ?: "Usuário"
        return candidate.take(80)
    }

    private fun collectionFor(workspace: WorkspaceTarget, uid: String): Pair<CollectionReference, String> {
        return when (workspace) {
            is WorkspaceTarget.Personal -> {
                db.collection("users").document(uid).collection("tasks") to "users/$uid/tasks"
            }
            is WorkspaceTarget.Group -> {
                db.collection("groups").document(workspace.groupId).collection("tasks") to
                    "groups/${workspace.groupId}/tasks"
            }
        }
    }

    private fun statusLabel(status: TaskStatus): String = when (status) {
        TaskStatus.PENDENTE -> "Pendente"
        TaskStatus.INICIADO -> "Iniciado"
        TaskStatus.CONCLUIDO -> "Concluído"
    }

    private fun priorityLabel(priority: TaskPriority): String = when (priority) {
        TaskPriority.ALTA -> "Alta"
        TaskPriority.MEDIA -> "Média"
        TaskPriority.BAIXA -> "Baixa"
    }

    private fun buildHistoryPayload(
        action: TaskHistoryAction,
        actorUid: String,
        actorName: String,
        details: String,
        fromStatus: TaskStatus? = null,
        toStatus: TaskStatus? = null
    ): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "action" to action.wireValue,
            "actorUid" to actorUid,
            "actorName" to actorName.take(80),
            "details" to details.take(300),
            "fromStatus" to fromStatus?.wireValue,
            "toStatus" to toStatus?.wireValue,
            "createdAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    private fun serializeChecklist(items: List<TaskCheckItem>): List<Map<String, Any>> {
        return items
            .mapNotNull { item ->
                val cleanTitle = item.title.trim().take(120)
                if (cleanTitle.isEmpty()) return@mapNotNull null
                val cleanId = item.id.trim().ifBlank { "chk_${System.nanoTime()}" }.take(64)
                mapOf(
                    "id" to cleanId,
                    "title" to cleanTitle,
                    "done" to item.done
                )
            }
            .take(30)
    }

    private fun describeEditChanges(previous: KanbanTask?, draft: TaskDraft): String {
        if (previous == null) return "Editou os detalhes da tarefa"
        val changes = mutableListOf<String>()
        if (previous.title.trim() != draft.title.trim()) {
            changes += "título"
        }
        if (previous.description.trim() != draft.description.trim()) {
            changes += "descrição"
        }
        if (previous.statusEnum() != draft.status) {
            changes += "etapa (${statusLabel(previous.statusEnum())} → ${statusLabel(draft.status)})"
        }
        if (previous.priorityEnum() != draft.priority) {
            changes += "prioridade (${priorityLabel(previous.priorityEnum())} → ${priorityLabel(draft.priority)})"
        }
        if (previous.category.trim() != draft.category.trim()) {
            changes += "categoria (${draft.category.trim()})"
        }
        val prevSchedule = previous.scheduledAt?.toDate()?.time
        if (prevSchedule != draft.scheduledAtMillis) {
            changes += if (draft.scheduledAtMillis == null) "removeu agendamento" else "agendamento"
        }
        if (previous.checklist != draft.checklist) {
            val done = draft.checklist.count { it.done }
            val total = draft.checklist.size
            changes += "check's ($done/$total)"
        }
        return if (changes.isEmpty()) {
            "Salvou a tarefa sem alterações"
        } else {
            "Alterou: ${changes.joinToString(", ")}"
        }
    }

    fun observeTasks(workspace: WorkspaceTarget, userId: String): Flow<List<KanbanTask>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user does not match requested session." }
        val (collectionRef, path) = collectionFor(workspace, uid)
        emitAll(
            collectionRef
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        KanbanTask::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeTaskHistory(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String
    ): Flow<List<TaskHistoryEntry>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user does not match requested session." }
        require(taskId.isNotBlank()) { "Task ID must not be blank." }
        val (collectionRef, basePath) = collectionFor(workspace, uid)
        val path = "$basePath/$taskId/history"
        emitAll(
            collectionRef.document(taskId)
                .collection("history")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TaskHistoryEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createTask(
        workspace: WorkspaceTarget,
        userId: String,
        draft: TaskDraft
    ): Result<Unit> {
        var docPath = when (workspace) {
            is WorkspaceTarget.Personal -> "users/$userId/tasks"
            is WorkspaceTarget.Group -> "groups/${workspace.groupId}/tasks"
        }
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user task create." }

            val cleanTitle = draft.title.trim()
            val cleanDesc = draft.description.trim()
            val cleanCategory = draft.category.trim().ifBlank { "Trabalho" }.take(40)
            require(cleanTitle.isNotEmpty() && cleanTitle.length <= 120) {
                "Task title must be between 1 and 120 characters."
            }
            require(cleanDesc.length <= 500) {
                "Task description must be at most 500 characters."
            }

            val actorName = currentUserDisplayName()
            val (collectionRef, _) = collectionFor(workspace, uid)
            val docRef = collectionRef.document()
            docPath = docRef.path

            val serializedChecks = serializeChecklist(draft.checklist)
            val rawPayload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "createdByName" to actorName,
                "title" to cleanTitle,
                "description" to cleanDesc,
                "status" to draft.status.wireValue,
                "priority" to draft.priority.wireValue,
                "category" to cleanCategory,
                "scheduledAt" to draft.scheduledAtMillis?.let { Timestamp(Date(it)) },
                "checklist" to serializedChecks,
                "deleted" to false,
                "lastAccessedByUid" to uid,
                "lastAccessedByName" to actorName,
                "lastAccessedAt" to FieldValue.serverTimestamp(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (workspace is WorkspaceTarget.Group) {
                rawPayload["groupId"] = workspace.groupId
            }

            @Suppress("UNCHECKED_CAST")
            val payload = rawPayload.filterValues { it != null } as Map<String, Any>

            val createDetail = if (serializedChecks.isNotEmpty()) {
                "Lançou a tarefa na coluna ${statusLabel(draft.status)} com ${serializedChecks.size} check(s)"
            } else {
                "Lançou a tarefa na coluna ${statusLabel(draft.status)}"
            }
            val historyRef = docRef.collection("history").document()
            val historyPayload = buildHistoryPayload(
                action = TaskHistoryAction.CRIADA,
                actorUid = uid,
                actorName = actorName,
                details = createDetail,
                toStatus = draft.status
            )

            val batch = db.batch()
            batch.set(docRef, payload)
            batch.set(historyRef, historyPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateTask(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String,
        draft: TaskDraft,
        previousTask: KanbanTask? = null
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        val docPath = "$basePath/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user task update." }
            require(taskId.isNotBlank()) { "Task ID must not be blank." }

            val cleanTitle = draft.title.trim()
            val cleanDesc = draft.description.trim()
            val cleanCategory = draft.category.trim().ifBlank { "Trabalho" }.take(40)
            require(cleanTitle.isNotEmpty() && cleanTitle.length <= 120) {
                "Task title must be between 1 and 120 characters."
            }
            require(cleanDesc.length <= 500) {
                "Task description must be at most 500 characters."
            }

            val actorName = currentUserDisplayName()
            val docRef = collectionRef.document(taskId)
            val updates: Map<String, Any?> = mapOf(
                "title" to cleanTitle,
                "description" to cleanDesc,
                "status" to draft.status.wireValue,
                "priority" to draft.priority.wireValue,
                "category" to cleanCategory,
                "scheduledAt" to draft.scheduledAtMillis?.let { Timestamp(Date(it)) },
                "checklist" to serializeChecklist(draft.checklist),
                "lastAccessedByUid" to uid,
                "lastAccessedByName" to actorName,
                "lastAccessedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val statusChanged = previousTask != null && previousTask.statusEnum() != draft.status
            val historyRef = docRef.collection("history").document()
            val historyPayload = buildHistoryPayload(
                action = TaskHistoryAction.EDITADA,
                actorUid = uid,
                actorName = actorName,
                details = describeEditChanges(previousTask, draft),
                fromStatus = if (statusChanged) previousTask?.statusEnum() else null,
                toStatus = if (statusChanged) draft.status else null
            )

            val batch = db.batch()
            batch.update(docRef, updates)
            batch.set(historyRef, historyPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun moveTaskStatus(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String,
        previousStatus: TaskStatus?,
        newStatus: TaskStatus
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        val docPath = "$basePath/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user status update." }
            require(taskId.isNotBlank()) { "Task ID must not be blank." }

            val actorName = currentUserDisplayName()
            val docRef = collectionRef.document(taskId)
            val details = if (previousStatus != null && previousStatus != newStatus) {
                "Moveu de ${statusLabel(previousStatus)} para ${statusLabel(newStatus)}"
            } else {
                "Moveu para ${statusLabel(newStatus)}"
            }

            val historyRef = docRef.collection("history").document()
            val historyPayload = buildHistoryPayload(
                action = TaskHistoryAction.MOVIDA,
                actorUid = uid,
                actorName = actorName,
                details = details,
                fromStatus = previousStatus,
                toStatus = newStatus
            )

            val batch = db.batch()
            batch.update(
                docRef,
                mapOf(
                    "status" to newStatus.wireValue,
                    "lastAccessedByUid" to uid,
                    "lastAccessedByName" to actorName,
                    "lastAccessedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(historyRef, historyPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordTaskAccess(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        val docPath = "$basePath/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user access update." }
            require(taskId.isNotBlank()) { "Task ID must not be blank." }

            val actorName = currentUserDisplayName()
            val docRef = collectionRef.document(taskId)
            val historyRef = docRef.collection("history").document()
            val historyPayload = buildHistoryPayload(
                action = TaskHistoryAction.ACESSADA,
                actorUid = uid,
                actorName = actorName,
                details = "Acessou a tarefa"
            )

            val batch = db.batch()
            batch.update(
                docRef,
                mapOf(
                    "lastAccessedByUid" to uid,
                    "lastAccessedByName" to actorName,
                    "lastAccessedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(historyRef, historyPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateChecklist(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String,
        checklist: List<TaskCheckItem>,
        historyDetail: String
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        val docPath = "$basePath/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user checklist update." }
            require(taskId.isNotBlank()) { "Task ID must not be blank." }

            val actorName = currentUserDisplayName()
            val docRef = collectionRef.document(taskId)
            val serializedChecks = serializeChecklist(checklist)
            val historyRef = docRef.collection("history").document()
            val historyPayload = buildHistoryPayload(
                action = TaskHistoryAction.CHECKLIST,
                actorUid = uid,
                actorName = actorName,
                details = historyDetail
            )

            val batch = db.batch()
            batch.update(
                docRef,
                mapOf(
                    "checklist" to serializedChecks,
                    "lastAccessedByUid" to uid,
                    "lastAccessedByName" to actorName,
                    "lastAccessedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(historyRef, historyPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun moveTaskToTrash(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        val docPath = "$basePath/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user soft delete." }
            require(taskId.isNotBlank()) { "Task ID must not be blank." }

            val actorName = currentUserDisplayName()
            val docRef = collectionRef.document(taskId)
            val historyRef = docRef.collection("history").document()
            val historyPayload = buildHistoryPayload(
                action = TaskHistoryAction.EXCLUIDA,
                actorUid = uid,
                actorName = actorName,
                details = "Moveu a tarefa para a lixeira"
            )

            val batch = db.batch()
            batch.update(
                docRef,
                mapOf(
                    "deleted" to true,
                    "deletedAt" to FieldValue.serverTimestamp(),
                    "deletedByUid" to uid,
                    "deletedByName" to actorName,
                    "lastAccessedByUid" to uid,
                    "lastAccessedByName" to actorName,
                    "lastAccessedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(historyRef, historyPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun restoreTaskFromTrash(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        val docPath = "$basePath/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user restore." }
            require(taskId.isNotBlank()) { "Task ID must not be blank." }

            val actorName = currentUserDisplayName()
            val docRef = collectionRef.document(taskId)
            val historyRef = docRef.collection("history").document()
            val historyPayload = buildHistoryPayload(
                action = TaskHistoryAction.RESTAURADA,
                actorUid = uid,
                actorName = actorName,
                details = "Restaurou a tarefa da lixeira"
            )

            val batch = db.batch()
            batch.update(
                docRef,
                mapOf(
                    "deleted" to false,
                    "deletedAt" to FieldValue.delete(),
                    "deletedByUid" to FieldValue.delete(),
                    "deletedByName" to FieldValue.delete(),
                    "lastAccessedByUid" to uid,
                    "lastAccessedByName" to actorName,
                    "lastAccessedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(historyRef, historyPayload)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun permanentlyDeleteTask(
        workspace: WorkspaceTarget,
        userId: String,
        taskId: String
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        val docPath = "$basePath/$taskId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user permanent deletion." }
            require(taskId.isNotBlank()) { "Task ID must not be blank." }

            collectionRef.document(taskId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun emptyTrash(
        workspace: WorkspaceTarget,
        userId: String,
        taskIds: List<String>
    ): Result<Unit> {
        val (collectionRef, basePath) = collectionFor(workspace, userId)
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user empty trash." }
            val cleanIds = taskIds.filter { it.isNotBlank() }.distinct()
            if (cleanIds.isEmpty()) return Result.success(Unit)

            cleanIds.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { id ->
                    batch.delete(collectionRef.document(id))
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, basePath)
            Result.failure(e)
        }
    }
}
