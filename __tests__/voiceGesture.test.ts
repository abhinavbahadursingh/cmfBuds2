/**
 * M6 card wording and the action list. Pure: no native module.
 */
import {
  VOICE_GESTURE_ACTIONS,
  VOICE_GESTURE_ACTION_LABEL,
} from '../src/native/labels';
import type {
  GestureSlot,
  VoiceGestureSettings,
} from '../src/native/NativeBudDeck';
import {
  defaultButton,
  earsSendingVoice,
  handlerSummary,
} from '../src/screens/voiceGestureText';

const base: VoiceGestureSettings = {
  action: 'playPause',
  handler: 'buddeck',
  handlerLabel: null,
  lockedHandler: 'buddeck',
  lockedHandlerLabel: null,
};

test('offers exactly the four actions, play/pause first (the default)', () => {
  expect(VOICE_GESTURE_ACTIONS).toEqual([
    'playPause',
    'nextMode',
    'toggleTorch',
    'nothing',
  ]);
  expect(VOICE_GESTURE_ACTION_LABEL.nothing).toBe('Do nothing');
});

test('ready only when BudDeck handles both unlocked and locked', () => {
  expect(handlerSummary(base).ready).toBe(true);
  expect(handlerSummary({ ...base, lockedHandler: 'askEachTime' }).ready).toBe(
    false,
  );
});

test('names the other default app and says how to change it', () => {
  const s = handlerSummary({
    ...base,
    handler: 'other',
    handlerLabel: 'Google',
    lockedHandler: 'other',
    lockedHandlerLabel: 'Google',
  });
  expect(s.ready).toBe(false);
  expect(s.text).toContain('Unlocked: Google.');
  expect(s.text).not.toContain('Locked:');
  expect(s.text).toContain('Open by default');
});

test('asks for a first choice when there is no default', () => {
  const s = handlerSummary({
    ...base,
    handler: 'askEachTime',
    lockedHandler: 'askEachTime',
  });
  expect(s.text).toMatch(/choose BudDeck, then Always/);
});

test('reports which ears send the voice signal', () => {
  const slot = (
    ear: 'left' | 'right',
    action: GestureSlot['action'],
  ): GestureSlot => ({ ear, gesture: 'doubleTapAndHold', action });
  expect(
    earsSendingVoice([slot('left', 'voiceAssistant'), slot('right', 'none')]),
  ).toEqual({ left: true, right: false });
});

test('default button asks for the unlocked intent first, then locked, then hides', () => {
  const none = {
    ...base,
    handler: 'askEachTime',
    lockedHandler: 'askEachTime',
  } as const;
  expect(defaultButton(none)?.label).toBe('Make BudDeck the default');
  expect(defaultButton({ ...none, handler: 'buddeck' })?.label).toBe(
    'Make BudDeck the default when locked',
  );
  expect(defaultButton(base)).toBeNull();
  // Another app's default must be cleared first: Android would just open it.
  expect(
    defaultButton({ ...base, handler: 'other', handlerLabel: 'Google' }),
  ).toBeNull();
});
