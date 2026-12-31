import { useState } from 'react';
import {
  accuracyReport,
  type AccuracyCounts,
  type AccuracyReport,
  type AccuracyVersion,
  type WrongFigure,
} from './api.ts';
import { formatDate } from './format.ts';
import { Loaded } from './parts.tsx';
import { pageImageAddress } from './reader.ts';
import { figureText, ITEMS } from './stocks.ts';
import { useReloadable } from './usePortfolio.ts';

export function Accuracy() {
  const report = useReloadable(accuracyReport, 'accuracy');
  const [chosen, setChosen] = useState<string | null>(null);
  return (
    <>
      <p>
        <a href="#/review">&larr; Waiting for you</a>
      </p>
      <h1>How accurate is the report reader?</h1>
      <p className="lab">
        The engine compares what it read from the PDF with the company&rsquo;s own data file (XBRL, the
        computer-readable copy it files with the stock exchange). The data file is not allowed to help while being used
        as the answer key.
      </p>
      <Loaded from={report}>
        {(value) => <AccuracyView report={value} chosen={chosen ?? value.currentVersion} onChoose={setChosen} />}
      </Loaded>
    </>
  );
}

interface ViewProps {
  report: AccuracyReport;
  chosen: string;
  onChoose: (version: string) => void;
}

export function AccuracyView({ report, chosen, onChoose }: ViewProps) {
  const { currentVersion, switchedOnVersion, filesNotRead, yearsHeldXbrl, versions } = report;
  const measured = versions.find((version) => version.readerVersion === chosen);
  const choices = [...new Set([currentVersion, ...versions.map((version) => version.readerVersion)])];
  // Said whichever version is shown: such a figure may be in use now.
  const taken = versions.filter((version) => version.wrongAccepted.some((wrong) => wrong.byChecks));
  return (
    <>
      {taken.length > 0 && (
        <div className="warnbox" role="alert">
          <b>
            The checks have accepted a wrong figure (reader version{' '}
            {taken.map((version) => version.readerVersion).join(', ')}).
          </b>{' '}
          Choose that version below to see it, and reject the result if you have not.
        </div>
      )}
      {choices.length > 1 && (
        <p>
          <label>
            Reader version
            <select value={chosen} onChange={(event) => onChoose(event.target.value)}>
              {choices.map((version) => (
                <option key={version} value={version}>
                  Version {version}
                  {version === currentVersion && ' (current)'}
                </option>
              ))}
            </select>
          </label>
        </p>
      )}
      <Switch current={currentVersion} switchedOn={switchedOnVersion} />
      {measured ? (
        <Measured
          version={measured}
          on={switchedOnVersion === measured.readerVersion}
          heldYears={yearsHeldXbrl}
        />
      ) : (
        <>
          <div className="warnbox">
            <b>Version {chosen} has not been measured.</b> Read reports of years whose data file you have saved.
          </div>
          <NotCounted files={filesNotRead} heldYears={yearsHeldXbrl} measured={false} />
        </>
      )}
    </>
  );
}

function Switch({ current, switchedOn }: { current: string; switchedOn: string }) {
  return (
    <div className="card">
      <b>Accept automatically</b>
      <p>{switchedOn === '' ? 'Off' : `On for version ${switchedOn}`}</p>
      {switchedOn !== '' && switchedOn !== current && (
        <p>That is not the current one, so nothing is accepted automatically.</p>
      )}
      <p className="lab">
        This page only shows the switch. To change it, edit finance.filings.auto-accept-reader-version in the settings
        file and restart the application. Leave it empty to turn it off.
      </p>
    </div>
  );
}

/** What is missing from the wrong count, so that it is not taken for more than it is. */
function NotCounted({ files, heldYears, measured }: { files: number; heldYears: number; measured: boolean }) {
  return (
    <>
      {files > 0 && (
        <p>
          {files === 1
            ? '1 file with a data file for the year is not read by this version'
            : `${files} files with a data file for the year are not read by this version`}
          , so nothing from {files === 1 ? 'it' : 'them'} {measured ? 'can show as wrong' : 'is counted'}.
          {measured && ` All ${files === 1 ? 'its' : 'their'} figures count as missing.`}
        </p>
      )}
      {heldYears > 0 && (
        <p>
          {heldYears === 1
            ? '1 result is left out because its data file is waiting for your review.'
            : `${heldYears} results are left out because their data files are waiting for your review.`}
        </p>
      )}
    </>
  );
}

function Measured({ version, on, heldYears }: { version: AccuracyVersion; on: boolean; heldYears: number }) {
  const { wrongAccepted, figuresAccepted, figuresJudged, uncheckedAccepted, reading } = version;
  return (
    <>
      <div className="lab">Wrong figures the checks could accept</div>
      {figuresJudged === 0 && wrongAccepted.length === 0 ? (
        <p>With this version no figure could be accepted, so there is nothing to judge.</p>
      ) : (
        <>
          <div className={wrongAccepted.length > 0 ? 'big down' : 'big'}>
            {wrongAccepted.length} <small>target: none</small>
          </div>
          <p className="lab">
            Out of {figuresJudged} figures they could accept, compared with the data file. Every order in which the
            reports could arrive is counted, so this can be more than what would really happen.
          </p>
        </>
      )}
      <NotCounted files={version.filesNotRead} heldYears={heldYears} measured />
      {uncheckedAccepted > 0 && (
        <p>
          {uncheckedAccepted === 1
            ? '1 figure that could be accepted is not in the data file, so nothing says whether it is right.'
            : `${uncheckedAccepted} figures that could be accepted are not in the data file, ` +
              'so nothing says whether they are right.'}
        </p>
      )}
      {wrongAccepted.length > 0 && (
        <div className="warnbox">
          <b>A wrong figure can get through.</b> Do not leave automatic acceptance on, and reject any result that holds
          one.
          <ul>
            {wrongAccepted.map((wrong) => (
              <Wrong key={`${wrong.companyId} ${wrong.periodEnd} ${wrong.basis} ${wrong.item}`} wrong={wrong} />
            ))}
          </ul>
        </div>
      )}
      <dl className="stats">
        <div>
          <dt>Results accepted without you</dt>
          <dd>
            {version.statementsAccepted} of {version.statements}
          </dd>
        </div>
        <div>
          <dt>Figures accepted without you</dt>
          <dd>
            {figuresAccepted} of {version.figures}
          </dd>
        </div>
        <div>
          <dt>Figures read correctly</dt>
          <dd>
            {reading.correct} of {reading.total}
            {version.filesNotRead > 0 && (
              <div className="lab">
                including every figure of {version.filesNotRead} {version.filesNotRead === 1 ? 'file' : 'files'} not
                read
              </div>
            )}
          </dd>
        </div>
      </dl>
      <p className="lab">
        {!on && 'While the switch is off, “accepted” means “would have been accepted”. '}A clean count is not
        proof that there are no mistakes: figures from one report tend to go wrong together.
      </p>
      <h2>By company</h2>
      <p className="lab">
        Companies used to write the reading rules are included. &ldquo;Wrong&rdquo; counts every file read, also
        readings the checks held back, and every difference, also where the company restated or regrouped a number.
      </p>
      <Counts
        first="Company"
        rows={version.companies.map(({ companyId, name, reading }) => ({ key: companyId, name, reading }))}
      />
      <details>
        <summary>By figure</summary>
        <Counts
          first="Figure"
          rows={version.items.map(({ item, reading }) => ({ key: item, name: ITEMS[item] ?? item, reading }))}
        />
      </details>
    </>
  );
}

function Wrong({ wrong }: { wrong: WrongFigure }) {
  const amount = (value: string, unitScale: string) => figureText(wrong.item, value, unitScale, 'INR');
  return (
    <li>
      {wrong.company}, year to {formatDate(wrong.periodEnd)},{' '}
      {wrong.basis === 'CONSOLIDATED' ? 'whole group' : 'company alone'}, {ITEMS[wrong.item] ?? wrong.item}: read{' '}
      {amount(wrong.read, wrong.readUnitScale)}, the data file says {amount(wrong.xbrl, wrong.xbrlUnitScale)}.{' '}
      {wrong.byChecks ? 'The checks accepted it.' : 'The checks could accept it.'}{' '}
      <a href={pageImageAddress(wrong.documentId, wrong.page)} target="_blank" rel="noreferrer">
        See the page
      </a>
    </li>
  );
}

interface Row {
  key: string;
  name: string;
  reading: AccuracyCounts;
}

function Counts({ first, rows }: { first: string; rows: Row[] }) {
  return (
    <div className="scroll">
      <table>
        <thead>
          <tr>
            <th>{first}</th>
            <th>Correct</th>
            <th>Wrong</th>
            <th>Missing</th>
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.key}>
              <td>{row.name}</td>
              <td>{row.reading.correct}</td>
              <td>{row.reading.wrong}</td>
              <td>{row.reading.missing}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
