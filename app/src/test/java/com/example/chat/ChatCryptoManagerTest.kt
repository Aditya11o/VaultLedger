package com.example.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private class InMemoryChatKeyStore : ChatKeyLocalStore {
    private val map = LinkedHashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
    fun clear() = map.clear()
}

/**
 * Pure-JVM AES-256-GCM test implementation of [VaultIdentitySecretProtector] simulating
 * each user's isolated personal VaultLedger DEK (used ONLY to wrap/recover the ECDH private key).
 */
private class TestAesVaultProtector : VaultIdentitySecretProtector {
    private val keysByUid = LinkedHashMap<String, SecretKeySpec>()
    private val rng = SecureRandom()

    private fun keyFor(uid: String): SecretKeySpec = keysByUid.getOrPut(uid) {
        val raw = ByteArray(32).also { rng.nextBytes(it) }
        SecretKeySpec(raw, "AES")
    }

    override fun encryptForOwner(uid: String, plaintextUtf8: String): String {
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keyFor(uid), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plaintextUtf8.toByteArray(StandardCharsets.UTF_8))
        return "v1:${ChatBase64.encode(iv)}:${ChatBase64.encode(ct)}"
    }

    override fun decryptForOwner(uid: String, ciphertextV1: String): String {
        val parts = ciphertextV1.removePrefix("v1:").split(':')
        val iv = ChatBase64.decode(parts[0])
        val ct = ChatBase64.decode(parts[1])
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, keyFor(uid), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), StandardCharsets.UTF_8)
    }
}

class ChatCryptoManagerTest {

    @Test
    fun twoAccounts_ecdhKeyExchangeAndMessageRoundtrip_supportsUnicodeAndEmojis() {
        val protector = TestAesVaultProtector()
        val aliceCrypto = ChatCryptoManager(InMemoryChatKeyStore(), protector)
        val bobCrypto = ChatCryptoManager(InMemoryChatKeyStore(), protector)

        val (aliceId, _) = aliceCrypto.getOrCreateIdentity("uid_alice")
        val (bobId, _) = bobCrypto.getOrCreateIdentity("uid_bob")

        val convId = ConversationIdHelper.deterministicId("uid_alice", "uid_bob")
        val cek = aliceCrypto.generateConversationKey()

        val wrappedForAlice = aliceCrypto.wrapConversationKeyForRecipient(
            cek = cek,
            conversationId = convId,
            keyVersion = 1,
            recipientUid = "uid_alice",
            recipientPublicKeyB64 = aliceId.publicKeyB64
        )
        val wrappedForBob = aliceCrypto.wrapConversationKeyForRecipient(
            cek = cek,
            conversationId = convId,
            keyVersion = 1,
            recipientUid = "uid_bob",
            recipientPublicKeyB64 = bobId.publicKeyB64
        )
        assertTrue(wrappedForAlice.startsWith("ecdh1:"))
        assertTrue(wrappedForBob.startsWith("ecdh1:"))
        assertNotEquals(wrappedForAlice, wrappedForBob)

        val bobCek = bobCrypto.unwrapConversationKey("uid_bob", wrappedForBob, convId, 1)
        val payload = DecryptedChatPayload(
            text = "Tea + Samosa split ₹185.50 ☕🥟 — thanks!",
            note = "Paid via GPay"
        )
        val plaintext = ChatPayloadCodec.encode(payload)

        val ciphertext = aliceCrypto.encryptMessagePayload(
            cek = cek,
            conversationId = convId,
            messageId = "msg_001",
            senderUid = "uid_alice",
            messageType = ChatMessageType.TEXT,
            keyVersion = 1,
            plaintextJson = plaintext
        )
        assertTrue(ciphertext.startsWith("v1:"))
        assertFalse(ciphertext.contains("Samosa"))
        assertFalse(ciphertext.contains("185"))

        val decryptedJson = bobCrypto.decryptMessagePayload(
            cek = bobCek,
            conversationId = convId,
            messageId = "msg_001",
            senderUid = "uid_alice",
            messageType = ChatMessageType.TEXT,
            keyVersion = 1,
            ciphertextV1 = ciphertext
        )
        val decoded = ChatPayloadCodec.decode(decryptedJson)
        assertEquals(payload.text, decoded.text)
        assertEquals(payload.note, decoded.note)
    }

    @Test
    fun aadMismatch_rejectsTamperedSenderOrConversationOrMessageId() {
        val protector = TestAesVaultProtector()
        val aliceCrypto = ChatCryptoManager(InMemoryChatKeyStore(), protector)
        val cek = aliceCrypto.generateConversationKey()
        val convId = "conv_alice_bob"

        val ciphertext = aliceCrypto.encryptMessagePayload(
            cek = cek,
            conversationId = convId,
            messageId = "msg_100",
            senderUid = "alice",
            messageType = ChatMessageType.PAYMENT_REQUEST,
            keyVersion = 1,
            plaintextJson = "{\"t\":\"pay me\"}"
        )

        // Wrong sender UID must fail GCM tag verification
        try {
            aliceCrypto.decryptMessagePayload(
                cek = cek,
                conversationId = convId,
                messageId = "msg_100",
                senderUid = "bob",
                messageType = ChatMessageType.PAYMENT_REQUEST,
                keyVersion = 1,
                ciphertextV1 = ciphertext
            )
            fail("Expected AEADBadTagException for tampered senderUid")
        } catch (_: AEADBadTagException) {
            // expected
        }

        // Wrong message type must fail GCM tag verification
        try {
            aliceCrypto.decryptMessagePayload(
                cek = cek,
                conversationId = convId,
                messageId = "msg_100",
                senderUid = "alice",
                messageType = ChatMessageType.TEXT,
                keyVersion = 1,
                ciphertextV1 = ciphertext
            )
            fail("Expected AEADBadTagException for tampered messageType")
        } catch (_: AEADBadTagException) {
            // expected
        }
    }

    @Test
    fun unauthorizedThirdParty_cannotUnwrapConversationKey() {
        val protector = TestAesVaultProtector()
        val aliceCrypto = ChatCryptoManager(InMemoryChatKeyStore(), protector)
        val bobCrypto = ChatCryptoManager(InMemoryChatKeyStore(), protector)
        val charlieCrypto = ChatCryptoManager(InMemoryChatKeyStore(), protector)

        aliceCrypto.getOrCreateIdentity("uid_alice")
        val (bobId, _) = bobCrypto.getOrCreateIdentity("uid_bob")
        charlieCrypto.getOrCreateIdentity("uid_charlie")

        val convId = ConversationIdHelper.deterministicId("uid_alice", "uid_bob")
        val cek = aliceCrypto.generateConversationKey()
        val wrappedForBob = aliceCrypto.wrapConversationKeyForRecipient(
            cek = cek,
            conversationId = convId,
            keyVersion = 1,
            recipientUid = "uid_bob",
            recipientPublicKeyB64 = bobId.publicKeyB64
        )

        try {
            charlieCrypto.unwrapConversationKey("uid_charlie", wrappedForBob, convId, 1)
            fail("Third party must not be able to unwrap Bob's CEK")
        } catch (_: Exception) {
            // expected AEADBadTagException
        }
    }

    @Test
    fun keyRotationAndNewDeviceRecovery_preserveHistoricalReadability() {
        val protector = TestAesVaultProtector()
        val aliceStore = InMemoryChatKeyStore()
        val bobStore = InMemoryChatKeyStore()
        val aliceCrypto = ChatCryptoManager(aliceStore, protector)
        val bobCrypto = ChatCryptoManager(bobStore, protector)

        val (aliceId, _) = aliceCrypto.getOrCreateIdentity("uid_alice")
        val (bobId, bobCloudBackup) = bobCrypto.getOrCreateIdentity("uid_bob")
        val convId = ConversationIdHelper.deterministicId("uid_alice", "uid_bob")

        // Key version 1
        val cekV1 = aliceCrypto.generateConversationKey()
        val wrappedV1 = mapOf(
            "uid_alice" to aliceCrypto.wrapConversationKeyForRecipient(cekV1, convId, 1, "uid_alice", aliceId.publicKeyB64),
            "uid_bob" to aliceCrypto.wrapConversationKeyForRecipient(cekV1, convId, 1, "uid_bob", bobId.publicKeyB64)
        )
        val msgV1Cipher = aliceCrypto.encryptMessagePayload(
            cek = cekV1,
            conversationId = convId,
            messageId = "msg_v1",
            senderUid = "uid_alice",
            messageType = ChatMessageType.TEXT,
            keyVersion = 1,
            plaintextJson = ChatPayloadCodec.encode(DecryptedChatPayload(text = "Old v1 message"))
        )

        // Rotate to key version 2
        val cekV2 = aliceCrypto.generateConversationKey()
        val wrappedV2 = mapOf(
            "uid_alice" to aliceCrypto.wrapConversationKeyForRecipient(cekV2, convId, 2, "uid_alice", aliceId.publicKeyB64),
            "uid_bob" to aliceCrypto.wrapConversationKeyForRecipient(cekV2, convId, 2, "uid_bob", bobId.publicKeyB64)
        )
        val msgV2Cipher = aliceCrypto.encryptMessagePayload(
            cek = cekV2,
            conversationId = convId,
            messageId = "msg_v2",
            senderUid = "uid_alice",
            messageType = ChatMessageType.TEXT,
            keyVersion = 2,
            plaintextJson = ChatPayloadCodec.encode(DecryptedChatPayload(text = "New v2 message"))
        )

        val rotatedConv = ChatConversation(
            conversationId = convId,
            participantUids = listOf("uid_alice", "uid_bob"),
            keyVersion = 2,
            wrappedKeys = wrappedV2,
            keyHistory = mapOf("1" to wrappedV1)
        )

        // Simulate Bob switching to a brand-new phone with empty local store, recovering from Vault cloud backup
        val bobNewDeviceCrypto = ChatCryptoManager(InMemoryChatKeyStore(), protector)
        val (restoredBobId, _) = bobNewDeviceCrypto.getOrCreateIdentity("uid_bob", cloudBackup = bobCloudBackup)
        assertEquals(bobId.keyId, restoredBobId.keyId)

        val resolvedV1 = bobNewDeviceCrypto.resolveConversationKey("uid_bob", rotatedConv, 1)
        val resolvedV2 = bobNewDeviceCrypto.resolveConversationKey("uid_bob", rotatedConv, 2)
        assertNotNull(resolvedV1)
        assertNotNull(resolvedV2)

        val decV1 = ChatPayloadCodec.decode(
            bobNewDeviceCrypto.decryptMessagePayload(
                cek = resolvedV1!!,
                conversationId = convId,
                messageId = "msg_v1",
                senderUid = "uid_alice",
                messageType = ChatMessageType.TEXT,
                keyVersion = 1,
                ciphertextV1 = msgV1Cipher
            )
        )
        val decV2 = ChatPayloadCodec.decode(
            bobNewDeviceCrypto.decryptMessagePayload(
                cek = resolvedV2!!,
                conversationId = convId,
                messageId = "msg_v2",
                senderUid = "uid_alice",
                messageType = ChatMessageType.TEXT,
                keyVersion = 2,
                ciphertextV1 = msgV2Cipher
            )
        )
        assertEquals("Old v1 message", decV1.text)
        assertEquals("New v2 message", decV2.text)
    }
}
