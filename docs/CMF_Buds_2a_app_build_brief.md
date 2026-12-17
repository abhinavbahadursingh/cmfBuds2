# Build brief: custom Android controller for CMF Buds 2a (React Native + TypeScript)

Paste this whole file into a coding session (Claude Code, or Android Studio with an agent) opened in an empty folder.

## Goal

Build a personal Android app, working name **BudDeck**, that replaces Nothing X for CMF Buds 2a (model ID B185). It must do everything Nothing X does for daily control, then add what Nothing X lacks: one-tap switching, saved modes, automatic switching, and gestures that trigger phone actions.

Work out the steps yourself. Build in the milestone order below and stop after each milestone so I can test on the real buds.

## Stack

- React Native with TypeScript (strict mode), Android only. If using Expo, use a development build, not Expo Go.
- A Kotlin native module and foreground service for everything that must work while the app is closed
- minSdk: 26 or the React Native minimum, whichever is higher. Current stable targetSdk.
- Bluetooth Classic RFCOMM (not BLE)
- Permissions: `BLUETOOTH_CONNECT` (API 31+), `POST_NOTIFICATIONS` (API 33+), and a `connectedDevice` foreground service. Ask for usage access only when the per-app rules feature is turned on.
- No analytics or account. No internet permission in release builds (debug builds need it for the Metro dev server).

### Who owns what

| Part | Language |
|---|---|
| RFCOMM socket, frame encoding and CRC, request queue, reconnect | Kotlin service |
| Saved modes, custom EQs, rules and the rules engine (DataStore or Room) | Kotlin service |
| Quick Settings tiles, widget, notification, voice-command activity | Kotlin, calling the service directly |
| All screens, navigation and form state | TypeScript |

Kotlin holds the only copy of the buds' state and saved data. TypeScript never builds Bluetooth frames or keeps its own saved copy.

The two sides talk through one typed native module (TurboModule with a TypeScript spec): `getState`, one setter per feature, create/update/delete for modes, EQs and rules, and events for state changes and debug frames. Setters resolve with the value read back from the buds, or reject with a clear error code.

Keep the protocol code in pure Kotlin with no Android imports so it can be unit tested. Include a fake transport so the UI runs in an emulator.

## Milestones

**M1. Connection and proof.** Find the bonded device by name ending in `CMF Buds 2a`, connect, handshake, show battery, switch noise mode, all from a TypeScript screen through the native module. Add a debug screen that logs every frame sent and received in hex, with a share button.

**M2. Parity with Nothing X.** Gestures per ear, EQ presets, 3-band custom EQ, bass boost, low lag mode, dual connection and device list, find my buds, firmware version.

**M3. Fast controls.** Quick Settings tiles (noise mode, low lag, mode picker), home-screen widget with battery and noise buttons, notification with the same buttons.

**M4. Modes.** A mode is a named snapshot of noise mode, EQ, bass, low lag and all 8 gesture slots. Ship four editable examples: Commute, Office, Gaming, Calls. Apply only the values that differ from the current state.

**M5. Automatic rules.** "When X, apply mode Y": app in the foreground, time of day, buds connected, bud battery below N%. Rules run top to bottom, first match wins. A manual change pauses rules until the next reconnect.

**M6. Gestures that trigger phone actions (experiment).** See the last section. Build the test first.

## Screens

1. **Home**: battery for left, right and case; large three-way noise switch; row of mode chips; bass and low lag toggles.
2. **Gestures**: left/right tabs, four rows each, every row opens an action picker. "Copy to other ear" and "Reset to default" buttons.
3. **Sound**: presets, custom EQ with three sliders from -6 to +6 dB, bass level 1 to 5. Allow unlimited named custom EQs stored on the phone; the buds hold only one, so write the selected one to them.
4. **Modes and rules**
5. **Device**: find my buds, dual connection, firmware, debug log

Show a clear disconnected state with one Connect button. If the socket fails while Bluetooth shows the buds connected, say that Nothing X may be holding the connection and link to its app-info page so I can force-stop it.

## Protocol

Reverse-engineered by open-source projects. Status on the 2a is marked below. **Read the current value before writing anything, and save the original gesture table and EQ on first connect so "Reset" can restore them.**

### Transport

- RFCOMM service UUID `aeac4a03-dff5-498f-843a-34487cf133eb` via `createRfcommSocketToServiceRecord`
- Only one app can hold this socket at a time. Nothing X must be closed.
- Send one request at a time; wait for the reply with the same sequence number or time out (reference uses 100 ms), then send the next
- Frames can be split or joined across reads, so keep a receive buffer

### Frame, little-endian

| Bytes | Field |
|---|---|
| 0 | `0x55` |
| 1-2 | control, send `60 01`. Bit `0x20` means a CRC follows |
| 3-4 | command |
| 5-6 | payload length |
| 7 | sequence, 1 to 250 then wraps |
| 8... | payload |
| last 2 | CRC-16 over all previous bytes, init `0xFFFF`, reflected poly `0xA001`, low byte first |

Replies use the request's command with the top bit cleared (`0xC007` gets `0x4007`). Commands `0xE0xx` are unsolicited events.

### Session start

Send `0xC001`, then `0xF001`, then `0xC01C` (model ID; reply `0x401C`, first two bytes `85 B1`). If there is no model reply in 2 seconds, go by device name. Then read all the states below. Send every frame with a CRC, because some devices ignore later writes if a frame without one was sent.

### Commands

| Feature | Read | Write | Payload | On 2a |
|---|---|---|---|---|
| Battery | `C007`, event `E001` | - | count, then (id, value) pairs. id 2 left, 3 right, 4 case. Value bit 7 charging, low 7 bits percent | Tested |
| Noise mode | `C01E`, event `E003` | `F00F` | write `[01, mode, 00]`; on read the mode is byte 1. `05` off, `04` noise cancelling, `07` transparency | Tested |
| EQ preset | `C050`, see note | `F01D` | `[preset, 00]`. `07` Dirac, `01` Rock, `02` Electronic, `03` Pop, `04` Enhance vocals, `05` Classical, `06` Custom | Tested |
| Custom EQ | `C044` | `F041` | 53 bytes, below | **Unconfirmed on 2a** |
| Bass boost | `C04E`, event `7051` | `F051` | `[on 01 / off 00, level x 2]`, level 1 to 5 | Tested |
| Low lag | `C041`, event `7040` | `F040` | `[on 01 / off 02, 00]` | Tested |
| Gestures | `C018` | `F003` | below | Tested |
| Dual connection | `C027`, event `E006` | `F01A` | `[01 / 00]` | Implemented, not confirmed |
| Paired devices | `C028` + `[offset]`, event `E00E` | `F01B` | write `[connect 01 / 00, 6-byte MAC]` | Implemented, not confirmed |
| Find my buds | - | `F002` | `[02 left / 03 right, 01 start / 00 stop]` | Tested |
| Firmware | `C042` | - | text | Implemented |

Note on EQ read: the reference code requests `C01F` for this model but handles the reply `4050`, which belongs to `C050`. Try `C050` first, log both, keep the one that works.

Find my buds is loud. Show "Take the buds out of your ears first" before ringing.

### Gestures

Read returns count, then 4 bytes per slot: `ear, 01, gesture, action`. Write one slot at a time: `[01, ear, 01, gesture, action]`.

- Ear: `02` left, `03` right
- Gesture: `02` double tap, `03` triple tap, `07` tap and hold, `09` double tap and hold
- Action: `01` none, `02` play/pause, `08` previous, `09` next, `0B` voice assistant, `12` volume up, `13` volume down
- Noise cycle: `0A` all three modes, `16` noise cancelling + transparency, `14` off + noise cancelling, `15` off + transparency

Actions the official set offers per gesture:

| Gesture | Allowed |
|---|---|
| Double tap | play/pause, previous, next, assistant, none |
| Triple tap | previous, next, assistant, none |
| Tap and hold | noise cycle, assistant, none |
| Double tap and hold | volume up, volume down, assistant, none |

Firmware may accept other combinations, such as volume on triple tap. Put these behind an "Experimental" switch: write, read back, and restore the old value if the read-back differs. There is no known single-tap slot, so don't show one.

Factory default: `08 02010209 02010308 02010716 02010901 03010209 03010308 03010716 03010901`

### Custom EQ payload

Template (53 bytes):

`03 00000000 01 00000000 00007544 c3f5283f 02 00000000 00c05a45 0000803f 00 00000000 00000c43 cdcc4c3f 000000000000000000`

Layout: band count, preamp (float32), then three bands of id, gain, frequency, Q. Band order is mid (980 Hz), treble (3500 Hz), bass (140 Hz). Change only the gains at offsets 6, 19 and 32 and the preamp at offset 1. Preamp is minus the highest positive gain; when that is zero, send `00 00 00 80`. Frequencies and Q look fixed by firmware.

First read `C044` on the real buds and compare with this template. If the length or layout differs, build from the bytes the buds returned, not from this template. Select preset `06` for the curve to be heard.

### Unit-test vectors (all with sequence 1)

| Command | Full frame |
|---|---|
| Handshake: get protocol | `55 60 01 01 c0 00 00 01 24 df` |
| Activate | `55 60 01 01 f0 00 00 01 2b df` |
| Get battery | `55 60 01 07 c0 00 00 01 ac df` |
| Get gestures | `55 60 01 18 c0 00 00 01 39 1d` |
| ANC on | `55 60 01 0f f0 03 00 01 01 04 00 fa 87` |
| Transparency | `55 60 01 0f f0 03 00 01 01 07 00 fa 77` |
| ANC off | `55 60 01 0f f0 03 00 01 01 05 00 fb 17` |
| EQ preset Rock | `55 60 01 1d f0 02 00 01 01 00 fa f9` |
| Bass on, level 3 | `55 60 01 51 f0 02 00 01 01 06 f7 3f` |
| Low lag on | `55 60 01 40 f0 02 00 01 01 00 76 3c` |
| Left double tap = play/pause | `55 60 01 03 f0 05 00 01 01 02 01 02 02 93 3e` |
| Right tap-and-hold = voice assistant | `55 60 01 03 f0 05 00 01 01 03 01 07 0b 51 94` |
| Ring left | `55 60 01 02 f0 02 00 01 02 01 d5 08` |

CRC check: ASCII `123456789` gives `0x4B37`.

## M6: gestures that trigger phone actions

The buds accept only the fixed action list above, so a custom action has to be caught on the phone.

Idea: set a gesture to voice assistant (`0B`). If the buds signal this over the hands-free profile, Android launches the app that handles `ACTION_VOICE_COMMAND`. Register an invisible activity for that intent and choose BudDeck as the default handler. The gesture can then run any action: next mode, start a timer, open an app, toggle the torch, or pass through to the real assistant.

**Test before building the feature**: register the activity, log the intent, try the gesture with the screen on, off and locked. Some phones route this straight to the default assistant. If so, try the assistant role (`VoiceInteractionService`) and tell me that it would replace my normal assistant. If neither works, report that and drop the feature.

If it works, each ear and gesture sends the same signal, so there is one trigger, not eight. Optionally show a small action picker.

## Rules

- No firmware update feature and no writes to commands not listed here
- Write the protocol code from this description. BudsLink (GPL-3.0) and something-x (MIT) are useful references: https://github.com/maniacx/BudsLink and https://github.com/SoaOaoS/something-x. Do not copy BudsLink code unless the app will also be GPL-3.0.
- After every write, read the value back and show the real state
- Don't use Nothing or CMF logos or names in the app's branding

## Done when

- TypeScript compiles in strict mode with no errors
- All unit-test vectors pass in the Kotlin tests, plus split-frame, joined-frame and bad-CRC tests
- Noise mode changes within about a second from a tile, with the app swiped away from recents
- Gestures survive putting the buds in the case and reconnecting
- Reset restores the gesture table saved on first connect
