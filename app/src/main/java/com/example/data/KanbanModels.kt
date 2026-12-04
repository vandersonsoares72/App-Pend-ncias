package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class TaskStatus(val wireValue: String) {
    PENDENTE("PENDENTE"),
    INICIADO("INICIADO"),
    CONCLUIDO("CONCLUIDO");

    companion object {
        fun fromWire(raw: String?): TaskStatus =
            entries.firstOrNull { it.wireValue == raw } ?: PENDENTE
    }
}

enum class TaskPriority(val wireValue: String, val sortWeight: Int) {
    ALTA("ALTA", 0),
    MEDIA("MEDIA", 1),
    BAIXA("BAIXA", 2);

    companion object {
        fun fromWire(raw: String?): TaskPriority =
            entries.firstOrNull { it.wireValue == raw } ?: MEDIA
    }
}

enum class InviteStatus(val wireValue: String) {
    PENDENTE("PENDENTE"),
    ACEITO("ACEITO"),
    RECUSADO("RECUSADO");

    companion object {
        fun fromWire(raw: String?): InviteStatus =
            entries.firstOrNull { it.wireValue == raw } ?: PENDENTE
    }
}

sealed interface WorkspaceTarget {
    data object Personal : WorkspaceTarget
    data class Group(val groupId: String) : WorkspaceTarget
}

@Keep
@IgnoreExtraProperties
data class TaskCheckItem(
    val id: String = "",
    val title: String = "",
    val done: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class KanbanTask(
    @DocumentId val id: String = "",
    val groupId: String = "",
    val userId: String = "",
    val createdByName: String = "",
    val title: String = "",
    val description: String = "",
    val status: String = TaskStatus.PENDENTE.wireValue,
    val priority: String = TaskPriority.MEDIA.wireValue,
    val category: String = "Trabalho",
    val scheduledAt: Timestamp? = null,
    val checklist: List<TaskCheckItem> = emptyList(),
    val deleted: Boolean = false,
    @ServerTimestamp val deletedAt: Timestamp? = null,
    val deletedByUid: String = "",
    val deletedByName: String = "",
    val lastAccessedByUid: String = "",
    val lastAccessedByName: String = "",
    @ServerTimestamp val lastAccessedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): TaskStatus = TaskStatus.fromWire(status)
    fun priorityEnum(): TaskPriority = TaskPriority.fromWire(priority)
    fun checklistTotal(): Int = checklist.size
    fun checklistCompleted(): Int = checklist.count { it.done }
    fun checklistPending(): Int = checklist.count { !it.done }
}

data class TaskDraft(
    val id: String? = null,
    val title: String = "",
    val description: String = "",
    val status: TaskStatus = TaskStatus.PENDENTE,
    val priority: TaskPriority = TaskPriority.MEDIA,
    val category: String = "Trabalho",
    val scheduledAtMillis: Long? = null,
    val checklist: List<TaskCheckItem> = emptyList(),
    val createdByName: String = "",
    val lastAccessedByName: String = "",
    val lastAccessedAt: Timestamp? = null
)

data class GroupMember(
    val uid: String = "",
    val name: String = "",
    val email: String = "",
    val isOwner: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class KanbanGroup(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val ownerId: String = "",
    val inviteCode: String = "",
    val memberUids: List<String> = emptyList(),
    val memberDirectory: Map<String, Map<String, Any>> = emptyMap(),
    val lastMessageAt: Timestamp? = null,
    val lastMessageSenderUid: String = "",
    val lastMessageSenderName: String = "",
    val lastMessagePreview: String = "",
    val lastMessageType: String = "",
    val lastReadBy: Map<String, Any> = emptyMap(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun membersList(): List<GroupMember> {
        return memberUids.map { uid ->
            val entry = memberDirectory[uid]
            val name = (entry?.get("name") as? String)?.takeIf { it.isNotBlank() } ?: "Membro"
            val email = (entry?.get("email") as? String).orEmpty()
            GroupMember(
                uid = uid,
                name = name,
                email = email,
                isOwner = uid == ownerId
            )
        }.sortedWith(compareByDescending<GroupMember> { it.isOwner }.thenBy { it.name.lowercase() })
    }

    fun lastReadTimestampFor(uid: String): Timestamp? = lastReadBy[uid] as? Timestamp

    fun hasUnreadMessagesFor(uid: String): Boolean {
        val msgAt = lastMessageAt ?: return false
        if (lastMessageSenderUid.isBlank() || lastMessageSenderUid == uid) return false
        val readAt = lastReadTimestampFor(uid) ?: return true
        return msgAt.seconds > readAt.seconds ||
            (msgAt.seconds == readAt.seconds && msgAt.nanoseconds > readAt.nanoseconds)
    }
}

enum class GroupMessageType(val wireValue: String) {
    TEXT("TEXT"),
    VOICE("VOICE");

    companion object {
        fun fromWire(raw: String?): GroupMessageType =
            entries.firstOrNull { it.wireValue == raw } ?: TEXT
    }
}

@Keep
@IgnoreExtraProperties
data class GroupMessage(
    @DocumentId val id: String = "",
    val type: String = GroupMessageType.TEXT.wireValue,
    val senderUid: String = "",
    val senderName: String = "",
    val text: String = "",
    val audioBase64: String = "",
    val durationSec: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun typeEnum(): GroupMessageType = GroupMessageType.fromWire(type)
}

@Keep
@IgnoreExtraProperties
data class GroupInvite(
    @DocumentId val id: String = "",
    val groupId: String = "",
    val groupName: String = "",
    val inviteCode: String = "",
    val invitedEmail: String = "",
    val invitedByUid: String = "",
    val invitedByName: String = "",
    val status: String = InviteStatus.PENDENTE.wireValue,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun statusEnum(): InviteStatus = InviteStatus.fromWire(status)
}

enum class TaskHistoryAction(val wireValue: String) {
    CRIADA("CRIADA"),
    ACESSADA("ACESSADA"),
    EDITADA("EDITADA"),
    MOVIDA("MOVIDA"),
    CHECKLIST("CHECKLIST"),
    EXCLUIDA("EXCLUIDA"),
    RESTAURADA("RESTAURADA");

    companion object {
        fun fromWire(raw: String?): TaskHistoryAction =
            entries.firstOrNull { it.wireValue == raw } ?: ACESSADA
    }
}

@Keep
@IgnoreExtraProperties
data class TaskHistoryEntry(
    @DocumentId val id: String = "",
    val action: String = TaskHistoryAction.ACESSADA.wireValue,
    val actorUid: String = "",
    val actorName: String = "",
    val details: String = "",
    val fromStatus: String? = null,
    val toStatus: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    fun actionEnum(): TaskHistoryAction = TaskHistoryAction.fromWire(action)
    fun fromStatusEnum(): TaskStatus? = fromStatus?.let { TaskStatus.fromWire(it) }
    fun toStatusEnum(): TaskStatus? = toStatus?.let { TaskStatus.fromWire(it) }
}

