/**
 * Home: battery, three-way noise switch, mode chips, bass and low lag toggles.
 * Owner: screens. Built: battery, noise, mode chips (M4), bass and low lag toggles (M2).
 */
import React, { useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import BudDeck, {
  NOISE_MODE_LABEL,
  NOISE_MODES,
  errorMessage,
  useBudState,
  useModes,
  type BatteryLevel,
  type NoiseMode,
} from '../native';
import { ConnectionPanel } from '../ui/ConnectionPanel';
import { Segmented, ToggleRow, useWrite } from '../ui/controls';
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
  const [error, setError] = useState<string | null>(null);
  const sound = useWrite();
  const modes = useModes();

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
      <ErrorText message={error} />

      <SectionTitle>Modes</SectionTitle>
      {modes.items.length > 0 ? (
        <Segmented
          wrap
          options={modes.items.map(m => m.id)}
          value={state.activeModeId}
          label={id => modes.items.find(m => m.id === id)?.name ?? id}
          pending={sound.busy?.startsWith('mode:') ? sound.busy.slice(5) : null}
          onChange={id => sound.run(`mode:${id}`, () => BudDeck.applyMode(id))}
        />
      ) : (
        <Text style={type.caption}>
          No modes yet. Create one on the Modes tab.
        </Text>
      )}

      <SectionTitle>Sound</SectionTitle>
      <Card>
        <ToggleRow
          label="Bass boost"
          detail={
            state.bassBoost?.enabled
              ? `Level ${state.bassBoost.level}. Change it on the Sound tab.`
              : undefined
          }
          value={state.bassBoost ? state.bassBoost.enabled : null}
          busy={sound.busy === 'bass'}
          onChange={on =>
            sound.run('bass', () =>
              BudDeck.setBassBoost(on, state.bassBoost?.level ?? 1),
            )
          }
        />
        <ToggleRow
          label="Low lag"
          value={state.lowLag}
          busy={sound.busy === 'lowLag'}
          onChange={on => sound.run('lowLag', () => BudDeck.setLowLag(on))}
        />
        <ErrorText message={sound.error} />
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
});
