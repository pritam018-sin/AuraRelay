# AuraRelay — Complete Firebase Setup & "App Blocked" Fix Guide

---

## PART 1: "App Block Kyu Ho Raha Tha?" & Fix Kaise Hua

Android / Google Play Protect sideloaded apps ko **2 reasons** se block karta hai:
1. **SMS Permissions (`RECEIVE_SMS`, `READ_SMS`)**: Play Protect / Android 14–16 File Manager, WhatsApp, ya Chrome se install kiye gaye kisi bhi SMS-reading APK ko automatically block kar deta hai.
2. **Debug Certificate**: Purana APK debug key se signed tha.

### Isliye Ab 2 Alag-Alag Signed APKs Banaye Gaye Hain:
1. **`APKs-For-Release\AuraRelay-Main-v1.0.0.apk`** → **Main Phone (Daily Phone)** ke liye:
   - Isme **ZERO SMS permissions** hain, aur yeh proper Release Keystore se signed hai.
   - Aapke Main Phone par Play Protect block nahi karega!
2. **`APKs-For-Release\AuraRelay-Spare-v1.0.0.apk`** → **Spare SIM Phone** ke liye:
   - Isme SMS listener + SIM filter + ForegroundService hai (Release Keystore se signed).
   - **Spare Phone par bina block huye install karne ke 2 tareeke:**
     - **Tareeka 1 (Sabse Best — 100% Working)**: Spare phone ko USB cable se PC me lagayein (USB Debugging ON) aur **`AuraRelay\install-aurarelay-spare-adb.bat`** par double-click karein. USB/ADB install ko Play Protect sideload scanner block nahi karta!
     - **Tareeka 2 (Bina PC ke direct APK)**: Play Protect popup aane par **"More details" → "Install anyway"** dabayein. Agar "Install anyway" option hi na dikhe, toh install karne ke 1 minute ke liye *Play Store → Profile photo → Play Protect → Settings (⚙️) → "Scan apps with Play Protect" OFF* karein → APK install karein → wapas ON kar dein! (Phir *Settings → Apps → AuraRelay Spare → top-right ⋮ → Allow restricted settings* ON karein.)

> **Note**: Purana APK agar phone me hai toh naya install karne se pehle purana uninstall kar dein (kyunki signing key change hui hai).

---

## PART 2: Firebase Setup — Exact Click-by-Click & Kya/Kahan Replace Karna Hai

### Step 1: Firebase Project Banayein
1. Browser me kholein: `https://console.firebase.google.com/` (apne Google account se login karein).
2. **"Create a project"** (ya **"Add project"**) par click karein.
3. Project name daalein: **`AuraRelay`** → **Continue**.
4. **Google Analytics** ko **OFF** kar dein (zarurat nahi) → **Create project** → **Continue**.

---

### Step 2: Android App Register Karein & `google-services.json` Replace Karein
1. Firebase Dashboard me **"Get started by adding Firebase to your app"** ke neeche **Android icon (🤖)** par click karein.
2. **Android package name** box me EXACT ye likhein (ek bhi letter galat na ho):
   ```
   com.aura.relay
   ```
3. App nickname (optional): `AuraRelay` → **Register app** dabayein.
4. **"Download google-services.json"** button par click karein.
   - Baaki Next / Continue steps skip kar sakte hain ("Continue to console").

#### KAHAN REPLACE KARNA HAI? (Most Important)
- Downloads folder se us `google-services.json` file ko copy karein.
- Yahan paste karke **purani dummy file ko REPLACE (overwrite)** karein:
  ```
  C:\Users\DELL\WebDevPractice\chrome\AuraRelay\app\google-services.json
  ```
  *(Dhyan rahe: file ka naam exact `google-services.json` hona chahiye, `google-services (1).json` nahi!)*

> [!IMPORTANT]
> Sirf file replace karne se purana APK update nahi hoga! Replace karne ke baad **`AuraRelay\build-aurarelay-apks.bat`** par double-click karein taaki dono naye APKs aapke real Firebase config ke saath rebuild ho jayein!

---

### Step 3: Email/Password Login Chalu Karein
1. Firebase Console ke left menu me **Build → Authentication** par jayein → **Get started** click karein.
2. **Sign-in method** tab me **Email/Password** par click karein → **Enable** switch ON karein → **Save**.
3. Ab **Users** tab par jayein → **Add user** click karein → apna ek private Email aur Password daalein (yahi login dono phones me dalega!).

---

### Step 4: Firestore Database, Security Rules & 10-Min Auto-Delete (TTL)
1. Left menu me **Build → Firestore Database** par jayein → **Create database**.
2. Location choose karein (jaise `asia-south1 (Mumbai)`) → **Next**.
3. **Start in production mode** choose karein → **Create**.
4. Upar **Rules** tab par click karein → purana text hata kar file [`AuraRelay/firebase/firestore.rules`](firebase/firestore.rules) ka code paste karein → **Publish**:
   ```javascript
   rules_version = '2';
   service cloud.firestore {
     match /databases/{database}/documents {
       match /users/{userId} {
         allow read, write: if request.auth != null && request.auth.uid == userId;
       }
       match /users/{userId}/otps/{otpId} {
         allow create, update, delete: if request.auth != null && request.auth.uid == userId;
         allow read: if request.auth != null
           && request.auth.uid == userId
           && resource.data.expireAt > request.time;
       }
       match /users/{userId}/devices/{deviceId} {
         allow read, write: if request.auth != null && request.auth.uid == userId;
       }
       match /users/{userId}/pings/{pingId} {
         allow read, write: if request.auth != null && request.auth.uid == userId;
       }
     }
   }
   ```
5. **10-Minute Auto-Delete (TTL) Chalu Karein**:
   - Firestore page me **Time-to-live (TTL)** tab par jayein (ya Indexes → TTL Policies) → **Create policy**.
   - **Collection group**: `otps`
   - **Timestamp field**: `expireAt`
   - **Create** par click karein.

---

### Step 5: Real-Time Push Notification (Free Spark Plan — Node.js Script)
Taaki Spare phone par OTP aate hi Main phone par 2 second me notification baj jaye (bina paid Blaze plan ke):

1. Firebase Console me top-left **Project Overview ke bagal me ⚙️ (Gear icon) → Project settings** kholein.
2. **Service accounts** tab par jayein → **Generate new private key** → **Generate key** (ek `.json` file download hogi).
3. Us downloaded JSON file ko rename karke **`service-account.json`** naam dein aur YAHAN rakhein:
   ```
   C:\Users\DELL\WebDevPractice\chrome\AuraRelay\firebase\node-relay\service-account.json
   ```
4. Terminal / PowerShell me chalayein:
   ```powershell
   cd C:\Users\DELL\WebDevPractice\chrome\AuraRelay\firebase\node-relay
   npm install
   npm start
   ```
   *(Agar aapka Firebase project Blaze plan par hai, toh is script ke bajaye `firebase deploy --only functions` se `AuraRelay\firebase\functions\index.js` cloud me deploy kar sakte hain.)*

---

## PART 3: Final Checklist (Quick Recap)
1. Replace file: `AuraRelay\app\google-services.json`
2. Double-click: `AuraRelay\build-aurarelay-apks.bat`
3. Install `AuraRelay-Main-v1.0.0.apk` on Main Phone (`install-aurarelay-main-adb.bat` ya direct APK)
4. Install `AuraRelay-Spare-v1.0.0.apk` on Spare Phone (`install-aurarelay-spare-adb.bat` via USB best hai!)
5. Dono phones par same Email/Password se Sign In karein, aur Spare phone ka QR code Main phone se scan karein!
