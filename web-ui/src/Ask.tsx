import { useSyncExternalStore } from 'react';
import { askQuestion, createAsk, formatValue, type Answer } from './askApi.ts';
import { formatDate } from './format.ts';
import { Tag } from './parts.tsx';

const EXAMPLES = ['What is P/E?', 'How are my investments doing?', 'Is the data up to date?', 'top equity funds'];

const store = createAsk(askQuestion);

export function Ask() {
  const { draft, answer, busy, failed } = useSyncExternalStore(store.subscribe, store.get, store.get);

  return (
    <>
      <h1>Ask</h1>
      <p className="lab">Answers come only from what the app has stored. Your question stays on this computer and is not saved.</p>
      <form
        className="ask"
        onSubmit={(event) => {
          event.preventDefault();
          void store.ask(draft);
        }}
      >
        <input
          aria-label="Your question"
          placeholder="Ask about a company, a fund or your money..."
          maxLength={300}
          value={draft}
          onChange={(event) => store.setDraft(event.target.value)}
        />
        <button type="submit" className="act fill" disabled={busy}>
          Ask
        </button>
      </form>
      <div className="terms">
        <span>Try:</span>
        {EXAMPLES.map((example) => (
          <button key={example} type="button" className="linklike" onClick={() => void store.ask(example)}>
            {example}
          </button>
        ))}
      </div>
      {busy && (
        <p className="lab" role="status">
          Looking&hellip;
        </p>
      )}
      {failed && <p role="alert">Ask could not answer. Try again.</p>}
      {answer && <AnswerView answer={answer} onAsk={(question) => void store.ask(question)} />}
    </>
  );
}

export function AnswerView({ answer, onAsk }: { answer: Answer; onAsk: (question: string) => void }) {
  return (
    <section className="card answer" aria-label="Answer" aria-live="polite">
      {answer.topic === 'UNKNOWN' && <p>I did not understand that. Try one of these.</p>}
      {answer.lines.length > 0 && (
        <ul className="plain">
          {answer.lines.map((line, index) => (
            <li key={index}>
              <span className="typed">
                {line.writtenBy === 'AI' && <Tag>written by AI</Tag>} {line.text}
              </span>
              <span>
                {line.value !== undefined && <b>{formatValue(line.value, line.unit ?? '')} </b>}
                <span className="lab">{line.sources.map((n) => `[${n}]`).join('')}</span>
              </span>
            </li>
          ))}
        </ul>
      )}
      {answer.choices.length > 0 && (
        <>
          {answer.topic !== 'UNKNOWN' && <p>Which one do you mean?</p>}
          <div className="actions">
            {answer.choices.map((choice) => (
              <button key={choice.question} type="button" className="act" onClick={() => onAsk(choice.question)}>
                {choice.label}
              </button>
            ))}
          </div>
        </>
      )}
      {answer.missing.map((missing, index) => (
        <p key={index} className="note">
          {missing.text}. <a href={missing.href}>Open &rarr;</a>
        </p>
      ))}
      {answer.sources.length > 0 && (
        <>
          <h3>Sources</h3>
          <ul className="plain">
            {answer.sources.map((source) => (
              <li key={source.n}>
                <span>
                  [{source.n}] <SourceName label={source.label} href={source.href} />
                </span>
                {source.asOf && <span className="lab">as of {formatDate(source.asOf)}</span>}
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

// A report page or a file opens beside the answer; a page of the site takes its place.
function SourceName({ label, href }: { label: string; href: string | null }) {
  if (href === null) {
    return <>{label}</>;
  }
  return href.startsWith('#') ? (
    <a href={href}>{label}</a>
  ) : (
    <a href={href} target="_blank" rel="noopener">
      {label}
    </a>
  );
}
