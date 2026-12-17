/**
 * Error codes the native module rejects with (`error.code`).
 * SHARED FILE: must match android/app/src/main/java/dev/buddeck/core/BudDeckError.kt.
 */
export const BudDeckErrorCode = {
  /** The milestone that implements this method is not built yet. */
  NOT_IMPLEMENTED: 'NOT_IMPLEMENTED',
  /** No socket to the buds. Call connect() first. */
  NOT_CONNECTED: 'NOT_CONNECTED',
  BLUETOOTH_OFF: 'BLUETOOTH_OFF',
  /** BLUETOOTH_CONNECT (or another required permission) not granted. */
  PERMISSION_DENIED: 'PERMISSION_DENIED',
  /** No bonded device whose name ends in "CMF Buds 2a". */
  DEVICE_NOT_BONDED: 'DEVICE_NOT_BONDED',
  /** Socket refused while the buds are connected: Nothing X probably holds it. */
  SOCKET_BUSY: 'SOCKET_BUSY',
  /** No reply with the matching sequence number in time. */
  TIMEOUT: 'TIMEOUT',
  /** The value read back after a write differs from the one written. */
  WRITE_REJECTED: 'WRITE_REJECTED',
  INVALID_ARGUMENT: 'INVALID_ARGUMENT',
  /** No saved mode/EQ/rule with that id. */
  NOT_FOUND: 'NOT_FOUND',
  /** These buds or this firmware do not support the feature. */
  UNSUPPORTED: 'UNSUPPORTED',
  /** Malformed or unexpected reply. */
  PROTOCOL_ERROR: 'PROTOCOL_ERROR',
  /** Socket read/write failed. */
  IO_ERROR: 'IO_ERROR',
  UNKNOWN: 'UNKNOWN',
} as const;

export type BudDeckErrorCode =
  (typeof BudDeckErrorCode)[keyof typeof BudDeckErrorCode];

const KNOWN = new Set<string>(Object.values(BudDeckErrorCode));

/** Reads the code off anything a native promise rejected with. */
export function errorCode(error: unknown): BudDeckErrorCode {
  if (typeof error === 'object' && error !== null && 'code' in error) {
    const code = (error as { code: unknown }).code;
    if (typeof code === 'string' && KNOWN.has(code)) {
      return code as BudDeckErrorCode;
    }
  }
  return BudDeckErrorCode.UNKNOWN;
}

export function errorMessage(error: unknown): string {
  if (error instanceof Error) {
    return error.message;
  }
  return String(error);
}

export function isNotImplemented(error: unknown): boolean {
  return errorCode(error) === BudDeckErrorCode.NOT_IMPLEMENTED;
}
