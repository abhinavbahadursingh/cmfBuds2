/** Text for modes and rules. Pure, unit tested. Owner: modes and rules. */
import { EQ_PRESET_LABEL, NOISE_MODE_LABEL } from '../../native/labels';
import type { CustomEq, Mode, Rule } from '../../native/NativeBudDeck';

export const DAY_SHORT = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];

/** 0..1439 minutes after midnight as "07:30". */
export function formatMinute(minute: number): string {
  const h = Math.floor(minute / 60) % 24;
  const m = minute % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

export function formatDays(days: number[]): string {
  if (days.length === 0 || days.length === 7) {
    return 'every day';
  }
  const sorted = [...days].sort((a, b) => a - b);
  if (sorted.join() === '1,2,3,4,5') {
    return 'weekdays';
  }
  if (sorted.join() === '0,6') {
    return 'weekends';
  }
  return sorted.map(d => DAY_SHORT[d]).join(', ');
}

/** One line: "Noise cancelling · Pop · Bass 3 · Low lag". */
export function describeMode(mode: Mode, eqs: CustomEq[]): string {
  const eq =
    mode.eqPreset === 'custom'
      ? eqs.find(e => e.id === mode.customEqId)?.name ?? 'Custom EQ'
      : EQ_PRESET_LABEL[mode.eqPreset];
  const parts = [NOISE_MODE_LABEL[mode.noiseMode], eq];
  if (mode.bassBoost.enabled) {
    parts.push(`Bass ${mode.bassBoost.level}`);
  }
  if (mode.lowLag) {
    parts.push('Low lag');
  }
  return parts.join(' · ');
}

/** "When Spotify is open", "18:00–23:00 on weekdays", ... */
export function describeTrigger(
  rule: Rule,
  appLabel: (packageName: string) => string,
): string {
  const t = rule.trigger;
  switch (t.type) {
    case 'appForeground':
      return `When ${
        t.packageName ? appLabel(t.packageName) : 'an app'
      } is open`;
    case 'timeOfDay':
      return `${formatMinute(t.startMinute ?? 0)}–${formatMinute(
        t.endMinute ?? 0,
      )}, ${formatDays(t.days)}`;
    case 'budsConnected':
      return 'Whenever the buds are connected';
    case 'batteryBelow':
      return `When a bud is below ${t.batteryPercent ?? 0}%`;
  }
}

export const TRIGGER_LABEL: Record<Rule['trigger']['type'], string> = {
  appForeground: 'App open',
  timeOfDay: 'Time',
  budsConnected: 'Always',
  batteryBelow: 'Low battery',
};
