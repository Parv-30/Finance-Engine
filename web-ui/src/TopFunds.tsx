import { useRef, useState } from 'react';
import { fundRankings, type FundGroup, type RankedFund, type Ranking } from './api.ts';
import { formatDate } from './format.ts';
import { formatPercent, tone } from './portfolio.ts';
import { GROUPS, leftOut, LIMITS, MEASURES, riskFacts, type FundRisk } from './ranking.ts';
import { useLoad } from './useLoad.ts';

export function TopFunds() {
  const [group, setGroup] = useState<FundGroup>('EQUITY');
  const [category, setCategory] = useState('');
  const loaded = useLoad(`${group}|${category}`, (signal) => fundRankings(group, category, signal));
  const ranking = loaded.state === 'done' ? loaded.value : null;
  // The choices are those of the whole group, so that choosing one does not take the others away.
  const seen = useRef<Partial<Record<FundGroup, string[]>>>({});
  if (ranking && category === '') {
    seen.current[group] = ranking.categories;
  }
  const categories = seen.current[group] ?? [];

  return (
    <>
      <h1>Top funds</h1>
      <p className="note">
        Up to 20 funds in each group, ordered by how they did in the past. This is not a forecast and not investment
        advice: past returns do not tell you what a fund will earn.
      </p>
      <div className="tabs" role="group" aria-label="Fund group">
        {GROUPS.map((item) => (
          <button
            key={item.id}
            type="button"
            className="range"
            aria-pressed={item.id === group}
            onClick={() => {
              setGroup(item.id);
              setCategory('');
            }}
          >
            {item.name}
          </button>
        ))}
      </div>
      <p className="note">{GROUPS.find((item) => item.id === group)!.about}</p>
      <label className="lab gap" htmlFor="category">
        Category (a narrower kind of fund)
      </label>
      <select id="category" value={category} onChange={(event) => setCategory(event.target.value)}>
        <option value="">All categories</option>
        {categories.map((name) => (
          <option key={name} value={name}>
            {name}
          </option>
        ))}
      </select>
      {loaded.state === 'loading' && (
        <p className="lab" role="status">
          Working out the ranking&hellip;
        </p>
      )}
      {loaded.state === 'failed' && <p role="alert">The ranking could not be loaded. Reload the page and try again.</p>}
      {ranking && <RankingView ranking={ranking} />}
      <section className="card" aria-label="What this list cannot tell you">
        <h2>What this list cannot tell you</h2>
        <ul className="plain">
          {LIMITS.map((limit) => (
            <li key={limit}>{limit}</li>
          ))}
        </ul>
      </section>
    </>
  );
}

export function RankingView({ ranking }: { ranking: Ranking }) {
  if (ranking.state !== 'READY') {
    return (
      <div className="card" role="status">
        <p>
          The price history is not loaded far enough back yet, so no ranking is shown. A ranking made from part of the
          history would mislead.
        </p>
      </div>
    );
  }
  const missing = leftOut(ranking.excluded, ranking.unclassified);

  return (
    <>
      <p className="lab gap">Ranked on prices up to {formatDate(ranking.asOf!)}</p>
      {ranking.funds.length === 0 ? (
        <p role="status">No fund could be ranked here.</p>
      ) : (
        <>
          <Explanations />
          <div className="row ranks head">
            <span>Group place</span>
            <span>Fund</span>
            <span>Score</span>
            <span>5-year return</span>
            <span>3-year return</span>
            <span>Worst fall</span>
            <span>Completeness</span>
          </div>
          {ranking.funds.map((fund) => (
            <Row key={fund.schemeCode} fund={fund} />
          ))}
        </>
      )}
      {missing.length > 0 && (
        <section className="list" aria-label="Funds left out">
          <h2>Left out of the ranking</h2>
          <p className="lab">Number of funds, by reason.</p>
          <ul className="plain counts">
            {missing.map((row) => (
              <li key={row.reason}>
                <span>{row.reason}</span>
                <span>{row.count}</span>
              </li>
            ))}
          </ul>
        </section>
      )}
    </>
  );
}

/** A "?" for each measure. Kept above the list, as the column names are hidden on a narrow screen. */
function Explanations() {
  const [open, setOpen] = useState<string | null>(null);
  const measure = MEASURES.find((item) => item.name === open);

  return (
    <>
      <div className="terms">
        {MEASURES.map((item) => (
          <span key={item.name}>
            {item.name}{' '}
            <button
              type="button"
              className="q"
              aria-label={`What is ${item.name}`}
              aria-expanded={item.name === open}
              onClick={() => setOpen(item.name === open ? null : item.name)}
            >
              ?
            </button>
          </span>
        ))}
      </div>
      {measure && (
        <p className="help">
          <b>{measure.name}:</b> {measure.help}
        </p>
      )}
    </>
  );
}

function Row({ fund }: { fund: RankedFund }) {
  return (
    <div className="row ranks">
      <span data-name="Group place">{fund.position}</span>
      <span>
        {fund.name}
        <span className="block lab">
          {fund.category} &middot; rank in category {fund.categoryRank} of {fund.categorySize}
        </span>
        {riskFacts(fund as RankedFund & FundRisk).map((fact) => (
          <span key={fact} className="block lab">
            {fact}
          </span>
        ))}
      </span>
      <span data-name="Score">{fund.score}</span>
      <span data-name="5-year return">
        <span className={tone(fund.return5y)}>{formatPercent(fund.return5y)}</span>
      </span>
      <span data-name="3-year return">
        <span className={tone(fund.return3y)}>{formatPercent(fund.return3y)}</span>
      </span>
      <span data-name="Worst fall">{fund.worstFall}%</span>
      <span data-name="Completeness">{fund.completeness}%</span>
    </div>
  );
}
