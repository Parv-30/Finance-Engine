import type { Scheme } from './api.ts';

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const DAY = 86_400;
// A weekend with a market holiday on each side leaves the latest price this old until the next one is published.
const STALE_AFTER_DAYS = 5;

/** Works on the text of the price, so that no digit of it is ever rounded. */
export function formatNav(nav: string): string {
  const [whole, fraction] = nav.split('.');
  if (!/^\d+$/.test(whole)) {
    return `₹ ${nav}`;
  }
  // Indian grouping: the last three digits, then pairs.
  const grouped = whole.replace(/\B(?=(\d\d)*\d{3}$)/g, ',');
  return `₹ ${grouped}${fraction === undefined ? '' : `.${fraction}`}`;
}

/** A label of the price axis. Only the axis uses a number; prices are shown from their text. */
export function formatPriceTick(value: number): string {
  return value.toLocaleString('en-IN', { minimumFractionDigits: 4, maximumFractionDigits: 4 });
}

export function formatDate(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number);
  return `${day} ${MONTHS[month - 1]} ${year}`;
}

/** A warning for a price that is older than weekends and holidays explain, or null. */
export function staleNote(isoDate: string, now: Date): string | null {
  const today = Date.UTC(now.getFullYear(), now.getMonth(), now.getDate());
  const days = (today - Date.parse(isoDate)) / (DAY * 1000);
  return days > STALE_AFTER_DAYS ? `Out of date: this price is ${days} days old.` : null;
}

/** A label of the time axis, no finer than the step between labels. */
export function formatTick(seconds: number, step: number): string {
  const date = new Date(seconds * 1000);
  const month = MONTHS[date.getUTCMonth()];
  if (step >= 365 * DAY) {
    return String(date.getUTCFullYear());
  }
  return step >= 28 * DAY ? `${month} ${date.getUTCFullYear()}` : `${date.getUTCDate()} ${month}`;
}

export function describeFund(fund: Scheme): string {
  return [fund.plan, fund.option, `Code ${fund.schemeCode}`, fund.isinGrowth].filter(Boolean).join(' \u00b7 ');
}
