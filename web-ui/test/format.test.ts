import assert from 'node:assert/strict';
import { test } from 'node:test';
import { describeFund, formatDate, formatNav, formatPriceTick, formatTick, staleNote } from '../src/format.ts';

test('a price keeps every digit and gets Indian digit grouping', () => {
  assert.equal(formatNav('51.8113'), '₹ 51.8113');
  assert.equal(formatNav('1234567.50000000000000001'), '₹ 12,34,567.50000000000000001');
  assert.equal(formatNav('1000'), '₹ 1,000');
});

test('a price that is not a plain number is shown as it came', () => {
  assert.equal(formatNav('<b>1</b>'), '₹ <b>1</b>');
});

test('a date is written out without moving it by a time zone', () => {
  assert.equal(formatDate('2026-12-23'), '23 Dec 2026');
  assert.equal(formatDate('2021-01-01'), '1 Jan 2021');
});

test('an axis label is no finer than the step between labels', () => {
  const seconds = Date.UTC(2026, 11, 23) / 1000;

  assert.equal(formatTick(seconds, 86_400), '23 Dec');
  assert.equal(formatTick(seconds, 30 * 86_400), 'Dec 2026');
  assert.equal(formatTick(seconds, 365 * 86_400), '2026');
});

test('a fund is described by what is known of it', () => {
  const fund = { schemeCode: 7, name: 'n', plan: 'Direct', option: null, isinGrowth: null };

  assert.equal(describeFund(fund), 'Direct \u00b7 Code 7');
});

// Local time, as the browser's calendar is what the reader sees.
const on = (day: number, hour = 12) => new Date(2026, 11, day, hour);

test('a price up to five days old is not stale, so a long weekend passes', () => {
  // Priced on Thursday the 17th; Friday and Monday are holidays; read on Tuesday the 22nd.
  for (const day of [17, 18, 20, 21, 22]) {
    assert.equal(staleNote('2026-12-17', on(day)), null, `on the ${day}th`);
  }
});

test('a price more than five days old is said to be stale, with its age', () => {
  assert.equal(staleNote('2026-12-17', on(23)), 'Out of date: this price is 6 days old.');
  assert.equal(staleNote('2025-12-23', on(23)), 'Out of date: this price is 365 days old.');
});

test('the age counts calendar days, whatever the time of day', () => {
  assert.equal(staleNote('2026-12-17', on(22, 23)), null);
  assert.equal(staleNote('2026-12-17', on(23, 0)), 'Out of date: this price is 6 days old.');
});

test('a price dated after today is not called stale', () => {
  assert.equal(staleNote('2026-12-24', on(23)), null);
});

test('a label of the price axis has four decimals', () => {
  assert.equal(formatPriceTick(51.8), '51.8000');
  assert.equal(formatPriceTick(123456.78125), '1,23,456.7813');
});
