import assert from 'node:assert/strict';
import { test } from 'node:test';
import { Failed, Refused } from '../src/api.ts';
import { closeOnly, createGate, halfTypedDate, outcomeOf } from '../src/saving.ts';

test('a lost connection, a server fault or an unreadable answer leaves a save unconfirmed', () => {
  for (const error of [new TypeError('Failed to fetch'), new Failed(500), new Failed(503), new SyntaxError('bad')]) {
    assert.equal(outcomeOf(error), 'unconfirmed', String(error));
  }
});

test('a no from the server is not unconfirmed', () => {
  assert.equal(outcomeOf(new Refused('There is no such fund')), 'refused');
  assert.equal(outcomeOf(new Failed(401)), 'rejected');
  assert.equal(outcomeOf(new Failed(403)), 'rejected');
});

test('one change is sent at a time, wherever it was started', () => {
  const gate = createGate();
  let told = 0;
  const leave = gate.subscribe(() => told++);

  assert.equal(gate.start(), true);
  assert.equal(gate.busy(), true);
  assert.equal(gate.start(), false);
  assert.equal(gate.ended(), 0);

  gate.end();
  assert.equal(gate.busy(), false);
  // The count tells the lists to load again, also those opened while the save was under way.
  assert.equal(gate.ended(), 1);
  assert.equal(told, 2);
  leave();
  assert.equal(gate.start(), true);
  assert.equal(told, 2);
});

test('a save closes its own form and no other', () => {
  assert.equal(closeOnly('sip')('sip'), null);
  assert.equal(closeOnly('sip')('entry'), 'entry');
  assert.equal(closeOnly('sip')(null), null);
});

const input = (type: string, badInput: boolean, label = 'End date') => ({
  type,
  validity: { badInput },
  dataset: { label },
});

test('a half-typed date is refused by name, though its value reads as empty', () => {
  assert.equal(
    halfTypedDate([input('text', false), input('date', false, 'Start date'), input('date', true)]),
    'The date in \u201cEnd date\u201d is not complete. Finish it, or clear it.',
  );
});

test('whole and empty dates pass, and so do buttons', () => {
  assert.equal(halfTypedDate([input('date', false), input('text', true), { type: 'submit' }, {}]), null);
});
