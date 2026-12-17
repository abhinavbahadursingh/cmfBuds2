# BudDeck

Personal Android controller for CMF Buds 2a (model B185) that replaces Nothing X.
**The spec is [docs/CMF_Buds_2a_app_build_brief.md](docs/CMF_Buds_2a_app_build_brief.md). Read it before changing behaviour.**

React Native 0.89 + TypeScript (strict) for screens; Kotlin for everything that talks to the buds or must work while the app is closed. Android only.

## Status

| Milestone | State |
|---|---|
| M1 Connection and proof | **Built.** Connect, handshake, battery, noise switch, debug log with share, foreground service, auto-reconnect, first-connect backup of gestures/EQ |
| M2 Parity with Nothing X | Contract and fakes ready; real repository methods throw NOT_IMPLEMENTED |
| M3 Fast controls | Tiles, widget and notification declared and stubbed |
| M4 Modes | Contract, fakes, `ModeApplier` diff logic and 4 example modes ready; persistence not built |
| M5 Automatic rules | Contract, fakes and `RuleMatcher` ready; persistence and context runner not built |
| M6 Gesture triggers | Not started (experiment; test first, see brief) |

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
- Test changes on the real buds, then note what you verified in the commit message. Unconfirmed on 2a: custom EQ (`C044`/`F041`), dual connection, paired devices.

Protocol caveats found while building M1:
- `7051` (bass) and `7040` (low lag) are listed as events but are exactly the write replies to `F051`/`F040` (top bit cleared). `Session` treats a frame with the pending sequence number as the reply.
- EQ preset read: request `C050` first, fall back to `C01F`; both are logged. Keep whichever works.
- Reply timeout is 600 ms (reference: 100 ms). Tune it with the debug log timestamps.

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
