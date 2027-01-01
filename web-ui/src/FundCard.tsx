import { useState } from 'react';
import { navSeries, type NavPoint, type Scheme } from './api.ts';
import type { ItemRef } from './interestsApi.ts';
import { describeFund, formatDate, formatNav, staleNote } from './format.ts';
import { PriceChart } from './PriceChart.tsx';
import { SaveButton, useRecordOpen } from './SaveButton.tsx';
import { useLoad } from './useLoad.ts';

/** The server takes only Direct Growth funds; this reads the plan and option as it does. */
export function savable({ schemeCode, plan, option }: Scheme): ItemRef | null {
  const words = option?.toLowerCase() ?? '';
  const growth = /growth|cumulative/.test(words) && !/idcw|dividend|unclaimed/.test(words);
  return growth && plan?.toLowerCase().includes('direct') ? { type: 'FUND', id: String(schemeCode) } : null;
}

export function FundCard({ fund, theme }: { fund: Scheme; theme: string }) {
  const series = useLoad(fund.schemeCode, (signal) => navSeries(fund.schemeCode, signal));
  const item = savable(fund);
  useRecordOpen('FUND', String(fund.schemeCode), item !== null);

  return (
    <section className="card" aria-label={fund.name}>
      <div className="heading">
        <h2>{fund.name}</h2>
        {item && <SaveButton {...item} />}
      </div>
      <p className="lab">{describeFund(fund)}</p>
      {series.state === 'loading' && (
        <p className="lab" role="status">
          Loading prices&hellip;
        </p>
      )}
      {series.state === 'failed' && <p role="alert">The prices could not be loaded. Reload the page and try again.</p>}
      {series.state === 'done' && <Prices points={series.value} theme={theme} />}
    </section>
  );
}

function Prices({ points, theme }: { points: NavPoint[]; theme: string }) {
  const [help, setHelp] = useState(false);
  const latest = points.at(-1);
  if (!latest) {
    return <p>No prices are stored for this fund yet.</p>;
  }
  const stale = staleNote(latest.date, new Date());
  return (
    <>
      <div className="big">{formatNav(latest.nav)}</div>
      <p className="lab">
        NAV on {formatDate(latest.date)}{' '}
        <button type="button" className="q" aria-label="What is NAV" aria-expanded={help} onClick={() => setHelp(!help)}>
          ?
        </button>
        {stale && <span className="stale">{stale}</span>}
      </p>
      {help && <p className="help">NAV (net asset value) is the price of one unit of the fund on that day.</p>}
      <PriceChart points={points} theme={theme} />
    </>
  );
}
