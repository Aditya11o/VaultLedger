# Firebase Schema & Security Architecture

VaultLedger is engineered for **zero-trust cloud storage** on the **Firebase Spark (Free) Plan**—combining client-side **AES-256-GCM encryption**, strict **Firestore Security Rules**, and minimal Android permissions.

---

## 1. End-to-End Encryption (E2EE)

Managed by `com.example.security.VaultCryptoManager`:
- **Per-User 256-bit Data Encryption Key (DEK):** Generated via `SecureRandom` and stored locally protected by the Android Keystore.
- **Canonical Envelope:** Every encrypted cloud payload uses `v1:<base64_iv>:<base64_ciphertext>` (96-bit random GCM IV + 128-bit authentication tag).
- **What Is Encrypted Before Upload:**
  - Personal expenses (`/users/{uid}/expenses/{id}`): `merchant`, `amountCents`, `note`, `paymentMethod`, `receiptItems`.
  - Recurring bills (`/users/{uid}/recurring_transactions/{id}`): `title`, `amountCents`, `categoryId`, `paymentMethod`, `note`, `cadence`.
  - Manual contacts (`/users/{uid}/contacts/{id}`): contact name, phone number, and notes.
  - Scanned receipt images: encrypted locally via `EncryptedReceiptImageStore` (never uploaded to Firebase Storage).
- **Cloud Key Backup & Recovery:**
  - **Passphrase Backup:** Wraps the user's DEK with PBKDF2-derived key + random salt (`wrappedVaultKey` + `vaultKeySalt` stored on `/users/{uid}`).
  - **Hex Recovery Key:** 64-character hexadecimal export/import gated behind Biometric / 2FA verification.

---

## 2. Cloud Firestore Data Model

All paths are validated strictly in `/firestore.rules` and require an authenticated user with a verified Google email (`isEmailVerified()`).

### User-Private Collections (`/users/{userId}/...`)

| Collection Path | Encrypted? | Key Fields | Purpose |
|---|---|---|---|
| `/users/{uid}` | Metadata + wrapped key | `displayName`, `email`, `currencyCode`, `monthlyBudgetCents`, `budgetAlertThresholdPct`, `wrappedVaultKey`, `vaultKeySalt`, `biometricLockEnabled`, `twoFactorEnabled`, `discoverabilityEnabled` | Account profile, budget preferences, security settings |
| `/users/{uid}/expenses/{expenseId}` | **Yes** (`v1:...`) | `categoryId`, `monthKey`, `occurredAtMs`, `encryptedPayload`, `encryptionVersion`, `receiptScanned`, `createdAtMs`, `updatedAtMs` | Personal expense records |
| `/users/{uid}/categories/{categoryId}` | No (category labels) | `name`, `iconKey`, `colorHex`, `monthlyBudgetCents`, `customCategory` | Default & custom spending categories |
| `/users/{uid}/recurring_transactions/{recurringId}` | **Yes** (`v1:...`) | `active`, `nextDueAtMs`, `encryptedPayload`, `encryptionVersion`, `createdAtMs`, `updatedAtMs` | Recurring bills (rent, subscriptions, commute) |
| `/users/{uid}/contacts/{contactId}` | **Yes** (`v1:...`) | `encryptedPayload`, `encryptionVersion`, `linkedUid`, `inviteStatus` | Private manual contacts |
| `/users/{uid}/friends/{friendUid}` | No | `friendUid`, `displayName`, `username`, `linkedAtMs` | Connected registered friends |

### Shared & Discovery Top-Level Collections

| Collection Path | Access Model | Key Fields | Purpose |
|---|---|---|---|
| `/shared_expenses/{splitId}` | Participants only (`uid in participantUids`) | `payerUid`, `payerName`, `title`, `currencyCode`, `totalAmountCents`, `splitType` (`EQUAL`/`CUSTOM`), `payerUpiId`, `participantUids`, `shares` map (`UNPAID`/`PAYMENT_CLAIMED`/`PAID`), `status` (`active`/`settled`) | Group bill splits & live reminders |
| `/shared_ledgers/{ledgerId}` | Members only (`uid in memberUids`) | `ownerUid`, `title`, `currencyCode`, `memberUids`, `memberNames`, `netBalanceCents`, `entrySeq`, `reminderIntervalDays`, `status` | Shared friend lending ledgers |
| `/shared_ledgers/{ledgerId}/entries/{entryId}` | Ledger members | `entryType` (`lend`/`borrow`/`settlement`/`reversal`), `amountCents`, `netDeltaCents`, `note` | Immutable lending activity history |
| `/ledger_invites/{code}` | Authenticated read for join | `ledgerId`, `ownerUid`, `title`, `status`, `expiresAtMs` | Invite codes (`VL-XXXXXX`) |
| `/user_directory/{uid}` | Owner write; authenticated read if `discoverabilityEnabled` | `displayName`, `normalizedDisplayName`, `username`, `discoverabilityEnabled` | Opt-in registered user discovery |
| `/email_lookup/{sha256Email}` | Owner write; exact-hash lookup only | `uid`, `displayName`, `discoverabilityEnabled` | Privacy-preserving email search (no list/enumeration) |
| `/usernames/{handle}` | Owner claim/release | `uid` | Unique `@username` reservation |
| `/friend_requests/{requestId}` | Sender & recipient only | `fromUid`, `toUid`, `participantUids`, `status` | Deterministic friend request workflow |

---

## 3. Zero-Trust Rules Highlights (`/firestore.rules`)

- **Strict Ownership:** Personal subcollections under `/users/{uid}/...` deny any cross-user read or write.
- **Role-Scoped Split Updates:**
  - **Payer (`payerUid == auth.uid`):** Can confirm a participant's share as `PAID`, decline a claim back to `UNPAID`, or send reminder pings (`lastRemindedAtMs`). Cannot mutate `totalAmountCents`, `payerUid`, or `splitType`.
  - **Debtor (non-payer participant):** Can ONLY transition their **own** share from `UNPAID` / `PAYMENT_CLAIMED` to `PAYMENT_CLAIMED` (with `claimNote` and `claimedPaidAtMs`). Cannot mark themselves `PAID`, cannot alter their `shareCents`, and cannot touch any other participant's share.
- **Required Composite Indexes:** Defined in `/firestore.indexes.json` (covering `expenses`, `shared_expenses`, `shared_ledgers`, `friend_requests`, and `user_directory`).

---

## 4. Android Permissions & Google Play Policy Compliance

Declared in `app/src/main/AndroidManifest.xml`:

| Permission / Declaration | Type | Usage |
|---|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Install-time | Cloud Firestore sync & connectivity monitoring |
| `CAMERA` | Runtime (optional) | Scanning physical receipts via ML Kit OCR (falls back gracefully to Photo Picker) |
| `POST_NOTIFICATIONS` | Runtime (Android 13+) | Budget threshold alerts and unpaid split due reminders |
| `<queries>` (`upi://`) | Package visibility | Discovering installed UPI apps (GPay, PhonePe, Paytm) for 1-tap payment |
| `FileProvider` (`${applicationId}.fileprovider`) | App-private sharing | Sharing temporary receipt captures (`cacheDir/receipts/`) and exported PDF/CSV statements (`cacheDir/exports/`) with **zero storage permissions** |

VaultLedger intentionally requests **no** `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_CONTACTS`, or `SEND_SMS` permissions—using Android Photo Picker (`PickVisualMedia`), `ACTION_SENDTO` for SMS drafts, and `FileProvider` + `ACTION_SEND` for exports.
