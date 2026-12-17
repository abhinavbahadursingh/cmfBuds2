/**
 * Create or edit a rule: "When X, apply mode Y". Kotlin validates (RuleMatcher.validate) and
 * the error is shown as is. Usage access is asked for only for app rules.
 * Owner: modes and rules.
 */
import React, { useEffect, useMemo, useState } from 'react';
import { Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import BudDeck, {
  errorMessage,
  type InstalledApp,
  type Mode,
  type Rule,
  type RuleInput,
  type RuleTriggerType,
} from '../../native';
import {
  Button,
  Card,
  ErrorText,
  Screen,
  SectionTitle,
} from '../../ui/components';
import { Segmented, Stepper, ToggleRow } from '../../ui/controls';
import { colors, radius, spacing, type } from '../../ui/theme';
import { DAY_SHORT, TRIGGER_LABEL, formatMinute } from './format';

const TRIGGERS: readonly RuleTriggerType[] = [
  'appForeground',
  'timeOfDay',
  'batteryBelow',
  'budsConnected',
];
const QUARTERS = [0, 15, 30, 45] as const;
const BATTERY_STEPS = [10, 15, 20, 30, 40, 50] as const;
const DAYS = [1, 2, 3, 4, 5, 6, 0];

const NEW_RULE = (modeId: string): RuleInput => ({
  name: '',
  enabled: true,
  modeId,
  trigger: {
    type: 'appForeground',
    packageName: null,
    startMinute: 18 * 60,
    endMinute: 23 * 60,
    days: [],
    batteryPercent: 20,
  },
});

function TimePicker({
  label,
  minute,
  onChange,
}: {
  label: string;
  minute: number;
  onChange: (minute: number) => void;
}) {
  const hour = Math.floor(minute / 60);
  const quarter = minute % 60;
  return (
    <View style={styles.time}>
      <Stepper
        label={`${label} ${formatMinute(minute)}`}
        value={hour}
        min={0}
        max={23}
        unit="h"
        onChange={h => onChange(h * 60 + quarter)}
      />
      <Segmented
        options={QUARTERS}
        value={
          (QUARTERS as readonly number[]).includes(quarter) ? quarter : null
        }
        label={q => `:${String(q).padStart(2, '0')}`}
        onChange={q => onChange(hour * 60 + q)}
      />
    </View>
  );
}

export default function RuleEditor({
  rule,
  modes,
  onDone,
}: {
  /** null = new rule. */
  rule: Rule | null;
  modes: Mode[];
  onDone: () => void;
}) {
  const [draft, setDraft] = useState<RuleInput>(() =>
    rule
      ? {
          name: rule.name,
          enabled: rule.enabled,
          modeId: rule.modeId,
          trigger: rule.trigger,
        }
      : NEW_RULE(modes[0]?.id ?? ''),
  );
  const [apps, setApps] = useState<InstalledApp[]>([]);
  const [query, setQuery] = useState('');
  const [usageAccess, setUsageAccess] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  const t = draft.trigger;
  const setTrigger = (patch: Partial<RuleInput['trigger']>) =>
    setDraft({ ...draft, trigger: { ...t, ...patch } });

  const isApp = t.type === 'appForeground';
  useEffect(() => {
    if (!isApp) {
      return;
    }
    BudDeck.listInstalledApps()
      .then(setApps)
      .catch(e => setError(errorMessage(e)));
    BudDeck.getPermissions()
      .then(p => setUsageAccess(p.usageAccess))
      .catch(() => {});
  }, [isApp]);

  const matches = useMemo(() => {
    const q = query.trim().toLowerCase();
    const list = q
      ? apps.filter(
          a =>
            a.label.toLowerCase().includes(q) ||
            a.packageName.toLowerCase().includes(q),
        )
      : apps;
    return list.slice(0, 30);
  }, [apps, query]);
  const chosenApp = apps.find(a => a.packageName === t.packageName);

  const save = () => {
    setError(null);
    setSaving(true);
    const name =
      draft.name.trim() ||
      (isApp && chosenApp ? chosenApp.label : TRIGGER_LABEL[t.type]);
    const input = { ...draft, name };
    const write = rule
      ? BudDeck.updateRule(rule.id, input)
      : BudDeck.createRule(input);
    write
      .then(onDone)
      .catch(e => setError(errorMessage(e)))
      .finally(() => setSaving(false));
  };

  if (modes.length === 0) {
    return (
      <Screen>
        <Card>
          <Text style={type.body}>
            Create a mode first: a rule applies one.
          </Text>
          <Button kind="secondary" label="Back" onPress={onDone} />
        </Card>
      </Screen>
    );
  }

  return (
    <Screen>
      <SectionTitle>When</SectionTitle>
      <Segmented
        wrap
        options={TRIGGERS}
        value={t.type}
        label={x => TRIGGER_LABEL[x]}
        onChange={x => setTrigger({ type: x })}
      />

      {isApp ? (
        <Card>
          {!usageAccess ? (
            <>
              <Text style={type.body}>
                App rules need Usage access, so BudDeck can see which app is
                open. It stays on the phone.
              </Text>
              <Button
                kind="secondary"
                label="Open Usage access settings"
                onPress={() => BudDeck.openUsageAccessSettings()}
              />
            </>
          ) : null}
          <Text style={type.heading}>
            {chosenApp ? chosenApp.label : t.packageName ?? 'Pick an app below'}
          </Text>
          <TextInput
            value={query}
            onChangeText={setQuery}
            placeholder="Search apps"
            placeholderTextColor={colors.textMuted}
            style={styles.input}
          />
          {matches.map(app => (
            <Pressable
              key={app.packageName}
              accessibilityRole="radio"
              accessibilityState={{
                selected: app.packageName === t.packageName,
              }}
              onPress={() => setTrigger({ packageName: app.packageName })}
              style={[
                styles.app,
                app.packageName === t.packageName && styles.appSelected,
              ]}
            >
              <Text
                style={[
                  type.body,
                  app.packageName === t.packageName && styles.appTextSelected,
                ]}
              >
                {app.label}
              </Text>
            </Pressable>
          ))}
        </Card>
      ) : null}

      {t.type === 'timeOfDay' ? (
        <Card>
          <TimePicker
            label="From"
            minute={t.startMinute ?? 0}
            onChange={startMinute => setTrigger({ startMinute })}
          />
          <TimePicker
            label="Until"
            minute={t.endMinute ?? 0}
            onChange={endMinute => setTrigger({ endMinute })}
          />
          <Text style={type.caption}>
            Until can be past midnight. Same time for both means all day.
          </Text>
          <Segmented
            wrap
            options={DAYS}
            value={null}
            label={d =>
              t.days.includes(d) ? `✓ ${DAY_SHORT[d]}` : DAY_SHORT[d]
            }
            onChange={d =>
              setTrigger({
                days: t.days.includes(d)
                  ? t.days.filter(x => x !== d)
                  : [...t.days, d],
              })
            }
          />
          <Text style={type.caption}>No days ticked means every day.</Text>
        </Card>
      ) : null}

      {t.type === 'batteryBelow' ? (
        <Card>
          <Text style={type.body}>When either bud is below</Text>
          <Segmented
            options={BATTERY_STEPS}
            value={t.batteryPercent}
            label={p => `${p}%`}
            onChange={batteryPercent => setTrigger({ batteryPercent })}
          />
        </Card>
      ) : null}

      {t.type === 'budsConnected' ? (
        <Card>
          <Text style={type.body}>
            Matches whenever the buds are connected. Put it last, as the mode to
            fall back to when no other rule matches.
          </Text>
        </Card>
      ) : null}

      <SectionTitle>Apply mode</SectionTitle>
      <Segmented
        wrap
        options={modes.map(m => m.id)}
        value={draft.modeId}
        label={id => modes.find(m => m.id === id)?.name ?? id}
        onChange={modeId => setDraft({ ...draft, modeId })}
      />

      <SectionTitle>Name (optional)</SectionTitle>
      <TextInput
        value={draft.name}
        onChangeText={name => setDraft({ ...draft, name })}
        placeholder={
          isApp && chosenApp ? chosenApp.label : TRIGGER_LABEL[t.type]
        }
        placeholderTextColor={colors.textMuted}
        style={styles.input}
      />
      <Card>
        <ToggleRow
          label="Rule on"
          value={draft.enabled}
          onChange={enabled => setDraft({ ...draft, enabled })}
        />
      </Card>

      <ErrorText message={error} />
      <View style={styles.buttons}>
        <Button label="Save" busy={saving} onPress={save} />
        <Button kind="secondary" label="Cancel" onPress={onDone} />
      </View>
      {rule ? (
        <Button
          kind="danger"
          label="Delete rule"
          onPress={() =>
            BudDeck.deleteRule(rule.id)
              .then(onDone)
              .catch(e => setError(errorMessage(e)))
          }
        />
      ) : null}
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
  time: { gap: spacing.sm, paddingBottom: spacing.sm },
  app: {
    minHeight: 44,
    borderRadius: radius.md,
    paddingHorizontal: spacing.md,
    justifyContent: 'center',
    backgroundColor: colors.surfaceRaised,
  },
  appSelected: { backgroundColor: colors.accent },
  appTextSelected: { color: colors.accentText },
  buttons: { flexDirection: 'row', gap: spacing.sm },
});
