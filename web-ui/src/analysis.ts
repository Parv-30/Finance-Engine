import { Refused, type AnalysisState } from './api.ts';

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

/** What to say when a confirmed text was not taken. */
export function plainSendProblem(error: unknown): string {
  if (!(error instanceof Refused)) {
    return 'It is not known whether this was sent. The same text is only sent once, so open the preview and try again.';
  }
  return error.message === 'The figures have changed since the preview'
    ? 'The figures changed after you looked, so nothing was sent. Open the preview again.'
    : error.message;
}
