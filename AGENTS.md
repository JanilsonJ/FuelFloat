# Repository Guidelines

## Project Structure & Module Organization

FuelFloat is a native Android app written in Kotlin. App code lives in `app/src/main/java/com/fuelfloat/app/`: `MainActivity.kt` handles setup and target app selection; `FuelCalculatorAccessibilityService.kt` contains overlay behavior, screen parsing, and fuel comparison. Android resources are under `app/src/main/res/` (`layout/`, `drawable/`, `values/`, and `xml/`). The manifest is `app/src/main/AndroidManifest.xml`. Gradle configuration is in the root and `app/` Kotlin DSL files. There are currently no test sources.

## Build, Test, and Development Commands

- `.\gradlew.bat assembleDebug` — builds the debug APK at `app/build/outputs/apk/debug/app-debug.apk`.
- `.\gradlew.bat testDebugUnitTest` — runs local JVM unit tests when test sources are present.
- `adb install -r app/build/outputs/apk/debug/app-debug.apk` — installs or updates the app on a connected device.
- `adb logcat -s FUEL_PARSER` — shows accessibility and parser diagnostics while testing.

Use JDK 17 and an installed Android SDK. Keep machine-specific SDK paths in ignored `local.properties`; do not commit it.

## Coding Style & Naming Conventions

Use Kotlin and Android XML views; keep UI in XML layouts and service/platform integration in Kotlin. Follow the existing four-space Kotlin indentation and standard Kotlin naming: `UpperCamelCase` for classes, `lowerCamelCase` for functions and properties, and uppercase constants. Name layouts and resource IDs in `snake_case` and `lowerCamelCase`, respectively. Keep fuel calculation rules in `FuelCalculator` and screen extraction in `ScreenParser` rather than embedding them in view callbacks.

## Testing Guidelines

No test framework or test files are currently configured. For changes to parsing or recommendation logic, add focused JVM tests under `app/src/test/java/com/fuelfloat/app/` and run `testDebugUnitTest`. For overlay, accessibility, or layout changes, build with `assembleDebug` and verify on an Android device with the required permissions enabled.

## Commit & Pull Request Guidelines

The existing history uses a conventional type prefix, such as `feat: inicia primeira versao do FuelFloat`. Continue with concise messages like `fix: corrige leitura de preços decimais` or `feat: permite selecionar apps monitorados`. Pull requests should explain the behavior change, note device or permission requirements, list build/test commands run, and include screenshots for visible UI changes.

## Security & Configuration Tips

Accessibility can read on-screen content. Keep screen text and package names out of external services; use the `FUEL_PARSER` log only for local debugging. Do not commit signing keys, local SDK configuration, generated APKs, or build output.
