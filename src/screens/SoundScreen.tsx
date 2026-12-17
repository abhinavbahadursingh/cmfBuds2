/**
 * Sound: EQ presets, custom EQ with three gains (-6..+6 dB), bass level 1..5, low lag.
 * Unlimited named custom EQs saved on the phone; the buds hold one, so applying writes it.
 *
 * Owner: screens (M2). Every control shows the value read back from the buds (state event);
 * the custom EQ draft is the only local value, and it is not saved until "Save".
 */
import React, { useEffect, useState } from 'react';
import { StyleSheet, Text, TextInput, View } from 'react-native';
import BudDeck, {
  BASS_LEVEL_MAX,
  BASS_LEVEL_MIN,
  EQ_GAIN_MAX,
  EQ_GAIN_MIN,
  EQ_PRESETS,
  EQ_PRESET_LABEL,
  errorMessage,
  isNotImplemented,
  useBudState,
  useCustomEqs,
  type EqBands,
} from '../native';
import { ConnectionPanel } from '../ui/ConnectionPanel';
import {
  Button,
  Card,
  ErrorText,
  Screen,
  SectionTitle,
} from '../ui/components';
import { Segmented, Stepper, ToggleRow, useWrite } from '../ui/controls';
import { colors, radius, spacing, type } from '../ui/theme';

const BASS_LEVELS = Array.from(
  { length: BASS_LEVEL_MAX - BASS_LEVEL_MIN + 1 },
  (_, i) => BASS_LEVEL_MIN + i,
);

const FLAT: EqBands = { bass: 0, mid: 0, treble: 0 };

const sameBands = (a: EqBands | null, b: EqBands) =>
  a !== null && a.bass === b.bass && a.mid === b.mid && a.treble === b.treble;

export default function SoundScreen() {
  const state = useBudState();
  const write = useWrite();
  const saved = useCustomEqs();
  const [draft, setDraft] = useState<EqBands>(FLAT);
  const [name, setName] = useState('');
  const [listError, setListError] = useState<string | null>(null);

  // Start the draft from the curve the buds hold, and follow it when it changes.
  const budsCurve = state?.customEq ?? null;
  useEffect(() => {
    if (budsCurve) {
      setDraft({
        bass: Math.round(budsCurve.bass),
        mid: Math.round(budsCurve.mid),
        treble: Math.round(budsCurve.treble),
      });
    }
  }, [budsCurve]);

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

  const bass = state.bassBoost;
  const storeMissing = isNotImplemented(saved.error);

  const saveDraft = () => {
    const trimmed = name.trim();
    if (!trimmed) {
      setListError('Give the EQ a name first.');
      return;
    }
    setListError(null);
    BudDeck.createCustomEq({ name: trimmed, bands: draft })
      .then(() => setName(''))
      .catch(e => setListError(errorMessage(e)));
  };

  return (
    <Screen>
      <SectionTitle>EQ preset</SectionTitle>
      <Segmented
        wrap
        options={EQ_PRESETS}
        value={state.eqPreset}
        label={p => EQ_PRESET_LABEL[p]}
        pending={
          write.busy?.startsWith('preset:')
            ? (write.busy.slice(7) as (typeof EQ_PRESETS)[number])
            : null
        }
        onChange={p => write.run(`preset:${p}`, () => BudDeck.setEqPreset(p))}
      />

      <SectionTitle>Custom EQ</SectionTitle>
      <Card>
        <Stepper
          label="Bass"
          unit="dB"
          value={draft.bass}
          min={EQ_GAIN_MIN}
          max={EQ_GAIN_MAX}
          onChange={v => setDraft({ ...draft, bass: v })}
        />
        <Stepper
          label="Mid"
          unit="dB"
          value={draft.mid}
          min={EQ_GAIN_MIN}
          max={EQ_GAIN_MAX}
          onChange={v => setDraft({ ...draft, mid: v })}
        />
        <Stepper
          label="Treble"
          unit="dB"
          value={draft.treble}
          min={EQ_GAIN_MIN}
          max={EQ_GAIN_MAX}
          onChange={v => setDraft({ ...draft, treble: v })}
        />
        <Text style={type.caption}>
          {sameBands(budsCurve, draft)
            ? state.eqPreset === 'custom'
              ? 'This curve is on the buds and playing.'
              : 'This curve is on the buds. Apply to switch to it.'
            : 'Changed. Apply to write it to the buds.'}
        </Text>
        <View style={styles.buttons}>
          <Button
            label="Apply"
            busy={write.busy === 'curve'}
            onPress={() => write.run('curve', () => BudDeck.setCustomEq(draft))}
          />
          <Button
            kind="secondary"
            label="Flat"
            onPress={() => setDraft(FLAT)}
          />
        </View>
      </Card>

      <SectionTitle>Saved EQs</SectionTitle>
      <Card>
        {storeMissing ? (
          <Text style={type.caption}>
            Saving EQs on the phone arrives with the modes milestone (M4).
          </Text>
        ) : (
          <>
            {saved.items.length === 0 ? (
              <Text style={type.caption}>No saved EQs yet.</Text>
            ) : null}
            {saved.items.map(eq => (
              <View key={eq.id} style={styles.savedRow}>
                <View style={styles.savedText}>
                  <Text style={type.heading}>{eq.name}</Text>
                  <Text style={type.caption}>
                    Bass {eq.bands.bass}, mid {eq.bands.mid}, treble{' '}
                    {eq.bands.treble} dB
                  </Text>
                </View>
                <Button
                  kind="secondary"
                  label="Apply"
                  busy={write.busy === `eq:${eq.id}`}
                  onPress={() =>
                    write.run(`eq:${eq.id}`, () => BudDeck.applyCustomEq(eq.id))
                  }
                />
                <Button
                  kind="secondary"
                  label="Delete"
                  onPress={() =>
                    BudDeck.deleteCustomEq(eq.id).catch(e =>
                      setListError(errorMessage(e)),
                    )
                  }
                />
              </View>
            ))}
            <View style={styles.saveRow}>
              <TextInput
                value={name}
                onChangeText={setName}
                placeholder="Name for the curve above"
                placeholderTextColor={colors.textMuted}
                style={styles.input}
              />
              <Button kind="secondary" label="Save" onPress={saveDraft} />
            </View>
          </>
        )}
        <ErrorText message={listError} />
      </Card>

      <SectionTitle>Bass boost</SectionTitle>
      <Card>
        <ToggleRow
          label="Bass boost"
          value={bass ? bass.enabled : null}
          busy={write.busy === 'bass'}
          onChange={on =>
            write.run('bass', () =>
              BudDeck.setBassBoost(on, bass?.level ?? BASS_LEVEL_MIN),
            )
          }
        />
        <Segmented
          options={BASS_LEVELS}
          value={bass?.enabled ? bass.level : null}
          label={l => String(l)}
          disabled={!bass?.enabled}
          onChange={l => write.run('bass', () => BudDeck.setBassBoost(true, l))}
        />
      </Card>

      <SectionTitle>Latency</SectionTitle>
      <Card>
        <ToggleRow
          label="Low lag mode"
          detail="Less audio delay for games and video."
          value={state.lowLag}
          busy={write.busy === 'lowLag'}
          onChange={on => write.run('lowLag', () => BudDeck.setLowLag(on))}
        />
      </Card>

      <ErrorText message={write.error} />

      <Card>
        <Text style={type.caption}>
          Puts back the EQ preset and custom curve the buds had when BudDeck
          first connected.
        </Text>
        <Button
          kind="secondary"
          label="Restore original EQ"
          busy={write.busy === 'restore'}
          disabled={!state.hasOriginalBackup}
          onPress={() =>
            write.run('restore', () => BudDeck.restoreOriginalEq())
          }
        />
      </Card>
    </Screen>
  );
}

const styles = StyleSheet.create({
  buttons: { flexDirection: 'row', gap: spacing.sm, marginTop: spacing.sm },
  savedRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.sm,
    paddingVertical: spacing.xs,
  },
  savedText: { flex: 1, gap: 2 },
  saveRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.sm,
    marginTop: spacing.sm,
  },
  input: {
    flex: 1,
    minHeight: 48,
    borderRadius: radius.md,
    borderWidth: 1,
    borderColor: colors.border,
    backgroundColor: colors.surfaceRaised,
    color: colors.text,
    paddingHorizontal: spacing.md,
  },
});
