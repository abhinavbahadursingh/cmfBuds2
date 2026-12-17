# Notes from the system controls session (M3)

Owner: system controls. Covers `android/.../system/` and the widget/tile resources.
Shared files were **not** changed. Items marked "contract request" need a shared-file change by
whoever owns that file (see CLAUDE.md "Contract rules").

## What M3 does (built against the fakes, not yet tried on the phone)

| Surface | Behaviour |
|---|---|
| Noise tile | Cycles off → noise cancelling → transparency. Subtitle shows the read-back mode. Active unless off. |
| Low lag tile | Toggles from the value last read from the buds. Unavailable until it has been read. |
| Mode tile | Label shows the active mode. Tap opens a picker of saved modes (unlocks first on the lock screen). Unavailable while the mode store says NOT_IMPLEMENTED (real buds until M4). |
| Widget | Device name, `L 80% · R 82%+ · Case 60%` (`+` = charging), three noise buttons with the current one highlighted. Disconnected: "Tap to connect" (or "Tap to open the app" for Bluetooth off / not paired / permission). |
| Notification | Existing status text plus three noise buttons; the current one is marked `●`. |

Common rules:
- Every control goes through `BudDeckController` (the CLAUDE.md single entry point), so tile/widget/notification changes clear the active mode and pause rules exactly like the app screens. The mode tile reads the mode store's `modes` flow only to show names.
- Disconnected tiles stay tappable: tap = `BudDeckGraph.connect()`. While connecting they are unavailable.
- Failures show a short toast (`ControlActions.failureMessage`) and go to the debug log as `System control: … failed`.
- Widget and notification buttons are explicit PendingIntents to `BudWidgetProvider` (already in the manifest) with `dev.buddeck.action.*` actions, so **no manifest change was needed**.
- `SystemControls.ensureStarted()` starts one collector per process that redraws the widget and refreshes the tiles when what they show changes. It is called from the service (`BudNotification.ensureChannel`), widget updates, tile listening and every button press.

## Contract requests (shared files, not changed)

1. **Hook in `service/BudDeckGraph.kt`** (shared): call `dev.buddeck.system.SystemControls.ensureStarted(app)` once after `controller` is created.
   Why: if the process starts from the app UI on **fake** buds (no service runs for fake), nothing in `system/` has run yet, so the widget does not follow changes made in the app until a tile or widget event happens. On real buds the service already starts it, so this only matters for the fake/emulator.

2. **Optional, `BudDeckGraph.connect()`** (shared): start `BudDeckService` for fake transport too, behind a debug flag.
   Why: the notification (and its buttons) only exists while the service runs, which today is real transport only, so the notification buttons cannot be tried on the emulator.

3. **Nothing needed in the TS spec, `Model.kt` or `Contracts.kt`.** `cycleNoiseMode`, `setNoiseMode`, `setLowLag`, `listModes`, `applyMode`, `snapshot` and `state` covered M3.

## To verify on the phone (not done: this session was build-and-test only)

- **Brief "done when": noise mode changes within about a second from a tile with the app swiped from recents.** The service keeps the process (and graph) alive, so it should; check timing in the debug log (`System control: CycleNoise -> …`).
- **Tile tap while disconnected → connect.** `graph.connect()` starts the foreground service from a tile click. Android 12+ limits background foreground-service starts; if the debug log shows `Could not start service`, switch the disconnected tap to `TapAction.OPEN_APP` in `ControlsPresenter.tapAction`.
- Mode tile picker on the lock screen (`unlockAndRun`) and with real buds once M4 lands.
- Widget after the process was killed: it keeps the last drawn state until the next event. A button tap then restarts the process, fails with "Buds not connected" and redraws as disconnected. Acceptable, but check it is not confusing.
- Toasts from tiles/receivers with the app closed (text toasts are allowed from the background on Android 11+).

## Heads-up for other sessions

- `./gradlew :app:lintDebug` fails with 2 `WrongConstant` errors in `buds/BluetoothLink.kt:75-76` (buds features): the connection-state constants passed are not `BluetoothAdapter.STATE_*`. Not touched here.
- Commit `5beeeff` ("Use a plain glyph for the Gestures tab icon", screens session) also swept in four untracked files of this session (`system/ControlActions.kt`, `system/ControlsPresenter.kt` and their tests). Content is identical to this session's; left as is. **Please stage files by path (`git add <your folders>`), not `git add -A`/`.`**, since all sessions share one working tree.
