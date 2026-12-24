import { useState } from 'react';
import { companyDocuments, companyScore, companyStatements, type Company, type CompanyScore } from './api.ts';
import { Collection } from './Collection.tsx';
import { CompanyForm } from './CompanyForm.tsx';
import { Business, Figures, SharePrice } from './CompanyHistory.tsx';
import { INDUSTRIES, STATUSES } from './companies.ts';
import { formatDate } from './format.ts';
import { Loaded, Section } from './parts.tsx';
import { localDate } from './portfolio.ts';
import { Measures, priceLine, ScoreSummary } from './ScoreView.tsx';
import { ShareChanges } from './ShareChanges.tsx';
import { useReloadable } from './usePortfolio.ts';

export function CompanyPage({ company, theme }: { company: Company; theme: string }) {
  const score = useReloadable((signal) => companyScore(company.id, localDate(new Date()), signal));
  const [editing, setEditing] = useState(false);
  return (
    <>
      <p>
        <a href="#/companies">&larr; All companies</a>
      </p>
      <h1>{company.name}</h1>
      <p className="lab">
        {INDUSTRIES[company.industry]} &middot; {STATUSES[company.status]}
        {score.value && (
          <>
            {' '}
            &middot; Figures to {score.value.periodEnd ? formatDate(score.value.periodEnd) : 'not known'} &middot;{' '}
            {priceLine(score.value)}
          </>
        )}
      </p>
      <p>
        <a href={`#/companies/${encodeURIComponent(company.id)}/explanation`}>The score in plain words &rarr;</a>{' '}
        &middot; <a href={`#/companies/${encodeURIComponent(company.id)}/notes`}>Risks noted in the reports &rarr;</a>
      </p>
      <Loaded from={score}>{(value) => <Details company={company} score={value} theme={theme} />}</Loaded>
      <Section title="Documents and collection">
        <Collection companyId={company.id} />
      </Section>
      <Section title="Changes to the shares" hint="splits, free extra shares, mergers">
        <ShareChanges company={company} />
      </Section>
      <Section title="Company details" hint="name, share codes, status">
        {company.isins.map(({ isin, fromDate }) => (
          <p key={isin}>
            Share code {isin}
            {fromDate && `, used from ${formatDate(fromDate)}`}
          </p>
        ))}
        {company.symbol && <p>Exchange symbol {company.symbol}</p>}
        {company.note && <p className="typed">{company.note}</p>}
        {editing ? (
          <CompanyForm company={company} onSaved={() => setEditing(false)} onCancel={() => setEditing(false)} />
        ) : (
          <button type="button" className="act" onClick={() => setEditing(true)}>
            Change details
          </button>
        )}
      </Section>
    </>
  );
}

function Details({ company, score, theme }: { company: Company; score: CompanyScore; theme: string }) {
  return (
    <>
      <ScoreSummary score={score} />
      {score.industry !== 'INSURER' && (
        <Section title="Why this score" hint="each measure">
          <Measures score={score} />
        </Section>
      )}
      <Section title="The business over time" hint="sales, profit, loans, share price">
        <Statements companyId={company.id} score={score} />
        <h3>Share price</h3>
        <SharePrice companyId={company.id} theme={theme} />
      </Section>
      <Section title="Figures and their sources">
        <Statements companyId={company.id} score={score} sources />
      </Section>
    </>
  );
}

export function Statements({ companyId, score, sources }: { companyId: string; score: CompanyScore; sources?: boolean }) {
  const loaded = useReloadable(async (signal) => {
    const [statements, documents] = await Promise.all([companyStatements(companyId, signal), companyDocuments(companyId, signal)]);
    return { statements, documents };
  });
  return (
    <Loaded from={loaded}>
      {({ statements, documents }) =>
        sources ? (
          <Figures score={score} statements={statements} documents={documents} />
        ) : (
          <Business score={score} statements={statements} />
        )
      }
    </Loaded>
  );
}
