# VaultLedger

**VaultLedger** is a privacy-first Android expense tracker, group bill splitter, and shared lending app built with **Kotlin**, **Jetpack Compose (Material 3)**, and **Firebase Spark (Free Plan)**. Personal expenses, recurring bills, and manual contacts are **end-to-end encrypted (AES-256-GCM)** on the device before syncing to Cloud Firestore.

---

## Key Features

### 1. Encrypted Personal Finance: Income, Accounts, Budgets & Savings Goals
- **AES-256-GCM End-to-End Encryption:** Expenses, income entries, accounts/wallets, savings goals, recurring bills, and manual contacts are encrypted locally before syncing to Cloud Firestore.
- **Accounts & True Cashflow Tracking:** Track **Bank, Cash, Credit Card, UPI Wallet, and Savings** accounts alongside Salary, Freelance, Refund, and Dividend income to monitor real **Net Cashflow**, **Savings Rate %**, and live account balances.
- **Per-Category Budgets & Custom Categories:** Set individual monthly caps per category and create custom categories with icons and colors.
- **Savings Goals & Sinking Funds:** Track Emergency Fund, Vacation, or Gadget targets with target dates, required monthly contribution pacing, progress bars, and 1-tap `+ Contribute`.
- **Full Expense Lifecycle & On-Device OCR:** Log, edit, search, filter, or scan receipts offline with ML Kit (zero broad storage permissions) plus recurring bills with due-now alerts.

### 2. Friends, Group Spaces, Debt Simplification & E2EE Chat
- **Group Spaces & Smart Debt Simplification:** Create multi-friend groups (e.g., *Goa Trip*, *Flatmates*) with a shared expense timeline and a greedy minimum-transfer engine that minimizes total payments needed to settle up.
- **Real-Time E2EE 1:1 Chat & Integrated Payments:** ECDH P-256 + AES-256-GCM encrypted messaging with inline Send Money, Request Payment, Split Expense, UPI Pay, quick emoji reactions, encrypted photo/receipt sharing (zero-permission Photo Picker), and a 60-digit **Safety Number** verification screen.
- **Saved UPI ID Auto-Fill & Chat-to-Ledger Auto-Link:** Save your UPI ID once in your profile for instant Send/Request auto-fill, and log confirmed chat settlements into your personal Income or Expense ledger in one tap.
- **Unified Net Balances & Splits:** Equal or custom/unequal splits with per-friend net balances, UPI deep-links, and confirmation nudges.

### 3. Intelligence & Automation (Firebase AI Logic, CSV Import & Multi-Currency FX)
- **Gemini AI Financial Coach & Smart NL Entry:** Powered by **Firebase AI Logic (`Firebase.ai`)** with App Check (no hardcoded API keys). Type natural-language entries like *"Spent 450 on Swiggy via UPI"* or *"Salary 85000 in HDFC Bank"* for structured auto-fill, and generate personalized monthly coaching insights.
- **CSV Bank Statement Import:** Import `.csv` bank or card statements via Android Storage Access Framework (`OpenDocument`), preview parsed transactions, and bulk-import encrypted records into your ledger.
- **Multi-Currency FX Conversion:** Convert foreign-currency expenses into your base ledger currency with `BigDecimal` precision and customizable exchange rates saved in DataStore.

### 4. Daily Convenience, Widgets, Exports & Security
- **Home Screen Widget & App Shortcuts:** Glanceable Android Home Screen Widget showing today's spend, monthly spend, and remaining budget with an inline privacy mask toggle (`•••`) plus 1-tap **+ Expense** and **Scan Receipt** launchers and long-press App Shortcuts.
- **Live & Background Reminders (Spark Free + Optional Blaze FCM):** Live Firestore snapshot alerts and periodic **Android WorkManager** split reminders work on Firebase Spark Free; see [FCM Push Setup Guide](docs/FCM_PUSH_SETUP.md) for optional killed-app Cloud Functions push delivery.
- **Zero-Permission Exports & Vault Security:** Multi-page PDF statements, RFC-4180 CSV exports, Google Sign-In (`CredentialManager`), Biometric Vault Lock, TOTP 2FA, and PBKDF2 passphrase key backup.

---

## Tech Stack

| Layer | Technology |
|---|---|
| **Language & UI** | Kotlin, Jetpack Compose, Material Design 3, Adaptive Navigation (`NavigationBar` / `NavigationRail`), Android `AppWidgetProvider` |
| **Architecture** | MVVM (`ViewModel` + `StateFlow` / `collectAsStateWithLifecycle`) + Repository Pattern |
| **Backend & AI** | Firebase Auth (Google Sign-In), Cloud Firestore (Offline Persistence + Real-Time Snapshots), **Firebase AI Logic (`Firebase.ai`)**, Firebase App Check |
| **Security & Crypto** | Android Keystore / AES-256-GCM (`VaultCryptoManager`), ECDH P-256 + HKDF (`ChatCryptoManager`), Safety Numbers, `androidx.biometric`, RFC 6238 TOTP |
| **On-Device ML & I/O** | Google ML Kit Text Recognition (on-device OCR), `PickVisualMedia`, SAF `OpenDocument` CSV importer, `PdfDocument`, `FileProvider` |
| **Background & Prefs** | AndroidX WorkManager (`SplitReminderWorker`), Jetpack DataStore Preferences |
| **Testing** | JUnit 4, Kotlin Coroutines Test, Robolectric |

---

## Documentation Index

- **[Architecture & Module Reference](docs/ARCHITECTURE.md)** — MVVM state management, real-time Firestore sync engine, pagination, and background workers.
- **[E2EE Chat & Payments Architecture](docs/CHAT_ARCHITECTURE.md)** — ECDH P-256 key agreement, AES-256-GCM message/photo encryption, Safety Numbers, and payment cards.
- **[Firebase Schema & Security Model](docs/FIREBASE_AND_SECURITY.md)** — Complete Firestore collection layout, zero-trust rules, E2EE cryptography, and Play Policy compliance.
- **[Optional Blaze Push Notifications (FCM)](docs/FCM_PUSH_SETUP.md)** — Spark Free live/WorkManager notifications vs optional Blaze Cloud Functions v2 FCM deployment guide.
- **[Features & User Guide](docs/FEATURES_AND_USER_GUIDE.md)** — Walkthrough of Overview, Analytics, Friends & Groups, Chat, and Vault Security screens.
