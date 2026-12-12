package com.example.auth

import android.app.Activity
import com.example.friends.PhoneNumberNormalizer
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

sealed interface PhoneLinkResult {
    data class Linked(val verifiedPhoneE164: String, val last4: String) : PhoneLinkResult
    data class Error(val message: String) : PhoneLinkResult
}

interface PhoneVerificationCallbacks {
    fun onCodeSent(verificationId: String, resendToken: PhoneAuthProvider.ForceResendingToken)
    fun onInstantCredential(credential: PhoneAuthCredential)
    fun onVerificationFailed(message: String)
}

/**
 * Links a Firebase-verified phone number to the EXISTING authenticated Google account.
 *
 * Security invariants:
 * - Never calls `signInWithCredential(...)` — strictly uses `linkWithCredential(...)` or
 *   `updatePhoneNumber(...)` on the currently authenticated `FirebaseUser` so Google UID
 *   and financial history are never replaced or duplicated.
 * - Never logs raw phone numbers or OTP codes.
 */
object PhoneVerificationHelper {

    fun currentVerifiedPhoneE164(): String? {
        val raw = FirebaseAuth.getInstance().currentUser?.phoneNumber?.trim()
        return raw?.takeIf { PhoneNumberNormalizer.isValidE164(it) }
    }

    fun startPhoneVerification(
        activity: Activity,
        e164Phone: String,
        resendToken: PhoneAuthProvider.ForceResendingToken? = null,
        callbacks: PhoneVerificationCallbacks
    ) {
        if (!PhoneNumberNormalizer.isValidE164(e164Phone)) {
            callbacks.onVerificationFailed("Enter a valid mobile number including country code.")
            return
        }
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser == null) {
            callbacks.onVerificationFailed("Sign in with Google before verifying a mobile number.")
            return
        }

        val builder = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(e164Phone)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    callbacks.onInstantCredential(credential)
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    val friendly = when {
                        e is FirebaseAuthInvalidCredentialsException ->
                            "Invalid mobile number format. Check the country code and try again."
                        e.message?.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) == true ||
                            e.message?.contains("CONFIGURATION_NOT_FOUND", ignoreCase = true) == true ->
                            "Firebase Phone Authentication is not enabled yet for this project. Enable the Phone sign-in provider in Firebase Console."
                        e.message?.contains("TOO_MANY_REQUESTS", ignoreCase = true) == true ->
                            "Too many verification attempts. Wait a few minutes and try again."
                        else -> e.localizedMessage
                            ?: "Unable to start mobile verification right now."
                    }
                    callbacks.onVerificationFailed(friendly)
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    callbacks.onCodeSent(verificationId, token)
                }
            })

        if (resendToken != null) {
            builder.setForceResendingToken(resendToken)
        }

        runCatching {
            PhoneAuthProvider.verifyPhoneNumber(builder.build())
        }.onFailure { err ->
            callbacks.onVerificationFailed(
                err.localizedMessage ?: "Failed to launch mobile number verification."
            )
        }
    }

    suspend fun verifyOtpAndLink(
        verificationId: String,
        smsCode: String,
        expectedUid: String
    ): PhoneLinkResult {
        val cleanCode = smsCode.trim()
        if (cleanCode.length != 6 || !cleanCode.all { it.isDigit() }) {
            return PhoneLinkResult.Error("Enter the 6-digit SMS verification code.")
        }
        val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
        return linkCredentialToCurrentUser(credential, expectedUid)
    }

    suspend fun linkCredentialToCurrentUser(
        credential: PhoneAuthCredential,
        expectedUid: String
    ): PhoneLinkResult {
        val currentUser = FirebaseAuth.getInstance().currentUser
            ?: return PhoneLinkResult.Error("Your session expired. Sign in with Google again.")
        if (currentUser.uid != expectedUid) {
            return PhoneLinkResult.Error("Account session mismatch. Please sign in again.")
        }

        val alreadyHasPhone = currentUser.providerData.any {
            it.providerId == PhoneAuthProvider.PROVIDER_ID
        }

        return try {
            if (alreadyHasPhone) {
                currentUser.updatePhoneNumber(credential).await()
            } else {
                currentUser.linkWithCredential(credential).await()
            }
            currentUser.reload().await()
            val verifiedPhone = currentUser.phoneNumber
            if (verifiedPhone.isNullOrBlank() || !PhoneNumberNormalizer.isValidE164(verifiedPhone)) {
                PhoneLinkResult.Error("Phone linking completed, but verified phone number could not be read.")
            } else {
                PhoneLinkResult.Linked(
                    verifiedPhoneE164 = verifiedPhone,
                    last4 = PhoneNumberNormalizer.last4(verifiedPhone)
                )
            }
        } catch (collision: FirebaseAuthUserCollisionException) {
            PhoneLinkResult.Error(
                "This mobile number is already linked to another VaultLedger account."
            )
        } catch (invalid: FirebaseAuthInvalidCredentialsException) {
            PhoneLinkResult.Error("Invalid or expired SMS verification code. Please try again.")
        } catch (e: Throwable) {
            val msg = e.message.orEmpty()
            if (msg.contains("PROVIDER_ALREADY_LINKED", ignoreCase = true)) {
                return try {
                    currentUser.updatePhoneNumber(credential).await()
                    currentUser.reload().await()
                    val verifiedPhone = currentUser.phoneNumber
                    if (!verifiedPhone.isNullOrBlank() && PhoneNumberNormalizer.isValidE164(verifiedPhone)) {
                        PhoneLinkResult.Linked(
                            verifiedPhoneE164 = verifiedPhone,
                            last4 = PhoneNumberNormalizer.last4(verifiedPhone)
                        )
                    } else {
                        PhoneLinkResult.Error("Unable to read verified mobile number after update.")
                    }
                } catch (updateErr: Throwable) {
                    PhoneLinkResult.Error(
                        updateErr.localizedMessage ?: "Unable to update linked mobile number."
                    )
                }
            }
            PhoneLinkResult.Error(
                e.localizedMessage ?: "Unable to link verified mobile number to your account."
            )
        }
    }
}
