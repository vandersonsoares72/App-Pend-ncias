package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom

class GroupRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val random = SecureRandom()

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        check(!uid.isNullOrBlank()) {
            "User must be signed in with Google before accessing groups."
        }
        return uid
    }

    private fun currentUserName(): String {
        val user = auth.currentUser
        val candidate = user?.displayName?.trim()?.ifBlank { null }
            ?: user?.email?.substringBefore("@")?.trim()?.ifBlank { null }
            ?: "Usuário"
        return candidate.take(80)
    }

    private fun currentUserEmail(): String {
        return auth.currentUser?.email?.trim()?.lowercase().orEmpty().take(120)
    }

    private fun generateInviteCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return buildString(8) {
            repeat(8) {
                append(chars[random.nextInt(chars.length)])
            }
        }
    }

    fun observeUserGroups(userId: String): Flow<List<KanbanGroup>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch." }
        val path = "groups"
        emitAll(
            db.collection("groups")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        KanbanGroup::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.name.lowercase() }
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

    fun observeIncomingInvites(userEmail: String?): Flow<List<GroupInvite>> {
        val normalizedEmail = userEmail?.trim()?.lowercase().orEmpty()
        if (normalizedEmail.isBlank()) return flowOf(emptyList())
        return flow {
            val uid = requireUserId()
            val path = "group_invites"
            emitAll(
                db.collection("group_invites")
                    .whereEqualTo("invitedEmail", normalizedEmail)
                    .snapshots()
                    .map { snapshot ->
                        snapshot.toObjects(
                            GroupInvite::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ).filter { it.statusEnum() == InviteStatus.PENDENTE }
                            .sortedByDescending { it.createdAt?.seconds ?: 0L }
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
    }

    fun observeSentInvitesForGroup(userId: String, groupId: String): Flow<List<GroupInvite>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch." }
        val path = "group_invites"
        emitAll(
            db.collection("group_invites")
                .whereEqualTo("invitedByUid", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        GroupInvite::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).filter {
                        it.groupId == groupId && it.statusEnum() == InviteStatus.PENDENTE
                    }.sortedByDescending { it.createdAt?.seconds ?: 0L }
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

    suspend fun createGroup(userId: String, name: String, description: String): Result<String> {
        var path = "groups"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user group create." }

            val cleanName = name.trim()
            val cleanDesc = description.trim()
            require(cleanName.isNotEmpty() && cleanName.length <= 60) {
                "Group name must be between 1 and 60 characters."
            }
            require(cleanDesc.length <= 200) {
                "Group description must be at most 200 characters."
            }

            val groupRef = db.collection("groups").document()
            val inviteCode = generateInviteCode()
            val codeRef = db.collection("invite_codes").document(inviteCode)
            path = groupRef.path

            val ownerName = currentUserName()
            val ownerEmail = currentUserEmail()

            val groupPayload = mapOf(
                "name" to cleanName,
                "description" to cleanDesc,
                "ownerId" to uid,
                "inviteCode" to inviteCode,
                "memberUids" to listOf(uid),
                "memberDirectory" to mapOf(
                    uid to mapOf(
                        "name" to ownerName,
                        "email" to ownerEmail
                    )
                ),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val codePayload = mapOf(
                "groupId" to groupRef.id,
                "groupName" to cleanName,
                "ownerId" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )

            val batch = db.batch()
            batch.set(groupRef, groupPayload)
            batch.set(codeRef, codePayload)
            batch.commit().await()

            Result.success(groupRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun joinGroupByCode(userId: String, rawCode: String): Result<String> {
        val code = rawCode.trim().uppercase().replace("-", "").replace(" ", "")
        var path = "invite_codes/$code"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user group join." }
            require(code.matches(Regex("^[A-Z0-9]{8}$"))) {
                "O código deve ter 8 caracteres."
            }

            val codeSnap = db.collection("invite_codes").document(code).get().await()
            if (!codeSnap.exists()) {
                return Result.failure(IllegalArgumentException("Código de convite não encontrado."))
            }

            val groupId = codeSnap.getString("groupId")?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Convite inválido."))

            joinGroupByIdAndCode(uid, groupId, code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    private suspend fun joinGroupByIdAndCode(uid: String, groupId: String, code: String): Result<String> {
        val groupPath = "groups/$groupId"
        return try {
            // Check if already a member (if get succeeds, user is already in memberUids)
            val alreadyMember = try {
                db.collection("groups").document(groupId).get().await().exists()
            } catch (_: Exception) {
                false
            }
            if (alreadyMember) {
                return Result.success(groupId)
            }

            val userName = currentUserName()
            val userEmail = currentUserEmail()

            db.collection("groups").document(groupId).update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "memberDirectory.$uid" to mapOf(
                        "name" to userName,
                        "email" to userEmail
                    ),
                    "lastJoinCode" to code,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(groupId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, groupPath)
            Result.failure(e)
        }
    }

    suspend fun sendEmailInvite(userId: String, group: KanbanGroup, rawEmail: String): Result<Unit> {
        var path = "group_invites"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user invite." }

            val cleanEmail = rawEmail.trim().lowercase()
            require(cleanEmail.length in 3..120 && cleanEmail.contains("@") && cleanEmail.contains(".")) {
                "Informe um e-mail válido."
            }
            require(cleanEmail != currentUserEmail()) {
                "Você já participa deste grupo."
            }

            val docRef = db.collection("group_invites").document()
            path = docRef.path

            val payload = mapOf(
                "groupId" to group.id,
                "groupName" to group.name.take(60),
                "inviteCode" to group.inviteCode,
                "invitedEmail" to cleanEmail,
                "invitedByUid" to uid,
                "invitedByName" to currentUserName(),
                "status" to InviteStatus.PENDENTE.wireValue,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun acceptInvite(userId: String, invite: GroupInvite): Result<String> {
        val invitePath = "group_invites/${invite.id}"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user invite accept." }

            val joinResult = joinGroupByIdAndCode(uid, invite.groupId, invite.inviteCode)
            if (joinResult.isFailure) {
                return joinResult
            }

            db.collection("group_invites").document(invite.id).update(
                mapOf(
                    "status" to InviteStatus.ACEITO.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(invite.groupId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, invitePath)
            Result.failure(e)
        }
    }

    suspend fun declineInvite(inviteId: String): Result<Unit> {
        val invitePath = "group_invites/$inviteId"
        return try {
            requireUserId()
            require(inviteId.isNotBlank())
            db.collection("group_invites").document(inviteId).update(
                mapOf(
                    "status" to InviteStatus.RECUSADO.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, invitePath)
            Result.failure(e)
        }
    }

    suspend fun cancelSentInvite(inviteId: String): Result<Unit> {
        val invitePath = "group_invites/$inviteId"
        return try {
            requireUserId()
            require(inviteId.isNotBlank())
            db.collection("group_invites").document(inviteId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, invitePath)
            Result.failure(e)
        }
    }

    suspend fun leaveGroup(userId: String, group: KanbanGroup): Result<Unit> {
        val groupPath = "groups/${group.id}"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user leave." }
            require(group.ownerId != uid) { "O criador do grupo não pode sair sem excluir o grupo." }

            db.collection("groups").document(group.id).update(
                mapOf(
                    "memberUids" to FieldValue.arrayRemove(uid),
                    "memberDirectory.$uid" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, groupPath)
            Result.failure(e)
        }
    }

    suspend fun removeMember(ownerId: String, group: KanbanGroup, targetUid: String): Result<Unit> {
        val groupPath = "groups/${group.id}"
        return try {
            val uid = requireUserId()
            check(uid == ownerId && group.ownerId == uid) { "Apenas o criador pode remover membros." }
            require(targetUid != uid) { "Não é possível remover o próprio criador." }

            db.collection("groups").document(group.id).update(
                mapOf(
                    "memberUids" to FieldValue.arrayRemove(targetUid),
                    "memberDirectory.$targetUid" to FieldValue.delete(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, groupPath)
            Result.failure(e)
        }
    }

    suspend fun deleteGroup(ownerId: String, group: KanbanGroup): Result<Unit> {
        val groupPath = "groups/${group.id}"
        return try {
            val uid = requireUserId()
            check(uid == ownerId && group.ownerId == uid) { "Apenas o criador pode excluir o grupo." }

            val batch = db.batch()
            batch.delete(db.collection("groups").document(group.id))
            if (group.inviteCode.isNotBlank()) {
                batch.delete(db.collection("invite_codes").document(group.inviteCode))
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, groupPath)
            Result.failure(e)
        }
    }
}
