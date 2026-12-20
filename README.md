# Pixel Button Remapper

A lightweight Android app designed for Google Pixel devices that turns the phone's **3 hardware buttons** (`Volume Up`, `Volume Down`, `Power`) into **30 customizable shortcuts**:

- **6 Button Combinations (`3C1 + 3C2`)**:
  - `Volume Up`
  - `Volume Down`
  - `Power`
  - `Volume Up + Volume Down` *(pre-configured out of the box to launch **Google Pay** on Tap!)*
  - `Power + Volume Up`
  - `Power + Volume Down`
- **5 Operations per Combination**:
  - `Tap`
  - `Double Tap`
  - `Triple Tap`
  - `Hold`
  - `Tap + Hold` *(quick tap followed immediately by press & hold)*

## How Volume HUD Suppression Works

`ButtonRemapperAccessibilityService` registers `flagRequestFilterKeyEvents` so hardware key events reach `ButtonGestureEngine` **before** Android's volume controller processes them:

- Whenever a button participates in an enabled shortcut or 2-button chord (such as `Volume Up + Volume Down`), `onKeyEvent()` consumes the `KeyEvent` (`return true`), so **the system volume overlay never pops up** when triggering your shortcut.
- If you press a single volume button normally and it does not match any mapped shortcut, the engine cleanly replays the native volume step (and continuous hold repeat) via `AudioManager.adjustSuggestedStreamVolume()`.

## Google Pixel Power Button Notes

Stock (unrooted) Android intercepts raw `KEYCODE_POWER` inside `PhoneWindowManager` before Accessibility Services receive it. To make Power shortcuts practical on a stock Google Pixel without root, this app provides three layers:

1. **Power • Hold via Pixel Digital Assistant Hook**: `AssistTriggerActivity` handles `android.intent.action.ASSIST`. Set **Settings → Apps → Default apps → Digital assistant app → Pixel Button Remapper** and enable **Settings → System → Gestures → Press & hold power button → Digital Assistant**.
2. **Power • Double Tap / Triple Tap via Screen-Toggle Detector** *(optional toggle in Timing Settings)*: detects rapid `ACTION_SCREEN_OFF` / `ACTION_SCREEN_ON` transitions.
3. **Full raw `KEYCODE_POWER` interception** inside `ButtonGestureEngine` (works automatically on rooted/custom-ROM devices and can be exercised immediately in the built-in **Live 6×5 Gesture Simulator**).

## Building & Testing

```bash
# Run deterministic JVM unit tests covering all 30 triggers
JAVA_HOME=/Users/sacin/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew testDebugUnitTest

# Build Debug & Release APKs
JAVA_HOME=/Users/sacin/Library/Java/JavaVirtualMachines/jbr-21.0.11/Contents/Home ./gradlew assembleDebug assembleRelease

# Install Release APK on connected Google Pixel via ADB
~/Library/Android/sdk/platform-tools/adb install -r app/build/outputs/apk/release/app-release.apk
```

## GitHub Actions Release Builds

This repository includes [`.github/workflows/build-release.yml`](.github/workflows/build-release.yml) to test and build signed release APKs directly on GitHub:

- **Every push to `main`** uploads a signed `app-release.apk` under **Actions → Build Release APK → Artifacts**.
- **Every `v*` tag push** (e.g. `v1.0.0`) or manual **Run workflow** with a release tag publishes the signed APK directly on the **GitHub Releases** page so you can download it straight onto your Pixel.
- *(Optional for consistent update signing)* Add repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` under **Settings → Secrets and variables → Actions**; otherwise the workflow generates a signing key automatically for each build.

After installing on your Pixel:
1. Open **Pixel Button Remapper**.
2. Tap **Enable Accessibility Service** → toggle **Pixel Button Remapper** ON. *(On Android 13–16 sideloaded APKs, if the toggle says "Restricted setting", open **App Info → ⋮ (top right) → Allow restricted settings** once, then enable the Accessibility Service.)*
3. Press **Volume Up + Volume Down** together — **Google Pay** launches immediately with no volume slider!
