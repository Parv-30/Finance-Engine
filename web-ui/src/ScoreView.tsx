import type { CompanyScore } from './api.ts';
import { formatDate, formatNav } from './format.ts';
import { Help, Tag } from './parts.tsx';
import { BAD_LOANS_NOTE, CAPITAL_NOTE, COMPONENTS, MEASURES, metricText, PART_HELP, PARTS, WARNINGS } from './stocks.ts';

/** Every number here is the server's text: nothing is worked out on this side. */
export function ScoreSummary({ score }: { score: CompanyScore }) {
  if (score.industry === 'INSURER') {
    return (
      <div className="warnbox">
        Insurers are not scored: these rules do not suit their accounts. Figures and documents are still kept.
      </div>
    );
  }
  return (
    <>
      <div className="lab gap">
        Score{' '}
        <Help about="the score">A way to put companies in order using fixed rules. It is not a chance of making money.</Help>{' '}
        {score.staleFigures && <Tag kind="warn">Based on out-of-date figures</Tag>}{' '}
        {score.stalePrice && <Tag kind="warn">Price is out of date</Tag>}
      </div>
      <div className="big">
        {score.overall ?? 'Not known'}
        {score.overall !== null && <span className="lab"> out of 100</span>}
      </div>
      <p className="lab">
        {score.knownMetrics} of {score.totalMetrics} measures known.
      </p>
      <div className="parts">
        {COMPONENTS.map((part) => {
          const value = score.components[part];
          return (
            <div key={part}>
              <span className="lab">
                {PARTS[part]} <Help about={PARTS[part]}>{PART_HELP[part]}</Help>
              </span>
              <b>{value ?? <Tag kind="unk">Not known</Tag>}</b>
              <svg className="meter" aria-hidden="true">
                <rect className="track" width="100%" height="100%" />
                {value !== null && <rect className="fill" width={`${value}%`} height="100%" />}
              </svg>
            </div>
          );
        })}
      </div>
      {score.capitalNotIncluded && <p className="note">{CAPITAL_NOTE}</p>}
      {score.badLoansCompanyAlone && <p className="note">{BAD_LOANS_NOTE}</p>}
      {score.warnings.length > 0 ? (
        <div className="warnbox">
          <b>What could go wrong</b>
          <ul>
            {score.warnings.map((warning) => (
              <li key={warning}>{WARNINGS[warning]}</li>
            ))}
          </ul>
          {score.warnings.includes('STATEMENT_HELD') && <a href="#/review">Decide now &rarr;</a>}
        </div>
      ) : (
        <p className="lab gap">No warnings from the rules. That does not mean there is no risk.</p>
      )}
    </>
  );
}

export function Measures({ score }: { score: CompanyScore }) {
  return (
    <div className="scroll">
      <table>
        <thead>
          <tr>
            <th>Measure</th>
            <th>Value</th>
            <th>Score</th>
          </tr>
        </thead>
        {COMPONENTS.map((part) => (
          <tbody key={part}>
            <tr>
              <th colSpan={3}>{PARTS[part]}</th>
            </tr>
            {score.metrics
              .filter(({ metric }) => MEASURES[metric].part === part)
              .map((measure) => (
                <tr key={measure.metric}>
                  <td>{MEASURES[measure.metric].name}</td>
                  <td>{metricText(measure.metric, measure.value) ?? <Tag kind="unk">Unknown</Tag>}</td>
                  <td>{measure.score ?? <Tag kind="unk">Not known</Tag>}</td>
                </tr>
              ))}
          </tbody>
        ))}
      </table>
      <p className="lab">If one measure of a part is unknown, that part and the total are not known.</p>
    </div>
  );
}

export const priceLine = (score: CompanyScore) =>
  score.price ? `Price ${formatNav(score.price.close)} on ${formatDate(score.price.date)}` : 'Price not known';
