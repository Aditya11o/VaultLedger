# VaultLedger Architecture & Module Reference

This document details VaultLedger's Android architecture, real-time synchronization pipeline, offline-first data flows, and package responsibilities.

---

## 1. Architectural Pattern

VaultLedger follows a **layered MVVM + Repository** architecture using **Kotlin Coroutines**, **StateFlow**, and **Jetpack Compose**:

```text
┌──────────────────────────────────────────────────────────────────────┐
│                        Jetpack Compose UI Layer                      │
│  MainActivity  →  OverviewScreen | AnalyticsScreen | FriendsHubScreen│
│                   VaultSecurityScreen | BiometricLockScreen          │
└───────────────────────────────┬──────────────────────────────────────┘
                                │ collects StateFlow (collectAsStateWithLifecycle)
                                ▼
┌──────────────────────────────────────────────────────────────────────┐
│                           ViewModel Layer                            │
│              VaultViewModel             FriendsViewModel             │
│   (Expenses, Splits, Recurring,       (Discovery, Requests,          │
│    Analytics, Ledgers, Security)       Contacts, Privacy, Invites)   │
└───────────────┬──────────────────────────────────┬───────────────────┘
                │                                  │
                ▼                                  ▼
┌───────────────────────────────┐  ┌───────────────────────────────────┐
│   Domain & Local Services     │  │     Firestore Repositories        │
│ • VaultCryptoManager (E2EE)   │  │ • VaultRepository                 │
│ • FinancialAnalyticsEngine    │  │ • RecurringBillsRepository        │
│ • FriendNetBalanceAggregator  │  │ • SplitExpenseRepository          │
│ • SplitMath & UpiPaymentHelper│  │ • FriendDiscoveryRepository       │
│ • StatementExportManager      │  │ • FriendRequestRepository         │
│ • ReceiptScannerService (OCR) │  │ • ContactRepository               │
│ • SplitReminderWorker         │  │                                   │
└───────────────────────────────┘  └─────────────────┬─────────────────┘
                                                     │ ResilientSyncFlow
                                                     ▼
                                     Cloud Firestore (Spark Free Plan)
```

### Adaptive UI & Navigation
- Uses `BoxWithConstraints` in `MainActivity` to automatically switch between bottom **`NavigationBar`** (`Compact` phones) and side **`NavigationRail`** (`Medium` / `Expanded` tablets and foldables, `>= 600.dp`), with a centered `widthIn(max = 680.dp)` content column.
- Secondary tabs handle system back navigation via `BackHandler` to return cleanly to `Overview`.

---

## 2. Real-Time Sync Engine (`com.example.firebase`)

To keep data live across devices while remaining resilient to mobile network drops and token refreshes, all Firestore snapshot listeners run through `ResilientSyncFlow`:

1. **Ordered Cold-Start Bootstrap (`VaultViewModel.bootstrap`):**
   - Verifies Firebase Auth + App Check readiness before attaching listeners.
   - Calls `ensureUserInitialized(...)` on first sign-in to create `/users/{uid}` (auto-detecting local currency & default monthly budget) and seed default spending categories.
   - Attaches single-generation coroutine listeners (`syncJob`), cancelling any previous generation on manual retry or reconnect to prevent duplicate listeners.
2. **Multi-Window Expense Storage (`ExpenseWindowMerger`):**
   - **Live Recent Window:** Listens to the latest 50 expenses (`observeRecentExpensesWithSync`).
   - **Current-Month Window:** Dedicated real-time listener on the current `monthKey` so budget alerts and monthly spending totals are never truncated.
   - **Dynamic Analytics Month Windows:** `selectedMonthKeyFlow.flatMapLatest` streams the active Analytics month and prior month for accurate Month-over-Month (MoM) deltas.
   - **Cursor Pagination:** `loadMoreExpenses()` loads older pages on demand and caches raw ciphertexts so key restoration immediately re-decrypts every loaded page without extra Firestore reads.
3. **Aggregated Sync Status (`SyncStatusAggregator`):**
   - Tracks per-stream `StreamSyncState` (`Syncing`, `Synced`, `Retrying`, `Error`) alongside `AndroidNetworkSyncMonitor` to render live badges (`Synced`, `Offline Cache`, `Syncing`, `Sync Paused`) with 1-tap retry.

---

## 3. Background Reminder Pipeline (`com.example.notifications`)

Because VaultLedger targets Firebase's **Spark (Free) plan** (no Blaze Cloud Functions or FCM server push):
- **Foreground Live Reminders:** `VaultViewModel.processSplitReminders()` evaluates real-time `shared_expenses` snapshots and posts/cancels local notifications automatically whenever splits are created, nudged, claimed paid, or confirmed paid.
- **Periodic Background Checks:** `WorkManagerSplitReminderScheduler` schedules `SplitReminderWorker` (`PeriodicWorkRequest` with `NetworkType.CONNECTED`) at user-configurable intervals (**6h, 12h, or 24h**) plus a manual **"Check Now"** button in Vault Settings.
- **Smart Deduplication:** `SplitReminderEvaluator` and `LocalPreferencesStore` suppress duplicate notifications while ensuring debtors receive reminders for unpaid bills and payers receive nudges when a friend taps **"I've Paid"**.

---

## 4. Package Reference

| Package | Key Classes | Responsibility |
|---|---|---|
| `com.example.auth` | `GoogleAuthRepository`, `AuthViewModel`, `AuthModels` | Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption`), Firebase Auth session state. |
| `com.example.data` | `VaultRepository`, `RecurringBillsRepository`, `Models`, `RecurringAndSearch`, `FinancialAnalyticsEngine`, `ExpenseWindowMerger`, `StatementExportManager` | Personal expenses CRUD (add/edit/delete), E2EE recurring bills, multi-token transaction search, locale currency detection, analytics engine, CSV & PDF statement generation. |
| `com.example.splits` | `SplitExpenseRepository`, `SplitExpenseModels`, `FriendNetBalanceAggregator`, `UpiPaymentHelper` | Equal/custom group splits, Firestore transactions for `markParticipantPaid`, `claimParticipantPaid`, `settleAllForFriend`, `claimAllPaidForPayer`, net friend balance aggregation, and `upi://pay` launcher. |
| `com.example.friends` | `FriendDiscoveryRepository`, `FriendRequestRepository`, `ContactRepository`, `ContactEncryptionHelper`, `SmsInvitationHelper` | Opt-in user search (name, `@username`, SHA-256 email hash), friend requests, E2EE manual contacts, opaque invite codes. |
| `com.example.security` | `VaultCryptoManager`, `EncryptedReceiptImageStore`, `BiometricAuthHelper`, `TotpManager`, `LocalPreferencesStore` | AES-256-GCM encryption/decryption, PBKDF2 passphrase wrapping, 64-char hex recovery keys, encrypted local receipt files, biometric prompt, TOTP 2FA, DataStore preferences. |
| `com.example.ai` | `ReceiptScannerService`, `ReceiptOcrParser` | On-device ML Kit text recognition for receipts, heuristic extraction of merchant, total, date, line items, and category suggestion. |
| `com.example.notifications` | `BudgetAlertNotifier`, `SplitReminderScheduler`, `SplitReminderWorker` | Android notification channels (Budget Alerts, Settlement Reminders, Split Due Reminders) and WorkManager periodic checks. |
| `com.example.firebase` | `ResilientSyncFlow`, `FirestoreProvider`, `FirestoreErrorHandler`, `NetworkSyncMonitor`, `AppCheckSetup` | Resilient snapshot streams, exponential retry, diagnostic error mapping, connectivity observer. |
| `com.example.ui` | `VaultViewModel`, `FriendsViewModel`, `screens/*`, `components/*`, `theme/*` | All Jetpack Compose M3 screens, reusable cards/dialogs, typography, and Light/Dark/System theming. |
