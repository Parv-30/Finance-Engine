import { useEffect, useState } from 'react';
import { modelNotice, plainSendProblem, runFailure } from './analysis.ts';
import {
  analysisState,
  companyExplanation,
  companyScore,
  explanationPreview,
  Refused,
  requestExplanation,
  runState,
  type Company,
  type Explanation,
  type ExplanationPreview,
  type RunStatus,
} from './api.ts';
import { Statements } from './CompanyPage.tsx';
import { formatDate } from './format.ts';
import { Loaded, Tag } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { keepAsking } from './Reports.tsx';
import { Measures, ScoreSummary } from './ScoreView.tsx';
import { useReloadable, useSend } from './usePortfolio.ts';

export function ExplanationPage({ company }: { company: Company }) {
  const [runId, setRunId] = useState<string | null>(null);
  const [tick, setTick] = useState(0);
  const [preview, setPreview] = useState<ExplanationPreview | null>(null);
  const loaded = useReloadable(
    async (signal) => {
      // The run is asked about first: a text read before it ended could be the earlier one.
      const run = runId === null ? null : { id: runId, ...(await runState(runId, signal)) };
      const [state, explanation] = await Promise.all([analysisState(signal), companyExplanation(company.id, signal)]);
      return { run, state, explanation };
    },
    `${runId} ${tick}`,
  );
  const run = loaded.value?.run;
  const status: RunStatus | null = runId === null ? null : run?.id === runId ? run.status : 'RUNNING';
  const waiting = status === 'RUNNING';
  const score = useReloadable((signal) => companyScore(company.id, localDate(new Date()), signal));
  const { blocked, problem, setProblem, send, reset } = useSend(() => {
    setPreview(null);
    setTick((last) => last + 1);
  });

  useEffect(() => keepAsking(waiting, () => setTick((last) => last + 1)), [waiting]);

  const look = () => {
    reset();
    explanationPreview(company.id).then(setPreview, (error: unknown) =>
      setProblem(error instanceof Refused ? error.message : 'The text could not be loaded. Try again.'),
    );
  };
  const confirm = () => {
    const { contentHash } = preview!;
    send(() =>
      requestExplanation(company.id, contentHash).then(
        (started) => setRunId(started.runId),
        (error: unknown) => {
          // What was looked at may no longer be what would be sent.
          setPreview(null);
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
      <h1>The score in plain words</h1>
      <p className="lab">
        Optional help written by AI. It never changes figures, never scores and gives no advice. You see exactly what
        will be sent before anything leaves this computer.
      </p>
      <div className="split">
        <div>
          <Loaded from={loaded}>
            {({ state, explanation }) => {
              const notice = modelNotice(state, new Date());
              return (
                <>
                  {notice ? (
                    <div className="warnbox">{notice}</div>
                  ) : (
                    <p className="lab">
                      Ready &middot; {state.callsToday} of {state.dailyLimit} requests used today
                    </p>
                  )}
                  <section className="card" aria-label="Explanation">
                    <Written explanation={explanation} />
                  </section>
                  {status && <RunNote status={status} lastError={run?.lastError} />}
                  <div className="actions">
                    <button type="button" className="act fill" disabled={notice !== null || waiting} onClick={look}>
                      Explain the score
                    </button>
                  </div>
                  {preview && notice === null && (
                    <SendCheck preview={preview} blocked={blocked} onSend={confirm} onCancel={() => setPreview(null)} />
                  )}
                </>
              );
            }}
          </Loaded>
          {problem && <p role="alert">{problem}</p>}
        </div>
        <div>
          <h2>The engine’s own figures</h2>
          <p className="lab">
            Check the words against these. The engine checks that no new number was made up, but not that words such as
            “rose” or “fell” are right.
          </p>
          <Loaded from={score}>
            {(value) => (
              <>
                <ScoreSummary score={value} />
                <Statements companyId={company.id} score={value} sources />
                {value.industry !== 'INSURER' && <Measures score={value} />}
              </>
            )}
          </Loaded>
        </div>
      </div>
    </>
  );
}

interface CheckProps {
  preview: ExplanationPreview;
  blocked: boolean;
  onSend: () => void;
  onCancel: () => void;
}

export function SendCheck({ preview, blocked, onSend, onCancel }: CheckProps) {
  return (
    <section className="card" aria-label="Check before sending">
      <b>Check before sending</b>
      <p className="lab">
        The text below goes to NVIDIA, an outside company. It will see which company you are looking into. Your
        investments, shortlists and file names are never sent. The engine also marks where the data starts and ends, and
        tells the model to follow nothing written in it.
      </p>
      <p className="lab">The instructions</p>
      <div className="raw sent">{preview.instructions}</div>
      <p className="lab">The data about the company</p>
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

export function Written({ explanation }: { explanation: Explanation | null }) {
  if (explanation === null) {
    return <p>No explanation has been written yet.</p>;
  }
  return (
    <>
      <Tag kind="unk">Written by AI</Tag> {explanation.outOfDate && <Tag kind="warn">Out of date: figures have changed</Tag>}
      {explanation.text.split('\n\n').map((paragraph, index) => (
        <p key={index}>{paragraph}</p>
      ))}
      <p className="lab">
        Written {formatDate(localDate(new Date(explanation.createdAt)))} by {explanation.model}. Not advice.
      </p>
    </>
  );
}

export function RunNote({ status, lastError }: { status: RunStatus; lastError?: string | null }) {
  if (status === 'RUNNING') {
    return (
      <p role="status">
        Being written. This page updates by itself. If a limit or a pause holds it back, it is written later.
      </p>
    );
  }
  return status === 'FAILED' ? (
    <p role="alert">
      No explanation was written: {runFailure(lastError)}. You can try again.
    </p>
  ) : null;
}
