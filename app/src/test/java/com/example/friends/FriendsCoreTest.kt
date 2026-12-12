package com.example.friends

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.security.DecryptedExpensePayload
import com.example.security.MasterKeyWrapper
import com.example.security.VaultCryptoManager
import com.example.security.VaultKeyLockedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendsCoreTest {

    private class TestMasterKeyWrapper : MasterKeyWrapper {
        var failUnwrap: Boolean = false

        override fun wrap(uid: String, plainBytes: ByteArray): String =
            "wrapped:" + Base64.encodeToString(plainBytes, Base64.NO_WRAP)

        override fun unwrap(uid: String, encoded: String): ByteArray {
            if (failUnwrap) throw IllegalStateException("Keystore invalidated")
            return Base64.decode(encoded.removePrefix("wrapped:"), Base64.NO_WRAP)
        }
    }

    private fun newCryptoManager(prefsName: String, wrapper: MasterKeyWrapper): VaultCryptoManager {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        return VaultCryptoManager(prefsProvider = { prefs }, masterKeyWrapper = wrapper)
    }

    @Test
    fun `phone normalization handles India +91 and international E164 formats accurately`() {
        assertEquals("+919876543210", PhoneNumberNormalizer.normalizeToE164("98765 43210", "+91"))
        assertEquals("+919876543210", PhoneNumberNormalizer.normalizeToE164("098765-43210", "+91"))
        assertEquals("+919876543210", PhoneNumberNormalizer.normalizeToE164("+91 9876543210", "+91"))
        assertEquals("+919876543210", PhoneNumberNormalizer.normalizeToE164("919876543210", "+91"))

        // Invalid Indian number starting with 5 or wrong length rejected
        assertNull(PhoneNumberNormalizer.normalizeToE164("5876543210", "+91"))
        assertNull(PhoneNumberNormalizer.normalizeToE164("98765", "+91"))

        // US, UK, and explicit E.164 numbers
        assertEquals("+14155552671", PhoneNumberNormalizer.normalizeToE164("(415) 555-2671", "+1"))
        assertEquals("+447911123456", PhoneNumberNormalizer.normalizeToE164("+44 7911 123456", "+91"))
        assertEquals("3210", PhoneNumberNormalizer.last4("+919876543210"))
        assertEquals("+91 ••••••3210", PhoneNumberNormalizer.maskForDisplay("+919876543210"))
        assertEquals("priya sharma", PhoneNumberNormalizer.normalizeDisplayName("  Priya   Sharma "))
    }

    @Test
    fun `manual contact E2EE encrypts phone and notes with AES-256-GCM and survives key recovery alongside expenses`() {
        val wrapper = TestMasterKeyWrapper()
        val manager = newCryptoManager("test_f2_contact_crypto", wrapper)
        val helper = ContactEncryptionHelper(manager)
        val uid = "uid_alice_e2ee"

        val expense = DecryptedExpensePayload(
            merchant = "Whole Foods",
            amountCents = 8240L,
            note = "Weekly groceries",
            paymentMethod = "Card",
            receiptItems = listOf("Milk")
        )
        val contactPayload = DecryptedContactDetails(
            phoneE164 = "+919876543210",
            note = "College roommate - owes dinner"
        )

        val encryptedExpense = manager.encryptExpense(uid, expense)
        val encryptedContact = helper.encryptContact(uid, contactPayload)

        assertTrue(encryptedContact.startsWith("v1:"))
        assertEquals(3, encryptedContact.split(":").size)
        assertFalse("Phone must not appear in ciphertext", encryptedContact.contains("9876543210"))
        assertFalse("Note must not appear in ciphertext", encryptedContact.contains("roommate"))

        // Wrap backup with passphrase and export hex key before simulating key lock
        val backup = manager.wrapKeyWithPassphrase(uid, "VaultPass#2026")
        assertNotNull(backup)
        val hexKey = manager.exportRecoveryKeyHex(uid)
        assertNotNull(hexKey)

        // Normal decryption succeeds
        assertEquals(contactPayload, helper.decryptContact(uid, encryptedContact))
        assertEquals(expense, manager.decryptExpense(uid, encryptedExpense))

        // Simulate Keystore invalidation -> decryption fails safely, writes throw VaultKeyLockedException
        wrapper.failUnwrap = true
        assertNull(helper.decryptContact(uid, encryptedContact))
        try {
            helper.encryptContact(uid, contactPayload)
            fail("Expected VaultKeyLockedException when key is locked")
        } catch (_: VaultKeyLockedException) {
            // Expected
        }

        // Restore via passphrase -> both contact AND existing expense decrypt cleanly
        wrapper.failUnwrap = false
        val newDeviceManager = newCryptoManager("test_f2_contact_restore_pass", wrapper)
        val newDeviceHelper = ContactEncryptionHelper(newDeviceManager)
        assertTrue(
            newDeviceManager.restoreKeyFromPassphrase(
                uid = uid,
                passphrase = "VaultPass#2026",
                wrappedKeyB64 = backup!!.wrappedKeyB64,
                saltB64 = backup.saltB64
            )
        )
        assertEquals(contactPayload, newDeviceHelper.decryptContact(uid, encryptedContact))
        assertEquals(expense, newDeviceManager.decryptExpense(uid, encryptedExpense))

        // Restore via 64-char hex recovery key -> both contact AND existing expense decrypt cleanly
        val hexDeviceManager = newCryptoManager("test_f2_contact_restore_hex", wrapper)
        val hexDeviceHelper = ContactEncryptionHelper(hexDeviceManager)
        assertTrue(hexDeviceManager.importRecoveryKeyHex(uid, hexKey!!))
        assertEquals(contactPayload, hexDeviceHelper.decryptContact(uid, encryptedContact))
        assertEquals(expense, hexDeviceManager.decryptExpense(uid, encryptedExpense))
    }

    @Test
    fun `SMS invitation helper generates opaque tokens, valid ACTION_SENDTO intent, and app has no SEND_SMS permission`() {
        val tokenA = SmsInvitationHelper.generateOpaqueToken()
        val tokenB = SmsInvitationHelper.generateOpaqueToken()

        assertTrue(SmsInvitationHelper.isValidOpaqueToken(tokenA))
        assertTrue(SmsInvitationHelper.isValidOpaqueToken(tokenB))
        assertNotEquals(tokenA, tokenB)
        assertTrue(tokenA.length >= 32)

        val link = SmsInvitationHelper.buildInvitationLink(tokenA)
        assertTrue(link.startsWith(SmsInvitationHelper.INVITE_BASE_URL))
        assertEquals(tokenA, SmsInvitationHelper.extractValidTokenOrNull(link))
        assertEquals(tokenA, SmsInvitationHelper.extractValidTokenOrNull(tokenA))
        assertNull(SmsInvitationHelper.extractValidTokenOrNull("too-short"))

        val message = SmsInvitationHelper.buildInvitationMessage(tokenA)
        assertEquals(
            "Hey! I'm using VaultLedger to manage expenses and finances. Join me on VaultLedger: $link",
            message
        )

        val draft = SmsInviteDraft(
            contactId = "cnt_internal_id_999",
            contactName = "Rohan",
            phoneE164 = "+919876543210",
            token = tokenA,
            invitationLink = link,
            message = message
        )
        assertFalse("Internal contactId must not leak into URL", draft.invitationLink.contains("cnt_internal"))

        val intent = SmsInvitationHelper.buildSmsIntent(draft)
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertNotNull(intent.data)
        assertEquals("smsto", intent.data?.scheme)
        assertEquals(message, intent.getStringExtra("sms_body"))

        // Verify AndroidManifest.xml does NOT request SEND_SMS permission
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val pkgInfo = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = pkgInfo.requestedPermissions?.toList().orEmpty()
        assertFalse(
            "App must NEVER declare android.permission.SEND_SMS",
            permissions.contains("android.permission.SEND_SMS")
        )
    }

    @Test
    fun `deterministic friend request ID and relationship resolution prevent self-requests and duplicates`() {
        val idAB = FriendRequestIdHelper.deterministicId("uid_alice", "uid_bob")
        val idBA = FriendRequestIdHelper.deterministicId("uid_bob", "uid_alice")
        assertEquals("uid_alice_uid_bob", idAB)
        assertEquals(idAB, idBA)

        try {
            FriendRequestIdHelper.deterministicId("uid_alice", "uid_alice")
            fail("Self-request must be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        val friends = listOf(
            FriendRecord(
                friendId = "reg_uid_friend",
                contactType = ContactType.REGISTERED,
                linkedUid = "uid_friend",
                displayName = "Friend One"
            )
        )
        val requests = listOf(
            FriendRequest(
                requestId = "uid_alice_uid_out",
                fromUid = "uid_alice",
                toUid = "uid_out",
                status = FriendRequestStatus.PENDING
            ),
            FriendRequest(
                requestId = "uid_alice_uid_in",
                fromUid = "uid_in",
                toUid = "uid_alice",
                status = FriendRequestStatus.PENDING
            )
        )

        assertEquals(RelationshipStatus.SELF, FriendRequestIdHelper.resolveRelationship("uid_alice", "uid_alice", friends, requests))
        assertEquals(RelationshipStatus.FRIEND, FriendRequestIdHelper.resolveRelationship("uid_alice", "uid_friend", friends, requests))
        assertEquals(RelationshipStatus.OUTGOING_PENDING, FriendRequestIdHelper.resolveRelationship("uid_alice", "uid_out", friends, requests))
        assertEquals(RelationshipStatus.INCOMING_PENDING, FriendRequestIdHelper.resolveRelationship("uid_alice", "uid_in", friends, requests))
        assertEquals(RelationshipStatus.NONE, FriendRequestIdHelper.resolveRelationship("uid_alice", "uid_stranger", friends, requests))
    }

    @Test
    fun `DiscoveryClockHelper produces monotonic timestamps even under backward client clock skew`() {
        val serverExistingUpdatedAt = 1_800_000_000_000L
        val skewedClientClock = 1_700_000_000_000L // 100s+ behind server

        val safeDirTs = DiscoveryClockHelper.computeSafeDirectoryUpdatedAtMs(
            clientNowMs = skewedClientClock,
            existingUpdatedAtMs = serverExistingUpdatedAt
        )
        assertTrue(safeDirTs > serverExistingUpdatedAt)

        val safeUserTs = DiscoveryClockHelper.computeSafeUserProfileUpdatedAtMs(
            clientNowMs = skewedClientClock,
            existingCreatedAtMs = serverExistingUpdatedAt - 5_000L,
            existingUpdatedAtMs = serverExistingUpdatedAt
        )
        assertTrue(safeUserTs > serverExistingUpdatedAt)
    }
}
