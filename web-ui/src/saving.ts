import { Refused, Failed } from './api.ts';

/** Unconfirmed: the change may or may not have been made, so sending it again could double it. */
export function outcomeOf(error: unknown): 'refused' | 'rejected' | 'unconfirmed' {
  if (error instanceof Refused) {
    return 'refused';
  }
  return error instanceof Failed && error.status < 500 ? 'rejected' : 'unconfirmed';
}

/** Lets one change through at a time. It outlives the page that started the change. */
export function createGate() {
  let busy = false;
  let ended = 0;
  const listeners = new Set<() => void>();
  const tell = () => listeners.forEach((listener) => listener());

  return {
    start(): boolean {
      if (busy) {
        return false;
      }
      busy = true;
      tell();
      return true;
    },
    end() {
      busy = false;
      ended++;
      tell();
    },
    busy: () => busy,
    ended: () => ended,
    subscribe(listener: () => void) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
}

/** A state update that closes the named form, and leaves any other one open. */
export function closeOnly(saved: string) {
  return <T extends string>(open: T | null): T | null => (open === saved ? null : open);
}

interface FormElement {
  type?: string;
  validity?: { badInput: boolean };
  dataset?: { label?: string };
}

/** A date with only some of its parts typed reads as empty, which would be taken as no date. */
export function halfTypedDate(elements: Iterable<FormElement>): string | null {
  for (const element of elements) {
    if (element.type === 'date' && element.validity?.badInput) {
      return `The date in \u201c${element.dataset?.label}\u201d is not complete. Finish it, or clear it.`;
    }
  }
  return null;
}
