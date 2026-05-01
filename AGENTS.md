# Repository Guidelines

## Project Structure & Module Organization

This repository is centered on the Android Gradle project in `NetGuard-master/`. The only Gradle module currently included is `:app` (`NetGuard-master/settings.gradle`). Java sources live in `NetGuard-master/app/src/main/java/eu/faircode/netguard/`, native VPN/TCP/IP handling is in `NetGuard-master/app/src/main/jni/netguard/`, and Android resources are in `NetGuard-master/app/src/main/res/`. Store listing assets are under `NetGuard-master/fastlane/`, screenshots under `NetGuard-master/screenshots/`, and helper scripts under `NetGuard-master/tools/`. Root-level Markdown files document the Bluetooth watch/phone proxy direction; verify implementation status against the code before relying on those designs.

## Current Development Constraint

Treat `NetGuard-master/` as read-only upstream code for the current stage. Do not edit files under that directory. New proxy modules may reuse NetGuard JNI by referencing source/header files from their own CMake files, or adapt/copy code outside `NetGuard-master/` when necessary. Preserve upstream copyright and license headers when copying source.

Keep `proxy-core` transport-neutral. It may define frame formats, codecs, session IDs, and a generic `FrameTransport` contract, but it must not depend on Android RFCOMM classes or iOS CoreBluetooth types. Android uses RFCOMM for the MVP; future iPhone support is planned through BLE LE CoC in a separate `ios/phone-ios-sdk/` path.

Keep the protocol portable enough for a future RTOS watch port. NuttX/FreeRTOS support would replace the Android `VpnService/TUN + NetGuard JNI` watch traffic source with a virtual netif, socket hook, or app-level SDK under `rtos/watch-rtos-port/`; `proxy-core` should remain implementable in C/C++ without Android-only assumptions.

## Local Android Environment

When generating new Android modules, match the installed environment to avoid tool downloads. Current baseline: Android SDK at `C:\Users\Administrator\AppData\Local\Android\Sdk`, Android Studio JBR `21.0.10`, Gradle wrapper `8.9`, Android Gradle Plugin `8.1.1`, `compileSdk 35`, `targetSdk 35`, `minSdk 22`, NDK `25.2.9519653`, and CMake `3.22.1`. Do not specify uninstalled SDK, NDK, CMake, Gradle, or AGP versions.

## Build, Test, and Development Commands

For the new proxy scaffold, run Gradle from the repository root using the cached NetGuard wrapper: `.\NetGuard-master\gradlew.bat -p . assembleDebug`. This builds `proxy-core`, `phone-sdk`, `watch-service`, and `sample-host` without adding a root wrapper.

For the upstream NetGuard project, run Gradle commands from `NetGuard-master/`.

- `.\gradlew.bat assembleDebug` builds a debug APK.
- `.\gradlew.bat lintDebug` runs Android lint for the debug variant.
- `.\gradlew.bat testDebugUnitTest` runs JVM unit tests if test sources are added.
- `.\gradlew.bat connectedDebugAndroidTest` runs instrumentation tests on a connected device or emulator if `androidTest` sources are added.
- `.\gradlew.bat clean` removes generated Gradle build output.

`app/build.gradle` loads `keystore.properties` unconditionally. Keep this ignored file local and provide `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` values before building.

## Coding Style & Naming Conventions

Use the existing Java 8 Android style: 4-space indentation, braces on the same line, `PascalCase` classes, `camelCase` fields and methods, and `UPPER_SNAKE_CASE` constants. Keep Java package paths under `eu.faircode.netguard`. Native code uses C files in `app/src/main/jni/netguard/`; keep functions small, error paths explicit, and logging through the existing helpers. Put user-visible text in `res/values/strings.xml`, not inline in Java.

## Testing Guidelines

No test source sets are present in this checkout. Add JVM tests under `app/src/test/java/` and Android instrumentation tests under `app/src/androidTest/java/`. Name tests after the behavior under test, for example `RuleTest` or `ServiceSinkholeInstrumentedTest`. For VPN, JNI, Bluetooth, or socket changes, include at least one device/emulator verification note in the PR.

## Commit & Pull Request Guidelines

Local history currently shows only `first commit`, so use short imperative commit subjects such as `Add Bluetooth frame transport` or `Fix JNI socket cleanup`. Keep each commit focused. Pull requests should include a concise summary, affected areas (`Java`, `JNI`, `res`, docs), test commands run, linked issues, and screenshots or screen recordings for visible UI changes.

## Security & Configuration Tips

Do not commit `keystore.properties`, signing keys, `local.properties`, generated APKs, or captured traffic. Treat VPN logs, packet captures, and Bluetooth peer identifiers as sensitive data.
