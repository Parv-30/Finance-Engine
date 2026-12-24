import { useEffect, useState, useSyncExternalStore } from 'react';
import { searchSchemes, type Scheme } from './api.ts';
import { createGate, outcomeOf } from './saving.ts';

export interface Reloadable<T> {
  /** Null until the first answer; kept while a later one is on its way. */
  value: T | null;
  failed: boolean;
}

// One for the whole site, so that leaving a page does not free its forms to send again.
const gate = createGate();

export const useSaving = () => useSyncExternalStore(gate.subscribe, gate.busy, gate.busy);

export function useReloadable<T>(load: (signal: AbortSignal) => Promise<T>, key?: unknown): Reloadable<T> {
  const [answer, setAnswer] = useState<{ value: T | null; failed: boolean }>({ value: null, failed: false });
  // Every change that ends, however it ends, may have altered what is listed.
  const changes = useSyncExternalStore(gate.subscribe, gate.ended, gate.ended);

  useEffect(() => {
    const controller = new AbortController();
    load(controller.signal).then(
      (value) => {
        if (!controller.signal.aborted) {
          setAnswer({ value, failed: false });
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setAnswer((last) => ({ ...last, failed: true }));
        }
      },
    );
    return () => controller.abort();
  }, [changes, key]);

  return answer;
}

const known = new Map<number, Scheme>();

/** The server names funds only through its search, where an exact code comes first. */
export function useSchemes(codes: number[]): (code: number) => Scheme | undefined {
  const [, setFound] = useState(0);
  const key = [...new Set(codes)].sort().join(' ');

  useEffect(() => {
    let wanted = true;
    for (const code of key.split(' ').map(Number)) {
      // The search needs two characters.
      if (code > 9 && !known.has(code)) {
        searchSchemes(String(code)).then(
          (schemes) => {
            const match = schemes.find((scheme) => scheme.schemeCode === code);
            if (match) {
              known.set(code, match);
              if (wanted) {
                setFound((count) => count + 1);
              }
            }
          },
          // The code is shown in place of the name.
          () => undefined,
        );
      }
    }
    return () => {
      wanted = false;
    };
  }, [key]);

  return (code) => known.get(code);
}

export const fundName = (scheme: Scheme | undefined, code: number) => scheme?.name ?? `Fund code ${code}`;

const UNCONFIRMED =
  'This could not be confirmed, so it may or may not have been saved. ' +
  'Check the list before trying again. If the list has not loaded, reload the page.';

/** Sends a change, and says what came of it if it did not go through. */
export function useSend(onDone: () => void) {
  const busy = useSaving();
  const [sending, setSending] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [unconfirmed, setUnconfirmed] = useState(false);

  const send = (request: () => Promise<unknown>) => {
    if (unconfirmed || !gate.start()) {
      return;
    }
    setSending(true);
    setProblem(null);
    Promise.resolve()
      .then(request)
      .then(
        () => {
          gate.end();
          setSending(false);
          onDone();
        },
        (error: unknown) => {
          gate.end();
          setSending(false);
          const outcome = outcomeOf(error);
          setUnconfirmed(outcome === 'unconfirmed');
          if (outcome === 'unconfirmed') {
            setProblem(UNCONFIRMED);
          } else {
            setProblem(
              outcome === 'refused' ? (error as Error).message : 'This was not saved. Reload the page and try again.',
            );
          }
        },
      );
  };
  const reset = () => {
    setProblem(null);
    setUnconfirmed(false);
  };

  return {
    sending,
    /** True while nothing may be sent from here. */
    blocked: busy || unconfirmed,
    problem,
    setProblem,
    send,
    reset,
  };
}
