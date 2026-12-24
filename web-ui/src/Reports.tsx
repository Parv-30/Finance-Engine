import { useEffect, useState } from 'react';
import {
  companies,
  companyDocuments,
  companyStatements,
  pdfRead,
  pdfReads,
  READ_LIMIT,
  readingSheet,
  documentAddress,
  Refused,
  startRead,
  type Company,
  type CompanyDocument,
  type Read,
  type ReadDetail,
  type ReadLine,
  type Statement,
} from './api.ts';
import { formatDate } from './format.ts';
import { Decision, Reject } from './HeldCompanies.tsx';
import { Help, Loaded, Tag } from './parts.tsx';
import {
  figureRows,
  outcome,
  OWNER_DECIDES,
  pageImageAddress,
  plainEvidence,
  plainReason,
  plainRefusal,
  readBody,
  reasonsOf,
  statementOutcome,
  unfinished,
  type ReadValues,
} from './reader.ts';
import { figureText, ITEMS } from './stocks.ts';
import { useReloadable, useSend } from './usePortfolio.ts';

const POLL_MILLIS = 3000;

const basisWords = (basis: string) => (basis === 'CONSOLIDATED' ? 'whole group' : 'company alone');

const reportsAddress = (companyId: string) => `#/companies/${encodeURIComponent(companyId)}/reports`;
const readingAddress = (companyId: string, readId: string) => `${reportsAddress(companyId)}/${encodeURIComponent(readId)}`;

/** The pages under a company's saved reports: the list, one reading, and one of its figures on its page. */
export function Reports({ company, below }: { company: Company; below: string }) {
  const [, readId, , figure] = below.split('/');
  useEffect(toTop, [below]);
  if (!readId) {
    return <SavedReports company={company} />;
  }
  const id = decoded(readId);
  if (id === null) {
    return (
      <p>
        There is no such reading. <a href={reportsAddress(company.id)}>Saved reports</a>
      </p>
    );
  }
  return <Reading key={id} company={company} readId={id} figure={figure === undefined ? null : Number(figure)} />;
}

/** A block body: an effect must not return what scrollTo does, which in current browsers is a promise. */
export function toTop(): void {
  window.scrollTo(0, 0);
}

/** Null for a hand-typed address that is not one. */
function decoded(part: string): string | null {
  try {
    return decodeURIComponent(part);
  } catch {
    return null;
  }
}

/** A reading takes a while: asks again until it has ended, also after a request that failed. */
export function keepAsking(waiting: boolean, again: () => void): (() => void) | undefined {
  if (!waiting) {
    return undefined;
  }
  const timer = setInterval(again, POLL_MILLIS);
  return () => clearInterval(timer);
}

function SavedReports({ company }: { company: Company }) {
  const [tick, setTick] = useState(0);
  const loaded = useReloadable(async (signal) => {
    const [documents, reads, statements] = await Promise.all([
      companyDocuments(company.id, signal),
      pdfReads(signal),
      companyStatements(company.id, signal),
    ]);
    return { documents, reads, statements };
  }, tick);
  const waiting = loaded.value?.reads.some(unfinished);

  useEffect(() => keepAsking(Boolean(waiting), () => setTick((last) => last + 1)), [waiting]);

  return (
    <>
      <p>
        <a href={`#/companies/${encodeURIComponent(company.id)}`}>&larr; {company.name}</a>
      </p>
      <h1>Saved reports</h1>
      <p className="lab">
        The engine can read the figures out of a report you saved. It runs on this computer and sends nothing anywhere.{' '}
        <Help about="reading">
          It reads each page in two different ways and checks that the sums add up. If anything is in doubt, the figures
          wait for you. It works on reports with real text, not on scanned pictures of pages.
        </Help>
      </p>
      <Loaded from={loaded}>{(value) => <ReportList company={company} {...value} />}</Loaded>
    </>
  );
}

interface ListProps {
  company: Company;
  documents: CompanyDocument[];
  /** Newest first. */
  reads: Read[];
  statements: Statement[];
}

export function ReportList({ company, documents, reads, statements }: ListProps) {
  const [open, setOpen] = useState<string | null>(null);
  const reports = documents.filter((row) => row.status === 'STORED' && /\.pdf$/i.test(row.originalName));
  if (reports.length === 0) {
    return <p>No PDF report is saved for this company.</p>;
  }
  return (
    <>
      {reports.map((report) => {
        const own = reads.filter((read) => read.documentId === report.id);
        const latest = outcome(own[0], statements);
        return (
          <section key={report.id} className="card" aria-label={report.originalName}>
            <p>
              <a href={documentAddress(report.id)} download>
                {report.originalName}
              </a>{' '}
              <Tag kind={latest.kind}>{latest.text}</Tag>
            </p>
            {own.map((read) => {
              const stands = outcome(read, statements);
              return (
                <p key={read.id} className="lab">
                  <a href={readingAddress(company.id, read.id)}>
                    Year to {formatDate(read.periodEnd)}, {basisWords(read.basis)}
                  </a>
                  : {stands.text}
                </p>
              );
            })}
            {open === report.id ? (
              <ReadForm documentId={report.id} onDone={() => setOpen(null)} />
            ) : (
              <button type="button" className="act" onClick={() => setOpen(report.id)}>
                Read figures
              </button>
            )}
          </section>
        );
      })}
      <p className="lab">Only one report is read at a time. A reading started here shows above, and updates by itself.</p>
      {reads.length === READ_LIMIT && <p className="lab">Only the newest {READ_LIMIT} readings are looked at.</p>}
    </>
  );
}

function ReadForm({ documentId, onDone }: { documentId: string; onDone: () => void }) {
  const [values, setValues] = useState<ReadValues>({ periodEnd: '', basis: 'CONSOLIDATED', balanceSheet: '', profitAndLoss: '' });
  const set = (change: Partial<ReadValues>) => setValues((last) => ({ ...last, ...change }));
  const { blocked, problem, setProblem, send } = useSend(onDone);
  const start = () => {
    const checked = readBody(values);
    if (!checked.body) {
      setProblem(checked.problem!);
      return;
    }
    send(() =>
      startRead(documentId, checked.body!).catch((error: unknown) => {
        throw error instanceof Refused && error.message === 'Another read is unfinished'
          ? new Refused('Another report is being read. Try again when it has finished.')
          : error;
      }),
    );
  };
  const pages = (label: string, key: 'balanceSheet' | 'profitAndLoss') => (
    <label className="field">
      <span className="lab">{label}</span>
      <input placeholder="Leave empty to let the engine find them, or 88-89" value={values[key]} onChange={(event) => set({ [key]: event.target.value })} />
    </label>
  );
  return (
    <>
      <div className="pair">
        <label className="field">
          <span className="lab">Year ending</span>
          <input type="date" value={values.periodEnd} onChange={(event) => set({ periodEnd: event.target.value })} />
        </label>
        <label className="field">
          <span className="lab">Which figures</span>
          <select value={values.basis} onChange={(event) => set({ basis: event.target.value as ReadValues['basis'] })}>
            <option value="CONSOLIDATED">Whole group (the company and the companies it owns)</option>
            <option value="STANDALONE">The company alone</option>
          </select>
        </label>
        {pages('Pages of what it has and owes (optional)', 'balanceSheet')}
        {pages('Pages of sales and profit (optional)', 'profitAndLoss')}
      </div>
      <p className="lab">If you give pages yourself, the result always waits for you.</p>
      <div className="actions">
        <button type="button" className="act fill" disabled={blocked} onClick={start}>
          Start reading
        </button>
        <button type="button" className="act" onClick={onDone}>
          Cancel
        </button>
      </div>
      {problem && <p role="alert">{problem}</p>}
    </>
  );
}

function Reading({ company, readId, figure }: { company: Company; readId: string; figure: number | null }) {
  const [tick, setTick] = useState(0);
  const loaded = useReloadable(async (signal) => {
    const [detail, statements, documents] = await Promise.all([
      pdfRead(readId, signal),
      companyStatements(company.id, signal),
      companyDocuments(company.id, signal),
    ]);
    return { detail, statements, documents };
  }, tick);
  const waiting = loaded.value && unfinished(loaded.value.detail.read);

  useEffect(() => keepAsking(Boolean(waiting), () => setTick((last) => last + 1)), [waiting]);

  return (
    <Loaded from={loaded}>
      {({ detail, statements, documents }) => {
        const document = documents.find((one) => one.id === detail.read.documentId);
        // The address names a company, and only its own documents are shown under it.
        if (!document) {
          return <p>This reading is not of one of this company’s documents.</p>;
        }
        return figure === null ? (
          <ReadingView company={company} detail={detail} document={document} statement={statements.find((one) => one.id === detail.read.statementId)} />
        ) : (
          <FigureView company={company} detail={detail} document={document} index={figure} />
        );
      }}
    </Loaded>
  );
}

const CHECKS = [
  'Every needed figure was read, the sums add up, and no line was found twice',
  'Both ways of reading the page gave the same numbers',
  'The right year’s column was used, and last year’s column matches what is already known',
  'Every number is inside a sum that adds up, or also appears in another document',
  'No other document says something different',
];

export function Evidence({ statement }: { statement: Statement }) {
  return (
    <details>
      <summary>Why it was accepted</summary>
      <ul className="plain">
        {statement.evidence.map((one) => (
          <li key={one}>{plainEvidence(one)}</li>
        ))}
      </ul>
    </details>
  );
}

interface ReadingProps {
  company: Company;
  detail: ReadDetail;
  document: CompanyDocument;
  /** The statement this reading made, if it made one. */
  statement?: Statement;
}

export function ReadingView({ company, detail, document, statement }: ReadingProps) {
  const { read, lines, unmatched } = detail;
  const stands = outcome(read, statement ? [statement] : []);
  const held = statement?.status === 'HELD';
  const byChecks = statement?.acceptedBy === 'CHECKS';
  // Kept after a decision. The standing reason only says who decides, so it goes with the waiting.
  const reasons = reasonsOf(statement?.holdReasons ?? [], read.problems).filter((reason) => held || reason !== OWNER_DECIDES);
  const rows = figureRows(lines, reasons);
  return (
    <>
      <p>
        <a href={reportsAddress(company.id)}>&larr; Saved reports</a>
      </p>
      <h1>
        {company.name} <Tag kind={stands.kind}>{stands.text}</Tag>
      </h1>
      <p className="lab">
        Year to {formatDate(read.periodEnd)} &middot; {basisWords(read.basis)} &middot; read from {document.originalName}{' '}
        &middot; reader version {read.readerVersion}
      </p>
      {unfinished(read) && <p role="status">The report is being read. This page updates by itself.</p>}
      {reasons.length > 0 && (
        <div className="warnbox">
          <b>{held ? 'Why this waits for you' : statement ? 'Why it was held' : 'What the reader reported'}</b>
          <ul>
            {reasons.map((reason) => (
              <li key={reason}>{plainReason(reason)}</li>
            ))}
          </ul>
        </div>
      )}
      {read.status === 'COMPARED' && (
        <p>
          You already have accepted figures for this year from a results file or a sheet, and they stay. The report was
          only compared with them{read.problems.length === 0 ? ' and no difference was found' : ''}.
        </p>
      )}
      {read.status === 'UNCHANGED' && <p>This gave the same result as an earlier reading, so nothing new was stored.</p>}
      {(read.status === 'NOTHING' || read.status === 'FAILED') && (
        <p>No figures were saved. You can type them into a sheet instead.</p>
      )}
      {byChecks && statement!.status === 'REJECTED' && (
        <p>The checks accepted this, and it was rejected afterwards. It is no longer used.</p>
      )}
      {byChecks && <Evidence statement={statement!} />}

      <h2>The five checks</h2>
      <p className="lab">
        The engine accepts a result on its own only when all five pass and you have switched that on.
        {byChecks ? '' : ' It does not report them one by one; what it found wrong is listed above.'}
      </p>
      <ul className="plain">
        {CHECKS.map((check) => (
          <li key={check}>
            {byChecks && <Tag>Passed</Tag>} {check}
          </li>
        ))}
      </ul>

      {rows.length > 0 && (
        <>
          <h2>What was read</h2>
          <p className="lab">₹ crore unless said. Click a page number to see the printed line.</p>
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Figure</th>
                  <th>Year to {formatDate(read.periodEnd)}</th>
                  <th>Year before, as printed</th>
                  <th>Page</th>
                  <th>Doubt</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <tr key={row.item}>
                    <td>{ITEMS[row.item] ?? row.item}</td>
                    <td>
                      {row.value === null || row.unitScale === null ? <Tag kind="unk">Unknown</Tag> : figureText(row.item, row.value, row.unitScale, 'INR')}
                    </td>
                    <td>{row.previous || <Tag kind="unk">Unknown</Tag>}</td>
                    <td>
                      <a href={`${readingAddress(company.id, read.id)}/figures/${row.index}`}>page {row.pages.join(', ')}</a>
                    </td>
                    <td>{row.doubts.length > 0 ? row.doubts.join(' ') : <span className="lab">None noted for this figure</span>}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}

      {unmatched.length > 0 && (
        <details className="section">
          <summary>
            Lines on these pages that were not used <span className="lab">{unmatched.length}</span>
          </summary>
          <p className="lab">The engine did not recognise these. They are shown in the report’s own words.</p>
          {unmatched.map((line, index) => (
            <div key={index} className="raw">
              Page {line.page}: {line.text}
            </div>
          ))}
        </details>
      )}

      {held && (
        <section className="card" aria-label="Your decision">
          <h2>Your decision</h2>
          <p className="lab">
            Open the pages for the doubtful figures first. If a number is wrong or missing, do not accept: download it as a
            sheet, correct it, put it in data/filings/inbox and use “Import filled sheet” under Companies, “Bring in
            files”.
          </p>
          <Decision statement={statement} />
        </section>
      )}
      {byChecks && statement!.status === 'ACCEPTED' && (
        <section className="card" aria-label="Reject these figures">
          <p className="lab">These figures are in use without your decision. Rejecting them makes scores stop using them.</p>
          <div className="actions">
            <Reject statement={statement!} />
          </div>
        </section>
      )}
      {read.status === 'HELD' && <Sheet readId={read.id} />}
    </>
  );
}

function Sheet({ readId }: { readId: string }) {
  const [problem, setProblem] = useState<string | null>(null);
  const save = () => {
    setProblem(null);
    readingSheet(readId).then(
      (file) => {
        const link = window.document.createElement('a');
        link.href = URL.createObjectURL(file);
        link.download = `reading-${readId}.csv`;
        link.click();
        URL.revokeObjectURL(link.href);
      },
      (error: unknown) =>
        setProblem(error instanceof Refused ? plainRefusal(error.message) : 'The sheet could not be downloaded. Try again.'),
    );
  };
  return (
    <>
      <div className="actions">
        <button type="button" className="act" onClick={save}>
          Download as sheet
        </button>
      </div>
      {problem && <p role="alert">{problem}</p>}
    </>
  );
}

interface FigureProps {
  company: Company;
  detail: ReadDetail;
  document: CompanyDocument;
  /** The place of the line among those that matched a figure. */
  index: number;
}

export function FigureView({ company, detail, document, index }: FigureProps) {
  const { read, lines } = detail;
  const back = readingAddress(company.id, read.id);
  const line: ReadLine | undefined = lines[index];
  if (!line) {
    return (
      <p>
        There is no such figure. <a href={back}>Back to the reading</a>
      </p>
    );
  }
  const name = ITEMS[line.item!] ?? line.item!;
  const step = (to: number, words: string) =>
    lines[to] && (
      <a className="act" href={`${back}/figures/${to}`}>
        {words}
      </a>
    );
  return (
    <>
      <p>
        <a href={back}>&larr; Back to the reading</a>
      </p>
      <h1>{name}</h1>
      <p className="lab">
        {company.name} &middot; line {index + 1} of {lines.length} &middot; {document.originalName}, page {line.page}
      </p>
      <PagePicture key={line.page} documentId={document.id} page={line.page} />
      <p className="lab">The line the engine read, in the report’s own words</p>
      <div className="raw">{line.text}</div>
      <p>
        Printed: {line.currentToken ?? 'Unknown'} this year, {line.previousToken ?? 'Unknown'} the year before.
      </p>
      <p>
        Read as, ₹ crore unless said:{' '}
        {line.value === null || line.unitScale === null ? 'Unknown' : figureText(line.item!, line.value, line.unitScale, 'INR')}
      </p>
      {line.problem && <p>{plainReason(line.problem)}</p>}
      <div className="actions">
        {step(index - 1, '\u2190 Previous line')}
        {step(index + 1, 'Next line \u2192')}
      </div>
      <p className="lab">
        This is a picture of the page, drawn by the application. The report itself is only downloaded, never opened inside
        the site.{' '}
        <a href={documentAddress(document.id)} download>
          Download the report
        </a>
      </p>
    </>
  );
}

function PagePicture({ documentId, page }: { documentId: string; page: number }) {
  const [failed, setFailed] = useState(false);
  return failed ? (
    <p role="alert">The picture of this page could not be drawn. Download the report to see it.</p>
  ) : (
    <img className="picture" src={pageImageAddress(documentId, page)} alt={`Picture of page ${page} of the report`} onError={() => setFailed(true)} />
  );
}

/** What is in use without the owner's decision, across the companies. */
export function CheckedStatements() {
  const loaded = useReloadable(async (signal) => {
    const all = await companies(signal);
    const found = await Promise.all(
      all.map(async (company) => (await companyStatements(company.id, signal)).map((statement) => ({ company, statement }))),
    );
    return found.flat().filter(({ statement }) => statement.acceptedBy === 'CHECKS' && statement.status === 'ACCEPTED');
  });
  if (loaded.failed) {
    return <p role="alert">The results accepted by the checks could not be loaded. Reload the page and try again.</p>;
  }
  if (!loaded.value || loaded.value.length === 0) {
    return null;
  }
  return (
    <>
      <h2 className="gap">Accepted by the checks</h2>
      <p className="lab">These are in use without your decision. You can still reject any of them.</p>
      {loaded.value.map(({ company, statement }) => (
        <section key={statement.id} className="card" aria-label={`${company.name}, year to ${formatDate(statement.periodEnd)}`}>
          <p>
            <b>{company.name}</b> <Tag>{statementOutcome(statement).text}</Tag>
          </p>
          <p className="lab">
            Year to {formatDate(statement.periodEnd)} &middot; {basisWords(statement.basis)} &middot;{' '}
            <a href={reportsAddress(company.id)}>See the readings and pages</a>
          </p>
          <Evidence statement={statement} />
          <div className="actions">
            <Reject statement={statement} />
          </div>
        </section>
      ))}
    </>
  );
}
