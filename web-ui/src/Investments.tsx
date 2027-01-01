import { useState } from 'react';
import {
  deleteTransaction,
  portfolioSummary,
  post,
  sips,
  transactions,
  updateTransaction,
  type Scheme,
  type Sip,
  type Transaction,
} from './api.ts';
import { EditEntryForm, EditSipForm, NewEntryForm, NewSipForm } from './forms.tsx';
import { History } from './EntryHistory.tsx';
import { formatDate, formatNav } from './format.ts';
import { formatMoney, formatUnits, latestFirst, localDate, paymentStatus, shortSellNote, sipStatus } from './portfolio.ts';
import { closeOnly } from './saving.ts';
import { fundName, useReloadable, useSaving, useSchemes, useSend } from './usePortfolio.ts';

const PAGE = 12;

const loadAll = (signal: AbortSignal) =>
  Promise.all([sips(signal), transactions(signal), portfolioSummary(signal)]);

type NameOf = (code: number) => Scheme | undefined;

export function Investments() {
  const loaded = useReloadable(loadAll);
  const [adding, setAdding] = useState<'sip' | 'entry' | null>(null);
  const saving = useSaving();
  const [plans, rows] = loaded.value ?? [[], []];
  const short = shortSellNote(loaded.value?.[2].funds.flatMap((fund) => fund.shortSells) ?? [], rows);
  const nameOf = useSchemes([...plans, ...rows].map((item) => item.schemeCode));
  const form = (name: 'sip' | 'entry') => ({
    onSaved: () => setAdding(closeOnly(name)),
    onCancel: () => setAdding(null),
  });

  return (
    <>
      <h1>Investments</h1>
      <p className="lab">What you have put in.</p>
      <div className="actions">
        <button type="button" className="act fill" disabled={saving} onClick={() => setAdding('sip')}>
          Add SIP
        </button>
        <button type="button" className="act" disabled={saving} onClick={() => setAdding('entry')}>
          Add one-time entry
        </button>
      </div>
      {adding === 'sip' && <NewSipForm {...form('sip')} />}
      {adding === 'entry' && <NewEntryForm {...form('entry')} />}
      {loaded.failed && <p role="alert">The list could not be loaded. Reload the page and try again.</p>}
      {!loaded.failed && !loaded.value && (
        <p className="lab" role="status">
          Loading&hellip;
        </p>
      )}
      {loaded.value && (
        <>
          {short && (
            <p className="note" role="alert">
              {short}
            </p>
          )}
          <Plans plans={plans} nameOf={nameOf} />
          {plans.length > 0 && <PastPrices />}
          <Entries rows={rows} nameOf={nameOf} />
        </>
      )}
    </>
  );
}

const loadPastPrices = () => post('/api/v1/marketdata/nav-jobs', { kind: 'BACKFILL' });

const REFUSALS: Record<string, string> = {
  'A job is unfinished': 'Past prices or a reload is already running. Wait for it to finish.',
  'Backfill is switched off': 'Loading past prices is switched off in the settings.',
  'No NAV history has been collected yet; run the daily collection first':
    'Run the daily price download on the Engine page first.',
};

export const loadRefusal = (reason: string) => REFUSALS[reason] ?? reason;

function PastPrices() {
  const [asking, setAsking] = useState(false);
  const [started, setStarted] = useState(false);
  const { blocked, problem, send } = useSend(() => setStarted(true));

  return (
    <>
      <LoadPastPrices
        asking={asking}
        blocked={blocked}
        onAsk={(next) => {
          setStarted(false);
          setAsking(next);
        }}
        onStart={() => {
          setAsking(false);
          send(loadPastPrices);
        }}
      />
      {started && (
        <p role="status">
          Started. It downloads slowly and carries on while the app is running. See the Engine page for progress.
        </p>
      )}
      {problem && <p role="alert">{loadRefusal(problem)}</p>}
    </>
  );
}

interface LoadProps {
  asking: boolean;
  blocked: boolean;
  onAsk: (asking: boolean) => void;
  onStart: () => void;
}

/** Only the owner starts this (ADR 0021), so it says the risk and asks first. */
export function LoadPastPrices({ asking, blocked, onAsk, onStart }: LoadProps) {
  if (!asking) {
    return (
      <div className="actions">
        <button type="button" className="act" disabled={blocked} onClick={() => onAsk(true)}>
          Load past prices
        </button>
        <span className="lab">For the funds you have a SIP in, back to your first SIP date.</span>
      </div>
    );
  }
  return (
    <div className="confirm" role="group" aria-label="Confirm loading past prices">
      <p>
        This downloads past prices from the publisher&rsquo;s website, at least 2 minutes apart. No permission for this
        has been obtained, so you do it at your own risk. Load them?
      </p>
      <div className="actions">
        <button type="button" className="act fill" disabled={blocked} onClick={onStart}>
          Yes, load them
        </button>
        <button type="button" className="act" onClick={() => onAsk(false)}>
          Cancel
        </button>
      </div>
    </div>
  );
}

function Plans({ plans, nameOf }: { plans: Sip[]; nameOf: NameOf }) {
  const saving = useSaving();
  const [open, setOpen] = useState<string | null>(null);
  const [editing, setEditing] = useState<string | null>(null);
  const [past, setPast] = useState(false);
  const today = localDate(new Date());

  return (
    <section className="list" aria-label="SIPs">
      <h2>SIPs</h2>
      {plans.length === 0 && <p>No SIP is recorded yet.</p>}
      {plans.length > 0 && (
        <div className="row plans head">
          <span>Fund</span>
          <span>Amount</span>
          <span>Day</span>
          <span>Status</span>
        </div>
      )}
      {plans.map((plan) => (
        <div key={plan.id}>
          <button
            type="button"
            className="row plans"
            disabled={saving}
            aria-expanded={open === plan.id}
            onClick={() => {
              setOpen(open === plan.id ? null : plan.id);
              setEditing(null);
              setPast(false);
            }}
          >
            <span>{fundName(nameOf(plan.schemeCode), plan.schemeCode)}</span>
            <span data-name="Amount">{formatMoney(plan.amount)}</span>
            <span data-name="Day">{plan.dayOfMonth}</span>
            <span data-name="Status">{sipStatus(plan, today)}</span>
          </button>
          {open === plan.id &&
            (editing === plan.id ? (
              <EditSipForm
                sip={plan}
                onSaved={() => setEditing(closeOnly(plan.id))}
                onCancel={() => setEditing(null)}
              />
            ) : (
              <div className="more">
                <p>
                  Started {formatDate(plan.startDate)}
                  {plan.endDate ? ` \u00b7 End date ${formatDate(plan.endDate)}` : ' \u00b7 No end date'}
                </p>
                <button type="button" className="act" disabled={saving} onClick={() => setEditing(plan.id)}>
                  Change amount or end date
                </button>
                <History id={plan.id} open={past} onToggle={() => setPast(!past)} />
              </div>
            ))}
        </div>
      ))}
    </section>
  );
}

function Entries({ rows, nameOf }: { rows: Transaction[]; nameOf: NameOf }) {
  const saving = useSaving();
  const [shown, setShown] = useState(PAGE);
  const [open, setOpen] = useState<string | null>(null);
  const all = latestFirst(rows);

  return (
    <section className="list" aria-label="Entries">
      <h2>Entries</h2>
      {all.length === 0 && <p>No entry is recorded yet.</p>}
      {all.length > 0 && (
        <div className="row entries head">
          <span>Fund and date</span>
          <span>Amount</span>
          <span>Units</span>
          <span>Status</span>
        </div>
      )}
      {all.slice(0, shown).map((row) => (
        <div key={row.id}>
          <button
            type="button"
            className="row entries"
            disabled={saving}
            aria-expanded={open === row.id}
            onClick={() => setOpen(open === row.id ? null : row.id)}
          >
            <span>
              {fundName(nameOf(row.schemeCode), row.schemeCode)}
              <span className="lab block">
                {formatDate(row.tradeDate)} &middot; {row.sipId ? 'SIP' : 'One-time'}
                {row.kind === 'SELL' && ' \u00b7 Money taken out'}
              </span>
            </span>
            <span data-name="Amount">{formatMoney(row.amount)}</span>
            <span data-name="Units">{row.units === null ? '\u2014' : formatUnits(row.units)}</span>
            <span data-name="Status">{paymentStatus(row)}</span>
          </button>
          {open === row.id && <EntryMore row={row} />}
        </div>
      ))}
      {all.length > shown && (
        <button type="button" className="act older" onClick={() => setShown(shown + PAGE)}>
          Show older entries
        </button>
      )}
    </section>
  );
}

function explain(row: Transaction): string {
  if (row.payment === 'FAILED') {
    return 'This payment failed, so it is not counted.';
  }
  if (row.status === 'SKIPPED') {
    return 'Skipped: this did not happen, so it is not counted.';
  }
  if (row.status === 'PENDING') {
    return (
      'Not counted yet: the fund\u2019s price for this date is not stored, or is not certain. ' +
      'It may still need to be collected or loaded. You can enter the units from your statement instead.'
    );
  }
  if (row.unitsSource === 'ENTERED' || row.nav === null || row.navDate === null) {
    return 'Units as entered from your statement.';
  }
  return `Units worked out from the price ${formatNav(row.nav)} of ${formatDate(row.navDate)}. Your statement may differ slightly.`;
}

function EntryMore({ row }: { row: Transaction }) {
  const saving = useSaving();
  const [mode, setMode] = useState<'view' | 'edit' | 'delete'>('view');
  const [past, setPast] = useState(false);
  const { sending, blocked, problem, send, reset } = useSend(() => setMode('view'));
  const change = (next: typeof mode) => {
    reset();
    setMode(next);
  };

  if (mode === 'edit') {
    return (
      <EditEntryForm
        row={row}
        onSaved={() => setMode('view')}
        onCancel={() => setMode('view')}
      />
    );
  }
  return (
    <div className="more">
      <p>{explain(row)}</p>
      {row.sipId && row.status !== 'SKIPPED' && (
        <p>
          {row.payment === 'CONFIRMED'
            ? 'You confirmed that this payment went through.'
            : 'Not confirmed yet. Check your bank statement: did this payment go through?'}
        </p>
      )}
      {row.dueDate && row.dueDate !== row.tradeDate && <p>It fell due on {formatDate(row.dueDate)}.</p>}
      {mode === 'view' && (
        <div className="actions">
          {row.status === 'SKIPPED' ? (
            <button
              type="button"
              className="act"
              disabled={blocked}
              onClick={() => send(() => updateTransaction(row.id, { skipped: false }))}
            >
              Restore
            </button>
          ) : (
            <>
              <button type="button" className="act" disabled={saving} onClick={() => change('edit')}>
                Enter units or correct
              </button>
              {row.sipId && row.payment !== 'CONFIRMED' && (
                <button
                  type="button"
                  className="act"
                  disabled={blocked}
                  onClick={() => send(() => updateTransaction(row.id, { payment: 'CONFIRMED' }))}
                >
                  Payment went through
                </button>
              )}
              {row.sipId && (
                <button
                  type="button"
                  className="act"
                  disabled={blocked}
                  onClick={() => send(() => updateTransaction(row.id, { payment: 'FAILED' }))}
                >
                  Payment failed: do not count it
                </button>
              )}
            </>
          )}
          {!row.sipId && (
            <button type="button" className="act" disabled={saving} onClick={() => change('delete')}>
              Delete
            </button>
          )}
        </div>
      )}
      {mode === 'delete' && (
        <div className="confirm" role="group" aria-label="Confirm deleting">
          <p>
            Delete the entry of {formatMoney(row.amount)} on {formatDate(row.tradeDate)}? It cannot be brought back.
          </p>
          <div className="actions">
            <button
              type="button"
              className="act fill"
              disabled={blocked}
              onClick={() => send(() => deleteTransaction(row.id))}
            >
              Yes, delete
            </button>
            <button type="button" className="act" disabled={sending} autoFocus onClick={() => change('view')}>
              Cancel
            </button>
          </div>
        </div>
      )}
      {problem && <p role="alert">{problem}</p>}
      <History id={row.id} open={past} onToggle={() => setPast(!past)} />
    </div>
  );
}
