/**
 * Modes and rules.
 *  - Modes (M4): list, apply, edit (noise, EQ, bass, low lag, all 8 gesture slots), create from
 *    current, delete. Four editable examples ship: Commute, Office, Gaming, Calls.
 *  - Rules (M5): "When X, apply mode Y", ordered top to bottom, first match wins; pause switch.
 *    Usage access is asked for only when an app rule is added (RuleEditor).
 *
 * Owner: modes and rules. Kotlin stores everything; the lists come from useModes()/useRules()
 * and refresh on onDataChanged. Editors replace the list inline (no extra routes).
 */
import React, { useCallback, useEffect, useState } from 'react';
import { StyleSheet, Text, TextInput, View } from 'react-native';
import BudDeck, {
  errorMessage,
  useBudState,
  useCustomEqs,
  useModes,
  useRules,
  type InstalledApp,
  type Mode,
  type Rule,
} from '../../native';
import {
  Button,
  Card,
  ErrorText,
  Screen,
  SectionTitle,
} from '../../ui/components';
import { ToggleRow, useWrite } from '../../ui/controls';
import { colors, radius, spacing, type } from '../../ui/theme';
import ModeEditor from './ModeEditor';
import RuleEditor from './RuleEditor';
import { describeMode, describeTrigger } from './format';

type View_ =
  | { kind: 'list' }
  | { kind: 'mode'; mode: Mode }
  | { kind: 'rule'; rule: Rule | null };

export default function ModesRulesScreen() {
  const state = useBudState();
  const modes = useModes();
  const rules = useRules();
  const eqs = useCustomEqs();
  const write = useWrite();
  const [view, setView] = useState<View_>({ kind: 'list' });
  const [newName, setNewName] = useState('');
  const [apps, setApps] = useState<InstalledApp[]>([]);
  const [listError, setListError] = useState<string | null>(null);

  const hasAppRule = rules.items.some(r => r.trigger.type === 'appForeground');
  useEffect(() => {
    if (hasAppRule) {
      BudDeck.listInstalledApps()
        .then(setApps)
        .catch(() => {});
    }
  }, [hasAppRule]);
  const appLabel = useCallback(
    (pkg: string) => apps.find(a => a.packageName === pkg)?.label ?? pkg,
    [apps],
  );

  const back = () => setView({ kind: 'list' });
  if (view.kind === 'mode') {
    return <ModeEditor mode={view.mode} eqs={eqs.items} onDone={back} />;
  }
  if (view.kind === 'rule') {
    return <RuleEditor rule={view.rule} modes={modes.items} onDone={back} />;
  }

  const connected = state?.connection === 'connected';
  const activeId = state?.activeModeId ?? null;
  const loadError = modes.error ?? rules.error;

  const saveCurrent = () => {
    const name = newName.trim();
    if (!name) {
      setListError('Give the new mode a name first.');
      return;
    }
    setListError(null);
    BudDeck.createModeFromCurrent(name)
      .then(() => setNewName(''))
      .catch(e => setListError(errorMessage(e)));
  };

  const move = (index: number, by: -1 | 1) => {
    const ids = rules.items.map(r => r.id);
    const target = index + by;
    if (target < 0 || target >= ids.length) {
      return;
    }
    [ids[index], ids[target]] = [ids[target], ids[index]];
    BudDeck.reorderRules(ids).catch(e => setListError(errorMessage(e)));
  };

  const toggleRule = (rule: Rule, enabled: boolean) =>
    BudDeck.updateRule(rule.id, {
      name: rule.name,
      enabled,
      trigger: rule.trigger,
      modeId: rule.modeId,
    }).catch(e => setListError(errorMessage(e)));

  return (
    <Screen>
      {loadError ? <ErrorText message={errorMessage(loadError)} /> : null}

      <SectionTitle>Modes</SectionTitle>
      {modes.items.map(mode => {
        const active = mode.id === activeId;
        return (
          <Card key={mode.id} style={active ? styles.activeCard : undefined}>
            <View style={styles.titleRow}>
              <Text style={[type.heading, styles.flex]}>{mode.name}</Text>
              {active ? <Text style={styles.badge}>ON</Text> : null}
            </View>
            <Text style={type.caption}>{describeMode(mode, eqs.items)}</Text>
            <View style={styles.buttons}>
              <Button
                label={active ? 'Apply again' : 'Apply'}
                disabled={!connected}
                busy={write.busy === mode.id}
                onPress={() =>
                  write.run(mode.id, () => BudDeck.applyMode(mode.id))
                }
              />
              <Button
                kind="secondary"
                label="Edit"
                onPress={() => setView({ kind: 'mode', mode })}
              />
            </View>
          </Card>
        );
      })}
      {!connected ? (
        <Text style={type.caption}>Connect the buds to apply a mode.</Text>
      ) : null}
      <ErrorText message={write.error} />

      <Card>
        <Text style={type.body}>Save the buds' current settings as a mode</Text>
        <View style={styles.saveRow}>
          <TextInput
            value={newName}
            onChangeText={setNewName}
            placeholder="New mode name"
            placeholderTextColor={colors.textMuted}
            style={styles.input}
          />
          <Button
            kind="secondary"
            label="Save"
            disabled={!connected}
            onPress={saveCurrent}
          />
        </View>
      </Card>

      <SectionTitle>Automatic rules</SectionTitle>
      <Card>
        <Text style={type.caption}>
          Checked top to bottom; the first match applies its mode. Changing a
          setting yourself pauses rules until the buds reconnect.
        </Text>
        <ToggleRow
          label="Pause rules"
          detail={
            state?.rulesPaused
              ? 'Paused. Rules will not change anything.'
              : undefined
          }
          value={state?.rulesPaused ?? false}
          onChange={paused =>
            BudDeck.setRulesPaused(paused).catch(e =>
              setListError(errorMessage(e)),
            )
          }
        />
      </Card>

      {rules.items.map((rule, i) => {
        const mode = modes.items.find(m => m.id === rule.modeId);
        return (
          <Card key={rule.id}>
            <View style={styles.titleRow}>
              <Text style={styles.order}>{i + 1}</Text>
              <View style={styles.flex}>
                <Text style={type.heading}>{rule.name}</Text>
                <Text style={type.caption}>
                  {describeTrigger(rule, appLabel)} →{' '}
                  {mode ? mode.name : 'deleted mode'}
                </Text>
              </View>
            </View>
            <ToggleRow
              label="On"
              value={rule.enabled}
              onChange={on => toggleRule(rule, on)}
            />
            <View style={styles.buttons}>
              <Button
                kind="secondary"
                label="↑"
                disabled={i === 0}
                onPress={() => move(i, -1)}
              />
              <Button
                kind="secondary"
                label="↓"
                disabled={i === rules.items.length - 1}
                onPress={() => move(i, 1)}
              />
              <Button
                kind="secondary"
                label="Edit"
                onPress={() => setView({ kind: 'rule', rule })}
              />
            </View>
          </Card>
        );
      })}
      <Button
        label="Add rule"
        onPress={() => setView({ kind: 'rule', rule: null })}
      />
      <ErrorText message={listError} />
    </Screen>
  );
}

const styles = StyleSheet.create({
  flex: { flex: 1 },
  activeCard: { borderWidth: 2, borderColor: colors.accent },
  titleRow: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
  badge: {
    color: colors.accentText,
    backgroundColor: colors.accent,
    borderRadius: radius.pill,
    paddingHorizontal: spacing.sm,
    paddingVertical: 2,
    fontSize: 12,
    fontWeight: '700',
    overflow: 'hidden',
  },
  order: { ...type.heading, color: colors.textMuted, width: 20 },
  buttons: { flexDirection: 'row', flexWrap: 'wrap', gap: spacing.sm },
  saveRow: { flexDirection: 'row', alignItems: 'center', gap: spacing.sm },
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
