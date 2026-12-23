import { useState } from 'react';
import { HELD_LIMIT } from './api.ts';
import { HeldCard } from './HeldCard.tsx';
import { goneRefusals, openRows, type Refusal } from './review.ts';
import type { Held } from './useHeld.ts';

export function Review({ held }: { held: Held }) {
  const open = held.rows && openRows(held.rows);
  // Kept here, because a refused row may be gone from the list once it is loaded again.
  const [refusals, setRefusals] = useState<Refusal[]>([]);
  const others = (id: number) => (all: Refusal[]) => all.filter((refusal) => refusal.id !== id);

  return (
    <>
      <h1>Waiting for you</h1>
      <p className="lab">Prices the engine would not save without your decision.</p>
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
      {open?.length === 0 && <p role="status">Nothing is waiting for you.</p>}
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
    </>
  );
}
