import type { Scheme } from './api.ts';

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const DAY = 86_400;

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

export function formatDate(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number);
  return `${day} ${MONTHS[month - 1]} ${year}`;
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
