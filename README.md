<div align="center">

```
██████╗ ██╗   ██╗███████╗██████╗ ████████╗██╗  ██╗███████╗
██╔══██╗██║   ██║██╔════╝██╔══██╗╚══██╔══╝██║ ██╔╝██╔════╝
██████╔╝██║   ██║█████╗  ██║  ██║   ██║   █████╔╝ █████╗
██╔══██╗██║   ██║██╔══╝  ██║  ██║   ██║   ██╔═██╗ ██╔══╝
██████╔╝╚██████╔╝███████╗██████╔╝   ██║   ██║  ██╗███████╗
╚═════╝  ╚═════╝ ╚══════╝╚═════╝    ╚═╝   ╚═╝  ╚═╝╚══════╝
```

### *Your ears. Your rules.* 🎧

**A personal Android controller for CMF Buds 2a (B185) — everything Nothing X does, and then some.**

![Android](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)
![React Native](https://img.shields.io/badge/React%20Native-0.89-61DAFB?logo=react&logoColor=white)
![TypeScript](https://img.shields.io/badge/TypeScript-strict-3178C6?logo=typescript&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-A097B7?logo=kotlin&logoColor=white)
![Transport](https://img.shields.io/badge/transport-RFCOMM-orange)
![Privacy](https://img.shields.io/badge/privacy-no%20analytics%20%2F%20no%20account-2E7D32)

</div>

---

## ✨ What it is

BudDeck replaces Nothing X for daily control of the **CMF Buds 2a**. It speaks the buds' protocol directly over Bluetooth Classic RFCOMM, keeps one authoritative copy of the device state in Kotlin, and exposes it to a clean React Native UI through a typed TurboModule.

On top of feature parity it adds what the official app can't:

- ⚡ **One-tap switching** — Quick Settings tiles, a home-screen widget, and notification buttons
- 🎛️ **Saved modes** — named snapshots of noise, EQ, bass, low lag, and all gestures. Four editable examples ship by default: *Commute, Office, Gaming, Calls*
- 🤖 **Automatic rules** — "when X, apply mode Y": foreground app, time of day, connection, or battery level
- 👆 **Gesture triggers** — experimental voice-command probing for gestures that fire phone actions
- 🔍 **Full debug log** — every frame in hex, with a share button, mirrored to `logcat`

> **No analytics. No account. No internet permission in release builds.** Your buds, your phone, your data.

---

## 🧭 Screens

| | Screen | Highlights |
|---|---|---|
| ◉ | **Home** | Left / right / case battery, large three-way noise switch, mode chips, bass & low-lag toggles |
| ✦ | **Gestures** | Left/right tabs, four rows each, action picker, copy-to-other-ear, reset to default |
| ♫ | **Sound** | 7 EQ presets, 3-band custom EQ (−6…+6 dB), bass level 1–5, unlimited named EQs on the phone |
| ◧ | **Modes & rules** | Editable mode snapshots and rule editor |
| ⚙ | **Device** | Find my buds, dual connection, firmware, debug log |

Disconnected state is a single **Connect** button. If the RFCOMM socket fails while Bluetooth says the buds are connected, the app tells you Nothing X may be holding the connection and links to its app-info page so you can force-stop it.

---

## 🏗️ Architecture

```mermaid
flowchart TB
    UI["Screens (TS)"] -->|typed TurboModule| Bridge["bridge/BudDeckModule.kt"]
    Sys["Tiles · Widget · Notification · Rules runner"] --> Controller
    Bridge --> Controller["core/BudDeckController"]
    Controller --> Backend["Backend"]
    Backend --> Real["buds/BudsProtocolRepository<br/>+ Session + RFCOMM"]
    Backend --> Fake["fake/FakeBudsRepository<br/>+ InMemory stores"]
    Real --> Proto["protocol/ · frames, CRC, queue"]
    Real --> Link["buds/BluetoothLink.kt"]

    style UI fill:#191B1F,stroke:#E8C547,color:#F2F3F5
    style Controller fill:#23262B,stroke:#E8C547,color:#F2F3F5
    style Backend fill:#23262B,stroke:#5BD08A,color:#F2F3F5
    style Fake fill:#2E3238,stroke:#9AA0A8,color:#F2F3F5
```

- **Kotlin holds the only copy of buds state and saved data.** TypeScript mirrors it through `useBudState()`, `useModes()`, `useCustomEqs()`, `useRules()` — it never builds frames or keeps a saved copy.
- **Every caller goes through `BudDeckController`** (bridge, tiles, widget, notification, rules runner). It clears the active mode and pauses rules on manual changes, and swaps real/fake backends.
- **Setters resolve with the value read back from the buds**, or reject with a `BudDeckErrorCode`. Unbuilt methods reject `NOT_IMPLEMENTED`.
- `core/` and `protocol/` are pure Kotlin with **no `android.*` imports** — unit tested on the JVM. `FakeBudsDevice` simulates the buds at byte level; `FakeBudsRepository` simulates every feature at repository level.

```
src/                          android/app/src/main/java/dev/buddeck/
├── screens/                  ├── core/        controller, model, errors, defaults
│   └── modes/                ├── protocol/    frames, CRC, commands, session
├── ui/                       ├── buds/        repository, RFCOMM link, reconnect
├── navigation/               ├── bridge/      TurboModule + mappers
├── native/   typed spec      ├── system/      tiles, widget, notification
└── App.tsx                   ├── modes/       persistent stores, rules runner
                              ├── fake/        in-memory backend for the emulator
                              └── service/     foreground service + graph
```

---

## 📊 Milestones

| Milestone | State | What landed |
|---|---|---|
| **M1** Connection & proof | ✅ Built, **verified on real buds** | Connect, handshake, battery, noise switch, debug log + share, foreground service, auto-reconnect with backoff, first-connect backup of gestures/EQ |
| **M2** Parity with Nothing X | ✅ Built | 7 EQ presets, bass, low lag, custom EQ, gestures with experimental restore/copy/reset, find my buds, firmware, dual connection. *Paired devices: not built (C028 reply logged raw)* |
| **M3** Fast controls | ✅ Built | QS tiles, widget, notification buttons — not yet checked on the phone |
| **M4** Modes | ✅ Built | `PersistentStores.kt` (JSON via `AtomicFile`), mode editor, chips on Home |
| **M5** Automatic rules | ✅ Built | Persistent rules + user pause, `RulesRunner` in the service, foreground-app context via Usage access, rule editor — not yet checked on the phone |
| **M6** Gesture triggers | 🔬 Probe only (debug) | `VoiceCommandProbeActivity` logs voice gestures; needs real-buds testing before anything ships |

Debug builds bundle the JS (`debuggableVariants = []`), so the phone app works without Metro — but with Metro running it loads the live bundle.

---

## 🚀 Getting started

Environment (no system JDK on macOS — use Android Studio's):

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
| Kotlin unit tests (protocol vectors) | `npm run test:kotlin` |
| **Everything above** | `npm run check` |
| Metro dev server | `npm start` |
| Build + install debug on the phone | `npm run android` |
| Install with Metro running | `npm run install:android` |
| Debug APK only | `npm run build:android` |

The APK lands at `android/app/build/outputs/apk/debug/app-debug.apk`.

Notes:

- Gradle needs network on the first run. If the wrapper download times out, fetch the zip with `curl` into `~/.gradle/wrapper/dists/gradle-<ver>-bin/<hash>/`.
- `reactNativeArchitectures=arm64-v8a` in `android/gradle.properties` keeps builds fast. Add `x86_64` for an Intel emulator.
- After editing `src/native/NativeBudDeck.ts`, rebuild so `NativeBudDeckSpec` regenerates.
- On the emulator (no Bluetooth) the app starts on **fake buds**. On a phone: *Device → Switch to fake buds* to try any milestone against the complete in-memory fakes.

---

## 🔬 Verified on real buds

*CMF Buds 2a · moto g34 · Android 15 · firmware 1.0.1.60 · 2026-12-17*

These override the original build brief:

- Replies carry a **CRC over the payload only** (requests use the whole frame). `FrameParser` accepts either.
- Every handshake command gets a reply: `C001` → `"1.0.1\n"`, `F001` → empty, `C01C` → `85 b1` (B185).
- **Noise read is 6 bytes `02 | 01 00 | 01 <mode> 00` — the mode is byte 4.** ANC is `01`, not the brief's `04`; Off `05`, transparency `07`. `setAncLevel` rejects anything but `strong` because only `01` has an audible effect on the 2a.
- **Battery `C007`** decodes exactly as in the brief — matched Android's own readout.
- **EQ preset read: `C050` works** (1-byte payload). `C01F` isn't needed.
- **Custom EQ `C044` returns 44 bytes**, not the 53-byte template: count `03`, preamp `float32`, then 3 × (id, gain f32, freq f32, Q f32).
- Gesture reads match the brief's layout; firmware `C042` = ASCII `"1.0.1.60"`.
- Round trips are usually 40–90 ms (one write took 680 ms); timeout is 1500 ms.
- Debug log is mirrored to logcat: `adb logcat -s BudDeck`.

**Still unconfirmed on the 2a:** custom EQ write (`F041`), dual connection, paired devices.

---

## 📐 Ground rules

From the [build brief](docs/CMF_Buds_2a_app_build_brief.md) — non-negotiable:

- No firmware update feature. **No writes to commands not listed in the brief.**
- **Read the current value before writing, then read it back and show the real state.**
- The original gesture table and EQ are saved on first connect (`OriginalBackupStore`); Reset restores them. **Never overwrite that backup.**
- Every frame is sent with a CRC.
- Find my buds is loud — show *"Take the buds out of your ears first"* before ringing.
- Experimental gesture combos: write, read back, restore the old value if it differs. No single-tap slot.
- No analytics, no account, **no INTERNET permission in release** (debug manifests add it for Metro).
- No Nothing or CMF logos / names in the app's branding.
- BudsLink is GPL-3.0: read it for reference, don't copy its code. something-x is MIT.

Contract changes are **additive only** — never rename or remove a type, field, method, error code or enum value. A contract change touches `src/native/NativeBudDeck.ts`, `core/Model.kt`, `bridge/Mappers.kt`, `bridge/BudDeckModule.kt`, `core/BudDeckController.kt`, both fakes, and `src/native/errors.ts` ↔ `core/BudDeckError.kt` in one commit. `npm run check` must pass, then verify on real buds and note what you confirmed in the commit message.

---

## 📁 Further reading

- [Build brief](docs/CMF_Buds_2a_app_build_brief.md) — the full spec, protocol tables, gesture maps
- [Testing notes](docs/TESTING.md) — how to exercise each milestone, including the M6 probe
- [CLAUDE.md](CLAUDE.md) — architecture, folder ownership, verified device quirks

---

<div align="center">

Built for one pair of ears. 🎧

<sub>BudDeck is an independent personal project. Not affiliated with Nothing or CMF.</sub>

</div>
