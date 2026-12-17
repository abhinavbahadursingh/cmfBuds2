/**
 * Display labels and the official gesture rules. Pure data, no native calls.
 */
import type {
  EqPreset,
  Gesture,
  GestureAction,
  NoiseMode,
  VoiceGestureAction,
} from './NativeBudDeck';

export const NOISE_MODES: readonly NoiseMode[] = ['off', 'anc', 'transparency'];

export const NOISE_MODE_LABEL: Record<NoiseMode, string> = {
  off: 'Off',
  anc: 'Noise cancelling',
  transparency: 'Transparency',
};

export const GESTURES: readonly Gesture[] = [
  'doubleTap',
  'tripleTap',
  'tapAndHold',
  'doubleTapAndHold',
];

export const GESTURE_LABEL: Record<Gesture, string> = {
  doubleTap: 'Double tap',
  tripleTap: 'Triple tap',
  tapAndHold: 'Tap and hold',
  doubleTapAndHold: 'Double tap and hold',
};

export const GESTURE_ACTION_LABEL: Record<GestureAction, string> = {
  none: 'No action',
  playPause: 'Play / pause',
  previous: 'Previous track',
  next: 'Next track',
  voiceAssistant: 'Voice assistant',
  volumeUp: 'Volume up',
  volumeDown: 'Volume down',
  noiseCycleAll: 'Cycle off / ANC / transparency',
  noiseCycleAncTransparency: 'Cycle ANC / transparency',
  noiseCycleOffAnc: 'Cycle off / ANC',
  noiseCycleOffTransparency: 'Cycle off / transparency',
};

const NOISE_CYCLES: GestureAction[] = [
  'noiseCycleAll',
  'noiseCycleAncTransparency',
  'noiseCycleOffAnc',
  'noiseCycleOffTransparency',
];

/** Actions the official app offers per gesture. Others need the Experimental switch. */
export const OFFICIAL_ACTIONS: Record<Gesture, readonly GestureAction[]> = {
  doubleTap: ['playPause', 'previous', 'next', 'voiceAssistant', 'none'],
  tripleTap: ['previous', 'next', 'voiceAssistant', 'none'],
  tapAndHold: [...NOISE_CYCLES, 'voiceAssistant', 'none'],
  doubleTapAndHold: ['volumeUp', 'volumeDown', 'voiceAssistant', 'none'],
};

export const ALL_GESTURE_ACTIONS = Object.keys(
  GESTURE_ACTION_LABEL,
) as GestureAction[];

export const EQ_PRESETS: readonly EqPreset[] = [
  'dirac',
  'rock',
  'electronic',
  'pop',
  'enhanceVocals',
  'classical',
  'custom',
];

export const EQ_PRESET_LABEL: Record<EqPreset, string> = {
  dirac: 'Dirac Opteo',
  rock: 'Rock',
  electronic: 'Electronic',
  pop: 'Pop',
  enhanceVocals: 'Enhance vocals',
  classical: 'Classical',
  custom: 'Custom',
};

export const EQ_GAIN_MIN = -6;
export const EQ_GAIN_MAX = 6;
export const BASS_LEVEL_MIN = 1;
export const BASS_LEVEL_MAX = 5;

/** M6. Order shown in the picker; the first is the default. */
export const VOICE_GESTURE_ACTIONS: readonly VoiceGestureAction[] = [
  'playPause',
  'nextMode',
  'toggleTorch',
  'nothing',
];

export const VOICE_GESTURE_ACTION_LABEL: Record<VoiceGestureAction, string> = {
  playPause: 'Play / pause',
  nextMode: 'Next mode',
  toggleTorch: 'Toggle torch',
  nothing: 'Do nothing',
};
