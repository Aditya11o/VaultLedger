package com.example.friends

import android.content.Context
import com.example.R
import com.example.data.VaultSyncException
import com.example.firebase.FirestoreErrorHandler
import com.example.firebase.FirestoreOperation
import com.example.firebase.SyncRetryPolicy
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.firebase.resilientSyncFlow
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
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
 * Manages opt-in registered user discovery backed by `/user_directory/{uid}` (name search)
 * and server-controlled HMAC-SHA256 Cloud Functions (verified mobile search).
 */
class FriendDiscoveryRepository(
    context: Context,
    private val phoneLookupService: PhoneLookupService = FirebasePhoneLookupBackendClient(),
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : FriendDiscoveryDataSource {

    private val databaseId: String = context.getString(R.string.firestore_database_id)
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)

    private fun directoryCol() = db.collection("user_directory")
    private fun userDoc(uid: String) = db.collection("users").document(uid)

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
        val effectivePhoneDiscoverable = discoverabilityEnabled && phoneVerified && phoneDiscoverabilityEnabled
        val dirRef = directoryCol().document(uid)
        val userRef = userDoc(uid)

        val (profile, hadPriorVerifiedOrPhoneDiscovery) = db.runTransaction { tx ->
            val dirSnap = tx.get(dirRef)
            val userSnap = tx.get(userRef)
            val clientNow = System.currentTimeMillis()

            val prevPhoneFlag = dirSnap.exists() && (
                dirSnap.getBoolean("phoneVerified") == true ||
                    dirSnap.getBoolean("phoneDiscoverabilityEnabled") == true
                )

            val safeDirUpdatedAtMs = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
                clientNowMs = clientNow,
                existingUpdatedAtMs = dirSnap.getLong("updatedAtMs")
            )

            val directoryData = mapOf(
                "uid" to uid,
                "displayName" to cleanName,
                "normalizedDisplayName" to normalizedName,
                "discoverabilityEnabled" to discoverabilityEnabled,
                "phoneDiscoverabilityEnabled" to effectivePhoneDiscoverable,
                "phoneVerified" to phoneVerified,
                "updatedAtMs" to safeDirUpdatedAtMs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            tx.set(dirRef, directoryData)

            // Only update /users/{uid} if the profile document already exists so we never
            // attempt to create an incomplete/invalid /users/{uid} document or fail on skewed clocks.
            if (userSnap.exists()) {
                val safeUserUpdatedAtMs = DiscoveryClockHelper.computeSafeUserProfileUpdatedAtMs(
                    clientNowMs = clientNow,
                    existingCreatedAtMs = userSnap.getLong("createdAtMs"),
                    existingUpdatedAtMs = userSnap.getLong("updatedAtMs")
                )
                val userProfileUpdates = buildMap<String, Any> {
                    put("discoverabilityEnabled", discoverabilityEnabled)
                    put("phoneDiscoverabilityEnabled", effectivePhoneDiscoverable)
                    put("phoneVerified", phoneVerified)
                    if (phoneVerified && !phoneLast4.isNullOrBlank()) {
                        put("phoneLast4", phoneLast4.take(4))
                    } else if (!phoneVerified) {
                        put("phoneLast4", FieldValue.delete())
                    }
                    put("updatedAtMs", safeUserUpdatedAtMs)
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                tx.update(userRef, userProfileUpdates)
            }

            val updatedProfile = PublicUserProfile(
                uid = uid,
                displayName = cleanName,
                normalizedDisplayName = normalizedName,
                discoverabilityEnabled = discoverabilityEnabled,
                phoneDiscoverabilityEnabled = effectivePhoneDiscoverable,
                phoneVerified = phoneVerified,
                updatedAtMs = safeDirUpdatedAtMs
            )
            updatedProfile to prevPhoneFlag
        }.await()

        var phoneIndexWarning: String? = null
        if (phoneVerified || hadPriorVerifiedOrPhoneDiscovery) {
            val syncRes = phoneLookupService.syncVerifiedPhoneIndex(
                phoneDiscoverabilityEnabled = effectivePhoneDiscoverable,
                displayName = cleanName
            )
            if (syncRes.isFailure) {
                phoneIndexWarning = syncRes.exceptionOrNull()?.localizedMessage
            }
        }

        Result.success(DiscoveryUpdateResult(profile = profile, phoneIndexWarning = phoneIndexWarning))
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

    override suspend fun searchByDisplayName(
        query: String,
        excludeUid: String
    ): Result<List<PublicUserProfile>> = try {
        val normalizedPrefix = PhoneNumberNormalizer.normalizeDisplayName(query)
        if (normalizedPrefix.length < MIN_NAME_SEARCH_LENGTH) {
            Result.success(emptyList())
        } else {
            val upperBound = "$normalizedPrefix\uf8ff"
            val snaps = directoryCol()
                .whereEqualTo("discoverabilityEnabled", true)
                .whereGreaterThanOrEqualTo("normalizedDisplayName", normalizedPrefix)
                .whereLessThanOrEqualTo("normalizedDisplayName", upperBound)
                .orderBy("normalizedDisplayName")
                .limit(MAX_SEARCH_RESULTS)
                .get()
                .await()

            val deduped = linkedMapOf<String, PublicUserProfile>()
            snaps.documents.forEach { doc ->
                val profile = doc.toPublicUserProfile()
                if (profile.uid.isNotBlank() &&
                    profile.uid != excludeUid &&
                    profile.discoverabilityEnabled
                ) {
                    deduped[profile.uid] = profile
                }
            }
            Result.success(deduped.values.toList())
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

    override suspend fun searchByVerifiedPhone(e164Phone: String): PhoneLookupResult {
        return phoneLookupService.lookupByVerifiedPhone(e164Phone)
    }

    companion object {
        const val MIN_NAME_SEARCH_LENGTH = 2
        const val MAX_SEARCH_RESULTS = 20L
    }
}

private fun DocumentSnapshot.toPublicUserProfile(): PublicUserProfile = PublicUserProfile(
    uid = getString("uid") ?: id,
    displayName = getString("displayName") ?: "Vault Member",
    normalizedDisplayName = getString("normalizedDisplayName") ?: "",
    discoverabilityEnabled = getBoolean("discoverabilityEnabled") ?: false,
    phoneDiscoverabilityEnabled = getBoolean("phoneDiscoverabilityEnabled") ?: false,
    phoneVerified = getBoolean("phoneVerified") ?: false,
    updatedAtMs = getLong("updatedAtMs") ?: 0L
)
