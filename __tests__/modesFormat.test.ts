import {
  describeMode,
  describeTrigger,
  formatDays,
  formatMinute,
} from '../src/screens/modes/format';
import type { Mode, Rule } from '../src/native/NativeBudDeck';

const mode: Mode = {
  id: 'm1',
  name: 'Gym',
  builtIn: false,
  noiseMode: 'anc',
  eqPreset: 'custom',
  customEqId: 'eq-1',
  bassBoost: { enabled: true, level: 3 },
  lowLag: true,
  gestures: [],
};

const rule = (trigger: Partial<Rule['trigger']>): Rule => ({
  id: 'r1',
  name: 'r',
  enabled: true,
  modeId: 'm1',
  trigger: {
    type: 'timeOfDay',
    packageName: null,
    startMinute: null,
    endMinute: null,
    days: [],
    batteryPercent: null,
    ...trigger,
  },
});

test('minutes and days', () => {
  expect(formatMinute(0)).toBe('00:00');
  expect(formatMinute(18 * 60 + 5)).toBe('18:05');
  expect(formatDays([])).toBe('every day');
  expect(formatDays([5, 1, 2, 3, 4])).toBe('weekdays');
  expect(formatDays([6, 0])).toBe('weekends');
  expect(formatDays([1, 3])).toBe('Mon, Wed');
});

test('mode summary names the saved EQ', () => {
  expect(
    describeMode(mode, [
      { id: 'eq-1', name: 'Warm', bands: { bass: 3, mid: 0, treble: 0 } },
    ]),
  ).toBe('Noise cancelling · Warm · Bass 3 · Low lag');
  expect(
    describeMode(
      {
        ...mode,
        eqPreset: 'pop',
        bassBoost: { enabled: false, level: 1 },
        lowLag: false,
      },
      [],
    ),
  ).toBe('Noise cancelling · Pop');
});

test('trigger text', () => {
  const label = (p: string) => (p === 'com.spotify.music' ? 'Spotify' : p);
  expect(
    describeTrigger(
      rule({ type: 'appForeground', packageName: 'com.spotify.music' }),
      label,
    ),
  ).toBe('When Spotify is open');
  expect(
    describeTrigger(
      rule({ startMinute: 1320, endMinute: 420, days: [0, 6] }),
      label,
    ),
  ).toBe('22:00–07:00, weekends');
  expect(
    describeTrigger(rule({ type: 'batteryBelow', batteryPercent: 20 }), label),
  ).toBe('When a bud is below 20%');
});
