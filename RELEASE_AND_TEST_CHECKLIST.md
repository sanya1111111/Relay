# Relay — Release Build Notes & Field Test Checklist

## Architecture Note
Relay is implemented natively in **Kotlin + Jetpack Compose** (avoiding cross-platform bridge overhead and connecting directly to Android `WifiP2pManager`, `AndroidKeyStore`, `BiometricPrompt`, `MediaRecorder`, and Storage Access Framework).

- **Wi-Fi Direct Topology:** Stock Android Wi-Fi Direct is star-based (Group Owner / Group Client) and always prompts for OS pairing confirmation. It cannot turn an app-less third phone into an invisible bridge.
- **Multi-Hop Relay:** Intermediate forwarding (`A → B → C`) only operates when device `B` also runs Relay with user-approved permissions and **App-to-App Relay Forwarding** enabled. Relay nodes forward `AES-256-GCM` ciphertext envelopes untouched while seeing basic routing metadata (packet ID, recipient ID, hop TTL, timing).
- **Calls:** Live video calls are restricted to direct 1-hop links. Multi-hop relay carries text, jumbo emojis (1–5 emojis large, >5 normal), voice notes, and small files.

## Release APK / AAB Build Notes
- **Debug APK CI:** `.github/workflows/build-apk.yml` automatically builds `app-debug.apk` on pushes to `main` or manual dispatch using Java 17+, Gradle `9.3.1`, and AGP `9.1.1`.
- **Release Signing:** Provide `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` environment variables before running:
  ```bash
  gradle :app:assembleRelease
  gradle :app:bundleRelease
  ```
- **Permissions:** Uses `NEARBY_WIFI_DEVICES` (`neverForLocation`) on Android 13+, `ACCESS_FINE_LOCATION` for legacy Android ≤ 12, `RECORD_AUDIO` for voice notes/calls, `CAMERA` for direct video calls, `USE_BIOMETRIC` for per-chat lock, and zero broad storage permissions (Photo Picker + SAF).

## Battery & Thermal Test Checklist
- [ ] **Environment Gate:** Disable Wi-Fi, Location, and permissions one at a time and confirm **Find** and **Connect** stay disabled until all required checks pass.
- [ ] **No-Nag Behavior:** Once enabled/granted, verify the app does not re-prompt on app relaunch or resume.
- [ ] **2-Device Wi-Fi Direct Pairing:** Test peer discovery, OS pairing prompt, reconnect after Wi-Fi toggle, and disconnect cleanup.
- [ ] **Idle Drain (2 Hours):** Measure battery percentage delta with Relay Forwarding enabled vs paused across 2 hours screen-off.
- [ ] **Thermal Load (15 Min):** Send continuous messages, photos, and voice notes for 15 minutes; confirm smooth 60/120fps scrolling and acceptable skin temperature.
- [ ] **Jumbo Emoji Rule:** Verify 1–5 emojis (including ZWJ sequences) render jumbo/frameless, and 6+ emojis or mixed text render normal.
- [ ] **Per-Chat Themes & Locks:** Set distinct themes and PIN/biometric locks on two threads; confirm leaving a locked chat re-locks it automatically.
- [ ] **JSON Backup & Restore:** Export backup via SAF, verify valid JSON without raw PIN hashes, restore, and confirm chats, messages, and themes return cleanly.
