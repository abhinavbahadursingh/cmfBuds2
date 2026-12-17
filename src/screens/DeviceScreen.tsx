/**
 * Device: find my buds, dual connection, firmware, debug log, transport switch.
 * Owner: screens. M1 built: firmware, connection, debug link, real/fake switch.
 * M2: find my buds (warn "Take the buds out of your ears first"), dual connection, device list.
 */
import React, { useState } from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { useNavigation } from '@react-navigation/native';
import type { NativeStackNavigationProp } from '@react-navigation/native-stack';
import BudDeck, { errorMessage, useBudState } from '../native';
import type { RootStackParamList } from '../navigation/types';
import {
  Button,
  Card,
  ErrorText,
  NotBuilt,
  Screen,
  SectionTitle,
} from '../ui/components';
import { spacing, type } from '../ui/theme';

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

export default function DeviceScreen() {
  const navigation =
    useNavigation<NativeStackNavigationProp<RootStackParamList>>();
  const state = useBudState();
  const [error, setError] = useState<string | null>(null);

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

      <NotBuilt
        milestone="M2"
        what="Find my buds, dual connection, devices"
        owner="screens"
      />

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
  row: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    gap: spacing.md,
    paddingVertical: 2,
  },
});
