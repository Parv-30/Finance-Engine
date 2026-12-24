import { useEffect, useRef, useState } from 'react';
import { modelNotice, pickedPages, plainSendProblem, runFailure, sendableReports } from './analysis.ts';
import {
  analysisState,
  companyDocuments,
  companyNotes,
  notesPreview,
  Refused,
  requestNotes,
  runState,
  type Company,
  type CompanyDocument,
  type NotesPreview,
  type ReportNote,
  type RunStatus,
  type SiteVerdict,
} from './api.ts';
import { formatDate } from './format.ts';
import { Loaded, Tag } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { pageImageAddress } from './reader.ts';
import { keepAsking } from './Reports.tsx';
import { useReloadable, useSend } from './usePortfolio.ts';

export function NotesPage({ company }: { company: Company }) {
  const [runId, setRunId] = useState<string | null>(null);
  const [tick, setTick] = useState(0);
  const [documentId, setDocumentId] = useState('');
  const [pages, setPages] = useState('');
  const [preview, setPreview] = useState<NotesPreview | null>(null);
  // Only the answer to the latest look is shown: the choice may have changed while one was on its way.
  const latestLook = useRef(0);
  const loaded = useReloadable(
    async (signal) => {
      // The run is asked about first: notes read before it ended could miss what it kept.
      const run = runId === null ? null : { id: runId, ...(await runState(runId, signal)) };
      const [state, documents, notes] = await Promise.all([
        analysisState(signal),
        companyDocuments(company.id, signal),
        companyNotes(company.id, signal),
      ]);
      return { run, state, documents, notes };
    },
    `${runId} ${tick}`,
  );
  const run = loaded.value?.run;
  const status: RunStatus | null = runId === null ? null : run?.id === runId ? run.status : 'RUNNING';
  const waiting = status === 'RUNNING';
  const forget = () => {
    latestLook.current++;
    setPreview(null);
  };
  const { blocked, problem, setProblem, send, reset } = useSend(() => {
    forget();
    setTick((last) => last + 1);
  });

  useEffect(() => keepAsking(waiting, () => setTick((last) => last + 1)), [waiting]);

  const look = (chosen: string) => {
    reset();
    forget();
    const picked = pickedPages(pages);
    if (!picked.pages) {
      setProblem(picked.problem!);
      return;
    }
    const asked = latestLook.current;
    notesPreview(chosen, picked.pages).then(
      (value) => asked === latestLook.current && setPreview(value),
      (error: unknown) =>
        asked === latestLook.current &&
        setProblem(error instanceof Refused ? error.message : 'The text could not be loaded. Try again.'),
    );
  };
  const confirm = () => {
    const { documentId: seen, pages: shown, contentHash } = preview!;
    send(() =>
      requestNotes(seen, shown, contentHash).then(
        (started) => setRunId(started.runId),
        (error: unknown) => {
          // What was looked at may no longer be what would be sent.
          forget();
          throw new Refused(plainSendProblem(error));
        },
      ),
    );
  };

  return (
    <>
      <p>
        <a href={`#/companies/${encodeURIComponent(company.id)}`}>&larr; {company.name}</a>
      </p>
      <h1>Risks noted in the reports</h1>
      <p className="lab">
        Optional help from AI. It picks risks and auditor’s remarks out of pages you choose. The engine keeps a note only
        if its quote is on the page. It changes no figure or score and gives no advice. You see the report text before
        anything leaves this computer.
      </p>
      <Loaded from={loaded}>
        {({ state, documents, notes }) => {
          const notice = modelNotice(state, new Date());
          const reports = sendableReports(documents);
          const chosen = reports.find((one) => one.id === documentId) ?? reports[0];
          return (
            <>
              {notice ? (
                <div className="warnbox">{notice}</div>
              ) : (
                <p className="lab">
                  Ready &middot; {state.callsToday} of {state.dailyLimit} requests used today
                </p>
              )}
              {chosen ? (
                <section className="card" aria-label="Pick the pages">
                  <div className="pair">
                    <label className="field">
                      <span className="lab">Report</span>
                      <select
                        value={chosen.id}
                        onChange={(event) => {
                          forget();
                          setDocumentId(event.target.value);
                        }}
                      >
                        {reports.map((one) => (
                          <option key={one.id} value={one.id}>
                            {one.originalName}
                          </option>
                        ))}
                      </select>
                    </label>
                    <label className="field">
                      <span className="lab">Pages, as numbered in the file</span>
                      <input
                        placeholder="88-91, 95"
                        value={pages}
                        onChange={(event) => {
                          forget();
                          setPages(event.target.value);
                        }}
                      />
                    </label>
                  </div>
                  {status && <NotesRunNote status={status} lastError={run?.lastError} />}
                  <div className="actions">
                    <button type="button" className="act fill" disabled={notice !== null || waiting} onClick={() => look(chosen.id)}>
                      Show what would be sent
                    </button>
                  </div>
                </section>
              ) : (
                <p>
                  No saved PDF is marked as an annual report or financial results. Mark one on the{' '}
                  <a href={`#/companies/${encodeURIComponent(company.id)}`}>company’s page</a>.
                </p>
              )}
              {preview && notice === null && (
                <SendNotesCheck
                  preview={preview}
                  name={reports.find((one) => one.id === preview.documentId)?.originalName ?? 'the chosen report'}
                  blocked={blocked}
                  onSend={confirm}
                  onCancel={forget}
                />
              )}
              {problem && <p role="alert">{problem}</p>}
              <h2>Notes kept</h2>
              <NoteList notes={notes} documents={documents} />
            </>
          );
        }}
      </Loaded>
    </>
  );
}

const VERDICTS: Record<SiteVerdict, string> = {
  ALLOWED: 'You recorded that the company’s site terms allow this use.',
  UNCLEAR: 'You recorded that the company’s site terms are unclear.',
  FORBIDDEN: 'You recorded that the company’s site terms forbid this use. Sending is still your decision.',
};

interface CheckProps {
  preview: NotesPreview;
  /** The report's file name, which is not sent. */
  name: string;
  blocked: boolean;
  onSend: () => void;
  onCancel: () => void;
}

export function SendNotesCheck({ preview, name, blocked, onSend, onCancel }: CheckProps) {
  return (
    <section className="card" aria-label="Check before sending">
      <b>Check before sending</b>
      <p className="lab">
        The report text below, from {name}, pages {preview.pages.join(', ')}, goes to NVIDIA, an outside company. It will
        see which company you are looking into. Your investments, shortlists and file names are never sent. The engine
        also marks where the report text starts and ends, and tells the model to follow nothing written in it.
      </p>
      <p className="lab">
        {preview.siteVerdict ? VERDICTS[preview.siteVerdict] : 'What the company’s site terms allow is not recorded.'}
        {preview.termsNote && ` Your note: ${preview.termsNote}`}
      </p>
      <p className="lab">The instructions</p>
      <div className="raw sent">{preview.instructions}</div>
      <p className="lab">The report text</p>
      <div className="raw sent">{preview.text}</div>
      <div className="actions">
        <button type="button" className="act fill" disabled={blocked} onClick={onSend}>
          Send this text
        </button>
        <button type="button" className="act" onClick={onCancel}>
          Cancel
        </button>
      </div>
    </section>
  );
}

export function NoteList({ notes, documents }: { notes: ReportNote[]; documents: CompanyDocument[] }) {
  if (notes.length === 0) {
    return <p>No notes yet.</p>;
  }
  return (
    <>
      {notes.map((note) => (
        <section key={note.id} className="card" aria-label={note.topic}>
          <p>
            <b>{note.topic}</b> <Tag kind="unk">Topic and summary written by AI</Tag>
          </p>
          <p>{note.summary}</p>
          {!!note.dropped && (
            <p className="lab">
              {note.dropped === 1 ? '1 other note' : `${note.dropped} other notes`} from the same request failed the engine’s
              checks and {note.dropped === 1 ? 'was' : 'were'} not kept.
            </p>
          )}
          <p className="lab">The report’s own words</p>
          <div className="raw">{note.quote}</div>
          <p className="lab">
            {documents.find((one) => one.id === note.documentId)?.originalName ?? 'A saved report'},{' '}
            <a href={pageImageAddress(note.documentId, note.page)} target="_blank" rel="noreferrer">
              page {note.page}
            </a>{' '}
            &middot; {formatDate(localDate(new Date(note.createdAt)))} by {note.model}. Not advice.
          </p>
        </section>
      ))}
    </>
  );
}

export function NotesRunNote({ status, lastError }: { status: RunStatus; lastError?: string | null }) {
  if (status === 'RUNNING') {
    return (
      <p role="status">
        Being read. This page updates by itself. If a limit or a pause holds it back, it is done later.
      </p>
    );
  }
  return status === 'FAILED' ? (
    <p role="alert">
      No notes were kept: {runFailure(lastError)}. You can try again.
    </p>
  ) : (
    <p role="status">Finished. What was kept is listed below; there may be nothing new.</p>
  );
}
