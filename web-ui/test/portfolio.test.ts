import assert from 'node:assert/strict';
import { test } from 'node:test';
import type { Figures, HistoryPoint, Transaction } from '../src/api.ts';
import {
  changeBody,
  entryBody,
  formatMoney,
  formatPercent,
  formatUnits,
  inRange,
  latestFirst,
  paymentStatus,
  priceDates,
  priceWarnings,
  shortSellNote,
  sipBody,
  sipChangeBody,
  sipStatus,
  tone,
  whyNoReturn,
  whyNoValue,
} from '../src/portfolio.ts';

const figures = (changes: Partial<Figures> = {}): Figures => ({
  invested: '20000.00',
  withdrawn: '0.00',
  value: '22464.00',
  gain: '2464.00',
  xirrPercent: '8.00',
  shortPeriod: false,
  pending: '0',
  xirrReason: null,
  ...changes,
});

test('money keeps the digits of the server, grouped the Indian way', () => {
  assert.equal(formatMoney('482350.00'), '₹ 4,82,350.00');
  assert.equal(formatMoney('-1234567.89'), '− ₹ 12,34,567.89');
  assert.equal(formatMoney('12345678901234567.01'), '₹ 12,34,56,78,90,12,34,567.01');
  assert.equal(formatMoney('2464.00', true), '+ ₹ 2,464.00');
  assert.equal(formatMoney('0.00', true), '₹ 0.00');
});

test('units and returns are shown from their text', () => {
  assert.equal(formatUnits('123456.789'), '1,23,456.789');
  assert.equal(formatPercent('8.00'), '+ 8.00%');
  assert.equal(formatPercent('-3.10'), '− 3.10%');
  assert.equal(formatPercent('0.00'), '0.00%');
});

test('only a gain or a loss is coloured', () => {
  assert.equal(tone('0.01'), 'up');
  assert.equal(tone('-0.01'), 'down');
  assert.equal(tone('0.00'), '');
  assert.equal(tone('-0.00'), '');
  assert.equal(tone(null), '');
});

test('a missing value is explained, and a present one is not', () => {
  assert.equal(whyNoValue(figures()), null);
  assert.match(whyNoValue(figures({ value: null, gain: null }))!, /no price/i);
});

test('a missing yearly return says which reason it is', () => {
  assert.equal(whyNoReturn(figures()), null);
  const why = (xirrReason: Figures['xirrReason']) => whyNoReturn(figures({ xirrPercent: null, xirrReason }))!;
  assert.match(why('NO_PRICE'), /no price/i);
  assert.match(why('NOTHING_COUNTED'), /nothing has been counted/i);
  assert.match(why('ONE_WAY'), /only one way/i);
  assert.match(why('SAME_DAY'), /same day/i);
  assert.match(why('TOO_HIGH'), /too large/i);
  assert.match(why('NO_COMMON_DATE'), /all of them have a price/i);
  assert.match(why('TRADE_AFTER_COMMON_DATE'), /went in or out after/i);
  assert.match(why('TOO_LOW'), /loss/i);
  assert.doesNotMatch(why('TOO_LOW'), /too large/i);
  assert.match(why('NO_ANSWER'), /no single yearly return/i);
  assert.doesNotMatch(why('NO_ANSWER'), /too large/i);
  assert.match(why('SEVERAL_ANSWERS'), /more than one/i);
  assert.doesNotMatch(why('SEVERAL_ANSWERS'), /same day/i);
});

test('old prices and prices from different days are warned about', () => {
  const now = new Date(2026, 11, 31);
  const fund = (navDate: string | null, units = '10.000') => ({ navDate, units });
  assert.deepEqual(priceWarnings([fund('2026-12-30'), fund('2026-12-30')], now), []);
  const mixed = priceWarnings([fund('2026-12-30'), fund('2026-12-29')], now);
  assert.equal(mixed.length, 1);
  assert.match(mixed[0], /different days.*29 Dec 2026.*30 Dec 2026/);
  const old = priceWarnings([fund('2026-12-01')], now);
  assert.equal(old.length, 1);
  assert.match(old[0], /30 days old/);
  assert.equal(priceWarnings([fund('2026-12-01'), fund('2026-12-30')], now).length, 2);
  // a fund with nothing left in it adds nothing to the value
  assert.deepEqual(priceWarnings([fund('2026-12-30'), fund('2020-01-01', '0.000'), fund(null)], now), []);
});

test('a sell with too few units behind it is named by its date', () => {
  const rows = [{ id: 'a', tradeDate: '2026-11-24' } as Transaction];
  assert.equal(shortSellNote([], rows), null);
  assert.match(shortSellNote(['a'], rows)!, /24 Nov 2026.*more units/);
});

test('a SIP payment says whether it was confirmed or failed', () => {
  const row = (status: Transaction['status'], payment: Transaction['payment'] = null) =>
    ({ sipId: 's', status, payment }) as Transaction;
  assert.equal(paymentStatus(row('ALLOTTED')), 'Counted, not confirmed');
  assert.equal(paymentStatus(row('ALLOTTED', 'CONFIRMED')), 'Counted');
  assert.equal(paymentStatus(row('PENDING')), 'Waiting for a price');
  assert.equal(paymentStatus(row('SKIPPED', 'FAILED')), 'Payment failed');
  assert.equal(paymentStatus(row('SKIPPED')), 'Skipped');
  assert.equal(paymentStatus({ sipId: null, status: 'ALLOTTED', payment: null } as Transaction), 'Counted');
});

test('the price dates are said as one date or a span', () => {
  assert.equal(priceDates([]), null);
  assert.equal(priceDates([null]), null);
  assert.equal(priceDates(['2026-12-22', null, '2026-12-22']), 'Prices of 22 Dec 2026');
  assert.equal(priceDates(['2026-12-22', '2026-12-18']), 'Prices from 18 Dec 2026 to 22 Dec 2026');
});

test('a graph range counts back from the newest point', () => {
  const points: HistoryPoint[] = ['2025-03-30', '2025-04-01', '2025-09-30', '2026-03-01', '2026-03-31'].map((date) => ({
    date,
    invested: '1',
    value: '1',
  }));
  const dates = (range: Parameters<typeof inRange>[1]) => inRange(points, range).map((point) => point.date);

  // A month before 31 March is the last day of February.
  assert.deepEqual(dates('1M'), ['2026-03-01', '2026-03-31']);
  assert.deepEqual(dates('6M'), ['2025-09-30', '2026-03-01', '2026-03-31']);
  assert.deepEqual(dates('1Y'), ['2025-04-01', '2025-09-30', '2026-03-01', '2026-03-31']);
  assert.equal(dates('All').length, 5);
  assert.deepEqual(inRange([], '1M'), []);
});

test('a SIP says whether it runs, has ended or has not begun', () => {
  const sip = { startDate: '2026-01-01', endDate: null as string | null };

  assert.equal(sipStatus(sip, '2026-12-23'), 'Active');
  assert.equal(sipStatus({ ...sip, endDate: '2026-12-23' }, '2026-12-23'), 'Ends 23 Dec 2026');
  assert.equal(sipStatus({ ...sip, endDate: '2026-12-22' }, '2026-12-23'), 'Ended 22 Dec 2026');
  assert.equal(sipStatus({ ...sip, startDate: '2027-01-01' }, '2026-12-23'), 'Starts 1 Jan 2027');
});

const sip = { schemeCode: 119551, amount: '10,000', day: '5', startDate: '2021-01-01', endDate: '' };

test('a new SIP is sent with its amount as text', () => {
  assert.deepEqual(sipBody(sip), {
    body: { schemeCode: 119551, amount: '10000', dayOfMonth: 5, startDate: '2021-01-01', endDate: null },
  });
  assert.equal(sipBody({ ...sip, amount: '1,00,000.50' }).body!.amount, '100000.50');
});

test('a SIP that cannot be sent says what to mend', () => {
  assert.match(sipBody({ ...sip, schemeCode: null }).problem!, /fund/i);
  // A comma that could have meant a decimal point is not guessed at.
  for (const amount of ['', '0', '0.00', '-5', '1e3', '10,5', '1,50', '1.234', '1000000000']) {
    assert.match(sipBody({ ...sip, amount }).problem!, /amount/i, amount);
  }
  for (const day of ['', '0', '32', '1.5']) {
    assert.match(sipBody({ ...sip, day }).problem!, /day/i, day);
  }
  assert.match(sipBody({ ...sip, startDate: '' }).problem!, /start/i);
  assert.match(sipBody({ ...sip, endDate: '2020-12-31' }).problem!, /end/i);
});

test('a changed SIP sends both fields, and no end as null', () => {
  assert.deepEqual(sipChangeBody({ amount: '7500', endDate: '' }), { body: { amount: '7500', endDate: null } });
  assert.deepEqual(sipChangeBody({ amount: '7500', endDate: '2027-01-01' }), {
    body: { amount: '7500', endDate: '2027-01-01' },
  });
});

const entry = { schemeCode: 7, kind: 'BUY' as const, tradeDate: '2021-01-01', amount: '10000', units: '' };

test('a one-time entry leaves units out unless they are typed', () => {
  assert.deepEqual(entryBody(entry), {
    body: { schemeCode: 7, kind: 'BUY', tradeDate: '2021-01-01', amount: '10000' },
  });
  assert.equal(entryBody({ ...entry, units: '79.996' }).body!.units, '79.996');
});

test('money taken out needs its units, and units have at most four places', () => {
  assert.match(entryBody({ ...entry, kind: 'SELL' }).problem!, /units/i);
  assert.match(entryBody({ ...entry, units: '1.00001' }).problem!, /units/i);
  assert.match(entryBody({ ...entry, tradeDate: '' }).problem!, /date/i);
});

const row: Transaction = {
  id: 'a',
  sipId: 's',
  dueDate: '2021-01-05',
  schemeCode: 7,
  kind: 'BUY',
  tradeDate: '2021-01-05',
  amount: '10000.00',
  status: 'ALLOTTED',
  payment: null,
  units: '100.000',
  unitsSource: 'NAV',
  nav: '100.0000',
  navDate: '2021-01-05',
};

test('a correction sends only what was changed', () => {
  const form = { tradeDate: row.tradeDate, amount: '10000', units: '' };

  assert.match(changeBody(row, form).problem!, /nothing/i);
  assert.deepEqual(changeBody(row, { ...form, units: '99.995' }), { body: { units: '99.995' } });
  assert.deepEqual(changeBody(row, { ...form, tradeDate: '2021-01-06' }), { body: { tradeDate: '2021-01-06' } });
  assert.deepEqual(changeBody(row, { ...form, amount: '9999.50' }), { body: { amount: '9999.50' } });
});

test('units already entered are not sent again', () => {
  const entered = { ...row, unitsSource: 'ENTERED' as const };
  const form = { tradeDate: row.tradeDate, amount: row.amount, units: '100' };

  assert.match(changeBody(entered, form).problem!, /nothing/i);
  // Units worked out from a price and then typed are fixed from then on, so they are sent.
  assert.deepEqual(changeBody(row, form), { body: { units: '100' } });
});

test('the newest entry comes first', () => {
  const older = { ...row, id: 'o', tradeDate: '2020-01-01' };

  assert.deepEqual(latestFirst([older, row]).map((one) => one.id), ['a', 'o']);
});
