package com.example.chat

import android.content.Context
import com.example.firebase.FirestoreErrorHandler
import com.example.firebase.FirestoreOperation
import com.example.firebase.FirestoreProvider
import com.example.firebase.SyncRetryPolicy
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.firebase.resilientSyncFlow
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

interface ChatDataSource {
    suspend fun fetchIdentityBackup(uid: String): Result<Pair<CloudIdentityKeyBackup, Long>?>
    suspend fun saveIdentityBackup(
        uid: String,
        backup: CloudIdentityKeyBackup,
        createdAtMs: Long,
        updatedAtMs: Long
    ): Result<Unit>

    suspend fun publishPublicChatProfile(profile: UserChatPublicKeyProfile): Result<Unit>
    suspend fun fetchUserChatProfile(targetUid: String): Result<UserChatPublicKeyProfile?>
    fun observeUserChatProfile(targetUid: String): Flow<UserChatPublicKeyProfile?>

    fun observeConversationsWithSync(uid: String): Flow<SyncStreamEvent<List<ChatConversation>>>
    fun observeParticipants(conversationId: String): Flow<List<ConversationParticipantState>>
    fun observeMessagesWithSync(
        conversationId: String,
        limit: Int
    ): Flow<SyncStreamEvent<List<ChatMessage>>>

    suspend fun getOrCreateConversation(
        myUid: String,
        friendUid: String,
        initialWrappedKeys: Map<String, String>,
        nowMs: Long
    ): Result<ChatConversation>

    suspend fun updateConversationKeys(
        conversation: ChatConversation,
        newKeyVersion: Int,
        newWrappedKeys: Map<String, String>,
        newKeyHistory: Map<String, Map<String, String>>,
        updatedAtMs: Long
    ): Result<ChatConversation>

    suspend fun sendMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        encryptedPreview: String,
        previewKeyVersion: Int
    ): Result<ChatMessage>

    suspend fun editMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        newEncryptedPayload: String,
        editedAtMs: Long,
        updatedEncryptedPreview: String?
    ): Result<Unit>

    suspend fun deleteMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        tombstoneCiphertext: String,
        deletedAtMs: Long,
        updatedEncryptedPreview: String?
    ): Result<Unit>

    suspend fun setMessagePinned(
        conversation: ChatConversation,
        message: ChatMessage,
        pinned: Boolean,
        actorUid: String,
        updatedAtMs: Long
    ): Result<Unit>

    suspend fun declinePaymentRequest(
        conversationId: String,
        message: ChatMessage,
        declinedAtMs: Long
    ): Result<Unit>

    suspend fun markMessagesReceipt(
        conversationId: String,
        messages: List<ChatMessage>,
        deliveredAtMs: Long,
        readAtMs: Long
    ): Result<Unit>

    suspend fun upsertParticipantState(
        conversationId: String,
        state: ConversationParticipantState
    ): Result<Unit>

    suspend fun toggleMessageReaction(
        conversationId: String,
        message: ChatMessage,
        actorUid: String,
        emoji: String,
        updatedAtMs: Long
    ): Result<Unit> = Result.success(Unit)
}

/**
 * Firestore-backed real-time repository for VaultLedger's E2EE Friends Chat.
 *
 * Zero-Composite-Index Design:
 * - `/conversations` uses single-field `whereArrayContains("participantUids", uid)` + local sort.
 * - `/conversations/{id}/messages` uses single-field `orderBy("createdAtMs", DESCENDING).limit(N)`.
 * - `/conversations/{id}/participants` reads at most 2 participant documents directly.
 */
class FirestoreChatRepository(
    context: Context,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : ChatDataSource {

    private val db: FirebaseFirestore = FirestoreProvider.getInstance(context)

    private fun identityBackupDoc(uid: String) =
        db.collection("users").document(uid).collection("chat_keys").document("identity")

    private fun publicKeyDoc(uid: String) = db.collection("user_chat_keys").document(uid)

    private fun conversationsCol() = db.collection("conversations")

    private fun conversationDoc(conversationId: String) = conversationsCol().document(conversationId)

    private fun participantsCol(conversationId: String) =
        conversationDoc(conversationId).collection("participants")

    private fun messagesCol(conversationId: String) =
        conversationDoc(conversationId).collection("messages")

    override suspend fun fetchIdentityBackup(uid: String): Result<Pair<CloudIdentityKeyBackup, Long>?> {
        return try {
            ensureAuthAndAppCheckReady(expectedUid = uid)
            val snap = identityBackupDoc(uid).get().await()
            if (!snap.exists()) return Result.success(null)
            val keyId = snap.getString("keyId").orEmpty()
            val pub = snap.getString("publicKeyB64").orEmpty()
            val encPriv = snap.getString("encryptedPrivateKey").orEmpty()
            val createdAtMs = snap.getLong("createdAtMs") ?: 0L
            if (keyId.isBlank() || pub.isBlank() || encPriv.isBlank()) {
                Result.success(null)
            } else {
                Result.success(
                    CloudIdentityKeyBackup(
                        keyId = keyId,
                        publicKeyB64 = pub,
                        encryptedPrivateKey = encPriv,
                        encryptionVersion = (snap.getLong("encryptionVersion") ?: 1L).toInt()
                    ) to createdAtMs
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun saveIdentityBackup(
        uid: String,
        backup: CloudIdentityKeyBackup,
        createdAtMs: Long,
        updatedAtMs: Long
    ): Result<Unit> {
        return try {
            ensureAuthAndAppCheckReady(expectedUid = uid)
            val safeCreated = if (createdAtMs > 0L) createdAtMs else updatedAtMs
            val data = mapOf(
                "keyId" to backup.keyId,
                "publicKeyB64" to backup.publicKeyB64,
                "encryptedPrivateKey" to backup.encryptedPrivateKey,
                "encryptionVersion" to backup.encryptionVersion,
                "createdAtMs" to safeCreated,
                "updatedAtMs" to maxOf(safeCreated, updatedAtMs)
            )
            identityBackupDoc(uid).set(data).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun publishPublicChatProfile(profile: UserChatPublicKeyProfile): Result<Unit> {
        return try {
            ensureAuthAndAppCheckReady(expectedUid = profile.uid)
            val data = mapOf(
                "uid" to profile.uid,
                "publicKeyB64" to profile.publicKeyB64,
                "keyId" to profile.keyId,
                "showOnlineStatus" to profile.showOnlineStatus,
                "showLastSeen" to profile.showLastSeen,
                "isOnline" to profile.isOnline,
                "lastActiveAtMs" to profile.lastActiveAtMs,
                "updatedAtMs" to profile.updatedAtMs,
                "savedUpiId" to profile.savedUpiId.trim().take(80)
            )
            publicKeyDoc(profile.uid).set(data).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun fetchUserChatProfile(targetUid: String): Result<UserChatPublicKeyProfile?> {
        return try {
            val snap = publicKeyDoc(targetUid).get().await()
            Result.success(if (snap.exists()) parsePublicKeyProfile(snap) else null)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override fun observeUserChatProfile(targetUid: String): Flow<UserChatPublicKeyProfile?> =
        callbackFlow {
            if (targetUid.isBlank()) {
                trySend(null)
                close()
                return@callbackFlow
            }
            val registration = publicKeyDoc(targetUid)
                .addSnapshotListener { snap, error ->
                    if (error != null) {
                        return@addSnapshotListener
                    }
                    trySend(if (snap != null && snap.exists()) parsePublicKeyProfile(snap) else null)
                }
            awaitClose { registration.remove() }
        }

    override fun observeConversationsWithSync(uid: String): Flow<SyncStreamEvent<List<ChatConversation>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST conversations",
            onPermissionRecovery = {
                ensureAuthAndAppCheckReady(
                    expectedUid = uid,
                    forceRefreshIdToken = true,
                    forceRefreshAppCheck = true
                ).isAuthReady
            },
            formatError = { err ->
                FirestoreErrorHandler.handle(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "conversations"
                )
            }
        ) {
            callbackFlow {
                val registration = conversationsCol()
                    .whereArrayContains("participantUids", uid)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        val items = snap?.documents
                            ?.mapNotNull { parseConversation(it) }
                            ?.sortedByDescending { maxOf(it.lastMessageAtMs, it.updatedAtMs) }
                            .orEmpty()
                        trySend(
                            SyncSnapshot(
                                data = items,
                                isFromCache = snap?.metadata?.isFromCache ?: false,
                                hasPendingWrites = snap?.metadata?.hasPendingWrites() ?: false
                            )
                        )
                    }
                awaitClose { registration.remove() }
            }
        }

    override fun observeParticipants(conversationId: String): Flow<List<ConversationParticipantState>> =
        callbackFlow {
            if (conversationId.isBlank()) {
                trySend(emptyList())
                close()
                return@callbackFlow
            }
            val registration = participantsCol(conversationId)
                .addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
                    if (error != null) return@addSnapshotListener
                    val items = snap?.documents?.mapNotNull { parseParticipantState(it) }.orEmpty()
                    trySend(items)
                }
            awaitClose { registration.remove() }
        }

    override fun observeMessagesWithSync(
        conversationId: String,
        limit: Int
    ): Flow<SyncStreamEvent<List<ChatMessage>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST conversations/$conversationId/messages",
            onPermissionRecovery = {
                val activeUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
                    ?: return@resilientSyncFlow false
                ensureAuthAndAppCheckReady(
                    expectedUid = activeUid,
                    forceRefreshIdToken = true,
                    forceRefreshAppCheck = true
                ).isAuthReady
            },
            formatError = { err ->
                FirestoreErrorHandler.handle(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "conversations/$conversationId/messages"
                )
            }
        ) {
            callbackFlow {
                val registration = messagesCol(conversationId)
                    .orderBy("createdAtMs", Query.Direction.DESCENDING)
                    .limit(limit.coerceIn(10, 500).toLong())
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        val items = snap?.documents
                            ?.mapNotNull { parseMessage(it) }
                            ?.sortedBy { it.createdAtMs }
                            .orEmpty()
                        trySend(
                            SyncSnapshot(
                                data = items,
                                isFromCache = snap?.metadata?.isFromCache ?: false,
                                hasPendingWrites = snap?.metadata?.hasPendingWrites() ?: false
                            )
                        )
                    }
                awaitClose { registration.remove() }
            }
        }

    override suspend fun getOrCreateConversation(
        myUid: String,
        friendUid: String,
        initialWrappedKeys: Map<String, String>,
        nowMs: Long
    ): Result<ChatConversation> {
        return try {
            ensureAuthAndAppCheckReady(expectedUid = myUid)
            val convId = ConversationIdHelper.deterministicId(myUid, friendUid)
            val docRef = conversationDoc(convId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                val parsed = parseConversation(existing)
                    ?: return Result.failure(IllegalStateException("Unable to read conversation metadata."))
                return Result.success(parsed)
            }

            val participants = ConversationIdHelper.sortedParticipants(myUid, friendUid)
            val conversation = ChatConversation(
                conversationId = convId,
                participantUids = participants,
                keyVersion = 1,
                wrappedKeys = initialWrappedKeys,
                keyHistory = emptyMap(),
                pinnedMessageId = "",
                lastMessageId = "",
                lastMessageSenderUid = "",
                lastMessageType = ChatMessageType.TEXT,
                lastMessageAtMs = 0L,
                lastMessageEncryptedPreview = "",
                lastMessagePreviewKeyVersion = 1,
                createdByUid = myUid,
                createdAtMs = nowMs,
                updatedAtMs = nowMs
            )
            docRef.set(conversationToMap(conversation)).await()
            Result.success(conversation)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun updateConversationKeys(
        conversation: ChatConversation,
        newKeyVersion: Int,
        newWrappedKeys: Map<String, String>,
        newKeyHistory: Map<String, Map<String, String>>,
        updatedAtMs: Long
    ): Result<ChatConversation> {
        return try {
            val safeUpdated = maxOf(updatedAtMs, conversation.updatedAtMs)
            val updated = conversation.copy(
                keyVersion = newKeyVersion,
                wrappedKeys = newWrappedKeys,
                keyHistory = newKeyHistory,
                updatedAtMs = safeUpdated
            )
            conversationDoc(conversation.conversationId).update(
                mapOf(
                    "keyVersion" to updated.keyVersion,
                    "wrappedKeys" to updated.wrappedKeys,
                    "keyHistory" to updated.keyHistory,
                    "updatedAtMs" to updated.updatedAtMs
                )
            ).await()
            Result.success(updated)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun sendMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        encryptedPreview: String,
        previewKeyVersion: Int
    ): Result<ChatMessage> {
        return try {
            ensureAuthAndAppCheckReady(expectedUid = message.senderUid)
            val msgRef = messagesCol(conversation.conversationId).document(message.messageId)
            val convRef = conversationDoc(conversation.conversationId)
            val safeConvUpdated = maxOf(message.createdAtMs, conversation.updatedAtMs)
            val safeLastAt = maxOf(message.createdAtMs, conversation.lastMessageAtMs)

            val batch = db.batch()
            batch.set(msgRef, messageToMap(message))
            batch.update(
                convRef,
                mapOf(
                    "lastMessageId" to message.messageId,
                    "lastMessageSenderUid" to message.senderUid,
                    "lastMessageType" to message.messageType.name,
                    "lastMessageAtMs" to safeLastAt,
                    "lastMessageEncryptedPreview" to encryptedPreview,
                    "lastMessagePreviewKeyVersion" to previewKeyVersion,
                    "updatedAtMs" to safeConvUpdated
                )
            )
            batch.commit().await()
            Result.success(message)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun editMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        newEncryptedPayload: String,
        editedAtMs: Long,
        updatedEncryptedPreview: String?
    ): Result<Unit> {
        return try {
            val safeUpdated = maxOf(editedAtMs, message.updatedAtMs)
            val batch = db.batch()
            batch.update(
                messagesCol(conversation.conversationId).document(message.messageId),
                mapOf(
                    "encryptedPayload" to newEncryptedPayload,
                    "isEdited" to true,
                    "editedAtMs" to safeUpdated,
                    "updatedAtMs" to safeUpdated
                )
            )
            if (updatedEncryptedPreview != null && conversation.lastMessageId == message.messageId) {
                batch.update(
                    conversationDoc(conversation.conversationId),
                    mapOf(
                        "lastMessageEncryptedPreview" to updatedEncryptedPreview,
                        "lastMessagePreviewKeyVersion" to message.keyVersion,
                        "updatedAtMs" to maxOf(safeUpdated, conversation.updatedAtMs)
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun deleteMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        tombstoneCiphertext: String,
        deletedAtMs: Long,
        updatedEncryptedPreview: String?
    ): Result<Unit> {
        return try {
            val safeUpdated = maxOf(deletedAtMs, message.updatedAtMs)
            val batch = db.batch()
            batch.update(
                messagesCol(conversation.conversationId).document(message.messageId),
                mapOf(
                    "encryptedPayload" to tombstoneCiphertext,
                    "isDeleted" to true,
                    "deletedAtMs" to safeUpdated,
                    "isPinned" to false,
                    "pinnedByUid" to "",
                    "updatedAtMs" to safeUpdated
                )
            )
            val convUpdates = LinkedHashMap<String, Any>()
            if (conversation.pinnedMessageId == message.messageId) {
                convUpdates["pinnedMessageId"] = ""
            }
            if (updatedEncryptedPreview != null && conversation.lastMessageId == message.messageId) {
                convUpdates["lastMessageEncryptedPreview"] = updatedEncryptedPreview
                convUpdates["lastMessagePreviewKeyVersion"] = message.keyVersion
            }
            if (convUpdates.isNotEmpty()) {
                convUpdates["updatedAtMs"] = maxOf(safeUpdated, conversation.updatedAtMs)
                batch.update(conversationDoc(conversation.conversationId), convUpdates)
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun setMessagePinned(
        conversation: ChatConversation,
        message: ChatMessage,
        pinned: Boolean,
        actorUid: String,
        updatedAtMs: Long
    ): Result<Unit> {
        return try {
            val safeMsgUpdated = maxOf(updatedAtMs, message.updatedAtMs)
            val safeConvUpdated = maxOf(updatedAtMs, conversation.updatedAtMs)
            val batch = db.batch()
            batch.update(
                messagesCol(conversation.conversationId).document(message.messageId),
                mapOf(
                    "isPinned" to pinned,
                    "pinnedByUid" to if (pinned) actorUid else "",
                    "updatedAtMs" to safeMsgUpdated
                )
            )
            batch.update(
                conversationDoc(conversation.conversationId),
                mapOf(
                    "pinnedMessageId" to if (pinned) message.messageId else "",
                    "updatedAtMs" to safeConvUpdated
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun declinePaymentRequest(
        conversationId: String,
        message: ChatMessage,
        declinedAtMs: Long
    ): Result<Unit> {
        return try {
            val safeUpdated = maxOf(declinedAtMs, message.updatedAtMs)
            messagesCol(conversationId).document(message.messageId).update(
                mapOf(
                    "requestDeclined" to true,
                    "declinedAtMs" to safeUpdated,
                    "updatedAtMs" to safeUpdated
                )
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun markMessagesReceipt(
        conversationId: String,
        messages: List<ChatMessage>,
        deliveredAtMs: Long,
        readAtMs: Long
    ): Result<Unit> {
        if (messages.isEmpty()) return Result.success(Unit)
        return try {
            val batch = db.batch()
            var hasUpdates = false
            messages.take(25).forEach { msg ->
                val nextDelivered = maxOf(msg.deliveredAtMs, deliveredAtMs)
                val nextRead = maxOf(msg.readAtMs, readAtMs)
                if (nextDelivered > msg.deliveredAtMs || nextRead > msg.readAtMs) {
                    val safeUpdated = maxOf(msg.updatedAtMs, maxOf(nextDelivered, nextRead))
                    batch.update(
                        messagesCol(conversationId).document(msg.messageId),
                        mapOf(
                            "deliveredAtMs" to nextDelivered,
                            "readAtMs" to nextRead,
                            "updatedAtMs" to safeUpdated
                        )
                    )
                    hasUpdates = true
                }
            }
            if (hasUpdates) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun upsertParticipantState(
        conversationId: String,
        state: ConversationParticipantState
    ): Result<Unit> {
        return try {
            val data = mapOf(
                "uid" to state.uid,
                "lastReadAtMs" to state.lastReadAtMs,
                "lastDeliveredAtMs" to state.lastDeliveredAtMs,
                "isTyping" to state.isTyping,
                "typingUpdatedAtMs" to state.typingUpdatedAtMs,
                "muted" to state.muted,
                "updatedAtMs" to state.updatedAtMs
            )
            participantsCol(conversationId).document(state.uid).set(data).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun toggleMessageReaction(
        conversationId: String,
        message: ChatMessage,
        actorUid: String,
        emoji: String,
        updatedAtMs: Long
    ): Result<Unit> {
        return try {
            val safeUpdated = maxOf(updatedAtMs, message.updatedAtMs)
            val nextReactions = LinkedHashMap(message.reactions)
            val cleanEmoji = emoji.trim().take(8)
            if (cleanEmoji.isEmpty() || nextReactions[actorUid] == cleanEmoji) {
                nextReactions.remove(actorUid)
            } else {
                nextReactions[actorUid] = cleanEmoji
            }
            messagesCol(conversationId).document(message.messageId).update(
                mapOf(
                    "reactions" to nextReactions,
                    "updatedAtMs" to safeUpdated
                )
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun conversationToMap(c: ChatConversation): Map<String, Any> = mapOf(
        "conversationId" to c.conversationId,
        "participantUids" to c.participantUids,
        "keyVersion" to c.keyVersion,
        "wrappedKeys" to c.wrappedKeys,
        "keyHistory" to c.keyHistory,
        "pinnedMessageId" to c.pinnedMessageId.orEmpty(),
        "lastMessageId" to c.lastMessageId,
        "lastMessageSenderUid" to c.lastMessageSenderUid,
        "lastMessageType" to c.lastMessageType.name,
        "lastMessageAtMs" to c.lastMessageAtMs,
        "lastMessageEncryptedPreview" to c.lastMessageEncryptedPreview,
        "lastMessagePreviewKeyVersion" to c.lastMessagePreviewKeyVersion,
        "createdByUid" to c.createdByUid,
        "createdAtMs" to c.createdAtMs,
        "updatedAtMs" to c.updatedAtMs
    )

    private fun messageToMap(m: ChatMessage): Map<String, Any> = mapOf(
        "messageId" to m.messageId,
        "conversationId" to m.conversationId,
        "participantUids" to m.participantUids,
        "senderUid" to m.senderUid,
        "messageType" to m.messageType.name,
        "keyVersion" to m.keyVersion,
        "encryptedPayload" to m.encryptedPayload,
        "referenceId" to m.referenceId,
        "createdAtMs" to m.createdAtMs,
        "updatedAtMs" to m.updatedAtMs,
        "isEdited" to m.isEdited,
        "editedAtMs" to m.editedAtMs,
        "isDeleted" to m.isDeleted,
        "deletedAtMs" to m.deletedAtMs,
        "isPinned" to m.isPinned,
        "pinnedByUid" to m.pinnedByUid,
        "requestDeclined" to m.requestDeclined,
        "declinedAtMs" to m.declinedAtMs,
        "deliveredAtMs" to m.deliveredAtMs,
        "readAtMs" to m.readAtMs,
        "reactions" to m.reactions
    )

    private fun parsePublicKeyProfile(doc: DocumentSnapshot): UserChatPublicKeyProfile =
        UserChatPublicKeyProfile(
            uid = doc.getString("uid") ?: doc.id,
            publicKeyB64 = doc.getString("publicKeyB64").orEmpty(),
            keyId = doc.getString("keyId").orEmpty(),
            showOnlineStatus = doc.getBoolean("showOnlineStatus") ?: true,
            showLastSeen = doc.getBoolean("showLastSeen") ?: true,
            isOnline = doc.getBoolean("isOnline") ?: false,
            lastActiveAtMs = doc.getLong("lastActiveAtMs") ?: 0L,
            updatedAtMs = doc.getLong("updatedAtMs") ?: 0L,
            savedUpiId = doc.getString("savedUpiId").orEmpty()
        )

    @Suppress("UNCHECKED_CAST")
    private fun parseConversation(doc: DocumentSnapshot): ChatConversation? {
        val participants = (doc.get("participantUids") as? List<*>)
            ?.mapNotNull { it as? String }
            .orEmpty()
        if (participants.size != 2) return null

        val rawWrapped = (doc.get("wrappedKeys") as? Map<*, *>).orEmpty()
        val wrappedKeys = LinkedHashMap<String, String>()
        rawWrapped.forEach { (k, v) ->
            val ks = k as? String
            val vs = v as? String
            if (!ks.isNullOrBlank() && !vs.isNullOrBlank()) {
                wrappedKeys[ks] = vs
            }
        }

        val rawHistory = (doc.get("keyHistory") as? Map<*, *>).orEmpty()
        val keyHistory = LinkedHashMap<String, Map<String, String>>()
        rawHistory.forEach { (verKey, verVal) ->
            val verStr = verKey as? String ?: return@forEach
            val innerMap = (verVal as? Map<*, *>) ?: return@forEach
            val parsedInner = LinkedHashMap<String, String>()
            innerMap.forEach { (u, env) ->
                val us = u as? String
                val es = env as? String
                if (!us.isNullOrBlank() && !es.isNullOrBlank()) {
                    parsedInner[us] = es
                }
            }
            if (parsedInner.isNotEmpty()) {
                keyHistory[verStr] = parsedInner
            }
        }

        return ChatConversation(
            conversationId = doc.getString("conversationId") ?: doc.id,
            participantUids = participants,
            keyVersion = (doc.getLong("keyVersion") ?: 1L).toInt().coerceAtLeast(1),
            wrappedKeys = wrappedKeys,
            keyHistory = keyHistory,
            pinnedMessageId = doc.getString("pinnedMessageId").orEmpty().ifBlank { null },
            lastMessageId = doc.getString("lastMessageId").orEmpty(),
            lastMessageSenderUid = doc.getString("lastMessageSenderUid").orEmpty(),
            lastMessageType = ChatMessageType.fromRaw(doc.getString("lastMessageType")),
            lastMessageAtMs = doc.getLong("lastMessageAtMs") ?: 0L,
            lastMessageEncryptedPreview = doc.getString("lastMessageEncryptedPreview").orEmpty(),
            lastMessagePreviewKeyVersion = (doc.getLong("lastMessagePreviewKeyVersion") ?: 1L).toInt().coerceAtLeast(1),
            createdByUid = doc.getString("createdByUid").orEmpty(),
            createdAtMs = doc.getLong("createdAtMs") ?: 0L,
            updatedAtMs = doc.getLong("updatedAtMs") ?: 0L,
            isFromCache = doc.metadata.isFromCache,
            hasPendingWrites = doc.metadata.hasPendingWrites()
        )
    }

    private fun parseParticipantState(doc: DocumentSnapshot): ConversationParticipantState =
        ConversationParticipantState(
            uid = doc.getString("uid") ?: doc.id,
            lastReadAtMs = doc.getLong("lastReadAtMs") ?: 0L,
            lastDeliveredAtMs = doc.getLong("lastDeliveredAtMs") ?: 0L,
            isTyping = doc.getBoolean("isTyping") ?: false,
            typingUpdatedAtMs = doc.getLong("typingUpdatedAtMs") ?: 0L,
            muted = doc.getBoolean("muted") ?: false,
            updatedAtMs = doc.getLong("updatedAtMs") ?: 0L
        )

    private fun parseMessage(doc: DocumentSnapshot): ChatMessage? {
        val participants = (doc.get("participantUids") as? List<*>)
            ?.mapNotNull { it as? String }
            .orEmpty()
        return ChatMessage(
            messageId = doc.getString("messageId") ?: doc.id,
            conversationId = doc.getString("conversationId").orEmpty(),
            participantUids = participants,
            senderUid = doc.getString("senderUid").orEmpty(),
            messageType = ChatMessageType.fromRaw(doc.getString("messageType")),
            keyVersion = (doc.getLong("keyVersion") ?: 1L).toInt().coerceAtLeast(1),
            encryptedPayload = doc.getString("encryptedPayload").orEmpty(),
            referenceId = doc.getString("referenceId").orEmpty(),
            createdAtMs = doc.getLong("createdAtMs") ?: 0L,
            updatedAtMs = doc.getLong("updatedAtMs") ?: 0L,
            isEdited = doc.getBoolean("isEdited") ?: false,
            editedAtMs = doc.getLong("editedAtMs") ?: 0L,
            isDeleted = doc.getBoolean("isDeleted") ?: false,
            deletedAtMs = doc.getLong("deletedAtMs") ?: 0L,
            isPinned = doc.getBoolean("isPinned") ?: false,
            pinnedByUid = doc.getString("pinnedByUid").orEmpty(),
            requestDeclined = doc.getBoolean("requestDeclined") ?: false,
            declinedAtMs = doc.getLong("declinedAtMs") ?: 0L,
            deliveredAtMs = doc.getLong("deliveredAtMs") ?: 0L,
            readAtMs = doc.getLong("readAtMs") ?: 0L,
            reactions = (doc.get("reactions") as? Map<*, *>)
                ?.entries
                ?.mapNotNull { (k, v) -> if (k is String && v is String && v.isNotBlank()) k to v else null }
                ?.toMap()
                .orEmpty(),
            isFromCache = doc.metadata.isFromCache,
            hasPendingWrites = doc.metadata.hasPendingWrites()
        )
    }
}
