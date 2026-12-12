"use strict";

const test = require("node:test");
const assert = require("node:assert/strict");
const {
  PhoneLookupError,
  normalizeE164,
  computePhoneHmac,
  evaluateSlidingWindowRateLimit,
  syncVerifiedPhoneIndexCore,
  lookupUserByVerifiedPhoneCore,
} = require("./phoneLookupCore");

const TEST_PEPPER = "vaultledger-test-only-server-pepper-64-chars-0123456789abcdef01";

function createInMemoryStore() {
  const phoneIndex = new Map();
  const directory = new Map();
  const users = new Map();
  const userMeta = new Map();
  const rateLimits = new Map();

  // Simple per-key mutex chain to mirror Firestore transaction serialization under concurrency
  let txQueue = Promise.resolve();
  function serializeTx(fn) {
    const next = txQueue.then(fn, fn);
    txQueue = next.catch(() => {});
    return next;
  }

  return {
    phoneIndex,
    directory,
    users,
    userMeta,
    rateLimits,

    async incrementRateLimit(callerUid, nowMs, maxRequests, windowMs) {
      return serializeTx(async () => {
        const prev = rateLimits.get(callerUid);
        const evaluation = evaluateSlidingWindowRateLimit(
          prev ? prev.timestamps : [],
          nowMs,
          maxRequests,
          windowMs
        );
        if (!evaluation.allowed) {
          return {
            allowed: false,
            count: evaluation.count,
            retryAfterSeconds: evaluation.retryAfterSeconds,
          };
        }
        rateLimits.set(callerUid, {
          timestamps: evaluation.nextTimestamps,
          windowStartMs: evaluation.windowStartMs,
          count: evaluation.count,
        });
        return { allowed: true, count: evaluation.count, retryAfterSeconds: 0 };
      });
    },

    async getUserPreviousPhoneHmacKey(uid) {
      return userMeta.get(uid)?.activePhoneHmacKey || null;
    },

    async syncPhoneIndexAtomic({ authUid, targetKey, enabled, nowMs }) {
      return serializeTx(async () => {
        const previousKey = userMeta.get(authUid)?.activePhoneHmacKey || null;
        if (previousKey && previousKey !== targetKey) {
          const prevEntry = phoneIndex.get(previousKey);
          if (prevEntry && prevEntry.uid === authUid) {
            phoneIndex.delete(previousKey);
          }
        }
        if (enabled && targetKey) {
          phoneIndex.set(targetKey, {
            uid: authUid,
            phoneDiscoverabilityEnabled: true,
            updatedAtMs: nowMs,
          });
          userMeta.set(authUid, { activePhoneHmacKey: targetKey, updatedAtMs: nowMs });
        } else {
          if (targetKey) {
            const targetEntry = phoneIndex.get(targetKey);
            if (targetEntry && targetEntry.uid === authUid) {
              phoneIndex.delete(targetKey);
            }
          }
          userMeta.delete(authUid);
        }
      });
    },

    async deletePhoneIndexIfOwned(hmacKey, authUid) {
      return serializeTx(async () => {
        const existing = phoneIndex.get(hmacKey);
        if (existing && existing.uid === authUid) {
          phoneIndex.delete(hmacKey);
          return { deleted: true };
        }
        return { deleted: false };
      });
    },

    async getPhoneIndex(hmacKey) {
      return phoneIndex.get(hmacKey) || null;
    },

    async getPublicDirectoryProfile(uid) {
      return directory.get(uid) || null;
    },

    async updateDirectoryAndUserPhoneStatus(uid, info) {
      return serializeTx(async () => {
        const prev = directory.get(uid) || { uid, discoverabilityEnabled: true };
        directory.set(uid, {
          ...prev,
          uid,
          displayName: info.displayName,
          phoneVerified: info.phoneVerified,
          phoneDiscoverabilityEnabled: info.phoneDiscoverabilityEnabled,
          updatedAtMs: info.updatedAtMs,
        });
        const prevUser = users.get(uid) || { uid };
        const nextUser = {
          ...prevUser,
          phoneVerified: info.phoneVerified,
          phoneDiscoverabilityEnabled: info.phoneDiscoverabilityEnabled,
          updatedAtMs: info.updatedAtMs,
        };
        if (info.phoneLast4) {
          nextUser.phoneLast4 = info.phoneLast4;
        } else {
          delete nextUser.phoneLast4;
        }
        users.set(uid, nextUser);
        if (info.activePhoneHmacKey) {
          userMeta.set(uid, { activePhoneHmacKey: info.activePhoneHmacKey });
        } else {
          userMeta.delete(uid);
        }
      });
    },
  };
}

test("1. E.164 normalization and server-peppered HMAC-SHA256 validation", () => {
  assert.equal(normalizeE164("+91 98765-43210"), "+919876543210");
  assert.equal(normalizeE164("+1 (415) 555-2671"), "+14155552671");

  // Invalid Indian number starting with 5 rejected
  assert.throws(() => normalizeE164("+915123456789"), PhoneLookupError);

  // Missing or short pepper rejected
  assert.throws(() => computePhoneHmac("+919876543210", "short"), PhoneLookupError);
  assert.throws(() => computePhoneHmac("+919876543210", ""), PhoneLookupError);

  // Deterministic for same pepper, completely different for another pepper
  const hmac1 = computePhoneHmac("+919876543210", TEST_PEPPER);
  const hmac2 = computePhoneHmac("+91 98765 43210", TEST_PEPPER);
  const hmacOther = computePhoneHmac("+919876543210", `${TEST_PEPPER}_rotated`);
  assert.equal(hmac1, hmac2);
  assert.equal(hmac1.length, 64);
  assert.notEqual(hmac1, hmacOther);
  assert.ok(!hmac1.includes("9876543210"));
});

test("2. Only Firebase-verified phone numbers can be indexed and discovered with minimal fields", async () => {
  const store = createInMemoryStore();

  // Unverified phone rejected when enabling phone discovery
  await assert.rejects(
    syncVerifiedPhoneIndexCore({
      authUid: "alice",
      verifiedPhoneFromAuth: null,
      phoneDiscoverabilityEnabled: true,
      displayName: "Alice Vance",
      pepper: TEST_PEPPER,
      store,
    }),
    (err) => err instanceof PhoneLookupError && err.code === "failed-precondition"
  );

  // Verified phone indexed when opted in
  const syncRes = await syncVerifiedPhoneIndexCore({
    authUid: "alice",
    verifiedPhoneFromAuth: "+919876543210",
    phoneDiscoverabilityEnabled: true,
    displayName: "Alice Vance",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(syncRes.indexed, true);
  assert.equal(syncRes.phoneLast4, "3210");

  // Store contains extra private fields on directory to prove lookup filters them out
  store.directory.set("alice", {
    ...store.directory.get("alice"),
    email: "alice@private.example",
    rawPhone: "+919876543210",
  });

  // Bob looks up Alice by verified phone -> receives ONLY minimal public profile
  const res = await lookupUserByVerifiedPhoneCore({
    authUid: "bob",
    rawPhone: "+91 98765 43210",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(res.found, true);
  assert.equal(res.user.uid, "alice");
  assert.equal(res.user.displayName, "Alice Vance");
  assert.equal(res.user.phoneVerified, true);
  assert.equal(res.user.email, undefined);
  assert.equal(res.user.rawPhone, undefined);

  // Self-lookup returns not found
  const selfRes = await lookupUserByVerifiedPhoneCore({
    authUid: "alice",
    rawPhone: "+919876543210",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(selfRes.found, false);

  // Disabling phone discoverability removes HMAC index immediately
  await syncVerifiedPhoneIndexCore({
    authUid: "alice",
    verifiedPhoneFromAuth: "+919876543210",
    phoneDiscoverabilityEnabled: false,
    displayName: "Alice Vance",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(store.phoneIndex.size, 0);

  const afterOptOut = await lookupUserByVerifiedPhoneCore({
    authUid: "bob",
    rawPhone: "+919876543210",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(afterOptOut.found, false);
});

test("3. Unauthenticated calls rejected and sliding-window rate limit blocks boundary bursts & concurrent floods", async () => {
  const store = createInMemoryStore();

  await assert.rejects(
    lookupUserByVerifiedPhoneCore({
      authUid: null,
      rawPhone: "+919876543210",
      pepper: TEST_PEPPER,
      store,
    }),
    (err) => err instanceof PhoneLookupError && err.code === "unauthenticated"
  );

  const windowMs = 15 * 60 * 1000;
  const baseNow = 1_700_000_000_000;

  // Send 10 requests near the end of minute 14 (14m50s - 14m59s)
  for (let i = 0; i < 10; i++) {
    const r = await lookupUserByVerifiedPhoneCore({
      authUid: "scanner_uid",
      rawPhone: `+91987654321${i}`,
      pepper: TEST_PEPPER,
      store,
      nowMs: baseNow + (14 * 60 + 50 + i) * 1000,
    });
    assert.equal(r.found, false);
  }

  // Sliding-window test: 2 seconds later (15m01s, crossing what would be a fixed-window boundary!) MUST STILL BE BLOCKED
  await assert.rejects(
    lookupUserByVerifiedPhoneCore({
      authUid: "scanner_uid",
      rawPhone: "+919876543299",
      pepper: TEST_PEPPER,
      store,
      nowMs: baseNow + (15 * 60 + 1) * 1000,
    }),
    (err) => err instanceof PhoneLookupError && err.code === "resource-exhausted" && err.details.retryAfterSeconds > 0
  );

  // After oldest timestamp (14m50s) ages past 15 minutes (29m51s), 1 slot opens
  const afterSlide = await lookupUserByVerifiedPhoneCore({
    authUid: "scanner_uid",
    rawPhone: "+919876543299",
    pepper: TEST_PEPPER,
    store,
    nowMs: baseNow + (14 * 60 + 50) * 1000 + windowMs + 1000,
  });
  assert.equal(afterSlide.found, false);

  // Concurrent flood test: 15 parallel requests for a fresh caller -> exactly 10 succeed, 5 rejected
  const concurrentResults = await Promise.allSettled(
    Array.from({ length: 15 }, (_, idx) =>
      lookupUserByVerifiedPhoneCore({
        authUid: "concurrent_caller",
        rawPhone: `+9198765400${String(idx).padStart(2, "0")}`,
        pepper: TEST_PEPPER,
        store,
        nowMs: baseNow + 1000,
      })
    )
  );
  const fulfilled = concurrentResults.filter((r) => r.status === "fulfilled");
  const rejected = concurrentResults.filter(
    (r) => r.status === "rejected" && r.reason instanceof PhoneLookupError && r.reason.code === "resource-exhausted"
  );
  assert.equal(fulfilled.length, 10);
  assert.equal(rejected.length, 5);
});

test("4. Phone unlink cleans up stale HMAC index, clears phoneLast4/flags, and is idempotent", async () => {
  const store = createInMemoryStore();

  // Alice verifies and indexes phone
  await syncVerifiedPhoneIndexCore({
    authUid: "alice",
    verifiedPhoneFromAuth: "+919876543210",
    phoneDiscoverabilityEnabled: true,
    displayName: "Alice Vance",
    pepper: TEST_PEPPER,
    store,
  });
  const aliceHmac = computePhoneHmac("+919876543210", TEST_PEPPER);
  assert.equal(store.phoneIndex.get(aliceHmac)?.uid, "alice");
  assert.equal(store.users.get("alice")?.phoneLast4, "3210");

  // Alice unlinks phone from Firebase Auth -> verifiedPhoneFromAuth is now null
  const unlinkRes = await syncVerifiedPhoneIndexCore({
    authUid: "alice",
    verifiedPhoneFromAuth: null,
    phoneDiscoverabilityEnabled: false,
    displayName: "Alice Vance",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(unlinkRes.indexed, false);
  assert.equal(unlinkRes.phoneVerified, false);
  assert.equal(unlinkRes.phoneLast4, null);
  assert.equal(unlinkRes.unlinked, true);
  assert.equal(store.phoneIndex.has(aliceHmac), false, "Stale phone_index entry must be deleted on unlink");
  assert.equal(store.directory.get("alice")?.phoneVerified, false);
  assert.equal(store.directory.get("alice")?.phoneDiscoverabilityEnabled, false);
  assert.equal(store.users.get("alice")?.phoneLast4, undefined, "phoneLast4 must be cleared on unlink");
  assert.equal(store.userMeta.has("alice"), false);

  // Repeated unlink call is idempotent
  const repeatRes = await syncVerifiedPhoneIndexCore({
    authUid: "alice",
    verifiedPhoneFromAuth: null,
    phoneDiscoverabilityEnabled: false,
    displayName: "Alice Vance",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(repeatRes.unlinked, true);

  // Even if caller mistakenly passes phoneDiscoverabilityEnabled: true after unlink,
  // stale index is STILL cleaned up before throwing failed-precondition
  await syncVerifiedPhoneIndexCore({
    authUid: "alice",
    verifiedPhoneFromAuth: "+919876543210",
    phoneDiscoverabilityEnabled: true,
    displayName: "Alice Vance",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(store.phoneIndex.has(aliceHmac), true);

  await assert.rejects(
    syncVerifiedPhoneIndexCore({
      authUid: "alice",
      verifiedPhoneFromAuth: null,
      phoneDiscoverabilityEnabled: true,
      displayName: "Alice Vance",
      pepper: TEST_PEPPER,
      store,
    }),
    (err) => err instanceof PhoneLookupError && err.code === "failed-precondition"
  );
  assert.equal(store.phoneIndex.has(aliceHmac), false, "Stale index must be cleaned even when throwing failed-precondition");
  assert.equal(store.directory.get("alice")?.phoneVerified, false);
});

test("5. Recycled phone number ownership protection prevents User A stale cleanup from deleting User B mapping", async () => {
  const store = createInMemoryStore();
  const recycledNumber = "+919876543210";
  const newAliceNumber = "+919123456789";
  const recycledHmac = computePhoneHmac(recycledNumber, TEST_PEPPER);
  const newAliceHmac = computePhoneHmac(newAliceNumber, TEST_PEPPER);

  // Step 1: User A owns recycledNumber
  await syncVerifiedPhoneIndexCore({
    authUid: "userA",
    verifiedPhoneFromAuth: recycledNumber,
    phoneDiscoverabilityEnabled: true,
    displayName: "User A",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(store.phoneIndex.get(recycledHmac)?.uid, "userA");
  assert.equal(store.userMeta.get("userA")?.activePhoneHmacKey, recycledHmac);

  // Step 2: Carrier recycles phone number -> User B verifies it via Firebase Phone Auth and indexes it
  await syncVerifiedPhoneIndexCore({
    authUid: "userB",
    verifiedPhoneFromAuth: recycledNumber,
    phoneDiscoverabilityEnabled: true,
    displayName: "User B",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(store.phoneIndex.get(recycledHmac)?.uid, "userB");

  // Step 3: User A later updates to a new number (triggering stale cleanup of previousKey = recycledHmac)
  await syncVerifiedPhoneIndexCore({
    authUid: "userA",
    verifiedPhoneFromAuth: newAliceNumber,
    phoneDiscoverabilityEnabled: true,
    displayName: "User A",
    pepper: TEST_PEPPER,
    store,
  });

  // User B's active mapping MUST remain completely intact!
  assert.equal(store.phoneIndex.get(recycledHmac)?.uid, "userB", "User A stale cleanup MUST NOT delete User B's active mapping");
  assert.equal(store.phoneIndex.get(newAliceHmac)?.uid, "userA");

  // User C searching recycledNumber still discovers User B
  const lookupB = await lookupUserByVerifiedPhoneCore({
    authUid: "userC",
    rawPhone: recycledNumber,
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(lookupB.found, true);
  assert.equal(lookupB.user.uid, "userB");

  // Step 4: Even if User A's stale metadata still pointed to recycledHmac and User A unlinks, User B stays intact
  store.userMeta.set("userA", { activePhoneHmacKey: recycledHmac });
  await syncVerifiedPhoneIndexCore({
    authUid: "userA",
    verifiedPhoneFromAuth: null,
    phoneDiscoverabilityEnabled: false,
    displayName: "User A",
    pepper: TEST_PEPPER,
    store,
  });
  assert.equal(store.phoneIndex.get(recycledHmac)?.uid, "userB", "User A unlink MUST NOT delete User B's active mapping");
});
