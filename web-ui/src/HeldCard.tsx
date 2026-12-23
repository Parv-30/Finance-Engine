import { useState } from 'react';
import { decide, Refused, searchSchemes, storedNav, type HeldRow } from './api.ts';
import { formatDate, formatNav } from './format.ts';
import { acceptWarning, arrivedText, confirmStands, readLine, rejectWarning, whyHeld } from './review.ts';
import { useLoad } from './useLoad.ts';

interface Props {
  row: HeldRow;
  version: number;
  /** Why the server refused the last decision on this row, or null. */
  refusal: string | null;
  onAsk: () => void;
  onRefused: (title: string, message: string) => void;
  onDecided: () => void;
}

type Decision = 'accept' | 'reject';

export function HeldCard({ row, version, refusal, onAsk, onRefused, onDecided }: Props) {
  const facts = readLine(row.rawLine);
  const { code, date, price } = facts;

  const name = useLoad(`${code}`, async (signal) => {
    // The search needs two characters; an exact code comes first in its answer.
    const found = code !== null && String(code).length > 1 ? await searchSchemes(String(code), signal) : [];
    return found.find((scheme) => scheme.schemeCode === code)?.name ?? null;
  });
  const stored = useLoad(`${code} ${date} ${version}`, async (signal) =>
    code !== null && date !== null ? storedNav(code, date, signal) : undefined,
  );
  const saved = stored.state === 'done' ? stored.value : undefined;

  const title =
    (name.state === 'done' && name.value) || (code !== null ? `Fund code ${code}` : 'A line that could not be read');

  return (
    <section className="card" aria-label={title}>
      <h2>{title}</h2>
      <p className="lab">
        {date ? `Price for ${formatDate(date)} \u00b7 ` : ''}Held on{' '}
        {new Date(row.heldAt).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })}
      </p>
      <p>{whyHeld(row.reason)}</p>
      <dl className="prices">
        <div>
          <dt>Saved now</dt>
          <dd>
            {stored.state === 'loading' && 'Looking up\u2026'}
            {stored.state === 'failed' && 'Could not be looked up'}
            {saved === null && 'Nothing saved'}
            {typeof saved === 'string' && formatNav(saved)}
            {stored.state === 'done' && saved === undefined && 'Not known'}
          </dd>
        </div>
        <div>
          <dt>Arrived in the file</dt>
          <dd>{arrivedText(price)}</dd>
        </div>
      </dl>
      <p className="lab">The line as it arrived (line {row.lineNumber} of the file)</p>
      <div className="raw">{row.rawLine}</div>
      <Actions
        acceptText={row.acceptable && saved !== undefined && price ? acceptWarning(row.reason, saved, price) : null}
        acceptable={row.acceptable}
        rejectText={rejectWarning(row.reason, facts, saved)}
        id={row.id}
        refusal={refusal}
        onAsk={onAsk}
        onRefused={(message) => onRefused(title, message)}
        onDecided={onDecided}
      />
    </section>
  );
}

interface ActionsProps {
  id: number;
  acceptable: boolean;
  /** Null while what accepting would change is not known. */
  acceptText: string | null;
  rejectText: string;
  refusal: string | null;
  onAsk: () => void;
  onRefused: (message: string) => void;
  onDecided: () => void;
}

function Actions(props: ActionsProps) {
  const { id, acceptable, acceptText, rejectText, refusal, onAsk, onRefused, onDecided } = props;
  const [asking, setAsking] = useState<Decision | null>(null);
  // The words of the accept confirmation as it was opened.
  const [asked, setAsked] = useState<string | null>(null);
  const [sending, setSending] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);

  // Closed during the render, so that a changed or missing text is never on screen with a yes button.
  if (asking === 'accept' && !sending && !confirmStands(asked, acceptText)) {
    setAsking(null);
  }

  const ask = (decision: Decision) => {
    setProblem(null);
    onAsk();
    setAsked(acceptText);
    setAsking(decision);
  };
  const confirm = (decision: Decision) => {
    if (decision === 'accept' && !confirmStands(asked, acceptText)) {
      return;
    }
    setSending(true);
    decide(id, decision).then(onDecided, (error: unknown) => {
      setSending(false);
      setAsking(null);
      if (error instanceof Refused) {
        onRefused(`Refused: ${error.message}`);
      } else {
        setProblem('The decision could not be confirmed. Reload the page to see where this row stands.');
      }
    });
  };

  return (
    <>
      {!acceptable && <p className="lab">This row cannot be accepted. You can only reject it.</p>}
      {asking === null && (
        <div className="actions">
          {acceptable && (
            <button type="button" className="act fill" disabled={acceptText === null} onClick={() => ask('accept')}>
              Accept
            </button>
          )}
          <button type="button" className="act" onClick={() => ask('reject')}>
            Reject
          </button>
        </div>
      )}
      {asking !== null && (
        <div className="confirm" role="group" aria-label="Confirm your decision">
          <p>{asking === 'accept' ? acceptText : rejectText}</p>
          <div className="actions">
            <button
              type="button"
              className="act fill"
              disabled={sending || (asking === 'accept' && acceptText === null)}
              onClick={() => confirm(asking)}
            >
              {asking === 'accept' ? 'Yes, accept' : 'Yes, reject'}
            </button>
            <button type="button" className="act" disabled={sending} autoFocus onClick={() => setAsking(null)}>
              Cancel
            </button>
          </div>
        </div>
      )}
      {(problem ?? refusal) && <p role="alert">{problem ?? refusal}</p>}
    </>
  );
}
