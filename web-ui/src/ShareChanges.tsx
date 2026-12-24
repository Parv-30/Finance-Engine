import { useState } from 'react';
import { addAction, cancelAction, companyActions, type ActionKind, type Company, type CorporateAction } from './api.ts';
import { formatDate } from './format.ts';
import { Shell } from './forms.tsx';
import { Loaded, Tag } from './parts.tsx';
import { actionBody, ACTIONS, needsRatio, takesFactor, type ActionValues } from './stocks.ts';
import { useReloadable, useSend } from './usePortfolio.ts';

export function ShareChanges({ company }: { company: Company }) {
  const actions = useReloadable((signal) => companyActions(company.id, signal));
  const [adding, setAdding] = useState(false);
  return (
    <>
      <Loaded from={actions}>
        {(rows) => (rows.length === 0 ? <p>None recorded.</p> : rows.map((row) => <Recorded key={row.id} row={row} />))}
      </Loaded>
      <div className="actions">
        <button type="button" className="act" onClick={() => setAdding(true)}>
          Record a change
        </button>
        <span className="lab">A mistake is cancelled, not deleted.</span>
      </div>
      {adding && <ActionForm company={company} onDone={() => setAdding(false)} />}
    </>
  );
}

function ratioText({ kind, ratioFrom, ratioTo, factor }: CorporateAction): string {
  if (kind === 'SPLIT') {
    return `, face value \u20b9 ${ratioFrom} became \u20b9 ${ratioTo}`;
  }
  if (kind === 'BONUS') {
    return `, ${ratioFrom} new for every ${ratioTo} held`;
  }
  return factor ? `, earlier prices multiplied by ${factor}` : '';
}

function Recorded({ row }: { row: CorporateAction }) {
  const [asking, setAsking] = useState(false);
  const { blocked, problem, send } = useSend(() => setAsking(false));
  return (
    <div>
      <p>
        {formatDate(row.exDate)}: {ACTIONS[row.kind]}
        {ratioText(row)} ({row.isin}) {row.cancelledAt && <Tag>Cancelled</Tag>}{' '}
        {!row.cancelledAt && !asking && (
          <button type="button" className="linklike" onClick={() => setAsking(true)}>
            Cancel this record
          </button>
        )}
      </p>
      {asking && (
        <div className="confirm" role="group" aria-label="Confirm">
          <p>Adjusted prices and scores will be worked out without this change.</p>
          <div className="actions">
            <button type="button" className="act fill" disabled={blocked} onClick={() => send(() => cancelAction(row.id))}>
              Yes, cancel it
            </button>
            <button type="button" className="act" onClick={() => setAsking(false)}>
              Keep it
            </button>
          </div>
        </div>
      )}
      {problem && <p role="alert">{problem}</p>}
    </div>
  );
}

function ActionForm({ company, onDone }: { company: Company; onDone: () => void }) {
  const [values, setValues] = useState<ActionValues>({
    isin: company.isins[0]?.isin ?? '',
    exDate: '',
    kind: 'SPLIT',
    ratioFrom: '',
    ratioTo: '',
    factor: '',
    newIsin: '',
    sourceUrl: '',
  });
  const set = (change: Partial<ActionValues>) => setValues((last) => ({ ...last, ...change }));
  const text = (label: string, key: 'exDate' | 'ratioFrom' | 'ratioTo' | 'factor' | 'newIsin' | 'sourceUrl', type = 'text') => (
    <label className="field">
      <span className="lab">{label}</span>
      <input type={type} data-label={label} autoComplete="off" value={values[key]} onChange={(event) => set({ [key]: event.target.value })} />
    </label>
  );
  const split = values.kind === 'SPLIT';

  return (
    <Shell title="Record a change to the shares" check={() => actionBody(values)} save={(body) => addAction(company.id, body)} onSaved={onDone} onCancel={onDone}>
      <div className="pair">
        <label className="field">
          <span className="lab">What happened</span>
          <select value={values.kind} onChange={(event) => set({ kind: event.target.value as ActionKind })}>
            {Object.entries(ACTIONS).map(([kind, name]) => (
              <option key={kind} value={kind}>
                {name}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          <span className="lab">Share code</span>
          <select value={values.isin} onChange={(event) => set({ isin: event.target.value })}>
            {company.isins.map(({ isin }) => (
              <option key={isin}>{isin}</option>
            ))}
          </select>
        </label>
        {text('Date it took effect', 'exDate', 'date')}
        {needsRatio(values.kind) && text(split ? 'Old face value' : 'New shares given', 'ratioFrom')}
        {needsRatio(values.kind) && text(split ? 'New face value' : 'For this many held', 'ratioTo')}
        {takesFactor(values.kind) && text('Multiply earlier prices by (leave empty if not known)', 'factor')}
        {text('New share code (only if it changed)', 'newIsin')}
        {text('Source web address of the announcement (required)', 'sourceUrl')}
      </div>
    </Shell>
  );
}
