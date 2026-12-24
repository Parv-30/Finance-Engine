import { useState } from 'react';
import {
  acceptStatement,
  companies,
  companyDocuments,
  decidePrice,
  documentAddress,
  rejectStatement,
  type HeldPrice,
  type Statement,
} from './api.ts';
import { formatDate } from './format.ts';
import { Tag } from './parts.tsx';
import { figureText, ITEMS, plainCheck } from './stocks.ts';
import { useReloadable, useSend } from './usePortfolio.ts';

export function HeldStatements({ rows }: { rows: Statement[] }) {
  const names = useReloadable(companies);
  return rows.map((statement) => (
    <HeldStatement
      key={statement.id}
      statement={statement}
      company={names.value?.find((company) => company.id === statement.companyId)?.name ?? 'Company'}
    />
  ));
}

function HeldStatement({ statement, company }: { statement: Statement; company: string }) {
  const documents = useReloadable((signal) => companyDocuments(statement.companyId, signal));
  const document = documents.value?.find((one) => one.id === statement.documentId);
  const [note, setNote] = useState('');
  const [rejecting, setRejecting] = useState(false);
  const { blocked, problem, send } = useSend(() => undefined);

  return (
    <section className="card" aria-label={`${company}, year to ${formatDate(statement.periodEnd)}`}>
      <h2>
        {company} <Tag kind="warn">Held</Tag>
      </h2>
      <p className="lab">
        Year to {formatDate(statement.periodEnd)} &middot;{' '}
        {statement.basis === 'CONSOLIDATED' ? 'whole group' : 'company alone'} &middot; from{' '}
        {statement.origin === 'SHEET' ? 'a filled sheet' : 'a results file'}
        {document && `, ${document.originalName}`}
      </p>
      {statement.holdReasons.map((reason) => (
        <p key={reason}>{plainCheck(reason)}.</p>
      ))}
      <details>
        <summary>The figures that arrived</summary>
        <div className="scroll">
          <table>
            <tbody>
              {statement.figures.map((figure) => (
                <tr key={figure.item}>
                  <td>{ITEMS[figure.item] ?? figure.item}</td>
                  <td>{figureText(figure.item, figure.value, statement.unitScale, statement.currency)}</td>
                  <td>{figure.page !== null ? `page ${figure.page}` : figure.tag}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className="lab">Money is in ₹ crore.</p>
      </details>
      <p className="lab">Your accepted figures are not changed while this waits.</p>
      <label className="field">
        <span className="lab">Your note (needed to accept)</span>
        <textarea rows={2} maxLength={2000} placeholder="What did you check in the report?" value={note} onChange={(event) => setNote(event.target.value)} />
      </label>
      <div className="actions">
        <button type="button" className="act fill" disabled={blocked || note.trim() === ''} onClick={() => send(() => acceptStatement(statement.id, note.trim()))}>
          Accept with note
        </button>
        {rejecting ? (
          <>
            <button type="button" className="act fill" disabled={blocked} onClick={() => send(() => rejectStatement(statement.id, note.trim() || null))}>
              Yes, reject
            </button>
            <button type="button" className="act" onClick={() => setRejecting(false)}>
              Cancel
            </button>
          </>
        ) : (
          <button type="button" className="act" disabled={blocked} onClick={() => setRejecting(true)}>
            Reject
          </button>
        )}
        {document?.status === 'STORED' && (
          <a href={documentAddress(document.id)} download>
            Open the document
          </a>
        )}
      </div>
      {problem && <p role="alert">{problem}</p>}
    </section>
  );
}

export function HeldPrices({ rows }: { rows: HeldPrice[] }) {
  return rows.map((row) => <HeldPriceCard key={row.id} row={row} />);
}

function HeldPriceCard({ row }: { row: HeldPrice }) {
  const [asking, setAsking] = useState<'accept' | 'reject' | null>(null);
  const { blocked, problem, send } = useSend(() => setAsking(null));
  return (
    <section className="card" aria-label={`Share price from ${row.fileName}`}>
      <h2>
        Share price <Tag kind="warn">Held</Tag>
      </h2>
      <p className="lab">
        {row.fileName}, line {row.lineNumber}
      </p>
      <p>{row.reason}</p>
      <div className="raw">{row.rawLine}</div>
      {!row.acceptable && <p className="lab">This line cannot be accepted. You can only reject it.</p>}
      {asking === null ? (
        <div className="actions">
          {row.acceptable && (
            <button type="button" className="act fill" onClick={() => setAsking('accept')}>
              Accept
            </button>
          )}
          <button type="button" className="act" onClick={() => setAsking('reject')}>
            Reject
          </button>
        </div>
      ) : (
        <div className="confirm" role="group" aria-label="Confirm your decision">
          <p>
            {asking === 'accept'
              ? 'The price in this line will replace any stored price for that company and day. The old one is kept in the record.'
              : 'No stored price changes. The line leaves this list.'}
          </p>
          <div className="actions">
            <button type="button" className="act fill" disabled={blocked} onClick={() => send(() => decidePrice(row.id, asking))}>
              {asking === 'accept' ? 'Yes, accept' : 'Yes, reject'}
            </button>
            <button type="button" className="act" onClick={() => setAsking(null)}>
              Cancel
            </button>
          </div>
        </div>
      )}
      {problem && <p role="alert">{problem}</p>}
    </section>
  );
}
