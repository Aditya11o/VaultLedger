# VaultLedger

**VaultLedger** is a privacy-first Android expense tracker, group bill splitter, and shared lending app built with **Kotlin**, **Jetpack Compose (Material 3)**, and **Firebase Spark (Free Plan)**. Personal expenses, recurring bills, and manual contacts are **end-to-end encrypted (AES-256-GCM)** on the device before syncing to Cloud Firestore.

---

## Key Features

### 1. Encrypted Personal Expense Ledger & Recurring Bills
- **AES-256-GCM End-to-End Encryption:** Merchant names, amounts, notes, payment methods, receipt line items, and recurring bills are encrypted locally before writing to Firestore.
- **Full Expense Lifecycle:** Log, **Edit** (including changing the transaction date via Material 3 DatePicker), and delete expenses with real-time cloud sync.
- **Instant Transaction Search:** Filter history live by merchant, note, category, payment method, date, or amount alongside category filter chips.
- **Encrypted Recurring Bills:** Track rent, subscriptions, or daily commute (Daily, Weekly, Monthly, Yearly) with due-now highlights, pause/resume toggles, and 1-tap **Log Now**.
- **On-Device ML Kit Receipt OCR:** Scan receipts offline via Camera or Android Photo Picker (zero broad storage permissions). Receipt image copies stay encrypted locally on-device.

### 2. Group Bill Splits, UPI Payments & Net Friend Balances
- **Equal & Custom/Unequal Splits:** Split expenses equally or assign exact custom amounts per participant with live total validation.
- **Unified Net Balance per Friend:** Combines multiple open split bills per friend (e.g., *"Rahul owes you ₹185.00 across 4 bills"*) with one-tap **Settle All**, **Pay Net via UPI**, and **I've Paid All**.
- **UPI 1-Tap Pay & Confirmation Nudges:** Friends who owe money can tap **Pay via UPI** (opens GPay, PhonePe, Paytm, etc. via `upi://pay` with exact pre-filled amount) and tap **I've Paid** to send a live confirmation nudge to the payer.
- **Live & Background Reminders (Spark Free Compatible):** Real-time Firestore snapshot listeners trigger instant in-app reminders, backed by periodic **Android WorkManager** checks (every 6h / 12h / 24h) even when the app hasn't been opened—requiring zero Cloud Functions or FCM server infrastructure.

### 3. Monthly Analytics & Statement Export (PDF / CSV / Text)
- **Visual Insights:** Category distribution donut chart, daily spending velocity bar chart, month-over-month comparisons, daily average, and end-of-month projection.
- **Auto-Detected Local Currency:** Automatically selects the local currency from device locale on first sign-in (e.g., **₹ INR** in India with a ₹25,000 default budget, plus USD, EUR, GBP, CAD, JPY).
- **Zero-Permission Exports:** Generate and share multi-page **PDF Monthly Statements** (`PdfDocument`), RFC-4180 **CSV Spreadsheets** (Excel/Sheets ready), or **Plain Text Summaries** via `FileProvider`.

### 4. Friends Hub & Shared Lending Ledgers
- **Registered User Discovery:** Find friends by display name, verified email ID (privacy-preserving SHA-256 lookup), or `@username`, plus private E2EE manual contacts and SMS invite links.
- **Shared Lending Dashboards:** Create or join shared lend/borrow ledgers via invite codes (`VL-XXXXXX`) with running balances, entry reversals, member management, and settlement reminders.

### 5. Vault Security & Access Controls
- **Google Sign-In Only:** Powered by Jetpack `CredentialManager` and Firebase Auth (verified emails only).
- **Biometric Vault Lock & TOTP 2FA:** Optional fingerprint/face auto-lock and 6-digit authenticator TOTP verification for sensitive actions (deletes, settlements, exports, key reveal, sign-out).
- **Key Backup & Recovery:** Wrap and back up your 256-bit encryption key with a passphrase (PBKDF2) or export/import a 64-character hex recovery key.

---

## Tech Stack

| Layer | Technology |
|---|---|
| **Language & UI** | Kotlin, Jetpack Compose, Material Design 3, Adaptive Navigation (`NavigationBar` / `NavigationRail`) |
| **Architecture** | MVVM (`ViewModel` + `StateFlow` / `collectAsStateWithLifecycle`) + Repository Pattern |
| **Backend (Spark Free)** | Firebase Authentication (Google Sign-In), Cloud Firestore (Offline Persistence + Real-Time Snapshots), Firebase App Check |
| **Security & Crypto** | Android Keystore / AES-256-GCM (`VaultCryptoManager`), PBKDF2 key wrapping, `androidx.biometric`, RFC 6238 TOTP |
| **On-Device ML & Export** | Google ML Kit Text Recognition (on-device OCR), `android.graphics.pdf.PdfDocument`, `FileProvider` |
| **Background & Prefs** | AndroidX WorkManager (`SplitReminderWorker`), Jetpack DataStore Preferences |
| **Testing** | JUnit 4, Kotlin Coroutines Test, Robolectric, WorkManager Testing |

---

## Project Structure

```text
.
├── README.md                          # Project overview & quickstart
├── docs/
│   ├── ARCHITECTURE.md                # MVVM architecture, sync engine, module map
│   ├── FIREBASE_AND_SECURITY.md       # Firestore schema, zero-trust rules, E2EE crypto
│   └── FEATURES_AND_USER_GUIDE.md     # End-to-end feature & user workflow guide
├── firestore.rules                    # Zero-trust Firestore security rules
├── firestore.indexes.json             # Composite Firestore indexes
├── firestore.test.js                  # Security rules validation tests
└── app/
    ├── build.gradle.kts               # App module Gradle configuration (applicationId: com.vaultledger.app)
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml    # Minimal permissions + UPI queries + FileProvider
        │   ├── res/xml/file_paths.xml # FileProvider cache paths (receipts/ and exports/)
        │   └── java/com/example/
        │       ├── MainActivity.kt    # App entry, adaptive scaffold, dialogs, FileProvider sharing
        │       ├── ai/                # On-device ML Kit OCR receipt scanner & parser
        │       ├── auth/              # Google Sign-In (CredentialManager) & AuthViewModel
        │       ├── data/              # VaultRepository, RecurringBillsRepository, Analytics, Export
        │       ├── firebase/          # ResilientSyncFlow, AppCheck, error diagnostics, network monitor
        │       ├── friends/           # User discovery, friend requests, E2EE contacts, SMS invites
        │       ├── notifications/     # Local notifications & WorkManager periodic split reminders
        │       ├── security/          # VaultCryptoManager (AES-256-GCM), Biometric, TOTP, DataStore
        │       ├── splits/            # Equal/Custom splits, FriendNetBalanceAggregator, UPI helper
        │       └── ui/                # VaultViewModel, FriendsViewModel, screens/, components/, theme/
        └── test/java/com/example/     # JVM unit & domain tests
```

---

## Getting Started

### Prerequisites
- **Android Studio** (Ladybug or newer) with JDK 11+
- **Android SDK:** `minSdk = 24`, `compileSdk = 36`, `targetSdk = 36`
- A **Firebase Spark (Free Plan)** project with **Authentication (Google Sign-In)** and **Cloud Firestore** enabled

### 1. Firebase Configuration
1. Register Android app package `com.vaultledger.app` in the Firebase Console.
2. Add your debug and release **SHA-1** and **SHA-256** signing fingerprints in Firebase Project Settings so Google Sign-In (`CredentialManager`) succeeds.
3. Download `google-services.json` and place it in `app/google-services.json`.
4. Enable **Google** as a sign-in provider in **Firebase Console → Authentication → Sign-in method**.
5. Publish `firestore.rules` in **Firestore Database → Rules** and create the composite indexes defined in `firestore.indexes.json`.

### 2. Build & Run
```bash
# Build debug APK
./gradlew :app:assembleDebug

# Run pure JVM unit tests
./gradlew :app:testDebugUnitTest --tests "com.example.data.VaultUpgradesPhase3Test" \
  --tests "com.example.data.LedgerFormattingTest" \
  --tests "com.example.splits.CustomSplitAndUpiTest" \
  --tests "com.example.splits.SplitExpenseAndEmailSearchTest"
```

---

## Documentation Index

- **[Architecture & Module Reference](docs/ARCHITECTURE.md)** — MVVM state management, real-time Firestore sync engine, pagination, and background workers.
- **[Firebase Schema & Security Model](docs/FIREBASE_AND_SECURITY.md)** — Complete Firestore collection layout, zero-trust rules, E2EE AES-256-GCM cryptography, and Play Policy compliance.
- **[Features & User Guide](docs/FEATURES_AND_USER_GUIDE.md)** — Walkthrough of Overview, Analytics, Friends & Splits, and Vault Security screens.
