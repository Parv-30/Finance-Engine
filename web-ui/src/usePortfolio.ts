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

const RESEND =
  'This could not be confirmed, so it may or may not have been saved. ' +
  'Press Save again: it will not be added twice. If you close this form instead, check the list first.';

const EARLIER =
  'An earlier try got no answer, so this may have been saved. ' +
  'Check the list before adding it again, even after reloading the page.';

/**
 * What to say and allow after each failure of one form's sends. A resendable request is one the
 * server will not repeat. A later refusal says nothing about an earlier try that got no answer.
 */
export function failures(resendable: boolean) {
  let unanswered = false;
  return (error: unknown): { blocked: boolean; message: string } => {
    const outcome = outcomeOf(error);
    if (outcome === 'unconfirmed') {
      unanswered = true;
      return resendable ? { blocked: false, message: RESEND } : { blocked: true, message: UNCONFIRMED };
    }
    const reason = outcome === 'refused' ? (error as Error).message : null;
    if (unanswered && resendable) {
      return { blocked: false, message: reason ? `${reason} ${EARLIER}` : EARLIER };
    }
    return { blocked: false, message: reason ?? 'This was not saved. Reload the page and try again.' };
  };
}

/** Sends a change, and says what came of it if it did not go through. */
export function useSend(onDone: () => void, resendable = false) {
  const busy = useSaving();
  const [sending, setSending] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [unconfirmed, setUnconfirmed] = useState(false);
  const [failed] = useState(() => failures(resendable));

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
          const failure = failed(error);
          setUnconfirmed(failure.blocked);
          setProblem(failure.message);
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
