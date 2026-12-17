/**
 * The disconnected state: one Connect button, plus the specific fix for each failure.
 * Owner: screens. Shown by Home (and any screen that needs the buds).
 */
import React, { useState } from 'react';
import { PermissionsAndroid, Platform, Text } from 'react-native';
import BudDeck, {
  BudDeckErrorCode,
  errorCode,
  errorMessage,
  type BudState,
} from '../native';
import { Button, Card, ErrorText } from './components';
import { type } from './theme';

async function requestPermissions(): Promise<boolean> {
  if (Platform.OS !== 'android') {
    return true;
  }
  const wanted: string[] = [];
  if (Platform.Version >= 31) {
    wanted.push(PermissionsAndroid.PERMISSIONS.BLUETOOTH_CONNECT);
  }
  if (Platform.Version >= 33) {
    wanted.push(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
  }
  if (wanted.length === 0) {
    return true;
  }
  const result = await PermissionsAndroid.requestMultiple(
    wanted as Parameters<typeof PermissionsAndroid.requestMultiple>[0],
  );
  // Notifications are optional; Bluetooth is not.
  return Platform.Version < 31
    ? true
    : result[PermissionsAndroid.PERMISSIONS.BLUETOOTH_CONNECT] === 'granted';
}

const HINT: Partial<Record<BudState['connection'], string>> = {
  bluetoothOff: 'Bluetooth is off.',
  notBonded:
    'No paired device named "… CMF Buds 2a". Pair the buds in Bluetooth settings first.',
  permissionMissing: 'BudDeck needs the Nearby devices permission.',
  socketBusy:
    'Bluetooth shows the buds connected, but the control connection was refused. Nothing X may be holding it: force-stop it, then try again.',
};

export function ConnectionPanel({ state }: { state: BudState }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const connecting = state.connection === 'connecting' || busy;

  const connect = async () => {
    setError(null);
    setBusy(true);
    try {
      if (state.transport === 'real' && !(await requestPermissions())) {
        setError('Nearby devices permission was denied.');
        return;
      }
      await BudDeck.connect();
    } catch (e) {
      const code = errorCode(e);
      // Status-specific hints below cover these; show anything else verbatim.
      if (
        code !== BudDeckErrorCode.SOCKET_BUSY &&
        code !== BudDeckErrorCode.DEVICE_NOT_BONDED &&
        code !== BudDeckErrorCode.BLUETOOTH_OFF
      ) {
        setError(errorMessage(e));
      }
    } finally {
      setBusy(false);
    }
  };

  const hint = HINT[state.connection];
  return (
    <Card>
      <Text style={type.heading}>
        {connecting ? 'Connecting…' : 'Buds not connected'}
      </Text>
      {state.transport === 'fake' && (
        <Text style={type.caption}>
          Fake buds (emulator mode). Switch to real buds on the Device tab.
        </Text>
      )}
      {hint && !connecting ? <Text style={type.caption}>{hint}</Text> : null}
      <ErrorText message={error} />
      <Button label="Connect" onPress={connect} busy={connecting} />
      {state.connection === 'socketBusy' && (
        <Button
          kind="secondary"
          label="Open Nothing X app info"
          onPress={() => BudDeck.openNothingXAppInfo()}
        />
      )}
      {(state.connection === 'bluetoothOff' ||
        state.connection === 'notBonded') && (
        <Button
          kind="secondary"
          label="Open Bluetooth settings"
          onPress={() => BudDeck.openBluetoothSettings()}
        />
      )}
    </Card>
  );
}
