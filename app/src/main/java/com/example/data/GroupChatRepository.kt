package com.example.data

import android.content.Context
import com.example.R
import com.example.ui.util.formatVoiceDuration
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class GroupChatRepository(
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
            "User must be signed in with Google before accessing group chat."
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

    fun observeMessages(groupId: String, userId: String): Flow<List<GroupMessage>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user mismatch." }
        require(groupId.isNotBlank()) { "Group ID must not be blank." }
        val path = "groups/$groupId/messages"
        emitAll(
            db.collection("groups")
                .document(groupId)
                .collection("messages")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        GroupMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareBy<GroupMessage>(
                            { it.createdAt?.seconds ?: Long.MAX_VALUE },
                            { it.createdAt?.nanoseconds ?: Int.MAX_VALUE },
                            { it.id }
                        )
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

    suspend fun sendTextMessage(
        groupId: String,
        userId: String,
        rawText: String
    ): Result<Unit> {
        var path = "groups/$groupId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user chat message." }
            require(groupId.isNotBlank()) { "Grupo inválido." }

            val cleanText = rawText.trim()
            require(cleanText.isNotEmpty() && cleanText.length <= 1000) {
                "A mensagem deve ter entre 1 e 1000 caracteres."
            }

            val senderName = currentUserName()
            val groupRef = db.collection("groups").document(groupId)
            val msgRef = groupRef.collection("messages").document()
            path = msgRef.path

            val msgPayload = mapOf(
                "type" to GroupMessageType.TEXT.wireValue,
                "senderUid" to uid,
                "senderName" to senderName,
                "text" to cleanText,
                "createdAt" to FieldValue.serverTimestamp()
            )

            val groupMetaUpdate = mapOf(
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastMessageSenderUid" to uid,
                "lastMessageSenderName" to senderName,
                "lastMessagePreview" to cleanText.take(120),
                "lastMessageType" to GroupMessageType.TEXT.wireValue,
                "lastReadBy.$uid" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(groupRef, groupMetaUpdate)
            batch.commit().await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendVoiceMessage(
        groupId: String,
        userId: String,
        audioBase64: String,
        durationSec: Int
    ): Result<Unit> {
        var path = "groups/$groupId/messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user voice message." }
            require(groupId.isNotBlank()) { "Grupo inválido." }
            require(audioBase64.length in 16..450_000) {
                "Áudio inválido ou excede o limite permitido."
            }
            val safeDuration = durationSec.coerceIn(1, 60)

            val senderName = currentUserName()
            val groupRef = db.collection("groups").document(groupId)
            val msgRef = groupRef.collection("messages").document()
            path = msgRef.path

            val preview = "Mensagem de voz (${formatVoiceDuration(safeDuration)})"

            val msgPayload = mapOf(
                "type" to GroupMessageType.VOICE.wireValue,
                "senderUid" to uid,
                "senderName" to senderName,
                "audioBase64" to audioBase64,
                "durationSec" to safeDuration,
                "createdAt" to FieldValue.serverTimestamp()
            )

            val groupMetaUpdate = mapOf(
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastMessageSenderUid" to uid,
                "lastMessageSenderName" to senderName,
                "lastMessagePreview" to preview.take(120),
                "lastMessageType" to GroupMessageType.VOICE.wireValue,
                "lastReadBy.$uid" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(groupRef, groupMetaUpdate)
            batch.commit().await()

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markGroupChatRead(groupId: String, userId: String): Result<Unit> {
        val path = "groups/$groupId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user read receipt." }
            require(groupId.isNotBlank())
            db.collection("groups")
                .document(groupId)
                .update(mapOf("lastReadBy.$uid" to FieldValue.serverTimestamp()))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(
        groupId: String,
        userId: String,
        messageId: String
    ): Result<Unit> {
        val path = "groups/$groupId/messages/$messageId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Refusing cross-user message delete." }
            require(groupId.isNotBlank() && messageId.isNotBlank())
            db.collection("groups")
                .document(groupId)
                .collection("messages")
                .document(messageId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
