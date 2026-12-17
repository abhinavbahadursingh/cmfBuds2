/**
 * Words for the M6 "Double tap and hold (via BudDeck)" card. Pure, so it is unit tested.
 * Owner: screens.
 */
import type {
  GestureSlot,
  VoiceGestureSettings,
  VoiceHandlerStatus,
} from '../native';

export type HandlerSummary = {
  /** True only when both the normal and the locked intents come to BudDeck. */
  ready: boolean;
  text: string;
};

function describe(status: VoiceHandlerStatus, label: string | null): string {
  switch (status) {
    case 'buddeck':
      return 'BudDeck';
    case 'other':
      return label ?? 'another app';
    case 'askEachTime':
      return 'no default yet (Android asks)';
    case 'none':
      return 'no app';
  }
}

export function handlerSummary(s: VoiceGestureSettings): HandlerSummary {
  const normal = s.handler;
  const locked = s.lockedHandler;
  if (normal === 'buddeck' && locked === 'buddeck') {
    return {
      ready: true,
      text: 'BudDeck is the default for this gesture, unlocked and locked.',
    };
  }
  if (normal === 'askEachTime' && locked !== 'other') {
    return {
      ready: false,
      text: 'No default yet. Do the gesture once, choose BudDeck, then Always.',
    };
  }
  const parts = [`Unlocked: ${describe(normal, s.handlerLabel)}.`];
  if (locked !== normal || s.lockedHandlerLabel !== s.handlerLabel) {
    parts.push(`Locked: ${describe(locked, s.lockedHandlerLabel)}.`);
  }
  if (normal === 'other' || locked === 'other') {
    parts.push(
      'Open system settings, clear that app’s default under Open by default, then do the gesture and choose BudDeck, then Always.',
    );
  }
  return { ready: false, text: parts.join(' ') };
}

/** The buds only send the voice signal for slots set to Voice assistant. */
export function earsSendingVoice(gestures: GestureSlot[]): {
  left: boolean;
  right: boolean;
} {
  const on = (ear: 'left' | 'right') =>
    gestures.some(
      g =>
        g.ear === ear &&
        g.gesture === 'doubleTapAndHold' &&
        g.action === 'voiceAssistant',
    );
  return { left: on('left'), right: on('right') };
}

/**
 * The "Make BudDeck the default" button, mirroring Kotlin's intentNeedingDefault: shown only
 * while an intent has no default (Android then offers Always). Null hides it.
 */
export function defaultButton(
  s: VoiceGestureSettings,
): { label: string; hint: string } | null {
  const hint = 'Android shows a list. Choose BudDeck, then Always.';
  if (s.handler === 'askEachTime') {
    return { label: 'Make BudDeck the default', hint };
  }
  if (s.lockedHandler === 'askEachTime') {
    return { label: 'Make BudDeck the default when locked', hint };
  }
  return null;
}
