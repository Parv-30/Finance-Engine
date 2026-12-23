import type { Figures, HistoryPoint, Sip, Transaction } from './api.ts';
import { formatDate, formatNav } from './format.ts';

// Everything here works on the text of a decimal, so that no digit is ever rounded.

const isZero = (decimal: string) => /^-?0+(\.0+)?$/.test(decimal);
const isNegative = (decimal: string) => decimal.startsWith('-') && !isZero(decimal);
const unsigned = (decimal: string) => decimal.replace(/^-/, '');

function sign(decimal: string, showPlus: boolean): string {
  if (isNegative(decimal)) {
    return '\u2212 ';
  }
  return showPlus && !isZero(decimal) ? '+ ' : '';
}

export function formatMoney(amount: string, showPlus = false): string {
  return sign(amount, showPlus) + formatNav(unsigned(amount));
}

export function formatUnits(units: string): string {
  return formatNav(units).replace('\u20B9 ', '');
}

export function formatPercent(percent: string): string {
  return `${sign(percent, true)}${unsigned(percent)}%`;
}

/** The class that colours a gain green and a loss red. */
export function tone(decimal: string | null): 'up' | 'down' | '' {
  if (decimal === null || isZero(decimal)) {
    return '';
  }
  return isNegative(decimal) ? 'down' : 'up';
}

const NO_PRICE =
  'A fund you hold has no price stored yet. Its price may not have been collected or loaded, so this cannot be worked out.';

export function whyNoValue(figures: Figures): string | null {
  return figures.value === null ? NO_PRICE : null;
}

export function whyNoReturn(figures: Figures): string | null {
  if (figures.xirrPercent !== null) {
    return null;
  }
  if (figures.value === null) {
    return NO_PRICE;
  }
  if (isZero(figures.invested) && isZero(figures.withdrawn)) {
    return 'Nothing has been counted yet, so there is no yearly return.';
  }
  return (
    'No yearly return can be given. This happens when everything falls on the same day, ' +
    'when the result is too extreme to work out, or when buying and selling allow more than one answer.'
  );
}

export function priceDates(dates: (string | null)[]): string | null {
  const known = dates.filter((date) => date !== null).sort();
  if (known.length === 0) {
    return null;
  }
  const [first, last] = [known[0], known[known.length - 1]];
  return first === last ? `Prices of ${formatDate(last)}` : `Prices from ${formatDate(first)} to ${formatDate(last)}`;
}

export const RANGES = ['1M', '6M', '1Y', 'All'] as const;
export type Range = (typeof RANGES)[number];

const MONTHS_BACK = { '1M': 1, '6M': 6, '1Y': 12 };

export function inRange(points: HistoryPoint[], range: Range): HistoryPoint[] {
  const newest = points.at(-1);
  if (!newest || range === 'All') {
    return points;
  }
  const [year, month, day] = newest.date.split('-').map(Number);
  const target = month - 1 - MONTHS_BACK[range];
  // A shorter month ends the step on its last day.
  const lastDay = new Date(Date.UTC(year, target + 1, 0)).getUTCDate();
  const from = new Date(Date.UTC(year, target, Math.min(day, lastDay))).toISOString().slice(0, 10);
  return points.filter((point) => point.date >= from);
}

/** Today as the reader's calendar has it. */
export function localDate(now: Date): string {
  const two = (value: number) => String(value).padStart(2, '0');
  return `${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}`;
}

export function sipStatus(sip: Pick<Sip, 'startDate' | 'endDate'>, today: string): string {
  if (sip.endDate !== null && sip.endDate < today) {
    return `Ended ${formatDate(sip.endDate)}`;
  }
  if (sip.startDate > today) {
    return `Starts ${formatDate(sip.startDate)}`;
  }
  return sip.endDate === null ? 'Active' : `Ends ${formatDate(sip.endDate)}`;
}

export function latestFirst(rows: Transaction[]): Transaction[] {
  return [...rows].sort((one, other) => other.tradeDate.localeCompare(one.tradeDate));
}

/** Either the request body, or what the owner has to mend before it can be sent. */
export type Checked = { body: Record<string, unknown>; problem?: never } | { body?: never; problem: string };

const BAD_AMOUNT = 'Enter an amount above zero and below 100 crore, with at most 2 decimal places.';
const BAD_UNITS = 'Enter units above zero, with at most 4 decimal places.';

// Commas are taken only where they group digits (10,000 or 1,00,000), never as a decimal point.
const GROUPED = /^(\d{1,3}(,\d{3})+|\d{1,2}(,\d{2})*,\d{3})(\.\d*)?$/;

function decimal(typed: string, places: number): string | null {
  let text = typed.trim();
  if (GROUPED.test(text)) {
    text = text.replaceAll(',', '');
  }
  const fits = new RegExp(`^\\d{1,9}(\\.\\d{1,${places}})?$`).test(text);
  return fits && !isZero(text) ? text : null;
}

const amountOf = (typed: string) => decimal(typed, 2);
const unitsOf = (typed: string) => decimal(typed, 4);

export interface SipForm {
  schemeCode: number | null;
  amount: string;
  day: string;
  startDate: string;
  endDate: string;
}

export function sipBody(form: SipForm): Checked {
  const amount = amountOf(form.amount);
  const day = /^\d{1,2}$/.test(form.day.trim()) ? Number(form.day) : 0;
  if (form.schemeCode === null) {
    return { problem: 'Choose a fund.' };
  }
  if (amount === null) {
    return { problem: BAD_AMOUNT };
  }
  if (day < 1 || day > 31) {
    return { problem: 'Enter the day of the month, from 1 to 31.' };
  }
  if (!form.startDate) {
    return { problem: 'Enter the start date.' };
  }
  if (form.endDate && form.endDate < form.startDate) {
    return { problem: 'The end date is before the start date.' };
  }
  const endDate = form.endDate || null;
  return { body: { schemeCode: form.schemeCode, amount, dayOfMonth: day, startDate: form.startDate, endDate } };
}

export function sipChangeBody(form: { amount: string; endDate: string }): Checked {
  const amount = amountOf(form.amount);
  return amount === null ? { problem: BAD_AMOUNT } : { body: { amount, endDate: form.endDate || null } };
}

export interface EntryForm {
  schemeCode: number | null;
  kind: 'BUY' | 'SELL';
  tradeDate: string;
  amount: string;
  units: string;
}

export function entryBody(form: EntryForm): Checked {
  const amount = amountOf(form.amount);
  const units = unitsOf(form.units);
  if (form.schemeCode === null) {
    return { problem: 'Choose a fund.' };
  }
  if (!form.tradeDate) {
    return { problem: 'Enter the date.' };
  }
  if (amount === null) {
    return { problem: BAD_AMOUNT };
  }
  if (form.kind === 'SELL' && !form.units.trim()) {
    return { problem: 'Enter the units sold, as your statement shows them.' };
  }
  if (form.units.trim() && units === null) {
    return { problem: BAD_UNITS };
  }
  const body = { schemeCode: form.schemeCode, kind: form.kind, tradeDate: form.tradeDate, amount };
  return { body: units === null ? body : { ...body, units } };
}

const plain = (text: string) => text.replace(/(\.\d*?)0+$/, '$1').replace(/\.$/, '');

export function changeBody(row: Transaction, form: { tradeDate: string; amount: string; units: string }): Checked {
  const amount = amountOf(form.amount);
  const units = unitsOf(form.units);
  if (!form.tradeDate) {
    return { problem: 'Enter the date.' };
  }
  if (amount === null) {
    return { problem: BAD_AMOUNT };
  }
  if (form.units.trim() && units === null) {
    return { problem: BAD_UNITS };
  }
  const body: Record<string, unknown> = {};
  if (form.tradeDate !== row.tradeDate) {
    body.tradeDate = form.tradeDate;
  }
  if (plain(amount) !== plain(row.amount)) {
    body.amount = amount;
  }
  // Sending units fixes them for good, so those already entered are not sent again.
  const alreadyEntered = row.unitsSource === 'ENTERED' && row.units !== null && units !== null;
  if (units !== null && !(alreadyEntered && plain(units) === plain(row.units!))) {
    body.units = units;
  }
  return Object.keys(body).length === 0 ? { problem: 'Nothing has been changed.' } : { body };
}
