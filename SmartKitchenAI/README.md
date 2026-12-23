# Smart Kitchen AI

Android app (Kotlin, Jetpack Compose, Material 3, MVVM) plus a small Node backend that holds the API keys.

```
android/    the app (open this folder in Android Studio)
backend/    recipe AI, photo recognition, food pictures, nutrition
firebase/   security rules
.github/    builds the APK on GitHub
```

## Status: what has and has not been tested

| Part | Status |
|---|---|
| Backend (diet filter, nutrition maths, auth, rate limit, endpoints) | 10 automated tests pass, with AI and USDA responses simulated |
| App core logic (matching, shortfalls, shopping list, text parsing) | 5 unit tests pass |
| Android screens, Firebase, storage | **Not compiled yet.** Syntax checked only. The first build may show errors |
| Live Gemini, USDA and Firebase calls | **Not tested.** They need your keys |
| On a phone | **Not tested** |

## 1. Get the keys

| Key | Where | Cost |
|---|---|---|
| `GEMINI_API_KEY` | https://aistudio.google.com/apikey | Text and photo recognition have a free tier. **Food pictures need billing enabled** (a few US cents each, check current pricing) |
| `USDA_API_KEY` | https://fdc.nal.usda.gov/api-key-signup | Free |
| `APP_TOKEN` | Make up a long random string | - |

Without billing, everything works except the pictures. Turn off automatic photos in **Profile > Appearance**.

## 2. Run the backend (Node 20+)

```bash
cd backend
cp .env.example .env        # fill in the keys
npm test
node --env-file=.env src/server.js
```

To use it away from home, deploy `backend/` (it has a Dockerfile) to any HTTPS host such as Google Cloud Run or Render.
Set the same variables there, and `TRUST_PROXY=1`. Never commit `.env`.

`APP_TOKEN` is suitable for you and testers. It is not a secret once shared inside an app. Before a public release,
remove it and rely on Firebase sign-in (`FIREBASE_PROJECT_ID`), and add Firebase App Check and a persistent quota.
The built-in rate limit resets when the server restarts.

## 3. Build the APK

**Option A: GitHub, nothing to install**
1. Create a **private** GitHub repository and upload the contents of this folder, including `.github`.
2. Open **Actions > Build APK > Run workflow**.
3. Download `SmartKitchenAI-debug-apk`, copy the APK to your phone and install it.

Optional repository variables (Settings > Secrets and variables > Actions > Variables):
`DEFAULT_SERVER_URL`, `FIREBASE_API_KEY`, `FIREBASE_APP_ID`, `FIREBASE_PROJECT_ID`, `FIREBASE_BUCKET`.

**Option B: Android Studio**
1. Open the `android/` folder and let Gradle sync.
2. **Run** on a phone (Android 9+), or **Build > Build APK(s)**.
3. Command line: `./gradlew testDebugUnitTest assembleDebug`. The APK is in `app/build/outputs/apk/debug/`.

## 4. Connect the app

In **Profile > Server** enter the server address and the app token. Debug builds accept `http://192.168.x.x:8080`
for a computer on the same Wi-Fi. Release builds require HTTPS.

## 5. Firebase (accounts and sync, optional)

1. Create a project at https://console.firebase.google.com and add an Android app with package `com.smartkitchen.ai`.
2. Enable **Authentication > Email/Password**, **Firestore**, and **Storage** (Storage may require the paid plan).
3. Publish `firebase/firestore.rules` and `firebase/storage.rules`.
4. Copy the values from Project settings into `android/gradle.properties` (or the GitHub variables). No `google-services.json` is needed.
5. Set `FIREBASE_PROJECT_ID` on the backend.

Sync runs at sign-in and after each change. It is designed for one phone at a time, not live editing on two.

## Release build

Create a signing key with **Build > Generate Signed App Bundle / APK** and keep it safe.
For Google Play you will also need to raise `targetSdk` to the level Play currently requires, and add a privacy policy.

## How nutrition is calculated

The AI lists ingredients and raw weights. The backend looks each one up in USDA FoodData Central and does the arithmetic.
Unmatched ingredients are listed on screen rather than guessed. Results are estimates: cooking losses, absorbed oil,
brands and imperfect food matches all change the real values.

## Known limits

- English interface, voice input and read-aloud.
- A cooking timer still rings if the app is closed, but its on-screen countdown is not restored.
- "I ate this" does not deduct stock from the kitchen.
- Diet and allergy filtering is based on ingredient names. It cannot detect hidden allergens in packaged foods.
