import { Refused, type AnalysisState, type CompanyDocument } from './api.ts';
import { pageList } from './reader.ts';

// The server's own limit for one request.
const MOST_SENT_PAGES = 20;

/** Why nothing can be asked now, or null if it can. */
export function modelNotice(state: AnalysisState, now: Date): string | null {
  if (!state.configured) {
    return 'AI help is switched off. Everything else works, and text written earlier is still shown.';
  }
  if (state.pausedUntil && new Date(state.pausedUntil) > now) {
    const time = new Date(state.pausedUntil).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' });
    return `Paused after failures. Try again after ${time}. Nothing else is affected.`;
  }
  if (state.callsToday >= state.dailyLimit) {
    return `Today’s limit of ${state.dailyLimit} requests is used up. Try again tomorrow.`;
  }
  return null;
}

const RUN_FAILURES: [string, string][] = [
  ['cut off at the output token limit', 'the model’s reply was cut off before it ended'],
  ['did not answer in time', 'the model did not answer in time'],
  ['The reply failed the checks', 'the model’s reply failed the engine’s checks'],
];

/** Why a failed run kept nothing, from the server's record of its last error. */
export function runFailure(lastError: string | null | undefined): string {
  const known = RUN_FAILURES.find(([sign]) => lastError?.includes(sign));
  return known ? known[1] : 'the model could not answer, or the text could no longer be sent';
}

/** What to say when a confirmed text was not taken. */
export function plainSendProblem(error: unknown): string {
  if (!(error instanceof Refused)) {
    return 'It is not known whether this was sent. The same text is only sent once, so open the preview and try again.';
  }
  return CHANGED[error.message] ?? error.message;
}

const CHANGED: Record<string, string> = {
  'The figures have changed since the preview': 'The figures changed after you looked, so nothing was sent. Open the preview again.',
  'The text changed since it was previewed': 'The text changed after you looked, so nothing was sent. Open the preview again.',
};

/** The saved files a risk note may be asked from: the server refuses the others. */
export function sendableReports(documents: CompanyDocument[]): CompanyDocument[] {
  return documents.filter(
    (row) => row.status === 'STORED' && (row.kind === 'ANNUAL_REPORT' || row.kind === 'FINANCIAL_RESULTS') && /\.pdf$/i.test(row.originalName),
  );
}

export function pickedPages(text: string): { pages?: number[]; problem?: string } {
  const pages = pageList(text, MOST_SENT_PAGES);
  return pages && pages.length > 0
    ? { pages }
    : { problem: `Give the pages as numbers, at most ${MOST_SENT_PAGES}, such as 88 or 88-91, 95.` };
}
