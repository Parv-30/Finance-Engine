import { useState } from 'react';
import { Alerts } from './Alerts.tsx';
import {
  portfolioHistory,
  portfolioSummary,
  sips,
  transactions,
  type Figures,
  type FundSummary,
  type Scheme,
  type Sip,
  type Transaction,
} from './api.ts';
import { formatDate, staleNote } from './format.ts';
import {
  formatMoney,
  formatPercent,
  formatUnits,
  latestFirst,
  localDate,
  priceDates,
  priceWarnings,
  shortSellNote,
  sipStatus,
  tone,
  whyNoReturn,
  whyNoValue,
} from './portfolio.ts';
import { fundName, useReloadable, useSchemes } from './usePortfolio.ts';
import { ValueChart } from './ValueChart.tsx';

interface Props {
  /** How many prices wait for a decision, or null if none do. */
  waiting: string | null;
  theme: string;
  onOpenFund: (fund: Scheme) => void;
}

const loadAll = (signal: AbortSignal) =>
  Promise.all([portfolioSummary(signal), portfolioHistory(signal), sips(signal), transactions(signal)]);

export function Overview({ waiting, theme, onOpenFund }: Props) {
  const loaded = useReloadable(loadAll);
  const nameOf = useSchemes(loaded.value?.[0].funds.map((fund) => fund.schemeCode) ?? []);

  return (
    <>
      <Alerts />
      {waiting && (
        <div className="strip">
          <span>{waiting === '1' ? '1 item needs' : `${waiting} items need`} your decision</span>
          <a href="#/review">Review &rarr;</a>
        </div>
      )}
      <h1>Overview</h1>
      {loaded.failed && <p role="alert">Your figures could not be loaded. Reload the page and try again.</p>}
      {!loaded.failed && !loaded.value && (
        <p className="lab" role="status">
          Loading&hellip;
        </p>
      )}
      {loaded.value && loaded.value[0].funds.length === 0 && (
        <div className="card">
          <p>Nothing is recorded yet.</p>
          <a href="#/investments">Add your first SIP &rarr;</a>
        </div>
      )}
      {loaded.value && loaded.value[0].funds.length > 0 && (
        <>
          <Totals figures={loaded.value[0].total} funds={loaded.value[0].funds} rows={loaded.value[3]} />
          {loaded.value[1].length > 0 ? (
            <ValueChart history={loaded.value[1]} theme={theme} />
          ) : (
            <p className="lab gap">
              There is no graph yet. It starts once every fund you hold has a stored price close to the same date.
            </p>
          )}
          <Funds
            funds={loaded.value[0].funds}
            rows={loaded.value[3]}
            plans={loaded.value[2]}
            nameOf={nameOf}
            onOpenFund={onOpenFund}
          />
          <Pending rows={loaded.value[3]} nameOf={nameOf} />
        </>
      )}
    </>
  );
}

interface TotalsProps {
  figures: Figures;
  funds: FundSummary[];
  rows: Transaction[];
}

function Totals({ figures, funds, rows }: TotalsProps) {
  const [help, setHelp] = useState(false);
  const noValue = whyNoValue(figures);
  const noReturn = whyNoReturn(figures);
  const warnings = figures.value === null ? [] : priceWarnings(funds, new Date());
  const short = shortSellNote(funds.flatMap((fund) => fund.shortSells), rows);

  return (
    <>
      <div className="lab gap">Current value</div>
      <div className="big huge">{figures.value === null ? 'Not available' : formatMoney(figures.value)}</div>
      {warnings.map((warning) => (
        <p key={warning} className="note">
          <span className="stale">{warning}</span>
        </p>
      ))}
      {short && (
        <p className="note" role="alert">
          {short}
        </p>
      )}
      <dl className="stats">
        <Stat name="Invested">{formatMoney(figures.invested)}</Stat>
        {tone(figures.withdrawn) && <Stat name="Taken out">{formatMoney(figures.withdrawn)}</Stat>}
        <Stat name="Gain">
          <span className={tone(figures.gain)}>
            {figures.gain === null ? 'Not available' : formatMoney(figures.gain, true)}
          </span>
        </Stat>
        <Stat
          name={
            <>
              Yearly return (XIRR){' '}
              <button type="button" className="q" aria-label="What is XIRR" aria-expanded={help} onClick={() => setHelp(!help)}>
                ?
              </button>
            </>
          }
        >
          <span className={tone(figures.xirrPercent)}>
            {figures.xirrPercent === null ? 'Not shown' : formatPercent(figures.xirrPercent)}
          </span>
        </Stat>
      </dl>
      {help && <p className="help">What your money earned per year, counting the date each instalment went in.</p>}
      {noValue && <p className="note">{noValue}</p>}
      {noReturn && noReturn !== noValue && <p className="note">{noReturn}</p>}
      {figures.shortPeriod && <p className="note">{SHORT_PERIOD}</p>}
      {tone(figures.pending) && (
        <p className="note">
          {formatMoney(figures.pending)} of purchases is still waiting for a price and is not counted above.
        </p>
      )}
    </>
  );
}

const SHORT_PERIOD = 'Short period: this covers less than a year, so the yearly return can change a lot.';

function Stat({ name, children }: { name: React.ReactNode; children: React.ReactNode }) {
  return (
    <div>
      <dt>{name}</dt>
      <dd>{children}</dd>
    </div>
  );
}

interface FundsProps {
  funds: FundSummary[];
  rows: Transaction[];
  plans: Sip[];
  nameOf: (code: number) => Scheme | undefined;
  onOpenFund: (fund: Scheme) => void;
}

function Funds({ funds, rows, plans, nameOf, onOpenFund }: FundsProps) {
  const [open, setOpen] = useState<number | null>(null);
  const dates = priceDates(funds.map((fund) => fund.navDate));

  return (
    <>
      <div className="row funds head">
        <span>Fund</span>
        <span>Value</span>
        <span>Gain</span>
        <span>XIRR</span>
        <span />
      </div>
      {funds.map((fund) => {
        const { value, gain, xirrPercent, shortPeriod } = fund.figures;
        const shown = open === fund.schemeCode;
        return (
          <div key={fund.schemeCode}>
            <button
              type="button"
              className="row funds"
              aria-expanded={shown}
              onClick={() => setOpen(shown ? null : fund.schemeCode)}
            >
              <span>{fundName(nameOf(fund.schemeCode), fund.schemeCode)}</span>
              <span data-name="Value">
                {value === null ? 'Not available' : formatMoney(value)}
                {priceWarnings([fund], new Date()).length > 0 && <span className="stale block">Old price</span>}
                {fund.shortSells.length > 0 && <span className="stale block">Check entries</span>}
              </span>
              <span data-name="Gain" className={tone(gain)}>
                {gain === null ? 'Not available' : formatMoney(gain, true)}
              </span>
              <span data-name="XIRR" className={tone(xirrPercent)}>
                {xirrPercent === null ? 'Not shown' : `${formatPercent(xirrPercent)}${shortPeriod ? ' *' : ''}`}
              </span>
              <span aria-hidden="true">{shown ? '\u2039' : '\u203A'}</span>
            </button>
            {shown && <FundMore fund={fund} rows={rows} plans={plans} scheme={nameOf(fund.schemeCode)} onOpenFund={onOpenFund} />}
          </div>
        );
      })}
      {funds.some((fund) => fund.figures.shortPeriod) && <p className="lab">* {SHORT_PERIOD}</p>}
      {dates && <p className="lab">{dates}</p>}
    </>
  );
}

interface MoreProps {
  fund: FundSummary;
  rows: Transaction[];
  plans: Sip[];
  scheme: Scheme | undefined;
  onOpenFund: (fund: Scheme) => void;
}

function FundMore({ fund, rows, plans, scheme, onOpenFund }: MoreProps) {
  const today = localDate(new Date());
  const stale = fund.navDate && staleNote(fund.navDate, new Date());
  const noValue = whyNoValue(fund.figures);
  const noReturn = whyNoReturn(fund.figures);
  const short = shortSellNote(fund.shortSells, rows);

  return (
    <div className="more">
      {short && <p>{short}</p>}
      <p>
        Invested {formatMoney(fund.figures.invested)} &middot; {formatUnits(fund.units)} units &middot;{' '}
        {fund.navDate ? `Price of ${formatDate(fund.navDate)}` : 'No price stored'}
        {stale && <span className="stale">{stale}</span>}
      </p>
      {plans
        .filter((plan) => plan.schemeCode === fund.schemeCode)
        .map((plan) => (
          <p key={plan.id}>
            SIP {formatMoney(plan.amount)} on day {plan.dayOfMonth} &middot; {sipStatus(plan, today)}
          </p>
        ))}
      {noValue && <p>{noValue}</p>}
      {noReturn && noReturn !== noValue && <p>{noReturn}</p>}
      {scheme && (
        <a href="#/funds" onClick={() => onOpenFund(scheme)}>
          Open fund page &rarr;
        </a>
      )}
    </div>
  );
}

const PENDING_SHOWN = 5;

function Pending({ rows, nameOf }: { rows: Transaction[]; nameOf: (code: number) => Scheme | undefined }) {
  const pending = latestFirst(rows.filter((row) => row.status === 'PENDING'));
  if (pending.length === 0) {
    return null;
  }
  return (
    <section className="card" aria-label="Waiting for a price">
      <h2>Waiting for a price</h2>
      <p className="lab">
        These are not counted yet: the fund&rsquo;s price for the date is not stored, or is not certain. You can enter the
        units from your statement instead.
      </p>
      <ul className="plain">
        {pending.slice(0, PENDING_SHOWN).map((row) => (
          <li key={row.id}>
            {formatDate(row.tradeDate)} &middot; {fundName(nameOf(row.schemeCode), row.schemeCode)} &middot;{' '}
            {formatMoney(row.amount)}
          </li>
        ))}
      </ul>
      {pending.length > PENDING_SHOWN && <p className="lab">and {pending.length - PENDING_SHOWN} more.</p>}
      <a href="#/investments">Open Investments &rarr;</a>
    </section>
  );
}
