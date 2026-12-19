# Optional Blaze Upgrade: True Background Push Notifications (FCM + Cloud Functions)

VaultLedger works out of the box on the **Firebase Spark (Free)** plan using:

- **Live Firestore Snapshot Alerts:** Instant notifications for incoming chat messages, payment requests, and split nudges while the app is open or recently active.
- **WorkManager Periodic Reminders (`SplitReminderWorker`):** Background checks for unpaid split dues and recurring bills every 6h / 12h / 24h with zero server costs.

If you later want **instant push delivery even when the Android app is force-stopped or killed**, you can optionally upgrade your Firebase project to the **Blaze (pay-as-you-go)** plan and deploy a lightweight Cloud Function + FCM setup.

---

## Architecture Overview

1. **Android Client (FCM Token Registration)**
   - Add `firebase-messaging` to `app/build.gradle.kts` (via the Firebase BoM).
   - Register a `FirebaseMessagingService` subclass in `AndroidManifest.xml` to receive data-only FCM payloads and display encrypted-safe generic notifications (e.g., *"New encrypted message in VaultLedger"* — never transmit plaintext financial amounts or chat bodies in FCM payloads).
   - Store the signed-in user's device token under `/users/{uid}/fcm_tokens/{tokenId}` with owner-only Firestore rules.

2. **Cloud Functions v2 (Blaze Plan)**
   Deploy two Firestore `onDocumentCreated` triggers that wake up recipients via the Firebase Admin SDK (`admin.messaging().sendEachForMulticast`):

   ```ts
   import { onDocumentCreated } from "firebase-functions/v2/firestore";
   import { initializeApp } from "firebase-admin/app";
   import { getFirestore } from "firebase-admin/firestore";
   import { getMessaging } from "firebase-admin/messaging";

   initializeApp();

   export const notifyOnNewChatMessage = onDocumentCreated(
     "conversations/{conversationId}/messages/{messageId}",
     async (event) => {
       const data = event.data?.data();
       if (!data) return;

       const senderUid: string = data.senderUid;
       const participants: string[] = data.participantUids ?? [];
       const recipientUid = participants.find((u) => u !== senderUid);
       if (!recipientUid) return;

       const db = getFirestore();
       const tokenSnaps = await db
         .collection("users")
         .doc(recipientUid)
         .collection("fcm_tokens")
         .get();

       const tokens = tokenSnaps.docs.map((d) => d.id).filter(Boolean);
       if (tokens.length === 0) return;

       // Zero-knowledge push: never decrypt or expose plaintext message/payment content.
       await getMessaging().sendEachForMulticast({
         tokens,
         notification: {
           title: "VaultLedger",
           body:
             data.messageType === "PAYMENT_REQUEST"
               ? "You received a new encrypted payment request."
               : "You have a new end-to-end encrypted message.",
         },
         data: {
           conversationId: event.params.conversationId,
           messageType: String(data.messageType ?? "TEXT"),
         },
       });
     }
   );
   ```

3. **Zero-Knowledge Privacy Guarantee**
   - Because VaultLedger encrypts chat text, receipt images, and payment payloads on-device using ECDH P-256 + AES-256-GCM, Cloud Functions **never see plaintext** and only send generic wake-up notifications referencing `conversationId` or `splitId`.

---

## Cost & Quota Notes

- Firebase Blaze includes a generous monthly free tier (2,000,000 Cloud Function invocations/month and unlimited FCM message delivery).
- Most personal and small-group deployments remain at **$0/month**, though a billing account is required by Firebase to enable Cloud Functions deployments.
