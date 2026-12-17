/**
 * React hooks over the native module. Kotlin owns all state; these hooks only
 * mirror it. Never keep a separate saved copy in TypeScript.
 */
import { useCallback, useEffect, useState } from 'react';
import BudDeck from './NativeBudDeck';
import type {
  BudState,
  CustomEq,
  DataKind,
  DebugFrame,
  Mode,
  Rule,
} from './NativeBudDeck';

/** Live buds state. `null` until the first getState() resolves. */
export function useBudState(): BudState | null {
  const [state, setState] = useState<BudState | null>(null);
  useEffect(() => {
    let alive = true;
    const sub = BudDeck.onStateChanged(next => {
      if (alive) {
        setState(next);
      }
    });
    BudDeck.getState()
      .then(s => alive && setState(s))
      .catch(() => {});
    return () => {
      alive = false;
      sub.remove();
    };
  }, []);
  return state;
}

const MAX_FRAMES = 2000;

/** Debug log: what Kotlin has buffered, then live frames. */
export function useDebugFrames(): { frames: DebugFrame[]; clear: () => void } {
  const [frames, setFrames] = useState<DebugFrame[]>([]);
  useEffect(() => {
    let alive = true;
    const sub = BudDeck.onDebugFrame(frame => {
      if (alive) {
        setFrames(prev => [...prev, frame].slice(-MAX_FRAMES));
      }
    });
    BudDeck.getDebugLog()
      .then(log => alive && setFrames(log))
      .catch(() => {});
    return () => {
      alive = false;
      sub.remove();
    };
  }, []);
  const clear = useCallback(() => {
    BudDeck.clearDebugLog().finally(() => setFrames([]));
  }, []);
  return { frames, clear };
}

type Loader<T> = () => Promise<T[]>;

function useSavedList<T>(
  kind: DataKind,
  load: Loader<T>,
): { items: T[]; error: unknown; reload: () => void } {
  const [items, setItems] = useState<T[]>([]);
  const [error, setError] = useState<unknown>(null);
  const reload = useCallback(() => {
    load()
      .then(list => {
        setItems(list);
        setError(null);
      })
      .catch(setError);
  }, [load]);
  useEffect(() => {
    reload();
    const sub = BudDeck.onDataChanged(e => {
      if (e.kind === kind) {
        reload();
      }
    });
    return () => sub.remove();
  }, [kind, reload]);
  return { items, error, reload };
}

const loadModes: Loader<Mode> = () => BudDeck.listModes();
const loadEqs: Loader<CustomEq> = () => BudDeck.listCustomEqs();
const loadRules: Loader<Rule> = () => BudDeck.listRules();

export function useModes() {
  return useSavedList('modes', loadModes);
}

export function useCustomEqs() {
  return useSavedList('eqs', loadEqs);
}

export function useRules() {
  return useSavedList('rules', loadRules);
}
