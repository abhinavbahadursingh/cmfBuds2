/**
 * BudDeck native module: the ONE contract between TypeScript and Kotlin.
 *
 * SHARED FILE. Four sessions build against it. Rules (see CLAUDE.md):
 *  - Changes are additive only: never rename or remove a type, field or method.
 *  - Every change here needs the matching change in
 *    android/app/src/main/java/dev/buddeck/core/Model.kt and bridge/BudDeckModule.kt
 *    in the same commit.
 *  - Codegen reads this file, so all types must be declared here (no imports).
 *
 * Conventions:
 *  - Every setter resolves with the value READ BACK from the buds, never the
 *    value that was requested.
 *  - Failures reject with `code` set to one of BudDeckErrorCode (see errors.ts).
 *  - Methods for milestones not built yet reject with NOT_IMPLEMENTED.
 *  - `null` in state means "not read yet" or "not supported by these buds".
 */
import type { CodegenTypes, TurboModule } from 'react-native';
import { TurboModuleRegistry } from 'react-native';

// ---------------------------------------------------------------- enums

export type NoiseMode = 'off' | 'anc' | 'transparency';

/**
 * Noise cancelling strength. Codes 01-04 of the noise command; not in the brief.
 * 'strong' (01) is what the buds' own gesture selects. The others are inferred from Nothing's
 * protocol and confirmed only by read-back, not by ear.
 */
export type AncLevel = 'strong' | 'medium' | 'light' | 'adaptive';

export type Ear = 'left' | 'right';

export type Gesture =
  | 'doubleTap'
  | 'tripleTap'
  | 'tapAndHold'
  | 'doubleTapAndHold';

export type GestureAction =
  | 'none'
  | 'playPause'
  | 'previous'
  | 'next'
  | 'voiceAssistant'
  | 'volumeUp'
  | 'volumeDown'
  /** off -> anc -> transparency */
  | 'noiseCycleAll'
  | 'noiseCycleAncTransparency'
  | 'noiseCycleOffAnc'
  | 'noiseCycleOffTransparency';

export type EqPreset =
  | 'dirac'
  | 'rock'
  | 'electronic'
  | 'pop'
  | 'enhanceVocals'
  | 'classical'
  | 'custom';

export type ConnectionStatus =
  | 'disconnected'
  | 'connecting'
  | 'connected'
  /** Bluetooth shows the buds connected but the socket failed: Nothing X probably holds it. */
  | 'socketBusy'
  | 'bluetoothOff'
  | 'notBonded'
  | 'permissionMissing';

/** 'real' talks to the buds; 'fake' is an in-memory simulation for the emulator. */
export type TransportMode = 'real' | 'fake';

export type RuleTriggerType =
  | 'appForeground'
  | 'timeOfDay'
  | 'budsConnected'
  | 'batteryBelow';

export type DataKind = 'modes' | 'eqs' | 'rules';

export type FrameDirection = 'tx' | 'rx' | 'info' | 'error';

// ---------------------------------------------------------------- buds state

export type BatteryLevel = {
  /** 0-100 */
  percent: number;
  charging: boolean;
};

export type Battery = {
  left: BatteryLevel | null;
  right: BatteryLevel | null;
  case: BatteryLevel | null;
};

/** Gains in dB, -6 to +6. */
export type EqBands = {
  bass: number;
  mid: number;
  treble: number;
};

export type BassBoost = {
  enabled: boolean;
  /** 1-5 */
  level: number;
};

export type GestureSlot = {
  ear: Ear;
  gesture: Gesture;
  action: GestureAction;
};

export type PairedDevice = {
  /** MAC address, "AA:BB:CC:DD:EE:FF" */
  address: string;
  name: string;
  connected: boolean;
};

export type BudState = {
  connection: ConnectionStatus;
  transport: TransportMode;
  deviceName: string | null;
  deviceAddress: string | null;
  /** e.g. "B185" when the model reply arrived; null if we went by name. */
  modelId: string | null;
  firmwareVersion: string | null;

  battery: Battery;
  noiseMode: NoiseMode | null;
  /** Set while noiseMode is 'anc'; null otherwise or before it is read. */
  ancLevel: AncLevel | null;
  eqPreset: EqPreset | null;
  /** The curve currently stored on the buds. */
  customEq: EqBands | null;
  bassBoost: BassBoost | null;
  lowLag: boolean | null;
  /** All 8 slots once read; empty before. */
  gestures: GestureSlot[];
  dualConnection: boolean | null;
  pairedDevices: PairedDevice[];

  /** Gesture/action combos outside the official table are allowed. */
  experimentalGestures: boolean;
  /** True once the original gesture table and EQ were saved on first connect. */
  hasOriginalBackup: boolean;

  /** Mode last applied, cleared by any manual change. */
  activeModeId: string | null;
  /** Rules paused by a manual change until the next reconnect, or by the user. */
  rulesPaused: boolean;
};

// ---------------------------------------------------------------- saved data

export type CustomEq = {
  id: string;
  name: string;
  bands: EqBands;
};

export type CustomEqInput = {
  name: string;
  bands: EqBands;
};

/** A named snapshot of every setting. `gestures` always has all 8 slots. */
export type Mode = {
  id: string;
  name: string;
  /** Shipped example (Commute, Office, Gaming, Calls). Still editable and deletable. */
  builtIn: boolean;
  noiseMode: NoiseMode;
  eqPreset: EqPreset;
  /** Used when eqPreset is 'custom'. */
  customEqId: string | null;
  bassBoost: BassBoost;
  lowLag: boolean;
  gestures: GestureSlot[];
};

export type ModeInput = {
  name: string;
  noiseMode: NoiseMode;
  eqPreset: EqPreset;
  customEqId: string | null;
  bassBoost: BassBoost;
  lowLag: boolean;
  gestures: GestureSlot[];
};

/**
 * Flat because codegen has no tagged unions. Fields used per type:
 *  - appForeground: packageName
 *  - timeOfDay: startMinute, endMinute (minutes after midnight, end may be < start
 *    to cross midnight), days (0 = Sunday ... 6 = Saturday; empty = every day)
 *  - budsConnected: none
 *  - batteryBelow: batteryPercent (lowest of left/right)
 */
export type RuleTrigger = {
  type: RuleTriggerType;
  packageName: string | null;
  startMinute: number | null;
  endMinute: number | null;
  days: number[];
  batteryPercent: number | null;
};

export type Rule = {
  id: string;
  name: string;
  enabled: boolean;
  trigger: RuleTrigger;
  modeId: string;
};

export type RuleInput = {
  name: string;
  enabled: boolean;
  trigger: RuleTrigger;
  modeId: string;
};

// ---------------------------------------------------------------- system

export type InstalledApp = {
  packageName: string;
  label: string;
};

export type PermissionStatus = {
  bluetoothConnect: boolean;
  notifications: boolean;
  usageAccess: boolean;
};

export type DebugFrame = {
  /** ms since epoch */
  timestamp: number;
  direction: FrameDirection;
  /** Space-separated hex of the whole frame; empty for info/error lines. */
  hex: string;
  /** Command as 4 hex digits, e.g. "C007"; empty when unknown. */
  command: string;
  /** Human-readable note, e.g. "battery L 80% R 82%". */
  note: string;
};

// ---------------------------------------------------------------- M6 voice gesture

/** What the buds' voice-assistant gesture does when BudDeck catches it. */
export type VoiceGestureAction =
  | 'playPause'
  | 'nextMode'
  | 'toggleTorch'
  | 'nothing';

/** Which app Android starts for a headset voice-command intent. */
export type VoiceHandlerStatus =
  /** BudDeck is the saved default. */
  | 'buddeck'
  /** Another app (named in the label) is the saved default. */
  | 'other'
  /** No default yet: Android asks which app to use. */
  | 'askEachTime'
  | 'none';

/**
 * Stored by Kotlin, which reads it on every gesture, so it works with the app closed.
 * `handler` is for the normal intent, `lockedHandler` for the hands-free one sent while locked.
 */
export type VoiceGestureSettings = {
  action: VoiceGestureAction;
  handler: VoiceHandlerStatus;
  handlerLabel: string | null;
  lockedHandler: VoiceHandlerStatus;
  lockedHandlerLabel: string | null;
};

export type DataChangedEvent = {
  kind: DataKind;
};

// ---------------------------------------------------------------- module

export interface Spec extends TurboModule {
  // --- connection (M1)
  getState(): Promise<BudState>;
  connect(): Promise<BudState>;
  disconnect(): Promise<void>;
  setTransportMode(mode: TransportMode): Promise<BudState>;

  // --- core controls (M1)
  setNoiseMode(mode: NoiseMode): Promise<NoiseMode>;
  /**
   * Switches to noise cancelling at this strength. CMF Buds 2a have one strength: anything but
   * 'strong' rejects with UNSUPPORTED. Kept for other models.
   */
  setAncLevel(level: AncLevel): Promise<AncLevel>;
  refreshBattery(): Promise<Battery>;

  // --- sound (M2)
  setEqPreset(preset: EqPreset): Promise<EqPreset>;
  /** Writes the curve to the buds and selects preset 'custom'. */
  setCustomEq(bands: EqBands): Promise<EqBands>;
  setBassBoost(enabled: boolean, level: number): Promise<BassBoost>;
  setLowLag(enabled: boolean): Promise<boolean>;
  /** Restores the EQ preset and curve saved on first connect. */
  restoreOriginalEq(): Promise<BudState>;

  // --- gestures (M2)
  setGesture(
    ear: Ear,
    gesture: Gesture,
    action: GestureAction,
  ): Promise<GestureSlot>;
  /** Copies all four slots of `from` onto the other ear. Resolves with all 8 slots. */
  copyGesturesToOtherEar(from: Ear): Promise<GestureSlot[]>;
  /** Restores the table saved on first connect. Resolves with all 8 slots. */
  resetGestures(): Promise<GestureSlot[]>;
  setExperimentalGestures(enabled: boolean): Promise<boolean>;

  // --- device (M2)
  setDualConnection(enabled: boolean): Promise<boolean>;
  refreshPairedDevices(): Promise<PairedDevice[]>;
  setPairedDeviceConnected(
    address: string,
    connected: boolean,
  ): Promise<PairedDevice[]>;
  /** LOUD. The UI must warn "Take the buds out of your ears first". */
  findBuds(ear: Ear, ring: boolean): Promise<void>;
  refreshFirmwareVersion(): Promise<string>;

  // --- custom EQ library, stored on the phone (M2)
  listCustomEqs(): Promise<CustomEq[]>;
  createCustomEq(input: CustomEqInput): Promise<CustomEq>;
  updateCustomEq(id: string, input: CustomEqInput): Promise<CustomEq>;
  deleteCustomEq(id: string): Promise<void>;
  /** Writes the saved curve to the buds and selects preset 'custom'. */
  applyCustomEq(id: string): Promise<BudState>;

  // --- modes (M4)
  listModes(): Promise<Mode[]>;
  createMode(input: ModeInput): Promise<Mode>;
  /** Snapshot of the current buds state under a new name. */
  createModeFromCurrent(name: string): Promise<Mode>;
  updateMode(id: string, input: ModeInput): Promise<Mode>;
  deleteMode(id: string): Promise<void>;
  /** Writes only the values that differ from the current state. */
  applyMode(id: string): Promise<BudState>;

  // --- rules (M5)
  listRules(): Promise<Rule[]>;
  createRule(input: RuleInput): Promise<Rule>;
  updateRule(id: string, input: RuleInput): Promise<Rule>;
  deleteRule(id: string): Promise<void>;
  /** `ids` is the full list in the new order (top runs first). */
  reorderRules(ids: string[]): Promise<Rule[]>;
  setRulesPaused(paused: boolean): Promise<boolean>;
  listInstalledApps(): Promise<InstalledApp[]>;

  // --- system
  getPermissions(): Promise<PermissionStatus>;
  openUsageAccessSettings(): Promise<void>;
  /** Opens Nothing X's app-info page so the user can force-stop it. */
  openNothingXAppInfo(): Promise<void>;
  openBluetoothSettings(): Promise<void>;

  // --- M6 voice gesture
  getVoiceGestureSettings(): Promise<VoiceGestureSettings>;
  setVoiceGestureAction(
    action: VoiceGestureAction,
  ): Promise<VoiceGestureSettings>;
  /** Opens App info of the current default handler (BudDeck's own when there is none). */
  openVoiceHandlerSettings(): Promise<void>;
  /**
   * Opens the voice intent that has no default yet, so Android shows its app list with
   * Always. BudDeck runs no action if picked. Rejects UNSUPPORTED when BudDeck is already the
   * default or another app is (its default must be cleared first).
   */
  requestVoiceHandlerDefault(): Promise<void>;

  // --- debug (M1)
  getDebugLog(): Promise<DebugFrame[]>;
  clearDebugLog(): Promise<void>;

  // --- events
  readonly onStateChanged: CodegenTypes.EventEmitter<BudState>;
  readonly onDebugFrame: CodegenTypes.EventEmitter<DebugFrame>;
  /** Saved modes, EQs or rules changed (possibly from a tile or the rules engine). */
  readonly onDataChanged: CodegenTypes.EventEmitter<DataChangedEvent>;
}

export default TurboModuleRegistry.getEnforcing<Spec>('BudDeck');
