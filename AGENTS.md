# PloCare AI Guide

## Context

This is a code-navigation and safety guide, not project history. Product context, planning, data-model detail, and decisions live in the vault-relative `Dev/Project/Personal/plocare` wiki; resolve it through `_meta/routing-tables.md` or `obsidian-wiki-sync`.

## Code Map

| Module | Responsibility | Orient first | Local guide |
| --- | --- | --- | --- |
| `shared/` | Shared Compose UI, domain logic, filter calculation, IoT/Bluetooth integration, server client, and platform abstractions | `shared/src/commonMain/kotlin/`; sensor BLE client in `com/senplo/plocare/sensor/`, server client in `com/senplo/plocare/network/` | None |
| `androidApp/` | Android application shell | `androidApp/src/main/` | None |
| `iosApp/` | iOS SwiftUI host application | `iosApp/iosApp/` | None |
| `webApp/` | WebAssembly UI-demo shell and browser resources | `webApp/src/wasmJsMain/` | None |

## Change Gates

- Keep business logic, filter calculation algorithms, and shared UI in `shared/`; platform applications remain thin hosts.
- The `shared` JVM target exists only to run `:shared:jvmTest`; do not add a desktop application host.
- Maintain platform-specific features (BLE transport, Kakao Map, camera code scanning) behind `expect`/`actual` abstractions or dedicated interfaces; platforms without a native implementation render the caller's fallback instead of failing.
- Sensor BLE: Kable stays in the `bleMain` source set (Android + iOS); Security 1, protobuf, and the `senplo-*` frames stay in common `sensor/` code and must match the wiki `technical/ble-sensor-contract`. Keep `neverForLocation` on `BLUETOOTH_SCAN` in the Android manifest (Android 12+ otherwise returns no scan results). Never log or commit the label PoP or Wi-Fi passwords.
- Keep the Kakao native app key and other credentials out of tracked files; the Android build reads `kakao.nativeAppKey` and the server address `plocare.apiBaseUrl` from the untracked root `local.properties`. An empty address must keep the app on sample data, as in the web demo.
- Server calls go through `PloCareApi` and follow `openapi.json` of `plocare-backend`; change the contract there first. Never log the session token or the user's contact data. Change `TermsDocument.version` when a consent text changes, because users then agree again.
- Preserve separation between customer visibility flows and manager/technician service flows.
- Keep consumer and partner palettes in `shared/src/commonMain/kotlin/com/senplo/plocare/ui/theme/` and switch them through `AppAudience`; screens read `PloCareColor` tokens.

## Verify

Run the narrowest relevant command:

```powershell
.\gradlew.bat :shared:jvmTest
.\gradlew.bat :webApp:wasmJsBrowserDistribution
.\gradlew.bat assembleDebug
.\gradlew.bat check -x wasmJsBrowserTest
.\gradlew.bat :shared:connectedAndroidDeviceTest   # sensor BLE on a phone with a powered board; runner arguments in SensorBleDeviceTest
```

Use `./gradlew` with the same tasks on Linux, WSL, or macOS. Do not run the web browser tests (`wasmJsBrowserTest`) unless the user asks (user 2026-12-31).
