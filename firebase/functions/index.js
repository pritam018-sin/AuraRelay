const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

exports.notifyMainOnOtp = onDocumentCreated(
  "users/{uid}/otps/{otpId}",
  async (event) => {
    const snap = event.data;
    if (!snap) return;

    const uid = event.params.uid;
    const otpId = event.params.otpId;
    const data = snap.data() || {};
    const db = getFirestore();

    const devicesSnap = await db
      .collection("users")
      .doc(uid)
      .collection("devices")
      .where("role", "==", "MAIN_RECEIVER")
      .get();

    const tokens = [];
    const tokenDocRefs = [];

    devicesSnap.forEach((doc) => {
      const fcmToken = doc.get("fcmToken");
      if (fcmToken && typeof fcmToken === "string" && fcmToken.trim().length > 0) {
        tokens.push(fcmToken.trim());
        tokenDocRefs.push(doc.ref);
      }
    });

    if (tokens.length === 0) return;

    const expireAtMs = data.expireAt?.toDate ? String(data.expireAt.toDate().getTime()) : "";
    const cipherPayload = typeof data.cipherPayload === "string" ? data.cipherPayload : "";

    const message = {
      tokens,
      data: {
        otpId,
        cipherPayload,
        expireAtMs,
      },
      android: {
        priority: "high",
        ttl: 600000,
      },
    };

    const response = await getMessaging().sendEachForMulticast(message);
    const cleanupTasks = [];

    response.responses.forEach((res, idx) => {
      if (!res.success) {
        const code = res.error?.code;
        if (
          code === "messaging/registration-token-not-registered" ||
          code === "messaging/invalid-registration-token"
        ) {
          cleanupTasks.push(tokenDocRefs[idx].update({ fcmToken: "" }));
        }
      }
    });

    if (cleanupTasks.length > 0) {
      await Promise.all(cleanupTasks);
    }
  }
);
