# JieBuDiao Android

Android-only Kotlin and Jetpack Compose host application.

## Build

```bash
cd android
./gradlew :core:test :app:assembleDebug
```

The Android host keeps its runtime assets under `android/app/src/main/assets`, and installable plugins under `android/plugins`. Plugin bundles are user-installed and are not copied into the APK.