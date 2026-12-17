# BudDeck

Personal Android controller for CMF Buds 2a (model B185) that replaces Nothing X.
**The spec is [docs/CMF_Buds_2a_app_build_brief.md](docs/CMF_Buds_2a_app_build_brief.md). Read it before changing behaviour.**

React Native 0.89 + TypeScript (strict) for screens; Kotlin for everything that talks to the buds or must work while the app is closed. Android only.

## Status

| Milestone | State |
|---|---|
| M1 Connection and proof | **Built, verified on real buds.** Connect, handshake, battery, noise switch, debug log with share, foreground service, auto-reconnect with backoff (2.5 s doubling to 1 min), first-connect backup of gestures/EQ |
| M2 Parity with Nothing X | **Built.** EQ presets (all 7 verified on buds), bass (read layout verified, level write verified), low lag, custom EQ (F041 write unconfirmed), gestures with experimental restore, copy, reset, restore EQ, find my buds, firmware, dual connection (C027 read assumed to mirror the write; strict). **Paired devices: not built**, the C028 reply is logged raw on connect until its layout is known. Screens: Sound, Gestures, Home toggles, Device |
| M3 Fast controls | **Built** (system controls session): tiles, widget, notification buttons. Mode tile works now that modes persist. Not yet checked on the phone |
| M4 Modes | **Built.** `modes/PersistentStores.kt` (JSON files via AtomicFile, seeded with the 4 examples), Modes screen with editor, mode chips on Home |
| M5 Automatic rules | **Built.** Persistent rules + user pause; `modes/RulesRunner.kt` runs in the service (every 10 s, and on connect/battery change); `AndroidRuleContext` reads the foreground app via Usage access. Rule editor on the Modes screen. Not yet checked on the phone |
| M6 Gesture triggers | **Probe only (debug builds):** `src/debug/.../m6/VoiceCommandProbeActivity` logs VOICE_COMMAND / VOICE_SEARCH_HANDS_FREE. Needs the user to try the voice-assistant gesture with the screen on, off and locked before anything is built. See docs/TESTING.md |

Debug builds bundle the JS (`debuggableVariants = []`), so the phone app works without Metro; with Metro running it loads the live bundle.

## Commands

Environment (no system JDK on this Mac; use Android Studio's):

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
```

| Task | Command |
|---|---|
| Typecheck (must be 0 errors) | `npm run typecheck` |
| Lint | `npm run lint` |
| JS tests | `npm test` |
| Kotlin unit tests (protocol vectors etc.) | `npm run test:kotlin` |
| Everything above | `npm run check` |
| Metro dev server | `npm start` |
| Build + install debug on the phone | `npm run android` (or `npm run install:android` with Metro running) |
| Debug APK only | `npm run build:android` → `android/app/build/outputs/apk/debug/app-debug.apk` |

Notes:
- Gradle runs need network the first time. If the wrapper download times out, fetch the zip with curl into `~/.gradle/wrapper/dists/gradle-<ver>-bin/<hash>/`.
- `reactNativeArchitectures=arm64-v8a` in `android/gradle.properties` for fast builds. Add `x86_64` to run on an Intel emulator.
- Codegen runs as part of the Gradle build. After editing `src/native/NativeBudDeck.ts`, rebuild so `NativeBudDeckSpec` regenerates; Kotlin compile errors in `BudDeckModule` then show what is missing.
- On the emulator (no Bluetooth) the app starts on **fake buds**. On a phone: Device tab → "Switch to fake buds" to try any milestone against the complete in-memory fakes.

## Architecture

```
Screens (TS) ─► src/native (typed TurboModule) ─► bridge/BudDeckModule.kt ─► core/BudDeckController
                                                                           │
          tiles / widget / notification / rules runner (Kotlin) ───────────┤
                                                                           ▼
                                   Backend { BudsRepository, CustomEqStore, ModeStore, RulesEngine }
                                     real:  buds/BudsProtocolRepository (+ Session, RFCOMM), modes/Persistent*
                                     fake:  fake/FakeBudsRepository, fake/InMemory*
```

- **Kotlin holds the only copy of buds state and saved data.** TypeScript mirrors it via `useBudState()`, `useModes()`, `useCustomEqs()`, `useRules()` and never builds frames or keeps a saved copy.
- **Every caller goes through `BudDeckController`** (bridge, tiles, widget, notification, rules runner). It clears the active mode and pauses rules on manual changes, and swaps real/fake backends.
- **Setters resolve with the value read back from the buds**, or reject with a `BudDeckErrorCode`. Unbuilt methods reject `NOT_IMPLEMENTED`.
- `core/` and `protocol/` are **pure Kotlin: no `android.*` imports** (unit tested on the JVM). `buds/BudsProtocolRepository` is pure too; only `buds/BluetoothLink.kt` touches Android Bluetooth.
- `protocol/Session` sends one request at a time, matches replies by sequence number, keeps a receive buffer for split/joined frames, and **refuses any command not in `Commands.ALLOWED`**.
- `protocol/FakeBudsDevice` simulates the buds at byte level (tests). `fake/FakeBudsRepository` simulates every feature at repository level (emulator UI).

## Rules

From the brief (non-negotiable):
- No firmware update feature. **No writes to commands not listed in the brief.** Don't extend `Commands.ALLOWED` with a new write.
- **Read the current value before writing**, and after every write read it back and show the real state.
- The original gesture table and EQ are saved on first connect (`OriginalBackupStore`); Reset restores them. Never overwrite that backup.
- Every frame is sent with a CRC.
- Find my buds is loud: show "Take the buds out of your ears first" before ringing.
- Experimental gesture combos: write, read back, restore the old value if the read-back differs. No single-tap slot.
- No analytics, no account, **no INTERNET permission in release** (debug manifest adds it for Metro).
- Don't use Nothing or CMF logos or names in the app's branding.
- BudsLink is GPL-3.0: read it for reference, don't copy its code. something-x is MIT.

Contract rules (four sessions build in parallel):
- **Shared files change additively only**: never rename or remove a type, field, method, error code or enum value. Add, don't break.
- A contract change touches all of these **in one commit**: `src/native/NativeBudDeck.ts`, `core/Model.kt` (or `Contracts.kt`), `bridge/Mappers.kt`, `bridge/BudDeckModule.kt`, `core/BudDeckController.kt`, both fakes, and `src/native/errors.ts` ↔ `core/BudDeckError.kt` for error codes.
- Keep `BudDeckModule` methods one-line delegations; logic goes in the controller, repository or stores.
- Throw only `BudDeckException` from Kotlin implementations. Use `notImplemented("M2", "...")` for unbuilt work.
- Before committing: `npm run check` passes (typecheck, lint, Jest, Kotlin tests).
- Test changes on the real buds, then note what you verified in the commit message. Unconfirmed on 2a: custom EQ write (`F041`), dual connection, paired devices.

Verified on real CMF Buds 2a (moto g34, Android 15, buds fw 1.0.1.60, 2026-12-17). These override the brief:
- **Replies carry a CRC over the payload only** (requests use the whole frame, as in the brief's vectors). An empty payload ends `ff ff`. `FrameParser` accepts either.
- Every handshake command gets a reply: `C001` → "1.0.1\n", `F001` → empty, `C01C` → `85 b1` (B185).
- **Noise read is 6 bytes `02 | 01 00 | 01 <mode> 00`: the mode is byte 4**, not byte 1. **ANC is `01`, not the brief's `04`**: the buds' own tap-and-hold gesture reports `01` (event `E003` payload `01 <mode> 00`), and writing `04` sounded like Off to the user (probably adaptive/low). Off `05` and transparency `07` are as in the brief. Reads of `01`-`04` all show as ANC.
- **ANC strength** (not in the brief) uses the same `F00F [01, code, 00]`: `01` strong, `02` medium, `03` light, `04` adaptive. All four are accepted and read back, **but on CMF Buds 2a only `01` has an audible effect** (user-tested); `02`-`04` sound like no ANC. So `setAncLevel` rejects anything but `strong` with UNSUPPORTED, `setNoiseMode('anc')` always writes `01`, and the UI shows no strength picker. `BudState.ancLevel` still reports what the buds say (e.g. `adaptive` if another app left `04`).
- Battery `C007` decodes as the brief says (matched Android's own readout).
- EQ preset read: **`C050` works** (1-byte payload, e.g. `03` = Pop). `C01F` not needed.
- **Custom EQ `C044` returns 44 bytes, not the 53-byte template**: count `03`, preamp float32, then 3 × (id, gain f32, freq f32, Q f32) with freq and Q zero. Build writes from the bytes the buds return.
- Gesture read matches the brief's layout. Firmware `C042` = ASCII "1.0.1.60".
- Round trips are usually 40-90 ms but one write took 680 ms; the timeout is 1500 ms.
- Debug log is mirrored to logcat: `adb logcat -s BudDeck`.

Protocol caveats found while building M1:
- `7051` (bass) and `7040` (low lag) are listed as events but are exactly the write replies to `F051`/`F040` (top bit cleared). `Session` treats a frame with the pending sequence number as the reply.
- EQ preset read: request `C050` first, fall back to `C01F`; both are logged. Keep whichever works.

## Folder ownership

Each session edits only its own folders. Files marked **shared** follow the contract rules above; announce the change in the commit message.

| Owner | Owns | Milestones |
|---|---|---|
| **Buds features** | `android/.../buds/`, `android/.../protocol/`, `android/.../service/BudDeckService.kt`, tests in `android/app/src/test/.../buds/` and `.../protocol/` | M2 real repository methods (EQ presets, custom EQ, bass, low lag, gestures incl. experimental, reset/restore from backup, dual connection, paired devices, find my buds), reconnect |
| **Screens** | `src/screens/` (except `src/screens/modes/`), `src/ui/`, `src/navigation/`, `src/App.tsx`, `__tests__/` for UI | Home, Gestures, Sound, Device, Debug screens; M2 UI |
| **System controls** | `android/.../system/` (tiles, widget, notification, `AndroidPlatform`), `android/app/src/main/res/` for widget/tile resources | M3 tiles, widget, notification buttons; M6 later |
| **Modes and rules** | `android/.../modes/`, `core/ModeApplier.kt`, `core/RuleMatcher.kt`, `src/screens/modes/`, tests in `android/app/src/test/.../core/` | Persistent custom EQ, mode and rule stores (DataStore or Room); rules runner (foreground app via usage stats, time, connection, battery → `controller.onRuleContext`); Modes and rules screen |
| **Shared** (contract) | `src/native/`, `core/Model.kt`, `core/Contracts.kt`, `core/BudDeckError.kt`, `core/BudDeckController.kt`, `core/DefaultModes.kt`, `core/DebugLog.kt`, `bridge/`, `service/BudDeckGraph.kt`, `fake/`, `AndroidManifest.xml`, `package.json`, Gradle files, this file | Additive changes only |

`android/...` = `android/app/src/main/java/dev/buddeck`.

When you build a real implementation, keep the fake's behaviour as the reference and make the fake match any contract decision you make (e.g. what happens when the buds reject a write).
