import { useState, type ReactNode } from 'react';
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
import { pageImageAddress, plainReason } from './reader.ts';
import { figureText, ITEMS } from './stocks.ts';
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
  return (
    <section className="card" aria-label={`${company}, year to ${formatDate(statement.periodEnd)}`}>
      <h2>
        {company} <Tag kind="warn">Held</Tag>
      </h2>
      <p className="lab">
        Year to {formatDate(statement.periodEnd)} &middot;{' '}
        {statement.basis === 'CONSOLIDATED' ? 'whole group' : 'company alone'} &middot; from{' '}
        {ORIGINS[statement.origin]}
        {document && `, ${document.originalName}`}
      </p>
      {statement.holdReasons.map((reason) => (
        <p key={reason}>{plainReason(reason)}</p>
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
                  <td>
                    <Place statement={statement} figure={figure} />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className="lab">Money is in ₹ crore.</p>
      </details>
      {statement.origin === 'PDF' && (
        <p>
          <a href={`#/companies/${encodeURIComponent(statement.companyId)}/reports`}>See the reading and its pages &rarr;</a>
        </p>
      )}
      <p className="lab">Your accepted figures are not changed while this waits.</p>
      <Decision statement={statement}>
        {document?.status === 'STORED' && (
          <a href={documentAddress(document.id)} download>
            Open the document
          </a>
        )}
      </Decision>
    </section>
  );
}

const ORIGINS: Record<Statement['origin'], string> = {
  SHEET: 'a filled sheet',
  XBRL: 'a results file',
  PDF: 'a PDF report',
};

/** Where a figure came from; a page of a PDF report links to its picture. */
export function Place({ statement, figure }: { statement: Statement; figure: Statement['figures'][number] }) {
  if (figure.page === null) {
    return figure.tag;
  }
  return statement.origin === 'PDF' ? (
    <a href={pageImageAddress(statement.documentId, figure.page)} target="_blank" rel="noreferrer">
      page {figure.page}
    </a>
  ) : (
    `page ${figure.page}`
  );
}

/** Accept or reject a held statement. */
export function Decision({ statement, children }: { statement: Statement; children?: ReactNode }) {
  const [note, setNote] = useState('');
  const { blocked, problem, send } = useSend(() => undefined);
  return (
    <>
      <label className="field">
        <span className="lab">Your note (needed to accept)</span>
        <textarea rows={2} maxLength={2000} placeholder="What did you check in the report?" value={note} onChange={(event) => setNote(event.target.value)} />
      </label>
      <div className="actions">
        <button type="button" className="act fill" disabled={blocked || note.trim() === ''} onClick={() => send(() => acceptStatement(statement.id, note.trim()))}>
          Accept with note
        </button>
        <Reject statement={statement} note={note.trim() || null} />
        {children}
      </div>
      {problem && <p role="alert">{problem}</p>}
    </>
  );
}

/** Asked twice, because it cannot be undone from the site. */
export function Reject({ statement, note = null }: { statement: Statement; note?: string | null }) {
  const [asking, setAsking] = useState(false);
  const { blocked, problem, send } = useSend(() => setAsking(false));
  return (
    <>
      {asking ? (
        <>
          <button type="button" className="act fill" disabled={blocked} onClick={() => send(() => rejectStatement(statement.id, note))}>
            Yes, reject
          </button>
          <button type="button" className="act" onClick={() => setAsking(false)}>
            Cancel
          </button>
        </>
      ) : (
        <button type="button" className="act" disabled={blocked} onClick={() => setAsking(true)}>
          Reject
        </button>
      )}
      {problem && <p role="alert">{problem}</p>}
    </>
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
