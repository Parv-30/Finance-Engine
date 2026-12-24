import { useRef, useState } from 'react';
import { companyPrices, type CompanyDocument, type CompanyScore, type PriceSeries, type Statement } from './api.ts';
import { useChart } from './chart.ts';
import { formatDate, formatNav } from './format.ts';
import { localDate } from './portfolio.ts';
import { Loaded, Tag } from './parts.tsx';
import { OWNER_DECIDES, pageImageAddress } from './reader.ts';
import { Evidence } from './Reports.tsx';
import { figureText, ITEMS } from './stocks.ts';
import { useReloadable } from './usePortfolio.ts';

/** The statements the score was worked out from, oldest first. */
const used = (score: CompanyScore, statements: Statement[]) =>
  score.statementIds.flatMap((id) => statements.filter((statement) => statement.id === id));

const figureOf = (statement: Statement, item: string) => statement.figures.find((figure) => figure.item === item);

export function Business({ score, statements }: { score: CompanyScore; statements: Statement[] }) {
  const years = used(score, statements);
  const lender = score.industry === 'BANK' || score.industry === 'NBFC';
  const items = lender ? ['ADVANCES', 'PROFIT_AFTER_TAX'] : ['REVENUE', 'PROFIT_AFTER_TAX', 'BORROWINGS_LONG', 'BORROWINGS_SHORT'];
  return (
    <>
      {years.length === 0 && <p>No accepted figures yet.</p>}
      {years.length > 0 && (
        <div className="graphs">
          {items.map((item) => (
            <Bars key={item} item={item} years={years} />
          ))}
        </div>
      )}
    </>
  );
}

const WIDE = 96;
const BASE = 130;

/** A missing figure leaves a gap, never a zero. */
function Bars({ item, years }: { item: string; years: Statement[] }) {
  const bars = years.map((statement) => {
    const figure = figureOf(statement, item);
    return {
      year: statement.periodEnd.slice(0, 4),
      text: figure && figureText(item, figure.value, statement.unitScale, statement.currency),
      // Number is used to size the bar only; the figure shown is the server's text.
      size: figure ? Number(figure.value) * Number(statement.unitScale) : 0,
    };
  });
  const max = Math.max(1, ...bars.map((bar) => Math.abs(bar.size)));
  const base = bars.some((bar) => bar.size < 0) ? 80 : BASE;
  return (
    <figure>
      <figcaption className="lab">{ITEMS[item]}, ₹ crore, by year the accounts end</figcaption>
      <svg viewBox={`0 0 ${Math.max(4, bars.length) * WIDE} 170`} role="img" aria-label={`${ITEMS[item]} by year`}>
        <path className="axis" d={`M0 ${base}H${Math.max(4, bars.length) * WIDE}`} />
        {bars.map((bar, index) => {
          const x = 20 + index * WIDE;
          const height = (Math.abs(bar.size) / max) * (bar.size < 0 ? BASE - base : base - 24);
          const top = bar.size < 0 ? base : base - height;
          return (
            <g key={index}>
              <rect className={bar.size < 0 ? 'bar-loss' : 'bar-value'} x={x} y={top} width="56" height={height} />
              <text x={x + 28} y={bar.size < 0 ? top + height + 14 : top - 6} textAnchor="middle">
                {bar.text ?? 'Unknown'}
              </text>
              <text className="year" x={x + 28} y="166" textAnchor="middle">
                {bar.year}
              </text>
            </g>
          );
        })}
      </svg>
    </figure>
  );
}

export function SharePrice({ companyId, theme }: { companyId: string; theme: string }) {
  const series = useReloadable((signal) => companyPrices(companyId, localDate(new Date()), signal));
  return (
    <Loaded from={series}>
      {(value) => (value.points.length === 0 ? <p>No share price is stored.</p> : <Prices series={value} theme={theme} />)}
    </Loaded>
  );
}

function Prices({ series, theme }: { series: PriceSeries; theme: string }) {
  const [adjusted, setAdjusted] = useState(true);
  const host = useRef<HTMLDivElement>(null);
  const points = series.points.map((point) => ({ date: point.date, price: adjusted ? point.adjustedClose : point.close }));
  const [pointed, setPointed] = useState<number | null>(null);

  useChart(
    host,
    () => ({
      // A price that cannot be worked out is a gap in the line.
      data: [
        points.map((point) => Date.parse(point.date) / 1000),
        points.map((point) => (point.price === null ? null : Number(point.price))),
      ],
      series: (colour) => [{ stroke: colour('--ink'), width: 2, points: { show: points.length === 1 } }],
      tick: (value) => value.toLocaleString('en-IN'),
      onPoint: setPointed,
    }),
    [series, adjusted, theme],
  );

  const shown = points[pointed ?? points.length - 1];
  return (
    <figure className="chart">
      <div className="tabs">
        {[true, false].map((choice) => (
          <button key={String(choice)} type="button" className="range" aria-pressed={adjusted === choice} onClick={() => setAdjusted(choice)}>
            {choice ? 'Adjusted for share changes' : 'As traded'}
          </button>
        ))}
      </div>
      <div ref={host} role="img" aria-label="Graph of the share price" />
      <figcaption className="lab">
        {formatDate(shown.date)}: {shown.price === null ? 'not comparable' : formatNav(shown.price)}. Price change only;
        dividends are not counted.
      </figcaption>
      {series.breakDates.map((date) => (
        <p key={date} className="lab">
          A change to the shares on {formatDate(date)} has no known effect on the price, so earlier prices are not
          comparable.
        </p>
      ))}
      {series.suspectDates.map((date) => (
        <p key={date} className="lab">
          <Tag kind="warn">Check</Tag> The price jumped on {formatDate(date)} with no change to the shares recorded.
        </p>
      ))}
    </figure>
  );
}

export function Figures(props: { score: CompanyScore; statements: Statement[]; documents: CompanyDocument[] }) {
  const { score, statements, documents } = props;
  const [source, setSource] = useState<{ words: string; picture: string | null } | null>(null);
  const years = used(score, statements);
  if (years.length === 0) {
    return <p>No accepted figures yet.</p>;
  }
  const items = Object.keys(ITEMS).filter((item) => years.some((statement) => figureOf(statement, item)));
  const latest = years[years.length - 1];
  // Not one of the years: it gives the bad loans figure and nothing else.
  const own = statements.find((statement) => statement.id === score.badLoansStatementId);
  const ownFigure = own && figureOf(own, 'NET_NPA_PERCENT');
  const documentName = (id: string) => documents.find((document) => document.id === id)?.originalName ?? 'a stored document';
  /** A figure that tells, when clicked, the document and place it came from. */
  const number = (statement: Statement, item: string, figure: Statement['figures'][number]) => {
    const text = figureText(item, figure.value, statement.unitScale, statement.currency);
    const where = figure.page !== null ? `page ${figure.page}` : `entry ${figure.tag} (${figure.context})`;
    return (
      <button
        type="button"
        className="cell"
        onClick={() =>
          setSource({
            words: `${ITEMS[item]}, ${formatDate(statement.periodEnd)}: ${text}, from ${documentName(statement.documentId)}, ${where}`,
            picture: statement.origin === 'PDF' && figure.page !== null ? pageImageAddress(statement.documentId, figure.page) : null,
          })
        }
      >
        {text}
      </button>
    );
  };
  return (
    <>
      <p className="lab">
        ₹ crore unless said. These are{' '}
        {score.basis === 'CONSOLIDATED'
          ? `for the company and the companies it owns, taken together. Figures for the company alone are never mixed in${
              score.badLoansCompanyAlone ? ', except the bad loans figure' : ''
            }.`
          : 'for the company alone.'}{' '}
        Click a number to see where it came from.
      </p>
      <div className="scroll">
        <table>
          <thead>
            <tr>
              <th>Year to</th>
              {years.map((statement) => (
                <th key={statement.id}>{formatDate(statement.periodEnd)}</th>
              ))}
            </tr>
          </thead>
          <tbody>
            {items.map((item) => (
              <tr key={item}>
                <td>{ITEMS[item]}</td>
                {years.map((statement) => {
                  const figure = figureOf(statement, item);
                  if (!figure) {
                    return (
                      <td key={statement.id}>
                        <Tag kind="unk">Unknown</Tag>
                      </td>
                    );
                  }
                  return <td key={statement.id}>{number(statement, item, figure)}</td>;
                })}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {own && ownFigure && (
        <p className="lab">
          {ITEMS.NET_NPA_PERCENT}, year to {formatDate(own.periodEnd)}, for the company alone:{' '}
          {number(own, 'NET_NPA_PERCENT', ownFigure)}
        </p>
      )}
      <p className="help" aria-live="polite">
        {source?.words ?? 'No number selected.'}
        {source?.picture && (
          <>
            {' '}
            <a href={source.picture} target="_blank" rel="noreferrer">
              See the page
            </a>
          </>
        )}
      </p>
      <p className="lab">
        Latest year: {latest.audited === null ? 'not said whether audited' : latest.audited ? 'audited' : 'not audited'},
        version {latest.revision}, {latest.publishedOn ? `published ${formatDate(latest.publishedOn)}` : `loaded ${formatDate(latest.recordedAt.slice(0, 10))}`}.
      </p>
      {years
        .filter((statement) => statement.acceptedBy !== 'CHECKS' && statement.holdReasons.some((reason) => reason !== OWNER_DECIDES))
        .map((statement) => (
          <p key={statement.id} className="lab">
            <Tag kind="warn">Accepted by you</Tag> The year to {formatDate(statement.periodEnd)} failed a check. Your note:{' '}
            {statement.decisionNote}
          </p>
        ))}
      {statements
        .filter((statement) => statement.acceptedBy === 'CHECKS' && score.statementIds.concat(score.badLoansStatementId ?? []).includes(statement.id))
        .map((statement) => (
          <div key={statement.id} className="lab">
            <Tag>Accepted by checks</Tag> Year to {formatDate(statement.periodEnd)}, without your decision.
            <Evidence statement={statement} />
          </div>
        ))}
    </>
  );
}
