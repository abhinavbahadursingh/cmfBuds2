/** Controls shared by the M2 screens. Owner: screens. */
import React, { useCallback, useState } from 'react';
import { Pressable, StyleSheet, Switch, Text, View } from 'react-native';
import { errorMessage } from '../native';
import { colors, radius, spacing, type } from './theme';

/**
 * Runs one buds write at a time. `busy` names the write in flight so its control can show it;
 * the screen shows the read-back value from the state event, never an optimistic one.
 */
export function useWrite(): {
  busy: string | null;
  error: string | null;
  run: (key: string, write: () => Promise<unknown>) => void;
  clearError: () => void;
} {
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const run = useCallback(
    (key: string, write: () => Promise<unknown>) => {
      if (busy) {
        return;
      }
      setError(null);
      setBusy(key);
      write()
        .catch(e => setError(errorMessage(e)))
        .finally(() => setBusy(null));
    },
    [busy],
  );
  return { busy, error, run, clearError: () => setError(null) };
}

/** Row of mutually exclusive options. */
export function Segmented<T extends string | number>({
  options,
  value,
  label,
  onChange,
  pending,
  disabled,
  wrap,
}: {
  options: readonly T[];
  value: T | null;
  label: (option: T) => string;
  onChange: (option: T) => void;
  pending?: T | null;
  disabled?: boolean;
  /** Wrap onto several lines (chips) instead of sharing one row. */
  wrap?: boolean;
}) {
  return (
    <View
      style={[styles.segmented, wrap && styles.segmentedWrap]}
      accessibilityRole="radiogroup"
    >
      {options.map(option => {
        const selected = option === value;
        return (
          <Pressable
            key={String(option)}
            accessibilityRole="radio"
            accessibilityLabel={label(option)}
            accessibilityState={{
              selected,
              disabled,
              busy: pending === option,
            }}
            disabled={disabled}
            onPress={() => onChange(option)}
            style={[
              styles.segment,
              wrap ? styles.chip : styles.segmentFill,
              selected && styles.segmentSelected,
              pending === option && styles.segmentPending,
              disabled && styles.dim,
            ]}
          >
            <Text
              style={[styles.segmentText, selected && styles.segmentTextOn]}
            >
              {label(option)}
            </Text>
          </Pressable>
        );
      })}
    </View>
  );
}

export function ToggleRow({
  label,
  detail,
  value,
  onChange,
  busy,
  disabled,
}: {
  label: string;
  detail?: string;
  value: boolean | null;
  onChange: (next: boolean) => void;
  busy?: boolean;
  disabled?: boolean;
}) {
  return (
    <View style={styles.toggleRow}>
      <View style={styles.toggleText}>
        <Text style={type.heading}>{label}</Text>
        {detail ? <Text style={type.caption}>{detail}</Text> : null}
      </View>
      <Switch
        accessibilityLabel={label}
        value={value ?? false}
        disabled={disabled || busy || value === null}
        onValueChange={onChange}
        trackColor={{ true: colors.accent, false: colors.border }}
        thumbColor={colors.text}
      />
    </View>
  );
}

/** − value + in whole steps. */
export function Stepper({
  label,
  value,
  min,
  max,
  unit,
  onChange,
  disabled,
}: {
  label: string;
  value: number;
  min: number;
  max: number;
  unit?: string;
  onChange: (next: number) => void;
  disabled?: boolean;
}) {
  const shown = `${value > 0 ? '+' : ''}${value}${unit ? ` ${unit}` : ''}`;
  return (
    <View style={styles.stepper}>
      <Text style={[type.body, styles.stepperLabel]}>{label}</Text>
      <StepButton
        label="−"
        a11y={`${label} down`}
        disabled={disabled || value <= min}
        onPress={() => onChange(Math.max(min, value - 1))}
      />
      <Text style={styles.stepperValue}>{shown}</Text>
      <StepButton
        label="+"
        a11y={`${label} up`}
        disabled={disabled || value >= max}
        onPress={() => onChange(Math.min(max, value + 1))}
      />
    </View>
  );
}

function StepButton({
  label,
  a11y,
  disabled,
  onPress,
}: {
  label: string;
  a11y: string;
  disabled?: boolean;
  onPress: () => void;
}) {
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={a11y}
      disabled={disabled}
      onPress={onPress}
      style={[styles.stepButton, disabled && styles.dim]}
    >
      <Text style={styles.stepButtonText}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  segmented: {
    flexDirection: 'row',
    backgroundColor: colors.surface,
    borderRadius: radius.lg,
    padding: spacing.xs,
    gap: spacing.xs,
  },
  segmentedWrap: {
    flexWrap: 'wrap',
    backgroundColor: 'transparent',
    padding: 0,
    gap: spacing.sm,
  },
  segment: {
    minHeight: 48,
    borderRadius: radius.md,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: spacing.md,
  },
  segmentFill: { flex: 1 },
  chip: {
    backgroundColor: colors.surface,
    borderRadius: radius.pill,
    paddingHorizontal: spacing.lg,
  },
  segmentSelected: { backgroundColor: colors.accent },
  segmentPending: { borderWidth: 2, borderColor: colors.accent },
  segmentText: { color: colors.text, fontWeight: '600', textAlign: 'center' },
  segmentTextOn: { color: colors.accentText },
  dim: { opacity: 0.4 },
  toggleRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    minHeight: 48,
  },
  toggleText: { flex: 1, gap: 2 },
  stepper: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.md,
    minHeight: 48,
  },
  stepperLabel: { flex: 1 },
  stepperValue: {
    ...type.heading,
    minWidth: 64,
    textAlign: 'center',
    fontVariant: ['tabular-nums'],
  },
  stepButton: {
    width: 48,
    height: 48,
    borderRadius: radius.pill,
    backgroundColor: colors.surfaceRaised,
    borderWidth: 1,
    borderColor: colors.border,
    alignItems: 'center',
    justifyContent: 'center',
  },
  stepButtonText: { color: colors.text, fontSize: 22, fontWeight: '600' },
});
