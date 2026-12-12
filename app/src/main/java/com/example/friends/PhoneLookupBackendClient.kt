package com.example.friends

import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Abstraction for server-controlled HMAC-SHA256 verified mobile discovery and index sync.
 * No client-side SHA-256 fallback or embedded HMAC pepper is permitted.
 */
interface PhoneLookupService {
    suspend fun lookupByVerifiedPhone(e164Phone: String): PhoneLookupResult
    suspend fun syncVerifiedPhoneIndex(
        phoneDiscoverabilityEnabled: Boolean,
        displayName: String
    ): Result<Unit>
}

/**
 * Calls Firebase Cloud Functions v2 HTTPS Callable endpoints (`lookupUserByVerifiedPhone`
 * and `syncVerifiedPhoneIndex`) directly with Firebase Auth ID token + App Check token.
 *
 * If Cloud Functions are not yet deployed or the server secret (`PHONE_LOOKUP_HMAC_PEPPER`)
 * is not configured, returns an explicit, honest [PhoneLookupResult.BackendUnavailable]
 * state rather than falling back to insecure client-side hashing.
 */
class FirebasePhoneLookupBackendClient(
    private val region: String = DEFAULT_REGION
) : PhoneLookupService {

    override suspend fun lookupByVerifiedPhone(e164Phone: String): PhoneLookupResult {
        if (!PhoneNumberNormalizer.isValidE164(e164Phone)) {
            return PhoneLookupResult.Error("Enter a valid mobile number with country code.")
        }

        val response = invokeCallable(
            functionName = FN_LOOKUP_BY_PHONE,
            payload = JSONObject().put("phoneE164", e164Phone)
        )

        return when (response) {
            is CallableHttpResult.Success -> {
                val resultObj = response.data
                val found = resultObj.optBoolean("found", false)
                if (!found) {
                    PhoneLookupResult.NotFound
                } else {
                    val userObj = resultObj.optJSONObject("user")
                    val uid = userObj?.optString("uid").orEmpty()
                    val displayName = userObj?.optString("displayName").orEmpty()
                    if (uid.isBlank() || displayName.isBlank()) {
                        PhoneLookupResult.NotFound
                    } else {
                        PhoneLookupResult.Found(
                            PublicUserProfile(
                                uid = uid,
                                displayName = displayName,
                                normalizedDisplayName = PhoneNumberNormalizer.normalizeDisplayName(displayName),
                                discoverabilityEnabled = true,
                                phoneDiscoverabilityEnabled = true,
                                phoneVerified = userObj?.optBoolean("phoneVerified", true) ?: true,
                                updatedAtMs = userObj?.optLong("updatedAtMs", System.currentTimeMillis())
                                    ?: System.currentTimeMillis()
                            )
                        )
                    }
                }
            }

            is CallableHttpResult.RateLimited -> PhoneLookupResult.RateLimited(
                retryAfterSeconds = response.retryAfterSeconds,
                message = response.message
            )

            is CallableHttpResult.BackendUnavailable -> PhoneLookupResult.BackendUnavailable(
                message = response.message
            )

            is CallableHttpResult.Error -> PhoneLookupResult.Error(response.message)
        }
    }

    override suspend fun syncVerifiedPhoneIndex(
        phoneDiscoverabilityEnabled: Boolean,
        displayName: String
    ): Result<Unit> {
        val response = invokeCallable(
            functionName = FN_SYNC_PHONE_INDEX,
            payload = JSONObject()
                .put("phoneDiscoverabilityEnabled", phoneDiscoverabilityEnabled)
                .put("displayName", displayName.trim())
        )
        return when (response) {
            is CallableHttpResult.Success -> Result.success(Unit)
            is CallableHttpResult.BackendUnavailable -> Result.failure(
                IllegalStateException(response.message)
            )
            is CallableHttpResult.RateLimited -> Result.failure(
                IllegalStateException(response.message)
            )
            is CallableHttpResult.Error -> Result.failure(
                IllegalStateException(response.message)
            )
        }
    }

    private suspend fun invokeCallable(
        functionName: String,
        payload: JSONObject
    ): CallableHttpResult = withContext(Dispatchers.IO) {
        val currentUser = FirebaseAuth.getInstance().currentUser
            ?: return@withContext CallableHttpResult.Error("Sign in to search registered users.")

        val projectId = runCatching { FirebaseApp.getInstance().options.projectId }
            .getOrNull()
            ?.trim()
            .orEmpty()

        if (projectId.isBlank() || projectId.startsWith("demo-") || projectId == "remixed-project-id") {
            return@withContext CallableHttpResult.BackendUnavailable(BACKEND_PENDING_MESSAGE)
        }

        val idToken = runCatching { currentUser.getIdToken(false).await().token }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return@withContext CallableHttpResult.Error("Authentication token unavailable. Try again.")

        val appCheckToken = runCatching {
            FirebaseAppCheck.getInstance().getAppCheckToken(false).await().token
        }.getOrNull()

        val endpoint = "https://$region-$projectId.cloudfunctions.net/$functionName"
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $idToken")
                if (!appCheckToken.isNullOrBlank()) {
                    setRequestProperty("X-Firebase-AppCheck", appCheckToken)
                }
            }

            val body = JSONObject().put("data", payload).toString()
            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }

            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val rawResponse = stream?.let { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()

            if (statusCode in 200..299) {
                val json = runCatching { JSONObject(rawResponse) }.getOrNull()
                val resultData = json?.optJSONObject("result") ?: json?.optJSONObject("data") ?: JSONObject()
                return@withContext CallableHttpResult.Success(resultData)
            }

            val errorJson = runCatching { JSONObject(rawResponse).optJSONObject("error") }.getOrNull()
            val errorStatus = errorJson?.optString("status").orEmpty()
            val errorMessage = errorJson?.optString("message").orEmpty()
            val retryAfter = errorJson?.optJSONObject("details")?.optLong("retryAfterSeconds", 60L) ?: 60L

            return@withContext when {
                statusCode == 404 || errorStatus == "NOT_FOUND" || errorStatus == "UNIMPLEMENTED" ->
                    CallableHttpResult.BackendUnavailable(BACKEND_PENDING_MESSAGE)

                statusCode == 429 || errorStatus == "RESOURCE_EXHAUSTED" ->
                    CallableHttpResult.RateLimited(
                        retryAfterSeconds = retryAfter.coerceAtLeast(1L),
                        message = errorMessage.ifBlank {
                            "Search rate limit reached. Wait $retryAfter seconds and try again."
                        }
                    )

                statusCode == 401 || errorStatus == "UNAUTHENTICATED" ->
                    CallableHttpResult.Error("Authentication or App Check verification failed. Please retry.")

                errorStatus == "FAILED_PRECONDITION" ->
                    CallableHttpResult.BackendUnavailable(
                        errorMessage.ifBlank { BACKEND_PENDING_MESSAGE }
                    )

                else -> CallableHttpResult.Error(
                    errorMessage.ifBlank { "Verified phone search failed (HTTP $statusCode)." }
                )
            }
        } catch (e: Throwable) {
            CallableHttpResult.BackendUnavailable(BACKEND_PENDING_MESSAGE)
        } finally {
            connection?.disconnect()
        }
    }

    private sealed interface CallableHttpResult {
        data class Success(val data: JSONObject) : CallableHttpResult
        data class RateLimited(val retryAfterSeconds: Long, val message: String) : CallableHttpResult
        data class BackendUnavailable(val message: String) : CallableHttpResult
        data class Error(val message: String) : CallableHttpResult
    }

    companion object {
        const val DEFAULT_REGION = "us-central1"
        const val FN_LOOKUP_BY_PHONE = "lookupUserByVerifiedPhone"
        const val FN_SYNC_PHONE_INDEX = "syncVerifiedPhoneIndex"
        const val BACKEND_PENDING_MESSAGE =
            "Verified mobile search requires deploying VaultLedger Cloud Functions with the server-side PHONE_LOOKUP_HMAC_PEPPER secret. Name search and manual contacts remain fully available."
    }
}
