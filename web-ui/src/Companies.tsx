import { useState } from 'react';
import { companies, COMPANY_LIMIT, companyScore, importPrices, importSheets, scanInbox, type Company, type CompanyScore, type InboxScan, type PriceImport, type SheetImport } from './api.ts';
import { INDUSTRIES } from './companies.ts';
import { CompanyForm } from './CompanyForm.tsx';
import { CompanyPage } from './CompanyPage.tsx';
import { ExplanationPage } from './ExplanationPage.tsx';
import { NotesPage } from './NotesPage.tsx';
import { formatDate } from './format.ts';
import { Loaded, Tag } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { Reports } from './Reports.tsx';
import { attention, BAD_LOANS_NOTE, CAPITAL_SHORT } from './stocks.ts';
import { useReloadable, useSaving, useSend } from './usePortfolio.ts';

interface Props {
  /** The company whose page is open, or null for the list. */
  open: string | null;
  /** The part of the address under that company, for its explanation, its risk notes, or its saved reports and their readings. */
  below?: string;
  /** Held company results, or null while not known. */
  heldResults: number | null;
  theme: string;
}

export function Companies({ open, below, heldResults, theme }: Props) {
  const loaded = useReloadable(companies);
  const saving = useSaving();
  const [panel, setPanel] = useState<'add' | 'files' | null>(null);

  if (open !== null) {
    return (
      <Loaded from={loaded}>
        {(rows) => {
          const company = rows.find((row) => row.id === open);
          if (company && below === 'explanation') {
            return <ExplanationPage key={company.id} company={company} />;
          }
          if (company && below === 'notes') {
            return <NotesPage key={company.id} company={company} />;
          }
          if (company && below) {
            return <Reports key={company.id} company={company} below={below} />;
          }
          return company ? (
            <CompanyPage key={company.id} company={company} theme={theme} />
          ) : (
            <p>
              There is no such company. <a href="#/companies">All companies</a>
            </p>
          );
        }}
      </Loaded>
    );
  }

  return (
    <>
      {Boolean(heldResults) && (
        <div className="strip">
          <span>
            {heldResults === 1 ? '1 company result is' : `${heldResults} company results are`} waiting for your decision
          </span>
          <a href="#/review">Review &rarr;</a>
        </div>
      )}
      <h1>Companies</h1>
      <p className="lab">The companies you chose to study. Open one to see its business, score and warnings.</p>
      <div className="actions">
        <button type="button" className="act fill" disabled={saving} onClick={() => setPanel('add')}>
          Add company
        </button>
        <button type="button" className="act" onClick={() => setPanel(panel === 'files' ? null : 'files')}>
          Bring in files
        </button>
      </div>
      {panel === 'add' && <CompanyForm onSaved={() => setPanel(null)} onCancel={() => setPanel(null)} />}
      {panel === 'files' && <Files />}
      <Loaded from={loaded}>{(rows) => <List rows={rows} />}</Loaded>
    </>
  );
}

function List({ rows }: { rows: Company[] }) {
  if (rows.length === 0) {
    return <p>No company is recorded yet.</p>;
  }
  return (
    <>
      {rows.length === COMPANY_LIMIT && <p className="lab">Only the first {COMPANY_LIMIT} companies by name are shown.</p>}
      <section className="list" aria-label="Companies">
        <div className="row companies head">
          <span>Company</span>
          <span>Score</span>
          <span>Figures to</span>
          <span>Needs attention</span>
        </div>
        {rows.map((company) => (
          <CompanyRow key={company.id} company={company} />
        ))}
      </section>
      <p className="lab">&ldquo;Not known&rdquo; means a figure needed for the score is missing or cannot be used. It never means zero.</p>
    </>
  );
}

function CompanyRow({ company }: { company: Company }) {
  const loaded = useReloadable((signal) => companyScore(company.id, localDate(new Date()), signal));
  const score = loaded.value;
  const waiting = loaded.failed ? 'Could not be loaded' : 'Loading\u2026';
  return (
    <a className="row companies" href={`#/companies/${encodeURIComponent(company.id)}`}>
      <span>
        {company.name}
        <span className="lab block">{INDUSTRIES[company.industry]}</span>
      </span>
      <span data-name="Score">
        {!score && waiting}
        {score && <ScoreCell score={score} />}
      </span>
      <span data-name="Figures to">{score && (score.periodEnd ? formatDate(score.periodEnd) : 'Not known')}</span>
      <span data-name="Needs attention">
        {score && attention(score).length === 0 && <span className="lab">Nothing flagged</span>}
        {score &&
          attention(score).map((text) => (
            <Tag key={text} kind={text === 'Figure missing' ? 'unk' : 'warn'}>
              {text}
            </Tag>
          ))}
      </span>
    </a>
  );
}

export function ScoreCell({ score }: { score: CompanyScore }) {
  return (
    <>
      {score.overall ?? <Tag kind="unk">{score.industry === 'INSURER' ? 'Not scored' : 'Not known'}</Tag>}
      {score.capitalNotIncluded && <span className="lab block">{CAPITAL_SHORT}</span>}
      {score.badLoansCompanyAlone && <span className="lab block">{BAD_LOANS_NOTE}</span>}
    </>
  );
}

type Report = { sheets: SheetImport } | { documents: InboxScan } | { prices: PriceImport };

function Files() {
  const [report, setReport] = useState<Report | null>(null);
  const { blocked, sending, problem, send } = useSend(() => undefined);
  const button = (label: string, request: () => Promise<Report>) => (
    <button
      type="button"
      className="act"
      disabled={blocked}
      onClick={() => {
        setReport(null);
        send(() => request().then(setReport));
      }}
    >
      {label}
    </button>
  );

  return (
    <div className="card">
      <p className="lab">Put files in the folder shown, then press the matching button.</p>
      <p>
        {button('Scan documents folder', async () => ({ documents: await scanInbox() }))} <span className="lab">data/filings/inbox</span>
      </p>
      <p>
        {button('Import filled sheet', async () => ({ sheets: await importSheets() }))} <span className="lab">data/filings/inbox</span>
      </p>
      <p>
        {button('Import share prices', async () => ({ prices: await importPrices() }))} <span className="lab">data/prices/inbox</span>
      </p>
      {sending && <p role="status">Working&hellip;</p>}
      {problem && <p role="alert">{problem}</p>}
      {report && <ReportView report={report} />}
    </div>
  );
}

function ReportView({ report }: { report: Report }) {
  if ('documents' in report) {
    const { added, alreadyStored, refused } = report.documents;
    return (
      <div className="more" role="status">
        <p>
          Documents: {added} added, {alreadyStored} already stored, {refused.length} refused.
        </p>
        {refused.map((one) => (
          <p key={one.file}>
            {one.file}: {one.reason}
          </p>
        ))}
      </div>
    );
  }
  if ('sheets' in report) {
    const { added, unchanged, held, rejected } = report.sheets;
    return (
      <div className="more" role="status">
        <p>
          Statements: {added} accepted, {unchanged} unchanged, {held} held. {held > 0 && <a href="#/review">Review &rarr;</a>}
        </p>
        {rejected.map((one) => (
          <p key={one.file}>
            <b>{one.file} was rejected whole.</b> Nothing from it was saved. {one.problems.join('; ')}
          </p>
        ))}
      </div>
    );
  }
  return (
    <div className="more" role="status">
      {report.prices.files.length === 0 && <p>No price file was found in the folder.</p>}
      {report.prices.files.map((file) => (
        <p key={file.fileName}>
          {file.fileName}:{' '}
          {file.rejected ?? (
            <>
              {file.stored} stored, {file.unchanged} unchanged, {file.held} held. {file.held > 0 && <a href="#/review">Review &rarr;</a>}
            </>
          )}
        </p>
      ))}
    </div>
  );
}
