import type { HeldRow } from './api.ts';
import { formatNav } from './format.ts';

export interface HeldFacts {
  code: number | null;
  date: string | null;
  /** The text of the price as it arrived, readable or not. */
  price: string | null;
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const CONFLICT = 'conflicting prices for this scheme and date';
const JUMP = 'price moved too far from the earlier price';
// Rejecting these leaves the server still counting the date as missing a price.
const LEAVES_A_GAP = ['wrong field count', 'NAV is not a decimal of zero or more', 'zero NAV after a real price', CONFLICT, JUMP];

const WHY: Record<string, string> = {
  'wrong field count': 'The line in the file is damaged: it does not have the expected parts.',
  'scheme code is not an integer': 'The fund code on this line could not be read.',
  'NAV is not a decimal of zero or more': 'The price on this line could not be read.',
  'date does not parse': 'The date on this line could not be read.',
  'date is after today': 'The price is dated after today.',
  'differs from the stored NAV': 'The file gave a price different from the one already saved.',
  [CONFLICT]: 'The file gave two different prices for the same day.',
  'zero NAV after a real price': 'The file gave a price of zero for a fund that had a real price before.',
  [JUMP]:
    'This price is very different from the fund’s earlier one, so it was not saved. ' +
    'Check it with the fund company before you accept it. If you accept it, other days held at the ' +
    'new price are saved the next time they are loaded.',
};

export function whyHeld(reason: string): string {
  return WHY[reason] ?? reason;
}

/** Both file layouts have eight parts: the fund code first, the price seventh and the date last. */
export function readLine(rawLine: string): HeldFacts {
  const parts = rawLine.split(';').map((part) => part.trim());
  return {
    code: /^\d{1,9}$/.test(parts[0]) ? Number(parts[0]) : null,
    date: isoDate(parts[parts.length - 1]),
    price: parts.length === 8 ? parts[6] : null,
  };
}

function isoDate(text: string): string | null {
  const match = /^(\d{2})-([A-Z][a-z]{2})-(\d{4})$/.exec(text);
  const month = match ? MONTHS.indexOf(match[2]) + 1 : 0;
  if (!match || month === 0) {
    return null;
  }
  const iso = `${match[3]}-${String(month).padStart(2, '0')}-${match[1]}`;
  const time = Date.parse(iso);
  // A day that the month does not have moves into the next one.
  return !Number.isNaN(time) && new Date(time).toISOString().startsWith(iso) ? iso : null;
}

export function openRows(rows: HeldRow[]): HeldRow[] {
  return rows.filter((row) => row.resolution === null);
}

/** The server sends open rows first, so a full answer of open rows may have more behind it. */
export function openCount(rows: HeldRow[], limit: number): string | null {
  const open = openRows(rows).length;
  if (open === 0) {
    return null;
  }
  return open >= limit ? `${open}+` : String(open);
}

/** As it arrived, with the currency only where it is a price. */
export function arrivedText(price: string | null): string {
  if (!price) {
    return 'Not readable';
  }
  return /^\d+(\.\d+)?$/.test(price) ? formatNav(price) : price;
}

// Compared as text, so that no digit is rounded away.
function samePrice(one: string, other: string): boolean {
  const plain = (text: string) =>
    text
      .replace(/^0+(?=\d)/, '')
      .replace(/(\.\d*?)0+$/, '$1')
      .replace(/\.$/, '');
  return plain(one) === plain(other);
}

/** A yes is only good for the words that were on the screen when it was asked. */
export function confirmStands(asked: string | null, now: string | null): boolean {
  return now !== null && asked === now;
}

export interface Refusal {
  id: number;
  title: string;
  message: string;
}

/** Those whose row is no longer listed, so that the reason has to be shown elsewhere. */
export function goneRefusals(refusals: Refusal[], listed: HeldRow[]): Refusal[] {
  return refusals.filter((refusal) => !listed.some((row) => row.id === refusal.id));
}

/** @param stored the price saved for the fund and date, or null if there is none */
export function acceptWarning(reason: string, stored: string | null, arrived: string): string {
  let change: string;
  if (stored === null) {
    change = `${formatNav(arrived)} will be saved as the price for this day.`;
  } else if (samePrice(stored, arrived)) {
    change = `No saved price changes: ${formatNav(stored)} is already saved for this day.`;
  } else {
    change =
      `The saved price ${formatNav(stored)} will be replaced by ${formatNav(arrived)}. ` +
      'You may not be able to get the old price back.';
  }
  return reason === CONFLICT ? `${change} The other prices held for this fund and date are rejected.` : change;
}

/** @param stored as for {@link acceptWarning}, and undefined if it is not known */
export function rejectWarning(reason: string, facts: HeldFacts, stored: string | null | undefined): string {
  const warning = 'No saved price changes. The row leaves this list and cannot be brought back from this page.';
  const gap = LEAVES_A_GAP.includes(reason) && facts.code !== null && facts.date !== null;
  return gap && typeof stored !== 'string'
    ? `${warning} Rejecting does not give this day a price, so purchases waiting for it stay waiting.`
    : warning;
}
