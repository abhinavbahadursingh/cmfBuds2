/**
 * M6: "Double tap and hold (via BudDeck)". Kotlin stores the choice and runs it, so it works
 * with the app closed; this card only shows and changes it. Owner: screens.
 */
import React, { useCallback, useEffect, useState } from 'react';
import { AppState, StyleSheet, Text } from 'react-native';
import BudDeck, {
  errorMessage,
  VOICE_GESTURE_ACTIONS,
  VOICE_GESTURE_ACTION_LABEL,
  type GestureSlot,
  type VoiceGestureAction,
  type VoiceGestureSettings,
} from '../native';
import { Button, Card, ErrorText } from '../ui/components';
import { Segmented } from '../ui/controls';
import { colors, type } from '../ui/theme';
import {
  defaultButton,
  earsSendingVoice,
  handlerSummary,
} from './voiceGestureText';

export function VoiceGestureCard({
  gestures,
}: {
  /** Empty until read from the buds. */
  gestures: GestureSlot[];
}) {
  const [settings, setSettings] = useState<VoiceGestureSettings | null>(null);
  const [pending, setPending] = useState<VoiceGestureAction | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(() => {
    BudDeck.getVoiceGestureSettings()
      .then(setSettings)
      .catch(e => setError(errorMessage(e)));
  }, []);

  useEffect(() => {
    load();
    // Coming back from system settings may have changed the default handler.
    const sub = AppState.addEventListener('change', s => {
      if (s === 'active') {
        load();
      }
    });
    return () => sub.remove();
  }, [load]);

  if (!settings) {
    return (
      <Card>
        <Text style={type.caption}>Loading…</Text>
        <ErrorText message={error} />
      </Card>
    );
  }

  const choose = (action: VoiceGestureAction) => {
    if (pending || action === settings.action) {
      return;
    }
    setError(null);
    setPending(action);
    BudDeck.setVoiceGestureAction(action)
      .then(setSettings)
      .catch(e => setError(errorMessage(e)))
      .finally(() => setPending(null));
  };

  const summary = handlerSummary(settings);
  const setup = defaultButton(settings);
  const ears = gestures.length > 0 ? earsSendingVoice(gestures) : null;
  const earsHint =
    ears && !(ears.left && ears.right)
      ? ears.left || ears.right
        ? `Only the ${
            ears.left ? 'left' : 'right'
          } bud's double tap and hold is set to Voice assistant. Set the other on the Gestures tab to use it on both.`
        : 'Neither bud’s double tap and hold is set to Voice assistant, so the buds won’t send this gesture. Set it on the Gestures tab.'
      : null;

  return (
    <Card>
      <Text style={type.body}>
        BudDeck catches the buds’ voice-assistant signal and does this instead,
        even with the app closed or the phone locked.
      </Text>
      <Segmented
        options={VOICE_GESTURE_ACTIONS}
        value={settings.action}
        label={a => VOICE_GESTURE_ACTION_LABEL[a]}
        pending={pending}
        onChange={choose}
        wrap
      />
      <ErrorText message={error} />

      <Text style={[type.caption, summary.ready ? styles.ok : styles.warn]}>
        {summary.text}
      </Text>
      {setup ? (
        <>
          <Button
            label={setup.label}
            onPress={() => {
              setError(null);
              BudDeck.requestVoiceHandlerDefault().catch(e =>
                setError(errorMessage(e)),
              );
            }}
          />
          <Text style={type.caption}>{setup.hint}</Text>
        </>
      ) : null}
      {earsHint ? (
        <Text style={[type.caption, styles.warn]}>{earsHint}</Text>
      ) : null}
      <Text style={type.caption}>
        While BudDeck is the default, Google Assistant won’t open from this
        gesture. To get it back, open system settings and clear BudDeck’s
        default under Open by default.
      </Text>
      <Button
        kind="secondary"
        label="Open system settings"
        onPress={() => {
          BudDeck.openVoiceHandlerSettings().catch(e =>
            setError(errorMessage(e)),
          );
        }}
      />
    </Card>
  );
}

const styles = StyleSheet.create({
  ok: { color: colors.success },
  warn: { color: colors.accent },
});
