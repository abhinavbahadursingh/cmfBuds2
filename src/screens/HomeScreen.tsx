/**
 * Home: battery, three-way noise switch, mode chips, bass and low lag toggles.
 * Owner: screens. M1 built: battery + noise. Mode chips (M4) and toggles (M2) show their
 * NOT_IMPLEMENTED state until those milestones land.
 */
import React, { useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import BudDeck, {
  ANC_LEVEL_LABEL,
  ANC_LEVELS,
  NOISE_MODE_LABEL,
  NOISE_MODES,
  errorMessage,
  useBudState,
  type AncLevel,
  type BatteryLevel,
  type NoiseMode,
} from '../native';
import { ConnectionPanel } from '../ui/ConnectionPanel';
import {
  Button,
  Card,
  ErrorText,
  Screen,
  SectionTitle,
} from '../ui/components';
import { colors, radius, spacing, type } from '../ui/theme';

function BatteryCell({
  label,
  level,
}: {
  label: string;
  level: BatteryLevel | null;
}) {
  return (
    <View
      style={styles.batteryCell}
      accessible
      accessibilityLabel={`${label} battery ${
        level ? level.percent + ' percent' : 'unknown'
      }`}
    >
      <Text style={type.caption}>{label}</Text>
      <Text style={styles.batteryValue}>
        {level ? `${level.percent}%` : '–'}
      </Text>
      <Text style={type.caption}>{level?.charging ? 'Charging' : ' '}</Text>
    </View>
  );
}

/** Noise cancelling strength. Shown only while noise cancelling is on. */
function AncLevelPicker({
  value,
  onChange,
  pending,
}: {
  value: AncLevel | null;
  onChange: (level: AncLevel) => void;
  pending: AncLevel | null;
}) {
  return (
    <View style={styles.levelRow} accessibilityRole="radiogroup">
      {ANC_LEVELS.map(level => {
        const selected = value === level;
        return (
          <Pressable
            key={level}
            accessibilityRole="radio"
            accessibilityLabel={`Noise cancelling ${ANC_LEVEL_LABEL[level]}`}
            accessibilityState={{ selected, busy: pending === level }}
            onPress={() => onChange(level)}
            style={[
              styles.levelOption,
              selected && styles.noiseSelected,
              pending === level && styles.noisePending,
            ]}
          >
            <Text
              style={[styles.levelText, selected && styles.noiseTextSelected]}
            >
              {ANC_LEVEL_LABEL[level]}
            </Text>
          </Pressable>
        );
      })}
    </View>
  );
}

function NoiseSwitch({
  value,
  onChange,
  pending,
}: {
  value: NoiseMode | null;
  onChange: (mode: NoiseMode) => void;
  pending: NoiseMode | null;
}) {
  return (
    <View style={styles.noiseRow} accessibilityRole="radiogroup">
      {NOISE_MODES.map(mode => {
        const selected = value === mode;
        return (
          <Pressable
            key={mode}
            accessibilityRole="radio"
            accessibilityState={{ selected, busy: pending === mode }}
            onPress={() => onChange(mode)}
            style={[
              styles.noiseOption,
              selected && styles.noiseSelected,
              pending === mode && styles.noisePending,
            ]}
          >
            <Text
              style={[styles.noiseText, selected && styles.noiseTextSelected]}
            >
              {NOISE_MODE_LABEL[mode]}
            </Text>
          </Pressable>
        );
      })}
    </View>
  );
}

export default function HomeScreen() {
  const state = useBudState();
  const [pending, setPending] = useState<NoiseMode | null>(null);
  const [pendingLevel, setPendingLevel] = useState<AncLevel | null>(null);
  const [error, setError] = useState<string | null>(null);

  if (!state) {
    return <Screen>{null}</Screen>;
  }

  if (state.connection !== 'connected') {
    return (
      <Screen>
        <ConnectionPanel state={state} />
      </Screen>
    );
  }

  const setNoise = async (mode: NoiseMode) => {
    if (pending) {
      return;
    }
    setError(null);
    setPending(mode);
    try {
      await BudDeck.setNoiseMode(mode); // resolves with the read-back value; state event updates the UI
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setPending(null);
    }
  };

  const setLevel = async (level: AncLevel) => {
    if (pending || pendingLevel) {
      return;
    }
    setError(null);
    setPendingLevel(level);
    try {
      await BudDeck.setAncLevel(level);
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setPendingLevel(null);
    }
  };

  return (
    <Screen>
      <Card>
        <View style={styles.headerRow}>
          <Text style={type.title}>{state.deviceName ?? 'Buds'}</Text>
          <Button
            kind="secondary"
            label="Refresh"
            onPress={() =>
              BudDeck.refreshBattery().catch(e => setError(errorMessage(e)))
            }
          />
        </View>
        <View style={styles.batteryRow}>
          <BatteryCell label="Left" level={state.battery.left} />
          <BatteryCell label="Right" level={state.battery.right} />
          <BatteryCell label="Case" level={state.battery.case} />
        </View>
      </Card>

      <SectionTitle>Noise control</SectionTitle>
      <NoiseSwitch
        value={state.noiseMode}
        onChange={setNoise}
        pending={pending}
      />
      {state.noiseMode === 'anc' ? (
        <AncLevelPicker
          value={state.ancLevel}
          onChange={setLevel}
          pending={pendingLevel}
        />
      ) : null}
      <ErrorText message={error} />

      <SectionTitle>Modes</SectionTitle>
      <Card>
        <Text style={type.caption}>Mode chips arrive with M4.</Text>
      </Card>

      <SectionTitle>Sound</SectionTitle>
      <Card>
        <Text style={type.caption}>
          Bass boost and low lag toggles arrive with M2.
        </Text>
      </Card>
    </Screen>
  );
}

const styles = StyleSheet.create({
  headerRow: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
  },
  batteryRow: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    marginTop: spacing.md,
  },
  batteryCell: { flex: 1, alignItems: 'center', gap: spacing.xs },
  batteryValue: { fontSize: 28, fontWeight: '700', color: colors.text },
  noiseRow: {
    flexDirection: 'row',
    backgroundColor: colors.surface,
    borderRadius: radius.lg,
    padding: spacing.xs,
    gap: spacing.xs,
  },
  noiseOption: {
    flex: 1,
    minHeight: 72,
    borderRadius: radius.md,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: spacing.sm,
  },
  noiseSelected: { backgroundColor: colors.accent },
  noisePending: { borderWidth: 2, borderColor: colors.accent },
  noiseText: { color: colors.text, fontWeight: '600', textAlign: 'center' },
  noiseTextSelected: { color: colors.accentText },
  levelRow: {
    flexDirection: 'row',
    backgroundColor: colors.surface,
    borderRadius: radius.lg,
    padding: spacing.xs,
    gap: spacing.xs,
  },
  levelOption: {
    flex: 1,
    minHeight: 48,
    borderRadius: radius.md,
    alignItems: 'center',
    justifyContent: 'center',
  },
  levelText: { color: colors.text, fontSize: 14, textAlign: 'center' },
});
