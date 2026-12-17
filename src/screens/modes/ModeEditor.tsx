/**
 * Edit one mode: noise, EQ (preset or a saved custom EQ), bass, low lag and all 8 gesture
 * slots. Saving stores it on the phone only; Apply writes it to the buds.
 * Owner: modes and rules.
 */
import React, { useState } from 'react';
import { Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import BudDeck, {
  BASS_LEVEL_MAX,
  BASS_LEVEL_MIN,
  EQ_PRESETS,
  EQ_PRESET_LABEL,
  GESTURES,
  GESTURE_ACTION_LABEL,
  GESTURE_LABEL,
  NOISE_MODES,
  NOISE_MODE_LABEL,
  OFFICIAL_ACTIONS,
  errorMessage,
  type CustomEq,
  type Ear,
  type Gesture,
  type GestureAction,
  type Mode,
  type ModeInput,
} from '../../native';
import {
  Button,
  Card,
  ErrorText,
  Screen,
  SectionTitle,
} from '../../ui/components';
import { Segmented, ToggleRow } from '../../ui/controls';
import { colors, radius, spacing, type } from '../../ui/theme';

const BASS_LEVELS = Array.from(
  { length: BASS_LEVEL_MAX - BASS_LEVEL_MIN + 1 },
  (_, i) => BASS_LEVEL_MIN + i,
);
const EARS: readonly Ear[] = ['left', 'right'];

export function toInput(mode: Mode): ModeInput {
  return {
    name: mode.name,
    noiseMode: mode.noiseMode,
    eqPreset: mode.eqPreset,
    customEqId: mode.customEqId,
    bassBoost: mode.bassBoost,
    lowLag: mode.lowLag,
    gestures: mode.gestures,
  };
}

export default function ModeEditor({
  mode,
  eqs,
  onDone,
}: {
  mode: Mode;
  eqs: CustomEq[];
  onDone: () => void;
}) {
  const [draft, setDraft] = useState<ModeInput>(() => toInput(mode));
  const [ear, setEar] = useState<Ear>('left');
  const [open, setOpen] = useState<Gesture | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const set = (patch: Partial<ModeInput>) => setDraft({ ...draft, ...patch });

  const actionOf = (gesture: Gesture): GestureAction =>
    draft.gestures.find(s => s.ear === ear && s.gesture === gesture)?.action ??
    'none';

  const setAction = (gesture: Gesture, action: GestureAction) =>
    set({
      gestures: draft.gestures.map(s =>
        s.ear === ear && s.gesture === gesture ? { ...s, action } : s,
      ),
    });

  const save = () => {
    if (draft.eqPreset === 'custom' && !draft.customEqId) {
      setError('Pick which saved custom EQ this mode uses.');
      return;
    }
    setError(null);
    setSaving(true);
    BudDeck.updateMode(mode.id, { ...draft, name: draft.name.trim() })
      .then(onDone)
      .catch(e => setError(errorMessage(e)))
      .finally(() => setSaving(false));
  };

  return (
    <Screen>
      <SectionTitle>Name</SectionTitle>
      <TextInput
        value={draft.name}
        onChangeText={name => set({ name })}
        placeholder="Mode name"
        placeholderTextColor={colors.textMuted}
        style={styles.input}
      />

      <SectionTitle>Noise control</SectionTitle>
      <Segmented
        options={NOISE_MODES}
        value={draft.noiseMode}
        label={m => NOISE_MODE_LABEL[m]}
        onChange={noiseMode => set({ noiseMode })}
      />

      <SectionTitle>EQ</SectionTitle>
      <Segmented
        wrap
        options={EQ_PRESETS}
        value={draft.eqPreset}
        label={p => EQ_PRESET_LABEL[p]}
        onChange={eqPreset => set({ eqPreset })}
      />
      {draft.eqPreset === 'custom' ? (
        eqs.length === 0 ? (
          <Text style={type.caption}>
            Save a custom EQ on the Sound tab first, then pick it here.
          </Text>
        ) : (
          <Segmented
            wrap
            options={eqs.map(e => e.id)}
            value={draft.customEqId}
            label={id => eqs.find(e => e.id === id)?.name ?? id}
            onChange={customEqId => set({ customEqId })}
          />
        )
      ) : null}

      <SectionTitle>Sound</SectionTitle>
      <Card>
        <ToggleRow
          label="Bass boost"
          value={draft.bassBoost.enabled}
          onChange={enabled =>
            set({ bassBoost: { ...draft.bassBoost, enabled } })
          }
        />
        <Segmented
          options={BASS_LEVELS}
          value={draft.bassBoost.enabled ? draft.bassBoost.level : null}
          label={l => String(l)}
          disabled={!draft.bassBoost.enabled}
          onChange={level => set({ bassBoost: { enabled: true, level } })}
        />
        <ToggleRow
          label="Low lag"
          value={draft.lowLag}
          onChange={lowLag => set({ lowLag })}
        />
      </Card>

      <SectionTitle>Gestures</SectionTitle>
      <Segmented
        options={EARS}
        value={ear}
        label={e => (e === 'left' ? 'Left bud' : 'Right bud')}
        onChange={e => {
          setEar(e);
          setOpen(null);
        }}
      />
      <Card>
        {GESTURES.map((gesture, i) => {
          const action = actionOf(gesture);
          const expanded = open === gesture;
          // Keep an unofficial action that is already saved selectable.
          const options = OFFICIAL_ACTIONS[gesture].includes(action)
            ? OFFICIAL_ACTIONS[gesture]
            : [...OFFICIAL_ACTIONS[gesture], action];
          return (
            <View key={gesture} style={i > 0 && styles.divider}>
              <Pressable
                accessibilityRole="button"
                accessibilityState={{ expanded }}
                onPress={() => setOpen(expanded ? null : gesture)}
                style={styles.row}
              >
                <Text style={[type.heading, styles.rowLabel]}>
                  {GESTURE_LABEL[gesture]}
                </Text>
                <Text style={styles.rowValue}>
                  {GESTURE_ACTION_LABEL[action]}
                </Text>
              </Pressable>
              {expanded ? (
                <View style={styles.picker}>
                  {options.map(a => (
                    <Pressable
                      key={a}
                      accessibilityRole="radio"
                      accessibilityState={{ selected: a === action }}
                      onPress={() => {
                        setAction(gesture, a);
                        setOpen(null);
                      }}
                      style={[
                        styles.option,
                        a === action && styles.optionSelected,
                      ]}
                    >
                      <Text
                        style={[
                          type.body,
                          a === action && styles.optionTextSelected,
                        ]}
                      >
                        {GESTURE_ACTION_LABEL[a]}
                      </Text>
                    </Pressable>
                  ))}
                </View>
              ) : null}
            </View>
          );
        })}
      </Card>

      <ErrorText message={error} />
      <View style={styles.buttons}>
        <Button label="Save" busy={saving} onPress={save} />
        <Button kind="secondary" label="Cancel" onPress={onDone} />
      </View>
      <Button
        kind="danger"
        label="Delete mode"
        onPress={() =>
          BudDeck.deleteMode(mode.id)
            .then(onDone)
            .catch(e => setError(errorMessage(e)))
        }
      />
    </Screen>
  );
}

const styles = StyleSheet.create({
  input: {
    minHeight: 48,
    borderRadius: radius.md,
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.surfaceRaised,
    color: colors.text,
    paddingHorizontal: spacing.md,
    fontSize: 16,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.sm,
    minHeight: 52,
  },
  rowLabel: { flex: 1 },
  rowValue: { ...type.body, color: colors.textMuted, flexShrink: 1 },
  divider: { borderTopWidth: 1, borderTopColor: colors.border },
  picker: { gap: spacing.xs, paddingBottom: spacing.md },
  option: {
    minHeight: 44,
    borderRadius: radius.md,
    backgroundColor: colors.surfaceRaised,
    paddingHorizontal: spacing.md,
    justifyContent: 'center',
  },
  optionSelected: { backgroundColor: colors.accent },
  optionTextSelected: { color: colors.accentText },
  buttons: { flexDirection: 'row', gap: spacing.sm },
});
