/**
 * Pure checks on the TS side of the contract (no native module needed).
 */
import {
  BudDeckErrorCode,
  errorCode,
  isNotImplemented,
} from '../src/native/errors';
import {
  ALL_GESTURE_ACTIONS,
  GESTURES,
  OFFICIAL_ACTIONS,
  GESTURE_ACTION_LABEL,
} from '../src/native/labels';

test('errorCode reads native rejection codes', () => {
  expect(errorCode({ code: 'SOCKET_BUSY', message: 'x' })).toBe(
    BudDeckErrorCode.SOCKET_BUSY,
  );
  expect(errorCode({ code: 'SOMETHING_ELSE' })).toBe(BudDeckErrorCode.UNKNOWN);
  expect(errorCode(new Error('plain'))).toBe(BudDeckErrorCode.UNKNOWN);
  expect(isNotImplemented({ code: 'NOT_IMPLEMENTED' })).toBe(true);
});

test('error codes match the Kotlin enum', () => {
  // Keep in sync with android/.../core/BudDeckError.kt
  expect(Object.keys(BudDeckErrorCode).sort()).toEqual(
    [
      'NOT_IMPLEMENTED',
      'NOT_CONNECTED',
      'BLUETOOTH_OFF',
      'PERMISSION_DENIED',
      'DEVICE_NOT_BONDED',
      'SOCKET_BUSY',
      'TIMEOUT',
      'WRITE_REJECTED',
      'INVALID_ARGUMENT',
      'NOT_FOUND',
      'UNSUPPORTED',
      'PROTOCOL_ERROR',
      'IO_ERROR',
      'UNKNOWN',
    ].sort(),
  );
});

test('official gesture table covers every gesture with labelled actions', () => {
  expect(GESTURES).toHaveLength(4);
  for (const g of GESTURES) {
    expect(OFFICIAL_ACTIONS[g]).toContain('none');
    expect(OFFICIAL_ACTIONS[g]).toContain('voiceAssistant');
    for (const a of OFFICIAL_ACTIONS[g]) {
      expect(GESTURE_ACTION_LABEL[a]).toBeTruthy();
    }
  }
  expect(ALL_GESTURE_ACTIONS).toHaveLength(11);
  expect(OFFICIAL_ACTIONS.tripleTap).not.toContain('volumeUp');
});
