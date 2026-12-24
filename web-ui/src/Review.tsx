import { useState } from 'react';
import { HELD_LIMIT, type HeldPrice, type Statement } from './api.ts';
import { HeldPrices, HeldStatements } from './HeldCompanies.tsx';
import { HeldCard } from './HeldCard.tsx';
import { CheckedStatements } from './Reports.tsx';
import { goneRefusals, openRows, type Refusal } from './review.ts';
import type { Held } from './useHeld.ts';
import type { Reloadable } from './usePortfolio.ts';

interface Props {
  held: Held;
  statements: Reloadable<Statement[]>;
  prices: Reloadable<HeldPrice[]>;
}

export function Review({ held, statements, prices }: Props) {
  const openPrices = prices.value?.filter((row) => row.resolution === null);
  const open = held.rows && openRows(held.rows);
  // Kept here, because a refused row may be gone from the list once it is loaded again.
  const [refusals, setRefusals] = useState<Refusal[]>([]);
  const others = (id: number) => (all: Refusal[]) => all.filter((refusal) => refusal.id !== id);

  return (
    <>
      <h1>Waiting for you</h1>
      <p className="lab">What the engine would not use without your decision. Your good figures stay as they are meanwhile.</p>
      <p className="lab">
        <a href="#/review/accuracy">How accurate is the report reader? &rarr;</a>
      </p>
      {goneRefusals(refusals, open ?? []).map((refusal) => (
        <p key={refusal.id} role="alert" ref={(element) => element?.scrollIntoView({ block: 'nearest' })}>
          {refusal.title}: {refusal.message}
        </p>
      ))}
      {held.failed && <p role="alert">The list could not be loaded. Reload the page and try again.</p>}
      {!held.failed && !open && (
        <p className="lab" role="status">
          Loading&hellip;
        </p>
      )}
      {(statements.failed || prices.failed) && (
        <p role="alert">Held company results or share prices could not be loaded. Reload the page and try again.</p>
      )}
      {open?.length === 0 && statements.value?.length === 0 && openPrices?.length === 0 && (
        <p role="status">Nothing is waiting for you.</p>
      )}
      {statements.value && <HeldStatements rows={statements.value} />}
      {openPrices && <HeldPrices rows={openPrices} />}
      {open?.length === HELD_LIMIT && (
        <p className="lab">Only the newest {HELD_LIMIT} are shown. More appear as you decide these.</p>
      )}
      {open?.map((row) => (
        <HeldCard
          key={row.id}
          row={row}
          version={held.version}
          refusal={refusals.find((refusal) => refusal.id === row.id)?.message ?? null}
          onAsk={() => setRefusals(others(row.id))}
          onRefused={(title, message) => {
            setRefusals((all) => [...others(row.id)(all), { id: row.id, title, message }]);
            held.reload();
          }}
          onDecided={held.reload}
        />
      ))}
      <CheckedStatements />
    </>
  );
}
