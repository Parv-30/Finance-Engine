import { useState } from 'react';
import { addCompany, companies, COMPANY_LIMIT, updateCompany, type Company } from './api.ts';
import {
  companyBody,
  formValues,
  INDUSTRIES,
  newIsinRow,
  removedCodes,
  STATUSES,
  type CompanyValues,
  type IsinRow,
} from './companies.ts';
import { formatDate } from './format.ts';
import { Shell } from './forms.tsx';
import { closeOnly } from './saving.ts';
import { useReloadable, useSaving } from './usePortfolio.ts';

export function Companies() {
  const loaded = useReloadable(companies);
  const saving = useSaving();
  const [adding, setAdding] = useState(false);
  const [open, setOpen] = useState<string | null>(null);
  const [editing, setEditing] = useState<string | null>(null);
  const rows = loaded.value;

  return (
    <>
      <h1>Companies</h1>
      <p className="lab">The companies you chose to study.</p>
      <div className="actions">
        <button type="button" className="act fill" disabled={saving} onClick={() => setAdding(true)}>
          Add company
        </button>
      </div>
      {adding && <CompanyForm onSaved={() => setAdding(false)} onCancel={() => setAdding(false)} />}
      {loaded.failed && <p role="alert">The list could not be loaded. Reload the page and try again.</p>}
      {!loaded.failed && !rows && (
        <p className="lab" role="status">
          Loading&hellip;
        </p>
      )}
      {rows?.length === 0 && <p>No company is recorded yet.</p>}
      {rows?.length === COMPANY_LIMIT && (
        <p className="lab">Only the first {COMPANY_LIMIT} companies by name are shown.</p>
      )}
      {rows && rows.length > 0 && (
        <section className="list" aria-label="Companies">
          <div className="row companies head">
            <span>Company</span>
            <span>Status</span>
          </div>
          {rows.map((company) => (
            <div key={company.id}>
              <button
                type="button"
                className="row companies"
                disabled={saving}
                aria-expanded={open === company.id}
                onClick={() => {
                  setOpen(open === company.id ? null : company.id);
                  setEditing(null);
                }}
              >
                <span>
                  {company.name}
                  <span className="lab block">{INDUSTRIES[company.industry]}</span>
                </span>
                <span data-name="Status">{STATUSES[company.status]}</span>
              </button>
              {open === company.id &&
                (editing === company.id ? (
                  <CompanyForm
                    company={company}
                    onSaved={() => setEditing(closeOnly(company.id))}
                    onCancel={() => setEditing(null)}
                  />
                ) : (
                  <Details company={company} disabled={saving} onEdit={() => setEditing(company.id)} />
                ))}
            </div>
          ))}
        </section>
      )}
    </>
  );
}

function Details({ company, disabled, onEdit }: { company: Company; disabled: boolean; onEdit: () => void }) {
  return (
    <div className="more">
      {company.isins.map(({ isin, fromDate }) => (
        <p key={isin}>
          Share code {isin}
          {fromDate && `, used from ${formatDate(fromDate)}`}
        </p>
      ))}
      {company.symbol && <p>Exchange symbol {company.symbol}</p>}
      {company.note && <p className="typed">{company.note}</p>}
      <button type="button" className="act" disabled={disabled} onClick={onEdit}>
        Change details
      </button>
    </div>
  );
}

interface CompanyFormProps {
  company?: Company;
  onSaved: () => void;
  onCancel: () => void;
}

function CompanyForm({ company, ...props }: CompanyFormProps) {
  const [values, setValues] = useState(() => formValues(company));
  const set = (change: Partial<CompanyValues>) => setValues((last) => ({ ...last, ...change }));
  const removed = removedCodes(company, values);

  return (
    <Shell
      title={company ? 'Change company' : 'Add company'}
      saveLabel="Save company"
      check={() => companyBody(values)}
      save={(body) => (company ? updateCompany(company.id, body) : addCompany(body))}
      {...props}
    >
      <div className="pair">
        <label className="field">
          <span className="lab">Company name</span>
          <input
            placeholder="Name as in its annual report"
            maxLength={200}
            autoComplete="off"
            value={values.name}
            onChange={(event) => set({ name: event.target.value })}
          />
        </label>
        <Choice label="Kind of business" choices={INDUSTRIES} value={values.industry} onPick={(industry) => set({ industry })} />
        <Choice label="Status" choices={STATUSES} value={values.status} onPick={(status) => set({ status })} />
        <label className="field">
          <span className="lab">Exchange symbol (optional)</span>
          <input
            maxLength={30}
            autoComplete="off"
            value={values.symbol}
            onChange={(event) => set({ symbol: event.target.value })}
          />
        </label>
      </div>
      <IsinFields rows={values.isins} onChange={(isins) => set({ isins })} />
      {removed.length > 0 && (
        <div className="confirm" role="status">
          <p>
            Saving removes {removed.length === 1 ? 'the share code' : 'the share codes'} {removed.join(', ')} from this
            company. Keep earlier codes if the company has had them: prices are found by every code.
          </p>
        </div>
      )}
      <label className="field">
        <span className="lab">Note (optional)</span>
        <textarea rows={2} maxLength={2000} value={values.note} onChange={(event) => set({ note: event.target.value })} />
      </label>
      <p className="lab">
        A company cannot be deleted. If it leaves the market, change its status; its history is kept.
      </p>
    </Shell>
  );
}

interface ChoiceProps<T extends string> {
  label: string;
  choices: Record<T, string>;
  value: T;
  onPick: (value: T) => void;
}

function Choice<T extends string>({ label, choices, value, onPick }: ChoiceProps<T>) {
  return (
    <label className="field">
      <span className="lab">{label}</span>
      <select value={value} onChange={(event) => onPick(event.target.value as T)}>
        {Object.entries<string>(choices).map(([choice, name]) => (
          <option key={choice} value={choice}>
            {name}
          </option>
        ))}
      </select>
    </label>
  );
}

function IsinFields({ rows, onChange }: { rows: IsinRow[]; onChange: (rows: IsinRow[]) => void }) {
  const set = (index: number, change: Partial<IsinRow>) =>
    onChange(rows.map((row, at) => (at === index ? { ...row, ...change } : row)));
  // A code that was never saved has nothing to lose, so it just goes.
  const remove = (index: number) =>
    rows[index].saved ? set(index, { removed: true }) : onChange(rows.filter((_, at) => at !== index));

  return (
    <>
      {rows.map((row, index) =>
        row.removed ? (
          <div key={index} className="isin">
            <span>
              <s>{row.isin}</s> will be removed
            </span>
            <button type="button" className="linklike" onClick={() => set(index, { removed: false })}>
              Keep it
            </button>
          </div>
        ) : (
          <div key={index} className="isin">
            <label className="field">
              <span className="lab">Share code (ISIN, 12 characters)</span>
              <input
                placeholder="INE000000000"
                maxLength={12}
                autoComplete="off"
                value={row.isin}
                onChange={(event) => set(index, { isin: event.target.value })}
              />
            </label>
            <label className="field">
              <span className="lab">Used from (optional)</span>
              <input
                type="date"
                data-label="Used from"
                value={row.fromDate}
                onChange={(event) => set(index, { fromDate: event.target.value })}
              />
            </label>
            <button type="button" className="linklike" onClick={() => remove(index)}>
              Remove
            </button>
          </div>
        ),
      )}
      <button type="button" className="linklike" onClick={() => onChange([...rows, newIsinRow()])}>
        Add another share code
      </button>
    </>
  );
}
