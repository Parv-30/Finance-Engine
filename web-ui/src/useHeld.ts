import { useEffect, useState } from 'react';
import { heldRows, type HeldRow } from './api.ts';

export interface Held {
  /** Null until the first answer; kept while a later one is on its way. */
  rows: HeldRow[] | null;
  failed: boolean;
  /** Goes up with every answer, so that what depends on the rows is looked up again. */
  version: number;
  reload: () => void;
}

/** Loaded for the count in the menu, and again on each visit to the page and after a decision. */
export function useHeld(open: boolean): Held {
  const [answer, setAnswer] = useState<{ rows: HeldRow[] | null; failed: boolean; version: number }>({
    rows: null,
    failed: false,
    version: 0,
  });
  const [asked, setAsked] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    heldRows(controller.signal).then(
      (rows) => {
        if (!controller.signal.aborted) {
          setAnswer((last) => ({ rows, failed: false, version: last.version + 1 }));
        }
      },
      () => {
        if (!controller.signal.aborted) {
          setAnswer((last) => ({ ...last, failed: true }));
        }
      },
    );
    return () => controller.abort();
  }, [open, asked]);

  return { ...answer, reload: () => setAsked((count) => count + 1) };
}
