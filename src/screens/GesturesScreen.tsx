/**
 * Gestures: left/right tabs, four rows each, every row opens an action picker.
 * "Copy to other ear" and "Reset" buttons. Experimental switch for combinations outside
 * OFFICIAL_ACTIONS (write, read back, restore on mismatch: Kotlin does this).
 * No single-tap row: there is no known slot for it.
 *
 * Owner: screens (M2). Rows show the table read back from the buds.
 */
import React, { useState } from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import BudDeck, {
  ALL_GESTURE_ACTIONS,
  GESTURES,
  GESTURE_ACTION_LABEL,
  GESTURE_LABEL,
  OFFICIAL_ACTIONS,
  useBudState,
  type Ear,
  type Gesture,
  type GestureAction,
} from '../native';
import { ConnectionPanel } from '../ui/ConnectionPanel';
import {
  Button,
  Card,
  ErrorText,
  Screen,
  SectionTitle,
} from '../ui/components';
import { Segmented, ToggleRow, useWrite } from '../ui/controls';
import { colors, radius, spacing, type } from '../ui/theme';

const EARS: readonly Ear[] = ['left', 'right'];
const EAR_LABEL: Record<Ear, string> = { left: 'Left bud', right: 'Right bud' };

function ActionPicker({
  gesture,
  current,
  experimental,
  pending,
  onPick,
}: {
  gesture: Gesture;
  current: GestureAction | null;
  experimental: boolean;
  pending: GestureAction | null;
  onPick: (action: GestureAction) => void;
}) {
  const official = OFFICIAL_ACTIONS[gesture];
  const extra = experimental
    ? ALL_GESTURE_ACTIONS.filter(a => !official.includes(a))
    : [];
  const option = (action: GestureAction, isExtra: boolean) => {
    const selected = action === current;
    return (
      <Pressable
        key={action}
        accessibilityRole="radio"
        accessibilityState={{ selected, busy: pending === action }}
        onPress={() => onPick(action)}
        style={[
          styles.option,
          selected && styles.optionSelected,
          pending === action && styles.optionPending,
        ]}
      >
        <Text style={[type.body, selected && styles.optionTextSelected]}>
          {GESTURE_ACTION_LABEL[action]}
        </Text>
        {isExtra ? (
          <Text style={[type.caption, selected && styles.optionTextSelected]}>
            Experimental
          </Text>
        ) : null}
      </Pressable>
    );
  };
  return (
    <View style={styles.picker} accessibilityRole="radiogroup">
      {official.map(a => option(a, false))}
      {extra.map(a => option(a, true))}
    </View>
  );
}

export default function GesturesScreen() {
  const state = useBudState();
  const write = useWrite();
  const [ear, setEar] = useState<Ear>('left');
  const [open, setOpen] = useState<Gesture | null>(null);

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

  const actionOf = (gesture: Gesture): GestureAction | null =>
    state.gestures.find(s => s.ear === ear && s.gesture === gesture)?.action ??
    null;
  const other: Ear = ear === 'left' ? 'right' : 'left';

  return (
    <Screen>
      <Segmented
        options={EARS}
        value={ear}
        label={e => EAR_LABEL[e]}
        onChange={e => {
          setEar(e);
          setOpen(null);
        }}
      />

      <Card>
        {GESTURES.map((gesture, i) => {
          const action = actionOf(gesture);
          const expanded = open === gesture;
          const pendingKey = `${ear}:${gesture}:`;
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
                  {action ? GESTURE_ACTION_LABEL[action] : 'Unknown'}
                </Text>
                <Text style={styles.chevron}>{expanded ? '▴' : '▾'}</Text>
              </Pressable>
              {expanded ? (
                <ActionPicker
                  gesture={gesture}
                  current={action}
                  experimental={state.experimentalGestures}
                  pending={
                    write.busy?.startsWith(pendingKey)
                      ? (write.busy.slice(pendingKey.length) as GestureAction)
                      : null
                  }
                  onPick={a =>
                    write.run(`${pendingKey}${a}`, () =>
                      BudDeck.setGesture(ear, gesture, a),
                    )
                  }
                />
              ) : null}
            </View>
          );
        })}
      </Card>

      <ErrorText message={write.error} />

      <View style={styles.buttons}>
        <Button
          kind="secondary"
          label={`Copy to ${other} bud`}
          busy={write.busy === 'copy'}
          onPress={() =>
            write.run('copy', () => BudDeck.copyGesturesToOtherEar(ear))
          }
        />
        <Button
          kind="secondary"
          label="Reset both buds"
          busy={write.busy === 'reset'}
          onPress={() => write.run('reset', () => BudDeck.resetGestures())}
        />
      </View>
      <Text style={type.caption}>
        Reset puts back the gestures your buds had when BudDeck first connected.
      </Text>

      <SectionTitle>Experimental</SectionTitle>
      <Card>
        <ToggleRow
          label="Show unofficial actions"
          detail="Lets you try any action on any gesture, such as volume on triple tap. If the buds don't keep it, the old action is put back."
          value={state.experimentalGestures}
          busy={write.busy === 'experimental'}
          onChange={on =>
            write.run('experimental', () => BudDeck.setExperimentalGestures(on))
          }
        />
      </Card>
    </Screen>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.sm,
    minHeight: 56,
  },
  rowLabel: { flex: 1 },
  rowValue: { ...type.body, color: colors.textMuted, flexShrink: 1 },
  chevron: { color: colors.textMuted, fontSize: 14, width: 16 },
  divider: { borderTopWidth: 1, borderTopColor: colors.border },
  picker: { gap: spacing.xs, paddingBottom: spacing.md },
  option: {
    minHeight: 48,
    borderRadius: radius.md,
    backgroundColor: colors.surfaceRaised,
    paddingHorizontal: spacing.md,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  optionSelected: { backgroundColor: colors.accent },
  optionPending: { borderWidth: 2, borderColor: colors.accent },
  optionTextSelected: { color: colors.accentText },
  buttons: { flexDirection: 'row', flexWrap: 'wrap', gap: spacing.sm },
});
