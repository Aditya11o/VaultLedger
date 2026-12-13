# VaultLedger Features & User Guide

VaultLedger is organized into four primary tabs: **Overview**, **Analytics**, **Friends**, and **Vault**.

---

## 1. Overview Tab

### Monthly Spending Hero Card
- Displays total spending for the current month, remaining budget (or over-budget amount), progress bar, E2EE status pill (`E2EE Active` / `Key Locked`), and live Firestore sync status pill.
- Tap the **Edit (pencil)** icon on the hero card to configure your monthly budget cap, alert threshold (50%–100%), and preferred currency (`INR`, `USD`, `EUR`, `GBP`, `CAD`, `JPY`).
  - On first sign-in, VaultLedger automatically selects your local currency from your phone's region (e.g., **₹ INR** in India with a ₹25,000 default cap).
- Quick CTAs: **Scan Receipt** (on-device ML Kit OCR) and **Log Expense**.

### Logging & Editing Expenses
- Tap **Log Expense** or the **`+` FAB** to open the expense sheet:
  - Enter Merchant, Amount, Category, Payment Method (`UPI`, `Card`, `Cash`, `Google Pay`, `Bank Transfer`), **Date** (using the Calendar Date Picker), and Encrypted Notes.
  - Optionally scan a receipt with **Camera** or **Photos** to pre-fill fields offline.
  - Optionally split the bill with connected friends (see Section 3 below).
- **Edit Existing Expense:** Tap any decrypted expense card or its **Edit (pencil)** icon to modify merchant, amount, category, payment method, note, or date and re-encrypt it to the cloud.

### Encrypted Recurring Bills
- Expand the **Recurring Bills** card on Overview to manage regular expenses like house rent, streaming subscriptions, or daily commute.
- Tap **Add** to define bill name, amount, cadence (**Daily**, **Weekly**, **Monthly**, **Yearly**), category, and payment method.
- Due bills are highlighted automatically. Tap **Log Now** (or **Log Due Bill**) to record the encrypted expense immediately and advance the next due date.
- Pause, resume, edit, or delete recurring bills anytime.

### Live Transaction Search & Filtering
- Use the **Search bar** above your transaction list to filter instantly by merchant, note, category name, payment method, date (e.g., `Mar 15` or `2026-03`), or amount.
- Combine search with **Category Filter Chips** to narrow results further.

---

## 2. Analytics Tab

- **Month Switcher:** Navigate backward/forward across months with live month-scoped Firestore queries.
- **KPI Strip:** Daily average spend and projected month-end total with Month-over-Month percentage change.
- **Charts:** Category breakdown donut chart and daily spending velocity bar chart.
- **Spending Categories:** Create, edit, or delete custom categories with custom icons, colors, and monthly caps.
- **Export Monthly Statement:** Tap **Export** and choose from three formats:
  1. **PDF Statement** — Multi-page A4 formatted report with KPI summary, category breakdown, and itemized transactions table.
  2. **CSV Spreadsheet** — RFC-4180 UTF-8 CSV ready for Excel or Google Sheets.
  3. **Plain Text Summary** — Concise text recap for WhatsApp/messaging apps.

---

## 3. Friends Tab (Friends, Splits, Requests, Contacts, Lending)

### Connecting Friends
- **Friends:** Search registered VaultLedger users by **Display Name**, **Email ID**, or **`@Username`**, and send friend requests.
- **Requests:** Accept/reject incoming requests or cancel outgoing requests.
- **Contacts:** Store private E2EE manual contacts and send opaque SMS invite links (`ACTION_SENDTO`).

### Group Bill Splits & Net Balances (`Splits` Sub-Tab)
1. **Create a Split:** When logging an expense, select one or more connected friends:
   - **Equal Split:** Automatically divides total across you + selected friends.
   - **Custom Amounts:** Assign exact per-person amounts (e.g., snacks + tea ₹40 for one friend, ₹15 for others) with a live balance check and **Auto-fill Equal** helper.
   - **Your UPI ID (Optional):** Attach your UPI ID once (saved automatically for future splits) so friends get 1-tap UPI payment.
2. **Net Balance per Friend:** Combines all open bills with each friend into a single summary card:
   - Payer can tap **Settle All (N Bills)** to mark every unpaid bill for that friend as Paid and stop all reminders in one transaction.
   - Debtor can tap **Pay ₹X UPI** to launch GPay/PhonePe/Paytm with the exact net amount pre-filled, or **I've Paid All (N)** to notify the friend.
3. **Individual Split Actions:**
   - **Debtor view:** **Pay via UPI** + **I've Paid** (sends a live confirmation nudge and pauses debtor reminders while awaiting confirmation).
   - **Payer view:** **Confirm Paid** / **Not Received** (when a friend claims paid), **Mark Paid**, **Remind** (live ping), or **Share** (WhatsApp/SMS reminder text).

### Shared Lending (`Lending` Sub-Tab)
- Create shared lend/borrow ledgers, invite a friend with a `VL-XXXXXX` code, record lent/borrowed/settlement entries, reverse mistaken entries, and set settlement reminder schedules.

---

## 4. Vault Tab (Security & Preferences)

- **Appearance:** Switch between **System**, **Light**, and **Dark** themes.
- **Background Payment Reminders:** Toggle periodic WorkManager checks, pick interval (**6h / 12h / 24h**), or tap **Check Now**.
- **Default UPI ID:** Save or update your default UPI ID for future bill splits.
- **E2EE Key Management:** Create/restore a passphrase-wrapped cloud key backup, reveal/copy your 64-char hex recovery key, or import a key on a new device.
- **Biometric Vault Lock & Two-Factor Verification (TOTP):** Protect app entry with biometrics and gate sensitive actions behind a 6-digit authenticator code.
