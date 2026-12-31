import { post } from './api.ts';
import { formatDate } from './format.ts';
import { formatMoney, formatPercent } from './portfolio.ts';

export interface Answer {
  topic: string;
  /** A value and its unit are absent for a line of text. */
  lines: { text: string; value?: string; unit?: string; writtenBy: 'CODE' | 'AI'; sources: number[] }[];
  /** No address only for the glossary. */
  sources: { n: number; kind: string; label: string; href: string | null; asOf: string | null }[];
  choices: { label: string; question: string }[];
  missing: { text: string; href: string }[];
}

export const askQuestion = (question: string) => post<Answer>('/api/v1/ask', { question });

export function formatValue(value: string, unit: string): string {
  switch (unit) {
    case 'INR':
      return formatMoney(value);
    case 'PERCENT':
      return formatPercent(value);
    case 'DATE':
      return formatDate(value);
    default:
      return value;
  }
}

export interface Asked {
  draft: string;
  answer: Answer | null;
  busy: boolean;
  failed: boolean;
}

/** One question and its answer, held outside the page so that they are still there on return. */
export function createAsk(send: (question: string) => Promise<Answer>) {
  let state: Asked = { draft: '', answer: null, busy: false, failed: false };
  let latest = 0;
  const listeners = new Set<() => void>();
  const set = (changes: Partial<Asked>) => {
    state = { ...state, ...changes };
    listeners.forEach((listener) => listener());
  };

  return {
    get: () => state,
    subscribe: (listener: () => void) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    setDraft: (draft: string) => set({ draft }),
    ask: async (question: string) => {
      if (question.trim() === '') {
        return;
      }
      const mine = ++latest;
      // The old answer goes at once, so that it is never read as the answer to this question.
      set({ draft: question, answer: null, busy: true, failed: false });
      try {
        const answer = await send(question);
        if (mine === latest) {
          set({ answer, busy: false });
        }
      } catch {
        if (mine === latest) {
          set({ busy: false, failed: true });
        }
      }
    },
  };
}
