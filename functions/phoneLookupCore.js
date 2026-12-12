"use strict";

const crypto = require("crypto");

const MIN_PEPPER_LENGTH = 32;
const DEFAULT_MAX_REQUESTS = 10;
const DEFAULT_WINDOW_MS = 15 * 60 * 1000; // 15 minutes
const E164_REGEX = /^\+[1-9][0-9]{7,14}$/;

class PhoneLookupError extends Error {
  constructor(code, message, details = undefined) {
    super(message);
    this.name = "PhoneLookupError";
    this.code = code;
    this.details = details;
  }
}

/**
 * Validates and normalizes an E.164 phone number string.
 * Throws PhoneLookupError('invalid-argument') if invalid.
 */
function normalizeE164(rawPhone) {
  if (typeof rawPhone !== "string") {
    throw new PhoneLookupError("invalid-argument", "A valid E.164 mobile number is required.");
  }
  const compact = rawPhone.trim().replace(/[\s\-().]/g, "");
  if (!E164_REGEX.test(compact)) {
    throw new PhoneLookupError(
      "invalid-argument",
      "Mobile number must be in E.164 format (e.g. +919876543210)."
    );
  }
  if (compact.startsWith("+91")) {
    const national = compact.slice(3);
    if (!/^[6-9][0-9]{9}$/.test(national)) {
      throw new PhoneLookupError(
        "invalid-argument",
        "Indian mobile numbers must be 10 digits starting with 6, 7, 8, or 9."
      );
    }
  }
  return compact;
}

/**
 * Computes a server-peppered HMAC-SHA256 digest of a normalized E.164 phone number.
 * Never logs the raw phone number or the secret pepper.
 */
function computePhoneHmac(e164Phone, pepper) {
  if (typeof pepper !== "string" || pepper.trim().length < MIN_PEPPER_LENGTH) {
    throw new PhoneLookupError(
      "failed-precondition",
      "PHONE_LOOKUP_HMAC_PEPPER secret is not configured or is shorter than 32 characters."
    );
  }
  const normalized = normalizeE164(e164Phone);
  return crypto.createHmac("sha256", pepper).update(normalized, "utf8").digest("hex");
}

/**
 * Pure sliding-window rate-limit evaluation shared by Firestore transactions and unit tests.
 * Eliminates fixed-window boundary bursts while preserving the 10-requests / 15-minute policy.
 */
function evaluateSlidingWindowRateLimit(
  storedTimestamps,
  nowMs = Date.now(),
  maxRequests = DEFAULT_MAX_REQUESTS,
  windowMs = DEFAULT_WINDOW_MS
) {
  const cutoffMs = nowMs - windowMs;
  const active = Array.isArray(storedTimestamps)
    ? storedTimestamps
        .filter((ts) => typeof ts === "number" && Number.isFinite(ts) && ts > cutoffMs)
        .sort((a, b) => a - b)
    : [];

  if (active.length >= maxRequests) {
    const oldestActiveMs = active[0];
    const remainingMs = Math.max(1000, oldestActiveMs + windowMs - nowMs);
    return {
      allowed: false,
      count: active.length,
      retryAfterSeconds: Math.ceil(remainingMs / 1000),
      nextTimestamps: active,
      windowStartMs: oldestActiveMs,
    };
  }

  const nextTimestamps = [...active, nowMs];
  return {
    allowed: true,
    count: nextTimestamps.length,
    retryAfterSeconds: 0,
    nextTimestamps,
    windowStartMs: nextTimestamps[0],
  };
}

/**
 * Enforces a sliding-window per-user rate limit backed by an atomic store transaction.
 */
async function enforceRateLimit(
  store,
  callerUid,
  nowMs = Date.now(),
  maxRequests = DEFAULT_MAX_REQUESTS,
  windowMs = DEFAULT_WINDOW_MS
) {
  const result = await store.incrementRateLimit(callerUid, nowMs, maxRequests, windowMs);
  if (!result.allowed) {
    throw new PhoneLookupError(
      "resource-exhausted",
      `Too many phone search requests. Try again in ${result.retryAfterSeconds} seconds.`,
      { retryAfterSeconds: result.retryAfterSeconds }
    );
  }
  return result;
}

/**
 * Synchronizes the authenticated user's Firebase-verified phone number into the server-only
 * `/phone_index/{hmacKey}` collection atomically with strict UID ownership verification.
 *
 * - Uses ONLY the server-trusted verified phone number from Firebase Auth.
 * - Handles phone unlinking cleanly by removing any stale `/phone_index/{previousKey}` owned
 *   by `authUid`, resetting `phoneVerified`/`phoneDiscoverabilityEnabled`, and clearing `phoneLast4`.
 * - Protects recycled phone numbers: stale cleanup NEVER deletes a `/phone_index/{key}` entry
 *   whose `uid` belongs to another user.
 */
async function syncVerifiedPhoneIndexCore({
  authUid,
  verifiedPhoneFromAuth,
  phoneDiscoverabilityEnabled,
  displayName,
  pepper,
  store,
  nowMs = Date.now(),
}) {
  if (!authUid || typeof authUid !== "string") {
    throw new PhoneLookupError("unauthenticated", "Authentication is required.");
  }

  const requestedEnabled = Boolean(phoneDiscoverabilityEnabled);
  const cleanName =
    typeof displayName === "string" && displayName.trim().length > 0
      ? displayName.trim().slice(0, 80)
      : "Vault Member";

  const hasVerifiedPhone =
    typeof verifiedPhoneFromAuth === "string" && verifiedPhoneFromAuth.trim().length > 0;

  // Phone unlink / no verified phone in Firebase Auth:
  // ALWAYS perform idempotent stale-index cleanup owned by authUid first!
  if (!hasVerifiedPhone) {
    if (typeof store.syncPhoneIndexAtomic === "function") {
      await store.syncPhoneIndexAtomic({
        authUid,
        targetKey: null,
        enabled: false,
        nowMs,
      });
    } else {
      const previousKey = await store.getUserPreviousPhoneHmacKey(authUid);
      if (previousKey) {
        if (typeof store.deletePhoneIndexIfOwned === "function") {
          await store.deletePhoneIndexIfOwned(previousKey, authUid);
        } else {
          const existing = await store.getPhoneIndex(previousKey);
          if (existing && existing.uid === authUid) {
            await store.deletePhoneIndex(previousKey);
          }
        }
      }
    }

    await store.updateDirectoryAndUserPhoneStatus(authUid, {
      displayName: cleanName,
      phoneVerified: false,
      phoneDiscoverabilityEnabled: false,
      phoneLast4: null,
      activePhoneHmacKey: null,
      updatedAtMs: nowMs,
    });

    if (requestedEnabled) {
      throw new PhoneLookupError(
        "failed-precondition",
        "Verify and link a mobile number via Firebase Phone Auth before enabling phone discovery."
      );
    }

    return {
      indexed: false,
      phoneVerified: false,
      phoneLast4: null,
      unlinked: true,
    };
  }

  const normalizedPhone = normalizeE164(verifiedPhoneFromAuth);
  const hmacKey = computePhoneHmac(normalizedPhone, pepper);

  if (typeof store.syncPhoneIndexAtomic === "function") {
    await store.syncPhoneIndexAtomic({
      authUid,
      targetKey: hmacKey,
      enabled: requestedEnabled,
      nowMs,
    });
  } else {
    // Fallback for legacy injected stores: verify ownership before any deletion
    const previousKey = await store.getUserPreviousPhoneHmacKey(authUid);
    if (previousKey && previousKey !== hmacKey) {
      if (typeof store.deletePhoneIndexIfOwned === "function") {
        await store.deletePhoneIndexIfOwned(previousKey, authUid);
      } else {
        const existingPrev = await store.getPhoneIndex(previousKey);
        if (existingPrev && existingPrev.uid === authUid) {
          await store.deletePhoneIndex(previousKey);
        }
      }
    }

    if (requestedEnabled) {
      await store.upsertPhoneIndex(hmacKey, {
        uid: authUid,
        phoneDiscoverabilityEnabled: true,
        updatedAtMs: nowMs,
      });
    } else if (typeof store.deletePhoneIndexIfOwned === "function") {
      await store.deletePhoneIndexIfOwned(hmacKey, authUid);
    } else {
      const existingCurrent = await store.getPhoneIndex(hmacKey);
      if (existingCurrent && existingCurrent.uid === authUid) {
        await store.deletePhoneIndex(hmacKey);
      }
    }
  }

  await store.updateDirectoryAndUserPhoneStatus(authUid, {
    displayName: cleanName,
    phoneVerified: true,
    phoneDiscoverabilityEnabled: requestedEnabled,
    phoneLast4: normalizedPhone.slice(-4),
    activePhoneHmacKey: requestedEnabled ? hmacKey : null,
    updatedAtMs: nowMs,
  });

  return {
    indexed: requestedEnabled,
    phoneVerified: true,
    phoneLast4: normalizedPhone.slice(-4),
  };
}

/**
 * Looks up a registered VaultLedger user by verified mobile number using server-side HMAC-SHA256.
 * Enforces auth, per-user sliding-window rate limiting, opt-in discoverability, and minimal public field exposure.
 */
async function lookupUserByVerifiedPhoneCore({
  authUid,
  rawPhone,
  pepper,
  store,
  nowMs = Date.now(),
  maxRequests = DEFAULT_MAX_REQUESTS,
  windowMs = DEFAULT_WINDOW_MS,
}) {
  if (!authUid || typeof authUid !== "string") {
    throw new PhoneLookupError("unauthenticated", "Authentication is required.");
  }

  await enforceRateLimit(store, authUid, nowMs, maxRequests, windowMs);

  const normalizedPhone = normalizeE164(rawPhone);
  const hmacKey = computePhoneHmac(normalizedPhone, pepper);

  const indexEntry = await store.getPhoneIndex(hmacKey);
  if (!indexEntry || !indexEntry.uid || indexEntry.phoneDiscoverabilityEnabled !== true) {
    return { found: false, user: null };
  }

  // Never return the caller's own account in discovery results
  if (indexEntry.uid === authUid) {
    return { found: false, user: null };
  }

  const dirProfile = await store.getPublicDirectoryProfile(indexEntry.uid);
  if (
    !dirProfile ||
    dirProfile.discoverabilityEnabled !== true ||
    dirProfile.phoneDiscoverabilityEnabled !== true ||
    dirProfile.phoneVerified !== true
  ) {
    return { found: false, user: null };
  }

  // Strict minimal public profile — zero email, zero phone number, zero financial data
  return {
    found: true,
    user: {
      uid: dirProfile.uid,
      displayName: dirProfile.displayName,
      phoneVerified: true,
      updatedAtMs: dirProfile.updatedAtMs || nowMs,
    },
  };
}

module.exports = {
  MIN_PEPPER_LENGTH,
  DEFAULT_MAX_REQUESTS,
  DEFAULT_WINDOW_MS,
  PhoneLookupError,
  normalizeE164,
  computePhoneHmac,
  evaluateSlidingWindowRateLimit,
  enforceRateLimit,
  syncVerifiedPhoneIndexCore,
  lookupUserByVerifiedPhoneCore,
};
