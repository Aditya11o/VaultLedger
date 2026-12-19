# VaultLedger – Real-Time Friends Chat & Integrated Payments Architecture

## 1. System Architecture Overview

VaultLedger's 1:1 Friends Chat is engineered as a **zero-plaintext, End-to-End Encrypted (E2EE) fintech messaging system** built natively for **Firebase Spark (Free Plan)** without paid Cloud Functions, Cloud Run, or third-party messaging backends.

```
FriendsHubScreen / PublicProfileDetailDialog
        │ (Connected Registered Friends ONLY)
        ▼
   ChatScreen  ◄──────────────► ConversationActivityScreen
        │                               │
        ▼                               ▼
  ChatViewModel ──────────────► SplitExpenseDataSource (/shared_expenses)
   │        │                   UpiPaymentHelper (upi://pay NPCI intent)
   │        │                   FriendNetBalanceAggregator (Live Net Balance)
   ▼        ▼
ChatCryptoManager          FirestoreChatRepository
(ECDH P-256 + HKDF         (/conversations, /messages,
 + AES-256-GCM AAD)         /participants, /user_chat_keys,
                            /users/{uid}/chat_keys/identity)
```

### Core Financial Integration Principle (Single Source of Truth)
Chat does **not** duplicate or fork payment ledgers:
- **Payment Requests** create real `/shared_expenses/{splitId}` documents (`SplitType.CUSTOM`, `payerShareCents = 0`, `friendShareCents = requestedAmount`) and embed an encrypted `PAYMENT_REQUEST` card referencing `referenceId = splitId`.
- **Bill Splits from Chat** create real `/shared_expenses/{splitId}` documents (Equal or Custom, supporting 1 or multiple connected friends) and embed an encrypted `SPLIT_EXPENSE` card with `View Split Details` jump.
- **UPI Payments** invoke `UpiPaymentHelper.launchUpiPayment(...)` and log a transparent `UPI_PAYMENT_INTENT` card (`Awaiting Confirmation`) — VaultLedger **never** falsely claims a UPI transfer succeeded solely because an external UPI app launched.
- **Settle All & Confirmations** mutate `/shared_expenses` atomically via `SplitExpenseDataSource` and append verified `SETTLEMENT_EVENT` receipt cards into the conversation timeline.

---

## 2. End-to-End Encryption (E2EE) Protocol

All cryptographic primitives use standard Java Cryptography Architecture (JCA) APIs in `ChatCryptoManager.kt`:

1. **Per-User Identity Keypair (ECDH P-256 / `secp256r1`)**:
   - Generated locally on first authenticated session.
   - Public key (X.509 SPKI Base64) + SHA-256 fingerprint (`keyId`) published to `/user_chat_keys/{uid}`.
   - Private key (PKCS#8) encrypted using the user's personal VaultLedger AES-256-GCM DEK (`VaultCryptoManager.encryptUtf8Payload`) and stored strictly under owner-only `/users/{uid}/chat_keys/identity`.
   - **New-Device Recovery**: Restoring the VaultLedger Recovery Key or Cloud Passphrase Backup automatically restores the user's ECDH identity private key and decrypts all historical conversations.
   - **Strict Key Separation**: A user's personal Vault DEK is **never** used as a shared conversation encryption key.

2. **Per-Conversation Symmetric Key (`CEK`, 256-bit random AES key)**:
   - Fresh random 256-bit `CEK` generated per deterministic conversation (`conv_{minUid}_{maxUid}`).
   - Wrapped independently for each participant using **ECIES (Ephemeral ECDH P-256 + RFC 5869 HKDF-SHA256 + AES-256-GCM)**:
     - Format: `ecdh1:<ephemeralSpkiB64>:<iv12B64>:<ciphertextAndTagB64>`
     - HKDF salt: `VaultLedger-Chat-KeyWrap-v1|{conversationId}|v{keyVersion}`
     - HKDF info: `recipient:{recipientUid}|ecies-p256-aes256gcm`
     - GCM AAD: `keywrap|{conversationId}|v{keyVersion}|{recipientUid}`
   - **Offline Peer Handling**: If a friend has not opened VaultLedger since chat launched (no `/user_chat_keys/{friendUid}` yet), the initiator creates the conversation with their own wrapped key and automatically backfills `wrappedKeys[friendUid]` as soon as the friend publishes their public key — **never downgrading to plaintext**.

3. **Per-Message Encryption (AES-256-GCM with AAD)**:
   - Format: `v1:<iv12B64>:<ciphertextAndTagB64>` (validated by Firestore Rules `isValidV1Ciphertext`).
   - GCM AAD: `msg|{conversationId}|{messageId}|{senderUid}|{messageType}|v{keyVersion}`.
   - Prevents ciphertext swapping across conversations, message IDs, senders, types, or key versions.

4. **Key Rotation**:
   - Either participant can trigger `Rotate E2EE Key`, incrementing `keyVersion`, generating a brand-new 256-bit `CEK`, re-wrapping for both participants, and archiving previous wrapped envelopes in `keyHistory` (bounded to 7 prior versions) so historical messages remain decryptable.

---

## 3. Firestore Data Schema & Zero-Composite-Index Queries

| Collection Path | Purpose | Query Pattern | Composite Index Needed? |
|---|---|---|---|
| `/users/{uid}/chat_keys/identity` | Owner-only Vault-DEK encrypted ECDH private key backup | Direct document `get` / `set` | **None** |
| `/user_chat_keys/{uid}` | Public ECDH P-256 SPKI key + presence/privacy flags | Single-doc `get` / snapshot (`list` denied) | **None** |
| `/conversations/{convId}` | Deterministic `conv_{min}_{max}` metadata, `wrappedKeys`, `keyHistory`, E2EE preview | `whereArrayContains("participantUids", uid)` + client sort | **None** |
| `/conversations/{convId}/participants/{uid}` | Self-owned `lastReadAtMs`, `lastDeliveredAtMs`, `isTyping`, `muted` | Subcollection listener (max 2 docs) | **None** |
| `/conversations/{convId}/messages/{msgId}` | Encrypted `v1:...` messages & payment cards | `orderBy("createdAtMs", DESC).limit(pageSize)` | **None** |

---

## 4. Security Rules Enforcement Summary

Enforced in `/firestore.rules` (Section 8) and covered by `/firestore.test.js`:
- **Connected Friends Gate**: Conversation creation requires `areConnectedRegisteredFriends(uidA, uidB)` (reciprocal `/users/{uid}/friends/reg_{otherUid}` with `contactType == 'REGISTERED'`).
- **Deterministic ID Anti-Duplication**: Creation enforces `conversationId == 'conv_' + min(uidA, uidB) + '_' + max(uidA, uidB)`.
- **Participant Isolation**: Non-participants cannot read, list, create, or update conversations, participants, or messages.
- **No Plaintext Allowed**: Every message `encryptedPayload` must satisfy `isValidV1Ciphertext(..., 16384)`.
- **Partitioned Message Mutations**:
  - Sender-only edit (TEXT messages only, non-deleted)
  - Sender-only tombstone delete (hard `delete` denied)
  - Participant pin/unpin
  - Recipient-only `PAYMENT_REQUEST` decline and delivered/read receipts
- **Financial Reference Validation**: `PAYMENT_REQUEST` and `SPLIT_EXPENSE` messages with `referenceId` verify the referenced `/shared_expenses/{referenceId}` exists and includes `request.auth.uid` in `participantUids`.

---

## 5. Spark Free Plan Presence & Notification Architecture

Because VaultLedger runs on the **Firebase Spark Free Plan** (zero Cloud Functions / zero FCM server dispatch):
- **Presence**: Implemented via foreground/background lifecycle hooks + 45-second Firestore heartbeat on `/user_chat_keys/{uid}`, with a 2-minute client stale window (`ONLINE_STALE_WINDOW_MS = 120_000L`) and strict user privacy toggles (`Show Online Status`, `Show Last Seen`).
- **Typing Indicators**: Stored on `/conversations/{convId}/participants/{uid}` with 4-second idle debounce and 8-second receiver TTL expiry.
- **Notifications**: Posted via `BudgetAlertNotifier` (`vaultledger_friend_chat` channel) with deep-link intent `EXTRA_OPEN_CHAT_FRIEND_UID` whenever real-time listeners receive an incoming message/payment event while the app process is active (respecting per-conversation mute and notification permissions).
- **Known Spark-Plan Boundary**: Push notifications when the Android app process is force-stopped/killed require server-side FCM (Blaze Cloud Functions) and are intentionally excluded to preserve 100% Spark Free Plan compatibility.

---

## 6. Migration & Rollout Notes

- Existing friends, splits (`/shared_expenses`), and lending ledgers (`/shared_ledgers`) require **zero data migration** — chat links directly to existing records by `friendUid` and `splitId`.
- Deploy rules with `firebase deploy --only firestore:rules` (already deployed in this project).
- Zero new composite indexes are required for chat queries.
