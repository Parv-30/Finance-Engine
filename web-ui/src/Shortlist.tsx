import { useState, type ReactNode } from 'react';
import {
  addRuleSet,
  ruleSets,
  saveShortlist,
  screen,
  shortlist,
  shortlists,
  type Screen,
  type ScreenEntry,
} from './api.ts';
import { formatDate, formatNav } from './format.ts';
import { Loaded, Tag } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { BAD_LOANS_NOTE, CAPITAL_NOTE, CAPITAL_SHORT, COMPONENTS, MEASURES, metricText, PARTS, reasonText, rulesBody, rulesText, rulesValues, WARNINGS, type RulesValues } from './stocks.ts';
import { useReloadable, useSend } from './usePortfolio.ts';

interface Shown {
  result: Screen;
  rules: object;
}

export function Shortlist() {
  const sets = useReloadable(ruleSets);
  const saved = useReloadable(shortlists);
  const [values, setValues] = useState(rulesValues);
  const [asOf, setAsOf] = useState(() => localDate(new Date()));
  const [chosen, setChosen] = useState('');
  const [name, setName] = useState('');
  const [shown, setShown] = useState<Shown | null>(null);
  const { blocked, sending, problem, setProblem, send } = useSend(() => undefined);
  // A result belongs to the rules and date that made it.
  const set = (change: Partial<RulesValues>) => {
    setValues((last) => ({ ...last, ...change }));
    setShown(null);
  };

  const withRules = (use: (rules: object) => Promise<unknown>) => {
    const checked = rulesBody(values);
    if (!checked.body) {
      setProblem(checked.problem!);
    } else if (asOf === '') {
      setProblem('Give the date to judge as of.');
    } else {
      send(() => use(checked.body!));
    }
  };
  const named = (use: (rules: object) => Promise<unknown>) =>
    name.trim() === '' ? setProblem('Type a name first.') : withRules(use);
  const excluded = [...new Set<keyof typeof WARNINGS>(['STATEMENT_HELD', 'HIGH_DEBT', ...values.excluded])];
  const check = (label: string, checked: boolean, onChange: (on: boolean) => void) => (
    <label className="choice">
      <input type="checkbox" checked={checked} onChange={(event) => onChange(event.target.checked)} /> {label}
    </label>
  );

  return (
    <>
      <h1>Shortlist</h1>
      <p className="lab">Say what a company must pass. The result is an ordering by your rules, not a prediction of profit.</p>
      <div className="card">
        <ScreenInputs running={sending}>
          <div className="pair">
            <label className="field">
              <span className="lab">Saved rules</span>
              <select
                value={chosen}
                onChange={(event) => {
                  setChosen(event.target.value);
                  set(rulesValues(sets.value?.find((one) => one.id === event.target.value)?.rules));
                }}
              >
                <option value="">New rules</option>
                {sets.value?.map((one) => (
                  <option key={one.id} value={one.id}>
                    {one.name}
                  </option>
                ))}
              </select>
            </label>
            <label className="field">
              <span className="lab">Judge as of (only what was known by then)</span>
              <input
                type="date"
                value={asOf}
                onChange={(event) => {
                  setAsOf(event.target.value);
                  setShown(null);
                }}
              />
            </label>
          </div>
          {sets.failed && <p role="alert">Saved rules could not be loaded.</p>}
          <div className="pair">
            <fieldset className="field">
              <legend className="lab">Include</legend>
              {check('General businesses', values.general, (general) => set({ general }))}
              {check('Banks and lenders', values.banks, (banks) => set({ banks }))}
            </fieldset>
            <fieldset className="field">
              <legend className="lab">Leave out companies with</legend>
              {check('out-of-date figures or price', values.excludeStale, (excludeStale) => set({ excludeStale }))}
              {excluded.map((warning) => (
                <div key={warning}>
                  {check(WARNINGS[warning], values.excluded.includes(warning), (on) =>
                    set({ excluded: on ? [...values.excluded, warning] : values.excluded.filter((one) => one !== warning) }),
                  )}
                </div>
              ))}
            </fieldset>
          </div>
          <details>
            <summary>Minimum scores (optional, 0 to 100)</summary>
            <div className="pair">
              {COMPONENTS.map((part) => (
                <label key={part} className="field">
                  <span className="lab">{PARTS[part]}</span>
                  <input
                    inputMode="decimal"
                    value={values.minimums[part]}
                    onChange={(event) => set({ minimums: { ...values.minimums, [part]: event.target.value } })}
                  />
                </label>
              ))}
            </div>
          </details>
          <label className="field">
            <span className="lab">Name (to save these rules or the result)</span>
            <input maxLength={100} value={name} onChange={(event) => setName(event.target.value)} />
          </label>
        </ScreenInputs>
        <div className="actions">
          <button
            type="button"
            className="act fill"
            disabled={blocked}
            onClick={() => withRules((rules) => screen(rules, asOf).then((result) => setShown({ result, rules })))}
          >
            {sending ? 'Working\u2026' : 'Show result'}
          </button>
          <button type="button" className="act" disabled={blocked} onClick={() => named((rules) => addRuleSet(name.trim(), rules))}>
            Save these rules
          </button>
        </div>
        {!shown && problem && <p role="alert">{problem}</p>}
      </div>
      {shown && (
        <>
          <Result result={shown.result} />
          <div className="actions">
            <button
              type="button"
              className="act"
              disabled={blocked}
              onClick={() =>
                name.trim() === ''
                  ? setProblem('Type a name first.')
                  : send(() => saveShortlist(name.trim(), shown.rules, shown.result.asOf))
              }
            >
              Save this shortlist
            </button>
            <span className="lab">A saved copy never changes, even if figures are corrected later.</span>
          </div>
          {problem && <p role="alert">{problem}</p>}
        </>
      )}
      <h2 className="gap">Saved</h2>
      <Loaded from={saved}>
        {(rows) =>
          rows.length === 0 ? (
            <p className="lab">Nothing is saved yet.</p>
          ) : (
            rows.map((row) => (
              <details key={row.id} className="section">
                <summary>
                  {row.name}
                  <span className="lab">
                    as of {formatDate(row.asOf)}, scoring rules version {row.scorecardVersion}
                  </span>
                </summary>
                <SavedResult id={row.id} />
              </details>
            ))
          )
        }
      </Loaded>
    </>
  );
}

/** Holds what a result is made from, so that none of it changes while one is being worked out. */
export function ScreenInputs({ running, children }: { running: boolean; children: ReactNode }) {
  return (
    <fieldset className="plain" disabled={running}>
      {children}
    </fieldset>
  );
}

export function SavedView({ result }: { result: Screen }) {
  return (
    <>
      <p className="lab">Kept as it was on that day. It is not recalculated.</p>
      <p>Judged as of {formatDate(result.asOf)} by these rules:</p>
      <ul>
        {rulesText(result.rules).map((line) => (
          <li key={line}>{line}</li>
        ))}
      </ul>
      <Result result={result} />
    </>
  );
}

function SavedResult({ id }: { id: string }) {
  const loaded = useReloadable((signal) => shortlist(id, signal));
  return (
    <Loaded from={loaded}>
      {(saved) => <SavedView result={saved.result} />}
    </Loaded>
  );
}

function Result({ result }: { result: Screen }) {
  return (
    <section aria-label={`Result as of ${formatDate(result.asOf)}`}>
      <h2 className="gap">Passed</h2>
      <p className="lab">Highest score first. Open a row to see why, and what could go wrong.</p>
      {result.passed.length === 0 && <p>No company passed these rules. Loosen a rule, or check the lists below.</p>}
      {result.passed.map((entry, index) => (
        <Entry key={entry.companyId} entry={entry} position={index + 1} />
      ))}
      <Group title="Did not pass" entries={result.failed} />
      <Group title="Could not be judged" entries={result.notJudged} />
    </section>
  );
}

function Group({ title, entries }: { title: string; entries: ScreenEntry[] }) {
  return (
    <details className="section">
      <summary>
        {title}
        <span className="lab">{entries.length}</span>
      </summary>
      {entries.length === 0 && <p className="lab">None.</p>}
      {entries.map((entry) => (
        <Entry key={entry.companyId} entry={entry} />
      ))}
    </details>
  );
}

export function Entry({ entry, position }: { entry: ScreenEntry; position?: number }) {
  const { score, reasons } = entry;
  return (
    <details className="entry">
      <summary>
        {position !== undefined && `${position}. `}
        {entry.companyName}
        <span className="lab">{score.overall ?? 'Score not known'}</span>
        {score.capitalNotIncluded && <span className="lab"> {CAPITAL_SHORT}</span>}
        {score.badLoansCompanyAlone && <span className="lab block">{BAD_LOANS_NOTE}</span>}
        {(score.staleFigures || score.stalePrice) && <Tag kind="warn">Out of date</Tag>}
        {score.warnings.includes('STATEMENT_HELD') && <Tag kind="warn">Result held</Tag>}
        {reasons.length > 0 && <span className="lab block">{reasons.map(reasonText).join('; ')}</span>}
      </summary>
      <div className="more">
        <p className="lab">
          {score.periodEnd ? `Figures to ${formatDate(score.periodEnd)}` : 'Figures not known'} &middot;{' '}
          {score.price ? `price ${formatNav(score.price.close)} on ${formatDate(score.price.date)}` : 'price not known'}
        </p>
        <p>
          {COMPONENTS.map((part) => `${PARTS[part]}: ${score.components[part] ?? 'not known'}`).join(' \u00b7 ')}
        </p>
        <p>
          {score.metrics
            .map(({ metric, value }) => `${MEASURES[metric].name}: ${metricText(metric, value) ?? 'unknown'}`)
            .join(' \u00b7 ')}
        </p>
        {score.capitalNotIncluded && <p>{CAPITAL_NOTE}</p>}
        {score.badLoansCompanyAlone && <p>{BAD_LOANS_NOTE}</p>}
        <p>
          <b>What could go wrong:</b>{' '}
          {score.warnings.map((warning) => WARNINGS[warning]).join(' ') || 'No rule raised a warning. Prices can still fall.'}
        </p>
        <a href={`#/companies/${encodeURIComponent(entry.companyId)}`}>Open company page &rarr;</a>
      </div>
    </details>
  );
}
