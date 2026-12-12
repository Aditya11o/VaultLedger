"use strict";

const admin = require("firebase-admin");
const { FieldValue, getFirestore } = require("firebase-admin/firestore");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const {
  PhoneLookupError,
  evaluateSlidingWindowRateLimit,
  syncVerifiedPhoneIndexCore,
  lookupUserByVerifiedPhoneCore,
} = require("./phoneLookupCore");

const DATABASE_ID = "ai-studio-android-pennywis-7224c73a-f6f7-4647-8b1a-cc3ae27e3d36";
const PHONE_LOOKUP_HMAC_PEPPER = defineSecret("PHONE_LOOKUP_HMAC_PEPPER");

if (!admin.apps.length) {
  admin.initializeApp();
}

function getVaultDb() {
  return getFirestore(admin.app(), DATABASE_ID);
}

function createFirestoreStore(db) {
  return {
    async incrementRateLimit(callerUid, nowMs, maxRequests, windowMs) {
      const ref = db.collection("rate_limits").doc(`phone_lookup_${callerUid}`);
      return db.runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        let storedTimestamps = [];

        if (snap.exists) {
          const data = snap.data() || {};
          if (Array.isArray(data.timestamps)) {
            storedTimestamps = data.timestamps;
          } else if (
            typeof data.windowStartMs === "number" &&
            typeof data.count === "number" &&
            data.count > 0
          ) {
            // Backward-compatible migration from legacy fixed-window bucket
            storedTimestamps = Array.from({ length: data.count }, () => data.windowStartMs);
          }
        }

        const evaluation = evaluateSlidingWindowRateLimit(
          storedTimestamps,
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

        tx.set(ref, {
          uid: callerUid,
          timestamps: evaluation.nextTimestamps,
          windowStartMs: evaluation.windowStartMs,
          count: evaluation.count,
          updatedAtMs: nowMs,
        });
        return { allowed: true, count: evaluation.count, retryAfterSeconds: 0 };
      });
    },

    async getUserPreviousPhoneHmacKey(uid) {
      const snap = await db.collection("rate_limits").doc(`phone_key_meta_${uid}`).get();
      return snap.exists ? snap.data()?.activePhoneHmacKey || null : null;
    },

    /**
     * Atomically transitions a user's `/phone_index/{hmacKey}` mapping and private key metadata
     * inside a single Firestore transaction. Verifies `existing.uid === authUid` before any delete
     * so stale cleanup from User A can NEVER delete a recycled phone number now owned by User B.
     */
    async syncPhoneIndexAtomic({ authUid, targetKey, enabled, nowMs }) {
      const metaRef = db.collection("rate_limits").doc(`phone_key_meta_${authUid}`);
      const targetRef = targetKey ? db.collection("phone_index").doc(targetKey) : null;

      await db.runTransaction(async (tx) => {
        const metaSnap = await tx.get(metaRef);
        const previousKey = metaSnap.exists ? metaSnap.data()?.activePhoneHmacKey || null : null;
        const prevRef =
          previousKey && previousKey !== targetKey
            ? db.collection("phone_index").doc(previousKey)
            : null;

        const prevSnap = prevRef ? await tx.get(prevRef) : null;
        const targetSnap = targetRef ? await tx.get(targetRef) : null;

        if (prevRef && prevSnap && prevSnap.exists && prevSnap.data()?.uid === authUid) {
          tx.delete(prevRef);
        }

        if (enabled && targetRef) {
          tx.set(targetRef, {
            uid: authUid,
            phoneDiscoverabilityEnabled: true,
            updatedAtMs: nowMs,
          });
          tx.set(metaRef, {
            activePhoneHmacKey: targetKey,
            updatedAtMs: nowMs,
          });
        } else {
          if (targetRef && targetSnap && targetSnap.exists && targetSnap.data()?.uid === authUid) {
            tx.delete(targetRef);
          }
          if (metaSnap.exists) {
            tx.delete(metaRef);
          }
        }
      });
    },

    async deletePhoneIndexIfOwned(hmacKey, authUid) {
      const ref = db.collection("phone_index").doc(hmacKey);
      return db.runTransaction(async (tx) => {
        const snap = await tx.get(ref);
        if (snap.exists && snap.data()?.uid === authUid) {
          tx.delete(ref);
          return { deleted: true };
        }
        return { deleted: false };
      });
    },

    async upsertPhoneIndex(hmacKey, payload) {
      const ref = db.collection("phone_index").doc(hmacKey);
      await db.runTransaction(async (tx) => {
        await tx.get(ref);
        tx.set(ref, payload);
      });
    },

    async getPhoneIndex(hmacKey) {
      const snap = await db.collection("phone_index").doc(hmacKey).get();
      return snap.exists ? snap.data() : null;
    },

    async getPublicDirectoryProfile(uid) {
      const snap = await db.collection("user_directory").doc(uid).get();
      return snap.exists ? snap.data() : null;
    },

    async updateDirectoryAndUserPhoneStatus(uid, info) {
      const dirRef = db.collection("user_directory").doc(uid);
      const userRef = db.collection("users").doc(uid);
      const metaRef = db.collection("rate_limits").doc(`phone_key_meta_${uid}`);

      await db.runTransaction(async (tx) => {
        const [dirSnap, userSnap, metaSnap] = await Promise.all([
          tx.get(dirRef),
          tx.get(userRef),
          tx.get(metaRef),
        ]);

        const existingDiscoverable =
          dirSnap.exists && typeof dirSnap.data()?.discoverabilityEnabled === "boolean"
            ? dirSnap.data().discoverabilityEnabled
            : false;
        const existingDirUpdated =
          dirSnap.exists && typeof dirSnap.data()?.updatedAtMs === "number"
            ? dirSnap.data().updatedAtMs
            : 0;
        const safeDirUpdatedAtMs = Math.max(info.updatedAtMs, existingDirUpdated + 1);

        tx.set(
          dirRef,
          {
            uid,
            displayName: info.displayName,
            normalizedDisplayName: info.displayName.toLowerCase().trim().replace(/\s+/g, " "),
            discoverabilityEnabled: existingDiscoverable,
            phoneVerified: info.phoneVerified,
            phoneDiscoverabilityEnabled: existingDiscoverable && info.phoneDiscoverabilityEnabled,
            updatedAtMs: safeDirUpdatedAtMs,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );

        // Only update /users/{uid} if it already exists so we never create a partial invalid profile
        if (userSnap.exists) {
          const userData = userSnap.data() || {};
          const existingCreated =
            typeof userData.createdAtMs === "number" ? userData.createdAtMs : 0;
          const existingUpdated =
            typeof userData.updatedAtMs === "number" ? userData.updatedAtMs : 0;
          const safeUserUpdatedAtMs = Math.max(
            info.updatedAtMs,
            existingCreated,
            existingUpdated + 1
          );
          const userUpdate = {
            phoneVerified: info.phoneVerified,
            phoneDiscoverabilityEnabled: info.phoneDiscoverabilityEnabled,
            updatedAtMs: safeUserUpdatedAtMs,
            updatedAt: FieldValue.serverTimestamp(),
          };
          if (info.phoneLast4) {
            userUpdate.phoneLast4 = info.phoneLast4;
          } else {
            userUpdate.phoneLast4 = FieldValue.delete();
          }
          tx.update(userRef, userUpdate);
        }

        if (info.activePhoneHmacKey) {
          tx.set(metaRef, {
            activePhoneHmacKey: info.activePhoneHmacKey,
            updatedAtMs: info.updatedAtMs,
          });
        } else if (metaSnap.exists) {
          tx.delete(metaRef);
        }
      });
    },
  };
}

function toHttpsError(err) {
  if (err instanceof HttpsError) return err;
  if (err instanceof PhoneLookupError) {
    return new HttpsError(err.code, err.message, err.details);
  }
  return new HttpsError("internal", "Unable to process phone discovery request.");
}

exports.syncVerifiedPhoneIndex = onCall(
  {
    region: "us-central1",
    enforceAppCheck: true,
    secrets: [PHONE_LOOKUP_HMAC_PEPPER],
  },
  async (request) => {
    try {
      const authUid = request.auth?.uid;
      if (!authUid) {
        throw new HttpsError("unauthenticated", "Authentication is required.");
      }

      // Read authoritative Firebase-verified phone number directly from Firebase Auth Admin SDK
      const userRecord = await admin.auth().getUser(authUid);
      const db = getVaultDb();
      const store = createFirestoreStore(db);

      return await syncVerifiedPhoneIndexCore({
        authUid,
        verifiedPhoneFromAuth: userRecord.phoneNumber || null,
        phoneDiscoverabilityEnabled: Boolean(request.data?.phoneDiscoverabilityEnabled),
        displayName: request.data?.displayName || userRecord.displayName || "Vault Member",
        pepper: PHONE_LOOKUP_HMAC_PEPPER.value(),
        store,
      });
    } catch (err) {
      throw toHttpsError(err);
    }
  }
);

exports.lookupUserByVerifiedPhone = onCall(
  {
    region: "us-central1",
    enforceAppCheck: true,
    secrets: [PHONE_LOOKUP_HMAC_PEPPER],
  },
  async (request) => {
    try {
      const authUid = request.auth?.uid;
      if (!authUid) {
        throw new HttpsError("unauthenticated", "Authentication is required.");
      }

      const db = getVaultDb();
      const store = createFirestoreStore(db);

      return await lookupUserByVerifiedPhoneCore({
        authUid,
        rawPhone: request.data?.phoneE164,
        pepper: PHONE_LOOKUP_HMAC_PEPPER.value(),
        store,
      });
    } catch (err) {
      throw toHttpsError(err);
    }
  }
);
