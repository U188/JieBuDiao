# JieBuDiao Android

Android-only Kotlin and Jetpack Compose host application.

## Requirements

- Android Studio with JDK 21
- Android SDK with API 35
- Minimum Android version: 5.0 (API 21)

## Build

```bash
cd android
./gradlew :core:test
./gradlew :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`.
The build includes the Android TVBox runtime, embedded Python runtime, and
Android host assets. User-installed plugins are not bundled into the APK.

## Optional Python-free build

```bash
./gradlew :app:assembleDebug -Pidj.python=false
```

## Testing

```bash
./gradlew :core:test
./gradlew :app:compileDebugKotlin
```

The repository contains only the Android host and its Android-required shared
runtime sources. Apple, desktop, and other host packaging projects are not part
of this repository.
