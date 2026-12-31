# GalleryMind AI 1.1.0

Open the folder containing settings.gradle.kts in Android Studio with SDK 37 installed. Let Gradle sync with network access. The archive contains source only. The original Git history, IDE state and local SDK path are excluded.

## Where to start

- Home → Ask Mind AI. Try “Find exam”, “Show emails” or “My deadlines”. This local, rule-based chat searches active scanned items and summarises tasks. It keeps the last 30 exchanges in memory while the screen remains on the navigation stack. Clear removes them. No backend is required.
- Ask Mind AI → Review private scans. Select a category and open a result. Older images need a rescan for new detections. Face detection flags presence only. OCR and patterns can miss details or flag ordinary text. Password detection looks for labelled values.
- Settings → Appearance. Forest, Ocean and Dusk join Light, Dark and System.
- Settings → App lock, cache & alerts. Optional Android screen lock gates access when reopening the app. This is local authentication, without account registration or database encryption. Optional scan notifications use generic text. Recent thumbnail preloading uses Coil memory and can be disabled. Clear thumbnail memory leaves photos and analysis intact.

## Verification

The standalone Java checks passed with JDK 21. Run again with sh checks/run.sh from Git Bash or Linux. The Android build and Kotlin tests still need a connected Android development environment. The build host lacked the Android SDK and could not download Gradle 9.6.0.

From PowerShell in the project folder run

    .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug

Find the debug build at app/build/outputs/apk/debug/app-debug.apk. On a test device, check first launch and returning launch, rotate the gallery, type queries rapidly, try lock cancellation and successful unlock, deny then allow notifications, and tap a scan notification with the app closed. Scan a consented face image with and without text and a synthetic contact screenshot. Verify the privacy filters, then edit OCR text and recheck the flags.
