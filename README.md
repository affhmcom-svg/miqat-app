# miqat-app

Android app that schedules Telegram messages from the user's own account.

**Phase 1 scope (only this):**
1. Link the Telegram account by QR.
2. Read Saved Messages and find the tagged messages.
3. Schedule one message to Telegram at a chosen time.
4. It is delivered on time by Telegram.
5. Signed APK that installs on the owner's phone.

No refill, no buffer, no settings screen, no multiple targets in phase 1.

## How it is built

- `tdlib` (Telegram's official library, v1.8.72) is compiled for Android arm64-v8a by the
  workflow in `.github/workflows/tdlib.yml`, using Telegram's own `example/android` scripts
  (JSON + Java interface). The build produces `tdlib.zip` (native lib + `JsonClient.java`).
- The app itself is a plain Java Android app with no third-party framework. It is assembled
  and signed by `tools/build_apk.sh` with the Android SDK build-tools (aapt2, d8, apksigner).
- `api_id` / `api_hash` are never stored in this repository. The build reads them from a
  local secret file (injected at build time, deleted after signing) and writes them into a
  generated `BuildConfig`-style class that exists only inside the built APK.

## Layout

```
.github/workflows/tdlib.yml   builds TDLib for Android
app/AndroidManifest.xml       app manifest
app/res/                      minimal resources (theme, icon)
app/src/com/miqat/scheduler/  Java sources
tools/build_apk.sh            local assembly + signing
```
