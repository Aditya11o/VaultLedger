const fs = require("fs");
const test = require("node:test");
const assert = require("node:assert/strict");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");

const DATABASE_ID = "ai-studio-android-pennywis-7224c73a-f6f7-4647-8b1a-cc3ae27e3d36";
const PROJECT_ID = "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";
const MALLORY_UID = "mallory_uid_003";

let testEnv;

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: "127.0.0.1",
      port: 8085,
      rules: fs.readFileSync("firestore.rules", "utf8"),
    },
  });
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

test.after(async () => {
  await testEnv.cleanup();
});

function dbFor(uid) {
  const ctx = uid ? testEnv.authenticatedContext(uid) : testEnv.unauthenticatedContext();
  return ctx.firestore({ databaseId: DATABASE_ID });
}

test("1. Unauthenticated access is completely denied across all collections", async () => {
  const unauthDb = dbFor(null);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("expenses").get());
  await assertFails(unauthDb.collection("shared_ledgers").doc("ledger_1").get());
  await assertFails(unauthDb.collection("ledger_invites").doc("VL-ABC123").get());
});

test("2. Owner can manage profile, custom categories, and E2EE expenses while outsiders are blocked", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Vance",
      email: "alice@example.com",
      currencyCode: "USD",
      monthlyBudgetCents: 350000,
      budgetAlertThresholdPct: 80,
      e2eeEnabled: true,
      e2eeKeyFingerprint: "A1B2-C3D4-E5F6",
      biometricLockEnabled: true,
      twoFactorEnabled: false,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Outsider cannot read or write Alice's profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(aliceDb.collection("users").get()); // No listing users collection

  // Alice creates a custom category
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("categories").doc("cat_dining").set({
      name: "Dining",
      iconKey: "restaurant",
      colorHex: "#10B981",
      monthlyBudgetCents: 60000,
      customCategory: true,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Invalid color hex or missing fields rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("categories").doc("cat_bad").set({
      name: "Bad",
      iconKey: "restaurant",
      colorHex: "not-hex",
      monthlyBudgetCents: 60000,
      customCategory: true,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Alice writes an encrypted expense
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_1").set({
      categoryId: "cat_dining",
      monthKey: "2026-12",
      occurredAtMs: now,
      encryptedPayload: "v1:BASE64_IV:BASE64_CIPHERTEXT",
      encryptionVersion: 1,
      receiptScanned: true,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Alice lists her expenses; Bob cannot read or list Alice's expenses
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("expenses").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("expenses").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_1").get());
});

test("3. Shared lending ledger batch create, invite join, append-only entry, and archive lock", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();
  const ledgerId = "ledger_trip_1";
  const inviteCode = "VL-7K9M2P";

  // Atomic batch creating shared ledger + single-doc invite
  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    ownerUid: ALICE_UID,
    title: "Tokyo Trip Split",
    friendName: "Bob Chen",
    inviteCode,
    currencyCode: "USD",
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice Vance" },
    lendCount: 0,
    borrowCount: 0,
    settledCount: 0,
    totalLentCents: 0,
    totalBorrowedCents: 0,
    netBalanceCents: 0,
    reminderIntervalDays: 7,
    nextReminderAtMs: now + 7 * 86400000,
    status: "active",
    createdAtMs: now,
    updatedAtMs: now,
  });
  batch.set(aliceDb.collection("ledger_invites").doc(inviteCode), {
    ledgerId,
    ownerUid: ALICE_UID,
    title: "Tokyo Trip Split",
    createdAtMs: now,
  });
  await assertSucceeds(batch.commit());

  // Listing invites is forbidden; single-doc lookup is allowed
  await assertFails(bobDb.collection("ledger_invites").get());
  const inviteSnap = await assertSucceeds(bobDb.collection("ledger_invites").doc(inviteCode).get());
  assert.equal(inviteSnap.data().ledgerId, ledgerId);

  // Bob joins using the invite action
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice Vance", [BOB_UID]: "Bob Chen" },
      updatedAtMs: now + 1000,
    })
  );

  // Bob cannot tamper with netBalanceCents during a join or mutate immutable entries
  await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_1").set({
      ledgerId,
      memberUids: [ALICE_UID, BOB_UID],
      createdByUid: ALICE_UID,
      createdByName: "Alice Vance",
      entryType: "lend",
      amountCents: 4500,
      note: "Ramen & train tickets",
      occurredAtMs: now + 2000,
      createdAtMs: now + 2000,
    })
  );

  // Entries are append-only: updates must fail
  await assertFails(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_1").update({
      amountCents: 99999,
    })
  );

  // Alice updates running counters and archives the ledger
  await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).update({
      lendCount: 1,
      totalLentCents: 4500,
      netBalanceCents: 4500,
      status: "archived",
      updatedAtMs: now + 3000,
    })
  );

  // Once archived, further mutations must fail (terminal status lock)
  await assertFails(
    aliceDb.collection("shared_ledgers").doc(ledgerId).update({
      lendCount: 2,
      updatedAtMs: now + 4000,
    })
  );
});

test("4. Outsider cannot read, list, or inject entries into another user's shared ledger", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const malloryDb = dbFor(MALLORY_UID);
  const now = Date.now();
  const ledgerId = "ledger_private_9";
  const inviteCode = "VL-9Z8X7C";

  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    ownerUid: ALICE_UID,
    title: "Rent Share",
    friendName: "Roommate",
    inviteCode,
    currencyCode: "USD",
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice" },
    lendCount: 0,
    borrowCount: 0,
    settledCount: 0,
    totalLentCents: 0,
    totalBorrowedCents: 0,
    netBalanceCents: 0,
    reminderIntervalDays: 7,
    nextReminderAtMs: now + 7 * 86400000,
    status: "active",
    createdAtMs: now,
    updatedAtMs: now,
  });
  batch.set(aliceDb.collection("ledger_invites").doc(inviteCode), {
    ledgerId,
    ownerUid: ALICE_UID,
    title: "Rent Share",
    createdAtMs: now,
  });
  await assertSucceeds(batch.commit());

  await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_1").set({
      ledgerId,
      memberUids: [ALICE_UID],
      createdByUid: ALICE_UID,
      createdByName: "Alice",
      entryType: "lend",
      amountCents: 120000,
      note: "Monthly rent advance",
      occurredAtMs: now + 100,
      createdAtMs: now + 100,
    })
  );

  // Mallory cannot read the ledger, direct entries, unfiltered entries, or spoofed Alice query
  await assertFails(malloryDb.collection("shared_ledgers").doc(ledgerId).get());
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_1").get()
  );
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).collection("entries").get()
  );
  await assertFails(
    malloryDb
      .collection("shared_ledgers")
      .doc(ledgerId)
      .collection("entries")
      .where("memberUids", "array-contains", ALICE_UID)
      .get()
  );

  // Mallory cannot inject an entry without being a member
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_evil").set({
      ledgerId,
      memberUids: [ALICE_UID],
      createdByUid: MALLORY_UID,
      createdByName: "Mallory",
      entryType: "settlement",
      amountCents: 120000,
      note: "Spoofed settlement",
      occurredAtMs: now + 500,
      createdAtMs: now + 500,
    })
  );
});

test("5. Newly joined collaborator can read historical pre-join entries and record new activity", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();
  const ledgerId = "ledger_history_5";
  const inviteCode = "VL-H1ST55";

  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    ownerUid: ALICE_UID,
    title: "House Groceries",
    friendName: "Bob",
    inviteCode,
    currencyCode: "USD",
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice" },
    lendCount: 0,
    borrowCount: 0,
    settledCount: 0,
    totalLentCents: 0,
    totalBorrowedCents: 0,
    netBalanceCents: 0,
    reminderIntervalDays: 7,
    nextReminderAtMs: now + 7 * 86400000,
    status: "active",
    createdAtMs: now,
    updatedAtMs: now,
  });
  batch.set(aliceDb.collection("ledger_invites").doc(inviteCode), {
    ledgerId,
    ownerUid: ALICE_UID,
    title: "House Groceries",
    createdAtMs: now,
  });
  await assertSucceeds(batch.commit());

  // Alice records an entry BEFORE Bob joins (entry.memberUids only contains [ALICE_UID])
  await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_pre_join").set({
      ledgerId,
      memberUids: [ALICE_UID],
      createdByUid: ALICE_UID,
      createdByName: "Alice",
      entryType: "lend",
      amountCents: 2500,
      note: "Costco run before Bob joined",
      occurredAtMs: now + 100,
      createdAtMs: now + 100,
    })
  );

  // Before joining, Bob CANNOT read the ledger or historical entry
  await assertFails(bobDb.collection("shared_ledgers").doc(ledgerId).get());
  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_pre_join").get()
  );
  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").get()
  );

  // Bob joins directly via invite update without a prior get (dot-path memberNames key)
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [ALICE_UID, BOB_UID],
      [`memberNames.${BOB_UID}`]: "Bob",
      updatedAtMs: now + 500,
    })
  );

  // After joining, Bob CAN read and list the historical pre-join entry!
  const histDoc = await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_pre_join").get()
  );
  assert.equal(histDoc.data().amountCents, 2500);

  const histList = await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").orderBy("occurredAtMs", "desc").get()
  );
  assert.equal(histList.size, 1);

  // Bob can also create a new entry referencing current memberUids
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_post_join").set({
      ledgerId,
      memberUids: [ALICE_UID, BOB_UID],
      createdByUid: BOB_UID,
      createdByName: "Bob",
      entryType: "lend",
      amountCents: 1500,
      note: "Coffee beans",
      occurredAtMs: now + 1000,
      createdAtMs: now + 1000,
    })
  );

  // Alice still has full read and owner delete access
  const aliceList = await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").get()
  );
  assert.equal(aliceList.size, 2);
  await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_post_join").delete()
  );
});

test("6. Join tampering and unauthorized/unauthenticated entry access remain strictly denied", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const malloryDb = dbFor(MALLORY_UID);
  const unauthDb = dbFor(null);
  const now = Date.now();
  const ledgerId = "ledger_guard_6";
  const inviteCode = "VL-GRD666";

  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    ownerUid: ALICE_UID,
    title: "Ski Cabin",
    friendName: "Bob",
    inviteCode,
    currencyCode: "USD",
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice" },
    lendCount: 0,
    borrowCount: 0,
    settledCount: 0,
    totalLentCents: 0,
    totalBorrowedCents: 0,
    netBalanceCents: 0,
    reminderIntervalDays: 7,
    nextReminderAtMs: now + 7 * 86400000,
    status: "active",
    createdAtMs: now,
    updatedAtMs: now,
  });
  batch.set(aliceDb.collection("ledger_invites").doc(inviteCode), {
    ledgerId,
    ownerUid: ALICE_UID,
    title: "Ski Cabin",
    createdAtMs: now,
  });
  await assertSucceeds(batch.commit());

  await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_1").set({
      ledgerId,
      memberUids: [ALICE_UID],
      createdByUid: ALICE_UID,
      createdByName: "Alice",
      entryType: "lend",
      amountCents: 5000,
      note: "Lift pass",
      occurredAtMs: now + 100,
      createdAtMs: now + 100,
    })
  );

  // Unauthenticated callers cannot read or list entries
  await assertFails(
    unauthDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_1").get()
  );
  await assertFails(
    unauthDb.collection("shared_ledgers").doc(ledgerId).collection("entries").get()
  );

  // Mallory cannot overwrite Alice's display name while attempting to join
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [ALICE_UID, MALLORY_UID],
      memberNames: { [ALICE_UID]: "Spoofed Alice", [MALLORY_UID]: "Mallory" },
      updatedAtMs: now + 200,
    })
  );

  // Mallory still cannot read or list entries
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("entry_1").get()
  );
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).collection("entries").get()
  );

  // Archive the ledger; nobody can join an archived ledger
  await assertSucceeds(
    aliceDb.collection("shared_ledgers").doc(ledgerId).update({
      status: "archived",
      updatedAtMs: now + 300,
    })
  );
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [ALICE_UID, MALLORY_UID],
      [`memberNames.${MALLORY_UID}`]: "Mallory",
      updatedAtMs: now + 400,
    })
  );
});

test("7. Server-authoritative invite join succeeds despite client clock skew and rejects forged timestamps", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const malloryDb = dbFor(MALLORY_UID);
  const { FieldValue, Timestamp } = aliceDb.app.firebase.firestore;
  const serverTimestamp = () => FieldValue.serverTimestamp();
  const arrayUnion = (...vals) => FieldValue.arrayUnion(...vals);
  // Simulate Alice's device clock being 2 hours ahead of Bob's device clock
  const futureAliceClock = Date.now() + 2 * 60 * 60 * 1000;
  const ledgerId = "ledger_skew_7";
  const inviteCode = "VL-SKW777";

  const batch = aliceDb.batch();
  batch.set(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    ownerUid: ALICE_UID,
    title: "Clock Skew Dinner",
    friendName: "Bob",
    inviteCode,
    currencyCode: "USD",
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice" },
    lendCount: 0,
    borrowCount: 0,
    settledCount: 0,
    totalLentCents: 0,
    totalBorrowedCents: 0,
    netBalanceCents: 0,
    reminderIntervalDays: 7,
    nextReminderAtMs: futureAliceClock + 7 * 86400000,
    status: "active",
    createdAtMs: futureAliceClock,
    updatedAtMs: futureAliceClock + 60000,
  });
  batch.set(aliceDb.collection("ledger_invites").doc(inviteCode), {
    ledgerId,
    ownerUid: ALICE_UID,
    title: "Clock Skew Dinner",
    createdAtMs: futureAliceClock,
  });
  await assertSucceeds(batch.commit());

  // Legacy client-clock join with lagging clock fails against future updatedAtMs
  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: arrayUnion(BOB_UID),
      [`memberNames.${BOB_UID}`]: "Bob",
      updatedAtMs: Date.now(),
    })
  );

  // Forged client Timestamp for lastJoinedAt must be rejected (must equal server request.time)
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: arrayUnion(MALLORY_UID),
      [`memberNames.${MALLORY_UID}`]: "Mallory",
      lastJoinedAt: Timestamp.fromMillis(Date.now() - 60000),
    })
  );

  // Empty member name must be rejected
  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: arrayUnion(BOB_UID),
      [`memberNames.${BOB_UID}`]: "",
      lastJoinedAt: serverTimestamp(),
    })
  );

  // Server-authoritative join using FieldValue.serverTimestamp() succeeds regardless of clock skew
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: arrayUnion(BOB_UID),
      [`memberNames.${BOB_UID}`]: "Bob",
      lastJoinedAt: serverTimestamp(),
    })
  );

  // Subsequent member activity update preserves lastJoinedAt and passes strict rules
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      borrowCount: 1,
      totalBorrowedCents: 2000,
      netBalanceCents: -2000,
      updatedAtMs: futureAliceClock + 120000,
    })
  );

  // Member activity cannot forge or overwrite lastJoinedAt
  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      borrowCount: 2,
      totalBorrowedCents: 3000,
      netBalanceCents: -3000,
      updatedAtMs: futureAliceClock + 180000,
      lastJoinedAt: Timestamp.fromMillis(Date.now()),
    })
  );
});

test("8. F2 User directory enforces opt-in discoverability and rejects private fields", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const unauthDb = dbFor(null);
  const now = Date.now();

  // Alice opts in to name discoverability (minimal fields only)
  await assertSucceeds(
    aliceDb.collection("user_directory").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Vance",
      normalizedDisplayName: "alice vance",
      discoverabilityEnabled: true,
      phoneDiscoverabilityEnabled: false,
      phoneVerified: false,
      updatedAtMs: now,
    })
  );

  // Bob opts OUT of discoverability
  await assertSucceeds(
    bobDb.collection("user_directory").doc(BOB_UID).set({
      uid: BOB_UID,
      displayName: "Bob Private",
      normalizedDisplayName: "bob private",
      discoverabilityEnabled: false,
      phoneDiscoverabilityEnabled: false,
      phoneVerified: false,
      updatedAtMs: now,
    })
  );

  // Rejects storing email or phoneNumber in public directory
  await assertFails(
    aliceDb.collection("user_directory").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Vance",
      normalizedDisplayName: "alice vance",
      email: "alice@example.com",
      discoverabilityEnabled: true,
      phoneDiscoverabilityEnabled: false,
      phoneVerified: false,
      updatedAtMs: now + 10,
    })
  );

  // Rejects enabling phoneDiscoverabilityEnabled when phoneVerified == false
  await assertFails(
    aliceDb.collection("user_directory").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Vance",
      normalizedDisplayName: "alice vance",
      discoverabilityEnabled: true,
      phoneDiscoverabilityEnabled: true,
      phoneVerified: false,
      updatedAtMs: now + 20,
    })
  );

  // Bob can query discoverable users (sees Alice)
  const listRes = await assertSucceeds(
    bobDb
      .collection("user_directory")
      .where("discoverabilityEnabled", "==", true)
      .get()
  );
  assert.equal(listRes.size, 1);
  assert.equal(listRes.docs[0].id, ALICE_UID);

  // Alice CANNOT read Bob's non-discoverable directory doc, and unfiltered list fails
  await assertFails(aliceDb.collection("user_directory").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("user_directory").get());

  // Unauthenticated caller cannot read directory
  await assertFails(unauthDb.collection("user_directory").doc(ALICE_UID).get());
});

test("9. F2 Private manual contacts are strictly owner-isolated and E2EE validated", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();
  const contactId = "cnt_a1b2c3d4e5f60001";

  // Alice creates an E2EE manual contact
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).set({
      contactType: "MANUAL_CONTACT",
      displayName: "Priya Sharma",
      encryptedContactPayload: "v1:BASE64IV:BASE64CIPHERTEXT",
      encryptionVersion: 1,
      inviteStatus: "NONE",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Rejects manual contact missing encryptedContactPayload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc("cnt_badcontact0001").set({
      contactType: "MANUAL_CONTACT",
      displayName: "Plaintext Contact",
      inviteStatus: "NONE",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Outsider Bob cannot read, list, update, or delete Alice's contacts
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).get()
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("friends").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).update({
      displayName: "Hacked",
      updatedAtMs: now + 100,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).delete()
  );
});

test("10. F2 Deterministic friend requests, reciprocal atomic accept, and anti-forgery guards", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const malloryDb = dbFor(MALLORY_UID);
  const now = Date.now();
  const reqId = ALICE_UID < BOB_UID ? `${ALICE_UID}_${BOB_UID}` : `${BOB_UID}_${ALICE_UID}`;

  // Self-request rejected
  await assertFails(
    aliceDb.collection("friend_requests").doc(`${ALICE_UID}_${ALICE_UID}`).set({
      fromUid: ALICE_UID,
      fromDisplayName: "Alice",
      toUid: ALICE_UID,
      toDisplayName: "Alice",
      participantUids: [ALICE_UID, ALICE_UID],
      status: "PENDING",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Non-deterministic ID rejected
  await assertFails(
    aliceDb.collection("friend_requests").doc("random_id_123").set({
      fromUid: ALICE_UID,
      fromDisplayName: "Alice",
      toUid: BOB_UID,
      toDisplayName: "Bob",
      participantUids: [ALICE_UID, BOB_UID],
      status: "PENDING",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Mallory cannot forge a registered friend record in Alice's friends without an accepted request
  await assertFails(
    malloryDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${MALLORY_UID}`).set({
      contactType: "REGISTERED",
      linkedUid: MALLORY_UID,
      displayName: "Mallory",
      inviteStatus: "LINKED",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Alice sends valid deterministic friend request to Bob
  await assertSucceeds(
    aliceDb.collection("friend_requests").doc(reqId).set({
      fromUid: ALICE_UID,
      fromDisplayName: "Alice",
      toUid: BOB_UID,
      toDisplayName: "Bob",
      participantUids: [ALICE_UID, BOB_UID],
      status: "PENDING",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Mallory cannot read or accept Alice->Bob request
  await assertFails(malloryDb.collection("friend_requests").doc(reqId).get());
  await assertFails(
    malloryDb.collection("friend_requests").doc(reqId).update({
      status: "ACCEPTED",
      updatedAtMs: now + 100,
    })
  );

  // Sender Alice cannot self-accept her own outgoing request
  await assertFails(
    aliceDb.collection("friend_requests").doc(reqId).update({
      status: "ACCEPTED",
      updatedAtMs: now + 100,
    })
  );

  // Recipient Bob atomically accepts AND creates reciprocal registered friend entries
  const acceptBatch = bobDb.batch();
  acceptBatch.update(bobDb.collection("friend_requests").doc(reqId), {
    status: "ACCEPTED",
    updatedAtMs: now + 200,
  });
  acceptBatch.set(bobDb.collection("users").doc(BOB_UID).collection("friends").doc(`reg_${ALICE_UID}`), {
    contactType: "REGISTERED",
    linkedUid: ALICE_UID,
    displayName: "Alice",
    inviteStatus: "LINKED",
    createdAtMs: now + 200,
    updatedAtMs: now + 200,
  });
  acceptBatch.set(bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`), {
    contactType: "REGISTERED",
    linkedUid: BOB_UID,
    displayName: "Bob",
    inviteStatus: "LINKED",
    createdAtMs: now + 200,
    updatedAtMs: now + 200,
  });
  await assertSucceeds(acceptBatch.commit());

  // Reciprocal unfriend: Alice can atomically delete both reg_ entries and the ACCEPTED request
  const removeBatch = aliceDb.batch();
  removeBatch.delete(aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`));
  removeBatch.delete(aliceDb.collection("users").doc(BOB_UID).collection("friends").doc(`reg_${ALICE_UID}`));
  removeBatch.delete(aliceDb.collection("friend_requests").doc(reqId));
  await assertSucceeds(removeBatch.commit());
});

test("11. F2 Opaque invitation tokens enforce non-enumeration, expiry, and single-use redemption", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();
  const validToken = "OpaqueToken_192BitSafe_ABCdef123456";
  const expiredToken = "ExpiredToken_192BitSafe_XYZ987654321";

  // Short/weak token ID rejected
  await assertFails(
    aliceDb.collection("account_link_tokens").doc("short123").set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_12345678",
      status: "ACTIVE",
      expiresAtMs: now + 86400000,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Valid opaque token created by Alice
  await assertSucceeds(
    aliceDb.collection("account_link_tokens").doc(validToken).set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_12345678",
      status: "ACTIVE",
      expiresAtMs: now + 7 * 86400000,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Expired token created (in the past)
  await assertSucceeds(
    aliceDb.collection("account_link_tokens").doc(expiredToken).set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_12345678",
      status: "ACTIVE",
      expiresAtMs: now - 1000,
      createdAtMs: now - 86400000,
      updatedAtMs: now - 86400000,
    })
  );

  // Listing tokens is strictly prohibited
  await assertFails(bobDb.collection("account_link_tokens").get());

  // Owner cannot redeem own token
  await assertFails(
    aliceDb.collection("account_link_tokens").doc(validToken).update({
      status: "REDEEMED",
      redeemedByUid: ALICE_UID,
      updatedAtMs: now + 50,
    })
  );

  // Expired token redemption rejected by server request.time check
  await assertFails(
    bobDb.collection("account_link_tokens").doc(expiredToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 50,
    })
  );

  // Bob successfully redeems active, unexpired token
  await assertSucceeds(
    bobDb.collection("account_link_tokens").doc(validToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 100,
    })
  );

  // Second redemption attempt fails (single-use)
  await assertFails(
    bobDb.collection("account_link_tokens").doc(validToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 200,
    })
  );
});

test("12. F2 Server-only phone_index and rate_limits collections are completely denied to all clients", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const unauthDb = dbFor(null);

  await assertFails(aliceDb.collection("phone_index").doc("hmac_digest_abc").get());
  await assertFails(aliceDb.collection("phone_index").get());
  await assertFails(
    aliceDb.collection("phone_index").doc("hmac_digest_abc").set({
      uid: ALICE_UID,
      phoneDiscoverabilityEnabled: true,
      updatedAtMs: Date.now(),
    })
  );
  await assertFails(unauthDb.collection("phone_index").doc("hmac_digest_abc").get());

  await assertFails(aliceDb.collection("rate_limits").doc(`phone_lookup_${ALICE_UID}`).get());
  await assertFails(
    aliceDb.collection("rate_limits").doc(`phone_lookup_${ALICE_UID}`).set({
      count: 0,
      windowStartMs: Date.now(),
    })
  );
});

test("13. F2 Re-invitation revokes prior ACTIVE token, blocks redeeming REVOKED token, and protects REDEEMED tokens from revocation", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();
  const oldToken = "OldInviteToken_192BitSafe_AAA111222";
  const newToken = "NewInviteToken_192BitSafe_BBB333444";

  // Alice creates initial manual contact + initial ACTIVE token
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc("cnt_reinvite01").set({
      contactType: "MANUAL_CONTACT",
      displayName: "Rohan",
      encryptedContactPayload: "v1:iv_reinv:cipher_reinv",
      encryptionVersion: 1,
      inviteStatus: "INVITE_DRAFTED",
      activeInviteToken: oldToken,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("account_link_tokens").doc(oldToken).set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_reinvite01",
      status: "ACTIVE",
      expiresAtMs: now + 7 * 86400000,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Alice re-invites atomically: revokes oldToken, creates newToken, updates contact activeInviteToken
  const reinviteBatch = aliceDb.batch();
  reinviteBatch.update(aliceDb.collection("account_link_tokens").doc(oldToken), {
    status: "REVOKED",
    updatedAtMs: now + 100,
  });
  reinviteBatch.set(aliceDb.collection("account_link_tokens").doc(newToken), {
    ownerUid: ALICE_UID,
    ownerDisplayName: "Alice",
    contactId: "cnt_reinvite01",
    status: "ACTIVE",
    expiresAtMs: now + 7 * 86400000,
    createdAtMs: now + 100,
    updatedAtMs: now + 100,
  });
  reinviteBatch.update(aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc("cnt_reinvite01"), {
    inviteStatus: "INVITE_DRAFTED",
    activeInviteToken: newToken,
    updatedAtMs: now + 100,
  });
  await assertSucceeds(reinviteBatch.commit());

  // Bob CANNOT redeem the revoked oldToken
  await assertFails(
    bobDb.collection("account_link_tokens").doc(oldToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 200,
    })
  );

  // Bob CAN redeem the latest newToken
  await assertSucceeds(
    bobDb.collection("account_link_tokens").doc(newToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 200,
    })
  );

  // Alice CANNOT revoke an already-REDEEMED token (preserves audit history)
  await assertFails(
    aliceDb.collection("account_link_tokens").doc(newToken).update({
      status: "REVOKED",
      updatedAtMs: now + 300,
    })
  );
});

test("14. F2 Discovery settings accept server-authoritative updatedAt timestamp and reject forged client timestamps", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const { FieldValue, Timestamp } = aliceDb.app.firebase.firestore;
  const serverTimestamp = () => FieldValue.serverTimestamp();
  const now = Date.now();

  // Seed Alice's /users/{uid}
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Vance",
      email: "alice@example.com",
      currencyCode: "USD",
      monthlyBudgetCents: 250000,
      budgetAlertThresholdPct: 80,
      e2eeEnabled: true,
      e2eeKeyFingerprint: "fp_alice_1234",
      biometricLockEnabled: false,
      twoFactorEnabled: false,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Server-authoritative FieldValue.serverTimestamp() succeeds on user_directory and users
  await assertSucceeds(
    aliceDb.collection("user_directory").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Vance",
      normalizedDisplayName: "alice vance",
      discoverabilityEnabled: true,
      phoneDiscoverabilityEnabled: false,
      phoneVerified: false,
      updatedAtMs: now + 10,
      updatedAt: serverTimestamp(),
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      discoverabilityEnabled: true,
      phoneDiscoverabilityEnabled: false,
      phoneVerified: false,
      updatedAtMs: now + 10,
      updatedAt: serverTimestamp(),
    })
  );

  // Forged client-supplied Timestamp (not serverTimestamp()) MUST be rejected by request.time check
  await assertFails(
    aliceDb.collection("user_directory").doc(ALICE_UID).update({
      discoverabilityEnabled: false,
      updatedAtMs: now + 20,
      updatedAt: Timestamp.fromMillis(now - 3600000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      discoverabilityEnabled: false,
      updatedAtMs: now + 20,
      updatedAt: Timestamp.fromMillis(now - 3600000),
    })
  );
});




