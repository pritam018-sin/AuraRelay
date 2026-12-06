/**
 * AuraRelay Free-Tier Node.js FCM Relay & Auto-Sweep Worker (Spark Plan Compatible)
 *
 * Watches per-user subcollections directly so zero manual Firestore collectionGroup
 * indexes are required.
 */
const fs = require("fs");
const path = require("path");
const { initializeApp, cert } = require("firebase-admin/app");
const { getFirestore, Timestamp } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

const keyPath = path.join(__dirname, "service-account.json");
if (!fs.existsSync(keyPath)) {
  console.error("Missing ./service-account.json (download from Firebase Console -> Project Settings -> Service Accounts)");
  process.exit(1);
}

initializeApp({
  credential: cert(require(keyPath)),
});

const db = getFirestore();
const messaging = getMessaging();
const startupMs = Date.now();
const watchedUsers = new Set();
const seenOtps = new Set();

console.log("[AuraRelay Relay Worker] Starting per-user OTP listener...");

function attachUserOtpListener(uid) {
  if (watchedUsers.has(uid)) return;
  watchedUsers.add(uid);
  console.log(`[Watch] Attached listener for uid=${uid}`);

  db.collection("users")
    .doc(uid)
    .collection("otps")
    .where("expireAt", ">", Timestamp.now())
    .onSnapshot(
      async (snapshot) => {
        for (const change of snapshot.docChanges()) {
          if (change.type !== "added") continue;

          const doc = change.doc;
          const fullPath = doc.ref.path;
          if (seenOtps.has(fullPath)) continue;
          seenOtps.add(fullPath);

          const data = doc.data() || {};
          const createdMs = data.createdAt?.toDate ? data.createdAt.toDate().getTime() : Date.now();
          // Skip pre-existing OTPs older than 30s before worker booted
          if (createdMs < startupMs - 30_000) continue;

          try {
            const devicesSnap = await db
              .collection("users")
              .doc(uid)
              .collection("devices")
              .where("role", "==", "MAIN_RECEIVER")
              .get();

            const tokens = [];
            devicesSnap.forEach((d) => {
              const t = d.get("fcmToken");
              if (t && typeof t === "string" && t.trim()) tokens.push(t.trim());
            });

            if (tokens.length === 0) {
              console.log(`[Skip] No MAIN_RECEIVER FCM token registered for uid=${uid}`);
              continue;
            }

            const expireAtMs = data.expireAt?.toDate ? String(data.expireAt.toDate().getTime()) : "";
            const cipherPayload = typeof data.cipherPayload === "string" ? data.cipherPayload : "";

            const res = await messaging.sendEachForMulticast({
              tokens,
              data: { otpId: doc.id, cipherPayload, expireAtMs },
              android: { priority: "high", ttl: 600000 },
            });

            console.log(`[FCM Sent] otpId=${doc.id} success=${res.successCount} failed=${res.failureCount}`);
          } catch (err) {
            console.error(`[FCM Error] otpId=${doc.id}:`, err.message);
          }
        }
      },
      (err) => {
        console.error(`[OTP Listener Error uid=${uid}]`, err.message);
      }
    );
}

async function discoverUsers() {
  try {
    const refs = await db.collection("users").listDocuments();
    refs.forEach((ref) => attachUserOtpListener(ref.id));
  } catch (err) {
    console.error("[Discover Users Error]", err.message);
  }
}

db.collection("users").onSnapshot(
  (snap) => {
    snap.docs.forEach((d) => attachUserOtpListener(d.id));
  },
  (err) => console.error("[Users Snapshot Error]", err.message)
);

discoverUsers();
setInterval(discoverUsers, 30_000);

// Sweep expired OTPs & old pings per user every 60 seconds
setInterval(async () => {
  try {
    const now = Timestamp.now();
    for (const uid of watchedUsers) {
      const expiredSnap = await db
        .collection("users")
        .doc(uid)
        .collection("otps")
        .where("expireAt", "<=", now)
        .limit(100)
        .get();

      if (!expiredSnap.empty) {
        const batch = db.batch();
        expiredSnap.docs.forEach((d) => batch.delete(d.ref));
        await batch.commit();
        console.log(`[TTL Sweep] uid=${uid} purged ${expiredSnap.size} expired OTP doc(s).`);
      }

      const oldCutoff = Timestamp.fromMillis(Date.now() - 120_000);
      const oldPings = await db
        .collection("users")
        .doc(uid)
        .collection("pings")
        .where("createdAt", "<=", oldCutoff)
        .limit(50)
        .get();

      if (!oldPings.empty) {
        const pingBatch = db.batch();
        oldPings.docs.forEach((d) => pingBatch.delete(d.ref));
        await pingBatch.commit();
      }
    }
  } catch (err) {
    console.error("[Sweep Error]", err.message);
  }
}, 60_000);
