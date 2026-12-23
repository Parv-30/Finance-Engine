import assert from 'node:assert/strict';
import { test } from 'node:test';
import { describeFund, formatDate, formatNav, formatTick } from '../src/format.ts';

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
