# NutriSnap 🥑📸

NutriSnap is an Android macro, hydration, and meal tracking application built with Jetpack Compose, Firebase (Auth, Firestore, Firebase AI Logic), and Gemini 2.5 Flash.

---

## Features

- 🤖 **Gemini 2.5 Flash Meal & Photo Analysis**: Estimate calories, protein, carbs, fats, fiber, sugar, and serving sizes from natural language descriptions or plated food photos.
- 🏷️ **Nutrition Facts Label Scanner**: Snap packaged nutrition labels and scale servings (`0.5x`, `1x`, `1.5x`, `2x`) in one tap.
- 🥗 **Smart Offline Fallback**: Built-in Filipino, Asian, and Western meal estimator (Adobo, Sinigang, Silog plates, Tinola, Pancit, Grilled Fish, everyday staples) so logging works even offline.
- 💧 **Daily Hydration Tracker**: Track water intake (`+250 mL`, `+500 mL`, `-250 mL`) against a customizable daily hydration goal.
- ⭐ **Favorites & Quick Re-Log**: Star meals to save favorites and re-log recent or favorite meals in one tap.
- 📊 **Macro Dashboard & Week/Month Analytics**: Circular calorie ring, Protein/Carbs/Fats bars, Fiber & Sugar totals, and weekly/monthly charts.
- ☁️ **Firebase Cloud Sync + Instant Local Mode**: Real-time Firestore sync with Google Sign-In when `google-services.json` is configured, plus an automatic persistent **Local Mode** so you can install and test immediately on any Android phone without setup.
- 🔒 **PIN Lock Privacy**: Optional 4–6 digit PIN lock with 15-second background auto-lock.
- 📁 **JSON Backup & Restore**: Export, share, and restore full v2/v3 JSON backups.

---

## Download & Test Right Now (GitHub Actions APK)

Every push to `main` automatically runs all unit tests and builds an installable **`NutriSnap-debug.apk`** via GitHub Actions (`.github/workflows/build-apk.yml`):

1. Open the **Actions** tab on GitHub and click the latest **Build NutriSnap Android APK** run.
2. Download the **`NutriSnap-debug-apk`** artifact and unzip it.
3. Transfer `NutriSnap-debug.apk` to your Android phone and install it.
4. You can immediately tap **Start Testing in Local Mode** (and optionally paste a free Gemini API key in **Settings > AI Nutrition Engine** for live AI photo/label scanning).

---

## Connecting Your Firebase Project (Cloud Sync & Google Sign-In)

To enable **Google Sign-In**, **Firestore Cloud Sync**, and **Firebase AI Logic** in your APK builds:

1. Create or open a project in the [Firebase Console](https://console.firebase.google.com/).
2. Add an Android app with package name **`com.janreins.nutrisnap`** (and register your debug/release SHA-1 fingerprint for Google Sign-In).
3. Enable **Authentication > Sign-in method > Google**, **Cloud Firestore**, and **Firebase AI Logic (Gemini Developer API)**.
4. Download `google-services.json` from Firebase Project Settings:
   - **For local builds**: place it at `app/google-services.json` (git-ignored).
   - **For automatic GitHub Actions APK builds**: go to your GitHub repo **Settings > Secrets and variables > Actions**, create a secret named **`GOOGLE_SERVICES_JSON`** containing the contents of `google-services.json`, and re-run the **Build NutriSnap Android APK** workflow!
5. Deploy Firestore security rules from `firestore.rules`:
   ```bash
   npx firebase-tools deploy --only firestore:rules
   ```

> **Note:** `app/src/main/res/values/firebase_applet_config.xml` defaults `firestore_database_id` to `(default)`. If you use a custom named Firestore database or reCAPTCHA App Check key, update that file accordingly.

---

## Local Build & Test Commands

- **Run Unit Tests**:
  ```bash
  ./gradlew testDebugUnitTest
  ```
- **Build Debug APK**:
  ```bash
  ./gradlew assembleDebug
  ```
- **Build Minified Release APK**:
  ```bash
  ./gradlew assembleRelease
  ```
