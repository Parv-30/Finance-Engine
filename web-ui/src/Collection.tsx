import { useState } from 'react';
import {
  collectDocuments,
  companyDocuments,
  companySite,
  documentAddress,
  readXbrl,
  saveSite,
  updateDocument,
  type CompanyDocument,
  type DocumentKind,
  type Site,
  type Statement,
} from './api.ts';
import { formatDate } from './format.ts';
import { Shell } from './forms.tsx';
import { Loaded, Tag } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { canCollect, siteBody, siteValues, VERDICTS, withVerdict, type SiteValues } from './stocks.ts';
import { useReloadable, useSend } from './usePortfolio.ts';

const KINDS: Record<DocumentKind, string> = {
  UNKNOWN: 'Not set',
  ANNUAL_REPORT: 'Annual report',
  FINANCIAL_RESULTS: 'Financial results',
  OTHER: 'Other',
};

export function Collection({ companyId }: { companyId: string }) {
  const site = useReloadable(async (signal) => ({ entry: await companySite(companyId, signal) }));
  const documents = useReloadable((signal) => companyDocuments(companyId, signal));
  return (
    <>
      <Loaded from={site}>{({ entry }) => <SiteEntry companyId={companyId} site={entry} />}</Loaded>
      <Loaded from={documents}>{(rows) => <Documents rows={rows} />}</Loaded>
      <p className="lab">
        The engine finds and saves documents. It can also read the figures out of a saved PDF report; what it cannot read
        you type into a sheet. <a href={`#/companies/${encodeURIComponent(companyId)}/reports`}>Saved reports &rarr;</a>
      </p>
    </>
  );
}

function SiteEntry({ companyId, site }: { companyId: string; site: Site | null }) {
  const [editing, setEditing] = useState(false);
  const [started, setStarted] = useState(false);
  const { sending, blocked, problem, send } = useSend(() => undefined);
  const today = localDate(new Date());

  return (
    <>
      <p>
        {site === null && <Tag kind="warn">Not checked yet</Tag>}
        {site && <Tag kind={site.verdict === 'ALLOWED' ? undefined : 'warn'}>{site.verdict ? VERDICTS[site.verdict] : 'Not checked yet'}</Tag>}{' '}
        {site?.riskAcceptedOn && `You accepted the risk on ${formatDate(site.riskAcceptedOn)}. `}
        {site?.termsReadOn && `Terms read on ${formatDate(site.termsReadOn)}. `}
        {site?.termsNote && <span className="typed">{site.termsNote}</span>}
      </p>
      {site?.state === 'BLOCKED' && (
        <>
          <p>
            <Tag kind="warn">Blocked</Tag> {site.blockedReason} Nothing will be fetched until you reactivate it.
          </p>
          <button
            type="button"
            className="act"
            disabled={blocked}
            onClick={() => send(() => saveSite(companyId, siteBody(siteValues(site), today, true).body!))}
          >
            Reactivate after checking
          </button>
        </>
      )}
      <div className="actions">
        <button
          type="button"
          className="act fill"
          disabled={blocked || !canCollect(site)}
          onClick={() => {
            setStarted(false);
            send(() => collectDocuments(companyId).then(() => setStarted(true)));
          }}
        >
          {sending ? 'Working\u2026' : 'Collect documents now'}
        </button>
        <button type="button" className="act" onClick={() => setEditing(true)}>
          Edit the site approval
        </button>
      </div>
      {started && <p role="status">Collection has started. Reload the page in a minute to see what it found.</p>}
      {problem && <p role="alert">{problem}</p>}
      {editing && <SiteForm companyId={companyId} site={site} onSaved={() => setEditing(false)} onCancel={() => setEditing(false)} />}
    </>
  );
}

export function SiteForm(props: { companyId: string; site: Site | null; onSaved: () => void; onCancel: () => void }) {
  const { companyId, site, onSaved, onCancel } = props;
  const [values, setValues] = useState(() => siteValues(site));
  const set = (change: Partial<SiteValues>) => setValues((last) => ({ ...last, ...change }));
  const text = (label: string, key: 'listingUrl' | 'hosts' | 'termsUrl' | 'termsReadOn', type = 'text') => (
    <label className="field">
      <span className="lab">{label}</span>
      <input type={type} data-label={label} autoComplete="off" value={values[key]} onChange={(event) => set({ [key]: event.target.value })} />
    </label>
  );

  return (
    <Shell
      title="Site approval"
      check={() => siteBody(values, localDate(new Date()), false)}
      save={(body) => saveSite(companyId, body)}
      onSaved={onSaved}
      onCancel={onCancel}
    >
      <div className="pair">
        {text('Investor page address', 'listingUrl')}
        {text('Other hosts its documents come from', 'hosts')}
        {text('Terms page address', 'termsUrl')}
        {text('Date you read the terms', 'termsReadOn', 'date')}
      </div>
      <label className="field">
        <span className="lab">What the clause says</span>
        <textarea rows={2} value={values.termsNote} onChange={(event) => set({ termsNote: event.target.value })} />
      </label>
      <fieldset className="field">
        <legend className="lab">What do the terms say?</legend>
        {Object.entries(VERDICTS).map(([verdict, name]) => (
          <label key={verdict} className="choice">
            <input type="radio" name="verdict" checked={values.verdict === verdict} onChange={() => setValues((last) => withVerdict(last, verdict as keyof typeof VERDICTS))} />{' '}
            {name}
          </label>
        ))}
        <label className="choice">
          <input
            type="checkbox"
            disabled={values.verdict !== 'UNCLEAR'}
            checked={values.acceptRisk}
            onChange={(event) => set({ acceptRisk: event.target.checked })}
          />{' '}
          If
          unclear: I accept the risk for this site
        </label>
      </fieldset>
      <p className="lab">
        A terms page you could not open counts as not read. Changing either address clears the approval. Some stock exchange
        sites are refused whatever is entered here.
      </p>
    </Shell>
  );
}

function Documents({ rows }: { rows: CompanyDocument[] }) {
  const [editing, setEditing] = useState<string | null>(null);
  const [read, setRead] = useState<Statement[] | null>(null);
  const { blocked, problem, send } = useSend(() => undefined);
  const edited = rows.find((row) => row.id === editing);
  if (rows.length === 0) {
    return <p>No document is stored for this company.</p>;
  }
  return (
    <>
      <div className="scroll">
        <table>
          <thead>
            <tr>
              <th>Document</th>
              <th>Kind</th>
              <th>Published</th>
              <th>State</th>
              <th>Actions</th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.id}>
                <td>
                  {row.status === 'STORED' ? (
                    <a href={documentAddress(row.id)} download>
                      {row.originalName}
                    </a>
                  ) : (
                    row.originalName
                  )}
                </td>
                <td>{row.kind === 'UNKNOWN' ? <Tag kind="unk">Not set</Tag> : KINDS[row.kind]}</td>
                <td>{row.publishedOn ? formatDate(row.publishedOn) : <Tag kind="unk">Unknown</Tag>}</td>
                <td>
                  {row.status === 'STORED' ? 'Saved' : 'Listed, not downloaded yet'}
                  {row.problem && <span className="lab block">{row.problem}</span>}
                </td>
                <td>
                  <button type="button" className="linklike" onClick={() => setEditing(row.id)}>
                    Set kind and date
                  </button>
                  {row.status === 'STORED' && /\.(xml|xbrl)$/i.test(row.originalName) && (
                    <>
                      {' '}
                      <button
                        type="button"
                        className="linklike"
                        disabled={blocked}
                        onClick={() => {
                          setRead(null);
                          send(() => readXbrl(row.id).then(setRead));
                        }}
                      >
                        Read its figures
                      </button>
                    </>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {read && (
        <p role="status">
          {read.length === 0 && 'Nothing new was found in the file.'}
          {read.map((statement) => (
            <span key={statement.id} className="block">
              Year to {formatDate(statement.periodEnd)}:{' '}
              {statement.status === 'HELD' ? <a href="#/review">held for your decision</a> : 'accepted'}
            </span>
          ))}
        </p>
      )}
      {problem && <p role="alert">{problem}</p>}
      {edited && <DocumentForm key={edited.id} row={edited} onDone={() => setEditing(null)} />}
    </>
  );
}

function DocumentForm({ row, onDone }: { row: CompanyDocument; onDone: () => void }) {
  const [kind, setKind] = useState(row.kind);
  const [publishedOn, setPublishedOn] = useState(row.publishedOn ?? '');
  return (
    <Shell
      title={`Change ${row.originalName}`}
      check={() => ({ body: { kind, publishedOn: publishedOn || null } })}
      save={(body) => updateDocument(row.id, body)}
      onSaved={onDone}
      onCancel={onDone}
    >
      <label className="field">
        <span className="lab">Kind</span>
        <select value={kind} onChange={(event) => setKind(event.target.value as DocumentKind)}>
          {Object.entries(KINDS).map(([value, name]) => (
            <option key={value} value={value}>
              {name}
            </option>
          ))}
        </select>
      </label>
      <label className="field">
        <span className="lab">Published on (leave empty if the source does not say)</span>
        <input type="date" data-label="Published on" value={publishedOn} onChange={(event) => setPublishedOn(event.target.value)} />
      </label>
    </Shell>
  );
}
