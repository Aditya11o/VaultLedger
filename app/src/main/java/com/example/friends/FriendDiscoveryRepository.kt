package com.example.friends

import android.content.Context
import com.example.data.VaultSyncException
import com.example.firebase.FirestoreErrorHandler
import com.example.firebase.FirestoreOperation
import com.example.firebase.FirestoreProvider
import com.example.firebase.SyncRetryPolicy
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.firebase.resilientSyncFlow
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Computes monotonic timestamps resilient to backward client device clock skew so Firestore rules
 * enforcing `updatedAtMs >= createdAtMs` and monotonic ordering never fail on skewed clocks.
 */
object DiscoveryClockHelper {
    fun computeSafeDirectoryUpdatedAtMs(clientNowMs: Long, existingUpdatedAtMs: Long?): Long {
        val base = maxOf(1L, clientNowMs)
        val prev = existingUpdatedAtMs ?: 0L
        return maxOf(base, prev + 1L)
    }

    fun computeSafeUserProfileUpdatedAtMs(
        clientNowMs: Long,
        existingCreatedAtMs: Long?,
        existingUpdatedAtMs: Long?
    ): Long {
        val base = maxOf(1L, clientNowMs)
        val created = existingCreatedAtMs ?: 0L
        val prev = existingUpdatedAtMs ?: 0L
        return maxOf(base, created, prev + 1L)
    }
}

/**
 * Manages opt-in registered user discovery backed by the authoritative 2-document model:
 * `/user_directory/{uid}` (authoritative profile & privacy toggle) and `/usernames/{handle}`
 * (unique handle ownership claim). Never writes duplicated discovery flags to `/users/{uid}`.
 */
class FriendDiscoveryRepository(
    context: Context,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : FriendDiscoveryDataSource {

    private val db: FirebaseFirestore = FirestoreProvider.getInstance(context)

    private fun directoryCol() = db.collection("user_directory")
    private fun usernamesCol() = db.collection("usernames")
    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun resolveVerifiedEmail(fallbackEmail: String = ""): String {
        val tokenEmail = runCatching { FirebaseAuth.getInstance().currentUser?.email }.getOrNull()
        val chosen = tokenEmail?.trim()?.takeIf { it.isNotBlank() } ?: fallbackEmail.trim()
        return EmailSearchHelper.normalizeEmail(chosen)
    }

    override suspend fun ensureDirectoryProfileInitialized(
        uid: String,
        displayName: String,
        email: String
    ): Result<PublicUserProfile?> = try {
        val cleanName = displayName.trim().ifBlank { "Vault Member" }.take(80)
        val normalizedName = PhoneNumberNormalizer.normalizeDisplayName(cleanName)
        val normalizedEmail = resolveVerifiedEmail(email)
        val dirRef = directoryCol().document(uid)

        val profile = db.runTransaction { tx ->
            val dirSnap = tx.get(dirRef)
            val clientNow = System.currentTimeMillis()
            val safeUpdatedAtMs = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
                clientNowMs = clientNow,
                existingUpdatedAtMs = dirSnap.getLong("updatedAtMs")
            )

            if (!dirSnap.exists()) {
                val directoryData = buildMap<String, Any> {
                    put("uid", uid)
                    put("displayName", cleanName)
                    put("normalizedDisplayName", normalizedName)
                    if (normalizedEmail.isNotBlank()) {
                        put("email", normalizedEmail)
                        put("normalizedEmail", normalizedEmail)
                    }
                    put("discoverabilityEnabled", true)
                    put("updatedAtMs", safeUpdatedAtMs)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                tx.set(dirRef, directoryData)
                PublicUserProfile(
                    uid = uid,
                    displayName = cleanName,
                    normalizedDisplayName = normalizedName,
                    discoverabilityEnabled = true,
                    updatedAtMs = safeUpdatedAtMs,
                    email = normalizedEmail,
                    normalizedEmail = normalizedEmail
                )
            } else {
                val existing = dirSnap.toPublicUserProfile()
                val existingEmail = EmailSearchHelper.normalizeEmail(existing.normalizedEmail.ifBlank { existing.email })
                val needsEmailBackfill = normalizedEmail.isNotBlank() && existingEmail != normalizedEmail
                val needsNameBackfill = existing.displayName.isBlank() || existing.normalizedDisplayName.isBlank()
                if (!needsEmailBackfill && !needsNameBackfill) {
                    existing
                } else {
                    val effectiveName = existing.displayName.ifBlank { cleanName }.take(80)
                    val effectiveNormName = PhoneNumberNormalizer.normalizeDisplayName(effectiveName)
                    val existingUsername = existing.username?.takeIf { UsernameValidator.isValid(it) }
                    val updatedData = buildMap<String, Any> {
                        put("uid", uid)
                        put("displayName", effectiveName)
                        put("normalizedDisplayName", effectiveNormName)
                        if (existingUsername != null) {
                            put("username", existingUsername)
                        }
                        if (normalizedEmail.isNotBlank()) {
                            put("email", normalizedEmail)
                            put("normalizedEmail", normalizedEmail)
                        }
                        put("discoverabilityEnabled", existing.discoverabilityEnabled)
                        put("updatedAtMs", safeUpdatedAtMs)
                        put("updatedAt", FieldValue.serverTimestamp())
                    }
                    tx.set(dirRef, updatedData)
                    existing.copy(
                        displayName = effectiveName,
                        normalizedDisplayName = effectiveNormName,
                        email = normalizedEmail.ifBlank { existing.email },
                        normalizedEmail = normalizedEmail.ifBlank { existing.normalizedEmail },
                        updatedAtMs = safeUpdatedAtMs
                    )
                }
            }
        }.await()

        Result.success(profile)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "user_directory/$uid",
                    expectedUid = uid,
                    streamName = "directory_init"
                ).userMessage,
                e
            )
        )
    }

    override fun observeMyDirectoryProfileWithSync(uid: String): Flow<SyncStreamEvent<PublicUserProfile?>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "READ user_directory/{uid}",
            onPermissionRecovery = {
                ensureAuthAndAppCheckReady(
                    expectedUid = uid,
                    forceRefreshIdToken = true,
                    forceRefreshAppCheck = true
                ).isAuthReady
            },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.READ,
                    path = "user_directory/$uid",
                    expectedUid = uid,
                    streamName = "directory"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = directoryCol().document(uid)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snap == null) return@addSnapshotListener
                        val profile = if (snap.exists()) snap.toPublicUserProfile() else null
                        trySend(
                            SyncSnapshot(
                                data = profile,
                                isFromCache = snap.metadata.isFromCache,
                                hasPendingWrites = snap.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

    override suspend fun updateDiscoverySettings(
        uid: String,
        displayName: String,
        discoverabilityEnabled: Boolean,
        phoneDiscoverabilityEnabled: Boolean,
        phoneVerified: Boolean,
        phoneLast4: String?
    ): Result<DiscoveryUpdateResult> = try {
        val cleanName = displayName.trim().ifBlank { "Vault Member" }.take(80)
        val normalizedName = PhoneNumberNormalizer.normalizeDisplayName(cleanName)
        val dirRef = directoryCol().document(uid)

        val profile = db.runTransaction { tx ->
            val dirSnap = tx.get(dirRef)
            val existingUsername = dirSnap.getString("username")?.takeIf { UsernameValidator.isValid(it) }
            val usernameRef = existingUsername?.let { usernamesCol().document(it) }
            val usernameSnap = usernameRef?.let { tx.get(it) }

            val clientNow = System.currentTimeMillis()
            val safeDirUpdatedAtMs = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
                clientNowMs = clientNow,
                existingUpdatedAtMs = dirSnap.getLong("updatedAtMs")
            )

            val normalizedEmail = resolveVerifiedEmail(
                dirSnap.getString("normalizedEmail") ?: dirSnap.getString("email").orEmpty()
            )
            val directoryData = buildMap<String, Any> {
                put("uid", uid)
                put("displayName", cleanName)
                put("normalizedDisplayName", normalizedName)
                if (existingUsername != null && usernameSnap?.exists() == true && usernameSnap.getString("uid") == uid) {
                    put("username", existingUsername)
                }
                if (normalizedEmail.isNotBlank()) {
                    put("email", normalizedEmail)
                    put("normalizedEmail", normalizedEmail)
                }
                put("discoverabilityEnabled", discoverabilityEnabled)
                put("updatedAtMs", safeDirUpdatedAtMs)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            tx.set(dirRef, directoryData)

            // Keep /usernames/{handle}.discoverabilityEnabled atomically aligned with /user_directory/{uid}
            if (existingUsername != null && usernameRef != null && usernameSnap != null &&
                usernameSnap.exists() && usernameSnap.getString("uid") == uid
            ) {
                val claimUpdatedAt = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
                    clientNowMs = safeDirUpdatedAtMs,
                    existingUpdatedAtMs = usernameSnap.getLong("updatedAtMs")
                )
                tx.update(
                    usernameRef,
                    mapOf(
                        "discoverabilityEnabled" to discoverabilityEnabled,
                        "updatedAtMs" to claimUpdatedAt
                    )
                )
            }

            PublicUserProfile(
                uid = uid,
                displayName = cleanName,
                normalizedDisplayName = normalizedName,
                discoverabilityEnabled = discoverabilityEnabled,
                phoneDiscoverabilityEnabled = false,
                phoneVerified = false,
                updatedAtMs = safeDirUpdatedAtMs,
                username = if (usernameSnap?.exists() == true && usernameSnap.getString("uid") == uid) existingUsername else null,
                email = normalizedEmail,
                normalizedEmail = normalizedEmail
            )
        }.await()

        Result.success(DiscoveryUpdateResult(profile = profile, phoneIndexWarning = null))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "user_directory/$uid",
                    expectedUid = uid,
                    streamName = "directory"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun checkUsernameAvailability(rawUsername: String): Result<Boolean> = try {
        val validationError = UsernameValidator.validate(rawUsername)
        if (validationError != null) {
            Result.failure(IllegalArgumentException(validationError))
        } else {
            val normalized = UsernameValidator.normalize(rawUsername)
            val snap = usernamesCol().document(normalized).get().await()
            Result.success(!snap.exists())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        // Private claims owned by another user return PERMISSION_DENIED on get -> unavailable
        val message = e.message.orEmpty()
        if (message.contains("PERMISSION_DENIED", ignoreCase = true)) {
            Result.success(false)
        } else {
            Result.failure(
                VaultSyncException(
                    FirestoreErrorHandler.handle(e, FirestoreOperation.READ, "usernames/$rawUsername"),
                    e
                )
            )
        }
    }

    override suspend fun claimOrRenameUsername(
        uid: String,
        displayName: String,
        rawUsername: String,
        discoverabilityEnabled: Boolean
    ): Result<PublicUserProfile> = try {
        val validationError = UsernameValidator.validate(rawUsername)
        require(validationError == null) { validationError ?: "Invalid username." }
        val normalized = UsernameValidator.normalize(rawUsername)
        val cleanName = displayName.trim().ifBlank { "Vault Member" }.take(80)
        val normalizedName = PhoneNumberNormalizer.normalizeDisplayName(cleanName)

        val dirRef = directoryCol().document(uid)
        val newUsernameRef = usernamesCol().document(normalized)

        val profile = db.runTransaction { tx ->
            val dirSnap = tx.get(dirRef)
            val newUsernameSnap = tx.get(newUsernameRef)
            val existingUsername = dirSnap.getString("username")?.takeIf { it.isNotBlank() }
            val oldUsernameRef = existingUsername
                ?.takeIf { it != normalized }
                ?.let { usernamesCol().document(it) }
            val oldUsernameSnap = oldUsernameRef?.let { tx.get(it) }

            if (newUsernameSnap.exists() && newUsernameSnap.getString("uid") != uid) {
                throw IllegalStateException("Username @$normalized is already taken.")
            }

            val clientNow = System.currentTimeMillis()
            val safeDirUpdatedAtMs = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
                clientNowMs = clientNow,
                existingUpdatedAtMs = dirSnap.getLong("updatedAtMs")
            )

            // Release previous handle atomically when renaming
            if (oldUsernameRef != null && oldUsernameSnap != null &&
                oldUsernameSnap.exists() && oldUsernameSnap.getString("uid") == uid
            ) {
                tx.delete(oldUsernameRef)
            }

            if (newUsernameSnap.exists() && newUsernameSnap.getString("uid") == uid) {
                val safeClaimUpdated = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
                    clientNowMs = safeDirUpdatedAtMs,
                    existingUpdatedAtMs = newUsernameSnap.getLong("updatedAtMs")
                )
                tx.update(
                    newUsernameRef,
                    mapOf(
                        "discoverabilityEnabled" to discoverabilityEnabled,
                        "updatedAtMs" to safeClaimUpdated
                    )
                )
            } else {
                tx.set(
                    newUsernameRef,
                    mapOf(
                        "uid" to uid,
                        "discoverabilityEnabled" to discoverabilityEnabled,
                        "createdAtMs" to safeDirUpdatedAtMs,
                        "updatedAtMs" to safeDirUpdatedAtMs
                    )
                )
            }

            val normalizedEmail = resolveVerifiedEmail(
                dirSnap.getString("normalizedEmail") ?: dirSnap.getString("email").orEmpty()
            )
            val updatedDirData = buildMap<String, Any> {
                put("uid", uid)
                put("displayName", cleanName)
                put("normalizedDisplayName", normalizedName)
                put("username", normalized)
                if (normalizedEmail.isNotBlank()) {
                    put("email", normalizedEmail)
                    put("normalizedEmail", normalizedEmail)
                }
                put("discoverabilityEnabled", discoverabilityEnabled)
                put("updatedAtMs", safeDirUpdatedAtMs)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            tx.set(dirRef, updatedDirData)

            PublicUserProfile(
                uid = uid,
                displayName = cleanName,
                normalizedDisplayName = normalizedName,
                discoverabilityEnabled = discoverabilityEnabled,
                phoneDiscoverabilityEnabled = false,
                phoneVerified = false,
                updatedAtMs = safeDirUpdatedAtMs,
                username = normalized,
                email = normalizedEmail,
                normalizedEmail = normalizedEmail
            )
        }.await()

        Result.success(profile)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: IllegalStateException) {
        Result.failure(e)
    } catch (e: FirebaseFirestoreException) {
        if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            val normalized = UsernameValidator.normalize(rawUsername)
            // When another user owns @handle with discoverabilityEnabled == false, Firestore rules
            // deny reading /usernames/{handle} inside the transaction. Surface a clear taken message.
            val diag = FirestoreErrorHandler.handleWithDiagnostics(
                throwable = e,
                operation = FirestoreOperation.WRITE,
                path = "usernames/$normalized",
                expectedUid = uid,
                streamName = "username_claim"
            )
            if (diag.context.uidMatchesExpected) {
                return Result.failure(
                    IllegalStateException("Username @$normalized is already taken.")
                )
            }
            return Result.failure(VaultSyncException(diag.userMessage, e))
        }
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "usernames/$rawUsername",
                    expectedUid = uid,
                    streamName = "username_claim"
                ).userMessage,
                e
            )
        )
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "usernames/$rawUsername",
                    expectedUid = uid,
                    streamName = "username_claim"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun releaseUsername(uid: String): Result<PublicUserProfile> = try {
        val dirRef = directoryCol().document(uid)
        val profile = db.runTransaction { tx ->
            val dirSnap = tx.get(dirRef)
            require(dirSnap.exists()) { "Directory profile does not exist." }
            val existing = dirSnap.toPublicUserProfile()
            val existingUsername = existing.username?.takeIf { it.isNotBlank() }
            val usernameRef = existingUsername?.let { usernamesCol().document(it) }
            val usernameSnap = usernameRef?.let { tx.get(it) }

            val safeUpdatedAtMs = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
                clientNowMs = System.currentTimeMillis(),
                existingUpdatedAtMs = existing.updatedAtMs
            )

            if (usernameRef != null && usernameSnap != null &&
                usernameSnap.exists() && usernameSnap.getString("uid") == uid
            ) {
                tx.delete(usernameRef)
            }

            val normalizedEmail = resolveVerifiedEmail(
                existing.normalizedEmail.ifBlank { existing.email }
            )
            val releasedDirData = buildMap<String, Any> {
                put("uid", uid)
                put("displayName", existing.displayName.ifBlank { "Vault Member" })
                put(
                    "normalizedDisplayName",
                    existing.normalizedDisplayName.ifBlank {
                        PhoneNumberNormalizer.normalizeDisplayName(existing.displayName.ifBlank { "Vault Member" })
                    }
                )
                if (normalizedEmail.isNotBlank()) {
                    put("email", normalizedEmail)
                    put("normalizedEmail", normalizedEmail)
                }
                put("discoverabilityEnabled", existing.discoverabilityEnabled)
                put("updatedAtMs", safeUpdatedAtMs)
                put("updatedAt", FieldValue.serverTimestamp())
            }
            tx.set(dirRef, releasedDirData)

            existing.copy(
                username = null,
                email = normalizedEmail,
                normalizedEmail = normalizedEmail,
                updatedAtMs = safeUpdatedAtMs
            )
        }.await()

        Result.success(profile)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handle(e, FirestoreOperation.DELETE, "user_directory/$uid"),
                e
            )
        )
    }

    override suspend fun searchByUsername(
        rawUsername: String,
        excludeUid: String
    ): Result<PublicUserProfile?> = try {
        val normalized = UsernameValidator.normalize(rawUsername)
        if (!UsernameValidator.isValid(normalized)) {
            Result.success(null)
        } else {
            val claimSnap = usernamesCol().document(normalized).get().await()
            if (!claimSnap.exists() || claimSnap.getBoolean("discoverabilityEnabled") != true) {
                Result.success(null)
            } else {
                val targetUid = claimSnap.getString("uid").orEmpty()
                if (targetUid.isBlank() || targetUid == excludeUid) {
                    Result.success(null)
                } else {
                    val dirSnap = directoryCol().document(targetUid).get().await()
                    val profile = dirSnap.takeIf { it.exists() }?.toPublicUserProfile()
                    if (profile != null && profile.discoverabilityEnabled) {
                        Result.success(profile)
                    } else {
                        Result.success(null)
                    }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        val message = e.message.orEmpty()
        if (message.contains("PERMISSION_DENIED", ignoreCase = true)) {
            // Non-discoverable handle behaves identically to not found
            Result.success(null)
        } else {
            Result.failure(
                VaultSyncException(
                    FirestoreErrorHandler.handle(e, FirestoreOperation.READ, "usernames/$rawUsername"),
                    e
                )
            )
        }
    }

    override suspend fun cleanupAccountDirectoryAndUsername(uid: String): Result<Unit> = try {
        val userRef = userDoc(uid)
        val dirRef = directoryCol().document(uid)
        db.runTransaction { tx ->
            val userSnap = tx.get(userRef)
            val dirSnap = tx.get(dirRef)
            val existingUsername = dirSnap.getString("username")?.takeIf { it.isNotBlank() }
            val usernameRef = existingUsername?.let { usernamesCol().document(it) }
            val usernameSnap = usernameRef?.let { tx.get(it) }

            if (usernameRef != null && usernameSnap != null &&
                usernameSnap.exists() && usernameSnap.getString("uid") == uid
            ) {
                tx.delete(usernameRef)
            }
            if (dirSnap.exists()) {
                tx.delete(dirRef)
            }
            if (userSnap.exists()) {
                tx.delete(userRef)
            }
            null
        }.await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handle(e, FirestoreOperation.DELETE, "users/$uid"),
                e
            )
        )
    }

    override suspend fun getDirectoryProfileByUid(
        uid: String
    ): Result<PublicUserProfile?> {
        val cleanUid = uid.trim()
        if (cleanUid.isBlank()) return Result.success(null)
        return try {
            val snap = directoryCol().document(cleanUid).get().await()
            if (snap.exists()) {
                Result.success(snap.toPublicUserProfile())
            } else {
                Result.success(null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseFirestoreException) {
            // Respect privacy: if the user disabled discoverability, Firestore returns PERMISSION_DENIED.
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                e.code == FirebaseFirestoreException.Code.NOT_FOUND
            ) {
                Result.success(null)
            } else {
                Result.failure(
                    VaultSyncException(
                        FirestoreErrorHandler.handleWithDiagnostics(
                            throwable = e,
                            operation = FirestoreOperation.READ,
                            path = "user_directory/$cleanUid",
                            expectedUid = cleanUid,
                            streamName = "directory_profile_hydrate"
                        ).userMessage,
                        e
                    )
                )
            }
        } catch (e: Throwable) {
            Result.failure(
                VaultSyncException(
                    FirestoreErrorHandler.handle(e, FirestoreOperation.READ, "user_directory/$cleanUid"),
                    e
                )
            )
        }
    }

    override suspend fun searchByEmail(
        rawEmail: String,
        excludeUid: String
    ): Result<List<PublicUserProfile>> = try {
        val normalizedEmail = EmailSearchHelper.normalizeEmail(rawEmail)
        if (!EmailSearchHelper.isValidEmail(normalizedEmail)) {
            Result.success(emptyList())
        } else {
            // Two single-field equalities use Firestore's automatic single-field index merge
            // (zero composite index required) and satisfy allow list discovery rules.
            val snaps = directoryCol()
                .whereEqualTo("discoverabilityEnabled", true)
                .whereEqualTo("normalizedEmail", normalizedEmail)
                .limit(5)
                .get()
                .await()

            val results = snaps.documents
                .map { it.toPublicUserProfile() }
                .filter { it.uid.isNotBlank() && it.uid != excludeUid && it.discoverabilityEnabled }
                .distinctBy { it.uid }
            Result.success(results)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.LIST,
                    path = "user_directory",
                    expectedUid = excludeUid,
                    streamName = "directory_email_search"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun searchByDisplayName(
        query: String,
        excludeUid: String
    ): Result<List<PublicUserProfile>> = try {
        val trimmed = query.trim()
        val normalizedQuery = PhoneNumberNormalizer.normalizeDisplayName(trimmed)
        val normalizedEmailQuery = EmailSearchHelper.normalizeEmail(trimmed)
        if (normalizedQuery.length < MIN_NAME_SEARCH_LENGTH && normalizedEmailQuery.length < MIN_NAME_SEARCH_LENGTH) {
            Result.success(emptyList())
        } else {
            // Single-field equality query avoids requiring any composite index in Production Firestore
            // and supports case-insensitive prefix + substring matching on display name or email.
            val snaps = directoryCol()
                .whereEqualTo("discoverabilityEnabled", true)
                .limit(MAX_DIRECTORY_SCAN)
                .get()
                .await()

            val matched = snaps.documents
                .asSequence()
                .map { it.toPublicUserProfile() }
                .filter { profile ->
                    profile.uid.isNotBlank() &&
                        profile.uid != excludeUid &&
                        profile.discoverabilityEnabled &&
                        matchesDirectoryQuery(profile, trimmed, normalizedQuery, normalizedEmailQuery)
                }
                .distinctBy { it.uid }
                .sortedWith(
                    compareByDescending<PublicUserProfile> {
                        it.normalizedDisplayName.startsWith(normalizedQuery) ||
                            it.normalizedEmail == normalizedEmailQuery
                    }.thenBy { it.normalizedDisplayName }
                )
                .take(MAX_SEARCH_RESULTS.toInt())
                .toList()

            Result.success(matched)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.LIST,
                    path = "user_directory",
                    expectedUid = excludeUid,
                    streamName = "directory_search"
                ).userMessage,
                e
            )
        )
    }

    private fun matchesDirectoryQuery(
        profile: PublicUserProfile,
        rawTrimmed: String,
        normalizedNameQuery: String,
        normalizedEmailQuery: String
    ): Boolean {
        val nameMatch = normalizedNameQuery.isNotBlank() && (
            profile.normalizedDisplayName.contains(normalizedNameQuery) ||
                profile.displayName.contains(rawTrimmed, ignoreCase = true)
            )
        val emailMatch = normalizedEmailQuery.isNotBlank() &&
            profile.normalizedEmail.isNotBlank() &&
            profile.normalizedEmail.contains(normalizedEmailQuery)
        val usernameMatch = !profile.username.isNullOrBlank() &&
            profile.username.contains(rawTrimmed.removePrefix("@"), ignoreCase = true)
        return nameMatch || emailMatch || usernameMatch
    }

    companion object {
        const val MIN_NAME_SEARCH_LENGTH = 2
        const val MAX_SEARCH_RESULTS = 20L
        const val MAX_DIRECTORY_SCAN = 150L
    }
}

private fun DocumentSnapshot.toPublicUserProfile(): PublicUserProfile = PublicUserProfile(
    uid = getString("uid") ?: id,
    displayName = getString("displayName") ?: "Vault Member",
    normalizedDisplayName = getString("normalizedDisplayName") ?: "",
    discoverabilityEnabled = getBoolean("discoverabilityEnabled") ?: false,
    phoneDiscoverabilityEnabled = getBoolean("phoneDiscoverabilityEnabled") ?: false,
    phoneVerified = getBoolean("phoneVerified") ?: false,
    updatedAtMs = getLong("updatedAtMs") ?: 0L,
    username = getString("username"),
    email = getString("email") ?: "",
    normalizedEmail = getString("normalizedEmail") ?: EmailSearchHelper.normalizeEmail(getString("email"))
)
