import { useState } from 'react';
import { confirmPayments, Refused, type Unconfirmed } from './api.ts';
import { formatMoney } from './portfolio.ts';
import { useSend } from './usePortfolio.ts';

// The server's reasons are written for a page that lists the payments, which this one does not.
const NOTHING_CONFIRMED =
  'Nothing was confirmed, because a payment has changed since it was listed. ' +
  'Your payments are listed under Entries on the Investments page.';

/** A refused question is out of date, so it is closed: asking again takes the payments as they are now. */
export function confirmSeen(ids: string[], onRefused: () => void): Promise<void> {
  return confirmPayments(ids).catch((error: unknown) => {
    if (!(error instanceof Refused)) {
      throw error;
    }
    onRefused();
    throw new Refused(NOTHING_CONFIRMED);
  });
}

export function UnconfirmedPayments({ unconfirmed }: { unconfirmed: Unconfirmed }) {
  // What was listed when the owner asked: a later reload must not add to what gets confirmed.
  const [asked, setAsked] = useState<Unconfirmed | null>(null);
  const { blocked, problem, send, reset } = useSend(() => setAsked(null));

  return (
    <>
      <UnconfirmedView
        unconfirmed={unconfirmed}
        asked={asked}
        blocked={blocked}
        onAsk={(next) => {
          reset();
          setAsked(next);
        }}
        onConfirm={(ids) => send(() => confirmSeen(ids, () => setAsked(null)))}
      />
      {problem && <p role="alert">{problem}</p>}
    </>
  );
}

interface ViewProps {
  unconfirmed: Unconfirmed;
  asked: Unconfirmed | null;
  blocked: boolean;
  onAsk: (asked: Unconfirmed | null) => void;
  onConfirm: (ids: string[]) => void;
}

export function UnconfirmedView({ unconfirmed, asked, blocked, onAsk, onConfirm }: ViewProps) {
  if (unconfirmed.count === 0) {
    return null;
  }
  if (!asked) {
    return (
      <div className="actions">
        <span>{formatMoney(unconfirmed.amount)} of the money invested is not yet confirmed.</span>
        <button type="button" className="act" disabled={blocked} onClick={() => onAsk(unconfirmed)}>
          Confirm all
        </button>
      </div>
    );
  }
  return (
    <div className="confirm" role="group" aria-label="Confirm SIP payments">
      <p>
        {asked.count} SIP {asked.count === 1 ? 'payment' : 'payments'}, {formatMoney(asked.amount)} in total. Only
        confirm if your bank shows these debits.
      </p>
      <div className="actions">
        <button type="button" className="act fill" disabled={blocked} onClick={() => onConfirm(asked.ids)}>
          Yes, confirm
        </button>
        <button type="button" className="act" onClick={() => onAsk(null)}>
          Cancel
        </button>
      </div>
    </div>
  );
}
