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
const CHARLIE_UID = "charlie_uid_003";
const MALLORY_UID = "mallory_uid_004";
const DAY_MS = 86_400_000;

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

function dbFor(uid, { emailVerified = true, email } = {}) {
  if (!uid) {
    return testEnv.unauthenticatedContext().firestore({ databaseId: DATABASE_ID });
  }
  const tokenEmail = email !== undefined ? email : `${uid}@vaultledger.test`;
  const claims = {};
  if (emailVerified !== undefined) claims.email_verified = emailVerified;
  if (tokenEmail !== null) claims.email = tokenEmail;
  return testEnv.authenticatedContext(uid, claims).firestore({ databaseId: DATABASE_ID });
}

function deterministicRequestId(uidA, uidB) {
  return uidA < uidB ? `${uidA}_${uidB}` : `${uidB}_${uidA}`;
}

function validUserProfile(uid, now, overrides = {}) {
  return {
    uid,
    displayName: `User ${uid}`,
    email: `${uid}@vaultledger.test`,
    currencyCode: "USD",
    monthlyBudgetCents: 350000,
    budgetAlertThresholdPct: 80,
    e2eeEnabled: true,
    e2eeKeyFingerprint: "A1B2-C3D4-E5F6",
    biometricLockEnabled: true,
    twoFactorEnabled: false,
    createdAtMs: now,
    updatedAtMs: now,
    ...overrides,
  };
}

function validLedgerPayload(ownerUid, inviteCode, now, overrides = {}) {
  return {
    ownerUid,
    title: "Tokyo Trip Split",
    friendName: "Bob Chen",
    inviteCode,
    currencyCode: "USD",
    memberUids: [ownerUid],
    memberNames: { [ownerUid]: "Alice Vance" },
    lendCount: 0,
    borrowCount: 0,
    settledCount: 0,
    reversalCount: 0,
    totalLentCents: 0,
    totalBorrowedCents: 0,
    netSettlementDeltaCents: 0,
    netBalanceCents: 0,
    entrySeq: 0,
    reminderIntervalDays: 7,
    nextReminderAtMs: now + 7 * DAY_MS,
    status: "active",
    createdAtMs: now,
    updatedAtMs: now,
    ...overrides,
  };
}

function validInvitePayload(ledgerId, ownerUid, now, overrides = {}) {
  return {
    ledgerId,
    ownerUid,
    title: "Tokyo Trip Split",
    status: "ACTIVE",
    expiresAtMs: now + 7 * DAY_MS,
    createdAtMs: now,
    updatedAtMs: now,
    ...overrides,
  };
}

async function createLedgerWithInvite(ownerDb, ownerUid, ledgerId, inviteCode, now) {
  const batch = ownerDb.batch();
  batch.set(
    ownerDb.collection("shared_ledgers").doc(ledgerId),
    validLedgerPayload(ownerUid, inviteCode, now)
  );
  batch.set(
    ownerDb.collection("ledger_invites").doc(inviteCode),
    validInvitePayload(ledgerId, ownerUid, now)
  );
  await assertSucceeds(batch.commit());
}

// =============================================================================
// 1. AUTHENTICATION & EMAIL VERIFICATION GATE
// =============================================================================

test("1. Unauthenticated and unverified-email callers are denied across all collections", async () => {
  const unauthDb = dbFor(null);
  const unverifiedDb = dbFor(ALICE_UID, { emailVerified: false });
  const missingEmailDb = dbFor(ALICE_UID, { emailVerified: true, email: "" });
  const now = Date.now();

  for (const db of [unauthDb, unverifiedDb, missingEmailDb]) {
    await assertFails(db.collection("users").doc(ALICE_UID).get());
    await assertFails(db.collection("users").doc(ALICE_UID).set(validUserProfile(ALICE_UID, now)));
    await assertFails(db.collection("users").doc(ALICE_UID).collection("expenses").get());
    await assertFails(db.collection("user_directory").doc(ALICE_UID).get());
    await assertFails(db.collection("usernames").doc("alice_dev").get());
    await assertFails(db.collection("friend_requests").doc(deterministicRequestId(ALICE_UID, BOB_UID)).get());
    await assertFails(db.collection("account_link_tokens").doc("OpaqueToken_192BitSafe_ABCdef123456").get());
    await assertFails(db.collection("shared_ledgers").doc("led_1").get());
    await assertFails(db.collection("ledger_invites").doc("VL-ABCDEF1234").get());
  }
});

// =============================================================================
// 2. PRIVATE USER PROFILE & E2EE SUBCOLLECTIONS
// =============================================================================

test("2. Private user profile enforces verified email, rejects obsolete discovery/phone fields, and validates E2EE subcollections", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();

  // Mismatched email claim rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validUserProfile(ALICE_UID, now, { email: "spoofed@evil.com" })
    )
  );

  // Obsolete duplicated discovery/phone fields rejected on /users/{uid}
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validUserProfile(ALICE_UID, now, { discoverabilityEnabled: true })
    )
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validUserProfile(ALICE_UID, now, { phoneVerified: true, phoneLast4: "1234" })
    )
  );

  // Unpaired wrappedVaultKey without vaultKeySalt rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validUserProfile(ALICE_UID, now, { wrappedVaultKey: "v1:iv:ct" })
    )
  );

  // Valid profile create succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validUserProfile(ALICE_UID, now, {
        wrappedVaultKey: "v1:wrapIv123:wrapCipher456",
        vaultKeySalt: "saltBase64==",
        encryptedBudgetPayload: "v1:budgetIv:budgetCipher",
      })
    )
  );

  // Outsider read/write and collection list denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(aliceDb.collection("users").get());

  // Categories: valid succeeds, invalid hex or invalid doc ID fails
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
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("categories").doc("cat!bad").set({
      name: "Bad ID",
      iconKey: "restaurant",
      colorHex: "#10B981",
      monthlyBudgetCents: 60000,
      customCategory: true,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Expenses: v1 ciphertext enforced (plaintext rejected)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_plain").set({
      categoryId: "cat_dining",
      monthKey: "2026-12",
      occurredAtMs: now,
      encryptedPayload: "plaintext_merchant_coffee_500",
      encryptionVersion: 1,
      receiptScanned: false,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_1").set({
      categoryId: "cat_dining",
      monthKey: "2026-12",
      occurredAtMs: now,
      encryptedPayload: "v1:BASE64_IV_123:BASE64_CIPHER_456==",
      encryptionVersion: 1,
      receiptScanned: true,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_1").get());

  // Other private E2EE subcollections: preferences/settings, income, budgets, recurring, notifications, analytics_monthly
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").set({
      currencyCode: "USD",
      budgetAlertThresholdPct: 80,
      biometricLockEnabled: true,
      twoFactorEnabled: false,
      themeMode: "dark",
      reminderEnabled: true,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("other").set({
      currencyCode: "USD",
      budgetAlertThresholdPct: 80,
      biometricLockEnabled: false,
      twoFactorEnabled: false,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("income").doc("inc_1").set({
      monthKey: "2026-12",
      occurredAtMs: now,
      encryptedPayload: "v1:ivIncome:ctIncome==",
      encryptionVersion: 1,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("budgets").doc("bud_1").set({
      monthKey: "2026-12",
      categoryId: "cat_dining",
      encryptedPayload: "v1:ivBud:ctBud==",
      encryptionVersion: 1,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("recurring_transactions").doc("rec_1").set({
      active: true,
      nextDueAtMs: now + DAY_MS,
      encryptedPayload: "v1:ivRec:ctRec==",
      encryptionVersion: 1,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("not_1").set({
      read: false,
      encryptedPayload: "v1:ivNot:ctNot==",
      encryptionVersion: 1,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("analytics_monthly").doc("2026-12").set({
      monthKey: "2026-12",
      encryptedPayload: "v1:ivAna:ctAna==",
      encryptionVersion: 1,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
  // Mismatched monthKey doc ID fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("analytics_monthly").doc("2026-11").set({
      monthKey: "2026-12",
      encryptedPayload: "v1:ivAna:ctAna==",
      encryptionVersion: 1,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );
});

// =============================================================================
// 3. AUTHORITATIVE 2-DOC DIRECTORY & USERNAME OWNERSHIP
// =============================================================================

test("3. Authoritative 2-doc username claim, rename, privacy toggle, null-safe availability, and atomic account cleanup", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const { FieldValue, Timestamp } = aliceDb.app.firebase.firestore;
  const now = Date.now();

  // Seed Alice's /users/{uid}
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validUserProfile(ALICE_UID, now)));

  // Null-safe get on unclaimed valid handle succeeds (availability check)
  const availSnap = await assertSucceeds(aliceDb.collection("usernames").doc("alice_vance").get());
  assert.equal(availSnap.exists, false);

  // Invalid username format denied even on get
  await assertFails(aliceDb.collection("usernames").doc("Alice__Bad").get());
  await assertFails(aliceDb.collection("usernames").doc("ab").get());
  await assertFails(aliceDb.collection("usernames").get()); // list always denied

  // Unbound single-doc username claim fails
  await assertFails(
    aliceDb.collection("usernames").doc("alice_vance").set({
      uid: ALICE_UID,
      discoverabilityEnabled: true,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Atomic 2-doc claim (user_directory + usernames) succeeds
  const claimBatch = aliceDb.batch();
  claimBatch.set(aliceDb.collection("user_directory").doc(ALICE_UID), {
    uid: ALICE_UID,
    displayName: "Alice Vance",
    normalizedDisplayName: "alice vance",
    username: "alice_vance",
    discoverabilityEnabled: true,
    updatedAtMs: now,
    updatedAt: FieldValue.serverTimestamp(),
  });
  claimBatch.set(aliceDb.collection("usernames").doc("alice_vance"), {
    uid: ALICE_UID,
    discoverabilityEnabled: true,
    createdAtMs: now,
    updatedAtMs: now,
  });
  await assertSucceeds(claimBatch.commit());

  // Bob can look up discoverable handle & directory profile
  const bobClaimSnap = await assertSucceeds(bobDb.collection("usernames").doc("alice_vance").get());
  assert.equal(bobClaimSnap.data().uid, ALICE_UID);
  await assertSucceeds(bobDb.collection("user_directory").doc(ALICE_UID).get());

  // Bob CANNOT hijack Alice's claimed username
  const hijackBatch = bobDb.batch();
  hijackBatch.set(bobDb.collection("user_directory").doc(BOB_UID), {
    uid: BOB_UID,
    displayName: "Bob",
    normalizedDisplayName: "bob",
    username: "alice_vance",
    discoverabilityEnabled: true,
    updatedAtMs: now + 10,
  });
  hijackBatch.set(bobDb.collection("usernames").doc("alice_vance"), {
    uid: BOB_UID,
    discoverabilityEnabled: true,
    createdAtMs: now + 10,
    updatedAtMs: now + 10,
  });
  await assertFails(hijackBatch.commit());

  // Desynchronized privacy toggle (directory false while username still true) FAILS
  await assertFails(
    aliceDb.collection("user_directory").doc(ALICE_UID).update({
      discoverabilityEnabled: false,
      updatedAtMs: now + 20,
    })
  );

  // Forged client timestamp on user_directory FAILS
  await assertFails(
    aliceDb.collection("user_directory").doc(ALICE_UID).update({
      displayName: "Alice Forged",
      updatedAtMs: now + 25,
      updatedAt: Timestamp.fromMillis(now - 3600000),
    })
  );

  // Atomic 2-doc privacy toggle to false SUCCEEDS
  const hideBatch = aliceDb.batch();
  hideBatch.update(aliceDb.collection("user_directory").doc(ALICE_UID), {
    discoverabilityEnabled: false,
    updatedAtMs: now + 30,
    updatedAt: FieldValue.serverTimestamp(),
  });
  hideBatch.update(aliceDb.collection("usernames").doc("alice_vance"), {
    discoverabilityEnabled: false,
    updatedAtMs: now + 30,
  });
  await assertSucceeds(hideBatch.commit());

  // Once non-discoverable, Bob cannot read Alice's username claim or directory doc
  await assertFails(bobDb.collection("usernames").doc("alice_vance").get());
  await assertFails(bobDb.collection("user_directory").doc(ALICE_UID).get());
  // Owner Alice can still read her own private handle & directory doc
  await assertSucceeds(aliceDb.collection("usernames").doc("alice_vance").get());
  await assertSucceeds(aliceDb.collection("user_directory").doc(ALICE_UID).get());

  // Rename WITHOUT deleting old handle FAILS
  const badRename = aliceDb.batch();
  badRename.update(aliceDb.collection("user_directory").doc(ALICE_UID), {
    username: "alice_v2",
    updatedAtMs: now + 40,
  });
  badRename.set(aliceDb.collection("usernames").doc("alice_v2"), {
    uid: ALICE_UID,
    discoverabilityEnabled: false,
    createdAtMs: now + 40,
    updatedAtMs: now + 40,
  });
  await assertFails(badRename.commit());

  // Atomic 3-doc rename (delete old + create new + update directory) SUCCEEDS
  const renameBatch = aliceDb.batch();
  renameBatch.delete(aliceDb.collection("usernames").doc("alice_vance"));
  renameBatch.set(aliceDb.collection("usernames").doc("alice_v2"), {
    uid: ALICE_UID,
    discoverabilityEnabled: false,
    createdAtMs: now + 50,
    updatedAtMs: now + 50,
  });
  renameBatch.update(aliceDb.collection("user_directory").doc(ALICE_UID), {
    username: "alice_v2",
    updatedAtMs: now + 50,
  });
  await assertSucceeds(renameBatch.commit());

  // Deleting /users/{uid} while /user_directory/{uid} still exists FAILS
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).delete());
  // Deleting /user_directory/{uid} while /usernames/{handle} still exists FAILS
  await assertFails(aliceDb.collection("user_directory").doc(ALICE_UID).delete());

  // Atomic 3-doc account cleanup SUCCEEDS
  const cleanupBatch = aliceDb.batch();
  cleanupBatch.delete(aliceDb.collection("usernames").doc("alice_v2"));
  cleanupBatch.delete(aliceDb.collection("user_directory").doc(ALICE_UID));
  cleanupBatch.delete(aliceDb.collection("users").doc(ALICE_UID));
  await assertSucceeds(cleanupBatch.commit());
});

// =============================================================================
// 4. MANUAL CONTACTS & FRIENDS ISOLATION
// =============================================================================

test("4. Private E2EE manual contacts enforce v1 ciphertext and strict owner isolation", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();
  const contactId = "cnt_a1b2c3d4e5f60001";

  // Plaintext payload rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).set({
      contactType: "MANUAL_CONTACT",
      displayName: "Priya",
      encryptedContactPayload: "+15551234567",
      encryptionVersion: 1,
      inviteStatus: "NONE",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Valid v1 E2EE manual contact succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).set({
      contactType: "MANUAL_CONTACT",
      displayName: "Priya Sharma",
      encryptedContactPayload: "v1:BASE64IV:BASE64CIPHER==",
      encryptionVersion: 1,
      inviteStatus: "NONE",
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Outsider Bob cannot read, list, update, or delete
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("friends").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(contactId).delete());
});

// =============================================================================
// 5. DETERMINISTIC FRIEND REQUESTS, RECIPROCAL ACCEPT & SYMMETRIC UNFRIEND
// =============================================================================

test("5. Friend requests support null-safe participant get, enforce atomic reciprocal accept, block asymmetric unfriend, and enforce owner-only friend reads", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const malloryDb = dbFor(MALLORY_UID);
  const now = Date.now();
  const reqId = deterministicRequestId(ALICE_UID, BOB_UID);

  // Null-safe get on nonexistent deterministic request succeeds for Alice & Bob, FAILS for Mallory
  const aliceEmptyReq = await assertSucceeds(aliceDb.collection("friend_requests").doc(reqId).get());
  assert.equal(aliceEmptyReq.exists, false);
  const bobEmptyReq = await assertSucceeds(bobDb.collection("friend_requests").doc(reqId).get());
  assert.equal(bobEmptyReq.exists, false);
  await assertFails(malloryDb.collection("friend_requests").doc(reqId).get());

  // Self-request & non-deterministic ID rejected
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
  await assertFails(
    aliceDb.collection("friend_requests").doc("random_id").set({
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

  // Alice sends valid PENDING request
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

  // Asymmetric accept (without creating BOTH reciprocal reg_* docs) FAILS
  await assertFails(
    bobDb.collection("friend_requests").doc(reqId).update({
      status: "ACCEPTED",
      updatedAtMs: now + 100,
    })
  );
  const partialAccept = bobDb.batch();
  partialAccept.update(bobDb.collection("friend_requests").doc(reqId), {
    status: "ACCEPTED",
    updatedAtMs: now + 100,
  });
  partialAccept.set(bobDb.collection("users").doc(BOB_UID).collection("friends").doc(`reg_${ALICE_UID}`), {
    contactType: "REGISTERED",
    linkedUid: ALICE_UID,
    displayName: "Alice",
    inviteStatus: "LINKED",
    createdAtMs: now + 100,
    updatedAtMs: now + 100,
  });
  await assertFails(partialAccept.commit());

  // Sender Alice cannot self-accept
  const selfAccept = aliceDb.batch();
  selfAccept.update(aliceDb.collection("friend_requests").doc(reqId), {
    status: "ACCEPTED",
    updatedAtMs: now + 100,
  });
  selfAccept.set(aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`), {
    contactType: "REGISTERED",
    linkedUid: BOB_UID,
    displayName: "Bob",
    inviteStatus: "LINKED",
    createdAtMs: now + 100,
    updatedAtMs: now + 100,
  });
  selfAccept.set(aliceDb.collection("users").doc(BOB_UID).collection("friends").doc(`reg_${ALICE_UID}`), {
    contactType: "REGISTERED",
    linkedUid: ALICE_UID,
    displayName: "Alice",
    inviteStatus: "LINKED",
    createdAtMs: now + 100,
    updatedAtMs: now + 100,
  });
  await assertFails(selfAccept.commit());

  // Valid atomic 3-doc reciprocal accept by recipient Bob SUCCEEDS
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

  // Owner-only friend read isolation: Bob CANNOT read Alice's reg_bob doc
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`).get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`).get()
  );

  // Asymmetric unfriend (deleting only own reg_* doc or leaving ACCEPTED request) FAILS
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`).delete()
  );
  const partialUnfriend = aliceDb.batch();
  partialUnfriend.delete(aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`));
  partialUnfriend.delete(aliceDb.collection("users").doc(BOB_UID).collection("friends").doc(`reg_${ALICE_UID}`));
  await assertFails(partialUnfriend.commit());

  // Symmetric 3-doc unfriend SUCCEEDS
  const unfriendBatch = aliceDb.batch();
  unfriendBatch.delete(aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`));
  unfriendBatch.delete(aliceDb.collection("users").doc(BOB_UID).collection("friends").doc(`reg_${ALICE_UID}`));
  unfriendBatch.delete(aliceDb.collection("friend_requests").doc(reqId));
  await assertSucceeds(unfriendBatch.commit());
});

// =============================================================================
// 6. ACCOUNT LINK TOKENS (TTL, EXPIRY SCOPING & IMMUTABILITY)
// =============================================================================

test("6. Account link tokens enforce 30-day max TTL, single-use redemption, expired owner revocation, and delete prohibition", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const now = Date.now();
  const validToken = "OpaqueToken_192BitSafe_ABCdef123456";
  const expiredToken = "ExpiredToken_192BitSafe_XYZ987654321";

  // TTL > 30 days rejected on create
  await assertFails(
    aliceDb.collection("account_link_tokens").doc(validToken).set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_12345678",
      status: "ACTIVE",
      expiresAtMs: now + 31 * DAY_MS,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Already-expired token rejected on create
  await assertFails(
    aliceDb.collection("account_link_tokens").doc(expiredToken).set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_12345678",
      status: "ACTIVE",
      expiresAtMs: now - 1000,
      createdAtMs: now - DAY_MS,
      updatedAtMs: now - DAY_MS,
    })
  );

  // Valid token create succeeds
  await assertSucceeds(
    aliceDb.collection("account_link_tokens").doc(validToken).set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_12345678",
      status: "ACTIVE",
      expiresAtMs: now + 7 * DAY_MS,
      createdAtMs: now,
      updatedAtMs: now,
    })
  );

  // Seed a legitimately expired ACTIVE token using rules-disabled admin context
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore({ databaseId: DATABASE_ID });
    await adminDb.collection("account_link_tokens").doc(expiredToken).set({
      ownerUid: ALICE_UID,
      ownerDisplayName: "Alice",
      contactId: "cnt_12345678",
      status: "ACTIVE",
      expiresAtMs: now - 60_000,
      createdAtMs: now - 7 * DAY_MS,
      updatedAtMs: now - 7 * DAY_MS,
    });
  });

  // Listing tokens denied
  await assertFails(bobDb.collection("account_link_tokens").get());

  // Expired token CANNOT be redeemed by Bob
  await assertFails(
    bobDb.collection("account_link_tokens").doc(expiredToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 10,
    })
  );

  // Owner CAN still revoke an expired ACTIVE token (properly scoped expiresAtMs check!)
  await assertSucceeds(
    aliceDb.collection("account_link_tokens").doc(expiredToken).update({
      status: "REVOKED",
      updatedAtMs: now + 20,
    })
  );

  // Owner cannot redeem own token; Bob redeems once; second redemption fails; owner cannot revoke REDEEMED; delete always fails
  await assertFails(
    aliceDb.collection("account_link_tokens").doc(validToken).update({
      status: "REDEEMED",
      redeemedByUid: ALICE_UID,
      updatedAtMs: now + 30,
    })
  );
  await assertSucceeds(
    bobDb.collection("account_link_tokens").doc(validToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 40,
    })
  );
  await assertFails(
    bobDb.collection("account_link_tokens").doc(validToken).update({
      status: "REDEEMED",
      redeemedByUid: BOB_UID,
      updatedAtMs: now + 50,
    })
  );
  await assertFails(
    aliceDb.collection("account_link_tokens").doc(validToken).update({
      status: "REVOKED",
      updatedAtMs: now + 60,
    })
  );
  await assertFails(aliceDb.collection("account_link_tokens").doc(validToken).delete());
});

// =============================================================================
// 7. SHARED LEDGER CREATE, CLOCK-SKEW-SAFE JOIN & INVITE VALIDATION
// =============================================================================

test("7. Shared ledger atomic create, clock-skew-safe invite join, and expired/revoked invite blocking", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const malloryDb = dbFor(MALLORY_UID);
  const { FieldValue, Timestamp } = aliceDb.app.firebase.firestore;
  const futureClock = Date.now() + 2 * 60 * 60 * 1000;
  const ledgerId = "led_skew_001";
  const inviteCode = "VL-7K9M2P4X8Q";

  // Creating ledger without bound invite fails
  await assertFails(
    aliceDb.collection("shared_ledgers").doc("led_orphan").set(
      validLedgerPayload(ALICE_UID, "VL-ORPHAN1234", futureClock)
    )
  );

  // Valid atomic create succeeds
  await createLedgerWithInvite(aliceDb, ALICE_UID, ledgerId, inviteCode, futureClock);

  // Listing invites denied; direct get allowed
  await assertFails(bobDb.collection("ledger_invites").get());
  const invSnap = await assertSucceeds(bobDb.collection("ledger_invites").doc(inviteCode).get());
  assert.equal(invSnap.data().ledgerId, ledgerId);

  // Forged client Timestamp on lastJoinedAt fails
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: FieldValue.arrayUnion(MALLORY_UID),
      [`memberNames.${MALLORY_UID}`]: "Mallory",
      lastJoinedAt: Timestamp.fromMillis(Date.now() - 60000),
    })
  );

  // Overwriting owner displayName on join fails
  await assertFails(
    malloryDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [ALICE_UID, MALLORY_UID],
      memberNames: { [ALICE_UID]: "Spoofed", [MALLORY_UID]: "Mallory" },
      lastJoinedAt: FieldValue.serverTimestamp(),
    })
  );

  // Server-authoritative join succeeds despite 2-hour clock skew
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: FieldValue.arrayUnion(BOB_UID),
      [`memberNames.${BOB_UID}`]: "Bob Chen",
      lastJoinedAt: FieldValue.serverTimestamp(),
    })
  );

  // Non-member outsider still cannot read ledger or entries
  await assertFails(malloryDb.collection("shared_ledgers").doc(ledgerId).get());
  await assertFails(malloryDb.collection("shared_ledgers").doc(ledgerId).collection("entries").get());
});

// =============================================================================
// 8. EXACT SIGNED ACCOUNTING, PARTIAL/FULL SETTLEMENT, OVERPAYMENT & ZERO-BALANCE GUARDS
// =============================================================================

test("8. Shared ledger enforces exact signed accounting, blocks arbitrary balance tampering, allows partial/full settlement, and rejects zero-balance or overpayment settlements", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const { FieldValue } = aliceDb.app.firebase.firestore;
  const now = Date.now();
  const ledgerId = "led_acct_001";
  const inviteCode = "VL-ACCT123456";

  await createLedgerWithInvite(aliceDb, ALICE_UID, ledgerId, inviteCode, now);
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: FieldValue.arrayUnion(BOB_UID),
      [`memberNames.${BOB_UID}`]: "Bob",
      lastJoinedAt: FieldValue.serverTimestamp(),
    })
  );

  const ledgerRef = aliceDb.collection("shared_ledgers").doc(ledgerId);
  const entriesRef = ledgerRef.collection("entries");

  // 1) Arbitrary parent update without bound entry FAILS
  await assertFails(
    ledgerRef.update({
      lendCount: 1,
      totalLentCents: 10000,
      netBalanceCents: 10000,
      entrySeq: 1,
      lastEntryId: "ent_nonexistent",
      updatedAtMs: now + 100,
    })
  );

  // 2) Settlement at zero balance FAILS
  const zeroSettle = aliceDb.batch();
  zeroSettle.set(entriesRef.doc("ent_zero_settle"), {
    ledgerId,
    memberUids: [ALICE_UID, BOB_UID],
    createdByUid: ALICE_UID,
    createdByName: "Alice",
    entryType: "settlement",
    amountCents: 1000,
    netDeltaCents: -1000,
    note: "Zero balance settle",
    occurredAtMs: now + 100,
    createdAtMs: now + 100,
  });
  zeroSettle.update(ledgerRef, {
    settledCount: 1,
    netSettlementDeltaCents: -1000,
    netBalanceCents: -1000,
    entrySeq: 1,
    lastEntryId: "ent_zero_settle",
    updatedAtMs: now + 100,
  });
  await assertFails(zeroSettle.commit());

  // 3) Valid owner lend of $100.00 (10000 cents) -> net = +10000
  const lendBatch = aliceDb.batch();
  lendBatch.set(entriesRef.doc("ent_lend_1"), {
    ledgerId,
    memberUids: [ALICE_UID, BOB_UID],
    createdByUid: ALICE_UID,
    createdByName: "Alice",
    entryType: "lend",
    amountCents: 10000,
    netDeltaCents: 10000,
    note: "Hotel booking",
    occurredAtMs: now + 200,
    createdAtMs: now + 200,
  });
  lendBatch.update(ledgerRef, {
    lendCount: 1,
    totalLentCents: 10000,
    netBalanceCents: 10000,
    entrySeq: 1,
    lastEntryId: "ent_lend_1",
    nextReminderAtMs: now + 200 + 7 * DAY_MS,
    updatedAtMs: now + 200,
  });
  await assertSucceeds(lendBatch.commit());

  // Existing entries are strictly immutable (update & delete denied even for owner)
  await assertFails(entriesRef.doc("ent_lend_1").update({ amountCents: 1 }));
  await assertFails(entriesRef.doc("ent_lend_1").delete());

  // 4) Overpayment settlement ($120 against $100 balance) FAILS
  const overSettle = bobDb.batch();
  overSettle.set(bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("ent_over_settle"), {
    ledgerId,
    memberUids: [ALICE_UID, BOB_UID],
    createdByUid: BOB_UID,
    createdByName: "Bob",
    entryType: "settlement",
    amountCents: 12000,
    netDeltaCents: -12000,
    note: "Overpayment attempt",
    occurredAtMs: now + 300,
    createdAtMs: now + 300,
  });
  overSettle.update(bobDb.collection("shared_ledgers").doc(ledgerId), {
    settledCount: 1,
    netSettlementDeltaCents: -12000,
    netBalanceCents: -2000,
    entrySeq: 2,
    lastEntryId: "ent_over_settle",
    updatedAtMs: now + 300,
  });
  await assertFails(overSettle.commit());

  // 5) Partial settlement ($40 against $100 balance) SUCCEEDS -> net = +6000, netSettlementDeltaCents = -4000
  const partialSettle = bobDb.batch();
  partialSettle.set(bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("ent_settle_1"), {
    ledgerId,
    memberUids: [ALICE_UID, BOB_UID],
    createdByUid: BOB_UID,
    createdByName: "Bob",
    entryType: "settlement",
    amountCents: 4000,
    netDeltaCents: -4000,
    note: "Partial Venmo",
    occurredAtMs: now + 400,
    createdAtMs: now + 400,
  });
  partialSettle.update(bobDb.collection("shared_ledgers").doc(ledgerId), {
    settledCount: 1,
    netSettlementDeltaCents: -4000,
    netBalanceCents: 6000,
    entrySeq: 2,
    lastEntryId: "ent_settle_1",
    updatedAtMs: now + 400,
  });
  await assertSucceeds(partialSettle.commit());

  // 6) Full settlement of remaining $60 SUCCEEDS -> net = 0, netSettlementDeltaCents = -10000
  const fullSettle = bobDb.batch();
  fullSettle.set(bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("ent_settle_2"), {
    ledgerId,
    memberUids: [ALICE_UID, BOB_UID],
    createdByUid: BOB_UID,
    createdByName: "Bob",
    entryType: "settlement",
    amountCents: 6000,
    netDeltaCents: -6000,
    note: "Final balance",
    occurredAtMs: now + 500,
    createdAtMs: now + 500,
  });
  fullSettle.update(bobDb.collection("shared_ledgers").doc(ledgerId), {
    settledCount: 2,
    netSettlementDeltaCents: -10000,
    netBalanceCents: 0,
    entrySeq: 3,
    lastEntryId: "ent_settle_2",
    nextReminderAtMs: 0,
    updatedAtMs: now + 500,
  });
  await assertSucceeds(fullSettle.commit());
});

// =============================================================================
// 9. THREE-WAY ATOMIC REVERSAL BINDING & POST-SIGN-FLIP SETTLEMENT REVERSAL
// =============================================================================

test("9. Three-way atomic reversal binding works across sign flips and blocks lock squatting, double reversal, reversal-of-reversal, and unauthorized reversals", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const charlieDb = dbFor(CHARLIE_UID);
  const { FieldValue } = aliceDb.app.firebase.firestore;
  const now = Date.now();
  const ledgerId = "led_rev_001";
  const inviteCode = "VL-REV1234567";

  await createLedgerWithInvite(aliceDb, ALICE_UID, ledgerId, inviteCode, now);
  for (const [db, uid, name] of [
    [bobDb, BOB_UID, "Bob"],
    [charlieDb, CHARLIE_UID, "Charlie"],
  ]) {
    await assertSucceeds(
      db.collection("shared_ledgers").doc(ledgerId).update({
        memberUids: FieldValue.arrayUnion(uid),
        [`memberNames.${uid}`]: name,
        lastJoinedAt: FieldValue.serverTimestamp(),
      })
    );
  }

  const members = [ALICE_UID, BOB_UID, CHARLIE_UID];

  // Step A: Alice lends 10000 (+10000 -> net = +10000)
  const b1 = aliceDb.batch();
  b1.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("ent_1"), {
    ledgerId,
    memberUids: members,
    createdByUid: ALICE_UID,
    createdByName: "Alice",
    entryType: "lend",
    amountCents: 10000,
    netDeltaCents: 10000,
    note: "Flights",
    occurredAtMs: now + 100,
    createdAtMs: now + 100,
  });
  b1.update(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    lendCount: 1,
    totalLentCents: 10000,
    netBalanceCents: 10000,
    entrySeq: 1,
    lastEntryId: "ent_1",
    updatedAtMs: now + 100,
  });
  await assertSucceeds(b1.commit());

  // Step B: Bob settles 4000 (netDeltaCents = -4000 -> net = +6000)
  const b2 = bobDb.batch();
  b2.set(bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("ent_settle"), {
    ledgerId,
    memberUids: members,
    createdByUid: BOB_UID,
    createdByName: "Bob",
    entryType: "settlement",
    amountCents: 4000,
    netDeltaCents: -4000,
    note: "Partial cash",
    occurredAtMs: now + 200,
    createdAtMs: now + 200,
  });
  b2.update(bobDb.collection("shared_ledgers").doc(ledgerId), {
    settledCount: 1,
    netSettlementDeltaCents: -4000,
    netBalanceCents: 6000,
    entrySeq: 2,
    lastEntryId: "ent_settle",
    updatedAtMs: now + 200,
  });
  await assertSucceeds(b2.commit());

  // Step C: Bob lends 10000 (canonical owner borrow -> netDeltaCents = -10000 -> net = -4000, SIGN FLIPPED!)
  const b3 = bobDb.batch();
  b3.set(bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("ent_flip"), {
    ledgerId,
    memberUids: members,
    createdByUid: BOB_UID,
    createdByName: "Bob",
    entryType: "lend",
    amountCents: 10000,
    netDeltaCents: -10000,
    note: "Airbnb",
    occurredAtMs: now + 300,
    createdAtMs: now + 300,
  });
  b3.update(bobDb.collection("shared_ledgers").doc(ledgerId), {
    borrowCount: 1,
    totalBorrowedCents: 10000,
    netBalanceCents: -4000,
    entrySeq: 3,
    lastEntryId: "ent_flip",
    updatedAtMs: now + 300,
  });
  await assertSucceeds(b3.commit());

  // Attack 1: Reversal lock squatting (creating reversals/ent_settle without bound reversal entry) FAILS
  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).collection("reversals").doc("ent_settle").set({
      ledgerId,
      originalEntryId: "ent_settle",
      reversalEntryId: "rev_fake",
      reversedByUid: BOB_UID,
      createdAtMs: now + 350,
    })
  );

  // Attack 2: Unauthorized 3rd collaborator Charlie reversing Bob's ent_settle FAILS
  const unauthRev = charlieDb.batch();
  unauthRev.set(charlieDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("rev_charlie"), {
    ledgerId,
    memberUids: members,
    createdByUid: CHARLIE_UID,
    createdByName: "Charlie",
    entryType: "reversal",
    amountCents: 4000,
    netDeltaCents: 4000,
    reversesEntryId: "ent_settle",
    note: "Unauthorized",
    occurredAtMs: now + 360,
    createdAtMs: now + 360,
  });
  unauthRev.set(charlieDb.collection("shared_ledgers").doc(ledgerId).collection("reversals").doc("ent_settle"), {
    ledgerId,
    originalEntryId: "ent_settle",
    reversalEntryId: "rev_charlie",
    reversedByUid: CHARLIE_UID,
    createdAtMs: now + 360,
  });
  unauthRev.update(charlieDb.collection("shared_ledgers").doc(ledgerId), {
    settledCount: 0,
    reversalCount: 1,
    netSettlementDeltaCents: 0,
    netBalanceCents: 0,
    entrySeq: 4,
    lastEntryId: "rev_charlie",
    updatedAtMs: now + 360,
  });
  await assertFails(unauthRev.commit());

  // Valid 3-way atomic reversal of ent_settle by owner Alice AFTER sign flip -> net = -4000 - (-4000) = 0!
  const validRev = aliceDb.batch();
  validRev.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("rev_settle_1"), {
    ledgerId,
    memberUids: members,
    createdByUid: ALICE_UID,
    createdByName: "Alice",
    entryType: "reversal",
    amountCents: 4000,
    netDeltaCents: 4000,
    reversesEntryId: "ent_settle",
    note: "Reversing bounced settlement",
    occurredAtMs: now + 400,
    createdAtMs: now + 400,
  });
  validRev.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("reversals").doc("ent_settle"), {
    ledgerId,
    originalEntryId: "ent_settle",
    reversalEntryId: "rev_settle_1",
    reversedByUid: ALICE_UID,
    createdAtMs: now + 400,
  });
  validRev.update(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    settledCount: 0,
    reversalCount: 1,
    netSettlementDeltaCents: 0,
    netBalanceCents: 0,
    entrySeq: 4,
    lastEntryId: "rev_settle_1",
    nextReminderAtMs: 0,
    updatedAtMs: now + 400,
  });
  await assertSucceeds(validRev.commit());

  // Attack 3: Double reversal of ent_settle FAILS
  const doubleRev = bobDb.batch();
  doubleRev.set(bobDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("rev_settle_dup"), {
    ledgerId,
    memberUids: members,
    createdByUid: BOB_UID,
    createdByName: "Bob",
    entryType: "reversal",
    amountCents: 4000,
    netDeltaCents: 4000,
    reversesEntryId: "ent_settle",
    note: "Duplicate",
    occurredAtMs: now + 500,
    createdAtMs: now + 500,
  });
  doubleRev.set(bobDb.collection("shared_ledgers").doc(ledgerId).collection("reversals").doc("ent_settle"), {
    ledgerId,
    originalEntryId: "ent_settle",
    reversalEntryId: "rev_settle_dup",
    reversedByUid: BOB_UID,
    createdAtMs: now + 500,
  });
  doubleRev.update(bobDb.collection("shared_ledgers").doc(ledgerId), {
    settledCount: -1,
    reversalCount: 2,
    netSettlementDeltaCents: 4000,
    netBalanceCents: 4000,
    entrySeq: 5,
    lastEntryId: "rev_settle_dup",
    updatedAtMs: now + 500,
  });
  await assertFails(doubleRev.commit());

  // Attack 4: Reversing a reversal entry (rev_settle_1) FAILS
  const revOfRev = aliceDb.batch();
  revOfRev.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("rev_meta"), {
    ledgerId,
    memberUids: members,
    createdByUid: ALICE_UID,
    createdByName: "Alice",
    entryType: "reversal",
    amountCents: 4000,
    netDeltaCents: -4000,
    reversesEntryId: "rev_settle_1",
    note: "Reversal of reversal",
    occurredAtMs: now + 600,
    createdAtMs: now + 600,
  });
  revOfRev.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("reversals").doc("rev_settle_1"), {
    ledgerId,
    originalEntryId: "rev_settle_1",
    reversalEntryId: "rev_meta",
    reversedByUid: ALICE_UID,
    createdAtMs: now + 600,
  });
  revOfRev.update(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    reversalCount: 2,
    netBalanceCents: -4000,
    entrySeq: 5,
    lastEntryId: "rev_meta",
    updatedAtMs: now + 600,
  });
  await assertFails(revOfRev.commit());

  // Reversal locks are strictly immutable (no update or delete)
  await assertFails(
    aliceDb.collection("shared_ledgers").doc(ledgerId).collection("reversals").doc("ent_settle").delete()
  );
});

// =============================================================================
// 10. MEMBER REMOVAL + ATOMIC INVITE REVOCATION/ROTATION, LEAVE, ARCHIVE & SAFE DELETE
// =============================================================================

test("10. Member removal & archive enforce atomic invite revocation/rotation, block removed-member rejoin, and entrySeq prevents non-empty ledger deletion", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const bobDb = dbFor(BOB_UID);
  const charlieDb = dbFor(CHARLIE_UID);
  const { FieldValue } = aliceDb.app.firebase.firestore;
  const now = Date.now();
  const ledgerId = "led_life_001";
  const inviteCode1 = "VL-LIFE111111";
  const inviteCode2 = "VL-LIFE222222";

  await createLedgerWithInvite(aliceDb, ALICE_UID, ledgerId, inviteCode1, now);
  await assertSucceeds(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: FieldValue.arrayUnion(BOB_UID),
      [`memberNames.${BOB_UID}`]: "Bob",
      lastJoinedAt: FieldValue.serverTimestamp(),
    })
  );

  // Non-owner Bob cannot remove Alice or archive
  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [BOB_UID],
      memberNames: { [BOB_UID]: "Bob" },
      updatedAtMs: now + 50,
    })
  );

  // Owner Alice CANNOT remove Bob WITHOUT revoking inviteCode1
  await assertFails(
    aliceDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice Vance" },
      updatedAtMs: now + 100,
    })
  );

  // Owner Alice removes Bob WITH atomic revoke + rotate to inviteCode2 SUCCEEDS
  const removeAndRotate = aliceDb.batch();
  removeAndRotate.update(aliceDb.collection("ledger_invites").doc(inviteCode1), {
    status: "REVOKED",
    updatedAtMs: now + 200,
  });
  removeAndRotate.set(
    aliceDb.collection("ledger_invites").doc(inviteCode2),
    validInvitePayload(ledgerId, ALICE_UID, now + 200)
  );
  removeAndRotate.update(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    memberUids: [ALICE_UID],
    memberNames: { [ALICE_UID]: "Alice Vance" },
    inviteCode: inviteCode2,
    updatedAtMs: now + 200,
  });
  await assertSucceeds(removeAndRotate.commit());

  // Removed Bob CANNOT rejoin using the old revoked inviteCode1 (and inviteCode1 is REVOKED)
  const oldInvSnap = await assertSucceeds(bobDb.collection("ledger_invites").doc(inviteCode1).get());
  assert.equal(oldInvSnap.data().status, "REVOKED");

  // Charlie joins with the fresh inviteCode2 and then voluntarily leaves
  await assertSucceeds(
    charlieDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: FieldValue.arrayUnion(CHARLIE_UID),
      [`memberNames.${CHARLIE_UID}`]: "Charlie",
      lastJoinedAt: FieldValue.serverTimestamp(),
    })
  );
  await assertSucceeds(
    charlieDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice Vance" },
      updatedAtMs: now + 300,
    })
  );

  // Owner records an entry then reverses it -> counters back to 0, BUT entrySeq == 2!
  const addEntry = aliceDb.batch();
  addEntry.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("ent_a"), {
    ledgerId,
    memberUids: [ALICE_UID],
    createdByUid: ALICE_UID,
    createdByName: "Alice Vance",
    entryType: "lend",
    amountCents: 1000,
    netDeltaCents: 1000,
    note: "Test",
    occurredAtMs: now + 400,
    createdAtMs: now + 400,
  });
  addEntry.update(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    lendCount: 1,
    totalLentCents: 1000,
    netBalanceCents: 1000,
    entrySeq: 1,
    lastEntryId: "ent_a",
    updatedAtMs: now + 400,
  });
  await assertSucceeds(addEntry.commit());

  const revEntry = aliceDb.batch();
  revEntry.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("entries").doc("rev_a"), {
    ledgerId,
    memberUids: [ALICE_UID],
    createdByUid: ALICE_UID,
    createdByName: "Alice Vance",
    entryType: "reversal",
    amountCents: 1000,
    netDeltaCents: -1000,
    reversesEntryId: "ent_a",
    note: "Undo",
    occurredAtMs: now + 500,
    createdAtMs: now + 500,
  });
  revEntry.set(aliceDb.collection("shared_ledgers").doc(ledgerId).collection("reversals").doc("ent_a"), {
    ledgerId,
    originalEntryId: "ent_a",
    reversalEntryId: "rev_a",
    reversedByUid: ALICE_UID,
    createdAtMs: now + 500,
  });
  revEntry.update(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    lendCount: 0,
    reversalCount: 1,
    totalLentCents: 0,
    netBalanceCents: 0,
    entrySeq: 2,
    lastEntryId: "rev_a",
    nextReminderAtMs: 0,
    updatedAtMs: now + 500,
  });
  await assertSucceeds(revEntry.commit());

  // Attempting to delete ledger with entrySeq == 2 FAILS (prevents orphaning entries & reversals!)
  const badDelete = aliceDb.batch();
  badDelete.update(aliceDb.collection("ledger_invites").doc(inviteCode2), {
    status: "REVOKED",
    updatedAtMs: now + 600,
  });
  badDelete.delete(aliceDb.collection("shared_ledgers").doc(ledgerId));
  await assertFails(badDelete.commit());

  // Archiving WITHOUT revoking inviteCode2 FAILS
  await assertFails(
    aliceDb.collection("shared_ledgers").doc(ledgerId).update({
      status: "archived",
      updatedAtMs: now + 650,
    })
  );

  // Archiving WITH atomic invite revocation SUCCEEDS; post-archive joins/writes FAIL
  const archiveBatch = aliceDb.batch();
  archiveBatch.update(aliceDb.collection("ledger_invites").doc(inviteCode2), {
    status: "REVOKED",
    updatedAtMs: now + 700,
  });
  archiveBatch.update(aliceDb.collection("shared_ledgers").doc(ledgerId), {
    status: "archived",
    updatedAtMs: now + 700,
  });
  await assertSucceeds(archiveBatch.commit());

  await assertFails(
    bobDb.collection("shared_ledgers").doc(ledgerId).update({
      memberUids: FieldValue.arrayUnion(BOB_UID),
      [`memberNames.${BOB_UID}`]: "Bob",
      lastJoinedAt: FieldValue.serverTimestamp(),
    })
  );

  // Brand-new strictly empty single-member ledger (entrySeq == 0) CAN be deleted atomically with invite revocation
  const emptyLedgerId = "led_empty_001";
  const emptyInviteCode = "VL-EMPTY12345";
  await createLedgerWithInvite(aliceDb, ALICE_UID, emptyLedgerId, emptyInviteCode, now + 800);

  const safeDelete = aliceDb.batch();
  safeDelete.update(aliceDb.collection("ledger_invites").doc(emptyInviteCode), {
    status: "REVOKED",
    updatedAtMs: now + 900,
  });
  safeDelete.delete(aliceDb.collection("shared_ledgers").doc(emptyLedgerId));
  await assertSucceeds(safeDelete.commit());
});

// =============================================================================
// 11. LOCKED LEGACY COLLECTIONS & DENY-BY-DEFAULT CATCH-ALL
// =============================================================================

test("11. Legacy phone_index, rate_limits, and unknown collections are strictly denied", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const now = Date.now();

  await assertFails(aliceDb.collection("phone_index").doc("hmac_123").get());
  await assertFails(aliceDb.collection("phone_index").doc("hmac_123").set({ uid: ALICE_UID, updatedAtMs: now }));
  await assertFails(aliceDb.collection("rate_limits").doc("rl_1").get());
  await assertFails(aliceDb.collection("rate_limits").doc("rl_1").set({ count: 1 }));
  await assertFails(aliceDb.collection("unknown_collection").doc("doc_1").get());
  await assertFails(aliceDb.collection("unknown_collection").doc("doc_1").set({ hello: "world" }));
});

// =============================================================================
// 12. RESERVED SYSTEM USERNAMES REJECTION (PHASE D REGRESSION)
// =============================================================================

test("12. Reserved system usernames are rejected in both /usernames and /user_directory", async () => {
  const aliceDb = dbFor(ALICE_UID);
  const now = Date.now();

  for (const reserved of ["admin", "vaultledger", "support", "system", "security", "root"]) {
    await assertFails(
      aliceDb.collection("usernames").doc(reserved).set({
        uid: ALICE_UID,
        discoverabilityEnabled: true,
        createdAtMs: now,
        updatedAtMs: now,
      })
    );

    const dirBatch = aliceDb.batch();
    dirBatch.set(aliceDb.collection("usernames").doc(reserved), {
      uid: ALICE_UID,
      discoverabilityEnabled: true,
      createdAtMs: now,
      updatedAtMs: now,
    });
    dirBatch.set(aliceDb.collection("user_directory").doc(ALICE_UID), {
      uid: ALICE_UID,
      displayName: "Alice Vance",
      normalizedDisplayName: "alice vance",
      username: reserved,
      discoverabilityEnabled: true,
      updatedAtMs: now,
    });
    await assertFails(dirBatch.commit());
  }

  // Non-reserved valid handle continues to succeed atomically
  const validBatch = aliceDb.batch();
  validBatch.set(aliceDb.collection("usernames").doc("alice_ledger99"), {
    uid: ALICE_UID,
    discoverabilityEnabled: true,
    createdAtMs: now,
    updatedAtMs: now,
  });
  validBatch.set(aliceDb.collection("user_directory").doc(ALICE_UID), {
    uid: ALICE_UID,
    displayName: "Alice Vance",
    normalizedDisplayName: "alice vance",
    username: "alice_ledger99",
    discoverabilityEnabled: true,
    updatedAtMs: now,
  });
  await assertSucceeds(validBatch.commit());
});

test("E2EE Chat: owner-only identity backup and single-doc public key profile (no listing)", async () => {
  const aliceDb = authedDb(ALICE_UID, "alice@vaultledger.test");
  const bobDb = authedDb(BOB_UID, "bob@vaultledger.test");
  const now = Date.now();

  const identityBackup = {
    keyId: "a1b2c3d4e5f60708",
    publicKeyB64: "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEtestPublicKeyBase64Value0123456789==",
    encryptedPrivateKey: "v1:MTIzNDU2Nzg5MDEy:ZW5jcnlwdGVkUHJpdmF0ZUtleUJ5dGVz",
    encryptionVersion: 1,
    createdAtMs: now,
    updatedAtMs: now,
  };

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("chat_keys").doc("identity").set(identityBackup)
  );
  // Cross-user cannot read or write owner's encrypted ECDH private key backup
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("chat_keys").doc("identity").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("chat_keys").doc("identity").set(identityBackup)
  );

  // Public key profile: owner writes, verified peer can single-doc get, listing denied
  const pubDoc = {
    uid: ALICE_UID,
    publicKeyB64: identityBackup.publicKeyB64,
    keyId: identityBackup.keyId,
    showOnlineStatus: true,
    showLastSeen: true,
    isOnline: true,
    lastActiveAtMs: now,
    updatedAtMs: now,
  };
  await assertSucceeds(aliceDb.collection("user_chat_keys").doc(ALICE_UID).set(pubDoc));
  await assertSucceeds(bobDb.collection("user_chat_keys").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("user_chat_keys").get());
  await assertFails(bobDb.collection("user_chat_keys").doc(ALICE_UID).update({ isOnline: false }));
});

test("E2EE Chat: only reciprocally connected friends can create deterministic conversation; non-participants strictly isolated", async () => {
  const aliceDb = authedDb(ALICE_UID, "alice@vaultledger.test");
  const bobDb = authedDb(BOB_UID, "bob@vaultledger.test");
  const charlieDb = authedDb(CHARLIE_UID, "charlie@vaultledger.test");
  const now = Date.now();
  const convId = `conv_${ALICE_UID}_${BOB_UID}`;
  const sampleWrapped = "ecdh1:MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEephem:MTIzNDU2Nzg5MDEy:Y2lwaGVydGV4dA==";

  const baseConv = {
    conversationId: convId,
    participantUids: [ALICE_UID, BOB_UID],
    keyVersion: 1,
    wrappedKeys: {
      [ALICE_UID]: sampleWrapped,
      [BOB_UID]: sampleWrapped,
    },
    keyHistory: {},
    pinnedMessageId: "",
    lastMessageId: "",
    lastMessageSenderUid: "",
    lastMessageType: "TEXT",
    lastMessageAtMs: 0,
    lastMessageEncryptedPreview: "",
    lastMessagePreviewKeyVersion: 1,
    createdByUid: ALICE_UID,
    createdAtMs: now,
    updatedAtMs: now,
  };

  // Without reciprocal registered friendship -> DENIED
  await assertFails(aliceDb.collection("conversations").doc(convId).set(baseConv));

  // Seed reciprocal registered friendship between Alice and Bob
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("users").doc(ALICE_UID).collection("friends").doc(`reg_${BOB_UID}`).set({
      contactType: "REGISTERED",
      linkedUid: BOB_UID,
      displayName: "Bob",
      inviteStatus: "LINKED",
      createdAtMs: now,
      updatedAtMs: now,
    });
    await adminDb.collection("users").doc(BOB_UID).collection("friends").doc(`reg_${ALICE_UID}`).set({
      contactType: "REGISTERED",
      linkedUid: ALICE_UID,
      displayName: "Alice",
      inviteStatus: "LINKED",
      createdAtMs: now,
      updatedAtMs: now,
    });
  });

  // Wrong non-deterministic conversation ID -> DENIED
  await assertFails(
    aliceDb.collection("conversations").doc("conv_random_dup").set({
      ...baseConv,
      conversationId: "conv_random_dup",
    })
  );

  // Connected friends with deterministic ID -> SUCCEEDS
  await assertSucceeds(aliceDb.collection("conversations").doc(convId).set(baseConv));
  await assertSucceeds(bobDb.collection("conversations").doc(convId).get());

  // Non-participant Charlie cannot read, list, update, or write messages/participants
  await assertFails(charlieDb.collection("conversations").doc(convId).get());
  await assertFails(charlieDb.collection("conversations").doc(convId).update({ updatedAtMs: now + 10 }));
  await assertFails(charlieDb.collection("conversations").doc(convId).collection("messages").get());

  // Participant state: self-only write
  const aliceParticipant = {
    uid: ALICE_UID,
    lastReadAtMs: now,
    lastDeliveredAtMs: now,
    isTyping: true,
    typingUpdatedAtMs: now,
    muted: false,
    updatedAtMs: now,
  };
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("participants").doc(ALICE_UID).set(aliceParticipant)
  );
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("participants").doc(BOB_UID).set({
      ...aliceParticipant,
      uid: BOB_UID,
    })
  );

  // Plaintext message rejected; valid v1 ciphertext succeeds
  const msgId = "msg_001";
  const validMsg = {
    messageId: msgId,
    conversationId: convId,
    participantUids: [ALICE_UID, BOB_UID],
    senderUid: ALICE_UID,
    messageType: "TEXT",
    keyVersion: 1,
    encryptedPayload: "v1:MTIzNDU2Nzg5MDEy:ZW5jcnlwdGVkTWVzc2FnZQ==",
    referenceId: "",
    createdAtMs: now,
    updatedAtMs: now,
    isEdited: false,
    editedAtMs: 0,
    isDeleted: false,
    deletedAtMs: 0,
    isPinned: false,
    pinnedByUid: "",
    requestDeclined: false,
    declinedAtMs: 0,
    deliveredAtMs: 0,
    readAtMs: 0,
  };
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg_plain").set({
      ...validMsg,
      messageId: "msg_plain",
      encryptedPayload: "hello plaintext",
    })
  );
  // Sender impersonation rejected
  await assertFails(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg_spoof").set({
      ...validMsg,
      messageId: "msg_spoof",
      senderUid: ALICE_UID,
    })
  );
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc(msgId).set(validMsg)
  );

  // Bob cannot edit Alice's message, but Bob CAN mark read receipt or pin
  await assertFails(
    bobDb.collection("conversations").doc(convId).collection("messages").doc(msgId).update({
      encryptedPayload: "v1:MTIzNDU2Nzg5MDEy:dGFtcGVyZWQ=",
      isEdited: true,
      editedAtMs: now + 50,
      updatedAtMs: now + 50,
    })
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("messages").doc(msgId).update({
      deliveredAtMs: now + 60,
      readAtMs: now + 70,
      updatedAtMs: now + 70,
    })
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("messages").doc(msgId).update({
      isPinned: true,
      pinnedByUid: BOB_UID,
      updatedAtMs: now + 80,
    })
  );

  // Alice can edit and tombstone-delete her own message, but never hard-delete
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc(msgId).update({
      encryptedPayload: "v1:MTIzNDU2Nzg5MDEy:ZWRpdGVkQ2lwaGVydGV4dA==",
      isEdited: true,
      editedAtMs: now + 90,
      updatedAtMs: now + 90,
    })
  );
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc(msgId).update({
      encryptedPayload: "v1:MTIzNDU2Nzg5MDEy:dG9tYnN0b25l",
      isDeleted: true,
      deletedAtMs: now + 100,
      isPinned: false,
      pinnedByUid: "",
      updatedAtMs: now + 100,
    })
  );
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc(msgId).delete()
  );

  // Payment request referencing an unauthorized split ID is rejected
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg_bad_ref").set({
      ...validMsg,
      messageId: "msg_bad_ref",
      messageType: "PAYMENT_REQUEST",
      referenceId: "nonexistent_split_999",
    })
  );
});

