/**
 * Device: find my buds, dual connection, firmware, debug log, transport switch.
 * Owner: screens. M1 built: firmware, connection, debug link, real/fake switch.
 * M2 built: find my buds (warns "Take the buds out of your ears first"), dual connection and
 * paired devices (list read from real buds; connect/disconnect unconfirmed on 2a).
 */
import React, { useState } from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { useNavigation } from '@react-navigation/native';
import type { NativeStackNavigationProp } from '@react-navigation/native-stack';
import BudDeck, { errorMessage, useBudState, type Ear } from '../native';
import { ToggleRow, useWrite } from '../ui/controls';
import type { RootStackParamList } from '../navigation/types';
import { VoiceGestureCard } from './VoiceGestureCard';
import {
  Button,
  Card,
  ErrorText,
  Screen,
  SectionTitle,
} from '../ui/components';
import { colors, spacing, type } from '../ui/theme';

function Row({ label, value }: { label: string; value: string }) {
  return (
    <View style={styles.row}>
      <Text style={type.caption}>{label}</Text>
      <Text style={type.body} selectable>
        {value}
      </Text>
    </View>
  );
}

const EARS: readonly Ear[] = ['left', 'right'];

/** Ringing is loud: the warning is shown before either ring button appears. */
function FindBuds() {
  const write = useWrite();
  const [warned, setWarned] = useState(false);
  const [ringing, setRinging] = useState<Ear | null>(null);

  const ring = (ear: Ear, on: boolean) =>
    write.run(`${ear}:${on}`, async () => {
      await BudDeck.findBuds(ear, on);
      setRinging(on ? ear : null);
    });

  if (!warned) {
    return (
      <Card>
        <Text style={type.body}>
          The buds play a loud sound so you can find them.
        </Text>
        <Button
          kind="secondary"
          label="Find my buds"
          onPress={() => setWarned(true)}
        />
      </Card>
    );
  }
  return (
    <Card>
      <Text style={[type.heading, styles.warning]}>
        Take the buds out of your ears first.
      </Text>
      <View style={styles.ringRow}>
        {EARS.map(ear =>
          ringing === ear ? (
            <Button
              key={ear}
              kind="danger"
              label={`Stop ${ear}`}
              busy={write.busy === `${ear}:false`}
              onPress={() => ring(ear, false)}
            />
          ) : (
            <Button
              key={ear}
              label={`Ring ${ear}`}
              disabled={ringing !== null}
              busy={write.busy === `${ear}:true`}
              onPress={() => ring(ear, true)}
            />
          ),
        )}
      </View>
      <ErrorText message={write.error} />
      <Button
        kind="secondary"
        label="Done"
        disabled={ringing !== null}
        onPress={() => setWarned(false)}
      />
    </Card>
  );
}

export default function DeviceScreen() {
  const navigation =
    useNavigation<NativeStackNavigationProp<RootStackParamList>>();
  const state = useBudState();
  const [error, setError] = useState<string | null>(null);
  const dual = useWrite();

  if (!state) {
    return <Screen>{null}</Screen>;
  }

  const run = (p: Promise<unknown>) => {
    setError(null);
    p.catch(e => setError(errorMessage(e)));
  };

  return (
    <Screen>
      <SectionTitle>Buds</SectionTitle>
      <Card>
        <Row label="Status" value={state.connection} />
        <Row label="Name" value={state.deviceName ?? '–'} />
        <Row label="Address" value={state.deviceAddress ?? '–'} />
        <Row
          label="Model"
          value={state.modelId ?? 'unknown (matched by name)'}
        />
        <Row label="Firmware" value={state.firmwareVersion ?? '–'} />
        <Row
          label="Original settings saved"
          value={state.hasOriginalBackup ? 'Yes' : 'Not yet'}
        />
        {state.connection === 'connected' ? (
          <Button
            kind="secondary"
            label="Disconnect"
            onPress={() => run(BudDeck.disconnect())}
          />
        ) : null}
      </Card>

      <SectionTitle>Find my buds</SectionTitle>
      <FindBuds />

      {state.connection === 'connected' ? (
        <>
          <SectionTitle>Connections</SectionTitle>
          <Card>
            <ToggleRow
              label="Dual connection"
              detail={
                state.dualConnection === null
                  ? "Your buds' reply wasn't understood, so this can't be changed yet."
                  : 'Stay connected to two devices at once. Not yet confirmed on CMF Buds 2a.'
              }
              value={state.dualConnection}
              busy={dual.busy === 'dual'}
              onChange={on =>
                dual.run('dual', () => BudDeck.setDualConnection(on))
              }
            />
            <ErrorText message={dual.error} />
            <Text style={type.heading}>Paired devices</Text>
            {state.pairedDevices.length === 0 ? (
              <Text style={type.caption}>None reported yet.</Text>
            ) : null}
            {state.pairedDevices.map(d => (
              <View key={d.address} style={styles.deviceRow}>
                <View style={styles.flex}>
                  <Text style={type.body}>{d.name || d.address}</Text>
                  <Text style={type.caption}>
                    {d.connected ? 'Connected' : 'Not connected'} · {d.address}
                  </Text>
                </View>
                <Button
                  kind="secondary"
                  label={d.connected ? 'Disconnect' : 'Connect'}
                  busy={dual.busy === d.address}
                  onPress={() =>
                    dual.run(d.address, () =>
                      BudDeck.setPairedDeviceConnected(d.address, !d.connected),
                    )
                  }
                />
              </View>
            ))}
            <Button
              kind="secondary"
              label="Refresh list"
              busy={dual.busy === 'refresh'}
              onPress={() =>
                dual.run('refresh', () => BudDeck.refreshPairedDevices())
              }
            />
            <Text style={type.caption}>
              Connecting or disconnecting another device from here is not yet
              confirmed on CMF Buds 2a.
            </Text>
          </Card>
        </>
      ) : null}

      <SectionTitle>Double tap and hold (via BudDeck)</SectionTitle>
      <VoiceGestureCard gestures={state.gestures} />

      <SectionTitle>Developer</SectionTitle>
      <Card>
        <Button
          label="Debug log"
          onPress={() => navigation.navigate('Debug')}
        />
        <Text style={type.caption}>
          Using{' '}
          {state.transport === 'real' ? 'real buds' : 'fake buds (simulation)'}.
        </Text>
        <Button
          kind="secondary"
          label={
            state.transport === 'real'
              ? 'Switch to fake buds'
              : 'Switch to real buds'
          }
          onPress={() =>
            run(
              BudDeck.setTransportMode(
                state.transport === 'real' ? 'fake' : 'real',
              ),
            )
          }
        />
        <ErrorText message={error} />
      </Card>
    </Screen>
  );
}

const styles = StyleSheet.create({
  warning: { color: colors.danger },
  flex: { flex: 1 },
  deviceRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: spacing.sm,
    paddingVertical: spacing.xs,
  },
  ringRow: { flexDirection: 'row', gap: spacing.sm },
  row: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    gap: spacing.md,
    paddingVertical: 2,
  },
});
